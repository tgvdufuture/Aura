package com.aura.led.led

import android.os.IBinder
import android.os.Parcel
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import com.aura.led.root.RootManager
import java.util.concurrent.atomic.AtomicInteger

/** Frozen after Phase 0. */
interface LEDController {
    fun setColor(colorHex: String): Result<Boolean>
    fun startAnimation(animationId: String, colorHex: String): Result<Boolean>
    fun stop(): Result<Boolean>
}

data class LedCommand(
    val colorHex: String,
    val animationId: String?,
)

object Animations {
    const val BREATHING = "breathing"
    const val CHARGING = "charging"
    const val RAINBOW = "rainbow"
    const val POLICE = "police"
}

object ColorMapper {
    private val regex = Regex("#[0-9a-fA-F]{6}")

    fun hexToInt(hex: String): Int? =
        if (regex.matches(hex)) hex.substring(1).toLong(16).toInt() else null

    fun intToHex(value: Int): String =
        "#" + (value and 0xFFFFFF).toString(16).padStart(6, '0')
}

/**
 * Drives the back LED strip through the HyperOS `miui.lights.ILightsManager` service
 * (`setCustomLight`, transaction 4), called through Shizuku or a root shell.
 *
 * On a rooted ROM that has the ring driver but no such service, the same calls go to the driver's
 * sysfs nodes instead (see [SysfsLed], issue #7).
 *
 * The Parcel is written manually to avoid linking against the hidden `miui.lights`
 * platform class (hidden-API enforcement would block the generated AIDL stub).
 */
class ShizukuLEDController : LEDController {

