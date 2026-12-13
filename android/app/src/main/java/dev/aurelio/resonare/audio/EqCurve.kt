package dev.aurelio.resonare.audio

import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Resposta em frequência dos filtros do EQ, calculada na JVM com as mesmas
 * fórmulas do núcleo (RBJ, ver core/src/biquad.cpp). Usada para desenhar a
 * curva na tela, para o modo sessão (que só aceita ganho por faixa) e para
 * converter curvas (ex.: presets do Viper, troca do número de bandas).
 */
object EqCurve {

    const val SAMPLE_RATE = 48000.0

    /** Ganho (dB) de um biquad do RBJ na frequência [f]. */
    fun biquadDb(type: FilterType, f0: Double, gainDb: Double, q: Double, f: Double, fs: Double = SAMPLE_RATE): Double {
        if (gainDb == 0.0 && type.hasGain) return 0.0
        val c = coeffs(type, f0, gainDb, q, fs)
        val w = 2 * Math.PI * f.coerceAtMost(fs * 0.4999) / fs
        val num = mag2(c[0], c[1], c[2], w)
        val den = mag2(c[3], c[4], c[5], w)
        return 10 * log10(num.coerceAtLeast(1e-30) / den)
    }

    /** Resposta complexa (parte real, parte imaginária) de um biquad do RBJ em [f]. */
    fun biquadResponse(type: FilterType, f0: Double, gainDb: Double, q: Double, f: Double, fs: Double = SAMPLE_RATE): Pair<Double, Double> {
        val c = coeffs(type, f0, gainDb, q, fs)
        val w = 2 * Math.PI * f.coerceAtMost(fs * 0.4999) / fs
        val nr = c[0] + c[1] * cos(w) + c[2] * cos(2 * w)
        val ni = -(c[1] * sin(w) + c[2] * sin(2 * w))
        val dr = c[3] + c[4] * cos(w) + c[5] * cos(2 * w)
        val di = -(c[4] * sin(w) + c[5] * sin(2 * w))
        val d = dr * dr + di * di
        return (nr * dr + ni * di) / d to (ni * dr - nr * di) / d
    }

    /** Coeficientes b0, b1, b2, a0, a1, a2 (sem normalizar). */
    private fun coeffs(type: FilterType, f0: Double, gainDb: Double, q: Double, fs: Double): DoubleArray {
        val w0 = 2 * Math.PI * f0.coerceIn(1.0, fs * 0.4995) / fs
        val cw = cos(w0)
        val alpha = sin(w0) / (2 * q.coerceAtLeast(0.01))
        val a = 10.0.pow(gainDb / 40)
        return when (type) {
            FilterType.PEAKING -> doubleArrayOf(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
            FilterType.LOW_SHELF -> {
                val s = 2 * sqrt(a) * alpha
                doubleArrayOf(
                    a * ((a + 1) - (a - 1) * cw + s), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - s),
                    (a + 1) + (a - 1) * cw + s, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - s,
                )
            }
            FilterType.HIGH_SHELF -> {
                val s = 2 * sqrt(a) * alpha
                doubleArrayOf(
                    a * ((a + 1) + (a - 1) * cw + s), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - s),
                    (a + 1) - (a - 1) * cw + s, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - s,
                )
            }
            FilterType.LOW_PASS -> doubleArrayOf((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
            FilterType.HIGH_PASS -> doubleArrayOf((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
        }
    }

    /** Ganho total (dB) de uma cadeia de bandas em [f]. */
    fun totalDb(bands: List<EqBand>, f: Double): Double =
        bands.sumOf { biquadDb(it.type, it.frequencyHz, it.gainDb, it.q, f) }

    /** [n] frequências em escala log de [fromHz] a [toHz], incluindo as pontas. */
    fun logGrid(n: Int, fromHz: Double = 20.0, toHz: Double = 20000.0): DoubleArray =
        DoubleArray(n) { i -> if (n == 1) fromHz else fromHz * (toHz / fromHz).pow(i / (n - 1.0)) }

    /**
     * A curva das [bands] em [count] faixas com um ganho cada (o que o pré-EQ
     * do DynamicsProcessing aceita): pares (frequência de corte superior da
     * faixa, ganho em dB). As faixas são iguais em escala log de 20 Hz a
     * 20 kHz; o ganho de cada uma é a média (em dB) da curva dentro dela, para
     * um pico estreito entre dois centros não sumir. Ganhos limitados a
     * ±[limitDb] (um passa-alta fundo vira -30 dB, não -100). [extraDb] soma
     * outras curvas (clarity, corte do alto-falante) que não são bandas do EQ.
     */
    fun bandGains(
        bands: List<EqBand>,
        count: Int,
        limitDb: Float = 30f,
        extraDb: (Double) -> Double = { 0.0 },
    ): List<Pair<Float, Float>> {
        val centers = logGrid(count)
        return centers.mapIndexed { i, c ->
            val lo = if (i == 0) c / 1.12 else sqrt(centers[i - 1] * c)
            val hi = if (i == count - 1) 20_000.0 else sqrt(c * centers[i + 1])
            val avg = (0 until 5).sumOf { k ->
                val f = lo * (hi / lo).pow((k + 0.5) / 5)
                totalDb(bands, f) + extraDb(f)
            } / 5
            hi.toFloat() to avg.toFloat().coerceIn(-limitDb, limitDb)
        }
    }

    /** |b0 + b1 e^-jw + b2 e^-2jw|² */
    private fun mag2(b0: Double, b1: Double, b2: Double, w: Double): Double {
        val re = b0 + b1 * cos(w) + b2 * cos(2 * w)
        val im = -(b1 * sin(w) + b2 * sin(2 * w))
        return re * re + im * im
    }
}
