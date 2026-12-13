package dev.aurelio.resonare.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.util.Log

/**
 * Recebe os anúncios de sessão de áudio que players bem-comportados
 * enviam (ACTION_OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION).
 * Provisório: depois isso vai alimentar um serviço em primeiro plano.
 */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR)
        val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
        when (intent.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION ->
                Log.i("Resonare", "Sessão aberta: $sessionId ($pkg)")
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION ->
                Log.i("Resonare", "Sessão fechada: $sessionId ($pkg)")
        }
    }
}
