package dev.aurelio.resonare

import android.app.Application
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import androidx.core.content.ContextCompat
import dev.aurelio.resonare.audio.AudioSessionReceiver
import dev.aurelio.resonare.audio.SessionEffectController
import dev.aurelio.resonare.setup.ShizukuHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ResonareApp : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val sessionController = SessionEffectController()

    override fun onCreate() {
        super.onCreate()
        ShizukuHelper.init(this)

        // Anúncios de sessão chegam por broadcast implícito: precisa de registro em tempo de execução.
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        ContextCompat.registerReceiver(this, AudioSessionReceiver(), filter, ContextCompat.RECEIVER_EXPORTED)

        // Modo sessão: mantém o DynamicsProcessing de cada sessão anunciada em dia com o EQ.
        scope.launch {
            combine(
                ResonareState.announcedSessions,
                ResonareState.eq,
                ResonareState.sessionModeEnabled,
            ) { sessions, eq, enabled -> Triple(sessions, eq, enabled) }
                .collect { (sessions, eq, enabled) ->
                    sessionController.sync(sessions.keys, eq, enabled)
                    ResonareState.attachedSessions.value = sessionController.attachedSessions
                }
        }
    }
}
