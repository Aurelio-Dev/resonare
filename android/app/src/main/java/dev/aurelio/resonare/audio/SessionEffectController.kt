package dev.aurelio.resonare.audio

import android.media.audiofx.DynamicsProcessing
import android.util.Log

/**
 * Modo "sessão" (sem root, sem permissão especial): anexa o efeito nativo
 * DynamicsProcessing (Android 9+) à sessão de áudio que um player anunciou.
 * Só oferece o que o DynamicsProcessing tem (EQ multibanda, compressor
 * multibanda, limitador), mas não precisa de captura.
 */
class SessionEffectController {

    private val effects = mutableMapOf<Int, DynamicsProcessing>()

    fun attach(sessionId: Int, bands: List<EqBand>) {
        if (effects.containsKey(sessionId)) return
        try {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                /* channelCount = */ 2,
                /* preEqInUse = */ true, bands.size,
                /* mbcInUse = */ false, 0,
                /* postEqInUse = */ false, 0,
                /* limiterInUse = */ true,
            ).build()
            val dp = DynamicsProcessing(/* priority = */ 0, sessionId, config)
            apply(dp, bands)
            dp.enabled = true
            effects[sessionId] = dp
        } catch (e: RuntimeException) {
            Log.w(TAG, "Não foi possível anexar à sessão $sessionId", e)
        }
    }

    fun detach(sessionId: Int) {
        effects.remove(sessionId)?.release()
    }

    fun releaseAll() {
        effects.values.forEach { it.release() }
        effects.clear()
    }

    private fun apply(dp: DynamicsProcessing, bands: List<EqBand>) {
        // O pré-EQ do DynamicsProcessing é por "cutoff" de banda, não paramétrico:
        // aqui é uma aproximação simples usando a frequência e o ganho de cada banda.
        val eq = DynamicsProcessing.Eq(true, true, bands.size)
        bands.sortedBy { it.frequencyHz }.forEachIndexed { i, b ->
            eq.setBand(i, DynamicsProcessing.EqBand(true, b.frequencyHz.toFloat(), b.gainDb.toFloat()))
        }
        dp.setPreEqAllChannelsTo(eq)
    }

    private companion object {
        const val TAG = "Resonare"
    }
}
