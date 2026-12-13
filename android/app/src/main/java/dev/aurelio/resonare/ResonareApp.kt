package dev.aurelio.resonare

import android.app.Application
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import androidx.core.content.ContextCompat
import dev.aurelio.resonare.audio.AudioSessionReceiver
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.SessionEffectController
import dev.aurelio.resonare.audio.SessionRecovery
import dev.aurelio.resonare.setup.ShizukuHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

        // O processo pode ter recomeçado no meio da música (ex.: depois de
        // atualizar o app): recupera as sessões que os players já anunciaram.
        scope.launch { withContext(Dispatchers.IO) { SessionRecovery.recover(this@ResonareApp) } }

        // Modo sessão: mantém o DynamicsProcessing de cada sessão anunciada em dia com o EQ.
        scope.launch {
            var lastReconnect = ResonareState.reconnectRequests.value
            combine(
                ResonareState.announcedSessions,
                ResonareState.eq,
                ResonareState.sessionModeEnabled,
                ResonareState.reconnectRequests,
            ) { sessions, eq, enabled, reconnect -> Sync(sessions.keys, eq, enabled, reconnect) }
                .collect { (sessions, eq, enabled, reconnect) ->
                    if (reconnect != lastReconnect) {
                        lastReconnect = reconnect
                        sessionController.releaseAll()
                    }
                    sessionController.sync(sessions, eq, enabled)
                    ResonareState.attachedSessions.value = sessionController.attachedSessions
                    ResonareState.sessionProblems.value = sessionController.problems.toMap()
                }
        }
    }
}

private data class Sync(
    val sessions: Set<Int>,
    val eq: EqSettings,
    val enabled: Boolean,
    val reconnect: Int,
)
