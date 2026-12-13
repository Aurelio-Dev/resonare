package dev.aurelio.resonare.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SofaNamesTest {

    @Test
    fun cleanKeepsSofaExtension() {
        assertEquals("KEMAR.sofa", SofaNames.clean("/sdcard/Download/KEMAR.sofa"))
        assertEquals("minha_hrtf.sofa", SofaNames.clean("minha:hrtf"))
        assertEquals("hrtf.sofa", SofaNames.clean("  "))
        assertTrue(SofaNames.clean("x".repeat(200) + ".SOFA").length <= SofaNames.MAX_LENGTH)
        assertEquals("KEMAR", SofaNames.display("KEMAR.sofa"))
    }

    @Test
    fun recognizesSofaByNameOrHdf5Header() {
        assertTrue(SofaNames.looksLikeSofa("a.SOFA"))
        assertFalse(SofaNames.looksLikeSofa("a.wav"))
        val hdf5 = byteArrayOf(0x89.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(), 13, 10, 26, 10)
        assertTrue(SofaNames.looksLikeSofa("arquivo", hdf5))
        assertFalse(SofaNames.looksLikeSofa("arquivo", "RIFF....".toByteArray()))
    }

    @Test
    fun describe() {
        assertEquals("710 direções · 44,1 kHz · 1,4 m", SofaNames.describe(710, 44100.0, 1.4))
        assertEquals("2.354 direções · 48 kHz · 3,3 m", SofaNames.describe(2354, 48000.0, 3.25))
    }
}
