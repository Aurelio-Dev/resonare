package dev.aurelio.resonare.audio

import android.media.audiofx.DynamicsProcessing
import android.util.Log
import dev.aurelio.resonare.ResonareState

/**
 * Modo "sessão" (sem root, sem permissão especial): anexa o efeito nativo
 * DynamicsProcessing (Android 9+) à sessão de áudio que um player anunciou.
 * Só oferece o que o DynamicsProcessing tem (EQ multibanda, compressor
 * multibanda, limitador), mas não precisa de captura. É o caminho do Spotify.
 *
 * Cadeia do DynamicsProcessing: ganho de entrada -> pré-EQ -> compressor
 * multibanda -> pós-EQ -> limitador. Usamos:
 *  - ganho de entrada (por canal): pré-amp + ganho do maximizador + volume
 *    de saída, e o balanço (um lado abaixa);
 *  - pré-EQ: a curva do nosso EQ (gráfico ou paramétrico), somada à do
 *    clarity e à do corte de graves do alto-falante. O pré-EQ do
 *    DynamicsProcessing não tem filtros paramétricos, só faixas com um ganho
 *    cada; então a curva, calculada com os mesmos filtros do núcleo, vai em
 *    31 faixas de 1/3 de oitava (ou 16 ou 10, se o aparelho recusar). Assim o
 *    som fica o mais perto possível do modo captura;
 *  - compressor multibanda (MBC): as 3 bandas do nosso compressor, com os
 *    mesmos cruzamentos, limiar, razão, ataque, soltura e ganho;
 *  - pós-EQ (2 bandas): reforço de graves estático (sem modo dinâmico aqui);
 *  - limitador: teto e soltura do nosso limitador (sem antecipação, então um
 *    pico muito rápido ainda pode passar um pouco do teto).
 * Crossfeed e nivelador de volume não têm equivalente no DynamicsProcessing
 * (ele não mistura canais nem tem controle automático de ganho lento), nem o
 * que não é um EQ: os harmônicos do clarity "Brilho", o grave virtual e a
 * proteção do alto-falante. Esses só existem no modo captura.
 */
class SessionEffectController {

    private val effects = mutableMapOf<Int, DynamicsProcessing>()

    /** Sessões que estão com o EQ aplicado agora. */
    val attachedSessions: Set<Int> get() = effects.keys.toSet()

    /** Partes que o Android recusou, por sessão (ex.: "compressor"). */
    val problems = mutableMapOf<Int, List<String>>()

    /**
     * Deixa os efeitos de acordo com o estado: anexa nas sessões novas, solta as
     * que sumiram e aplica os ajustes atuais em todas. Chamar no thread principal.
     */
    fun sync(sessions: Set<Int>, settings: EqSettings, active: Boolean) {
        val wanted = if (active) sessions else emptySet()
        (effects.keys - wanted).forEach { detach(it) }
        wanted.forEach { sid ->
            // Outro app (ou um efeito que sobrou de antes) pode ter tomado o
            // controle: sem controle, os ajustes são ignorados em silêncio.
            // Solta e anexa de novo para retomar.
            effects[sid]?.let { if (!runCatching { it.hasControl() }.getOrDefault(false)) detach(sid) }
            var dp = effects[sid] ?: attachWithFallback(sid) ?: return@forEach
            // O aparelho pode recusar o número de faixas do pré-EQ só na hora de
            // ajustar: tenta de novo com menos faixas.
            while (!apply(sid, dp, settings) && lowerEqBands()) {
                detach(sid)
                dp = attachWithFallback(sid) ?: return@forEach
            }
        }
    }

    /**
     * Anexa com o número de faixas atual. Se falhar, tenta com menos: se aí
     * der certo, o problema era o número de faixas e ele fica valendo. Se nada
     * der certo (ex.: a sessão já acabou), o número não muda.
     */
    private fun attachWithFallback(sessionId: Int): DynamicsProcessing? {
        attach(sessionId, eqBands)?.let { return it }
        for (n in EQ_BAND_OPTIONS.filter { it < eqBands }) {
            val dp = attach(sessionId, n) ?: continue
            Log.w(TAG, "Pré-EQ: o aparelho não aceitou $eqBands faixas; usando $n")
            eqBands = n
            ResonareState.sessionEqBands.value = n
            return dp
        }
        return null
    }

