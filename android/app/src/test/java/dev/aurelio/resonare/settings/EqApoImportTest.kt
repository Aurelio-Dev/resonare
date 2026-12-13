package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.HeadphoneCorrection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqApoImportTest {

    // ParametricEQ.txt do AutoEQ (QCY HT10 AilyBuds Pro+ ANC off, Regan Cipher).
    private val autoEq = """
        Preamp: -6.5 dB
        Filter 1: ON LSC Fc 105 Hz Gain 6.7 dB Q 0.70
        Filter 2: ON PK Fc 828 Hz Gain -3.1 dB Q 0.24
        Filter 3: ON PK Fc 3908 Hz Gain 7.7 dB Q 1.15
        Filter 4: ON PK Fc 95 Hz Gain -4.9 dB Q 0.97
        Filter 5: ON PK Fc 224 Hz Gain 3.8 dB Q 1.72
        Filter 6: ON HSC Fc 10000 Hz Gain 5.2 dB Q 0.70
        Filter 7: ON PK Fc 8858 Hz Gain -2.3 dB Q 4.20
        Filter 8: ON PK Fc 981 Hz Gain 1.1 dB Q 3.39
        Filter 9: ON PK Fc 2035 Hz Gain -0.5 dB Q 2.65
        Filter 10: ON PK Fc 649 Hz Gain -0.7 dB Q 2.97
    """.trimIndent()

    @Test
    fun readsAutoEqParametric() {
        assertTrue(EqApoImport.looksLike(autoEq))
        val p = EqApoImport.parse(autoEq)!!
        assertEquals(-6.5f, p.preampDb, 1e-6f)
        assertEquals(10, p.filters.size)
        assertEquals(FilterType.LOW_SHELF, p.filters[0].type)
        assertEquals(105f, p.filters[0].frequencyHz)
        assertEquals(6.7f, p.filters[0].gainDb, 1e-6f)
        assertEquals(0.7f, p.filters[0].q, 1e-6f)
        assertEquals(FilterType.HIGH_SHELF, p.filters[5].type)
        assertTrue(p.notes.isEmpty())
    }

    @Test
    fun becomesCorrectionNamedAfterFile() {
        val r = EqApoImport.toCorrection(autoEq, "QCY HT10 AilyBuds Pro+ (ANC off) ParametricEQ.txt")
        r as EqApoImport.CorrectionResult.Ok
        assertEquals("QCY HT10 AilyBuds Pro+ (ANC off)", r.correction.name)
        assertEquals(-6.5f, r.correction.preampDb, 1e-6f)
        assertEquals(10, r.correction.filters.size)
        assertTrue(r.notes.isEmpty())
    }

    @Test
    fun becomesParametricPreset() {
        val p = EqApoImport.toPreset(autoEq, "Meu fone ParametricEQ.txt")!!
        assertEquals("Meu fone", p.name)
        assertEquals(EqMode.PARAMETRIC, p.settings.eqMode)
        assertEquals(10, p.settings.parametric.bands.size)
        assertEquals(-6.5f, p.settings.preampDb, 1e-6f)
    }

    @Test
    fun presetFileRecognizesTxtAndOffersCorrection() {
        val r = PresetFile.read("Fone ParametricEQ.txt", autoEq.toByteArray())
        r as FileImport.Ok
        val p = r.presets.single()
        assertEquals(EqApoImport.SOURCE, p.source)
        assertNotNull(p.correction)
        assertNull(p.settings.correction)
    }

    @Test
    fun equalizerApoVariants() {
        val text = """
            # comentário
            Device: Fones
            Channel: all
            Preamp: -3 dB
            Preamp: -1,5 dB
            Filter: ON PEQ Fc 1000 Hz Gain -2 dB BW Oct 1.0
            Filter 2: OFF PK Fc 2000 Hz Gain 3 dB Q 2
            Filter 3: ON LS Fc 80 Hz Gain 4 dB
            Filter 4: ON HP Fc 25 Hz
            Filter 5: ON LS 6dB Fc 100 Hz Gain 2 dB
            Filter 6: ON NO Fc 50 Hz
            Delay: 5 ms
            Channel: R
            Filter 7: ON PK Fc 500 Hz Gain 9 dB Q 1
        """.trimIndent()
        val p = EqApoImport.parse(text)!!
        assertEquals(-4.5f, p.preampDb, 1e-6f)
        assertEquals(5, p.filters.size) // NO ignorado, canal R ignorado
        assertEquals(1.414f, p.filters[0].q, 0.01f) // 1 oitava
        assertFalse(p.filters[1].enabled)
        assertEquals(0.7071f, p.filters[2].q, 1e-4f)
        assertEquals(FilterType.HIGH_PASS, p.filters[3].type)
        assertEquals(0.5f, p.filters[4].q, 1e-6f)
        val kinds = p.notes.map { it.kind }
        assertTrue(ImportNote.Kind.IGNORED in kinds)
        assertTrue(ImportNote.Kind.APPROX in kinds)
        assertTrue(ImportNote.Kind.INFO in kinds)

        // Na correção, o filtro desligado fica de fora.
        val c = EqApoImport.toCorrection(text, "config.txt") as EqApoImport.CorrectionResult.Ok
        assertEquals(4, c.correction.filters.size)
        assertEquals("Fone importado", c.correction.name)
    }

    @Test
    fun graphicEqGoesToPresetButNotCorrection() {
        val text = "GraphicEQ: 20 -2; 100 0; 1000 3; 10000 -1; 20000 -4"
        assertTrue(EqApoImport.looksLike(text))
        assertTrue(EqApoImport.toCorrection(text, "x GraphicEQ.txt") is EqApoImport.CorrectionResult.Failed)
        val p = EqApoImport.toPreset(text, "x GraphicEQ.txt")!!
        assertEquals(EqMode.GRAPHIC, p.settings.eqMode)
        assertEquals(31, p.settings.graphic.layout.size)
    }

    @Test
    fun tooManyFiltersAndExtremeValues() {
        val text = buildString {
            appendLine("Preamp: -40 dB")
            for (i in 1..20) appendLine("Filter $i: ON PK Fc ${i * 100} Hz Gain 30 dB Q 40")
        }
        val r = EqApoImport.toCorrection(text, "a.txt") as EqApoImport.CorrectionResult.Ok
        assertEquals(HeadphoneCorrection.MAX_FILTERS, r.correction.filters.size)
        assertEquals(HeadphoneCorrection.MIN_PREAMP_DB, r.correction.preampDb)
        assertTrue(r.correction.filters.all { it.gainDb == 15f && it.q == 12f })
        assertEquals(3, r.notes.size)
    }

    @Test
    fun notEqApo() {
        assertFalse(EqApoImport.looksLike("olá mundo"))
        assertNull(EqApoImport.parse("nada aqui: 1"))
        assertTrue(EqApoImport.toCorrection("texto qualquer", "a.txt") is EqApoImport.CorrectionResult.Failed)
    }
}
