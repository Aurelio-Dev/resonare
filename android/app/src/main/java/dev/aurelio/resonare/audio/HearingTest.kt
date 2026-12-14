package dev.aurelio.resonare.audio

import dev.aurelio.resonare.audio.HearingProfile.Ear
import kotlin.math.abs
import kotlin.random.Random

/**
 * Roteiro do teste auditivo (sem som nem tela: dá para testar na JVM).
 *
 * Em cada frequência de cada ouvido segue o método dos audiômetros
 * (Hughson-Westlake simplificado): começa num nível baixo e audível; ouviu,
 * desce 10 dB; não ouviu, sobe 5 dB. O limiar é o nível do primeiro "ouvi"
 * subindo (logo depois de um "não ouvi" 5 dB abaixo). Antes do primeiro
 * "ouvi" sobe de 10 em 10, sem passar do [CAP_DB].
 *
 * Ordem em cada ouvido: 1, 2, 3, 4, 6 e 8 kHz, de novo 1 kHz (confere se a
 * resposta é estável), 500 e 250 Hz. No meio entram pausas sem bipe: dizer
 * "Ouvi" nelas conta como resposta falsa.
 *
 * Os níveis são dBFS "do fone corrigido": quem toca soma a correção do fone
 * (se ligada) na hora de tocar.
 */
