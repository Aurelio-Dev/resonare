package dev.aurelio.resonare.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.util.Log
import dev.aurelio.resonare.ResonareState

/**
 * Recebe os anúncios de sessão de áudio que players bem-comportados
 * (Spotify, YouTube Music, Poweramp...) enviam com
 * ACTION_OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION.
 *
 * Fica registrado no manifesto e também em tempo de execução pelo
 * [dev.aurelio.resonare.ResonareApp], porque desde o Android 8 broadcasts
 * implícitos não chegam a receivers do manifesto.
 */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR)
        val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
        when (intent.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                Log.i("Resonare", "Sessão aberta: $sessionId ($pkg)")
                ResonareState.onSessionOpened(sessionId, pkg)
                if (sessionId > 0) SessionRecovery.onOpened(context, sessionId, pkg)
            }
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                Log.i("Resonare", "Sessão fechada: $sessionId ($pkg)")
                ResonareState.onSessionClosed(sessionId)
                SessionRecovery.onClosed(context, sessionId)
            }
        }
    }
}