    /** Passa para a próxima opção menor de faixas do pré-EQ. false se já está na menor. */
    private fun lowerEqBands(): Boolean {
        val next = EQ_BAND_OPTIONS.firstOrNull { it < eqBands } ?: return false
        Log.w(TAG, "Pré-EQ: o aparelho recusou $eqBands faixas, tentando $next")
        eqBands = next
        ResonareState.sessionEqBands.value = next
        return true
    }

    fun releaseAll() {
        effects.values.forEach { it.release() }
        effects.clear()
        problems.clear()
    }

    private fun attach(sessionId: Int, eqBandCount: Int): DynamicsProcessing? = try {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            /* channelCount = */ CHANNELS,
            /* preEqInUse = */ true, eqBandCount,
            /* mbcInUse = */ true, COMPRESSOR_BANDS,
            /* postEqInUse = */ true, BASS_BANDS,
            /* limiterInUse = */ true,
        ).build()
        // Prioridade acima da padrão (0) dos outros equalizadores, para o nosso
        // ganhar o controle; abaixo do silenciador do modo captura (máxima).
        DynamicsProcessing(PRIORITY, sessionId, config).also {
            effects[sessionId] = it
            Log.i(TAG, "EQ anexado à sessão $sessionId ($eqBandCount faixas, controle: ${it.hasControl()})")
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Não foi possível anexar à sessão $sessionId", e)
        null
    }

    private fun detach(sessionId: Int) {
        problems.remove(sessionId)
        effects.remove(sessionId)?.release()
    }

    /**
     * Aplica cada parte separada: se uma falhar (ex.: o Android recusou o
     * compressor), as outras e o liga/desliga continuam valendo. Antes, uma
     * falha no compressor deixava o efeito todo desligado. Retorna false se o
     * pré-EQ foi recusado (para tentar com menos faixas).
     */
    private fun apply(sessionId: Int, dp: DynamicsProcessing, settings: EqSettings): Boolean {
        val failed = mutableListOf<String>()
        fun step(name: String, block: () -> Unit) {
            try {
                block()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Sessão $sessionId: falha ao ajustar $name", e)
                failed += name
            }
        }
        var eqRejected = false
        step("EQ") {
            fun eqOf(bands: List<EqBand>): DynamicsProcessing.Eq {
                val eq = DynamicsProcessing.Eq(true, true, eqBands)
                EqCurve.bandGains(bands, eqBands) { f -> EffectCurves.sessionExtraDb(settings, f) }.forEachIndexed { i, (cutoff, gain) ->
                    eq.setBand(i, DynamicsProcessing.EqBand(true, cutoff, gain))
                }
                return eq
            }
            try {
                if (settings.hasPerChannelBands()) {
                    // Perfil auditivo: uma curva para cada ouvido (0 = esquerda, 1 = direita).
                    for (ch in 0 until CHANNELS) dp.setPreEqByChannelIndex(ch, eqOf(settings.bandsForChannel(ch)))
                } else {
                    dp.setPreEqAllChannelsTo(eqOf(settings.bands()))
                }
            } catch (e: IllegalArgumentException) {
                eqRejected = true
                throw e
            }
        }
        if (!ResonareState.sessionCompressorUnsupported.value) {
            step("compressor") { applyCompressor(dp, settings.compressor) }
        }
        step("graves") { applyBass(dp, settings.bass) }
        val lim = settings.limiter
        step("pré-amp") {
            val drive = if (lim.enabled) lim.driveDb else 0f
            val base = settings.totalPreampDb() + drive
            val (left, right) = settings.output.channelGainsDb()
            // Balanço: um ganho por canal (0 = esquerda, 1 = direita).
            dp.setInputGainbyChannel(0, (base + left).coerceAtLeast(MIN_INPUT_GAIN_DB))
            dp.setInputGainbyChannel(1, (base + right).coerceAtLeast(MIN_INPUT_GAIN_DB))
        }
        step("limitador") {
            dp.setLimiterAllChannelsTo(
                DynamicsProcessing.Limiter(
                    /* inUse = */ true, /* enabled = */ lim.enabled, /* linkGroup = */ 0,
                    /* attackTime = */ LIMITER_ATTACK_MS, /* releaseTime = */ lim.releaseMs,
                    /* ratio = */ LIMITER_RATIO, /* threshold = */ lim.ceilingDb, /* postGain = */ 0f,
                ),
            )
        }
        step("liga/desliga") { dp.enabled = settings.enabled }
        if (failed.isEmpty()) problems.remove(sessionId) else problems[sessionId] = failed
        return !eqRejected
    }

