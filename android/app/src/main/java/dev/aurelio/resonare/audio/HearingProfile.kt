package dev.aurelio.resonare.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Perfil auditivo: o resultado do teste com bipes (um limiar por frequência em
 * cada ouvido) e a compensação que sai dele, um EQ fixo para cada ouvido.
 *
 * Os limiares ficam guardados como medidos (dBFS do bipe, já descontada a
 * correção do fone quando ela estava ligada), e a curva é calculada a partir
 * deles. Assim dá para mudar a intensidade sem refazer o teste.
 *
 * Como o volume do celular e a sensibilidade do fone são desconhecidos, a
 * medida é relativa: os limiares são comparados com a curva de audição normal
 * (ISO 389-7) e o ponto em que você ouve melhor vira o zero. O EQ só reforça
 * onde você ouve pior que isso, e vale em qualquer volume.
 *
 * Fica nos ajustes de cada saída, junto da correção do fone (é medido com um
 * fone), e não entra nos presets. Não é exame médico.
 */
data class HearingProfile(
    val enabled: Boolean = true,
    /** Quanto da perda é compensada: 0 a 1 (0,5 = metade, a regra dos aparelhos auditivos). */
    val intensity: Float = DEFAULT_INTENSITY,
    /** Quando foi feito o teste (epoch ms). */
    val measuredAt: Long = 0L,
    /** Saída usada no teste ("QCY AilyBuds Pro"). */
    val deviceName: String = "",
    /** O teste foi feito com a correção do fone (AutoEQ) ligada. */
    val withCorrection: Boolean = false,
    /** Limiar em dBFS por frequência de [FREQS] (null = não medido). */
    val left: List<Float?> = emptyList(),
    val right: List<Float?> = emptyList(),
    /** Pausas sem bipe em que a resposta foi "Ouvi" / total de pausas. */
    val falseAlarms: Int = 0,
    val catchTrials: Int = 0,
) {
    /** Perda relativa (dB, >= 0) de um ouvido em cada frequência de [FREQS]; null onde não foi medido. */
    fun lossDb(ear: Ear): List<Float?> {
        val c = zeroLevel() ?: return List(FREQS.size) { null }
        return thresholds(ear).mapIndexed { i, t -> t?.let { max(0f, it - REFERENCE_DB[i] - c) } }
    }

    /** Ganho pedido em cada frequência de [FREQS] (dB): perda x intensidade, até [MAX_GAIN_DB]. */
    fun targetGainsDb(ear: Ear): List<Float> {
        val k = intensity.coerceIn(0f, 1f)
        return lossDb(ear).map { l -> min(MAX_GAIN_DB, (l ?: 0f) * k) }
    }

    fun thresholds(ear: Ear): List<Float?> = (if (ear == Ear.LEFT) left else right).let { t ->
        List(FREQS.size) { t.getOrNull(it) }
    }

    val complete: Boolean get() = (left + right).count { it != null } >= FREQS.size

    /**
     * Filtros dos dois ouvidos, na ordem esquerda e direita, cada um marcado
     * com o canal. Vazio se desligado ou sem compensação.
     */
    fun bands(): List<EqBand> {
        if (!enabled) return emptyList()
        return Ear.entries.flatMap { ear -> earBands(ear) }
    }

    /** Filtros de um ouvido (sem nada quando a curva é plana). */
    fun earBands(ear: Ear): List<EqBand> {
        val target = targetGainsDb(ear)
        if (target.all { it < 0.05f }) return emptyList()
        return fitBands(target, ear.mask)
    }

    /**
     * Pré-amplificação (<= 0) para o maior reforço não estourar: o pico da
     * curva do ouvido com mais reforço.
     */
    fun preampDb(): Float {
        if (!enabled) return 0f
        var peak = 0.0
        for (ear in Ear.entries) {
            val b = earBands(ear)
            if (b.isEmpty()) continue
            for (f in GRID) peak = max(peak, EqCurve.totalDb(b, f))
        }
        return -peak.toFloat()
    }

    /** Diferença entre os ouvidos (dB, maior valor entre as frequências medidas nos dois). */
    fun asymmetryDb(): Float {
        val l = lossDb(Ear.LEFT)
        val r = lossDb(Ear.RIGHT)
        var m = 0f
        for (i in FREQS.indices) {
            val a = l[i] ?: continue
            val b = r[i] ?: continue
            m = max(m, abs(a - b))
        }
        return m
    }

    /** Maior perda relativa medida (dB). */
    fun maxLossDb(): Float = Ear.entries.flatMap { lossDb(it) }.filterNotNull().maxOrNull() ?: 0f

    /** Respostas "Ouvi" nas pausas sem bipe passaram do aceitável. */
    val unreliable: Boolean get() = catchTrials > 0 && falseAlarms * 3 > catchTrials

    /**
     * Zero da escala relativa: a média das 3 frequências (entre os dois
     * ouvidos) em que você ouve melhor, comparadas com a audição normal.
     * Média de 3 em vez do melhor ponto só, para um acerto de sorte não
     * puxar tudo.
     */
    private fun zeroLevel(): Float? {
        val rel = Ear.entries.flatMap { ear -> thresholds(ear).mapIndexedNotNull { i, t -> t?.let { it - REFERENCE_DB[i] } } }
        if (rel.isEmpty()) return null
        return rel.sorted().take(3).average().toFloat()
    }

    enum class Ear(val label: String, val mask: Int) {
        LEFT("Esquerdo", EqBand.LEFT),
        RIGHT("Direito", EqBand.RIGHT),
    }

    companion object {
        /** Frequências do teste (Hz). */
        val FREQS = listOf(250.0, 500.0, 1000.0, 2000.0, 3000.0, 4000.0, 6000.0, 8000.0)

        /**
         * Limiar de audição normal (dB SPL, ISO 389-7 / ISO 226, campo livre)
         * nas mesmas frequências. É a curva com que os limiares são comparados.
         */
        val REFERENCE_DB = listOf(11.4f, 4.4f, 2.4f, -1.3f, -5.7f, -5.4f, 4.4f, 12.6f)

        const val DEFAULT_INTENSITY = 0.5f
        const val MAX_GAIN_DB = 12f
        const val MAX_NAME_LENGTH = 80

        /** Perda relativa a partir da qual o app sugere procurar um especialista. */
        const val ADVICE_LOSS_DB = 30f
        const val ADVICE_ASYMMETRY_DB = 20f

        private val GRID: DoubleArray = EqCurve.logGrid(96, 60.0, 16000.0)

        /**
         * Filtros que fazem a curva de ganhos [target] (um valor por
         * frequência de [FREQS]): um sino em cada frequência (Q de ~1 oitava,
         * ou meia oitava onde os bipes são mais próximos) e uma prateleira de
         * agudos, para o reforço de 8 kHz continuar acima do último bipe sem
         * subir além dele. Os ganhos são acertados por iteração até a
         * resposta passar pelos pontos (os sinos vizinhos se somam).
         */
        fun fitBands(target: List<Float>, mask: Int): List<EqBand> {
            val n = FREQS.size
            val points = FREQS + SHELF_GOAL_HZ
            val goal = DoubleArray(n + 1) { if (it < n) target[it].toDouble() else target[n - 1].toDouble() }
            val gains = goal.copyOf()
            fun build(): List<EqBand> = List(n + 1) { i ->
                if (i == n) EqBand(FilterType.HIGH_SHELF, SHELF_HZ, gains[i], 0.7071, mask)
                else EqBand(FilterType.PEAKING, FREQS[i], gains[i], q(i), mask)
            }
            repeat(FIT_ITERATIONS) {
                val now = build()
                for (i in 0..n) {
                    val err = goal[i] - EqCurve.totalDb(now, points[i])
                    gains[i] = (gains[i] + FIT_STEP * err).coerceIn(-MAX_BAND_DB, MAX_BAND_DB)
                }
            }
            return build().filter { abs(it.gainDb) >= 0.05 }
        }

        /** Q pela distância até as vizinhas (oitava = 1,41; meia oitava = 2,1). */
        private fun q(i: Int): Double {
            val lo = if (i > 0) ln(FREQS[i] / FREQS[i - 1]) else Double.MAX_VALUE
            val hi = if (i < FREQS.size - 1) ln(FREQS[i + 1] / FREQS[i]) else Double.MAX_VALUE
            val octaves = min(lo, hi) / ln(2.0)
            return if (octaves >= 0.9) 1.41 else 2.1
        }

        // Prateleira em 8 kHz com o alvo dela em 14 kHz: o reforço de 8 kHz
        // segue reto até 20 kHz (sem o vale nem o "chifre" de outras posições).
        private const val SHELF_HZ = 8000.0
        private const val SHELF_GOAL_HZ = 14000.0
        private const val FIT_ITERATIONS = 40
        private const val FIT_STEP = 0.6
        private const val MAX_BAND_DB = 15.0
    }
}
