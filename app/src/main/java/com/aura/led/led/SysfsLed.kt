package com.aura.led.led

import android.util.Log
import com.aura.led.root.RootManager
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drives the ring through the AW21024 driver's own sysfs nodes, for a rooted ROM that has the
 * driver but no `miui.lights` service (issue #7: ported ColorOS, AOSP/GSI builds).
 *
 * The nodes and their order come from the report in issue #7, measured on a POCO X8 Pro Max
 * (`dash`) under a ported ColorOS with the stock kernel:
 *
 * - `hwen` answers to 1/0 and has to be written **before** an effect: writing 0 to `effect` resets
 *   it, which is why every sequence here starts with `hwen=1`.
 * - `brightness` is 0–255. Aura keeps its own dimming in the colour instead (as on the Binder path),
 *   so this is set to full.
 * - `rgbcolor` is `0xRRGGBB`, `gradient` 0/1, `period` in ms, `repeat` 0 for a loop, `run` 1 to
 *   start and 0 to stop.
 * - `effect` 5 is the driver's own breathing preset.
 *
 * The driver has no timer of its own: the service used to schedule the off, so [steady] and [breath]
 * schedule it here. Every call is one root shell running one line per node — the sequence is written
 * as a whole so a pattern cannot run with half of its timings applied.
 *
 * Not measured on hardware by the Aura project: the sequence follows the report, and the unit tests
 * pin the order and the values, not what the ring does.
 */
object SysfsLed {

    /** The ring driver's directory, named by the kernel node the reporter read back. */
    const val BASE = "/sys/class/leds/aw21024_led"

    private const val TAG = "AuraLed"

    /** `null` until a probe answered; then it is remembered for the process. */
    @Volatile
    private var present: Boolean? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The pending auto-off of the light last applied. */
    @Volatile
    private var offJob: Job? = null

    /** Forces the next [isPresent] to ask again (the driver cannot appear, but root can). */
    fun resetProbe() {
        present = null
    }

    /** True when the nodes exist and root can write them. Probed once. */
    fun isPresent(): Boolean = present ?: probe().also { present = it }

    private fun probe(): Boolean {
        val check = RootManager.run("test -d $BASE && test -w $BASE/hwen && test -w $BASE/run && echo aura-sysfs")
            .getOrNull()
        return check != null && check.exitCode == 0 && check.stdout.contains("aura-sysfs")
    }

    /** A steady colour for [onMs], then off. */
    fun steady(color: Int, onMs: Long): Result<Boolean> = apply(steadyWrites(color), onMs)

    /** The driver's hardware breath for [onMs], in [color] (the colour of the whole envelope). */
    fun breath(color: Int, onMs: Long): Result<Boolean> = apply(breathWrites(color), onMs)

    fun off(): Result<Boolean> {
        offJob?.cancel()
        offJob = null
        return write(offWrites())
    }

    private fun apply(writes: List<Pair<String, String>>, onMs: Long): Result<Boolean> {
        val written = write(writes)
        if (written.isFailure) return written
        offJob?.cancel()
        offJob = scope.launch {
            delay(onMs.coerceAtLeast(1L))
            if (isActive) write(offWrites())
        }
        return written
    }

    private fun write(writes: List<Pair<String, String>>): Result<Boolean> {
        val script = writes.joinToString("; ") { (node, value) -> "echo $value > $BASE/$node" }
        // mapCatching, not map: a throw inside `map` would escape the Result (issue #5).
        return RootManager.run(script, 5_000L).mapCatching { result ->
            if (result.exitCode != 0) {
                throw IllegalStateException("sysfs write exited with ${result.exitCode}: ${result.stdout}")
            }
            true
        }.onFailure { Log.e(TAG, "sysfs write failed", it) }
    }

    /**
     * A steady colour: the driver on, its own dimming at full (Aura dims the RGB value instead), any
     * leftover pattern reset, then the colour and the start. `run` is last so the strip cannot start
     * on the previous colour.
     */
    fun steadyWrites(color: Int): List<Pair<String, String>> = listOf(
        "hwen" to "1",
        "brightness" to "255",
        "gradient" to "0",
        "period" to "0",
        "repeat" to "0",
        "rgbcolor" to rgbColorHex(color),
        "run" to "1",
    )

    /**
     * The breathing preset: the same enable, the colour, the 3 s cycle, then `effect 5` — after
     * `hwen`, because the driver clears `hwen` when the effect returns to 0.
     */
    fun breathWrites(color: Int): List<Pair<String, String>> = listOf(
        "hwen" to "1",
        "brightness" to "255",
        "rgbcolor" to rgbColorHex(color),
        "gradient" to "0",
        "period" to LedAppearance.BREATH_CYCLE_MS.toString(),
        "repeat" to "0",
        "effect" to "5",
        "run" to "1",
    )

    /** Stop the run, then clear the effect (which also returns `hwen` to 0). */
    fun offWrites(): List<Pair<String, String>> = listOf("run" to "0", "effect" to "0")

    /** `0xRRGGBB`: the node takes no alpha, and the reporter's values are written that way. */
    fun rgbColorHex(color: Int): String = String.format(Locale.ROOT, "0x%06X", color and 0xFFFFFF)
}
