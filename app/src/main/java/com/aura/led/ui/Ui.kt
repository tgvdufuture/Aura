package com.aura.led.ui

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aura.led.AuraApp
import com.aura.led.LanguageManager
import com.aura.led.R
import com.aura.led.ThemeManager
import com.aura.led.analytics.Analytics
import com.aura.led.analytics.AnalyticsEvents
import com.aura.led.analytics.AnalyticsPrefs
import com.aura.led.data.AppRule
import com.aura.led.data.QuietHours
import com.aura.led.data.ReminderConfig
import com.aura.led.data.ReminderDuration
import com.aura.led.data.ReminderInterval
import com.aura.led.data.ReminderTiming
import com.aura.led.data.SenderKind
import com.aura.led.data.SenderRule
import com.aura.led.data.SettingsKeys
import com.aura.led.led.Animations
import com.aura.led.led.ColorMapper
import com.aura.led.led.DeviceSupport
import com.aura.led.led.LedAppearance
import com.aura.led.led.LedTestStreak
import com.aura.led.led.ShizukuLEDController
import com.aura.led.led.SystemLedManager
import com.aura.led.notification.AuraNotificationListener
import com.aura.led.notification.NotificationListenerState
import com.aura.led.root.RootManager
import com.aura.led.root.RootState
import com.aura.led.service.AuraForegroundService
import com.aura.led.service.AutostartWatch
import com.aura.led.shizuku.ShizukuManager
import com.aura.led.shizuku.ShizukuState
import com.aura.led.update.CheckResult
import com.aura.led.update.ReleaseNotes
import com.aura.led.update.UpdateCache
import com.aura.led.update.UpdateChecker
import com.aura.led.update.UpdateNotifier
import com.aura.led.update.UpdatePolicy
import com.aura.led.update.UpdateScheduler
import com.aura.led.update.VersionComparison
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

val PALETTE = listOf(
    "#ffffff", "#fa503e", "#ff9214", "#ffd61d",
    "#36e86e", "#4cdddd", "#458cff", "#8482ff",
)

private val ANIMATION_OPTIONS = listOf(
    null to R.string.animation_static,
    Animations.BREATHING to R.string.animation_breathing,
    Animations.CHARGING to R.string.animation_charging,
    Animations.RAINBOW to R.string.animation_rainbow,
    Animations.POLICE to R.string.animation_alert,
)

// How long to wait after the last color change before re-sending the settled color with a
// long duration (so the preview stays lit once the user stops dragging).
private const val SETTLE_DEBOUNCE_MS = 300L


internal val MAIN_COLOR_SWATCHES = listOf(
    "#ef3030", "#f65d32", "#ff8818", "#ffc21d",
    "#acd21b", "#31b343", "#0e9951", "#47c7ad",
    "#2bb6db", "#318be7", "#555fe0", "#855de0",
    "#cf61d0", "#ef4e98", "#a9775b", "#8b6b5d",
    "#aaa39e", "#8997a7", "#4d5660", "#000000",
)

/**
 * The colours Aura offers in its two palettes, lowercased once: the compact row on an app card
 * ([PALETTE]) and the picker's palette (`MAIN_COLOR_SWATCHES`).
 *
 * `is_custom` used to compare `MAIN_COLOR_SWATCHES` alone, and the two lists share no colour at
 * all, so every tap on the eight compact swatches was reported as a custom colour — 180 of the 183
 * colour changes measured on the live project on 2026-10-18. The insight reads how often the
 * palette is not enough, which is only true if both palettes are compared.
 */
private val OFFERED_COLORS: Set<String> =
    (PALETTE + MAIN_COLOR_SWATCHES).map { it.lowercase() }.toSet()

/** True when [color] is a colour neither palette offers. */
internal fun isCustomColor(color: String): Boolean = color.lowercase() !in OFFERED_COLORS

