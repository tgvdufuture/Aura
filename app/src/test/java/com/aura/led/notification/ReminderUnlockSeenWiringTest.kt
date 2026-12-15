package com.aura.led.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Unlock counts as seen" is an option on the persistent reminder: unlocking the phone stops the
 * reminder for the notifications the user has already looked at. The project has no instrumented
 * source set, so the Android wiring is pinned from the sources as text, the technique
 * ReminderRepeatWiringTest uses.
 */
class ReminderUnlockSeenWiringTest {

    private val listener = source("app/src/main/java/com/aura/led/notification/AuraNotificationListener.kt").readText()
    private val ui = source("app/src/main/java/com/aura/led/ui/Ui.kt").readText()

    @Test
    fun `an unlock stops the reminder only when the option is on`() {
        assertTrue(
            "the listener never listens for the unlock broadcast: a glance shorter than the tick interval would not count",
            listener.contains("Intent.ACTION_USER_PRESENT"),
        )
        val unlock = listener.substringAfter("private suspend fun markSeenOnUnlock()")
        assertTrue(
            "markSeenOnUnlock does not check the option before stopping the reminder",
            unlock.substringBefore("private suspend fun").contains("unlockCountsAsSeen"),
        )
        assertTrue(
            "markSeenOnUnlock does not clear the tracked notifications",
            unlock.substringBefore("private suspend fun").contains("active.clear()"),
        )
        assertTrue(
            "markSeenOnUnlock does not stop the reminder loop",
            unlock.substringBefore("private suspend fun").contains("reminderJob?.cancel()"),
        )
    }

    @Test
    fun `the unlock receiver is registered and released with the listener`() {
        assertTrue(
            "the unlock receiver is never registered for the system unlock broadcast",
            listener.contains("ContextCompat.registerReceiver(") &&
                listener.contains("IntentFilter(Intent.ACTION_USER_PRESENT)"),
        )
        assertTrue(
            "the unlock receiver is not unregistered in onDestroy",
            listener.substringAfter("override fun onDestroy()")
                .substringBefore("super.onDestroy()")
                .contains("unregisterReceiver(userPresentReceiver)"),
        )
    }

    @Test
    fun `a reminder tick ends on an unlocked phone when the option is on`() {
        assertTrue(
            "the reminder tick no longer asks ReminderGate.action with the unlock option",
            listener.contains("ReminderGate.action(screenOn, locked, suppressedAtNight, config.unlockCountsAsSeen)"),
        )
        assertTrue(
            "the reminder tick does not handle MARK_SEEN",
            listener.contains("ReminderAction.MARK_SEEN ->"),
        )
        assertFalse(
            "the old screen-only gate came back",
            listener.contains("ReminderGate.userIsActive(screenOn, locked) || isSuppressedAtNight()"),
        )
    }

    @Test
    fun `the option is persisted, loaded and shown in the reminder card`() {
        assertTrue(
            "SettingsKeys has no key for the unlock option",
            source("app/src/main/java/com/aura/led/data/Data.kt").readText()
                .contains("REMINDER_UNLOCK_COUNTS_AS_SEEN"),
        )
        val setter = ui.substringAfter("fun setReminderUnlockCountsAsSeen")
            .substringBefore("fun setQuietAllLights")
        assertTrue(
            "the setter never persists the option",
            setter.contains("repository.setBoolSetting(SettingsKeys.REMINDER_UNLOCK_COUNTS_AS_SEEN, enabled)"),
        )
        assertTrue(
            "the setter does not push the option to the listener",
            setter.contains("pushReminderToListener(_reminder.value)"),
        )
        assertTrue(
            "the ViewModel never loads the stored option",
            ui.contains("val unlockCountsAsSeen = repository.getBoolSetting(") &&
                ui.contains("unlockCountsAsSeen = unlockCountsAsSeen"),
        )
        assertTrue(
            "the listener never reads the stored option",
            listener.contains("SettingsKeys.REMINDER_UNLOCK_COUNTS_AS_SEEN"),
        )
        assertTrue(
            "the Settings screen does not wire the switch",
            ui.contains("onUnlockCountsAsSeenChange = viewModel::setReminderUnlockCountsAsSeen"),
        )
        assertTrue(
            "the reminder card has no switch for the option",
            ui.contains("Switch(checked = state.unlockCountsAsSeen, onCheckedChange = onUnlockCountsAsSeenChange)"),
        )
        assertTrue(
            "the reminder card does not show the option label",
            ui.contains("R.string.reminder_unlock_seen"),
        )
    }

    private fun source(path: String): File =
        listOf(File(path), File("../$path")).firstOrNull { it.isFile } ?: error("$path not found")
}
