package com.aura.led.led

/**
 * Which HyperOS 4 builds accept the in-place recolour used by the emulated animations.
 *
 * The HyperOS version is read from `Build.VERSION.INCREMENTAL` ("OS4.0.8.0.XPJEUXM",
 * "OS4.0.3.0.MIXM"). Measured on the POCO X8 Pro:
 * - OS4.0.8.0: a `setCustomLight` whose styleType is a fresh, higher value recolours the lit ring
 *   in place through the HAL (styles 16 then 17, no clear, no SKIP).
 * - OS4.0.3.0: the same frames show nothing at all (report 2026-12-21: Rainbow and Alert dark in
 *   0.8.8), so that build keeps the clear-then-colour emulation 0.8.7 used.
 *
 * Anything that is not recognised falls back to the clear-then-colour path: slower, but it lights
 * on every build.
 */
object HyperOsBuild {

    /**
     * Version triple from an incremental build string, or null when it is not a HyperOS one.
     * "OS4.0.8.0.XPJEUXM" -> 4.0.8; the fourth number is the build number and does not take part.
     */
    fun version(incremental: String?): Triple<Int, Int, Int>? {
        val match = Regex("OS(\\d+)\\.(\\d+)\\.(\\d+)").find(incremental ?: "") ?: return null
        val (major, minor, patch) = match.destructured
        return Triple(
            major.toIntOrNull() ?: return null,
            minor.toIntOrNull() ?: return null,
            patch.toIntOrNull() ?: return null,
        )
    }

    /** True from HyperOS 4.0.8.0 up: the first build measured to recolour in place. */
    fun supportsInPlaceRecolour(incremental: String?): Boolean {
        val (major, minor, patch) = version(incremental) ?: return false
        return when {
            major != 4 -> major > 4
            minor != 0 -> minor > 0
            else -> patch >= 8
        }
    }
}
