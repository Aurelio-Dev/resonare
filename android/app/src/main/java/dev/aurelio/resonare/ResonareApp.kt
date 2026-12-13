package dev.aurelio.resonare

import android.app.Application
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.util.Log
import androidx.core.content.ContextCompat
import dev.aurelio.resonare.audio.AudioSessionReceiver
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.SessionEffectController
import dev.aurelio.resonare.audio.SessionRecovery
import dev.aurelio.resonare.settings.AudioOutputs
import dev.aurelio.resonare.settings.OutputDevice
import dev.aurelio.resonare.settings.OutputProfiles
import dev.aurelio.resonare.settings.SettingsStore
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

    lateinit var outputs: AudioOutputs
        private set

    override fun onCreate() {
        super.onCreate()
        // Primeiro de tudo: os ajustes salvos (antes de o modo sessão ou a captura usarem o EQ).
        SettingsStore.load(this)
        SettingsStore.autoSave(this, scope)
        startOutputProfiles()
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
                ResonareState.effectiveEq(),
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

    /**
     * Perfis por saída: o que o usuário mexe vai para o perfil da saída atual;
     * ao trocar de saída entram os ajustes da nova (com rampa, sem estalo).
     */
    private fun startOutputProfiles() {
        scope.launch {
            ResonareState.eq.collect { eq ->
                val device = ResonareState.currentOutput.value ?: return@collect
                if (!ResonareState.profilesEnabled.value) return@collect
                ResonareState.outputProfiles.value = OutputProfiles.store(ResonareState.outputProfiles.value, device, eq)
            }
        }
        scope.launch {
            // Ligar os perfis: a saída atual fica com o que está tocando agora.
            ResonareState.profilesEnabled.collect { on ->
                val device = ResonareState.currentOutput.value
                if (on && device != null) {
                    ResonareState.outputProfiles.value =
                        OutputProfiles.store(ResonareState.outputProfiles.value, device, ResonareState.eq.value)
                }
            }
        }
        outputs = AudioOutputs(this, ::onOutputChanged)
        outputs.start()
    }

    private fun onOutputChanged(device: OutputDevice) {
        val from = ResonareState.currentOutput.value
        if (ResonareState.profilesEnabled.value) {
            val result = OutputProfiles.switch(ResonareState.outputProfiles.value, from, device, ResonareState.eq.value)
            ResonareState.outputProfiles.value = result.profiles
            ResonareState.currentOutput.value = device
            result.apply?.let {
                Log.i("Resonare", "Perfil de \"${device.name}\" aplicado")
                ResonareState.eq.value = it
            }
        } else {
            ResonareState.currentOutput.value = device
        }
    }
}

private data class Sync(
    val sessions: Set<Int>,
    val eq: EqSettings,
    val enabled: Boolean,
    val reconnect: Int,
)
