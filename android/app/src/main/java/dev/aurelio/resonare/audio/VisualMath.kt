package dev.aurelio.resonare.audio

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Contas dos estilos do grupo "Visualizar" do analisador (onda, barras, 3D,
 * ponteiros). Só de tela: nada aqui mexe no som. Sem Android, para poder
 * testar na JVM.
 */
object VisualMath {

    /** Posição (0 a 1) de [db] entre [bottom] e [top]. */
    fun unit(db: Float, bottom: Float, top: Float): Float = ((db - bottom) / (top - bottom)).coerceIn(0f, 1f)

    /**
     * Agrupa o espectro do analisador ([db]: faixas em escala log de
     * [feedMinHz] a [feedMaxHz]) em [count] barras de [loHz] a [hiHz], com o
     * nível mais alto de cada grupo. Barra mais estreita que uma faixa
     * (muitas barras nos graves) interpola entre as vizinhas.
     */
    fun bars(
        db: FloatArray,
        feedMinHz: Double,
        feedMaxHz: Double,
        count: Int,
        loHz: Double = 30.0,
        hiHz: Double = 16_000.0,
        out: FloatArray = FloatArray(count),
    ): FloatArray {
        val n = db.size
        if (n == 0 || count <= 0) return out
        val span = ln(feedMaxHz / feedMinHz)
        fun index(f: Double) = (ln(f / feedMinHz) / span * (n - 1)).coerceIn(0.0, n - 1.0)
        fun at(x: Double): Float {
            val i = floor(x).toInt().coerceIn(0, n - 1)
            val j = (i + 1).coerceAtMost(n - 1)
            val t = (x - i).toFloat()
            return db[i] + (db[j] - db[i]) * t
        }
        val ratio = hiHz / loHz
        for (b in 0 until count) {
            val i0 = index(loHz * ratio.pow(b / count.toDouble()))
            val i1 = index(loHz * ratio.pow((b + 1) / count.toDouble()))
            val first = ceil(i0).toInt()
            val last = floor(i1).toInt()
            out[b] = if (last >= first) {
                var m = Float.NEGATIVE_INFINITY
                for (i in first..last) m = max(m, db[i])
                m
            } else {
                at((i0 + i1) / 2)
            }
        }
        return out
    }

    /**
     * Onde começar a janela do osciloscópio para a onda ficar parada na tela
     * (como o "trigger" de um osciloscópio): a primeira subida por zero da
     * média dos dois lados, filtrada abaixo de ~250 Hz para não pular a cada
     * detalhe agudo, entre 0 e size - [window]. Sem subida: o fim (o trecho
     * mais recente).
     */
    fun triggerStart(left: FloatArray, right: FloatArray, window: Int, sampleRate: Int): Int {
        val last = minOf(left.size, right.size) - window
        if (last <= 0) return 0
        val a = exp(-2.0 * Math.PI * 250.0 / sampleRate.coerceAtLeast(1)).toFloat()
        var y = 0f
        var armed = false
        // Aquece o filtro num trecho curto antes de procurar.
        val warm = minOf(last, (sampleRate / 250).coerceAtLeast(1))
        for (i in 0..last) {
            val x = (left[i] + right[i]) * 0.5f
            y = x + a * (y - x)
            if (i < warm) continue
            if (y < -1e-4f) armed = true
            else if (armed && y >= 0f) return i
        }
        return last
    }

    /** Correlação estéreo (-1 a 1) no trecho [from, to). Silêncio lê +1. */
    fun correlation(left: FloatArray, right: FloatArray, from: Int = 0, to: Int = minOf(left.size, right.size)): Float {
        var lr = 0.0
        var ll = 0.0
        var rr = 0.0
        for (i in from until to) {
            lr += left[i].toDouble() * right[i]
            ll += left[i].toDouble() * left[i]
            rr += right[i].toDouble() * right[i]
        }
        val d = sqrt(ll * rr)
        if (d < 1e-12) return 1f
        return (lr / d).toFloat().coerceIn(-1f, 1f)
    }

    /** Média (RMS) em dBFS do trecho [from, to); -120 = silêncio. */
    fun rmsDb(x: FloatArray, from: Int = 0, to: Int = x.size): Float {
        if (to <= from) return -120f
        var s = 0.0
        for (i in from until to) s += x[i].toDouble() * x[i]
        val rms = sqrt(s / (to - from))
        return if (rms < 1e-6) -120f else (20 * log10(rms)).toFloat()
    }