    companion object {
        /** Shared timeout applied to static colors; auto-extinguishes after this duration. */
        @Volatile
        var ledTimeoutMs: Long = 10_000L

        /** 10–100: Aura dims its own RGB values, leaving HyperOS's scenes at their brightness. */
        @Volatile
        var ledBrightnessPercent: Int = LedAppearance.DEFAULT_BRIGHTNESS_PERCENT

        /** Steady colours fade in and out instead of switching on. Opt-in. */
        @Volatile
        var fadeEnabled: Boolean = false

        private const val SERVICE = "miui.lights.ILightsManager"
        const val DESCRIPTOR = "miui.lights.ILightsManager"
        const val TRANSACTION_setCustomLight = 4
        const val TRANSACTION_setColorCommon = 2
        const val STYLE_RHYTHM = 3
        const val PKG = "com.android.camera"
        const val STYLE_CAMERA = 12

        const val MODE_STEADY = 0
        const val MODE_FLASH = 1

        /**
         * Whether an effect can still be drawn frame by frame at all.
         *
         * HyperOS 3 (Android 16) recolours the active strip through `setColorCommon`, which has no
         * timer and no priority bookkeeping: the strip is claimed once and the frames only change
         * its colour.
         *
         * HyperOS 4 (Android 17) restricts that transaction to the music-rhythm strip — with no
         * rhythm running it returns before touching anything and lights nothing — and the one
         * transaction that still drives the ring, `setCustomLight`, drops every frame sent while the
         * strip is active at the same priority ("SKIP due to compare=0 PRIORITY same=1
         * lastStyle=12 style=12"), whatever the colour or the flash mode. Resetting that state needs
         * a clear, which extinguishes the ring for [CLEAR_SETTLE_MS], so no frame sequence survives:
         * measured on the POCO X8 Pro (OS4.0.8.0.XPJEUXM, 2026-11-26), the ring blinked through the
         * frames and stayed dark for the whole hold.
         *
         * Such a version gets the colour itself instead — lit steady for static colours, and
         * emulated animations (police, rainbow) clear then send the next colour at once, the
         * only sequence HyperLightsService still applies there.
         */
        private val canDrawFrames: Boolean
            get() = android.os.Build.VERSION.SDK_INT < 37

        // miui.lights schedules an auto-off timer at onMs on every call. A large onMs
        // while updating quickly makes the ring appear stuck on the first color (see the
        // miui.lights timing note), so the live drag preview uses a short onMs that matches
        // the update rate; the settle step re-sends the same color with a long onMs.
        private const val PREVIEW_DRAG_ON_MS = 150
        private const val PREVIEW_SETTLE_ON_MS = 60_000
        // One-shot preview for the default swatches: lights ~1.5s then auto-off.
        private const val PREVIEW_FLASH_ON_MS = 1_500

        /**
         * Settle time required between the clear transaction and the color
         * transaction. Verified by experiment on HyperOS (2026-08-27, model
         * 2511FPC34G): a color sent back-to-back right after the clear is
         * silently dropped by HyperLightsService even though the binder reply
         * reports success (the LED flashes briefly then stays dark). Spacing
         * both transactions by >=~0.4s makes the color stick reliably.
         */
        private const val CLEAR_SETTLE_MS = 350L

        /**
         * Settle gap for emulated animations (alert, rainbow) only. Measured on the device
         * (HyperOS 4): a clear is applied ~30 ms after its call, so sending the colour at once
         * let the clear land after it and wipe it out (colour lit 31 ms, then dark ~350 ms).
         * 80 ms lets the clear settle first and keeps the dark gap short enough not to blink.
         */
        private const val EMULATED_CLEAR_SETTLE_MS = 80L

        /** 20 frames over the 500 ms fade: 25 ms per step, the rate HyperOS 3 has always drawn. */
        private const val FADE_STEPS = 20

        /** Frame interval of the HyperOS 4 recolour animations (no clear between frames). */
        private const val RECOLOUR_FRAME_MS = 100L

        /** Lit and dark step of the Charging flash emulated on HyperOS 4. */
        private const val FLASH_STEP_MS = 1000L

        /**
         * Whether this phone recolours the lit ring in place on HyperOS 4 (see [HyperOsBuild]).
         * Only builds from 4.0.8.0 up accepted the fresh styleType frames; 4.0.3.0 showed nothing.
         */
        private val recolourInPlace: Boolean
            get() = !canDrawFrames && HyperOsBuild.supportsInPlaceRecolour(android.os.Build.VERSION.INCREMENTAL)

        /** StyleType of the last HyperOS 4 recolour frame; see [nextFrameStyle]. */
        private val frameStyle = AtomicInteger(Int.MIN_VALUE)

        /**
         * A styleType above every one sent before, from any controller instance.
         *
         * HyperOS 4 only drops a `setCustomLight` whose styleType is not above the last applied
         * one ("setLedStripLocked: SKIP ... lastStyle=12 style=12"); any higher value reaches the
         * HAL in place, without a clear. The service keeps that last value across app restarts,
         * so the counter is seeded from the wall clock (seconds) and only moves up from there.
         */
        private fun nextFrameStyle(): Int {
            val floor = (System.currentTimeMillis() / 1000L).toInt()
            return frameStyle.updateAndGet { last -> if (last >= floor) last + 1 else floor }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var animationJob: Job? = null

    /** Runs the fade-in/hold/fade-out frames; cancelled by every new command. */
    @Volatile
    private var fadeJob: Job? = null

    /** True while a breath is drawing frames: a cancelled breath must be cleared, not left mid-envelope. */
    @Volatile
    private var breathOnRing = false

    override fun setColor(colorHex: String): Result<Boolean> {
        val color = ColorMapper.hexToInt(colorHex)
            ?: return Result.failure(IllegalArgumentException("Bad color: $colorHex"))
        cancelEffects()
        val dimmed = LedAppearance.dim(color, ledBrightnessPercent)
        if (useSysfs()) return SysfsLed.steady(dimmed, ledTimeoutMs)
        if (fadeEnabled && canDrawFrames) return fade(dimmed)
        return setWithSpacedClear(dimmed, MODE_STEADY, ledTimeoutMs.toInt(), 0)
    }

    /**
     * Live preview via [setCustomLight] on the camera ring (styleType 12). Stays
     * lit until [stopPreview]. Note: HyperLightsService ignores a color change at
     * the same priority as the active strip, so [setCustomLight] clears (color 0)
     * first — see its doc.
     */
    /**
     * Live preview via [setCustomLight] on the camera ring (styleType 12), using a short
     * on-duration so rapid color changes track instead of appearing stuck. HyperLightsService
     * skips a color change at the same priority as the active strip, so [setWithClear] clears
     * (color 0) first.
     */
    fun previewColor(colorHex: String): Result<Boolean> {
        val color = ColorMapper.hexToInt(colorHex)
            ?: return Result.failure(IllegalArgumentException("Bad color: $colorHex"))
        cancelEffects()
        val dimmed = LedAppearance.dim(color, ledBrightnessPercent)
        if (useSysfs()) return SysfsLed.steady(dimmed, PREVIEW_DRAG_ON_MS.toLong())
        return setWithClear(dimmed, MODE_STEADY, PREVIEW_DRAG_ON_MS)
    }

    /**
     * Re-applies the settled preview color with a long on-duration so it stays lit after the
     * user stops dragging. Mirrors [previewColor]'s clear-then-set to avoid the same-priority
     * skip.
     */
    fun settleColor(colorHex: String): Result<Boolean> {
        val color = ColorMapper.hexToInt(colorHex)
            ?: return Result.failure(IllegalArgumentException("Bad color: $colorHex"))
        val dimmed = LedAppearance.dim(color, ledBrightnessPercent)
        if (useSysfs()) return SysfsLed.steady(dimmed, PREVIEW_SETTLE_ON_MS.toLong())
        return setWithClear(dimmed, MODE_STEADY, PREVIEW_SETTLE_ON_MS)
    }

    /**
     * Short one-shot preview for the default color swatches: lights the ring for a
     * moment, then the service's own auto-off timer extinguishes it (no settle step).
     */
    fun flashColor(colorHex: String): Result<Boolean> {
        val color = ColorMapper.hexToInt(colorHex)
            ?: return Result.failure(IllegalArgumentException("Bad color: $colorHex"))
        cancelEffects()
        val dimmed = LedAppearance.dim(color, ledBrightnessPercent)
        if (useSysfs()) return SysfsLed.steady(dimmed, PREVIEW_FLASH_ON_MS.toLong())
        return setWithClear(dimmed, MODE_STEADY, PREVIEW_FLASH_ON_MS)
    }

    override fun startAnimation(animationId: String, colorHex: String): Result<Boolean> {
        val color = ColorMapper.hexToInt(colorHex)
            ?: return Result.failure(IllegalArgumentException("Bad color: $colorHex"))
        return when (animationId) {
            Animations.BREATHING -> startBreathing(color)
            Animations.CHARGING -> {
                cancelEffects()
                val dimmed = LedAppearance.dim(color, ledBrightnessPercent)
                if (useSysfs()) return SysfsLed.breath(dimmed, ledTimeoutMs)
                // HyperOS 4 lights one second and stops instead of looping (report 2026-12-21,
                // OS4.0.3.0), so the flash is drawn here: one second lit, one second dark.
                if (!canDrawFrames) return startFlashing(dimmed)
                setWithSpacedClear(dimmed, MODE_FLASH, 1000, 1000)
            }
            Animations.RAINBOW -> startEmulated(rainbowColors())
            Animations.POLICE -> startEmulated(listOf(0xFF0000, 0x0000FF))
            else -> setColor(colorHex) // unsupported animation -> static color
        }
    }

    override fun stop(): Result<Boolean> {
        cancelEffects()
        return turnOffLight()
    }

    /** Extinguishes the camera ring after a preview. */
    fun stopPreview(): Result<Boolean> {
        cancelEffects()
        return turnOffLight()
    }

    private fun cancelEffects() {
        animationJob?.cancel()
        animationJob = null
        val wasFading = fadeJob?.isActive == true
        fadeJob?.cancel()
        fadeJob = null
        val wasBreathing = breathOnRing
        breathOnRing = false
        // A cancelled effect leaves its last frame on the strip. Clear it, or the colour stays until
        // the frame's own auto-off (`setColorCommon` had none at all on HyperOS 3).
        if (wasFading || wasBreathing) clearFrames()
    }

    /**
     * Releases the strip after an effect that drew frames.
     *
     * Where frames apply, the black frame is the clear that sticks: the strip was claimed at the
     * camera style, and `setCustomLight` at that same style is the call the service skips. The ring
     * is turned off too, which releases the claim's own timer. Where no frame is applied, the ring
     * is the only thing left to extinguish.
     */
    private fun clearFrames() {
        if (canDrawFrames && !useSysfs()) sendColourFrame(hasShizukuAccess(), 0)
        turnOffLight()
    }

    /**
     * Draws a breath one frame at a time, through the same primitive as [fade].
     *
     * The strip is claimed once for the whole breath and the frames only recolour it:
     * `setCustomLight` schedules an auto-off on every call, and the marker call that carried
     * `onMs = 0` extinguished the strip outright, which is the cut users still saw (report
     * 2026-11-07). Where frames do not apply, the steady colour is lit instead (see
     * [canDrawFrames]).
     *
     * `flashMode = MODE_BREATH` is still not used: it was sent as unpacked 2000/2000, which the HAL
     * reads as rise 0 / hold 2000 / fall 0 — a flash (issue #6). The packed timings below use
     * flashMode 0, which loops the pattern.
     */
    private fun startBreathing(color: Int): Result<Boolean> {
        val useShizuku = hasShizukuAccess()
        if (!useShizuku && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        cancelEffects()
        val dimmed = LedAppearance.dim(color, ledBrightnessPercent)
        val onMs = ledTimeoutMs
        if (useSysfs()) return SysfsLed.breath(dimmed, onMs)
        val deadline = System.currentTimeMillis() + onMs
        // Resolve the backend once: the Shizuku permission check is two IPC round-trips, and
        // running it between two frames would make the breath stutter.
        fun sendFrame(frameColor: Int): Result<Boolean> = sendColourFrame(useShizuku, frameColor)
        if (!canDrawFrames) {
            // HyperOS 4 drops every frame, but the vendor HAL still runs the chip's own fade:
            // onMs and offMs are two packed 16-bit timings (rise<<16|hold, fall<<16|pause) and
            // flashMode 0 loops them (issue #6, measured on OS4.0.8.0.XPJEUXM). One call, no IPC
            // per frame, and no same-priority skip because the clear above resets the strip.
            val applied = setWithSpacedClear(
                dimmed,
                MODE_STEADY,
                LedAppearance.packedMs(LedAppearance.BREATH_RISE_MS, LedAppearance.BREATH_HOLD_MS),
                LedAppearance.packedMs(LedAppearance.BREATH_FALL_MS, LedAppearance.BREATH_PAUSE_MS),
            )
            if (applied.isFailure) return applied
            breathOnRing = true
            // The service caps the pattern at 30 s, so Aura still owns the off at its own duration.
            animationJob = scope.launch {
                delay(onMs)
                if (isActive) {
                    breathOnRing = false
                    turnOffLight()
                }
            }
            return Result.success(true)
        }
        // The colour transaction has no timer, so the camera scene is claimed for the whole breath
        // or its auto-off extinguishes it at its own deadline.
        val claimed =
            if (useShizuku) transactLightBinder(0, MODE_STEADY, onMs.toInt(), 0, STYLE_CAMERA)
            else transactLightAsRoot(0, MODE_STEADY, onMs.toInt(), 0, STYLE_CAMERA)
        if (claimed.isFailure) return claimed
        // First frame synchronously: the caller needs to know the command reached the service.
        val first = sendFrame(LedAppearance.breathColor(dimmed, LedAppearance.breathLevel(0)))
        if (first.isFailure) return first
        breathOnRing = true
        animationJob = scope.launch {
            var frame = 1
            while (isActive && System.currentTimeMillis() < deadline) {
                sendFrame(LedAppearance.breathColor(dimmed, LedAppearance.breathLevel(frame)))
                    .onFailure { Log.e("AuraLed", "breath frame failed", it) }
                delay(LedAppearance.BREATH_FRAME_MS)
                frame++
            }
            if (isActive) {
                breathOnRing = false
                turnOffLight()
            }
        }
        return Result.success(true)
    }

    /**
     * Reliably extinguishes the light: black with a real on-duration. A bare
     * (0,0,0,0) with onMs=0 — or a 1ms duration — is ignored by miui.lights, so use
     * the same timeout as [setColor]; black reads as "off" immediately and the timer
     * fires as a harmless no-op.
     */
    private fun turnOffLight(): Result<Boolean> =
        setCustomLight(0, MODE_STEADY, ledTimeoutMs.toInt(), 0)

    /**
     * Draws the Charging flash on HyperOS 4, where `MODE_FLASH` lights the ring for one second and
     * stops instead of repeating (report 2026-12-21, OS4.0.3.0). One second lit, one second dark,
     * for the configured duration; each lit step clears first and waits
     * [EMULATED_CLEAR_SETTLE_MS], the sequence that sticks on that service.
     */
    private fun startFlashing(color: Int): Result<Boolean> {
        val useShizuku = hasShizukuAccess()
        if (!useShizuku && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        animationJob = scope.launch {
            val deadline = System.currentTimeMillis() + ledTimeoutMs
            while (isActive && System.currentTimeMillis() < deadline) {
                setWithClear(color, MODE_STEADY, FLASH_STEP_MS.toInt(), EMULATED_CLEAR_SETTLE_MS)
                    .onFailure { Log.e("AuraLed", "flashing frame failed", it) }
                delay(FLASH_STEP_MS)
                if (!isActive || System.currentTimeMillis() >= deadline) break
                transactLight(0, MODE_STEADY, FLASH_STEP_MS.toInt(), 0)
                    .onFailure { Log.e("AuraLed", "flashing off failed", it) }
                delay(FLASH_STEP_MS)
            }
            if (isActive) turnOffLight()
        }
        return Result.success(true)
    }

    /**
     * Emulates a looping animation by sending stepped colours until the timeout expires.
     *
     * Where frames apply (see [canDrawFrames]) each step clears the strip then sends the colour
     * after [EMULATED_CLEAR_SETTLE_MS]. On HyperOS 4.0.8.0 and newer, where [recolourInPlace] is
     * true, that clear is only needed because `setCustomLight` drops a frame whose styleType is
     * not above the last applied one; any higher styleType recolours the active strip in place
     * through the HAL (measured: style 16 then 17 recoloured with no clear and no skip). Emulated
     * animations there therefore send every frame with a fresh, increasing styleType
     * ([nextFrameStyle]): no dark gap between the steps, the hue simply rotates. Older HyperOS 4
     * builds (4.0.3.0) drop those frames and keep the clear-then-colour steps.
     */
    private fun startEmulated(colors: List<Int>): Result<Boolean> {
        cancelEffects()
        if (colors.isEmpty()) return Result.failure(IllegalArgumentException("Empty animation"))
        val useShizuku = hasShizukuAccess()
        val recolour = recolourInPlace && !useSysfs()
        if (recolour && !useShizuku && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        val stepMs = if (recolour) RECOLOUR_FRAME_MS else 400L
        val dimmed = colors.map { LedAppearance.dim(it, ledBrightnessPercent) }
        animationJob = scope.launch {
            val deadline = System.currentTimeMillis() + ledTimeoutMs
            var i = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                if (recolour) {
                    val style = nextFrameStyle()
                    val applied = if (useShizuku) {
                        transactLightBinder(dimmed[i % dimmed.size], MODE_STEADY, ledTimeoutMs.toInt(), 0, style)
                    } else {
                        transactLightAsRoot(dimmed[i % dimmed.size], MODE_STEADY, ledTimeoutMs.toInt(), 0, style)
                    }
                    applied.onFailure { Log.e("AuraLed", "emulated frame failed", it) }
                } else {
                    setWithClear(dimmed[i % dimmed.size], MODE_STEADY, stepMs.toInt(), EMULATED_CLEAR_SETTLE_MS)
                }
                delay(stepMs)
                i++
            }
            turnOffLight()
        }
        return Result.success(true)
    }

    private fun rainbowColors(): List<Int> =
        (0 until 360 step 15).map { h -> android.graphics.Color.HSVToColor(floatArrayOf(h.toFloat(), 1f, 1f)) }

    /**
     * Sets a light after clearing the strip, leaving a settle gap between both
     * transactions ([CLEAR_SETTLE_MS]). Used for one-shot notification emissions:
     * back-to-back clear+color are swallowed by HyperLightsService, so without the
     * gap notifications light the LED for an instant and go dark immediately.
     */
    private fun setWithSpacedClear(color: Int, mode: Int, onMs: Int, offMs: Int): Result<Boolean> {
        if (!hasShizukuAccess() && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        if (useSysfs()) return SysfsLed.steady(color, onMs.toLong())
        val cleared = transactLight(0, MODE_STEADY, ledTimeoutMs.toInt(), 0)
        if (cleared.isFailure) return cleared
        // Block briefly; callers run on background dispatcher threads only.
        runCatching { Thread.sleep(CLEAR_SETTLE_MS) }
        return transactLight(color, mode, onMs, offMs)
    }

    /**
     * Sets a light and reports success/failure. Before applying a non-zero color we
     * clear the strip (color 0) first: HyperLightsService skips a `setCustomLight`
     * whose style/priority matches the currently active strip ("setLedStripLocked SKIP"),
     * which silently drops pure color changes. Clearing resets that state.
     */
    private fun setCustomLight(color: Int, mode: Int, onMs: Int, offMs: Int): Result<Boolean> {
        if (!hasShizukuAccess() && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        if (useSysfs()) return if (color == 0) SysfsLed.off() else SysfsLed.steady(color, onMs.toLong())
        if (color != 0) {
            val cleared = transactLight(0, MODE_STEADY, ledTimeoutMs.toInt(), 0)
            if (cleared.isFailure) return cleared
        }
        return transactLight(color, mode, onMs, offMs)
    }

    /**
     * Clears the camera ring (color 0) then applies [color], both with the same [onMs].
     * The clear resets HyperLightsService's same-priority "SKIP" state and the matching
     * onMs keeps the clear's own auto-off timer from preempting the color.
     */
    private fun setWithClear(
        color: Int,
        mode: Int,
        onMs: Int,
        settleMs: Long = 0L,
    ): Result<Boolean> {
        if (!hasShizukuAccess() && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        if (useSysfs()) return SysfsLed.steady(color, onMs.toLong())
        val cleared = transactLight(0, MODE_STEADY, onMs, 0)
        if (cleared.isFailure) return cleared
        // Block briefly; callers run on background dispatcher threads only.
        if (settleMs > 0) runCatching { Thread.sleep(settleMs) }
        return transactLight(color, mode, onMs, 0)
    }

    /**
     * Fades a steady colour in, holds it, then fades it out, one frame at a time (see
     * [sendColourFrame] for the transaction each frame uses).
     *
     * Only reached where frames apply (see [canDrawFrames]): the frames recolour a strip claimed
     * once for the whole light, because that transaction has no timer. The final clear is still ours
     * to send, and a cancelled fade must clear the ring (see [cancelEffects]).
     */
    private fun fade(color: Int): Result<Boolean> {
        val useShizuku = hasShizukuAccess()
        if (!useShizuku && !RootManager.isAvailable()) {
            return Result.failure(IllegalStateException("Shizuku and root unavailable"))
        }
        val onMs = ledTimeoutMs
        val fadeMs = LedAppearance.fadeMsFor(onMs)
        val stepMs = (fadeMs / FADE_STEPS).coerceAtLeast(10L)
        fun sendFrame(progress: Float): Result<Boolean> =
            sendColourFrame(useShizuku, LedAppearance.fadeColor(color, progress))
        // Take the strip over before fading: a previous camera-style light (and its auto-off timer)
        // would otherwise stay lit under the fade and clear the ring at its deadline.
        val cleared = transactLight(0, MODE_STEADY, onMs.toInt(), 0)
        if (cleared.isFailure) return cleared
        // First frame synchronously: the caller needs to know the command reached the service.
        val first = sendFrame(1f / FADE_STEPS)
        if (first.isFailure) return first
        fadeJob = scope.launch {
            for (step in 2..FADE_STEPS) {
                delay(stepMs)
                sendFrame(step.toFloat() / FADE_STEPS)
                    .onFailure { Log.e("AuraLed", "fade-in frame failed", it) }
            }
            delay((onMs - 2 * fadeMs).coerceAtLeast(0L))
            for (step in FADE_STEPS - 1 downTo 0) {
                delay(stepMs)
                sendFrame(step.toFloat() / FADE_STEPS)
                    .onFailure { Log.e("AuraLed", "fade-out frame failed", it) }
            }
        }
        return Result.success(true)
    }

    /** One animation frame of a colour: `setColorCommon` recolours the strip claimed above. */
    private fun sendColourFrame(useShizuku: Boolean, color: Int): Result<Boolean> =
        if (useShizuku) transactColorCommonBinder(color) else transactColorCommonAsRoot(color)

    /** Binder path without the permission re-check, used for the back-to-back breath frames. */
    private fun transactColorCommonBinder(color: Int): Result<Boolean> {
        val service = serviceBinder()
            ?: return Result.failure(IllegalStateException("miui.lights service unavailable"))
        return runCatching {
            val binder: IBinder = ShizukuBinderWrapper(service)
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                data.writeInt(color)
                data.writeString(PKG)
                data.writeInt(STYLE_RHYTHM)
                data.writeInt(0)
                binder.transact(TRANSACTION_setColorCommon, data, reply, 0)
                reply.readException()
                true
            } finally {
                data.recycle()
                reply.recycle()
            }
        }.onFailure { Log.e("AuraLed", "setColorCommon failed", it) }
    }

    private fun transactColorCommonAsRoot(color: Int): Result<Boolean> {
        val command = "service call $SERVICE $TRANSACTION_setColorCommon " +
            "i32 $color s16 $PKG i32 $STYLE_RHYTHM i32 0"
        // mapCatching, not map: a throw inside `map` escapes the Result and reaches the caller
        // unwrapped, which crashed the app on devices without the service (issue #5).
        return RootManager.run(command).mapCatching { result ->
            if (result.exitCode != 0) {
                throw IllegalStateException("service call exited with ${result.exitCode}: ${result.stdout}")
            }
            true
        }.onFailure { Log.e("AuraLed", "root setColorCommon failed", it) }
    }

    private fun transactLight(
        color: Int,
        mode: Int,
        onMs: Int,
        offMs: Int,
        styleType: Int = STYLE_CAMERA,
    ): Result<Boolean> =
        if (hasShizukuAccess()) {
            transactLightBinder(color, mode, onMs, offMs, styleType)
        } else {
            transactLightAsRoot(color, mode, onMs, offMs, styleType)
        }

    /** Binder path without the permission re-check, used for the back-to-back breath frames. */
    private fun transactLightBinder(
        color: Int,
        mode: Int,
        onMs: Int,
        offMs: Int,
        styleType: Int = STYLE_CAMERA,
    ): Result<Boolean> {
        val service = serviceBinder()
            ?: return Result.failure(IllegalStateException("miui.lights service unavailable"))
        return runCatching {
            val binder: IBinder = ShizukuBinderWrapper(service)

            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                data.writeInt(color)          // color (ARGB, low 24 bits used)
                data.writeInt(mode)           // flashMode: 0 steady, 1 flash, 2 breath
                data.writeInt(onMs)           // on duration
                data.writeInt(offMs)          // off duration
                data.writeInt(0)              // brightnessMode
                data.writeString(PKG)         // must be com.android.camera
                data.writeInt(styleType)      // 12 = camera (force); -1 = marker reset
                data.writeInt(0)              // userId
                binder.transact(TRANSACTION_setCustomLight, data, reply, 0)
                reply.readException()
                true
            } finally {
                data.recycle()
                reply.recycle()
            }
        }.onFailure { Log.e("AuraLed", "setCustomLight failed", it) }
    }

    /**
     * True when this call has to go straight to the ring driver's nodes (issue #7).
     *
     * Three answers, and all of them are needed: Shizuku is not granted, root is held, and
     * `miui.lights` is absent from ServiceManager — a ported OEM ROM or an AOSP/GSI build keeps the
     * kernel driver without the HyperOS service. A phone that has the service keeps the Binder path
     * even when it is rooted, so nothing that works today changes behaviour. The answer is probed
     * once per process: the service cannot appear or leave while the app runs.
     */
    @Volatile
    private var sysfsMode: Boolean? = null

    private fun useSysfs(): Boolean {
        if (hasShizukuAccess()) return false
        sysfsMode?.let { return it }
        if (!RootManager.isAvailable()) return false
        val check = RootManager.run("service check $SERVICE").getOrNull()
        val serviceThere = check != null && check.exitCode == 0 &&
            check.stdout.contains("found") && !check.stdout.contains("not found")
        val use = !serviceThere && SysfsLed.isPresent()
        sysfsMode = use
        return use
    }

    private fun hasShizukuAccess(): Boolean = runCatching {
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun transactLightAsRoot(
        color: Int,
        mode: Int,
        onMs: Int,
        offMs: Int,
        styleType: Int = STYLE_CAMERA,
    ): Result<Boolean> {
        val command = "service call $SERVICE $TRANSACTION_setCustomLight " +
            "i32 $color i32 $mode i32 $onMs i32 $offMs i32 0 " +
            "s16 $PKG i32 $styleType i32 0"
        // mapCatching, not map: a throw inside `map` escapes the Result and reaches the caller
        // unwrapped, which crashed the app on devices without the service (issue #5).
        return RootManager.run(command).mapCatching { result ->
            if (result.exitCode != 0) {
                throw IllegalStateException("service call exited with ${result.exitCode}: ${result.stdout}")
            }
            true
        }.onFailure { Log.e("AuraLed", "root setCustomLight failed", it) }
    }

    /**
     * Cached miui.lights binder. Re-fetching it on every command costs a Shizuku IPC
     * round-trip (~30ms), which shows up as a visible "off" gap between the clear and
     * the new color during previews. Caching keeps that gap to a few ms.
     */
    @Volatile
    private var cachedService: IBinder? = null

    private fun serviceBinder(): IBinder? =
        cachedService ?: runCatching { SystemServiceHelper.getSystemService(SERVICE) }
            .getOrNull()
            ?.also { cachedService = it }
}