@Composable
fun AuraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }
    val colors = if (darkTheme) darkColorScheme() else lightColorScheme()
    androidx.compose.material3.MaterialTheme(
        colorScheme = colors,
        content = {
            // A Surface is what provides LocalContentColor. Without it, any screen that is not
            // wrapped in a Scaffold draws its text in the default black on top of the window
            // background — 1.6:1 contrast in dark mode, i.e. invisible. It also keeps the
            // background consistent with the Scaffold-based screens.
            Surface(color = colors.background, contentColor = colors.onBackground) {
                content()
            }
        },
    )
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as AuraApp).repository

    val appRules = repository.appRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val senderRules = repository.senderRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val shizuku = ShizukuManager.state
    val root = RootManager.state

    /** Whether the notification listener is currently bound and receiving notifications. */
    val listenerConnected: StateFlow<Boolean> = NotificationListenerState.connected
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationListenerState.connected.value)

    fun reconnectListener() {
        val ctx = getApplication<Application>()
        // requestRebind is silently ignored on HyperOS/MIUI, so request it as a
        // best-effort and open the notification-access screen where the listener
        // can actually be re-enabled by the user.
        runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(ctx, AuraNotificationListener::class.java),
            )
        }.onFailure { Log.w("AuraVM", "requestRebind failed", it) }
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w("AuraVM", "open notification listener settings failed", it) }
        Analytics.track(AnalyticsEvents.SETUP_NOTIFICATION_ACCESS_OPENED)
    }

    /** Opens HyperOS's autostart manager so the listener/service can restart after a reboot. */
    fun openAutostartSettings() {
        val ctx = getApplication<Application>()
        val miui = Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
        )
        runCatching {
            ctx.startActivity(miui.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Log.w("AuraVM", "open autostart settings failed, falling back to app details", it)
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        Analytics.track(AnalyticsEvents.SETUP_AUTOSTART_OPENED)
    }

    data class SystemLedState(val canControl: Boolean = false, val disabled: Boolean = false)

    private val _systemLed = MutableStateFlow(SystemLedState())
    val systemLed: StateFlow<SystemLedState> = _systemLed

    fun refreshSystemLed() {
        val ctx = getApplication<Application>()
        _systemLed.value = SystemLedState(
            canControl = SystemLedManager.canControl(),
            disabled = SystemLedManager.isDisabled(ctx),
        )
    }

    fun setSystemLedDisabled(disabled: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        SystemLedManager.setDisabled(disabled)
        repository.setBoolSetting(SettingsKeys.SYSTEM_LED_DISABLED, disabled)
        refreshSystemLed()
        Analytics.track(AnalyticsEvents.SYSTEM_LED_TOGGLED, mapOf(AnalyticsEvents.P_DISABLED to disabled))
    }

    data class HealthState(
        val batteryExempt: Boolean = false,
        val serviceRunning: Boolean = false,
        /** What HyperOS's autostart switch has been observed to do (see `AutostartWatch`). */
        val autostart: AutostartWatch.State = AutostartWatch.State.UNKNOWN,
    )

    private val _health = MutableStateFlow(HealthState())
    val health: StateFlow<HealthState> = _health

    /**
     * Re-reads everything the settings badge is computed from. All local (binder and settings reads,
     * no network), so it can be called every time the app comes back to the foreground — and the
     * privilege and the battery exemption are both granted outside the app.
     */
    fun refreshSetupState() {
        refreshSystemLed()
        refreshHealth()
        refreshAnalyticsState()
    }

    fun refreshHealth() {
        val ctx = getApplication<Application>()
        val pm = ctx.getSystemService(PowerManager::class.java)
        val batteryExempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
        val autostart = AutostartWatch.observe(ctx)
        _health.value = HealthState(
            batteryExempt = batteryExempt,
            serviceRunning = AuraForegroundService.running,
            autostart = autostart,
        )
        if (batteryExempt) {
            Analytics.trackSetupOnce(ctx, AnalyticsEvents.SETUP_BATTERY_EXEMPTION_GRANTED)
        }
        // Deduced from a delivered boot broadcast, once per install, like the exemption above.
        if (autostart == AutostartWatch.State.ENABLED) {
            Analytics.trackSetupOnce(ctx, AnalyticsEvents.SETUP_AUTOSTART_GRANTED)
        }
    }

    fun requestBatteryExemption() {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        Analytics.track(AnalyticsEvents.SETUP_BATTERY_EXEMPTION_REQUESTED)
    }

    fun setServiceRunning(running: Boolean) {
        val ctx = getApplication<Application>()
        if (running) AuraForegroundService.start(ctx) else AuraForegroundService.stop(ctx)
        refreshHealth()
        Analytics.track(AnalyticsEvents.SERVICE_TOGGLED, mapOf(AnalyticsEvents.P_RUNNING to running))
    }

    data class LedSettingsState(
        val timeoutMs: Long = 10_000L,
        val brightnessPercent: Int = LedAppearance.DEFAULT_BRIGHTNESS_PERCENT,
        val fadeEnabled: Boolean = false,
    )

    private val _ledSettings = MutableStateFlow(
        LedSettingsState(
            timeoutMs = ShizukuLEDController.ledTimeoutMs,
            brightnessPercent = ShizukuLEDController.ledBrightnessPercent,
            fadeEnabled = ShizukuLEDController.fadeEnabled,
        )
    )
    val ledSettings: StateFlow<LedSettingsState> = _ledSettings

    /** Last LED duration reported to analytics, so a tap that does not move the slider reports nothing. */
    private var trackedTimeoutSeconds: Int? = null

    fun setLedTimeout(ms: Long) {
        val clamped = (ms / 1000).coerceIn(1, 30) * 1000L
        ShizukuLEDController.ledTimeoutMs = clamped
        _ledSettings.value = _ledSettings.value.copy(timeoutMs = clamped)
        viewModelScope.launch { repository.setSetting(SettingsKeys.LED_TIMEOUT_MS, clamped.toString()) }
    }

    /**
     * Reports the LED duration the user settled on, once per finished gesture.
     *
     * The slider calls [setLedTimeout] for every step it passes — measured on the live project on
     * 2026-10-15: 531 events for 9 users, 91 of them inside one minute — and a step crossed during
     * a drag is not a decision. The dashboard reads which duration people keep, so the event is
     * sent when the gesture ends, with the value that was kept.
     */
    fun commitLedTimeout() {
        val seconds = (_ledSettings.value.timeoutMs / 1000).toInt()
        if (seconds == trackedTimeoutSeconds) return
        trackedTimeoutSeconds = seconds
        Analytics.track(
            AnalyticsEvents.LED_DURATION_CHANGED,
            mapOf(AnalyticsEvents.P_SECONDS to seconds),
        )
    }

    /** Dims only the colours Aura sends; HyperOS's own scenes keep their brightness. */
    fun setLedBrightness(percent: Int) {
        val clamped = LedAppearance.clampBrightness(percent)
        ShizukuLEDController.ledBrightnessPercent = clamped
        _ledSettings.value = _ledSettings.value.copy(brightnessPercent = clamped)
        viewModelScope.launch {
            repository.setSetting(SettingsKeys.LED_BRIGHTNESS_PERCENT, clamped.toString())
        }
    }

    /** Last brightness reported to analytics, so a drag sends one value, not every step. */
    private var trackedBrightnessPercent: Int? = null

    fun commitLedBrightness() {
        val percent = _ledSettings.value.brightnessPercent
        if (percent == trackedBrightnessPercent) return
        trackedBrightnessPercent = percent
        Analytics.track(
            AnalyticsEvents.LED_BRIGHTNESS_CHANGED,
            mapOf(AnalyticsEvents.P_PERCENT to percent),
        )
    }

    fun setLedFade(enabled: Boolean) {
        ShizukuLEDController.fadeEnabled = enabled
        _ledSettings.value = _ledSettings.value.copy(fadeEnabled = enabled)
        viewModelScope.launch {
            repository.setBoolSetting(SettingsKeys.LED_FADE_ENABLED, enabled)
        }
        Analytics.track(AnalyticsEvents.LED_FADE_TOGGLED, mapOf(AnalyticsEvents.P_ENABLED to enabled))
    }

    // ---- Persistent reminder (PRD docs/PRD-persistent-reminder.md, Phase 1) ----

    data class ReminderState(
        val enabled: Boolean = false,
        val intervalMs: Long = ReminderConfig.DEFAULT_INTERVAL_MS,
        val durationMs: Long = ReminderConfig.DEFAULT_DURATION_MS,
        val quietStart: String = ReminderConfig.DEFAULT_QUIET_START,
        val quietEnd: String = ReminderConfig.DEFAULT_QUIET_END,
        val quietAllLights: Boolean = ReminderConfig.DEFAULT_QUIET_ALL_LIGHTS,
        val unlockCountsAsSeen: Boolean = ReminderConfig.DEFAULT_UNLOCK_COUNTS_AS_SEEN,
    )

    private val _reminder = MutableStateFlow(ReminderState())
    val reminder: StateFlow<ReminderState> = _reminder

    /** Last reminder interval reported to analytics, so a tap that does not move the slider reports nothing. */
    private var trackedIntervalSeconds: Int? = null

    /** Pushes the current settings to the in-process listener so changes apply immediately. */
    private fun pushReminderToListener(state: ReminderState) {
        AuraNotificationListener.updateReminderConfig(
            ReminderConfig(
                enabled = state.enabled,
                intervalMs = state.intervalMs,
                durationMs = state.durationMs,
                quietStart = state.quietStart,
                quietEnd = state.quietEnd,
                quietAllLights = state.quietAllLights,
                unlockCountsAsSeen = state.unlockCountsAsSeen,
            )
        )
    }

    fun setReminderEnabled(enabled: Boolean) {
        _reminder.value = _reminder.value.copy(enabled = enabled)
        pushReminderToListener(_reminder.value)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBoolSetting(SettingsKeys.REMINDER_ENABLED, enabled)
        }
        Analytics.track(AnalyticsEvents.REMINDER_TOGGLED, mapOf(AnalyticsEvents.P_ENABLED to enabled))
    }

    fun setReminderInterval(ms: Long) {
        val clamped = ReminderInterval.clamp(ms)
        _reminder.value = _reminder.value.copy(intervalMs = clamped)
        pushReminderToListener(_reminder.value)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setSetting(SettingsKeys.REMINDER_INTERVAL_MS, clamped.toString())
        }
    }

    /**
     * Reports the reminder interval the user settled on, once per finished gesture — same defect,
     * same fix as [commitLedTimeout]: this slider produced 520 events for 7 users, 328 of them in
     * one minute, and a value crossed mid-drag is not the interval anybody chose.
     */
    fun commitReminderInterval() {
        val seconds = (_reminder.value.intervalMs / 1000).toInt()
        if (seconds == trackedIntervalSeconds) return
        trackedIntervalSeconds = seconds
        Analytics.track(
            AnalyticsEvents.REMINDER_INTERVAL_CHANGED,
            mapOf(AnalyticsEvents.P_INTERVAL_S to seconds),
        )
    }

    /**
     * Caps how long one reminder loop may run. 0 means "until dismissed", the historical behaviour;
     * the chips are discrete, so each accepted value is one decision and one event.
     */
    fun setReminderDuration(ms: Long) {
        val clamped = ReminderDuration.clamp(ms)
        if (_reminder.value.durationMs == clamped) return
        _reminder.value = _reminder.value.copy(durationMs = clamped)
        pushReminderToListener(_reminder.value)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setSetting(SettingsKeys.REMINDER_DURATION_MS, clamped.toString())
        }
        Analytics.track(
            AnalyticsEvents.REMINDER_DURATION_CHANGED,
            mapOf(AnalyticsEvents.P_SECONDS to (clamped / 1000).toInt()),
        )
    }

    /** Accepts "HH:mm" values only; invalid input keeps the previous stored value. */
    fun setQuietHours(start: String, end: String) {
        val parsedStart = QuietHours.parseHHmm(start) ?: return
        val parsedEnd = QuietHours.parseHHmm(end) ?: return
        val normalizedStart = "%02d:%02d".format(parsedStart / 60, parsedStart % 60)
        val normalizedEnd = "%02d:%02d".format(parsedEnd / 60, parsedEnd % 60)
        _reminder.value = _reminder.value.copy(quietStart = normalizedStart, quietEnd = normalizedEnd)
        pushReminderToListener(_reminder.value)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setSetting(SettingsKeys.REMINDER_QUIET_START, normalizedStart)
            repository.setSetting(SettingsKeys.REMINDER_QUIET_END, normalizedEnd)
        }
        Analytics.track(AnalyticsEvents.REMINDER_QUIET_HOURS_CHANGED)
    }

    /** Whether unlocking the phone counts as seen and stops the reminder for looked-at notifications. */
    fun setReminderUnlockCountsAsSeen(enabled: Boolean) {
        if (_reminder.value.unlockCountsAsSeen == enabled) return
        _reminder.value = _reminder.value.copy(unlockCountsAsSeen = enabled)
        pushReminderToListener(_reminder.value)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBoolSetting(SettingsKeys.REMINDER_UNLOCK_COUNTS_AS_SEEN, enabled)
        }
    }

    /** Whether the quiet-hours window also mutes the arrival light, not only the reminder loop. */
    fun setQuietAllLights(enabled: Boolean) {
        if (_reminder.value.quietAllLights == enabled) return
        _reminder.value = _reminder.value.copy(quietAllLights = enabled)
        pushReminderToListener(_reminder.value)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBoolSetting(SettingsKeys.REMINDER_QUIET_ALL_LIGHTS, enabled)
        }
        Analytics.track(AnalyticsEvents.REMINDER_QUIET_HOURS_CHANGED)
    }

    data class AppInfo(val packageName: String, val label: String)

    val installedApps: List<AppInfo> = run {
        val pm = application.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { ri ->
                val ai = ri.activityInfo.applicationInfo
                val label = ai.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: ai.packageName
                AppInfo(ai.packageName, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun setEnabled(pkg: String, label: String, enabled: Boolean) = viewModelScope.launch {
        val existing = repository.getAppRule(pkg)
        repository.upsertAppRule(existing?.copy(enabled = enabled) ?: AppRule(pkg, label, enabled = enabled))
        Analytics.track(
            AnalyticsEvents.APP_RULE_TOGGLED,
            mapOf(AnalyticsEvents.P_TARGET_PACKAGE to pkg, AnalyticsEvents.P_ENABLED to enabled),
        )
    }

    fun setColor(pkg: String, label: String, color: String) = viewModelScope.launch {
        val existing = repository.getAppRule(pkg)
        repository.upsertAppRule(existing?.copy(defaultColorHex = color) ?: AppRule(pkg, label, defaultColorHex = color))
        Analytics.track(
            AnalyticsEvents.APP_RULE_COLOR_CHANGED,
            mapOf(
                AnalyticsEvents.P_TARGET_PACKAGE to pkg,
                AnalyticsEvents.P_IS_CUSTOM to isCustomColor(color),
            ),
        )
    }

    fun setAnimation(pkg: String, label: String, animationId: String?) = viewModelScope.launch {
        val existing = repository.getAppRule(pkg)
        repository.upsertAppRule(
            existing?.copy(defaultAnimationId = animationId) ?: AppRule(pkg, label, defaultAnimationId = animationId)
        )
        if (animationId != null) {
            Analytics.track(
                AnalyticsEvents.ANIMATION_SELECTED,
                mapOf(
                    AnalyticsEvents.P_ANIMATION_ID to animationId,
                    AnalyticsEvents.P_TARGET_PACKAGE to pkg,
                ),
            )
        }
    }

    fun setSenderParsing(pkg: String, label: String, enabled: Boolean) = viewModelScope.launch {
        val existing = repository.getAppRule(pkg)
        repository.upsertAppRule(
            existing?.copy(senderParsingEnabled = enabled) ?: AppRule(pkg, label, senderParsingEnabled = enabled)
        )
        Analytics.track(
            AnalyticsEvents.SENDER_PARSING_TOGGLED,
            mapOf(AnalyticsEvents.P_TARGET_PACKAGE to pkg, AnalyticsEvents.P_ENABLED to enabled),
        )
    }

    fun addSenderRule(appPkg: String, kind: String, matchKey: String, color: String, animationId: String?) =
        viewModelScope.launch {
            val key = matchKey.trim().lowercase()
            if (key.isBlank()) return@launch
            repository.upsertSenderRule(
                SenderRule(kind = kind, appPackage = appPkg, matchKey = key, colorHex = color, animationId = animationId)
            )
            // The rule name itself is never reported, only the app it belongs to.
            Analytics.track(
                AnalyticsEvents.SENDER_RULE_CREATED,
                mapOf(
                    AnalyticsEvents.P_KIND to kind,
                    AnalyticsEvents.P_TARGET_PACKAGE to appPkg,
                    AnalyticsEvents.P_ANIMATION_ID to animationId,
                ),
            )
            if (animationId != null) {
                Analytics.track(
                    AnalyticsEvents.ANIMATION_SELECTED,
                    mapOf(
                        AnalyticsEvents.P_ANIMATION_ID to animationId,
                        AnalyticsEvents.P_TARGET_PACKAGE to appPkg,
                    ),
                )
            }
        }

    fun deleteSenderRule(rule: SenderRule) = viewModelScope.launch {
        repository.deleteSenderRule(rule.id)
        Analytics.track(
            AnalyticsEvents.SENDER_RULE_DELETED,
            mapOf(AnalyticsEvents.P_KIND to rule.kind, AnalyticsEvents.P_TARGET_PACKAGE to rule.appPackage),
        )
    }

    fun requestShizuku() {
        Analytics.track(
            AnalyticsEvents.SETUP_PRIVILEGE_REQUESTED,
            mapOf(AnalyticsEvents.P_KIND to AnalyticsEvents.KIND_SHIZUKU),
        )
        ShizukuManager.requestPermission()
    }

    private val led = ShizukuLEDController()

    /**
     * What the LED test did, and how many attempts in a row have failed.
     *
     * [lastResult] is `null` until the first test; the streak survives the process (see
     * [LedTestStreak]) because the phone does not change between launches.
     */
    data class LedTestState(
        val streak: Int = 0,
        /**
         * What the user saw, not what the binder replied: `null` until they answer the confirmation
         * prompt. A command the service accepts is not a lit ring (see [testLed]).
         */
        val lastResult: Boolean? = null,
        /** The command was accepted and the card is waiting for "did the ring light up?". */
        val awaitingConfirmation: Boolean = false,
        /** The command never reached the service: a setup failure, not a dark ring to confirm. */
        val commandFailed: Boolean = false,
        /** HyperOS's notification light (`notification_light_pulse`) was off when the test ran. */
        val hyperOsLightOff: Boolean = false,
    ) {
        /** The phone has already answered the question, not the user: see [DeviceSupport]. */
        val conclusive: Boolean get() = DeviceSupport.failuresAreConclusive(streak)
    }

    private val _ledTest =
        MutableStateFlow(LedTestState(streak = LedTestStreak.failuresInARow(application)))
    val ledTest: StateFlow<LedTestState> = _ledTest

    fun testLed() = viewModelScope.launch(Dispatchers.IO) {
        // A grant completed after launch — the root manager's prompt can arrive later than the
        // launch-time probe — has to be seen here, or the button blames a setup the user just
        // finished (issue #5: root enabled on KernelSU Next and the test still answered nothing).
        if (!ShizukuManager.state.value.hasPermission && !RootManager.state.value.available) {
            RootManager.refresh()
        }
        // Read before the attempt: holding the privilege is what makes a failure say something about
        // the phone instead of saying the user has not granted Shizuku yet.
        val privileged = ShizukuManager.state.value.hasPermission || RootManager.state.value.available
        // HyperOS's back light effects gate the ring itself, and the one key Aura can read is the
        // notification pulse it also writes. Captured now so a "no" can name the cause it was tested
        // under instead of guessing at it.
        val hyperOsLightOff = SystemLedManager.isDisabled(getApplication())
        val sent = led.setColor("#ff0000").getOrDefault(false)

        if (!sent) {
            // The command never reached the service: nothing lit up, so there is nothing to confirm.
            // Only an attempt that ran is counted against the phone — counting a test made before the
            // grant is how a working phone would be told it is broken.
            val streak = if (privileged) {
                LedTestStreak.record(getApplication(), success = false)
            } else {
                _ledTest.value.streak
            }
            Analytics.track(
                AnalyticsEvents.SETUP_LED_TEST_RUN,
                mapOf(AnalyticsEvents.P_SUCCESS to false),
            )
            _ledTest.value = LedTestState(
                streak = streak,
                lastResult = false,
                commandFailed = true,
                hyperOsLightOff = hyperOsLightOff,
            )
            return@launch
        }

        // The service accepted the command — that is all a binder reply can say. Whether the ring
        // actually lit is visible only to the person holding the phone, so ask instead of claiming:
        // the old flow turned this reply into "the ring lit up", which is what a user whose HyperOS
        // back light is off saw while nothing happened.
        _ledTest.value = LedTestState(
            streak = _ledTest.value.streak,
            awaitingConfirmation = true,
            hyperOsLightOff = hyperOsLightOff,
        )
    }

    /**
     * The user's answer to the confirmation prompt. The answer *is* the test result: a lit ring
     * resets the failure streak, a dark one adds to it, and neither is inferred from the binder.
     *
     * A dark ring while HyperOS's own notification light is off is not counted against the phone:
     * the OS may simply be refusing to light the hardware, so the attempt says nothing about whether
     * the light service exists.
     */
    fun confirmTestLed(observed: Boolean) {
        val state = _ledTest.value
        if (!state.awaitingConfirmation) return
        // The prompt only exists for a command the service accepted, i.e. an attempt that ran; no
        // second privilege read, which could ignore a real answer if the grant was revoked meanwhile.
        val streak = if (DeviceSupport.answerIsConclusive(observed, state.hyperOsLightOff)) {
            LedTestStreak.record(getApplication(), observed)
        } else {
            state.streak
        }
        _ledTest.value = state.copy(
            streak = streak,
            lastResult = observed,
            awaitingConfirmation = false,
            commandFailed = false,
        )
        Analytics.track(
            AnalyticsEvents.SETUP_LED_TEST_RUN,
            mapOf(AnalyticsEvents.P_SUCCESS to observed),
        )
    }

    // Latest requested preview (color, animation, persistence); null = stop. A StateFlow
    // keeps the newest request, and collectLatest below applies it as soon as the previous
    // command completes, so the light service never receives concurrent or out-of-order commands.
    private val previewRequests = MutableStateFlow<LedPreviewRequest?>(null)

    private data class LedPreviewRequest(
        val color: String,
        val animationId: String? = null,
        val persistent: Boolean = false,
    )

    /**
     * Persistent preview (custom picker / sender rules): previews, then stays lit. The analytics
     * event is sent by the preview worker once the colour settles, not from here.
     */
    fun previewLed(colorHex: String, animationId: String? = null) {
        previewRequests.value = LedPreviewRequest(colorHex, animationId, persistent = true)
    }

    /** Transient preview (default swatches): brief flash, then auto-off. */
    fun flashLed(colorHex: String) {
        previewRequests.value = LedPreviewRequest(colorHex, persistent = false)
        trackPreview(colorHex)
    }

    private fun trackPreview(colorHex: String) {
        Analytics.track(
            AnalyticsEvents.APP_RULE_PREVIEWED,
            mapOf(AnalyticsEvents.P_IS_CUSTOM to isCustomColor(colorHex)),
        )
    }

    /** Turns the preview LED off (e.g. when the color picker is dismissed). */
    fun stopLedPreview() {
        previewRequests.value = null
    }

    private fun logPreviewResult(request: LedPreviewRequest?, result: Result<Boolean>) {
        if (request == null) {
            result.onSuccess { Log.i("AuraVM", "LED preview stopped") }
            result.onFailure { Log.w("AuraVM", "LED preview stop failed", it) }
        } else {
            result.onSuccess { Log.i("AuraVM", "LED preview OK: ${request.color} / ${request.animationId}") }
            result.onFailure {
                Log.w("AuraVM", "LED preview failed for ${request.color} / ${request.animationId}", it)
                val now = System.currentTimeMillis()
                if (now - lastPreviewFailureToast > 2_000L) {
                    lastPreviewFailureToast = now
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(
                            getApplication(),
                            getApplication<Application>().getString(R.string.led_preview_failed),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    @Volatile
    private var lastPreviewFailureToast = 0L

    // ---- Usage analytics (opt-in) and in-app update ----
    // PRD: docs/PRD-usage-analytics-and-updates.md

    data class AnalyticsState(
        val granted: Boolean = false,
        val updateCheckEnabled: Boolean = true,
        /** The support answer currently selected, `null` while the user has not answered. */
        val supportAnswer: String? = null,
    )

    private val _analytics = MutableStateFlow(AnalyticsState())
    val analytics: StateFlow<AnalyticsState> = _analytics

    /**
     * Two states, not five: there is nothing left to wait for. The update action hands the release
     * page to the browser, so Aura never holds the APK, never shows a progress bar, and never
     * needs the install permission.
     */
    enum class UpdatePhase { HIDDEN, AVAILABLE }

    data class UpdateUiState(
        val phase: UpdatePhase = UpdatePhase.HIDDEN,
        val versionName: String = "",
        val notes: String = "",
    )

    private val _update = MutableStateFlow(UpdateUiState())
    val update: StateFlow<UpdateUiState> = _update

    /**
     * The tag the dialog is showing, kept out of the UI state. Every update event has to name the
     * same version: `versionName` drops the `v`, so a funnel broken down by `latest_tag` would
     * show two series for a single release.
     */
    private var pendingTag = ""

    private fun ctx(): Application = getApplication()

    fun refreshAnalyticsState() {
        val context = ctx()
        _analytics.value = AnalyticsState(
            granted = AnalyticsPrefs.isGranted(context),
            updateCheckEnabled = AnalyticsPrefs.isUpdateCheckEnabled(context),
            supportAnswer = AnalyticsPrefs.supportAnswer(context),
        )
    }

    /** Records the answer to the first-run consent screen, or the Settings toggle. */
    fun setAnalyticsEnabled(enabled: Boolean) {
        val context = ctx()
        if (enabled) {
            Analytics.grantConsent(context)
            Analytics.track(AnalyticsEvents.CONSENT_GRANTED)
            trackLanguageStepOnce()
        } else {
            Analytics.track(AnalyticsEvents.CONSENT_DECLINED)
            Analytics.revokeConsent(context)
        }
        refreshAnalyticsState()
    }

    fun setUpdateCheckEnabled(enabled: Boolean) {
        val context = ctx()
        AnalyticsPrefs.setUpdateCheckEnabled(context, enabled)
        // Turning the check off must also stop the background job: the setting promises no
        // request at all, not merely no request while a screen is open.
        UpdateScheduler.sync(context)
        refreshAnalyticsState()
        if (enabled) checkForUpdate()
    }

    /** The language step happens before the consent screen, so it is reported once consent exists. */
    private fun trackLanguageStepOnce() {
        val context = ctx()
        if (!AnalyticsPrefs.isGranted(context)) return
        val language = LanguageManager.getSavedLanguage(context) ?: return
        Analytics.trackSetupOnce(
            context,
            AnalyticsEvents.SETUP_LANGUAGE_SELECTED,
            mapOf(AnalyticsEvents.P_LANGUAGE to language),
        )
    }

    /**
     * Asks GitHub for the latest release, at most once a day (and never when the user
     * disabled the check). Failures are silent: the owner sees them in the log, the user
     * sees nothing.
     */
    fun checkForUpdate() {
        val context = ctx()
        if (!AnalyticsPrefs.isUpdateCheckEnabled(context)) return
        val now = System.currentTimeMillis()
        // One request a day at most: screens can recompose freely.
        if (!UpdatePolicy.shouldCheck(now, AnalyticsPrefs.lastUpdateCheckMs(context))) return
        viewModelScope.launch(Dispatchers.IO) {
            val installed = installedVersionName()
            when (val result = UpdateChecker.check(installed, installed)) {
                is CheckResult.UpToDate -> {
                    AnalyticsPrefs.setLastUpdateCheckMs(context, now)
                    // Nothing left to announce: drop the version the background check had been
                    // holding and the notification the user might still be keeping in the shade.
                    UpdateCache.clear(context)
                    Analytics.track(
                        AnalyticsEvents.UPDATE_CHECK_RESULT,
                        mapOf(AnalyticsEvents.P_RESULT to "up_to_date"),
                    )
                }

                is CheckResult.Failed -> {
                    // Throttled too, so a broken network cannot turn every launch into a request.
                    AnalyticsPrefs.setLastUpdateCheckMs(context, now)
                    UpdateChecker.logFailure(result.reason)
                }

                is CheckResult.UpdateAvailable -> {
                    val decision = UpdatePolicy.decide(
                        nowMs = now,
                        lastCheckMs = AnalyticsPrefs.lastUpdateCheckMs(context),
                        lastPromptMs = AnalyticsPrefs.lastPromptMs(context),
                        dismissedTag = AnalyticsPrefs.dismissedTag(context),
                        latestTag = result.tag,
                    )
                    AnalyticsPrefs.setLastUpdateCheckMs(context, now)
                    Analytics.track(
                        AnalyticsEvents.UPDATE_CHECK_RESULT,
                        mapOf(
                            AnalyticsEvents.P_RESULT to "update_available",
                            AnalyticsEvents.P_LATEST_TAG to result.tag,
                        ),
                    )
                    if (decision.shouldPrompt) {
                        pendingTag = result.tag
                        AnalyticsPrefs.setLastPromptMs(context, now)
                        _update.value = UpdateUiState(
                            phase = UpdatePhase.AVAILABLE,
                            versionName = result.versionName,
                            notes = result.notes,
                        )
                        Analytics.track(
                            AnalyticsEvents.UPDATE_PROMPT_SHOWN,
                            mapOf(AnalyticsEvents.P_LATEST_TAG to result.tag),
                        )
                        // The user is reading the dialog: the notification for this tag has done its
                        // job, and the tag is spent — being told twice about one version is nagging.
                        AnalyticsPrefs.setNotifiedTag(context, result.tag)
                        UpdateNotifier.cancel(context)
                    }
                }
            }
        }
    }

    /**
     * Shows the update screen for the version the background check announced, when its notification
     * is tapped. The record comes from preferences, not from a fresh GitHub request: the tap has to
     * work on a plane, and a failed round trip would leave the user staring at the app list.
     */
    fun showPendingUpdate() {
        val context = ctx()
        val pending = UpdateCache.load(context)
        val installed = installedVersionName()
        if (pending == null || !VersionComparison.isNewer(installed, pending.tag)) {
            // Stale record (the version got installed in the meantime): the notification pointing at
            // it is misleading too, so both go.
            UpdateCache.clear(context)
            return
        }
        pendingTag = pending.tag
        _update.value = UpdateUiState(
            phase = UpdatePhase.AVAILABLE,
            versionName = pending.versionName,
            notes = pending.notes,
        )
        Analytics.track(
            AnalyticsEvents.UPDATE_NOTIFICATION_TAPPED,
            mapOf(AnalyticsEvents.P_LATEST_TAG to pending.tag),
        )
    }

    /**
     * Hands the release page to the browser, which downloads and installs the APK itself.
     *
     * This is why the manifest asks for no install permission at all: the browser or file manager
     * that installed Aura in the first place already holds the "install unknown apps" grant, so
     * the same app stays in the install path instead of a second one being added to it (see
     * `UpdateActionTest`, which refuses the permission and the provider back in).
     */
    fun startUpdate() {
        Analytics.track(
            AnalyticsEvents.UPDATE_PROMPT_ACCEPTED,
            mapOf(AnalyticsEvents.P_LATEST_TAG to pendingTag),
        )
        openReleasePage()
        // The download and the install are the browser's job now: this dialog has nothing left to
        // show, and the notification has nothing left to say.
        UpdateNotifier.cancel(ctx())
        _update.value = UpdateUiState()
    }

    /**
     * The one update action: the release page in a browser. A `startActivity` failure (no browser
     * installed) is said out loud, because a tap that does nothing reads as a broken button.
     */
    fun openReleasePage() {
        val context = ctx()
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE_URL))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            Log.w("AuraVM", "could not open the release page", it)
            Toast.makeText(
                context,
                context.getString(R.string.update_failed),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun dismissUpdateDialog() {
        val context = ctx()
        Analytics.track(
            AnalyticsEvents.UPDATE_PROMPT_POSTPONED,
            mapOf(AnalyticsEvents.P_LATEST_TAG to pendingTag),
        )
        // Closing the dialog means "not this version"; "Later" only postpones.
        AnalyticsPrefs.setDismissedTag(context, "v${_update.value.versionName}")
        // "Not this version" also covers the notification: it must not reappear on its own.
        UpdateNotifier.cancel(context)
        _update.value = UpdateUiState()
    }

    fun postponeUpdate() {
        Analytics.track(
            AnalyticsEvents.UPDATE_PROMPT_POSTPONED,
            mapOf(AnalyticsEvents.P_LATEST_TAG to pendingTag),
        )
        AnalyticsPrefs.setLastPromptMs(ctx(), System.currentTimeMillis())
        _update.value = UpdateUiState()
    }

    fun reportSupportIntent(answer: String) {
        // The choice stays editable, so it is reported only when it actually changes: re-tapping
        // the selected answer must not add a second event for the same opinion.
        if (SupportQuestion.shouldRecord(AnalyticsPrefs.supportAnswer(ctx()), answer)) {
            Analytics.track(AnalyticsEvents.SUPPORT_INTENT, mapOf(AnalyticsEvents.P_ANSWER to answer))
            AnalyticsPrefs.setSupportAnswer(ctx(), answer)
            refreshAnalyticsState()
        }
        // Answering "a donation now" is a request, not a vote: open the page instead of
        // recording an intention the user cannot act on.
        if (SupportQuestion.opensDonationPage(answer)) openDonationPage(AnalyticsEvents.SOURCE_ANSWER)
    }

    /**
     * Opens the Ko-fi page. Not analytics: this works whether or not statistics are enabled.
     *
     * [source] says which of the two places that lead here was used, and it travels twice: in the
     * event (read in PostHog) and in the URL's `utm_content` (read by Ko-fi itself). Nothing in the
     * app can observe a donation — the user leaves for a web page — so the tagged URL is the only
     * thing that can ever attribute one, and only when the page's Google Analytics is connected.
     */
    fun openDonationPage(source: String) {
        Analytics.track(
            AnalyticsEvents.SUPPORT_CLICKED,
            mapOf(
                AnalyticsEvents.P_CHANNEL to AnalyticsEvents.CHANNEL_KOFI,
                AnalyticsEvents.P_SOURCE to source,
            ),
        )
        val context = ctx()
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(donationUrl(source)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w("AuraVM", "could not open the donation page", it) }
    }

    /**
     * Opens the GitHub repository, which is where a star can be given.
     *
     * A download is counted on a page nobody looks at; a star is the first thing the next visitor
     * checks. The update dialog is the one screen every updating user has in front of them, so the
     * ask goes there — once, as a quiet text button, and never as a second dialog.
     */
    fun openGitHubRepo() {
        Analytics.track(
            AnalyticsEvents.STAR_CLICKED,
            mapOf(AnalyticsEvents.P_CHANNEL to AnalyticsEvents.CHANNEL_GITHUB),
        )
        val context = ctx()
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w("AuraVM", "could not open the GitHub repository", it) }
    }

    private fun installedVersionName(): String = runCatching {
        ctx().packageManager.getPackageInfo(ctx().packageName, 0).versionName.orEmpty()
    }.getOrDefault("")

    init {
        refreshAnalyticsState()
        trackLanguageStepOnce()
        // Setup-funnel steps observed after the fact: notification access, autostart and the
        // battery exemption are granted in system screens, so Aura reports the result the first
        // time it sees it instead of polling.
        viewModelScope.launch {
            NotificationListenerState.connected.collect { connected ->
                if (connected) {
                    Analytics.trackSetupOnce(getApplication(), AnalyticsEvents.SETUP_NOTIFICATION_ACCESS_GRANTED)
                }
            }
        }
        viewModelScope.launch {
            ShizukuManager.state.collect { state ->
                // Shizuku can come up (or be granted) long after this ViewModel was built, and the
                // badge on the settings gear reads the privilege from that state: recompute it here
                // or the gear keeps claiming something is missing that was fixed minutes ago.
                refreshSetupState()
                if (state.hasPermission) {
                    Analytics.trackSetupOnce(
                        getApplication(),
                        AnalyticsEvents.SETUP_PRIVILEGE_GRANTED,
                        mapOf(AnalyticsEvents.P_KIND to AnalyticsEvents.KIND_SHIZUKU),
                        flag = AnalyticsEvents.SETUP_PRIVILEGE_GRANTED + "_" + AnalyticsEvents.KIND_SHIZUKU,
                    )
                }
            }
        }
        viewModelScope.launch {
            RootManager.state.collect { state ->
                // Same reason as Shizuku above: the badge waits for this answer.
                refreshSetupState()
                if (state.available) {
                    Analytics.trackSetupOnce(
                        getApplication(),
                        AnalyticsEvents.SETUP_PRIVILEGE_GRANTED,
                        mapOf(AnalyticsEvents.P_KIND to AnalyticsEvents.KIND_ROOT),
                        flag = AnalyticsEvents.SETUP_PRIVILEGE_GRANTED + "_" + AnalyticsEvents.KIND_ROOT,
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            RootManager.refresh()
            refreshSystemLed()
        }
        refreshSystemLed()
        refreshHealth()
        viewModelScope.launch(Dispatchers.IO) {
            val ms = repository.getSetting(SettingsKeys.LED_TIMEOUT_MS, "10000").toLongOrNull() ?: 10_000L
            val clamped = (ms / 1000).coerceIn(1, 30) * 1000L
            val brightness = repository.getSetting(
                SettingsKeys.LED_BRIGHTNESS_PERCENT,
                LedAppearance.DEFAULT_BRIGHTNESS_PERCENT.toString(),
            ).toIntOrNull() ?: LedAppearance.DEFAULT_BRIGHTNESS_PERCENT
            val fade = repository.getBoolSetting(SettingsKeys.LED_FADE_ENABLED, false)
            ShizukuLEDController.ledTimeoutMs = clamped
            ShizukuLEDController.ledBrightnessPercent = LedAppearance.clampBrightness(brightness)
            ShizukuLEDController.fadeEnabled = fade
            _ledSettings.value = LedSettingsState(
                timeoutMs = clamped,
                brightnessPercent = LedAppearance.clampBrightness(brightness),
                fadeEnabled = fade,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val enabled = repository.getBoolSetting(SettingsKeys.REMINDER_ENABLED, false)
            val intervalMs = repository.getSetting(
                SettingsKeys.REMINDER_INTERVAL_MS,
                ReminderConfig.DEFAULT_INTERVAL_MS.toString(),
            ).toLongOrNull() ?: ReminderConfig.DEFAULT_INTERVAL_MS
            val durationMs = repository.getSetting(
                SettingsKeys.REMINDER_DURATION_MS,
                ReminderConfig.DEFAULT_DURATION_MS.toString(),
            ).toLongOrNull() ?: ReminderConfig.DEFAULT_DURATION_MS
            val quietStart = repository.getSetting(SettingsKeys.REMINDER_QUIET_START, ReminderConfig.DEFAULT_QUIET_START)
            val quietEnd = repository.getSetting(SettingsKeys.REMINDER_QUIET_END, ReminderConfig.DEFAULT_QUIET_END)
            val quietAllLights = repository.getBoolSetting(
                SettingsKeys.REMINDER_QUIET_ALL_LIGHTS,
                ReminderConfig.DEFAULT_QUIET_ALL_LIGHTS,
            )
            val unlockCountsAsSeen = repository.getBoolSetting(
                SettingsKeys.REMINDER_UNLOCK_COUNTS_AS_SEEN,
                ReminderConfig.DEFAULT_UNLOCK_COUNTS_AS_SEEN,
            )
            _reminder.value = ReminderState(
                enabled = enabled,
                intervalMs = ReminderInterval.clamp(intervalMs),
                durationMs = ReminderDuration.clamp(durationMs),
                quietStart = quietStart,
                quietEnd = quietEnd,
                quietAllLights = quietAllLights,
                unlockCountsAsSeen = unlockCountsAsSeen,
            )
        }
        // Single serialized worker for previews. collectLatest cancels the pending settle
        // whenever a new color arrives, and re-applies the settled color with a long
        // duration once the user stops changing it for a beat.
        viewModelScope.launch(Dispatchers.IO) {
            previewRequests.collectLatest { request ->
                if (request == null) {
                    logPreviewResult(null, led.stopPreview())
                } else if (request.animationId != null) {
                    logPreviewResult(request, led.startAnimation(request.animationId, request.color))
                } else if (request.persistent) {
                    logPreviewResult(request, led.previewColor(request.color))
                    delay(SETTLE_DEBOUNCE_MS)
                    if (previewRequests.value == request) {
                        // The colour the user stopped on is the one they chose; the picker previews
                        // every step of a drag, and a step is not a choice (539 preview events for
                        // 27 users, 101 of them in one day for one user). Emitting here reports the
                        // settle, and `collectLatest` already guarantees one settle per gesture.
                        trackPreview(request.color)
                        logPreviewResult(request, led.settleColor(request.color))
                    }
                } else {
                    logPreviewResult(request, led.flashColor(request.color))
                }
            }
        }
    }

    private companion object {
        const val RELEASES_PAGE_URL = "https://github.com/tgvdufuture/Aura/releases/latest"
        const val REPO_URL = "https://github.com/tgvdufuture/Aura"
        const val DONATION_URL = "https://ko-fi.com/tgvdufuture"

        /**
         * The donation page, tagged so a donation can be attributed at all.
         *
         * Aura has no way to see a completed donation: Ko-fi is a web page the user leaves for, and
         * the app never learns what happens there. The URL is the only channel left, and it names
         * the app, the release flow and the exact placement (`utm_content` = the same `source` the
         * `support_clicked` event carries). Ko-fi reads those back in its own dashboard once the
         * page's Google Analytics is connected — without that step the tags change nothing.
         */
        fun donationUrl(source: String): String =
            "$DONATION_URL?utm_source=aura_app&utm_medium=in_app&utm_campaign=donation&utm_content=$source"
    }
}

/**
 * Where the dot on the Settings gear sits.
 *
 * Its centre, in dp, measured from the top-end corner of the 48 dp touch target: a negative x is to
 * the left of that corner, a positive y below its top edge. [BADGE_SIZE_DP] is its diameter. These
 * are the numbers chosen with `docs/design/settings-badge.html`, a life-size mock of this bar —
 * open it there to pick another spot instead of nudging these by eye.
 */
private const val BADGE_CENTRE_X_DP = -16.8f
private const val BADGE_CENTRE_Y_DP = 11.9f
private const val BADGE_SIZE_DP = 7.5f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onOpenSettings: () -> Unit,
    /** Opens Settings **on the support question**, for the banner above the app list. */
    onOpenSupportQuestion: () -> Unit,
    viewModel: MainViewModel = viewModel(),
) {
    val appRules by viewModel.appRules.collectAsState()
    val senderRules by viewModel.senderRules.collectAsState()
    val update by viewModel.update.collectAsState()
    val listenerConnected by viewModel.listenerConnected.collectAsState()
    val systemLed by viewModel.systemLed.collectAsState()
    val health by viewModel.health.collectAsState()
    val analytics by viewModel.analytics.collectAsState()

    val rulesByApp = remember(senderRules) { senderRules.groupBy { it.appPackage } }

    // The privilege and the battery exemption are granted in system screens, so the state behind the
    // badge is stale by design until we look again: same refresh-on-resume the Settings cards use.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSetupState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Whether Settings is owed something, and how badly — see SettingsAttention.kt for which state
    // sits on which side of "important".
    val attention = settingsAttention(
        AttentionInputs(
            notificationAccess = listenerConnected,
            privilege = systemLed.canControl,
            batteryExempt = health.batteryExempt,
            analyticsGranted = analytics.granted,
            supportAnswer = analytics.supportAnswer,
            autostartBlocked = health.autostart == AutostartWatch.State.BLOCKED,
        ),
    )

    // The support question has only ever lived in Settings, which means the users who most need it
    // — the ones who never open Settings — were exactly the ones never asked. Offered here, once,
    // to those who have not answered; gone for good once they have. "Later" is a decision about
    // this session and is deliberately not persisted: a stored dismissal would be a "no thanks"
    // nobody gave. See SupportQuestion.shouldOfferOnAppList.
    var supportLater by rememberSaveable { mutableStateOf(false) }
    val offerSupport = SupportQuestion.shouldOfferOnAppList(
        consentGranted = analytics.granted,
        answer = analytics.supportAnswer,
        dismissed = supportLater,
    )

    LaunchedEffect(Unit) {
        Analytics.screen("main")
        // Throttled to one GitHub request per day inside the ViewModel.
        viewModel.checkForUpdate()
    }

    var searchQuery by remember { mutableStateOf("") }
    // A phone Aura cannot drive: known from the family before any setup, or proven by the LED test
    // itself (see DeviceSupport). The list stays browsable, but nothing here will ever light up, and
    // the empty state below would promise the opposite.
    val ledTest by viewModel.ledTest.collectAsState()
    val unsupportedDevice =
        DeviceSupport.shouldWarn(Build.MANUFACTURER, Build.BRAND, ledTest.streak)
    val filteredApps = remember(viewModel.installedApps, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) viewModel.installedApps
        else viewModel.installedApps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    // The dot is the only part of this screen a screen reader cannot see, so the
                    // gear says what it found — including the severity, not just the count.
                    // The count announced is the count of the level being announced: saying "3 to
                    // fix" when one of the three is merely worth a look would be the label lying.
                    val description = when (attention.level) {
                        AttentionLevel.IMPORTANT ->
                            stringResource(R.string.settings_attention_important, attention.important)
                        AttentionLevel.INFO ->
                            stringResource(R.string.settings_attention_info, attention.info)
                        null -> stringResource(R.string.settings)
                    }
                    // Hand-placed rather than a BadgedBox: the framework pins its badge to the very
                    // corner of the touch target, against the edge of the screen and a dozen dp off
                    // the gear's own ink, where it reads as belonging to the bar and not the icon.
                    Box {
                        IconButton(onClick = onOpenSettings) {
                            Icon(painterResource(R.drawable.ic_settings), contentDescription = description)
                        }
                        if (attention.level != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    // This offset moves the dot's own top-end corner, so the centre
                                    // above is what the constants mean and what the tool reports.
                                    .offset(
                                        x = (BADGE_CENTRE_X_DP + BADGE_SIZE_DP / 2f).dp,
                                        y = (BADGE_CENTRE_Y_DP - BADGE_SIZE_DP / 2f).dp,
                                    )
                                    .size(BADGE_SIZE_DP.dp)
                                    .background(
                                        color = when (attention.level) {
                                            AttentionLevel.IMPORTANT -> MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (unsupportedDevice) {
                item { CompatibilityNotice() }
            }
            // Below the compatibility notice and not above it: a phone Aura cannot drive is owed
            // the fact before it is asked for anything.
            if (offerSupport) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SupportInviteBanner(
                            onAnswerQuestion = onOpenSupportQuestion,
                            onDonate = { viewModel.openDonationPage(AnalyticsEvents.SOURCE_INVITE) },
                        )
                        TextButton(
                            onClick = { supportLater = true },
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) {
                            Text(stringResource(R.string.later))
                        }
                    }
                }
            }
            item { Text(stringResource(R.string.section_applications), style = MaterialTheme.typography.titleMedium) }
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // Two different empties: "nothing matches that name" and "nothing is lit yet". The
            // second one is the app's real activation moment, so it says what to do about it — but
            // only where the promise holds: on a phone Aura cannot drive, the notice above is the
            // truthful message and "the LED lights the moment it notifies" would be a lie.
            if (searchQuery.isNotBlank() && filteredApps.isEmpty()) {
                item { EmptyState(title = stringResource(R.string.no_apps_found)) }
            } else if (searchQuery.isBlank() && appRules.none { it.enabled } && !unsupportedDevice) {
                item {
                    EmptyState(
                        title = stringResource(R.string.empty_no_enabled_title),
                        body = stringResource(R.string.empty_no_enabled_hint),
                    )
                }
            }
            items(filteredApps) { app ->
                val rule = appRules.firstOrNull { it.packageName == app.packageName }
                AppRuleCard(
                    app = app,
                    rule = rule,
                    senderRules = rulesByApp[app.packageName].orEmpty(),
                    onToggle = { viewModel.setEnabled(app.packageName, app.label, it) },
                    onColor = { viewModel.setColor(app.packageName, app.label, it) },
                    onAnimation = { viewModel.setAnimation(app.packageName, app.label, it) },
                    onPreviewAnimation = { color, anim -> viewModel.previewLed(color, anim) },
                    onFlashColor = { viewModel.flashLed(it) },
                    onPreviewColor = { viewModel.previewLed(it) },
                    onStopPreview = viewModel::stopLedPreview,
                    onSenderParsing = { viewModel.setSenderParsing(app.packageName, app.label, it) },
                    onAddSender = { kind, name, color, anim ->
                        viewModel.addSenderRule(app.packageName, kind, name, color, anim)
                    },
                    onPreviewSender = { color, anim -> viewModel.previewLed(color, anim) },
                    onDeleteSender = viewModel::deleteSenderRule,
                )
            }
        }
    }

    UpdateDialog(
        state = update,
        onUpdate = viewModel::startUpdate,
        onStar = viewModel::openGitHubRepo,
        onLater = viewModel::postponeUpdate,
        onDismiss = viewModel::dismissUpdateDialog,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentLanguage: String,
    onLanguageChange: (String) -> Unit,
    themeMode: String,
    onThemeChange: (String) -> Unit,
    onBack: () -> Unit,
    onReviewPrivacy: () -> Unit,
    /**
     * Set by the app-list banner's "answer the question" action: Settings opens **on the question**
     * instead of at the top. The gear sets it false, so the two entry points stay different.
     */
    focusSupport: Boolean = false,
    viewModel: MainViewModel = viewModel(),
) {
    val shizuku by viewModel.shizuku.collectAsState()
    val root by viewModel.root.collectAsState()
    val systemLed by viewModel.systemLed.collectAsState()
    val health by viewModel.health.collectAsState()
    val ledSettings by viewModel.ledSettings.collectAsState()
    val listenerConnected by viewModel.listenerConnected.collectAsState()
    val reminder by viewModel.reminder.collectAsState()
    val analytics by viewModel.analytics.collectAsState()
    val ledTest by viewModel.ledTest.collectAsState()

    LaunchedEffect(Unit) { Analytics.screen("settings") }

    // A link to the form, not to a screen: the question card sits below six other cards, so opening
    // Settings at the top leaves the user hunting for the thing they asked for. On the device the
    // card is not merely low on the list — from the top of it, not one pixel of the card is on screen.
    //
    // Scrolled by index rather than asked to bring itself into view: a `LazyColumn` never composes
    // an item that is off screen, so a `bringIntoViewRequester` on the card is attached to nothing
    // and the request is dropped in silence. That is how the first version of this link shipped —
    // it compiled, it ran, and it landed the user at the top of Settings. Waiting for the first
    // layout instead of guessing a delay: the question is the list's last item, so the count the
    // list reports is the index to scroll to.
    val listState = rememberLazyListState()
    LaunchedEffect(focusSupport) {
        if (focusSupport) {
            val lastIndex = snapshotFlow { listState.layoutInfo.totalItemsCount }
                .first { it > 0 } - 1
            listState.scrollToItem(lastIndex)
        }
    }

    // Settings is a screen of the app, not a second app: without this the system Back button
    // finishes the activity, which reads as Aura quitting rather than as going back.
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AppearanceCard(
                    currentLanguage = currentLanguage,
                    onLanguageChange = onLanguageChange,
                    themeMode = themeMode,
                    onThemeChange = onThemeChange,
                )
            }
            item {
                ShizukuCard(
                    shizuku,
                    root,
                    ledTest,
                    onRequest = viewModel::requestShizuku,
                    onTest = viewModel::testLed,
                    onConfirm = viewModel::confirmTestLed,
                )
            }
            item {
                SystemLedCard(
                    state = systemLed,
                    onToggle = viewModel::setSystemLedDisabled,
                    onRefresh = viewModel::refreshSystemLed,
                )
            }
            item {
                LedCard(
                    timeoutMs = ledSettings.timeoutMs,
                    brightnessPercent = ledSettings.brightnessPercent,
                    fadeEnabled = ledSettings.fadeEnabled,
                    onTimeoutChange = viewModel::setLedTimeout,
                    onTimeoutCommit = viewModel::commitLedTimeout,
                    onBrightnessChange = viewModel::setLedBrightness,
                    onBrightnessCommit = viewModel::commitLedBrightness,
                    onFadeChange = viewModel::setLedFade,
                )
            }
            item {
                ReliabilityCard(
                    state = health,
                    listenerConnected = listenerConnected,
                    onToggleService = viewModel::setServiceRunning,
                    onRequestBattery = viewModel::requestBatteryExemption,
                    onRefresh = viewModel::refreshHealth,
                    onReconnectListener = viewModel::reconnectListener,
                    onOpenAutostart = viewModel::openAutostartSettings,
                )
            }
            item { ReminderCard(
                state = reminder,
                timeoutMs = ledSettings.timeoutMs,
                onToggle = viewModel::setReminderEnabled,
                onIntervalChange = viewModel::setReminderInterval,
                onIntervalCommit = viewModel::commitReminderInterval,
                onDurationChange = viewModel::setReminderDuration,
                onQuietHoursChange = viewModel::setQuietHours,
                onQuietAllLightsChange = viewModel::setQuietAllLights,
                onUnlockCountsAsSeenChange = viewModel::setReminderUnlockCountsAsSeen,
            ) }
            item {
                AnalyticsCard(
                    state = analytics,
                    onAnalyticsToggle = viewModel::setAnalyticsEnabled,
                    onUpdateCheckToggle = viewModel::setUpdateCheckEnabled,
                    onReviewPrivacy = onReviewPrivacy,
                )
            }
            item {
                SupportCard(
                    onDonate = { viewModel.openDonationPage(AnalyticsEvents.SOURCE_CARD) },
                    onStar = viewModel::openGitHubRepo,
                )
            }
            // Asked with consent only (an answer that cannot be sent is not worth asking for),
            // but always editable afterwards: the choice is shown back and can be changed.
            if (analytics.granted) {
                item {
                    SupportQuestionCard(
                        currentAnswer = analytics.supportAnswer,
                        onAnswer = viewModel::reportSupportIntent,
                    )
                }
            }
        }
    }
}

/**
 * First-run explanation of what Aura may report. Shown once, after the language picker and
 * before the app itself: both answers are one tap away and the statistics switch starts off.
 */
@Composable
fun ConsentScreen(
    updateCheckEnabledInitially: Boolean,
    onDone: (analyticsEnabled: Boolean, updateCheckEnabled: Boolean) -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    var updateCheckEnabled by remember { mutableStateOf(updateCheckEnabledInitially) }
    var showDetails by remember { mutableStateOf(false) }

    // Re-opened from Settings, this screen is a sub-screen: Back returns to the settings list, the
    // same thing the "Fermer" button does. Without this the press fell through to the activity and
    // Aura looked like it was quitting. On first run there is nothing to go back to, so Back keeps
    // its default meaning — leaving the app — and the choice is asked again next launch.
    BackHandler(enabled = onCancel != null) { onCancel?.invoke() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // Android 15+ draws edge to edge, so content would otherwise sit under the system bars.
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp),
    ) {
        // A friendly face on a serious screen, and it makes no claim.
        AuraMascot(mood = MascotMood.JOY, size = 72.dp)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            stringResource(R.string.consent_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.consent_lead),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Why this screen exists at all: the app is funded by donations, not by data.
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            stringResource(R.string.consent_funding),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )

        // Two labelled points instead of one dense paragraph: the promise and its limit are
        // what the user has to be able to read at a glance.
        Spacer(modifier = Modifier.height(22.dp))
        ConsentPoint(
            label = stringResource(R.string.consent_point_sent_label),
            body = stringResource(R.string.consent_point_sent_body),
            accent = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(14.dp))
        ConsentPoint(
            label = stringResource(R.string.consent_point_never_label),
            body = stringResource(R.string.consent_point_never_body),
            accent = MaterialTheme.colorScheme.outline,
        )

        Spacer(modifier = Modifier.height(6.dp))
        TextButton(
            onClick = { showDetails = !showDetails },
            contentPadding = PaddingValues(0.dp),
        ) {
            Text(
                stringResource(
                    if (showDetails) R.string.consent_details_hide else R.string.consent_details_show
                )
            )
        }
        if (showDetails) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                stringResource(R.string.consent_details),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(18.dp))

        // A separate network feature, deliberately outside the privacy choice above.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.consent_update_label),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Switch(checked = updateCheckEnabled, onCheckedChange = { updateCheckEnabled = it })
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            stringResource(R.string.consent_update_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(28.dp))
        Button(
            onClick = { onDone(true, updateCheckEnabled) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.consent_accept))
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = { onDone(false, updateCheckEnabled) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.consent_decline))
        }
        if (onCancel != null) {
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = onCancel,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(
                    stringResource(R.string.consent_close),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * One labelled point of the promise, marked by a dot so the two points read as a pair at a
 * glance instead of as two more paragraphs.
 */
@Composable
private fun ConsentPoint(label: String, body: String, accent: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AnalyticsCard(
    state: MainViewModel.AnalyticsState,
    onAnalyticsToggle: (Boolean) -> Unit,
    onUpdateCheckToggle: (Boolean) -> Unit,
    onReviewPrivacy: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.analytics_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.analytics_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.analytics_enable), modifier = Modifier.weight(1f))
                Switch(checked = state.granted, onCheckedChange = onAnalyticsToggle)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.analytics_update_check), modifier = Modifier.weight(1f))
                Switch(checked = state.updateCheckEnabled, onCheckedChange = onUpdateCheckToggle)
            }
            Text(
                stringResource(R.string.consent_update_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                stringResource(R.string.consent_point_sent_label),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                stringResource(R.string.consent_point_sent_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.consent_point_never_label),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                stringResource(R.string.consent_point_never_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.analytics_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onReviewPrivacy,
                contentPadding = PaddingValues(0.dp),
            ) { Text(stringResource(R.string.analytics_review_screen)) }
        }
    }
}

/**
 * The full-screen notice for a phone Aura cannot drive, shown once, after the privacy screen.
 *
 * Only a device *positively identified* outside the Xiaomi family reaches it ([DeviceSupport]); an
 * unknown identity never does, and a Xiaomi-family phone never does. It says what the phone cannot
 * do rather than claiming something failed: nothing is broken, the app opens, there is simply no
 * light to drive. The single action is "continue anyway", so a phone that would in fact work — a
 * rebranded device, a HyperOS port — is never locked out and its LED test still reaches PostHog.
 */
@Composable
fun CompatibilityScreen(onContinue: () -> Unit) {
    // Nothing to go back to on first run, so Back does exactly what the single visible action does.
    // A screen whose only exit is a button is a trap; the two Back defects of 2026-10-14 are why.
    BackHandler { onContinue() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp),
    ) {
        // The disappointed face, not the puzzled one: this is bad news about the phone, and the
        // mascot never wears the face of good news for it (see MascotMood).
        AuraMascot(mood = MascotMood.OH, size = 72.dp)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            stringResource(R.string.compat_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.compat_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // The one actionable thing on this screen: which phones actually work.
        Spacer(modifier = Modifier.height(22.dp))
        ConsentPoint(
            label = stringResource(R.string.compat_works_label),
            body = stringResource(R.string.compat_works_body),
            accent = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.height(22.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(18.dp))
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.compat_continue))
        }
    }
}