class HearingTest(
    private val ears: List<Ear> = Ear.entries,
    private val random: Random = Random.Default,
    private val catchChance: Double = CATCH_CHANCE,
    private val requiredHits: Int = REQUIRED_HITS,
) {
    /** O que tocar agora. [silent] = pausa sem bipe (confere respostas falsas). */
    data class Trial(val ear: Ear, val freqIndex: Int, val levelDb: Float, val silent: Boolean) {
        val frequencyHz: Double get() = HearingProfile.FREQS[freqIndex]
    }

    private data class Slot(val ear: Ear, val freqIndex: Int, val retest: Boolean)

    private val slots: List<Slot> = ears.flatMap { ear ->
        ORDER.map { Slot(ear, it, false) } + Slot(ear, IDX_1K, true) + LOW_ORDER.map { Slot(ear, it, false) }
    }

    private var slot = 0
    private var level = START_DB
    private var familiarizing = true
    private var ascending = false
    private var trials = 0
    private var lastHeard: Float? = null
    private val ascendHits = HashMap<Float, Int>()
    private var silentNow = false
    private var sinceCatch = 0

    private val results = HashMap<Pair<Ear, Int>, Float>()
    private val retests = HashMap<Ear, Float>()
    private val noResponse = HashSet<Pair<Ear, Int>>()

    var falseAlarms = 0
        private set
    var catchTrials = 0
        private set

    val done: Boolean get() = slot >= slots.size

    /** Fração do teste já feita (0 a 1). */
    val progress: Float get() = slot.toFloat() / slots.size

    fun current(): Trial? {
        val s = slots.getOrNull(slot) ?: return null
        return Trial(s.ear, s.freqIndex, level, silentNow)
    }

    /** Resposta ao que tocou: [heard] = "Ouvi". */
    fun answer(heard: Boolean) {
        if (done) return
        if (silentNow) {
            catchTrials++
            if (heard) falseAlarms++
            silentNow = false
            sinceCatch = 0
            return
        }
        trials++
        sinceCatch++
        if (familiarizing) {
            if (heard) {
                familiarizing = false
                lastHeard = level
                down()
            } else if (level >= CAP_DB) {
                // Não ouviu nem no teto: fica registrado acima do teto.
                finish(CAP_DB + STEP_UP_DB, noResponse = true)
                return
            } else {
                level = (level + STEP_FAMILIAR_DB).coerceAtMost(CAP_DB)
            }
        } else if (heard) {
            lastHeard = level
            if (ascending || level <= FLOOR_DB) {
                val n = (ascendHits[level] ?: 0) + 1
                ascendHits[level] = n
                if (n >= requiredHits || level <= FLOOR_DB) {
                    finish(level)
                    return
                }
            }
            ascending = false
            down()
        } else {
            if (level >= CAP_DB) {
                finish(CAP_DB + STEP_UP_DB, noResponse = lastHeard == null)
                return
            }
            ascending = true
            level = (level + STEP_UP_DB).coerceAtMost(CAP_DB)
        }
        if (trials >= MAX_TRIALS) {
            finish(ascendHits.keys.minOrNull() ?: lastHeard ?: (CAP_DB + STEP_UP_DB))
            return
        }
        maybeCatch()
    }

    /**
     * Recomeça a frequência atual (o volume do celular mudou no meio, então
     * as respostas dela não valem mais).
     */
    fun restartCurrent() {
        if (done) return
        startSlot()
    }

    /** Limiares medidos (dBFS) por frequência de [HearingProfile.FREQS]. */
    fun thresholds(ear: Ear): List<Float?> = HearingProfile.FREQS.indices.map { i ->
        val a = results[ear to i] ?: return@map null
        if (i == IDX_1K) retests[ear]?.let { (a + it) / 2f } ?: a else a
    }

    /** Diferença entre as duas medidas de 1 kHz (dB). Acima de 10 dB, a resposta não estava estável. */
    fun retestDiffDb(ear: Ear): Float? {
        val a = results[ear to IDX_1K] ?: return null
        val b = retests[ear] ?: return null
        return abs(a - b)
    }

    /** Frequências em que não ouviu nem no teto. */
    fun noResponse(ear: Ear): List<Int> = noResponse.filter { it.first == ear }.map { it.second }.sorted()

    private fun down() {
        level = (level - STEP_DOWN_DB).coerceAtLeast(FLOOR_DB)
    }

    private fun finish(threshold: Float, noResponse: Boolean = false) {
        val s = slots[slot]
        if (s.retest) {
            retests[s.ear] = threshold
        } else {
            results[s.ear to s.freqIndex] = threshold
            if (noResponse) this.noResponse += s.ear to s.freqIndex
        }
        slot++
        if (!done) startSlot()
    }

    private fun startSlot() {
        val s = slots[slot]
        // Começa 10 dB acima do limiar da frequência anterior do mesmo
        // ouvido (chega mais rápido), mas nunca mais alto que o início.
        val prev = slots.getOrNull(slot - 1)?.takeIf { it.ear == s.ear }?.let { p ->
            if (p.retest) retests[p.ear] else results[p.ear to p.freqIndex]
        }
        level = prev?.let { (it + NEXT_START_ABOVE_DB).coerceIn(FLOOR_DB, START_DB) } ?: START_DB
        familiarizing = true
        ascending = false
        trials = 0
        lastHeard = null
        ascendHits.clear()
        silentNow = false
    }

    private fun maybeCatch() {
        if (sinceCatch >= MIN_BETWEEN_CATCH && random.nextDouble() < catchChance) silentNow = true
    }

    companion object {
        /** Nível do primeiro bipe (dBFS): baixo, mas audível com o volume em 50%. */
        const val START_DB = -40f
        /** Teto do teste (dBFS): nunca toca mais alto que isso (mais a correção do fone). */
        const val CAP_DB = -15f
        const val FLOOR_DB = -100f
        const val STEP_DOWN_DB = 10f
        const val STEP_UP_DB = 5f
        const val STEP_FAMILIAR_DB = 10f
        const val MAX_TRIALS = 14
        /** "Ouvi" subindo no mesmo nível quantas vezes para fechar o limiar. */
        // 1: o limiar é o primeiro "ouvi" subindo (depois de um "não ouvi" 5 dB
        // abaixo). Com 2 (o dos audiômetros) o teste dobra de tempo (~8 min) e
        // o erro médio só cai de 3,3 para 2,8 dB, menos ainda depois da
        // intensidade de 50%. A 2ª medida de 1 kHz confere a estabilidade.
        const val REQUIRED_HITS = 1
        const val NEXT_START_ABOVE_DB = 10f
        const val CATCH_CHANCE = 0.12
        const val MIN_BETWEEN_CATCH = 4
        const val RETEST_WARN_DB = 10f

        private val IDX_1K = HearingProfile.FREQS.indexOf(1000.0)
        private val ORDER = listOf(1000.0, 2000.0, 3000.0, 4000.0, 6000.0, 8000.0).map { HearingProfile.FREQS.indexOf(it) }
        private val LOW_ORDER = listOf(500.0, 250.0).map { HearingProfile.FREQS.indexOf(it) }
    }
}
