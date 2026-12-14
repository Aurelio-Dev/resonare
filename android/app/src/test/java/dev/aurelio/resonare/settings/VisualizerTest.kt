package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.History3d
import dev.aurelio.resonare.audio.Needle
import dev.aurelio.resonare.audio.PeakHold
import dev.aurelio.resonare.audio.VisualMath
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/** Visualizador dentro do analisador: onda, barras, 3D e ponteiros (app 0.22). */
class VisualizerTest {

    private val points = 240
    private val freqs = DoubleArray(points) { 20.0 * 1000.0.pow(it / (points - 1.0)) }

    @Test
    fun barsTakeTheLoudestBandOfEachGroup() {
        // Tudo em -60, com um pico de -10 dB perto de 1 kHz.
        val db = FloatArray(points) { -60f }
        val k = freqs.indices.minBy { abs(freqs[it] - 1000.0) }
        db[k] = -10f
        for (count in listOf(24, 48, 96)) {
            val bars = VisualMath.bars(db, 20.0, 20000.0, count)
            assertEquals(count, bars.size)
            assertEquals(1, bars.count { it > -59f })
            // A barra do pico fica no meio (log) entre 30 Hz e 16 kHz, onde está 1 kHz.
            val b = bars.indexOfFirst { it > -59f }
            val center = 30.0 * (16000.0 / 30.0).pow((b + 0.5) / count)
            assertTrue("barra $b ($center Hz)", center in 700.0..1400.0)
        }
        // 96 barras nos graves são mais estreitas que uma faixa: interpola, sem buraco.
        val ramp = FloatArray(points) { -80f + it * 0.25f }
        val bars = VisualMath.bars(ramp, 20.0, 20000.0, 96)
        for (i in 1 until bars.size) assertTrue(bars[i] >= bars[i - 1] - 1e-3f)
    }

    @Test
    fun triggerKeepsASineStillOnScreen() {
        val rate = 48000
        val window = 1920 // 40 ms
        val starts = (0 until 5).map { shift ->
            // A mesma senoide de 100 Hz copiada em momentos diferentes.
            val n = window + window / 2
            val l = FloatArray(n) { (0.5 * sin(2 * PI * 100.0 * (it + shift * 137) / rate)).toFloat() }
            val s = VisualMath.triggerStart(l, l, window, rate)
            assertTrue(s in 0..(n - window))
            // Fase no ponto de início: sempre a mesma (subindo por zero, com o atraso do filtro).
            (((s + shift * 137) % (rate / 100)) + rate / 100) % (rate / 100)
        }
        val spread = starts.max() - starts.min()
        assertTrue("fases $starts", spread <= 3)
        // Silêncio: começa no trecho mais recente.
        assertEquals(960, VisualMath.triggerStart(FloatArray(2880), FloatArray(2880), 1920, rate))
    }

    @Test
    fun correlationAndLevels() {
        val a = FloatArray(1000) { sin(it * 0.07f) }
        val b = FloatArray(1000) { -a[it] }
        assertEquals(1f, VisualMath.correlation(a, a), 1e-4f)
        assertEquals(-1f, VisualMath.correlation(a, b), 1e-4f)
        assertEquals(1f, VisualMath.correlation(FloatArray(10), FloatArray(10)), 0f)
        // Seno de amplitude 1: RMS -3 dBFS.
        val s = FloatArray(48000) { sin(2 * PI * 1000.0 * it / 48000).toFloat() }
        assertEquals(-3.01f, VisualMath.rmsDb(s), 0.05f)
        assertEquals(-120f, VisualMath.rmsDb(FloatArray(100)), 0f)
    }

    @Test
    fun needleScales() {
        // VU: -18 dBFS = 0 VU, perto da direita (como nos VU de verdade).
        val zero = VisualMath.needleFraction(-18f, vu = true)
        assertTrue(zero in 0.65f..0.8f)
        assertEquals(0f, VisualMath.needleFraction(-60f, vu = true), 0f)
        assertEquals(1f, VisualMath.needleFraction(-15f, vu = true), 1e-3f)
        assertEquals(1f, VisualMath.needleFraction(0f, vu = true), 0f)
        // dBFS: linear de -60 a 0.
        assertEquals(0.5f, VisualMath.needleFraction(-30f, vu = false), 1e-4f)
        // Inércia: depois de 0,3 s, ~63% do caminho.
        val n = Needle()
        repeat(10) { n.update(1f, 0.03f) }
        assertEquals(0.63f, n.value, 0.03f)
        assertEquals(n.value, n.peak, 0f)
    }