    // MBC de 3 bandas: cada banda vai até a sua frequência de corte.
    private fun applyCompressor(dp: DynamicsProcessing, c: CompressorSettings) {
        val mbc = DynamicsProcessing.Mbc(true, c.enabled, COMPRESSOR_BANDS)
        val cutoffs = listOf(c.lowCrossoverHz, c.highCrossoverHz, 20_000f)
        for (i in 0 until COMPRESSOR_BANDS) {
            val band = c.bands.getOrElse(i) { CompressorBandSettings(ratio = 1f) }
            mbc.setBand(
                i,
                DynamicsProcessing.MbcBand(
                    /* enabled = */ c.enabled, /* cutoffFrequency = */ cutoffs[i],
                    /* attackTime = */ c.attackMs, /* releaseTime = */ c.releaseMs,
                    /* ratio = */ band.ratio, /* threshold = */ band.thresholdDb,
                    /* kneeWidth = */ COMPRESSOR_KNEE_DB, /* noiseGateThreshold = */ -90f,
                    /* expanderRatio = */ 1f, /* preGain = */ 0f,
                    /* postGain = */ if (c.enabled) band.gainDb else 0f,
                ),
            )
        }
        try {
            dp.setMbcAllChannelsTo(mbc)
        } catch (e: IllegalArgumentException) {
            // No Galaxy S25 (One UI) o Android recusa qualquer banda do MBC, até
            // com os valores padrão do próprio Android: o aparelho não oferece o
            // compressor nesse efeito. Para de tentar e avisa na tela.
            ResonareState.sessionCompressorUnsupported.value = true
            throw e
        }
    }

    // Pós-EQ de 2 bandas: tudo até a frequência dos graves recebe o reforço; o
    // resto fica em 0 dB.
    private fun applyBass(dp: DynamicsProcessing, bass: BassSettings) {
        val eq = DynamicsProcessing.Eq(true, true, BASS_BANDS)
        val gain = if (bass.enabled) bass.gainDb else 0f
        eq.setBand(0, DynamicsProcessing.EqBand(true, bass.frequencyHz, gain))
        eq.setBand(1, DynamicsProcessing.EqBand(true, 20_000f, 0f))
        dp.setPostEqAllChannelsTo(eq)
    }

    /** Faixas do pré-EQ que o aparelho aceitou (começa no máximo e só desce). */
    private var eqBands = ResonareState.sessionEqBands.value

    private companion object {
        /** Faixas do pré-EQ, da melhor para a mais simples: 1/3, 2/3 e 1 oitava. */
        val EQ_BAND_OPTIONS = listOf(31, 16, 10)
        const val TAG = "Resonare"
        const val CHANNELS = 2
        const val PRIORITY = 1
        const val BASS_BANDS = 2
        const val COMPRESSOR_BANDS = 3
        const val COMPRESSOR_KNEE_DB = 6f
        const val LIMITER_ATTACK_MS = 1f
        const val LIMITER_RATIO = 10f
        /** Balanço todo para um lado: o outro fica em -60 dB (praticamente mudo). */
        const val MIN_INPUT_GAIN_DB = -60f
    }
}
