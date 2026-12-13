package dev.aurelio.resonare.audio

import android.media.audiofx.DynamicsProcessing
import android.util.Log
import dev.aurelio.resonare.ResonareState
import kotlin.math.sqrt

/**
 * Modo "sessão" (sem root, sem permissão especial): anexa o efeito nativo
 * DynamicsProcessing (Android 9+) à sessão de áudio que um player anunciou.
 * Só oferece o que o DynamicsProcessing tem (EQ multibanda, compressor
 * multibanda, limitador), mas não precisa de captura. É o caminho do Spotify.
 *
 * Cadeia do DynamicsProcessing: ganho de entrada -> pré-EQ -> compressor
 * multibanda -> pós-EQ -> limitador. Usamos:
 *  - ganho de entrada: pré-amp + ganho do maximizador;
 *  - pré-EQ: as 5 bandas do EQ gráfico;
 *  - compressor multibanda (MBC): as 3 bandas do nosso compressor, com os
 *    mesmos cruzamentos, limiar, razão, ataque, soltura e ganho;
 *  - pós-EQ (2 bandas): reforço de graves estático (sem modo dinâmico aqui);
 *  - limitador: teto e soltura do nosso limitador (sem antecipação, então um
 *    pico muito rápido ainda pode passar um pouco do teto).
 * Crossfeed e nivelador de volume não têm equivalente no DynamicsProcessing
 * (ele não mistura canais nem tem controle automático de ganho lento): só
 * existem no modo captura.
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
            val dp = effects[sid] ?: attach(sid, settings.bands().size) ?: return@forEach
            apply(sid, dp, settings)
        }
    }

    fun releaseAll() {
        effects.values.forEach { it.release() }
        effects.clear()
        problems.clear()
    }

    private fun attach(sessionId: Int, bandCount: Int): DynamicsProcessing? = try {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            /* channelCount = */ 2,
            /* preEqInUse = */ true, bandCount,
            /* mbcInUse = */ true, COMPRESSOR_BANDS,
            /* postEqInUse = */ true, BASS_BANDS,
            /* limiterInUse = */ true,
        ).build()
        // Prioridade acima da padrão (0) dos outros equalizadores, para o nosso
        // ganhar o controle; abaixo do silenciador do modo captura (máxima).
        DynamicsProcessing(PRIORITY, sessionId, config).also {
            effects[sessionId] = it
            Log.i(TAG, "EQ anexado à sessão $sessionId (controle: ${it.hasControl()})")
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
     * falha no compressor deixava o efeito todo desligado.
     */
    private fun apply(sessionId: Int, dp: DynamicsProcessing, settings: EqSettings) {
        val failed = mutableListOf<String>()
        fun step(name: String, block: () -> Unit) {
            try {
                block()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Sessão $sessionId: falha ao ajustar $name", e)
                failed += name
            }
        }
        step("EQ") {
            // O pré-EQ do DynamicsProcessing não é paramétrico: cada banda vai até
            // uma frequência de corte. Aproximação: o corte fica no meio
            // (geométrico) entre uma banda e a próxima.
            val bands = settings.bands().sortedBy { it.frequencyHz }
            val eq = DynamicsProcessing.Eq(true, true, bands.size)
            bands.forEachIndexed { i, b ->
                val cutoff = bands.getOrNull(i + 1)?.let { sqrt(b.frequencyHz * it.frequencyHz) } ?: 20_000.0
                eq.setBand(i, DynamicsProcessing.EqBand(true, cutoff.toFloat(), b.gainDb.toFloat()))
            }
            dp.setPreEqAllChannelsTo(eq)
        }
        if (!ResonareState.sessionCompressorUnsupported.value) {
            step("compressor") { applyCompressor(dp, settings.compressor) }
        }
        step("graves") { applyBass(dp, settings.bass) }
        val lim = settings.limiter
        step("pré-amp") {
            val drive = if (lim.enabled) lim.driveDb else 0f
            dp.setInputGainAllChannelsTo(settings.preampDb + drive)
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

    private companion object {
        const val TAG = "Resonare"
        const val PRIORITY = 1
        const val BASS_BANDS = 2
        const val COMPRESSOR_BANDS = 3
        const val COMPRESSOR_KNEE_DB = 6f
        const val LIMITER_ATTACK_MS = 1f
        const val LIMITER_RATIO = 10f
    }
}