    @Test
    fun peaksHoldThenFall() {
        val p = PeakHold(1, holdSeconds = 0.5f, fallPerSecond = 1f)
        p.update(floatArrayOf(0.9f), 0.03f)
        p.update(floatArrayOf(0.1f), 0.4f)
        assertEquals(0.9f, p.peaks[0], 0f)
        p.update(floatArrayOf(0.1f), 0.2f)
        assertEquals(0.7f, p.peaks[0], 1e-4f)
        repeat(10) { p.update(floatArrayOf(0.1f), 0.2f) }
        assertEquals(0.1f, p.peaks[0], 0f)
    }

    @Test
    fun history3dScrollsBackOneRowPerInterval() {
        val h = History3d(cols = 2, rows = 4)
        h.push(floatArrayOf(0.1f, 0.1f), 0.01f, 0.5f)
        h.push(floatArrayOf(0.2f, 0.2f), 0.01f, 0.5f)
        assertEquals(0.2f, h.row(0)[0], 0f) // a da frente acompanha ao vivo
        h.push(floatArrayOf(0.3f, 0.3f), 0.5f, 0.5f)
        assertEquals(0.3f, h.row(0)[0], 0f)
        assertEquals(0.2f, h.row(1)[0], 0f)
        repeat(5) { h.push(floatArrayOf(0.9f, 0.9f), 0.5f, 0.5f) }
        for (k in 0 until 4) assertEquals(0.9f, h.row(k)[1], 0f)
    }

    @Test
    fun decimateAverages() {
        val src = FloatArray(8) { it.toFloat() }
        val out = FloatArray(4)
        VisualMath.decimate(src, 0, 8, 4, out)
        assertEquals(listOf(0.5f, 2.5f, 4.5f, 6.5f), out.toList())
        val up = FloatArray(4)
        VisualMath.decimate(src, 2, 2, 4, up)
        assertEquals(listOf(2f, 2f, 3f, 3f), up.toList())
    }

    @Test
    fun prefsRememberTheLastStyleOfEachGroupAndSurviveJson() {
        var p = AnalyzerPrefs()
        assertEquals(AnalyzerView.SPECTRUM, p.view)
        p = p.withGroup(visual = true)
        assertEquals(AnalyzerView.WAVE, p.view)
        p = p.withView(AnalyzerView.BARS_3D).withGroup(visual = false).withView(AnalyzerView.SPECTROGRAM)
        assertEquals(AnalyzerView.SPECTROGRAM, p.view)
        assertEquals(AnalyzerView.BARS_3D, p.withGroup(visual = true).view)
        assertEquals(AnalyzerView.SPECTROGRAM, p.withGroup(visual = true).withGroup(visual = false).view)
        assertEquals(4, AnalyzerView.visuals.size)
        assertEquals(3, AnalyzerView.measure.size)

        val v = VisualPrefs(
            after = false, waveLines = WaveLines.XY, waveMs = 70, barCount = 96, barStyle = BarStyle.LINE, barPeaks = false,
            camera = Camera3d.TOP, depthSeconds = 3.5f, vuShow = VuShow.NEEDLES, vuScale = VuScale.DB, vuHold = false,
            keepScreenOn = false,
        )
        val full = p.copy(visual = v)
        assertEquals(full, AnalyzerPrefs.fromJson(JSONObject(full.toJson().toString())))
        // Arquivo antigo (sem os campos novos): padrões.
        val old = AnalyzerPrefs.fromJson(JSONObject("""{"view":"waterfall","show":"after"}"""))
        assertEquals(AnalyzerView.WATERFALL, old.view)
        assertEquals(VisualPrefs(), old.visual)
        // Valores fora do lugar voltam para o padrão / são limitados.
        val bad = VisualPrefs.fromJson(JSONObject("""{"barCount":50,"waveMs":5000,"depth":0.1,"lastVisual":"spectrum"}"""))
        assertEquals(48, bad.barCount)
        assertEquals(VisualPrefs.MAX_WAVE_MS, bad.waveMs)
        assertEquals(VisualPrefs.MIN_DEPTH_S, bad.depthSeconds, 0f)
        assertEquals(AnalyzerView.WAVE, AnalyzerPrefs.fromJson(JSONObject("""{"lastVisual":"spectrum"}""")).lastVisual)
    }
}
