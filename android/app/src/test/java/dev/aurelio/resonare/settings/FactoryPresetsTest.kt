package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.ParametricBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FactoryPresetsTest {

    private val grid = EqCurve.logGrid(200, 40.0, 12000.0)

    @Test
    fun idsAndNamesAreUnique() {
        val all = FactoryPresets.ALL
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.name.lowercase() }.toSet().size)
        assertTrue(all.all { it.bands.size <= dev.aurelio.resonare.audio.ParametricEq.MAX_BANDS })
        assertNotNull(FactoryPresets.byId("rock"))
    }

    /** O mesmo preset soa (quase) igual em todas as disposições do gráfico e no paramétrico. */
    @Test
    fun sameSoundInEveryLayout() {
        for (p in FactoryPresets.ALL) {
            val reference = EqSettings(eqMode = EqMode.PARAMETRIC).let { FactoryPresets.apply(p, it) }
            for (layout in GraphicLayout.ALL) {
                val eq = FactoryPresets.apply(p, EqSettings(graphic = GraphicEq(layout)))
                // Forma da curva (o volume geral é conferido à parte, pelo pré-amp).
                val diff = grid.map { f ->
                    (reference.preampDb + EqCurve.totalDb(reference.userBands(), f)) -
                        (eq.preampDb + EqCurve.totalDb(eq.userBands(), f))
                }
                val mean = diff.average()
                val worst = diff.maxOf { abs(it - mean) }
                if (layout != GraphicLayout.CLASSIC_5) assertTrue("${p.name} em ${layout.label}: volume", abs(mean) <= 2.0)
                // 5 bandas (60 Hz e 14 kHz nas prateleiras) é grosso por natureza; a
                // partir de 10 tem que ficar perto.
                val limit = if (layout == GraphicLayout.CLASSIC_5) 6.0 else 1.3
                assertTrue("${p.name} em ${layout.label}: diferença de ${"%.2f".format(worst)} dB", worst <= limit)
            }
        }
    }

    /** Nada passa de 0 dB: o pré-amp desce o tanto do maior reforço. */
    @Test
    fun neverClips() {
        for (p in FactoryPresets.ALL) {
            val modes = GraphicLayout.ALL.map { EqSettings(graphic = GraphicEq(it)) } + EqSettings(eqMode = EqMode.PARAMETRIC)
            for (start in modes) {
                val eq = FactoryPresets.apply(p, start)
                assertTrue(eq.preampDb <= 0f)
                val peak = EqCurve.logGrid(256).maxOf { eq.preampDb + EqCurve.totalDb(eq.userBands(), it) }
                assertTrue("${p.name}: pico ${"%.2f".format(peak)} dB", peak <= 0.3)
            }
        }
        // Curva só de corte não abaixa o volume.
        assertEquals(0f, FactoryPresets.apply(FactoryPresets.byId("bass_cut")!!, EqSettings()).preampDb)
    }

    @Test
    fun keepsLayoutModeAndEverythingElse() {
        val start = EqSettings(
            enabled = false,
            graphic = GraphicEq(GraphicLayout.BANDS_31),
            bass = BassSettings(enabled = true, gainDb = 9f),
            correction = HeadphoneCorrection(name = "Fone", source = "AutoEq", preampDb = -6f),
        )
        val eq = FactoryPresets.apply(FactoryPresets.byId("rock")!!, start)
        assertEquals(GraphicLayout.BANDS_31, eq.graphic.layout)
        assertEquals(EqMode.GRAPHIC, eq.eqMode)
        assertEquals(start.copy(graphic = eq.graphic, preampDb = eq.preampDb), eq)
        assertTrue(!eq.graphic.isFlat)

        val param = FactoryPresets.apply(FactoryPresets.byId("vocal")!!, start.copy(eqMode = EqMode.PARAMETRIC))
        assertEquals(EqMode.PARAMETRIC, param.eqMode)
        assertEquals(start.graphic, param.graphic) // o gráfico guardado não muda
        assertEquals(FactoryPresets.byId("vocal")!!.bands.size, param.parametric.bands.size)
    }

    @Test
    fun activeIsDetectedAndLostAfterEdits() {
        val rock = FactoryPresets.byId("rock")!!
        for (start in listOf(EqSettings(graphic = GraphicEq(GraphicLayout.BANDS_15)), EqSettings(eqMode = EqMode.PARAMETRIC))) {
            val eq = FactoryPresets.apply(rock, start)
            assertEquals(rock, FactoryPresets.active(eq))
            // Efeito por cima: continua sendo o Rock.
            assertEquals(rock, FactoryPresets.active(eq.copy(bass = eq.bass.copy(enabled = true))))
            // Mexeu no EQ: não é mais.
            assertNull(FactoryPresets.active(eq.copy(preampDb = eq.preampDb - 1f)))
        }
        val edited = FactoryPresets.apply(rock, EqSettings(eqMode = EqMode.PARAMETRIC)).let {
            it.copy(parametric = it.parametric.withBand(0, it.parametric.bands[0].copy(gainDb = 1f)))
        }
        assertNull(FactoryPresets.active(edited))
        assertNull(FactoryPresets.active(EqSettings()))
    }

    @Test
    fun activeWithoutComputingAnswersOnlyFromCache() {
        val layout = GraphicLayout.BANDS_25
        val eq = FactoryPresets.apply(FactoryPresets.byId("jazz")!!, EqSettings(graphic = GraphicEq(layout)))
        FactoryPresets.warmUp(layout)
        assertEquals("jazz", FactoryPresets.active(eq, computeMissing = false)?.id)
    }

    /** Sobrevive a salvar e abrir de novo (os ganhos vão para o JSON e voltam iguais). */
    @Test
    fun activeSurvivesSaveAndLoad() {
        val eq = FactoryPresets.apply(FactoryPresets.byId("hiphop")!!, EqSettings(graphic = GraphicEq(GraphicLayout.BANDS_31)))
        val back = SettingsJson.fromJson(org.json.JSONObject(SettingsJson.toJson(eq).toString()))
        assertEquals("hiphop", FactoryPresets.active(back)?.id)
        val p = FactoryPresets.apply(FactoryPresets.byId("podcast")!!, EqSettings(eqMode = EqMode.PARAMETRIC))
        assertEquals("podcast", FactoryPresets.active(SettingsJson.fromJson(org.json.JSONObject(SettingsJson.toJson(p).toString())))?.id)
    }

    @Test
    fun parametricBandsAreEnabled() {
        val eq = FactoryPresets.apply(FactoryPresets.byId("night")!!, EqSettings(eqMode = EqMode.PARAMETRIC))
        assertTrue(eq.parametric.bands.all(ParametricBand::enabled))
    }
}
