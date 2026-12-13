package dev.aurelio.resonare.audio

import android.media.audiofx.DynamicsProcessing
import android.util.Log
import kotlin.math.sqrt

/**
 * Modo "sessão" (sem root, sem permissão especial): anexa o efeito nativo
 * DynamicsProcessing (Android 9+) à sessão de áudio que um player anunciou.
 * Só oferece o que o DynamicsProcessing tem (EQ multibanda, compressor
 * multibanda, limitador), mas não precisa de captura. É o caminho do Spotify.
 */
class SessionEffectController {

    private val effects = mutableMapOf<Int, DynamicsProcessing>()

    /** Sessões que estão com o EQ aplicado agora. */
    val attachedSessions: Set<Int> get() = effects.keys.toSet()

    /**
     * Deixa os efeitos de acordo com o estado: anexa nas sessões novas, solta as
     * que sumiram e aplica os ajustes atuais em todas. Chamar no thread principal.
     */
    fun sync(sessions: Set<Int>, settings: EqSettings, active: Boolean) {
        val wanted = if (active) sessions else emptySet()
        (effects.keys - wanted).forEach { detach(it) }
        wanted.forEach { sid ->
            val dp = effects[sid] ?: attach(sid, settings.bands().size) ?: return@forEach
            apply(dp, settings)
        }
    }

    fun releaseAll() {
        effects.values.forEach { it.release() }
        effects.clear()
    }

    private fun attach(sessionId: Int, bandCount: Int): DynamicsProcessing? = try {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            /* channelCount = */ 2,
            /* preEqInUse = */ true, bandCount,
            /* mbcInUse = */ false, 0,
            /* postEqInUse = */ false, 0,
            /* limiterInUse = */ true,
        ).build()
        DynamicsProcessing(/* priority = */ 0, sessionId, config).also {
            effects[sessionId] = it
            Log.i(TAG, "EQ anexado à sessão $sessionId")
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Não foi possível anexar à sessão $sessionId", e)
        null
    }

    private fun detach(sessionId: Int) {
        effects.remove(sessionId)?.release()
    }

    private fun apply(dp: DynamicsProcessing, settings: EqSettings) {
        try {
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
            dp.setInputGainAllChannelsTo(settings.preampDb)
            dp.enabled = settings.enabled
        } catch (e: RuntimeException) {
            // Acontece quando outro app com prioridade maior assumiu a sessão.
            Log.w(TAG, "Falha ao ajustar o EQ da sessão", e)
        }
    }

    private companion object {
        const val TAG = "Resonare"
    }
}
