package com.aura.led.led

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Brightness and fade are arithmetic before they are Binder calls. What can be checked without a
 * phone is here: the clamp the settings UI relies on, the scaling, and the two limits a fade must
 * respect (it always ends exactly on the target, and it never takes a short light entirely).
 *
 * The wiring tests read [Led.kt] as text: this project has no instrumented source set, and the fact
 * that matters — which lights transaction an animation frame uses on a given HyperOS version —
 * would otherwise be unverifiable off-device.
 */
class LedAppearanceTest {

    @Test
    fun `brightness stays inside the range the ring can show`() {
        assertEquals(10, LedAppearance.clampBrightness(0))
        assertEquals(10, LedAppearance.clampBrightness(-40))
        assertEquals(55, LedAppearance.clampBrightness(55))
        assertEquals(100, LedAppearance.clampBrightness(140))
    }

    @Test
    fun `dimming scales rgb and keeps the alpha byte`() {
        assertEquals(0xFFFF0000.toInt(), LedAppearance.dim(0xFFFF0000.toInt(), 100))
        assertEquals(0xFF7F0000.toInt(), LedAppearance.dim(0xFFFF0000.toInt(), 50))
        assertEquals(0xFF190000.toInt(), LedAppearance.dim(0xFFFF0000.toInt(), 10))
        // Green and blue scale independently, and alpha is not the brightness channel.
        assertEquals(0xFF0F3F3F.toInt(), LedAppearance.dim(0xFF1F7F7F.toInt(), 50))
    }

    @Test
    fun `a fade starts at a real clear and ends on the target`() {
        val red = 0xFFFF0000.toInt()
        assertEquals(0, LedAppearance.fadeColor(red, 0f))
        assertEquals(0, LedAppearance.fadeColor(red, -1f))
        assertEquals(red, LedAppearance.fadeColor(red, 1f))
        assertEquals(0xFF7F0000.toInt(), LedAppearance.fadeColor(red, 0.5f))
    }

    @Test
    fun `a one second light does not spend all of itself fading`() {
        assertEquals(333L, LedAppearance.fadeMsFor(1_000L))
        assertEquals(500L, LedAppearance.fadeMsFor(10_000L))
        assertEquals(500L, LedAppearance.fadeMsFor(30_000L))
    }

    @Test
    fun `a breath starts dark, peaks at full, and returns to dark`() {
        assertEquals(0f, LedAppearance.breathLevel(0), 0.001f)
        assertTrue("the first quarter has to rise, not jump", LedAppearance.breathLevel(5) in 0.3f..0.7f)
        assertEquals(1f, LedAppearance.breathLevel(10), 0.001f)
        assertEquals(0f, LedAppearance.breathLevel(20), 0.001f)
        // The envelope repeats, and a negative frame is a trough, not a crash.
        assertEquals(LedAppearance.breathLevel(3), LedAppearance.breathLevel(23), 0.0001f)
        assertEquals(LedAppearance.breathLevel(19), LedAppearance.breathLevel(-1), 0.0001f)
    }

    @Test
    fun `the breath draws frames and clears them when cancelled`() {
        val led = source("app/src/main/java/com/aura/led/led/Led.kt").readText()
        val breathing = led.substringAfter("private fun startBreathing")
            .substringBefore("private fun turnOffLight")

        assertTrue(
            "MODE_BREATH is accepted by the service but the camera scene ignores it",
            led.contains("Animations.BREATHING -> startBreathing(color)") &&
                !led.contains("MODE_BREATH,"),
        )
        assertTrue(
            "every breath frame goes through the primitive that this HyperOS version still applies",
            breathing.contains("sendColourFrame(") &&
                !breathing.contains("STYLE_MARKER_RESET") &&
                !led.contains("STYLE_MARKER_RESET"),
        )
        assertTrue(
            "on a version that draws frames, the strip is claimed before them, so no earlier auto-off can cut the breath",
            breathing.substringAfter("val claimed =").let { framePath ->
                framePath.indexOf("transactLightBinder(0, MODE_STEADY, onMs.toInt(), 0, STYLE_CAMERA)") in
                    0 until framePath.indexOf("animationJob")
            },
        )
        assertTrue(
            "a breath that cannot draw frames still lights the ring for the whole duration",
            breathing.contains("if (!canDrawFrames)") &&
                breathing.substringAfter("if (!canDrawFrames) {").substringBefore("}")
                    .contains("setWithSpacedClear("),
        )
        assertTrue(
            "the envelope runs at the frame interval, with a trough that keeps the ring lit",
            breathing.contains("LedAppearance.BREATH_FRAME_MS") &&
                breathing.contains("LedAppearance.breathColor") &&
                breathing.contains("LedAppearance.breathLevel"),
        )
        assertTrue(
            "a cancelled breath must be cleared, not left mid-envelope",
            led.contains("breathOnRing") &&
                led.contains("if (wasFading || wasBreathing) clearFrames()"),
        )
        assertTrue(
            "on a version that draws frames the black frame is the clear that sticks, the ring's own off comes on top",
            led.substringAfter("private fun clearFrames").substringBefore("private fun startBreathing")
                .let {
                    // A sysfs device draws no frames at all, so there is no black frame to send there.
                    it.contains("if (canDrawFrames && !useSysfs()) sendColourFrame(hasShizukuAccess(), 0)") &&
                        it.contains("turnOffLight()")
                },
        )
        assertTrue(
            "the permission check must run once, not between two frames",
            breathing.indexOf("hasShizukuAccess()") in 0 until breathing.indexOf("animationJob"),
        )
    }

