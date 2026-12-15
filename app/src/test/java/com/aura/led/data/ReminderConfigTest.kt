package com.aura.led.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderConfigTest {

    // ---- ReminderInterval.clamp ----

    @Test
    fun `clamp rounds down to 5s step and enforces floor`() {
        assertEquals(5_000L, ReminderInterval.clamp(3_000L))
        assertEquals(5_000L, ReminderInterval.clamp(7_999L))
        assertEquals(10_000L, ReminderInterval.clamp(10_000L))
        assertEquals(15_000L, ReminderInterval.clamp(15_000L))
    }

    @Test
    fun `clamp enforces ceiling`() {
        assertEquals(120_000L, ReminderInterval.clamp(500_000L))
        assertEquals(120_000L, ReminderInterval.clamp(121_000L))
    }

    @Test
    fun `clamp keeps in-range values unchanged`() {
        assertEquals(60_000L, ReminderInterval.clamp(60_000L))
        assertEquals(120_000L, ReminderInterval.clamp(120_000L))
        assertEquals(5_000L, ReminderInterval.clamp(5_000L))
    }

    @Test
    fun `defaults match the frozen PRD decisions`() {
        assertEquals(false, ReminderConfig().enabled)
        assertEquals(15_000L, ReminderConfig().intervalMs)
        // The loop used to run until dismissed; the cap is opt-in, so the default keeps that.
        assertEquals(ReminderDuration.UNTIL_DISMISSED, ReminderConfig().durationMs)
        assertEquals("23:00", ReminderConfig().quietStart)
        assertEquals("07:00", ReminderConfig().quietEnd)
        assertEquals(false, ReminderConfig().unlockCountsAsSeen)
    }

    // ---- ReminderDuration.clamp ----

    @Test
    fun `duration keeps zero and bounds a stored value`() {
        assertEquals(0L, ReminderDuration.clamp(-5L))
        assertEquals(0L, ReminderDuration.clamp(0L))
        assertEquals(60_000L, ReminderDuration.clamp(1L))
        assertEquals(5 * 60_000L, ReminderDuration.clamp(5 * 60_000L))
        assertEquals(24 * 60 * 60_000L, ReminderDuration.clamp(Long.MAX_VALUE))
    }

    @Test
    fun `every offered duration is usable as stored`() {
        for (option in ReminderDuration.OPTIONS_MS) {
            assertEquals(option, ReminderDuration.clamp(option))
        }
    }

    // ---- ReminderTiming.effectiveIntervalMs ----

    @Test
    fun `the effective interval always leaves the ring dark between flashes`() {
        // The reported example: a flash every 5 s, 3 s on.
        assertEquals(5_000L, ReminderTiming.effectiveIntervalMs(5_000L, 3_000L))
        // A light left on longer than the interval used to keep the ring lit across ticks.
        assertEquals(10_500L, ReminderTiming.effectiveIntervalMs(5_000L, 10_000L))
        // Equal values still need the off gap.
        assertEquals(5_500L, ReminderTiming.effectiveIntervalMs(5_000L, 5_000L))
    }

    // ---- QuietHours.parseHHmm ----

    @Test
    fun `parseHHmm accepts valid values`() {
        assertEquals(0, QuietHours.parseHHmm("00:00"))
        assertEquals(23 * 60 + 59, QuietHours.parseHHmm("23:59"))
        assertEquals(7 * 60, QuietHours.parseHHmm("7:00"))
        assertEquals(13 * 60 + 30, QuietHours.parseHHmm("13:30"))
    }

    @Test
    fun `parseHHmm rejects malformed values`() {
        assertNull(QuietHours.parseHHmm(""))
        assertNull(QuietHours.parseHHmm("abc"))
        assertNull(QuietHours.parseHHmm("24:00"))
        assertNull(QuietHours.parseHHmm("12:60"))
        assertNull(QuietHours.parseHHmm("12"))
        assertNull(QuietHours.parseHHmm("-1:00"))
    }

    // ---- ReminderConfig.silencesAllLightsAt ----

    @Test
    fun `quiet hours silence every light only when the switch is on`() {
        val on = ReminderConfig(quietAllLights = true)
        assertTrue(on.silencesAllLightsAt(2 * 60))
        assertFalse(on.silencesAllLightsAt(12 * 60))

        val off = ReminderConfig(quietAllLights = false)
        assertFalse(off.silencesAllLightsAt(2 * 60))
    }

    @Test
    fun `quiet hours disabled means the switch silences nothing`() {
        val config = ReminderConfig(quietStart = "23:00", quietEnd = "23:00", quietAllLights = true)
        assertFalse(config.silencesAllLightsAt(23 * 60))
    }

    @Test
    fun `malformed quiet hours never silence the ring`() {
        val config = ReminderConfig(quietStart = "nope", quietEnd = "07:00", quietAllLights = true)
        assertFalse(config.silencesAllLightsAt(2 * 60))
    }

    // ---- QuietHours.isInRange ----

    @Test
    fun `same window bounds means quiet hours disabled`() {
        assertFalse(QuietHours.isInRange(23 * 60, 23 * 60, 23 * 60))
        assertFalse(QuietHours.isInRange(12 * 60, 5 * 60, 5 * 60))
    }

    @Test
    fun `normal daytime window`() {
        val start = 9 * 60
        val end = 12 * 60
        assertFalse(QuietHours.isInRange(8 * 60 + 59, start, end))
        assertTrue(QuietHours.isInRange(9 * 60, start, end))
        assertTrue(QuietHours.isInRange(11 * 60 + 59, start, end))
        assertFalse(QuietHours.isInRange(12 * 60, start, end))
    }

    @Test
    fun `window wrapping midnight`() {
        val start = 23 * 60 // 23:00
        val end = 7 * 60    // 07:00
        assertFalse(QuietHours.isInRange(22 * 60 + 59, start, end))
        assertTrue(QuietHours.isInRange(23 * 60, start, end))
        assertTrue(QuietHours.isInRange(0, start, end))
        assertTrue(QuietHours.isInRange(3 * 60 + 30, start, end))
        assertTrue(QuietHours.isInRange(6 * 60 + 59, start, end))
        assertFalse(QuietHours.isInRange(7 * 60, start, end))
        assertFalse(QuietHours.isInRange(12 * 60, start, end))
    }
}
