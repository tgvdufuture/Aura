package com.aura.led.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GitHub discussion #1 (2026-11-12): two users on HyperOS 3.0.310.0 report the ring flashing once and
 * never repeating, with every setting checked. The reminder used to skip every tick whenever the
 * screen was interactive, and a lock screen — or the Always-On Display that keeps it interactive —
 * made the phone look "in use" forever.
 */
class ReminderGateTest {

    @Test
    fun `a locked screen with the display on is not the user using the phone`() {
        assertFalse(
            "the reminder goes dark while the phone sits locked with the display on: a lock screen " +
                "(or Always-On Display) must not silence it",
            ReminderGate.userIsActive(screenOn = true, locked = true),
        )
    }

    @Test
    fun `an unlocked, awake phone is in use`() {
        assertTrue(ReminderGate.userIsActive(screenOn = true, locked = false))
    }

    @Test
    fun `a dark screen is never in use`() {
        assertFalse(ReminderGate.userIsActive(screenOn = false, locked = false))
        assertFalse(ReminderGate.userIsActive(screenOn = false, locked = true))
    }

    @Test
    fun `an unlock ends the reminder only when the option is on`() {
        assertEquals(
            ReminderAction.MARK_SEEN,
            ReminderGate.action(
                screenOn = true,
                locked = false,
                suppressedAtNight = false,
                unlockCountsAsSeen = true,
            ),
        )
        assertEquals(
            "with the option off, an unlock keeps the historical wait behaviour",
            ReminderAction.WAIT,
            ReminderGate.action(
                screenOn = true,
                locked = false,
                suppressedAtNight = false,
                unlockCountsAsSeen = false,
            ),
        )
    }

    @Test
    fun `a locked screen never counts as seen`() {
        assertEquals(
            ReminderAction.FLASH,
            ReminderGate.action(
                screenOn = true,
                locked = true,
                suppressedAtNight = false,
                unlockCountsAsSeen = true,
            ),
        )
        assertEquals(
            ReminderAction.FLASH,
            ReminderGate.action(
                screenOn = false,
                locked = true,
                suppressedAtNight = false,
                unlockCountsAsSeen = true,
            ),
        )
    }

    @Test
    fun `night suppression still pauses ticks`() {
        assertEquals(
            ReminderAction.WAIT,
            ReminderGate.action(
                screenOn = false,
                locked = true,
                suppressedAtNight = true,
                unlockCountsAsSeen = true,
            ),
        )
    }

    @Test
    fun `an unlock during quiet hours still counts as seen`() {
        assertEquals(
            "the user looked at the phone, so the reminder must not come back after quiet hours",
            ReminderAction.MARK_SEEN,
            ReminderGate.action(
                screenOn = true,
                locked = false,
                suppressedAtNight = true,
                unlockCountsAsSeen = true,
            ),
        )
    }

    @Test
    fun `screen off and out of quiet hours flashes`() {
        assertEquals(
            ReminderAction.FLASH,
            ReminderGate.action(
                screenOn = false,
                locked = false,
                suppressedAtNight = false,
                unlockCountsAsSeen = false,
            ),
        )
    }
}