    /** dBFS que lê 0 VU (referência comum de estúdio). */
    const val VU_REFERENCE_DBFS = -18f
    const val VU_MIN = -20f
    const val VU_MAX = 3f

    /**
     * Posição (0 a 1) do ponteiro. [vu] = true: escala VU de -20 a +3 em
     * tensão, como num VU de verdade (o 0 fica perto da direita); false:
     * dBFS de -60 a 0, linear.
     */
    fun needleFraction(dbfs: Float, vu: Boolean): Float {
        if (!vu) return unit(dbfs, -60f, 0f)
        val v = dbfs - VU_REFERENCE_DBFS
        val lo = 10.0.pow(VU_MIN / 20.0)
        val hi = 10.0.pow(VU_MAX / 20.0)
        return ((10.0.pow(v / 20.0) - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Encolhe [count] amostras de [src] (a partir de [from]) para [points]
     * pontos em [out], pela média de cada grupo (ou repetindo, se há menos
     * amostras que pontos).
     */
    fun decimate(src: FloatArray, from: Int, count: Int, points: Int, out: FloatArray) {
        if (points <= 0) return
        for (p in 0 until points) {
            val a = from + (p.toLong() * count / points).toInt()
            val b = maxOf(a + 1, from + ((p + 1).toLong() * count / points).toInt())
            var s = 0f
            var k = 0
            for (i in a until minOf(b, src.size)) {
                s += src[i]
                k++
            }
            out[p] = if (k == 0) 0f else s / k
        }
    }
}

/**
 * Marca de pico de cada barra: sobe na hora, segura [holdSeconds] e depois
 * cai [fallPerSecond] (em fração da altura por segundo).
 */
class PeakHold(size: Int, private val holdSeconds: Float = 0.6f, private val fallPerSecond: Float = 0.8f) {
    val peaks = FloatArray(size)
    private val age = FloatArray(size)

    fun update(values: FloatArray, dt: Float) {
        for (i in peaks.indices) {
            val v = values.getOrElse(i) { 0f }
            if (v >= peaks[i]) {
                peaks[i] = v
                age[i] = 0f
            } else {
                age[i] += dt
                if (age[i] > holdSeconds) peaks[i] = max(v, peaks[i] - fallPerSecond * dt)
            }
        }
    }
}

/**
 * Ponteiro com a inércia de um VU (~300 ms para chegar perto do valor) e
 * marca de pico que segura [holdSeconds].
 */
class Needle(private val tauSeconds: Float = 0.3f, private val holdSeconds: Float = 2f) {
    var value = 0f
        private set
    var peak = 0f
        private set
    private var age = 0f

    fun update(target: Float, dt: Float) {
        val k = 1f - exp(-dt / tauSeconds)
        value += (target - value) * k
        if (value >= peak) {
            peak = value
            age = 0f
        } else {
            age += dt
            if (age > holdSeconds) peak = max(value, peak - 0.5f * dt)
        }
    }

    fun reset() {
        value = 0f
        peak = 0f
        age = 0f
    }
}

/**
 * Histórico do visualizador 3D: as últimas [rows] linhas de [cols] barras
 * (0 a 1), a mais nova na frente. Uma linha entra a cada [intervalSeconds]
 * (a profundidade escolhida dividida pelas linhas); entre uma e outra, a
 * linha da frente acompanha o som ao vivo.
 */
class History3d(val cols: Int, val rows: Int) {
    private val data = Array(rows) { FloatArray(cols) }
    private var head = 0
    private var clock = 0f

    /** Linha [k] (0 = a da frente, a mais nova). */
    fun row(k: Int): FloatArray = data[((head - k) % rows + rows) % rows]

    fun push(values: FloatArray, dt: Float, intervalSeconds: Float) {
        clock += dt
        if (clock >= intervalSeconds) {
            clock %= intervalSeconds.coerceAtLeast(1e-3f)
            head = (head + 1) % rows
        }
        values.copyInto(data[head], endIndex = minOf(cols, values.size))
    }

    fun clear() {
        for (r in data) r.fill(0f)
        clock = 0f
    }
}
