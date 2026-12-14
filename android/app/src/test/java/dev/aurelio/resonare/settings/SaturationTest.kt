package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSaturationSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import dev.aurelio.resonare.audio.SaturationKind
import dev.aurelio.resonare.audio.TapeSettings
import dev.aurelio.resonare.audio.TapeSpeed
import dev.aurelio.resonare.audio.TubeCharacter
import dev.aurelio.resonare.audio.TubeSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Saturação na curva do EQ, gravador de fita e válvula Duplo. */
class SaturationTest {

    private fun roundTrip(s: EqSettings) = SettingsJson.fromJson(JSONObject(SettingsJson.toJson(s).toString()))

    private val saturatedEq = EqSettings(
        eqMode = EqMode.PARAMETRIC,
        parametric = ParametricEq(
            listOf(
                ParametricBand(type = FilterType.LOW_SHELF, frequencyHz = 90f, gainDb = 3f, q = 0.7071f, saturation = 0.5f, saturationKind = SaturationKind.TAPE),
                ParametricBand(frequencyHz = 1000f, q = 1f),
                ParametricBand(frequencyHz = 3000f, gainDb = 2f, q = 0.9f, saturation = 0.4f),
                ParametricBand(enabled = false, frequencyHz = 8000f, saturation = 0.9f),
            ),
        ),
        eqSaturation = EqSaturationSettings(dose = 1.2f, mix = 0.8f, autoGain = false, oversampling = 4, character = -0.3f, beforeGain = true),
    )

    @Test
    fun saturationSurvivesSaveAndLoad() {
        val back = roundTrip(saturatedEq)
        assertEquals(saturatedEq.parametric, back.parametric)
        assertEquals(saturatedEq.eqSaturation, back.eqSaturation)
    }

    @Test
    fun oldSettingsHaveNoSaturation() {
        // Ajustes de antes (sem os campos novos): bandas sem saturação, padrões no resto.
        val json = SettingsJson.toJson(EqSettings(eqMode = EqMode.PARAMETRIC))
        val eq = json.getJSONObject("eq")
        eq.remove("saturation")
        json.remove("tape")
        json.getJSONObject("tube").apply { remove("density"); remove("air") }
        val back = SettingsJson.fromJson(json)
        assertTrue(back.parametric.bands.all { it.saturation == 0f && it.saturationKind == SaturationKind.TUBE })
        assertEquals(EqSaturationSettings(), back.eqSaturation)
        assertEquals(TapeSettings(), back.tape)
        assertEquals(TubeSettings(), back.tube)
        // Banda sem saturação não grava os campos (arquivo igual ao de antes).
        val band = SettingsJson.toJson(EqSettings()).getJSONObject("eq").getJSONArray("parametric").getJSONObject(0)
        assertTrue(!band.has("saturation") && !band.has("saturationKind"))
    }

    @Test
    fun valuesOutOfRangeAreClamped() {
        val json = SettingsJson.toJson(saturatedEq)
        json.getJSONObject("eq").getJSONObject("saturation").put("dose", 9.0).put("oversampling", 16)
        json.getJSONObject("eq").getJSONArray("parametric").getJSONObject(0).put("saturation", 3.0).put("saturationKind", "xyz")
        json.put("tape", JSONObject().put("enabled", true).put("bump", 7.0).put("speed", "lenta").put("wow", -1.0))
        val back = SettingsJson.fromJson(json)
        assertEquals(EqSaturationSettings.MAX_DOSE, back.eqSaturation.dose)
        assertEquals(4, back.eqSaturation.oversampling)
        assertEquals(1f, back.parametric.bands[0].saturation)
        assertEquals(SaturationKind.TUBE, back.parametric.bands[0].saturationKind)
        assertEquals(TapeSettings.MAX_BUMP, back.tape.bump)
        assertEquals(TapeSpeed.MEDIUM, back.tape.speed)
        assertEquals(0f, back.tape.wow)
    }

