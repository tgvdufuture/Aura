package com.aura.led.led

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sysfs fallback is shell lines before it is a phone call (issue #7: a rooted ported ROM or
 * AOSP/GSI build that has the AW21024 driver but no `miui.lights`).
 *
 * What no JVM test can show is what the ring does. What it can pin is the sequence the reporter
 * measured: `hwen` before any effect (the driver clears it when `effect` returns to 0), `run` last
 * so the strip cannot start on the previous colour, six hex digits with no alpha, and the breathing
 * preset after the enable. The last test reads [Led.kt] as text, like the other wiring tests here:
 * the condition that picks this backend is the part that decides where a light goes.
 */
class SysfsLedTest {

    @Test
    fun `the rgb node takes six hex digits and drops the alpha byte`() {
        assertEquals("0x00FF00", SysfsLed.rgbColorHex(0xFF00FF00.toInt()))
        assertEquals("0x1F7F7F", SysfsLed.rgbColorHex(0xFF1F7F7F.toInt()))
        assertEquals("0x000000", SysfsLed.rgbColorHex(0))
    }

    @Test
    fun `a steady light enables the driver first and starts it last`() {
        val writes = SysfsLed.steadyWrites(0xFF00FF00.toInt())
        val nodes = writes.map { it.first }

        assertEquals("the driver has to be enabled first", "hwen", nodes.first())
        assertEquals("the start is last, after the colour", "run", nodes.last())
        assertEquals("0x00FF00", writes.first { it.first == "rgbcolor" }.second)
        assertEquals("1", writes.first { it.first == "run" }.second)
        assertEquals("255", writes.first { it.first == "brightness" }.second)
        // A leftover pattern would keep looping under the new colour.
        assertEquals("0", writes.first { it.first == "gradient" }.second)
        assertEquals("0", writes.first { it.first == "period" }.second)
        assertEquals("0", writes.first { it.first == "repeat" }.second)
    }

    @Test
    fun `the hardware breath is the driver preset, enabled after hwen`() {
        val writes = SysfsLed.breathWrites(0xFFFF0000.toInt())
        val nodes = writes.map { it.first }

        assertTrue(
            "effect 0 returns hwen to 0, so the enable has to come first",
            nodes.indexOf("hwen") < nodes.indexOf("effect"),
        )
        assertEquals("5", writes.first { it.first == "effect" }.second)
        assertEquals("0", writes.first { it.first == "repeat" }.second)
        assertEquals(
            "one cycle is the breath Aura draws elsewhere",
            LedAppearance.BREATH_CYCLE_MS.toString(),
            writes.first { it.first == "period" }.second,
        )
        assertEquals("run", nodes.last())
    }

    @Test
    fun `turning off stops the run and clears the effect`() {
        assertEquals(listOf("run" to "0", "effect" to "0"), SysfsLed.offWrites())
    }

    @Test
    fun `the controller reaches for sysfs only when the service is gone and root is held`() {
        val led = source("app/src/main/java/com/aura/led/led/Led.kt").readText()

        assertTrue(
            "a granted Shizuku always keeps the Binder path",
            led.contains("if (hasShizukuAccess()) return false"),
        )
        assertTrue(
            "the fallback needs root, which is also what the probe runs through",
            led.contains("if (!RootManager.isAvailable()) return false"),
        )
        assertTrue(
            "the service is what decides between the two backends, not the device family",
            led.contains("service check \$SERVICE") && led.contains("!serviceThere && SysfsLed.isPresent()"),
        )
        assertTrue(
            "the steady colour takes the fallback",
            led.contains("if (useSysfs()) return SysfsLed.steady("),
        )
        assertTrue(
            "the breath and the charging pulse take the hardware preset",
            led.contains("if (useSysfs()) return SysfsLed.breath("),
        )
        assertTrue(
            "turning off never writes a colour through the driver",
            led.contains("if (color == 0) SysfsLed.off()"),
        )
    }

    /** Resolves a repository path from the module working directory Gradle uses for unit tests. */
    private fun source(path: String): File {
        val candidates = listOf(File(path), File("../$path"))
        return candidates.firstOrNull { it.isFile } ?: error("$path not found")
    }
}
