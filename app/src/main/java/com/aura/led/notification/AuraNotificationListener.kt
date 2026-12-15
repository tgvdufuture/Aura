package com.aura.led.notification

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.aura.led.analytics.Analytics
import com.aura.led.analytics.AnalyticsEvents
import com.aura.led.data.AppDatabase
import com.aura.led.data.AppRule
import com.aura.led.data.QuietHours
import com.aura.led.data.ReminderConfig
import com.aura.led.data.ReminderDuration
import com.aura.led.data.ReminderInterval
import com.aura.led.data.ReminderTiming
import com.aura.led.data.RuleRepository
import com.aura.led.data.SettingsKeys
import com.aura.led.engine.RuleEngine
import com.aura.led.led.LEDController
import com.aura.led.led.LedAppearance
import com.aura.led.led.LedCommand
import com.aura.led.led.ShizukuLEDController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Detects notifications and emits LED commands whenever the user is not actively
 * using the phone — i.e. the screen is off OR the device is locked. This keeps the
 * sender color/animation working even when the lock screen hides notification content.
 * Processing is serialized on a single thread so "last wins" ordering is preserved.
 */
class AuraNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** Schedules the rebind after a disconnect; kept on the main looper so it survives service teardown. */
    private val rebindHandler = Handler(Looper.getMainLooper())

    /** Rebinds asked for since the listener last connected; drives [RebindBackoff]. */
    private var rebindAttempt = 0

    private val rebindRunnable = Runnable {
        Log.d(TAG, "requesting rebind")
        runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(this@AuraNotificationListener, AuraNotificationListener::class.java),
            )
        }.onFailure { Log.w(TAG, "requestRebind failed", it) }
    }

    private lateinit var repository: RuleRepository
    private lateinit var engine: RuleEngine
    private lateinit var led: LEDController

    /** A notification that currently drives the LED. */
    private data class ActiveNotification(val key: String, val command: LedCommand)

    /**
     * Notifications currently driving the LED, most recent first. Kept so that when
     * the newest notification is dismissed we can fall back to the previous one
     * instead of switching the LED off.
     */
    private val active = mutableListOf<ActiveNotification>()

    /**
     * Last command sent to the LED and when. Apps like WhatsApp post/update the same
     * notification several times within a second, each of them triggering a full
     * clear→settle→color cycle that competes with itself; consecutive *identical*
     * emissions inside [DUPLICATE_EMISSION_WINDOW_MS] are skipped instead.
     */
    private var lastEmission: Pair<LedCommand, Long>? = null

    // ---- Persistent reminder loop (PRD docs/PRD-persistent-reminder.md, Phase 1) ----

    /** In-memory copy of the reminder settings; reloaded from Room at most once per minute. */
    @Volatile
    private var reminderConfig = ReminderConfig()

    @Volatile
    private var lastConfigLoadMs = 0L

    /** Runs the tick loop while tracked notifications remain; null when idle. */
    private var reminderJob: Job? = null

    /** Round-robin position over the most-recent-first [active] list. */
    private var reminderRotationIndex = 0

    /** When the current loop started; a configured duration is counted from here (wall clock). */
    private var reminderStartedAtMs = 0L

    /**
     * Explicit unlock event. A reminder tick only fires once per interval, so a quick look at the
     * phone (shorter than that interval) would otherwise not count as "seen".
     */
    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_USER_PRESENT) return
            scope.launch { markSeenOnUnlock() }
        }
    }

    private suspend fun loadReminderConfig(): ReminderConfig {
        val enabled = repository.getBoolSetting(SettingsKeys.REMINDER_ENABLED, false)
        val intervalMs = repository.getSetting(
            SettingsKeys.REMINDER_INTERVAL_MS,
            ReminderConfig.DEFAULT_INTERVAL_MS.toString(),
        ).toLongOrNull() ?: ReminderConfig.DEFAULT_INTERVAL_MS
        val durationMs = repository.getSetting(
            SettingsKeys.REMINDER_DURATION_MS,
            ReminderConfig.DEFAULT_DURATION_MS.toString(),
        ).toLongOrNull() ?: ReminderConfig.DEFAULT_DURATION_MS
        val start = repository.getSetting(SettingsKeys.REMINDER_QUIET_START, ReminderConfig.DEFAULT_QUIET_START)
        val end = repository.getSetting(SettingsKeys.REMINDER_QUIET_END, ReminderConfig.DEFAULT_QUIET_END)
        val quietAllLights = repository.getBoolSetting(
            SettingsKeys.REMINDER_QUIET_ALL_LIGHTS,
            ReminderConfig.DEFAULT_QUIET_ALL_LIGHTS,
        )
        val unlockCountsAsSeen = repository.getBoolSetting(
            SettingsKeys.REMINDER_UNLOCK_COUNTS_AS_SEEN,
            ReminderConfig.DEFAULT_UNLOCK_COUNTS_AS_SEEN,
        )
        return ReminderConfig(
            enabled = enabled,
            intervalMs = ReminderInterval.clamp(intervalMs),
            durationMs = ReminderDuration.clamp(durationMs),
            quietStart = start,
            quietEnd = end,
            quietAllLights = quietAllLights,
            unlockCountsAsSeen = unlockCountsAsSeen,
        )
    }

    /** Starts the tick loop after a successful emission, unless it is already running. */
    private fun maybeStartReminderLoop() {
        // A UI toggle must take effect even when the listener has been running for hours:
        // pendingConfig carries the latest UI state, Room only inside the loop.
        pendingConfig?.let { reminderConfig = it }
        if (!reminderConfig.enabled) return
        if (reminderJob?.isActive == true) return
        reminderRotationIndex = 0
        reminderStartedAtMs = System.currentTimeMillis()
        reminderJob = scope.launch { reminderLoop() }
        Log.d(TAG, "reminder loop started")
    }

    private fun maybeStopReminderLoop() {
        if (reminderJob?.isActive != true) return
        if (active.isEmpty()) {
            reminderJob?.cancel()
            reminderJob = null
            Log.d(TAG, "reminder loop stopped: no tracked notification left")
        }
    }

    /** "Unlock counts as seen": stops the reminder for the notifications the user just looked at. */
    private suspend fun markSeenOnUnlock() {
        if (!currentReminderConfig().unlockCountsAsSeen) return
        if (active.isEmpty()) return
        active.clear()
        reminderJob?.cancel()
        reminderJob = null
        Log.d(TAG, "unlocked -> notifications marked as seen, reminder stopped")
    }

    /**
     * Tick sequence: gates -> resync against the real status bar -> select -> emit -> delay.
     * Runs on the serialized scope, so reminder emissions never interleave with the
     * initial-arrival or removal-fallback emissions.
     */
    private suspend fun reminderLoop() {
        while (true) {
            val config = currentReminderConfig()
            if (!config.enabled) return
            // Wall-clock lifetime, not time spent flashing: a duration caps how long the reminder
            // exists, so a loop paused by the screen or quiet hours does not get a second life.
            if (config.durationMs > 0 &&
                System.currentTimeMillis() - reminderStartedAtMs >= config.durationMs
            ) {
                Log.d(TAG, "reminder loop stopped: duration ${config.durationMs}ms elapsed")
                return
            }
            // Pause while the user is using the phone or night suppression applies. The gate is the
            // arrival light's, not `isScreenOn()` alone: a lock screen (and the Always-On Display that
            // keeps it interactive on HyperOS) is not the user using the phone, and gating on it here
            // is what let the ring flash once and never repeat (discussion #1, 2026-11-12). With
            // "unlock counts as seen" on, an unlocked, awake phone ends the reminder instead of waiting.
            val screenOn = isScreenOn()
            val locked = isLocked()
            val suppressedAtNight = isSuppressedAtNight()
            when (ReminderGate.action(screenOn, locked, suppressedAtNight, config.unlockCountsAsSeen)) {
                ReminderAction.MARK_SEEN -> {
                    active.clear()
                    Log.d(TAG, "reminder loop stopped: unlocked, notifications count as seen")
                    return
                }
                ReminderAction.WAIT -> {
                    Log.d(TAG, "reminder tick skipped (screen on=$screenOn locked=$locked night=$suppressedAtNight)")
                }
                ReminderAction.FLASH -> {
                    if (!pruneTrackedAgainstStatusBar()) return
                    val entry = nextReminderEntry()
                    if (entry == null) return
                    Log.d(TAG, "reminder flash for key=${entry.key}")
                    emit(entry.command)
                }
            }
            // The ring must go dark between two flashes: when the LED stays on longer than the
            // configured interval, the reminder used to keep it lit across ticks.
            val pauseMs = ReminderTiming.effectiveIntervalMs(
                config.intervalMs,
                ShizukuLEDController.ledTimeoutMs,
            )
            delay(pauseMs.coerceAtLeast(MIN_REMINDER_INTERVAL_MS))
        }
    }

    /** Re-reads reminder settings so UI changes apply without a restart. */
    private suspend fun currentReminderConfig(): ReminderConfig {
        pendingConfig?.let { reminderConfig = it }
        val now = System.currentTimeMillis()
        if (now - lastConfigLoadMs > CONFIG_RELOAD_INTERVAL_MS) {
            lastConfigLoadMs = now
            if (pendingConfig == null) reminderConfig = loadReminderConfig()
        }
        return reminderConfig
    }

    /**
     * Drops tracked entries whose key no longer exists in the status bar. Returns false
     * when nothing is left (loop must stop). The LED-off itself stays in
     * [handleNotificationRemoved]; this only guards against keys missed while rebinding.
     */
    private fun pruneTrackedAgainstStatusBar(): Boolean {
        val postedKeys = runCatching { activeNotifications.map { it.key }.toSet() }
            .onFailure { Log.w(TAG, "activeNotifications unavailable -> skip reminder prune", it) }
            .getOrNull() ?: return true
        active.removeAll { it.key !in postedKeys }
        return active.isNotEmpty()
    }

    /** Round-robin selection over the most-recent-first tracked list. */
    private fun nextReminderEntry(): ActiveNotification? {
        if (active.isEmpty()) return null
        val entry = active[reminderRotationIndex % active.size]
        reminderRotationIndex = (reminderRotationIndex + 1).mod(active.size.coerceAtLeast(1))
        return entry
    }

    /** True when DND is active or the local time is inside the configured quiet hours. */
    private fun isSuppressedAtNight(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        ) {
            Log.d(TAG, "reminder suppressed: DND filter=$filter")
            return true
        }
        val config = reminderConfig
        val start = QuietHours.parseHHmm(config.quietStart) ?: QuietHours.parseHHmm(ReminderConfig.DEFAULT_QUIET_START) ?: return false
        val end = QuietHours.parseHHmm(config.quietEnd) ?: QuietHours.parseHHmm(ReminderConfig.DEFAULT_QUIET_END) ?: return false
        if (start == end) return false
        val now = nowMinutes()
        val inRange = QuietHours.isInRange(now, start, end)
        if (inRange) Log.d(TAG, "reminder suppressed: quiet hours $start-$end (now=$now)")
        return inRange
    }

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.get(this)
        repository = RuleRepository(db.ruleDao())
        engine = RuleEngine(repository)
        led = ShizukuLEDController()
        runCatching {
            ContextCompat.registerReceiver(
                this,
                userPresentReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                // System broadcast (protected): RECEIVER_EXPORTED is what delivers it reliably on Android 14+.
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.onFailure { Log.w(TAG, "user-present receiver not registered", it) }
        scope.launch {
            val ms = repository.getSetting(SettingsKeys.LED_TIMEOUT_MS, "10000").toLongOrNull() ?: 10_000L
            ShizukuLEDController.ledTimeoutMs = ms.coerceIn(1_000L, 30_000L)
            val brightness = repository.getSetting(
                SettingsKeys.LED_BRIGHTNESS_PERCENT,
                LedAppearance.DEFAULT_BRIGHTNESS_PERCENT.toString(),
            ).toIntOrNull() ?: LedAppearance.DEFAULT_BRIGHTNESS_PERCENT
            ShizukuLEDController.ledBrightnessPercent = LedAppearance.clampBrightness(brightness)
            ShizukuLEDController.fadeEnabled =
                repository.getBoolSetting(SettingsKeys.LED_FADE_ENABLED, false)
            // A UI-driven config update may arrive before onCreate finishes loading;
            // the pending value mirrors the latest UI state, which Room also holds.
            reminderConfig = pendingConfig ?: loadReminderConfig()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(userPresentReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationListenerState.connected.value = true
        rebindAttempt = 0
        Log.d(TAG, "listener connected")
        Analytics.listenerStateChanged(this, connected = true)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationListenerState.connected.value = false
        // Backed off, not fixed: a listener that connects and drops again used to ask for a rebind
        // every two seconds for as long as the phone was on (issue #4).
        val delayMs = RebindBackoff.delayMs(rebindAttempt)
        rebindAttempt++
        Log.w(TAG, "listener disconnected -> scheduling rebind in ${delayMs}ms")
        Analytics.listenerStateChanged(this, connected = false)
        // Rebinding from inside onDestroy's scope would be cancelled with it, so schedule
        // the request on the main looper instead. The process stays alive thanks to the
        // foreground service, so the request will be sent even after the service is gone.
        rebindHandler.removeCallbacks(rebindRunnable)
        rebindHandler.postDelayed(rebindRunnable, delayMs)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        val screenOn = isScreenOn()
        val locked = isLocked()
        val extras = sbn.notification?.extras
        val rawTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val rawText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        Log.d(TAG, "onNotificationPosted pkg=$pkg screenOn=$screenOn locked=$locked rawTitle='$rawTitle' rawText='${rawText?.take(80)}'")
        // Only skip when the user is actively using the phone (screen on AND unlocked). Same rule as
        // the reminder loop: see [ReminderGate].
        if (ReminderGate.userIsActive(screenOn, locked)) return
        scope.launch {
            // The arrival light is part of quiet hours too: a notification at 02:00 must not flash
            // just because the reminder loop's own gate only runs between two flashes.
            val config = currentReminderConfig()
            val appRule = repository.getAppRule(pkg)
            if (appRule == null) {
                Log.d(TAG, "no rule for $pkg -> ignore")
                return@launch
            }
            if (!appRule.enabled) {
                Log.d(TAG, "rule disabled for $pkg -> ignore")
                return@launch
            }

            val resolution = resolveCommand(sbn, appRule)
            val command = resolution.command
            if (command == null) {
                Log.d(TAG, "no command resolved for $pkg -> ignore")
                return@launch
            }

            if (config.silencesAllLightsAt(nowMinutes())) {
                Log.d(TAG, "quiet hours -> no light for $pkg")
                return@launch
            }

            // Still track the key even when the emission itself is deduplicated, so
            // removal-fallback bookkeeping matches the notifications actually shown.
            recordActive(ActiveNotification(sbn.key, command))

            if (isDuplicateEmission(command)) {
                Log.d(TAG, "identical command already emitted <${DUPLICATE_EMISSION_WINDOW_MS}ms ago -> skip")
                return@launch
            }

            Log.d(TAG, "emitting ${command.animationId ?: "static"} ${command.colorHex} for $pkg")
            emit(command)
            noteEmission(command)
            maybeStartReminderLoop()
            // Only the kind of rule and the app package are reported — never the resolved
            // sender, group or notification content (see AnalyticsSanitizer).
            Analytics.track(
                AnalyticsEvents.LED_EMITTED,
                mapOf(
                    AnalyticsEvents.P_REASON to resolution.reason,
                    AnalyticsEvents.P_TARGET_PACKAGE to pkg,
                ),
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        handleNotificationRemoved(sbn.key)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap,
    ) {
        handleNotificationRemoved(sbn.key)
    }

    private fun handleNotificationRemoved(key: String) {
        scope.launch {
            val wasCurrent = active.firstOrNull()?.key == key
            active.removeAll { it.key == key }
            if (!wasCurrent) {
                Log.d(TAG, "non-current notification removed -> ignore")
                return@launch
            }
            val next = active.firstOrNull()
            if (next == null) {
                Log.d(TAG, "current notification removed, nothing else active -> stopping LED")
                lastEmission = null
                led.stop()
                maybeStopReminderLoop()
            } else {
                Log.d(TAG, "current notification removed -> falling back to previous")
                val config = currentReminderConfig()
                if (config.silencesAllLightsAt(nowMinutes())) {
                    Log.d(TAG, "quiet hours -> no fallback light")
                } else {
                    // Light what is still in the shade, resolved against the rules as they are now:
                    // the command captured at post time can carry a colour the user has since
                    // edited, and replaying it is how an old colour came back (report 2026-11-11).
                    val posted = runCatching { activeNotifications }
                        .onFailure { Log.w(TAG, "activeNotifications unavailable -> keep stored command", it) }
                        .getOrNull()
                    val live = posted?.firstOrNull { it.key == next.key }?.let { postedSbn ->
                        repository.getAppRule(postedSbn.packageName)
                            ?.takeIf { rule -> rule.enabled }
                            ?.let { rule -> resolveCommand(postedSbn, rule).command }
                    }
                    val command = FallbackLight.command(
                        live = live,
                        statusBarReadable = posted != null,
                        stored = next.command,
                    )
                    if (command == null) {
                        Log.d(TAG, "previous notification is gone from the shade -> no fallback light")
                        active.removeAll { it.key == next.key }
                        if (active.isEmpty()) {
                            lastEmission = null
                            led.stop()
                            maybeStopReminderLoop()
                        }
                    } else {
                        // Same shape as the arrival line, so a report of "the wrong colour came
                        // back" can be read from the log instead of guessed from the ring.
                        Log.d(TAG, "fallback -> emitting ${command.animationId ?: "static"} ${command.colorHex} for ${next.key}")
                        emit(command)
                        noteEmission(command)
                        // Refresh the tracked command so later fallbacks and the reminder loop flash
                        // what the rules say now, not what they said when the notification arrived.
                        recordActive(ActiveNotification(next.key, command))
                    }
                }
            }
        }
    }

    /** One notification's light and why it was chosen; the reason is what analytics reports. */
    private data class Resolution(val command: LedCommand?, val reason: String)

    /**
     * Resolves a notification against the rules as they are now. The arrival path and the removal
     * fallback share it, so a light re-lit for a notification that is still in the shade never
     * replays a command captured earlier (report 2026-11-11: an app set to green that lit yellow).
     */
    private suspend fun resolveCommand(sbn: StatusBarNotification, appRule: AppRule): Resolution {
        val pkg = sbn.packageName
        var info = if (appRule.senderParsingEnabled) extractSender(sbn) else SenderParser.Result(null, null)

        // When the lock screen hides notification content, Android hands us a
        // redacted notification (title/text stripped) and contact/group rules
        // can't resolve. Recover the real content through Shizuku so the
        // sender-specific animations still play while the screen is off.
        if (appRule.senderParsingEnabled && isRedacted(info, appRule.displayName)) {
            Log.d(TAG, "content looks redacted for $pkg -> reading full content via Shizuku")
            val full = FullNotificationReader.readLatest(pkg)
            if (full != null && (full.title != null || full.text != null)) {
                Log.d(TAG, "recovered redacted content for $pkg")
                info = SenderParser.parse(pkg, full.title.orEmpty().trim(), full.text.orEmpty().trim())
            } else {
                Log.d(TAG, "could not recover content for $pkg -> falling back to app color")
            }
        }

        val command = engine.resolve(pkg, info.senderName, info.groupName, appRule.senderParsingEnabled)
        val reason = when {
            appRule.senderParsingEnabled && info.senderName != null -> AnalyticsEvents.REASON_CONTACT
            appRule.senderParsingEnabled && info.groupName != null -> AnalyticsEvents.REASON_GROUP
            else -> AnalyticsEvents.REASON_APP
        }
        return Resolution(command, reason)
    }

    private fun recordActive(entry: ActiveNotification) {
        active.removeAll { it.key == entry.key }
        active.add(0, entry)
        while (active.size > MAX_TRACKED) active.removeAt(active.lastIndex)
    }

    private fun isDuplicateEmission(command: LedCommand): Boolean {
        val (last, emittedAtMs) = lastEmission ?: return false
        val ageMs = System.currentTimeMillis() - emittedAtMs
        return ageMs < DUPLICATE_EMISSION_WINDOW_MS && last == command
    }

    private fun noteEmission(command: LedCommand) {
        lastEmission = command to System.currentTimeMillis()
    }

    private fun emit(command: LedCommand) {
        val result = if (command.animationId != null) {
            led.startAnimation(command.animationId, command.colorHex)
        } else {
            led.setColor(command.colorHex)
        }
        Log.d(TAG, "led result=$result")
    }

    companion object {
        /**
         * Latest UI-provided reminder config. The system can recreate the listener
         * at any time; onCreate applies this pending value before falling back to Room.
         */
        @Volatile
        var pendingConfig: ReminderConfig? = null
            private set

        /** Updates the reminder settings at runtime (UI and listener share the process). */
        fun updateReminderConfig(config: ReminderConfig) {
            pendingConfig = config
        }

        const val TAG = "AuraNLS"
        const val MAX_TRACKED = 50

        /** Window inside which a consecutive, strictly identical command is not re-sent. */
        const val DUPLICATE_EMISSION_WINDOW_MS = 2_000L

        /** Safety floor for the reminder pause, matching the UI clamp (PRD D-03). */
        const val MIN_REMINDER_INTERVAL_MS = 5_000L

        /** How often the tick loop re-reads reminder settings from Room. */
        const val CONFIG_RELOAD_INTERVAL_MS = 60_000L
    }

    private fun isScreenOn(): Boolean =
        getSystemService(PowerManager::class.java)?.isInteractive ?: false

    /** Current local time as minutes since midnight, the unit quiet hours are expressed in. */
    private fun nowMinutes(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /** True while the lock screen is up (secured or swipe), including when the screen is off. */
    private fun isLocked(): Boolean = runCatching {
        val kgm = getSystemService(KeyguardManager::class.java)
        kgm?.isKeyguardLocked == true || kgm?.isDeviceLocked == true
    }.getOrDefault(false)

    private fun extractSender(sbn: StatusBarNotification): SenderParser.Result {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        Log.d(TAG, "parseSender app=${sbn.packageName} title='$title' text='${text.take(80)}'")
        return SenderParser.parse(sbn.packageName, title, text)
    }

    /** True when the content looks redacted (title stripped or replaced by the app label). */
    private fun isRedacted(info: SenderParser.Result, appLabel: String): Boolean =
        info.groupName == null &&
            (info.senderName == null || info.senderName.equals(appLabel, ignoreCase = true))
}