    @Test
    fun saturatedBandsOnlyInParametricWithSwitchOn() {
        // Só as bandas ligadas com quantidade > 0, na ordem do EQ.
        assertEquals(listOf(90f, 3000f), saturatedEq.saturatedBands().map { it.frequencyHz })
        assertTrue(saturatedEq.copy(eqMode = EqMode.GRAPHIC).saturatedBands().isEmpty())
        assertTrue(saturatedEq.copy(eqSaturation = saturatedEq.eqSaturation.copy(enabled = false)).saturatedBands().isEmpty())
        // A saturação não muda a curva do EQ (os filtros).
        assertEquals(
            saturatedEq.userBands(),
            saturatedEq.copy(parametric = ParametricEq(saturatedEq.parametric.bands.map { it.copy(saturation = 0f) })).userBands(),
        )
    }

    @Test
    fun tapePresets() {
        val ps = TapeSettings.PRESETS
        assertEquals(6, ps.size)
        assertEquals(ps.size, ps.map { it.label }.toSet().size)
        assertEquals(ps.size, ps.map { it.value }.toSet().size)
        assertEquals("Fita 38 padrão", TapeSettings().preset()?.label)
        ps.forEach { p ->
            val s = EqSettings(tape = p.value.copy(enabled = true))
            val back = roundTrip(s).tape
            assertEquals(p.label, back.preset()?.label)
            assertTrue(back.enabled)
        }
        // A cor da fita: a lenta tem mais grave e menos agudo que a rápida.
        val slow = TapeSettings(speed = TapeSpeed.SLOW)
        val fast = TapeSettings(speed = TapeSpeed.FAST)
        assertTrue(slow.bumpDb() > fast.bumpDb())
        assertTrue(slow.trebleHz() < fast.trebleHz())
    }

    @Test
    fun dualTubeSurvivesAndHasPresets() {
        val dual = TubeSettings.PRESETS.filter { it.value.character == TubeCharacter.DUAL }
        assertEquals(listOf("Duplo suave", "Estúdio quente"), dual.map { it.label })
        val s = EqSettings(tube = TubeSettings(enabled = true, character = TubeCharacter.DUAL, density = 0.7f, air = 0.1f))
        assertEquals(s.tube, roundTrip(s).tube)
    }

    @Test
    fun saturationPresets() {
        val sat = FactoryPresets.ALL.filter { it.group == FactoryPresets.Group.SATURATION }
        assertEquals(listOf("Grave de fita", "Voz quente", "Analógico suave", "Brilho de válvula", "Lo-fi quente"), sat.map { it.name })
        sat.forEach { p ->
            assertTrue(p.saturated)
            assertEquals(p.bands.size, p.saturation.size)
            // Do gráfico: troca para o paramétrico e liga a saturação na curva.
            val off = EqSettings(graphic = GraphicEq(GraphicLayout.BANDS_10), eqSaturation = EqSaturationSettings(enabled = false, dose = 0f))
            val eq = FactoryPresets.apply(p, off)
            assertEquals(EqMode.PARAMETRIC, eq.eqMode)
            assertTrue(eq.eqSaturation.enabled)
            assertEquals(1f, eq.eqSaturation.dose)
            assertEquals(off.graphic, eq.graphic)
            assertTrue(eq.saturatedBands().isNotEmpty())
            assertEquals(p, FactoryPresets.active(eq))
            assertEquals(p, FactoryPresets.active(roundTrip(eq)))
            // Mexeu na saturação de uma banda: não é mais.
            val i = p.saturation.indexOfFirst { it.first > 0f }
            val edited = eq.copy(parametric = eq.parametric.withBand(i, eq.parametric.bands[i].copy(saturation = 0.1f)))
            assertNull(FactoryPresets.active(edited))
        }
        // As outras predefinições no paramétrico tiram a saturação das bandas.
        val rock = FactoryPresets.apply(FactoryPresets.byId("rock")!!, saturatedEq)
        assertTrue(rock.parametric.bands.all { it.saturation == 0f })
    }
}