    @Test
    fun `a breath never fully extinguishes the ring`() {
        val red = 0xFFFF0000.toInt()
        // The trough keeps 5 % of the colour: a black bottom reads as a cut, not an exhale.
        assertEquals(0xFF0C0000.toInt(), LedAppearance.breathColor(red, 0f))
        assertEquals(red, LedAppearance.breathColor(red, 1f))
        // Brightness still applies under the envelope.
        assertEquals(0xFF060000.toInt(), LedAppearance.breathColor(LedAppearance.dim(red, 50), 0f))
    }

    @Test
    fun `no fade is drawn on a HyperOS version that drops the frames`() {
        val led = source("app/src/main/java/com/aura/led/led/Led.kt").readText()
        val frame = led.substringAfter("private fun sendColourFrame")
            .substringBefore("private fun transactColorCommonBinder")

        assertTrue(
            "HyperOS 4 drops every frame at the strip's priority and only a ring-extinguishing clear resets that, so no frame sequence survives there",
            led.contains("SDK_INT < 37") &&
                led.contains("if (fadeEnabled && canDrawFrames) return fade(dimmed)"),
        )
        assertTrue(
            "the fallback on such a version is one steady set, not a dark ring for the whole hold",
            led.substringAfter("private fun fade(").substringBefore("private fun sendColourFrame")
                .contains("transactLight(0, MODE_STEADY, onMs.toInt(), 0)"),
        )
        assertTrue(
            "a frame goes through the transaction the ROM still recolours",
            frame.contains("transactColorCommonBinder(color)") &&
                frame.contains("transactColorCommonAsRoot(color)") &&
                !frame.contains("setWithClear"),
        )
        assertTrue(
            "the fade draws frames through the same primitive as the breath",
            led.substringAfter("private fun fade(").substringBefore("private fun sendColourFrame")
                .contains("sendColourFrame("),
        )
        assertTrue(
            "a fade command must still be dimmed and cancelled like every other effect",
            led.contains("LedAppearance.fadeColor") &&
                led.contains("fadeJob?.cancel()") &&
                led.contains("ledBrightnessPercent"),
        )
    }

    @Test
    fun `the hardware breath packs two 16 bit timings and keeps the 3 s cycle`() {
        val on = LedAppearance.packedMs(LedAppearance.BREATH_RISE_MS, LedAppearance.BREATH_HOLD_MS)
        val off = LedAppearance.packedMs(LedAppearance.BREATH_FALL_MS, LedAppearance.BREATH_PAUSE_MS)

        // 1 200 ms rise << 16 | 300 ms hold: what the HAL unpacks into the driver's period.
        assertEquals(0x04B0012C, on)
        assertEquals(0x04B0012C, off)
        assertEquals(LedAppearance.BREATH_RISE_MS, on ushr 16)
        assertEquals(LedAppearance.BREATH_HOLD_MS, on and 0xFFFF)
        assertEquals(
            LedAppearance.BREATH_CYCLE_MS,
            (LedAppearance.BREATH_RISE_MS + LedAppearance.BREATH_HOLD_MS +
                LedAppearance.BREATH_FALL_MS + LedAppearance.BREATH_PAUSE_MS).toLong(),
        )
    }

