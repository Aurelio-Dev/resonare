package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.FilterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PresetFileTest {

    private var next = 0
    private val ids = { "id-${next++}" }

    private val vShape = EqSettings(
        preampDb = -2f,
        graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(6f, 2f, -2f, 2f, 6f)),
        bass = BassSettings(enabled = true, gainDb = 8f, frequencyHz = 70f, dynamic = false),
    )

    @Test
    fun exportAndImportRoundTrip() {
        val presets = listOf(UserPreset("a", "V", vShape), UserPreset("b", "Plano", EqSettings()))
        val text = PresetFile.export(presets, "0.7.0")
        val r = PresetFile.read("meus.resonare.json", text.toByteArray()) as FileImport.Ok
        assertEquals(listOf("V", "Plano"), r.presets.map { it.name })
        assertEquals(vShape, r.presets[0].settings)
        assertEquals("Resonare", r.presets[0].source)
        assertTrue(r.presets[0].notes.isEmpty())
    }

    @Test
    fun readsPresetsFromSettingsFile() {
        val state = SavedState(presets = listOf(UserPreset("a", "V", vShape)))
        val r = PresetFile.read("settings.json", state.toJson().toString().toByteArray()) as FileImport.Ok
        assertEquals("V", r.presets.single().name)
    }

    @Test
    fun emptyResonareFileFails() {
        val text = PresetFile.export(emptyList(), "0.7.0")
        assertTrue(PresetFile.read("x.json", text.toByteArray()) is FileImport.Failed)
    }

    @Test
    fun importedNamesNeverOverwrite() {
        val list = listOf(UserPreset("x", "V", EqSettings()))
        val imported = listOf(
            ImportedPreset("V", vShape, "Resonare"),
            ImportedPreset("v", vShape, "Resonare"),
            ImportedPreset("Novo", vShape, "Resonare"),
        )
        val (out, added) = PresetFile.addAll(list, imported, ids)
        assertEquals(listOf("V", "V (2)", "v (3)", "Novo"), out.map { it.name })
        assertEquals(3, added.size)
        assertEquals(EqSettings(), out[0].settings) // o antigo ficou como estava
    }

    @Test
    fun uniqueNameRespectsMaxLength() {
        val long = "x".repeat(Presets.MAX_NAME_LENGTH)
        val name = PresetFile.uniqueName(listOf(UserPreset("a", long, EqSettings())), long)
        assertEquals(Presets.MAX_NAME_LENGTH, name.length)
        assertTrue(name.endsWith(" (2)"))
    }

    @Test
    fun fileNameIsSafe() {
        assertEquals("Fone_ bom.resonare.json", PresetFile.fileName("Fone/ bom"))
        assertEquals("presets.resonare.json", PresetFile.fileName("..."))
    }

    @Test
    fun eqFitMatchesOwnBandsExactly() {
        // Uma curva que o Resonare consegue fazer sozinho tem que voltar igual.
        val gains = listOf(5.0, -3.0, 2.0, -4.0, 6.0)
        val fs = (0 until 40).map { 25.0 * Math.pow(20000.0 / 25.0, it / 39.0) }
        val curve = fs.map { f ->
            GraphicLayout.CLASSIC_5.bands.indices.sumOf { i ->
                val b = GraphicLayout.CLASSIC_5.bands[i]
                EqFit.biquadDb(b.type, b.frequencyHz, gains[i], b.q, f)
            }
        }
        val fit = EqFit.fit(fs, curve, GraphicLayout.CLASSIC_5)
        fit.gainsDb.forEachIndexed { i, g -> assertEquals(gains[i], g.toDouble(), 0.3) }
        assertEquals(0.0, fit.offsetDb.toDouble(), 0.3)
        assertTrue(fit.maxErrorDb < 0.5f)
    }

    @Test
    fun eqFitKeepsShapeInTheBands() {
        // Curva toda +3 dB: as bandas sobem juntas; o ganho geral só completa.
        val fit = EqFit.fit(ViperImport.viperBandFrequencies(10), List(10) { 3.0 })
        // (as bandas vizinhas se somam, então cada uma sobe um pouco menos que 3)
        fit.gainsDb.forEach { assertTrue("$it", it in 1f..4f) }
        assertTrue(abs(fit.offsetDb) < 1f)
        assertTrue(fit.maxErrorDb < 1f)
    }

    @Test
    fun biquadDbAtCenter() {
        assertEquals(6.0, EqFit.biquadDb(FilterType.PEAKING, 1000.0, 6.0, 1.0, 1000.0), 0.01)
        assertEquals(6.0, EqFit.biquadDb(FilterType.LOW_SHELF, 100.0, 6.0, 0.7071, 20.0), 0.2)
    }
}
