package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqBand
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import kotlin.math.abs
import kotlin.math.ln

/**
 * Leva uma curva de EQ qualquer para uma disposição do EQ gráfico do Resonare
 * (ex.: as 10, 15, 25 ou 31 bandas do ViPER4Android, ou trocar de 5 para 31
 * bandas sem mudar o som).
 *
 * Não dá para copiar banda por banda: no Viper o EQ passa exatamente pelos
 * pontos, e aqui cada banda é um filtro que se soma ao vizinho. Então a curva
 * de origem é amostrada em vários pontos (escala log, 20 Hz a 20 kHz) e os
 * ganhos das bandas, mais um ganho geral (vai para a pré-amplificação), são
 * ajustados por mínimos quadrados até a resposta dos filtros do Resonare
 * ficar o mais perto possível dela. Os filtros são os mesmos do núcleo.
 */
object EqFit {

    data class Result(
        /** Ganho de cada banda, já dentro de ±[EqSettings.MAX_GAIN_DB]. */
        val gainsDb: List<Float>,
        /** Ganho geral da curva (vira pré-amplificação). */
        val offsetDb: Float,
        /** Maior diferença entre a curva de origem e a do Resonare, em dB. */
        val maxErrorDb: Float,
    )

    private const val POINTS = 128
    private const val ITERATIONS = 10
    private const val OFFSET_PENALTY = 32.0
    private const val EDGE_MARGIN = 1.15
    private const val OUTSIDE_WEIGHT = 0.05

    private val grid: DoubleArray = EqCurve.logGrid(POINTS)

    /**
     * Curva de origem por pontos: [frequenciesHz] e [gainsDb] do mesmo tamanho,
     * frequências em ordem crescente. Entre pontos, interpolação linear em
     * escala log; fora deles, o valor da ponta.
     */
    fun fit(
        frequenciesHz: List<Double>,
        gainsDb: List<Double>,
        layout: GraphicLayout = GraphicLayout.DEFAULT,
    ): Result {
        require(frequenciesHz.size == gainsDb.size && frequenciesHz.isNotEmpty())
        return fitTarget(DoubleArray(POINTS) { interpolate(frequenciesHz, gainsDb, grid[it]) }, layout)
    }

    /** Converte um EQ gráfico para outra disposição, mantendo o som o mais igual possível. */
    fun convert(from: GraphicEq, to: GraphicLayout): Result {
        if (from.layout == to) return Result(from.gainsDb, 0f, 0f)
        val bands = from.bands()
        return fitTarget(DoubleArray(POINTS) { EqCurve.totalDb(bands, grid[it]) }, to)
    }

    /**
     * Leva a curva de uns filtros quaisquer (ex.: as poucas bandas de uma
     * predefinição do app) para uma disposição do gráfico.
     *
     * Aqui nenhuma banda passa do maior reforço ou corte da própria curva (mais
     * [GAIN_SLACK_DB]): com poucas bandas, a conta tentaria imitar uma
     * prateleira em 6 kHz subindo +12 dB na de 14 kHz, e o resultado seria
     * um chiado que a curva original não tem.
     */
    fun fitBands(bands: List<EqBand>, layout: GraphicLayout): Result {
        val target = DoubleArray(POINTS) { EqCurve.totalDb(bands, grid[it]) }
        val limit = (target.maxOf { abs(it) } + GAIN_SLACK_DB).coerceAtMost(EqSettings.MAX_GAIN_DB.toDouble())
        return fitTarget(target, layout, limit)
    }

    private const val GAIN_SLACK_DB = 1.0

    private fun fitTarget(
        target: DoubleArray,
        layout: GraphicLayout,
        maxGain: Double = EqSettings.MAX_GAIN_DB.toDouble(),
    ): Result {
        val bands = layout.bands
        val n = bands.size + 1 // ganhos das bandas + ganho geral
        val p = DoubleArray(n)
        if (target.all { abs(it) < 1e-6 }) return Result(List(bands.size) { 0f }, 0f, 0f)

        // Cada banda numa linha: resposta de cada filtro na grade, guardada por
        // ganho para não recalcular o que não mudou.
        val cols = Array(bands.size) { DoubleArray(POINTS) }
        fun bandResponse(k: Int, gain: Double, out: DoubleArray) {
            val d = bands[k]
            for (i in 0 until POINTS) out[i] = EqCurve.biquadDb(d.type, d.frequencyHz, gain, d.q, grid[i])
        }

        // Gauss-Newton com um pouco de amortecimento: a resposta em dB de um
        // filtro é quase linear no ganho, então converge em poucas voltas.
        // Abaixo da primeira banda e acima da última a curva não tem como ser
        // seguida (e no Viper ela nem é definida ali): pesa pouco e não conta no erro.
        val lo = bands.first().frequencyHz / EDGE_MARGIN
        val hi = bands.last().frequencyHz * EDGE_MARGIN
        val weight = DoubleArray(POINTS) { if (grid[it] in lo..hi) 1.0 else OUTSIDE_WEIGHT }

        val tmp = DoubleArray(POINTS)
        repeat(ITERATIONS) {
            for (k in bands.indices) bandResponse(k, p[k], cols[k])
            val model = DoubleArray(POINTS) { i -> p[bands.size] + bands.indices.sumOf { cols[it][i] } }
            val r = DoubleArray(POINTS) { target[it] - model[it] }
            val jac = Array(POINTS) { DoubleArray(n) }
            val h = 0.25
            for (k in bands.indices) {
                bandResponse(k, p[k] + h, tmp)
                for (i in 0 until POINTS) jac[i][k] = (tmp[i] - cols[k][i]) / h
            }
            for (i in 0 until POINTS) jac[i][bands.size] = 1.0
            val a = Array(n) { DoubleArray(n) }
            val b = DoubleArray(n)
            for (i in 0 until POINTS) {
                val w = weight[i]
                for (x in 0 until n) {
                    b[x] += w * jac[i][x] * r[i]
                    for (y in 0 until n) a[x][y] += w * jac[i][x] * jac[i][y]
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
            for (k in bands.indices) p[k] = p[k].coerceIn(-maxGain, maxGain)
        }

        val gains = (bands.indices).map { round1(p[it]) }
        val offset = round1(p[bands.size])
        // Erro com os valores já arredondados, que são os que vão valer.
        var maxErr = 0.0
        for (i in 0 until POINTS) {
            var m = offset
            for (k in bands.indices) {
                val d = bands[k]
                m += EqCurve.biquadDb(d.type, d.frequencyHz, gains[k], d.q, grid[i])
            }
            if (weight[i] == 1.0) maxErr = maxOf(maxErr, abs(m - target[i]))
        }
        return Result(gains.map { it.toFloat() }, offset.toFloat(), round1(maxErr).toFloat())
    }

    /** Ganho (dB) de um biquad do RBJ na frequência [f]. Mesmas fórmulas de core/src/biquad.cpp. */
    fun biquadDb(type: FilterType, f0: Double, gainDb: Double, q: Double, f: Double): Double =
        EqCurve.biquadDb(type, f0, gainDb, q, f)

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
