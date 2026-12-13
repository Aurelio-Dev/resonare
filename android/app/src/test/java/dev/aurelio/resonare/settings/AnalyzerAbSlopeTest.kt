package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqAb
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Analisador (preferências), comparação A/B e corte de 24 dB/oitava (app 0.17). */
class AnalyzerAbSlopeTest {

    private fun highPass(slope: Int, q: Float = 0.7071f) =
        ParametricBand(type = FilterType.HIGH_PASS, frequencyHz = 100f, q = q, slopeDbPerOct = slope)

    @Test
    fun steepCutIsTwoButterworthStagesWithTwiceTheSlope() {
        val gentle = ParametricEq(listOf(highPass(12)))
        val steep = ParametricEq(listOf(highPass(24)))
        assertEquals(1, gentle.bands().size)
        assertEquals(2, steep.bands().size)
        // Butterworth: -3 dB no corte com Q 0,71, nos dois.
        assertEquals(-3.0, EqCurve.totalDb(gentle.bands(), 100.0), 0.1)
        assertEquals(-3.0, EqCurve.totalDb(steep.bands(), 100.0), 0.1)
        // Uma oitava e duas abaixo: ~12 e ~24 dB por oitava.
        val g = EqCurve.totalDb(gentle.bands(), 25.0) - EqCurve.totalDb(gentle.bands(), 50.0)
        val s = EqCurve.totalDb(steep.bands(), 25.0) - EqCurve.totalDb(steep.bands(), 50.0)
        assertEquals(-12.0, g, 1.0)
        assertEquals(-24.0, s, 1.5)
        // Sem pico acima do corte.
        assertTrue(EqCurve.totalDb(steep.bands(), 200.0) < 0.1)
        // Q mais alto dá pico no corte, como no de 12.
        assertTrue(EqCurve.totalDb(ParametricEq(listOf(highPass(24, q = 2f))).bands(), 100.0) > 3.0)
    }

    @Test
    fun slopeOnlyMattersForCutsAndSurvivesJson() {
        val peak = ParametricBand(type = FilterType.PEAKING, gainDb = 3f, slopeDbPerOct = 24)
        assertFalse(peak.steep)
        assertEquals(1, peak.toEqBands().size)
        val eq = EqSettings(eqMode = EqMode.PARAMETRIC, parametric = ParametricEq(listOf(highPass(24), highPass(12))))
        val back = SettingsJson.fromJson(SettingsJson.toJson(eq))
        assertEquals(listOf(24, 12), back.parametric.bands.map { it.slopeDbPerOct })
        // Arquivo antigo (sem "slope") lê como 12.
        val old = SettingsJson.toJson(eq)
        old.getJSONObject("eq").getJSONArray("parametric").getJSONObject(0).remove("slope")
        assertEquals(12, SettingsJson.fromJson(old).parametric.bands[0].slopeDbPerOct)
    }

    @Test
    fun sixteenSteepBandsAndCorrectionFitInTheCore() {
        val eq = EqSettings(eqMode = EqMode.PARAMETRIC, parametric = ParametricEq(List(ParametricEq.MAX_BANDS) { highPass(24) }))
        assertTrue(eq.bands().size + 16 <= 48) // kMaxBands do núcleo
    }

    @Test
    fun abStartsAsCopyAndSwapsOnlyTheEq() {
        val a = EqSettings(preampDb = -3f).let { it.copy(graphic = it.graphic.withGain(2, 4f)) }
        val ab0 = EqAb()
        assertTrue(ab0.same(a))
        // Primeira ida para B: igual ao A.
        val (b, ab1) = ab0.select(1, a)
        assertEquals(a, b)
        assertEquals(1, ab1.active)
        // Mexe no B (EQ e um efeito); volta para A: o EQ volta, o efeito fica.
        val b2 = b.copy(graphic = b.graphic.withGain(2, -6f), preampDb = 0f, bass = b.bass.copy(enabled = true))
        assertFalse(ab1.same(b2))
        val (backToA, ab2) = ab1.select(0, b2)
        assertEquals(a.graphic, backToA.graphic)
        assertEquals(-3f, backToA.preampDb)
        assertTrue(backToA.bass.enabled)
        // E de novo para B: o B mexido.
        val (againB, _) = ab2.select(1, backToA)
        assertEquals(-6f, againB.graphic.gainsDb[2])
        // Copiar A -> B deixa os dois iguais.
        assertTrue(ab2.copyActiveToOther(backToA).same(backToA))
        // Escolher o lado em que já está não muda nada.
        assertEquals(backToA to ab2, ab2.select(0, backToA))
    }

    @Test
    fun analyzerPrefsRoundTripAndTolerateJunk() {
        val p = AnalyzerPrefs(onEq = false, show = AnalyzerShow.AFTER, speed = AnalyzerSpeed.SLOW, peaks = false, eqCurve = false, view = AnalyzerView.WATERFALL)
        assertEquals(p, AnalyzerPrefs.fromJson(JSONObject(p.toJson().toString())))
        assertEquals(AnalyzerPrefs(), AnalyzerPrefs.fromJson(JSONObject("""{"show":"xyz","speed":3}""")))
        assertEquals(AnalyzerPrefs(), AnalyzerPrefs.fromJson(null))
        // Vai junto com o resto dos ajustes salvos.
        val saved = SavedState(analyzer = p)
        assertEquals(p, SavedState.fromJson(JSONObject(saved.toJson().toString())).analyzer)
        assertEquals(AnalyzerPrefs(), SavedState.fromJson(JSONObject("{}")).analyzer)
    }
}
