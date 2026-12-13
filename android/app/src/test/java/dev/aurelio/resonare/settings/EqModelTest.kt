package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.EffectCurves
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.ParametricEq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EqModelTest {

    @Test
    fun layoutsFitInTheCoreAndHaveIncreasingFrequencies() {
        GraphicLayout.ALL.forEach { l ->
            assertTrue(l.size <= 32) // kMaxBands do núcleo
            assertEquals(l.bands.map { it.frequencyHz }.sorted(), l.bands.map { it.frequencyHz })
        }
        assertEquals(listOf(5, 10, 15, 25, 31), GraphicLayout.ALL.map { it.size })
        // Mesmas frequências do Viper.
        listOf(10, 15, 25, 31).forEach { n ->
            assertEquals(ViperImport.viperBandFrequencies(n), GraphicLayout.bySize(n)!!.bands.map { it.frequencyHz })
        }
    }

    @Test
    fun graphicBandAtItsCenterGivesItsGain() {
        listOf(GraphicLayout.BANDS_10, GraphicLayout.BANDS_15, GraphicLayout.BANDS_31).forEach { l ->
            val i = l.size / 2
            val g = GraphicEq(l).withGain(i, 6f)
            assertEquals(6.0, EqCurve.totalDb(g.bands(), l.bands[i].frequencyHz), 0.05)
        }
    }

    @Test
    fun changingLayoutKeepsTheSound() {
        // 5 clássico -> 31: a curva tem que ficar praticamente igual.
        val from = GraphicEq(GraphicLayout.CLASSIC_5, listOf(6f, 2f, -3f, 2f, 5f))
        val r = EqFit.convert(from, GraphicLayout.BANDS_31)
        assertTrue("erro ${r.maxErrorDb}", r.maxErrorDb <= 1f)
        val to = GraphicEq(GraphicLayout.BANDS_31, r.gainsDb)
        for (f in listOf(100.0, 500.0, 1000.0, 3000.0, 8000.0)) {
            val a = EqCurve.totalDb(from.bands(), f)
            val b = EqCurve.totalDb(to.bands(), f) + r.offsetDb
            assertTrue("$f Hz: $a vs $b", abs(a - b) < 1.0)
        }
        // Flat continua flat.
        val flat = EqFit.convert(GraphicEq(GraphicLayout.BANDS_10), GraphicLayout.BANDS_25)
        assertTrue(flat.gainsDb.all { it == 0f } && flat.offsetDb == 0f)
    }

    @Test
    fun graphicToParametricIsExact() {
        val g = GraphicEq(GraphicLayout.BANDS_10).withGain(1, 4f).withGain(8, -3f)
        val p = assertNotNull(ParametricEq.fromGraphic(g)).let { ParametricEq.fromGraphic(g)!! }
        assertEquals(2, p.bands.size)
        for (f in listOf(40.0, 62.0, 1000.0, 8000.0)) {
            assertEquals(EqCurve.totalDb(g.bands(), f), EqCurve.totalDb(p.bands(), f), 0.01)
        }
        // 31 bandas mexidas não cabem nas 16 do paramétrico.
        val all = GraphicEq(GraphicLayout.BANDS_31, List(31) { 1f })
        assertNull(ParametricEq.fromGraphic(all))
    }

    @Test
    fun addedBandGoesToTheBiggestGap() {
        var p = ParametricEq(emptyList())
        repeat(ParametricEq.MAX_BANDS + 3) { p = p.added() }
        assertEquals(ParametricEq.MAX_BANDS, p.bands.size)
        assertEquals(p.bands.size, p.bands.map { it.frequencyHz }.toSet().size)
    }

    @Test
    fun modeChoosesWhichEqGoesToTheCore() {
        val s = EqSettings(graphic = GraphicEq(GraphicLayout.BANDS_31))
        assertEquals(31, s.bands().size)
        assertEquals(ParametricEq.DEFAULT_BANDS.size, s.copy(eqMode = EqMode.PARAMETRIC).bands().size)
    }

    @Test
    fun sessionBandsFollowTheCurve() {
        // Modo sessão: a curva vira 31 faixas de ganho fixo.
        val g = GraphicEq(GraphicLayout.BANDS_10).withGain(0, 6f).withGain(6, -4f)
        for (n in listOf(31, 16, 10)) {
            val bands = EqCurve.bandGains(g.bands(), n)
            assertEquals(n, bands.size)
            assertEquals(20000f, bands.last().first)
            assertEquals(bands.map { it.first }.sorted(), bands.map { it.first })
        }
        val b31 = EqCurve.bandGains(g.bands(), 31)
        val at = { hz: Double -> b31.first { it.first >= hz }.second }
        assertEquals(EqCurve.totalDb(g.bands(), 31.0), at(31.0).toDouble(), 1.0)
        assertEquals(-4.0, at(2000.0).toDouble(), 1.0)
        assertEquals(0.0, at(250.0).toDouble(), 1.5)
        // Passa-alta: o fundo fica limitado em -30 dB.
        val hp = listOf(dev.aurelio.resonare.audio.EqBand(dev.aurelio.resonare.audio.FilterType.HIGH_PASS, 2000.0, 0.0, 0.7))
        assertEquals(-30f, EqCurve.bandGains(hp, 31).first().second)
    }

    /** As curvas do modo sessão batem com o que o núcleo mede (core/tests: clarity e alto-falante). */
    @Test
    fun sessionCurvesMatchTheCore() {
        val natural = ClaritySettings(enabled = true, gainDb = 6f, frequencyHz = 4000f)
        assertEquals(0.0, EffectCurves.clarityDb(natural, 100.0), 0.05)
        assertEquals(5.82, EffectCurves.clarityDb(natural, 12000.0), 0.1)
        val presence = natural.copy(mode = ClarityMode.PRESENCE)
        assertEquals(5.57, EffectCurves.clarityDb(presence, 4000.0), 0.1)
        assertEquals(-0.58, EffectCurves.clarityDb(presence, 16000.0), 0.15)
        assertEquals(0.0, EffectCurves.clarityDb(natural.copy(enabled = false), 12000.0), 0.0)
        val speaker = SpeakerSettings(enabled = true, cutoffHz = 150f)
        assertEquals(-38.2, EffectCurves.speakerCutDb(speaker, 50.0), 0.3)
        assertEquals(0.0, EffectCurves.speakerCutDb(speaker, 1000.0), 0.05)
    }
}