    @Test
    fun `where frames are dropped the ring breathes from one packed call`() {
        val led = source("app/src/main/java/com/aura/led/led/Led.kt").readText()
        val block = led.substringAfter("if (!canDrawFrames) {")
            .substringBefore("return Result.success(true)")

        assertTrue(
            "the steady fallback is gone: the packed pattern replaces it",
            block.contains("LedAppearance.packedMs(LedAppearance.BREATH_RISE_MS") &&
                block.contains("LedAppearance.packedMs(LedAppearance.BREATH_FALL_MS") &&
                !block.contains("MODE_STEADY, onMs.toInt(), 0"),
        )
        assertFalse(
            "one setCustomLight carries the whole pattern, so no frame envelope runs there",
            block.contains("breathLevel") || block.contains("sendColourFrame"),
        )
        assertTrue(
            "Aura owns the off, because the service caps the pattern at 30 s",
            block.contains("animationJob = scope.launch") &&
                block.contains("delay(onMs)") &&
                block.contains("turnOffLight()"),
        )
        assertTrue(
            "a cancelled hardware breath must still be cleared",
            block.contains("breathOnRing = true"),
        )
    }

    @Test
    fun `an emulated animation clears then colours without the long dark gap`() {
        val led = source("app/src/main/java/com/aura/led/led/Led.kt").readText()
        val block = led.substringAfter("private fun startEmulated(")
            .substringBefore("private fun rainbowColors")

        assertTrue(
            "each step clears, waits just long enough for the clear to be applied, then colours",
            block.contains("setWithClear(dimmed[i % dimmed.size], MODE_STEADY, stepMs.toInt(), EMULATED_CLEAR_SETTLE_MS)") &&
                !block.contains("setWithSpacedClear(") &&
                !block.contains("setCustomLight("),
        )
        assertTrue(
            "the short settle belongs to the emulated animations only, not to the one-shot lights",
            led.contains("EMULATED_CLEAR_SETTLE_MS = 80L") &&
                led.substringAfter("private fun setWithClear(")
                    .substringBefore("private fun fade(")
                    .contains("Thread.sleep(settleMs)"),
        )
        assertTrue(
            "on HyperOS 4 each emulated frame recolours through a fresh increasing styleType, without a clear",
            block.contains("val recolour = recolourInPlace && !useSysfs()") &&
                block.contains("val style = nextFrameStyle()") &&
                block.contains("transactLightBinder(dimmed[i % dimmed.size], MODE_STEADY, ledTimeoutMs.toInt(), 0, style)") &&
                block.contains("transactLightAsRoot(dimmed[i % dimmed.size], MODE_STEADY, ledTimeoutMs.toInt(), 0, style)") &&
                block.contains("RECOLOUR_FRAME_MS"),
        )
        assertTrue(
            "the frame styleType only ever moves up, seeded from the wall clock so a restarted app stays above the service's last style",
            led.contains("private val frameStyle = AtomicInteger(Int.MIN_VALUE)") &&
                led.substringAfter("private fun nextFrameStyle(): Int {")
                    .substringBefore("        }")
                    .contains("if (last >= floor) last + 1 else floor"),
        )
    }

    @Test
    fun `older HyperOS 4 builds keep the clear then colour steps and emulate the charging flash`() {
        val led = source("app/src/main/java/com/aura/led/led/Led.kt").readText()

        assertTrue(
            "the in-place recolour is gated on the HyperOS version that accepts it (4.0.3.0 drops the frames)",
            led.contains("HyperOsBuild.supportsInPlaceRecolour(android.os.Build.VERSION.INCREMENTAL)") &&
                led.contains("val recolour = recolourInPlace && !useSysfs()"),
        )
        assertTrue(
            "the Charging flash is drawn on HyperOS 4, where MODE_FLASH stops after one flash",
            led.contains("if (!canDrawFrames) return startFlashing(dimmed)") &&
                led.substringAfter("private fun startFlashing").substringBefore("private fun startEmulated")
                    .let { flashing ->
                        flashing.contains("setWithClear(color, MODE_STEADY, FLASH_STEP_MS.toInt(), EMULATED_CLEAR_SETTLE_MS)") &&
                            flashing.contains("delay(FLASH_STEP_MS)") &&
                            flashing.contains("transactLight(0, MODE_STEADY, FLASH_STEP_MS.toInt(), 0)")
                    },
        )
        assertTrue(
            "HyperOS 3 keeps its own flash mode",
            led.contains("setWithSpacedClear(dimmed, MODE_FLASH, 1000, 1000)"),
        )
    }

    /** Resolves a repository path from the module working directory Gradle uses for unit tests. */
    private fun source(path: String): File {
        val candidates = listOf(File(path), File("../$path"))

        return candidates.firstOrNull { it.isFile }
            ?: error("$path not found (looked in ${candidates.joinToString()})")
    }
}