/**
 * The one honest thing to say on a phone Aura cannot drive.
 *
 * The only LED backend is the HyperOS light service, so on any other device family every command
 * fails — the v0.6.0 data is unambiguous: 12 LED tests run outside the family, 12 failures, and not
 * a single `led_emitted`. Saying it here costs one band and spares the user the Shizuku setup they
 * would otherwise do for nothing. Non-blocking and not dismissible: it is a fact about the phone.
 */
@Composable
private fun CompatibilityNotice() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuraMascot(mood = MascotMood.OH, size = 64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.compat_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.compat_body), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * Empty states. A tinted band, the mascot asking its question, and words that say what to do — the
 * list below is the answer to the question this asks.
 */
@Composable
private fun EmptyState(title: String, body: String? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AuraMascot(mood = MascotMood.WHAT, size = 92.dp)
            Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * The support ask on the app list, where the users who never open Settings can see it at all.
 *
 * Kept to three lines and two actions, and not the question card itself: on the device that card
 * measured **446 dp — 53 % of a 1268x2756 screen — and pushed every app in the list below the
 * fold**, so the first thing Aura showed was a request for money and nothing of what it does. Its
 * size is not its text but its four answer chips, whose labels are long enough to stack one per row
 * (~48 dp each), so a discreet banner cannot carry them and the question stays in Settings, the
 * only place an answer can be given and changed.
 *
 * The first version of this banner had a donation button and nothing else, which defeated its
 * reason for existing: it is here to reach the users who never open Settings, and a banner that
 * only sells a donation leaves exactly those users unasked. The question therefore comes first, and
 * the donation stays one quiet tap away.
 *
 * The copy is the Settings card's own, so the two never drift; only the star ask is left out, which
 * belongs to users who have already decided to keep the app.
 */
@Composable
private fun SupportInviteBanner(onAnswerQuestion: () -> Unit, onDonate: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.support_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.support_intro), style = MaterialTheme.typography.bodyMedium)
            // Opens the question itself, scrolled into view in Settings — see SettingsScreen's
            // `focusSupport`. A link that landed at the top of Settings and left the user hunting
            // for the card would be a link to a screen, not to the form.
            Button(onClick = onAnswerQuestion) { Text(stringResource(R.string.support_open_question)) }
            // The donation remains available here, quieter: it is the support path that exists
            // today, and the question's own "make a donation" answer leads to the same page.
            TextButton(onClick = onDonate) { Text(stringResource(R.string.support_donate)) }
        }
    }
}

