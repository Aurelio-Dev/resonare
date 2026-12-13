package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Converte uma curva de EQ com outras bandas (ex.: as 10, 15, 25 ou 31 do
 * ViPER4Android) para as 5 bandas do Resonare.
 *
 * Não dá para copiar banda por banda: as frequências são outras e as nossas
 * pontas são shelves. Então a curva de origem é amostrada em vários pontos
 * (escala logarítmica, 25 Hz a 20 kHz) e os 5 ganhos mais um ganho geral
 * (vai para a pré-amplificação) são ajustados por mínimos quadrados até a
 * resposta dos filtros do Resonare ficar o mais perto possível dela. Os
 * filtros usados aqui são os mesmos do núcleo (fórmulas do RBJ, ver
 * core/src/biquad.cpp).
 */
object EqFit {

    data class Result(
        /** Ganho de cada banda do Resonare, já dentro de ±[EqSettings.MAX_GAIN_DB]. */
        val gainsDb: List<Float>,
        /** Ganho geral da curva (vira pré-amplificação). */
        val offsetDb: Float,
        /** Maior diferença entre a curva de origem e a do Resonare, em dB. */
        val maxErrorDb: Float,
    )

    private const val SAMPLE_RATE = 48000.0
    private const val MIN_HZ = 25.0
    private const val MAX_HZ = 20000.0
    private const val POINTS = 64
    private const val ITERATIONS = 8
    private const val OFFSET_PENALTY = 32.0

    private val grid: DoubleArray = DoubleArray(POINTS) { i ->
        exp(ln(MIN_HZ) + (ln(MAX_HZ) - ln(MIN_HZ)) * i / (POINTS - 1))
    }

    /**
     * Curva de origem: [frequenciesHz] e [gainsDb] do mesmo tamanho, frequências
     * em ordem crescente. Entre bandas, interpolação linear em escala log; fora
     * delas, o valor da ponta.
     */
    fun fit(frequenciesHz: List<Double>, gainsDb: List<Double>): Result {
        require(frequenciesHz.size == gainsDb.size && frequenciesHz.isNotEmpty())
        val target = DoubleArray(POINTS) { interpolate(frequenciesHz, gainsDb, grid[it]) }

        val bands = EqSettings.BANDS
        val n = bands.size + 1 // 5 ganhos + ganho geral
        val p = DoubleArray(n)
        val maxGain = EqSettings.MAX_GAIN_DB.toDouble()

        // Gauss-Newton com um pouco de amortecimento: a resposta em dB de um
        // filtro é quase linear no ganho, então converge em poucas voltas.
        repeat(ITERATIONS) {
            val model = response(p)
            val r = DoubleArray(POINTS) { target[it] - model[it] }
            val jac = Array(POINTS) { DoubleArray(n) }
            val h = 0.25
            for (k in 0 until n) {
                val q = p.copyOf().also { it[k] += h }
                val m2 = response(q)
                for (i in 0 until POINTS) jac[i][k] = (m2[i] - model[i]) / h
            }
            val a = Array(n) { DoubleArray(n) }
            val b = DoubleArray(n)
            for (i in 0 until POINTS) {
                for (x in 0 until n) {
                    b[x] += jac[i][x] * r[i]
                    for (y in 0 until n) a[x][y] += jac[i][x] * jac[i][y]
                }
            }
            for (x in 0 until n) a[x][x] += 1e-3 * (1 + a[x][x])
            // O ganho geral e os ganhos das bandas se compensam (tudo -2 dB e
            // pré-amplificação +2 dB dá o mesmo som). Um custo no ganho geral faz
            // a forma ficar nas bandas, como o usuário espera ver; ele só entra
            // quando a curva inteira está acima ou abaixo de zero.
            val o = bands.size
            a[o][o] += OFFSET_PENALTY
            b[o] -= OFFSET_PENALTY * p[o]
            val step = solve(a, b) ?: return@repeat
            for (k in 0 until n) p[k] += step[k]
            for (k in 0 until bands.size) p[k] = p[k].coerceIn(-maxGain, maxGain)
        }

        val model = response(p)
        var maxErr = 0.0
        for (i in 0 until POINTS) maxErr = maxOf(maxErr, abs(model[i] - target[i]))
        return Result(
            gainsDb = (0 until bands.size).map { round1(p[it]).toFloat() },
            offsetDb = round1(p[bands.size]).toFloat(),
            maxErrorDb = round1(maxErr).toFloat(),
        )
    }

    /** Resposta (dB) das 5 bandas do Resonare com ganhos p[0..4] e ganho geral p[5], na grade. */
    private fun response(p: DoubleArray): DoubleArray {
        val bands = EqSettings.BANDS
        return DoubleArray(POINTS) { i ->
            var db = p[bands.size]
            for (k in bands.indices) {
                val def = bands[k]
                db += biquadDb(def.type, def.frequencyHz, p[k], def.q, grid[i])
            }
            db
        }
    }

    /** Ganho (dB) de um biquad do RBJ na frequência [f]. Mesmas fórmulas de core/src/biquad.cpp. */
    fun biquadDb(type: FilterType, f0: Double, gainDb: Double, q: Double, f: Double): Double {
        if (gainDb == 0.0 && (type == FilterType.PEAKING || type == FilterType.LOW_SHELF || type == FilterType.HIGH_SHELF)) {
            return 0.0
        }
        val w0 = 2 * Math.PI * f0.coerceIn(1.0, SAMPLE_RATE * 0.4995) / SAMPLE_RATE
        val cw = cos(w0)
        val alpha = sin(w0) / (2 * q.coerceAtLeast(0.01))
        val a = 10.0.pow(gainDb / 40)
        val c: DoubleArray = when (type) {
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
        val w = 2 * Math.PI * f / SAMPLE_RATE
        val num = mag2(c[0], c[1], c[2], w)
        val den = mag2(c[3], c[4], c[5], w)
        return 10 * log10(num / den)
    }

    /** |b0 + b1 e^-jw + b2 e^-2jw|² */
    private fun mag2(b0: Double, b1: Double, b2: Double, w: Double): Double {
        val re = b0 + b1 * cos(w) + b2 * cos(2 * w)
        val im = -(b1 * sin(w) + b2 * sin(2 * w))
        return re * re + im * im
    }

    private fun interpolate(fs: List<Double>, gs: List<Double>, f: Double): Double {
        if (f <= fs.first()) return gs.first()
        if (f >= fs.last()) return gs.last()
        val i = fs.indexOfFirst { it >= f }
        val f1 = fs[i - 1]
        val f2 = fs[i]
        val t = (ln(f) - ln(f1)) / (ln(f2) - ln(f1))
        return gs[i - 1] + (gs[i] - gs[i - 1]) * t
    }

    /** Eliminação de Gauss com pivô parcial; null se a matriz for singular. */
    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        val m = Array(n) { i -> a[i].copyOf(n + 1).also { it[n] = b[i] } }
        for (col in 0 until n) {
            val piv = (col until n).maxBy { abs(m[it][col]) }
            if (abs(m[piv][col]) < 1e-12) return null
            val tmp = m[col]; m[col] = m[piv]; m[piv] = tmp
            for (r in col + 1 until n) {
                val k = m[r][col] / m[col][col]
                for (c in col..n) m[r][c] -= k * m[col][c]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = m[r][n]
            for (c in r + 1 until n) s -= m[r][c] * x[c]
            x[r] = s / m[r][r]
        }
        return x
    }

    private fun round1(v: Double) = Math.round(v * 10) / 10.0
}
