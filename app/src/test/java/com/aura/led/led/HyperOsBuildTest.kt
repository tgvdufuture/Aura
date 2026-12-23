package com.aura.led.led

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The in-place recolour works on HyperOS 4.0.8.0 and shows nothing on 4.0.3.0, so the version read
 * from the build string decides between the smooth frames and the clear-then-colour steps. The rule
 * is pure arithmetic and checked here; an unreadable build has to fall back to the path that lights.
 */
class HyperOsBuildTest {

    @Test
    fun `the HyperOS version is read from the incremental build string`() {
        assertEquals(Triple(4, 0, 8), HyperOsBuild.version("OS4.0.8.0.XPJEUXM"))
        assertEquals(Triple(4, 0, 3), HyperOsBuild.version("OS4.0.3.0.MIXM"))
        assertEquals(Triple(4, 0, 10), HyperOsBuild.version("OS4.0.10.0.XPJEUXM"))
        assertNull(HyperOsBuild.version(null))
        assertNull(HyperOsBuild.version(""))
        assertNull(HyperOsBuild.version("V816.0.5.0.TEST"))
    }

    @Test
    fun `builds from 4_0_8_0 up recolour in place`() {
        assertTrue(HyperOsBuild.supportsInPlaceRecolour("OS4.0.8.0.XPJEUXM"))
        assertTrue(HyperOsBuild.supportsInPlaceRecolour("OS4.0.10.0.XPJEUXM"))
        assertTrue(HyperOsBuild.supportsInPlaceRecolour("OS4.1.0.0.XPJEUXM"))
        assertTrue(HyperOsBuild.supportsInPlaceRecolour("OS5.0.0.0.XPJEUXM"))
    }

    @Test
    fun `older HyperOS 4 builds and unknown strings keep the clear then colour path`() {
        assertFalse(HyperOsBuild.supportsInPlaceRecolour("OS4.0.3.0.MIXM"))
        assertFalse(HyperOsBuild.supportsInPlaceRecolour("OS4.0.7.0.XPJEUXM"))
        assertFalse(HyperOsBuild.supportsInPlaceRecolour(null))
        assertFalse(HyperOsBuild.supportsInPlaceRecolour("V816.0.5.0.TEST"))
    }
}