/**
 * Support card, always available: Aura is funded by donations today, so the donation path is the
 * primary action here rather than something mentioned in passing.
 */
@Composable
private fun SupportCard(onDonate: () -> Unit, onStar: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.support_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.support_intro), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onDonate) { Text(stringResource(R.string.support_donate)) }
            // The star asked for in the update dialog, given a home that does not depend on a
            // pending update: only users who are a version behind ever see that dialog, and a star
            // is what the next visitor to the repository checks first. Quieter than the donation on
            // purpose — it costs nothing and buys nothing.
            TextButton(
                onClick = onStar,
                contentPadding = PaddingValues(0.dp),
            ) { Text(stringResource(R.string.star_repo)) }
        }
    }
}

/**
 * Question about how users would support the project. The offer is listed first: asking "would you
 * pay?" with nothing on screen cannot separate "no interest" from "nothing to buy".
 *
 * The answer is a selection, not a one-shot vote: the current choice stays highlighted and any
 * chip can be tapped again to change it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupportQuestionCard(
    currentAnswer: String?,
    onAnswer: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.support_question), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.support_question_lead),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(R.string.support_funding_title), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.support_funding_items),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.support_offer_title), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.support_offer_items),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.support_offer_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(stringResource(R.string.support_choice_prompt), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SupportQuestion.ANSWERS.forEach { (value, labelRes) ->
                    FilterChip(
                        selected = value == currentAnswer,
                        onClick = { onAnswer(value) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }
            // Say so explicitly: nothing else on screen tells the user the choice is reversible.
            if (currentAnswer != null) {
                Text(
                    stringResource(R.string.support_answer_saved),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UpdateDialog(
    state: MainViewModel.UpdateUiState,
    onUpdate: () -> Unit,
    onStar: () -> Unit,
    onLater: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (state.phase == MainViewModel.UpdatePhase.HIDDEN) return

    val shape = MaterialTheme.shapes.extraLarge
    val title = stringResource(R.string.update_title, state.versionName)
    // The release body is markdown written for a web page; parse it once per version, not per frame.
    val notes = remember(state.notes) { ReleaseNotes.parse(state.notes) }

    Dialog(
        // Tapping outside means "not this version": nothing is running behind this dialog, so
        // closing it is always safe.
        onDismissRequest = onDismiss,
    ) {
        Surface(
            modifier = Modifier.semantics { paneTitle = title },
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.clip(shape)) {
                // The mascot says what this dialog is about before a word is read.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AuraMascot(mood = mascotFor(state.phase), size = 104.dp)
                }

                Column(
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.headlineSmall)

                    if (notes.isNotEmpty()) {
                        Text(
                            stringResource(R.string.update_notes_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Box(modifier = Modifier.heightIn(max = 168.dp)) {
                            Column(
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    // Same height as the mask below: without it the mask would
                                    // dim the last line of every release, for good.
                                    .padding(bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                notes.forEach { note -> ReleaseNoteLine(note) }
                            }
                            // The copy slides under the dialog's own surface: a mask, not a
                            // shadow, and the only thing saying "there is more below" —
                            // without it a long release ends on a half-cut line.
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(20.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, MaterialTheme.colorScheme.surface),
                                        )
                                    ),
                            )
                        }
                    }

                    // The one ask this dialog makes beyond updating. Below the release notes and
                    // above the buttons, so that "Download" stays the obvious action and the ask
                    // still reads as an aside rather than a second decision.
                    TextButton(
                        onClick = onStar,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(stringResource(R.string.star_repo))
                    }

                    // One action, and it leaves the app: the browser downloads the APK and hands
                    // it to Android, so there is no second step Aura could show here.
                    Button(
                        onClick = onUpdate,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.update_download))
                    }

                    TextButton(
                        onClick = onLater,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            stringResource(
                                // `later` and not `update_later`: the same word now dismisses the
                                // support question on the app list too, and one copy for one action
                                // is what the star ask taught (see `star_repo`).
                                R.string.later
                            )
                        )
                    }
                }
            }
        }
    }
}

/** One line of a release body: a heading, a bullet with its drawn dot, or a paragraph. */
@Composable
private fun ReleaseNoteLine(note: ReleaseNotes.Note) {
    when (note.kind) {
        ReleaseNotes.Kind.HEADING -> Text(note.text, style = MaterialTheme.typography.titleSmall)

        ReleaseNotes.Kind.BULLET -> Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .padding(top = 7.dp, end = 8.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
            Text(note.text, style = MaterialTheme.typography.bodyMedium)
        }

        ReleaseNotes.Kind.PARAGRAPH -> Text(
            note.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}


@Composable
private fun reminderDurationLabel(ms: Long): String = when {
    ms == ReminderDuration.UNTIL_DISMISSED ->
        stringResource(R.string.reminder_duration_until_dismissed)
    ms < 60 * 60_000L ->
        stringResource(R.string.reminder_duration_minutes, (ms / 60_000L).toInt())
    else ->
        stringResource(R.string.reminder_duration_hours, (ms / 3_600_000L).toInt())
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(
    state: MainViewModel.ReminderState,
    timeoutMs: Long,
    onToggle: (Boolean) -> Unit,
    onIntervalChange: (Long) -> Unit,
    onIntervalCommit: () -> Unit,
    onDurationChange: (Long) -> Unit,
    onQuietHoursChange: (String, String) -> Unit,
    onQuietAllLightsChange: (Boolean) -> Unit,
    onUnlockCountsAsSeenChange: (Boolean) -> Unit,
) {
    var editingField by remember { mutableStateOf<QuietField?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.reminder_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.reminder_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.reminder_enable), modifier = Modifier.weight(1f))
                Switch(checked = state.enabled, onCheckedChange = onToggle)
            }
            if (state.enabled) {
                Text(
                    stringResource(R.string.reminder_interval, (state.intervalMs / 1000).toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = state.intervalMs.toFloat(),
                    onValueChange = { onIntervalChange(it.toLong()) },
                    // Applied per step (the label follows the thumb), reported once at the end.
                    onValueChangeFinished = onIntervalCommit,
                    valueRange = 5_000f..120_000f,
                    steps = 22,
                )
                // Honest about the interaction the loop enforces: the LED must go dark before the
                // next flash, so a long light duration slows the reminder down.
                if (timeoutMs + ReminderTiming.MIN_OFF_GAP_MS > state.intervalMs) {
                    Text(
                        stringResource(R.string.reminder_interval_limited, (timeoutMs / 1000).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    stringResource(R.string.reminder_duration, reminderDurationLabel(state.durationMs)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReminderDuration.OPTIONS_MS.forEach { option ->
                        FilterChip(
                            selected = state.durationMs == option,
                            onClick = { onDurationChange(option) },
                            label = { Text(reminderDurationLabel(option)) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reminder_unlock_seen), modifier = Modifier.weight(1f))
                    Switch(checked = state.unlockCountsAsSeen, onCheckedChange = onUnlockCountsAsSeenChange)
                }
                Text(
                    stringResource(R.string.reminder_unlock_seen_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(stringResource(R.string.reminder_quiet_hours), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { editingField = QuietField.START }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.reminder_quiet_start) + " · " + state.quietStart)
                    }
                    Text("–")
                    OutlinedButton(onClick = { editingField = QuietField.END }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.reminder_quiet_end) + " · " + state.quietEnd)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reminder_quiet_all_lights), modifier = Modifier.weight(1f))
                    Switch(checked = state.quietAllLights, onCheckedChange = onQuietAllLightsChange)
                }
                Text(
                    when {
                        state.quietStart == state.quietEnd ->
                            stringResource(R.string.reminder_quiet_disabled_hint)
                        state.quietAllLights ->
                            stringResource(R.string.reminder_quiet_all_lights_hint)
                        else -> stringResource(R.string.reminder_quiet_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    editingField?.let { field ->
        val currentValue = if (field == QuietField.START) state.quietStart else state.quietEnd
        val initialMinute = QuietHours.parseHHmm(currentValue)
            ?: if (field == QuietField.START) 23 * 60 else 7 * 60
        val pickerState = rememberTimePickerState(
            initialHour = initialMinute / 60,
            initialMinute = initialMinute % 60,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editingField = null },
            confirmButton = {
                TextButton(onClick = {
                    val picked = "%02d:%02d".format(pickerState.hour, pickerState.minute)
                    if (field == QuietField.START) {
                        onQuietHoursChange(picked, state.quietEnd)
                    } else {
                        onQuietHoursChange(state.quietStart, picked)
                    }
                    editingField = null
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { editingField = null }) { Text(stringResource(R.string.cancel)) }
            },
            title = {
                Text(
                    stringResource(
                        if (field == QuietField.START) R.string.reminder_quiet_start else R.string.reminder_quiet_end
                    )
                )
            },
            text = { TimeInput(state = pickerState) },
        )
    }
}

private enum class QuietField { START, END }

@Composable
private fun ShizukuCard(
    state: ShizukuState,
    root: RootState,
    test: MainViewModel.LedTestState,
    onRequest: () -> Unit,
    onTest: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    val (statusColor, statusTextRes) = when {
        root.available && !state.hasPermission -> Color(0xFF2E7D32) to R.string.root_connected
        !state.alive -> Color(0xFFD32F2F) to R.string.shizuku_reactivate
        !state.hasPermission -> Color(0xFFF57C00) to R.string.shizuku_permission_required
        else -> Color(0xFF2E7D32) to R.string.shizuku_connected
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.shizuku),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(statusColor))
                Text(
                    stringResource(statusTextRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!state.alive && !root.available) {
                Text(
                    stringResource(R.string.shizuku_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.alive && !state.hasPermission && !root.available) {
                Button(onClick = onRequest) { Text(stringResource(R.string.shizuku_request_permission)) }
            }
            if (state.hasPermission || root.available) {
                OutlinedButton(onClick = onTest) { Text(stringResource(R.string.shizuku_test_led)) }
            }
            // What the test did, where the button is. The button used to answer with nothing at all,
            // which is how a phone that cannot work is asked eighty times (the field data, 2026-10-16).
            // A success wins over everything — a phone that lit up once works, whatever the count said
            // before — and the conclusive line wins over a fresh failure, because the phone's answer
            // does not change with the number of attempts.
            when {
                test.awaitingConfirmation -> {
                    Text(
                        stringResource(R.string.shizuku_test_confirm),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onConfirm(true) }) {
                            Text(stringResource(R.string.shizuku_test_confirm_yes))
                        }
                        OutlinedButton(onClick = { onConfirm(false) }) {
                            Text(stringResource(R.string.shizuku_test_confirm_no))
                        }
                    }
                }
                test.lastResult == true -> Text(
                    stringResource(R.string.shizuku_test_ok),
                    style = MaterialTheme.typography.bodySmall,
                )
                // A dark ring under an off HyperOS light is ambiguous, not the phone's verdict: the
                // OS may be refusing to light the hardware. Say that instead of "unsupported".
                test.lastResult == false && test.hyperOsLightOff && !test.commandFailed -> Text(
                    stringResource(R.string.shizuku_test_hyperos_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                test.conclusive -> Text(
                    stringResource(R.string.shizuku_test_unsupported),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                test.lastResult == false -> {
                    Text(
                        stringResource(
                            if (test.commandFailed) R.string.shizuku_test_failed
                            else R.string.shizuku_test_no_light
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!test.commandFailed) {
                        Text(
                            stringResource(R.string.shizuku_test_hyperos_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemLedCard(
    state: MainViewModel.SystemLedState,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.system_led), style = MaterialTheme.typography.titleMedium)
            if (!state.canControl) {
                Text(
                    stringResource(R.string.system_led_shizuku_required),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.system_led_disable), modifier = Modifier.weight(1f))
                    Switch(checked = state.disabled, onCheckedChange = onToggle)
                }
                Text(
                    stringResource(R.string.system_led_scope),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LedCard(
    timeoutMs: Long,
    brightnessPercent: Int,
    fadeEnabled: Boolean,
    onTimeoutChange: (Long) -> Unit,
    onTimeoutCommit: () -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onBrightnessCommit: () -> Unit,
    onFadeChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.led_appearance), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.led_duration, (timeoutMs / 1000).toInt()),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = timeoutMs.toFloat(),
                onValueChange = { onTimeoutChange(it.toLong()) },
                // Applied per step (the LED follows the thumb), reported once at the end.
                onValueChangeFinished = onTimeoutCommit,
                valueRange = 1000f..30000f,
                steps = 28,
            )
            Text(
                stringResource(R.string.led_brightness, brightnessPercent),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = brightnessPercent.toFloat(),
                onValueChange = { onBrightnessChange(it.toInt()) },
                // Applied per step so the preview follows the thumb; reported once at the end.
                onValueChangeFinished = onBrightnessCommit,
                valueRange = LedAppearance.MIN_BRIGHTNESS_PERCENT.toFloat()..
                    LedAppearance.MAX_BRIGHTNESS_PERCENT.toFloat(),
                steps = 8,
            )
            Text(
                stringResource(R.string.led_scope),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.led_fade), modifier = Modifier.weight(1f))
                Switch(checked = fadeEnabled, onCheckedChange = onFadeChange)
            }
        }
    }
}

@Composable
private fun ReliabilityCard(
    state: MainViewModel.HealthState,
    listenerConnected: Boolean,
    onToggleService: (Boolean) -> Unit,
    onRequestBattery: () -> Unit,
    onRefresh: () -> Unit,
    onReconnectListener: () -> Unit,
    onOpenAutostart: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.robustness), style = MaterialTheme.typography.titleMedium)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.service_background), modifier = Modifier.weight(1f))
                Switch(checked = state.serviceRunning, onCheckedChange = onToggleService)
            }
            if (!state.serviceRunning) {
                Text(
                    stringResource(R.string.service_stopped),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (listenerConnected) Color(0xFF2E7D32) else Color(0xFFD32F2F)),
                )
                Text(stringResource(R.string.listener_status), modifier = Modifier.weight(1f))
                Text(
                    stringResource(if (listenerConnected) R.string.listener_connected else R.string.listener_disconnected),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!listenerConnected) {
                TextButton(onClick = onReconnectListener) { Text(stringResource(R.string.listener_reconnect)) }
            }

            if (Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.autostart_title))
                        // What Aura has actually seen the switch do, rather than the value of the
                        // switch: the value is unreadable, the effect is not (see AutostartWatch).
                        Text(
                            stringResource(
                                when (state.autostart) {
                                    AutostartWatch.State.ENABLED -> R.string.autostart_state_enabled
                                    AutostartWatch.State.BLOCKED -> R.string.autostart_state_blocked
                                    AutostartWatch.State.UNKNOWN -> R.string.autostart_state_unknown
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = when (state.autostart) {
                                AutostartWatch.State.ENABLED -> Color(0xFF2E7D32)
                                AutostartWatch.State.BLOCKED -> MaterialTheme.colorScheme.error
                                AutostartWatch.State.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    TextButton(onClick = onOpenAutostart) { Text(stringResource(R.string.autostart_open)) }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.battery_title))
                    Text(
                        stringResource(
                            if (state.batteryExempt) R.string.battery_excluded
                            else R.string.battery_optimization_warning
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.batteryExempt) Color(0xFF2E7D32)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!state.batteryExempt) {
                    TextButton(onClick = onRequestBattery) { Text(stringResource(R.string.battery_exclude)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppRuleCard(
    app: MainViewModel.AppInfo,
    rule: AppRule?,
    senderRules: List<SenderRule>,
    onToggle: (Boolean) -> Unit,
    onColor: (String) -> Unit,
    onAnimation: (String?) -> Unit,
    onPreviewAnimation: (String, String?) -> Unit,
    onFlashColor: (String) -> Unit,
    onPreviewColor: (String) -> Unit,
    onStopPreview: () -> Unit,
    onSenderParsing: (Boolean) -> Unit,
    onAddSender: (kind: String, name: String, color: String, animationId: String?) -> Unit,
    onPreviewSender: (color: String, animationId: String?) -> Unit,
    onDeleteSender: (SenderRule) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleSmall)
                    Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = rule?.enabled == true, onCheckedChange = onToggle)
            }

            if (rule?.enabled == true) {
                Text(stringResource(R.string.default_color), style = MaterialTheme.typography.bodySmall)
                ColorRow(selected = rule.defaultColorHex, onSelect = onColor, onFlash = onFlashColor, onPreview = onPreviewColor, onStopPreview = onStopPreview)
                Text(stringResource(R.string.lighting_mode), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ANIMATION_OPTIONS.forEach { (id, labelRes) ->
                        FilterChip(
                            selected = rule.defaultAnimationId == id,
                            onClick = {
                                onAnimation(id)
                                onPreviewAnimation(rule.defaultColorHex, id)
                            },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.identify_sender), modifier = Modifier.weight(1f))
                    Switch(checked = rule.senderParsingEnabled, onCheckedChange = onSenderParsing)
                }
                if (rule.senderParsingEnabled) {
                    SenderRulesEditor(
                        senderRules = senderRules,
                        onAdd = onAddSender,
                        onPreview = onPreviewSender,
                        onStopPreview = onStopPreview,
                        onDelete = onDeleteSender,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorRow(
    selected: String,
    onSelect: (String) -> Unit,
    onPreview: ((String) -> Unit)? = null,
    onFlash: ((String) -> Unit)? = null,
    onStopPreview: (() -> Unit)? = null,
) {
    var showPicker by remember { mutableStateOf(false) }
    val isCustom = PALETTE.none { it.equals(selected, ignoreCase = true) }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PALETTE.forEach { hex ->
            val color = remember(hex) { Color(android.graphics.Color.parseColor(hex)) }
            val isSelected = hex.equals(selected, ignoreCase = true)
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .clickable {
                        onSelect(hex)
                        (onFlash ?: onPreview)?.invoke(hex)
                    },
            )
        }

        // Custom color swatch (opens the full HSV picker).
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .border(
                    width = if (isCustom) 3.dp else 1.dp,
                    color = if (isCustom) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                    shape = CircleShape,
                )
                .clickable { showPicker = true },
            contentAlignment = Alignment.Center,
        ) {
            Text("+", style = MaterialTheme.typography.bodyMedium)
        }
    }

    if (showPicker) {
        ColorPickerDialog(
            initialColor = selected,
            onConfirm = {
                onSelect(it)
                onStopPreview?.invoke()
                showPicker = false
            },
            onDismiss = {
                onStopPreview?.invoke()
                showPicker = false
            },
            onPreview = { onPreview?.invoke(it) },
        )
    }
}

@Composable
private fun ColorPickerDialog(
    initialColor: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    onPreview: (String) -> Unit,
) {
    val initialHsv = remember(initialColor) { hexToHsvOrWhite(initialColor) }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexText by remember(initialColor) { mutableStateOf(hsvToHex(initialHsv)) }
    var expandedBase by remember { mutableStateOf<String?>(null) }

    val currentColor = safeHsvColor(hue, saturation, value)
    val currentHex = remember(hue, saturation, value) { hsvToHex(floatArrayOf(hue, saturation, value)) }
    val isHexValid = ColorMapper.hexToInt(hexText.trim()) != null

    fun selectHex(hex: String) {
        val selectedHsv = hexToHsvOrWhite(hex)
        hue = selectedHsv[0]
        saturation = selectedHsv[1]
        value = selectedHsv[2]
        hexText = hex
    }

    // Live LED preview: fire on every color change, in real time, with no debounce.
    LaunchedEffect(hue, saturation, value) {
        onPreview(currentHex)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.custom_color)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(currentColor)
                            .border(1.dp, Color.Gray, RoundedCornerShape(10.dp)),
                    )
                    Column {
                        Text(stringResource(R.string.selected_color), style = MaterialTheme.typography.bodySmall)
                        Text(currentHex, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                R.string.hsv_label,
                                hue.toInt(),
                                (saturation * 100).toInt(),
                                (value * 100).toInt(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(stringResource(R.string.main_colors), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.color_variants_hint), style = MaterialTheme.typography.bodySmall)
                ColorPalette(
                    selected = currentHex,
                    expandedBase = expandedBase,
                    onMainColorClick = { base ->
                        expandedBase = base
                        selectHex(base)
                    },
                    onVariantClick = ::selectHex,
                )
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { typed ->
                        hexText = typed
                        val normalized = typed.trim().lowercase()
                        if (ColorMapper.hexToInt(normalized) != null) selectHex(normalized)
                    },
                    label = { Text(stringResource(R.string.hex_color)) },
                    supportingText = {
                        if (hexText.isNotEmpty() && !isHexValid) {
                            Text(stringResource(R.string.hex_color_error))
                        }
                    },
                    isError = hexText.isNotEmpty() && !isHexValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(currentHex) },
                enabled = isHexValid,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPalette(
    selected: String,
    expandedBase: String?,
    onMainColorClick: (String) -> Unit,
    onVariantClick: (String) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 6,
    ) {
        MAIN_COLOR_SWATCHES.forEach { hex ->
            ColorSwatch(
                hex = hex,
                selected = hex.equals(selected, ignoreCase = true),
                highlighted = hex.equals(expandedBase, ignoreCase = true),
                onClick = { onMainColorClick(hex) },
            )
        }
    }
    if (expandedBase != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(stringResource(R.string.color_variants), style = MaterialTheme.typography.bodyMedium)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 6,
        ) {
            colorVariantsFor(expandedBase).forEach { hex ->
                ColorSwatch(
                    hex = hex,
                    selected = hex.equals(selected, ignoreCase = true),
                    onClick = { onVariantClick(hex) },
                )
            }
        }
    }
}

@Composable
private fun ColorSwatch(
    hex: String,
    selected: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(Color(android.graphics.Color.parseColor(hex)))
            .border(
                width = when {
                    selected -> 3.dp
                    highlighted -> 2.dp
                    else -> 1.dp
                },
                color = when {
                    selected -> MaterialTheme.colorScheme.onSurface
                    highlighted -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outline
                },
                shape = RoundedCornerShape(7.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Text(
                "✓",
                color = swatchCheckColor(hex),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

private fun swatchCheckColor(hex: String): Color {
    val color = android.graphics.Color.parseColor(hex)
    val luminance = (
        0.299 * android.graphics.Color.red(color) +
            0.587 * android.graphics.Color.green(color) +
            0.114 * android.graphics.Color.blue(color)
        ) / 255.0
    return if (luminance > 0.62) Color.Black else Color.White
}

private fun colorVariantsFor(baseHex: String): List<String> {
    val hsv = hexToHsvOrWhite(baseHex)
    if (hsv[1] < 0.05f) {
        return listOf(1f, 0.9f, 0.75f, 0.6f, 0.45f, 0.3f, 0.15f, 0f)
            .map { value -> hsvToHex(floatArrayOf(0f, 0f, value)) }
    }
    return listOf(
        0.25f to 1f,
        0.5f to 1f,
        0.75f to 1f,
        1f to 1f,
        0.85f to 0.8f,
        1f to 0.55f,
        1f to 0.35f,
    ).map { (saturation, value) ->
        hsvToHex(floatArrayOf(hsv[0], saturation, value))
    }
}

private fun hexToHsvOrWhite(hex: String): FloatArray {
    val color = runCatching { android.graphics.Color.parseColor(hex) }
        .getOrDefault(android.graphics.Color.WHITE)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color, hsv)
    return safeHsv(hsv)
}

private fun hsvToHex(hsv: FloatArray): String {
    val rgb = android.graphics.Color.HSVToColor(safeHsv(hsv)) and 0xFFFFFF
    return "#" + rgb.toString(16).padStart(6, '0')
}

private fun safeHsv(hsv: FloatArray): FloatArray = floatArrayOf(
    hsv.getOrNull(0)?.takeIf { it.isFinite() }?.coerceIn(0f, 359.999f) ?: 0f,
    hsv.getOrNull(1)?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
    hsv.getOrNull(2)?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
)

private fun safeHsvColor(hue: Float, saturation: Float, value: Float): Color {
    val hsv = safeHsv(floatArrayOf(hue, saturation, value))
    return Color.hsv(hsv[0], hsv[1], hsv[2])
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SenderRulesEditor(
    senderRules: List<SenderRule>,
    onAdd: (kind: String, name: String, color: String, animationId: String?) -> Unit,
    onPreview: (color: String, animationId: String?) -> Unit,
    onStopPreview: () -> Unit,
    onDelete: (SenderRule) -> Unit,
) {
    var kind by remember { mutableStateOf(SenderKind.CONTACT) }
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("#fa503e") }
    var animation by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.sender_rules), style = MaterialTheme.typography.titleSmall)

        if (senderRules.isEmpty()) {
            Text(stringResource(R.string.no_rules), style = MaterialTheme.typography.bodySmall)
        } else {
            senderRules.forEach { rule ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${stringResource(if (rule.kind == SenderKind.GROUP) R.string.group else R.string.contact)} · ${rule.matchKey}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val animLabel = ANIMATION_OPTIONS.firstOrNull { it.first == rule.animationId }?.second ?: R.string.animation_static
                        Text("${rule.colorHex} · ${stringResource(animLabel)}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("✕", modifier = Modifier
                        .clickable { onDelete(rule) }
                        .padding(8.dp))
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = kind == SenderKind.CONTACT, onClick = { kind = SenderKind.CONTACT }, label = { Text(stringResource(R.string.contact)) })
            FilterChip(selected = kind == SenderKind.GROUP, onClick = { kind = SenderKind.GROUP }, label = { Text(stringResource(R.string.group)) })
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.sender_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        ColorRow(selected = color, onSelect = { color = it }, onPreview = { onPreview(it, animation) }, onStopPreview = onStopPreview)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ANIMATION_OPTIONS.forEach { (id, labelRes) ->
                FilterChip(
                    selected = animation == id,
                    onClick = { animation = id },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    onAdd(kind, name, color, animation)
                    name = ""
                },
            ) { Text(stringResource(R.string.add_rule)) }
            OutlinedButton(onClick = { onPreview(color, animation) }) {
                Text(stringResource(R.string.led_preview))
            }
        }
    }
}

@Composable
fun LanguagePickerScreen(onSelect: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.language_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.language_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(28.dp))
        // Language names stay in their own language: that is how someone finds theirs.
        LANGUAGE_OPTIONS.forEach { (code, label) ->
            OutlinedButton(
                onClick = { onSelect(code) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private val LANGUAGE_OPTIONS = listOf(
    LanguageManager.LANG_EN to "English",
    LanguageManager.LANG_FR to "Français",
    LanguageManager.LANG_RU to "Русский",
)

@Composable
private fun AppearanceCard(
    currentLanguage: String,
    onLanguageChange: (String) -> Unit,
    themeMode: String,
    onThemeChange: (String) -> Unit,
) {
    val languages = listOf(
        LanguageManager.LANG_EN to "EN",
        LanguageManager.LANG_FR to "FR",
        LanguageManager.LANG_RU to "RU",
    )
    val themes = listOf(
        ThemeManager.MODE_AUTO to R.string.theme_auto,
        ThemeManager.MODE_LIGHT to R.string.theme_light,
        ThemeManager.MODE_DARK to R.string.theme_dark,
    )

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.language_label), modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    languages.forEach { (code, label) ->
                        FilterChip(
                            selected = currentLanguage == code,
                            onClick = { onLanguageChange(code) },
                            label = { Text(label) },
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.theme), modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    themes.forEach { (mode, label) ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            }
        }
    }
}
