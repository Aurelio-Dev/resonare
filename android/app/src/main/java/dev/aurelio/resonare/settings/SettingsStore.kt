package dev.aurelio.resonare.settings

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import dev.aurelio.resonare.AppTheme
import dev.aurelio.resonare.Rc
import dev.aurelio.resonare.ResonareState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Lê e grava o [SavedState] e mantém o arquivo em dia com o ResonareState. */
object SettingsStore {

    private const val TAG = "Resonare"
    private const val FILE = "settings.json"
    private const val SAVE_DELAY_MS = 400L

    private fun file(context: Context) = AtomicFile(File(context.filesDir, FILE))

    /** Lê o arquivo (rápido: poucos KB) e põe no ResonareState. Chamar antes de qualquer outra coisa. */
    fun load(context: Context) {
        val f = file(context)
        val state = runCatching {
            if (!f.baseFile.exists()) null else SavedState.fromJson(JSONObject(String(f.readFully())))
        }.onFailure { Log.w(TAG, "Ajustes salvos ilegíveis, usando o padrão", it) }.getOrNull()
        if (state == null) {
            Log.i(TAG, "Sem ajustes salvos: usando o padrão")
            return
        }
        Log.i(TAG, "Ajustes carregados: ${state.presets.size} presets, ${state.effectPresets.size} prontos de efeito, ${state.outputs.size} perfis de saída")
        ResonareState.eq.value = state.current
        ResonareState.sessionModeEnabled.value = state.sessionMode
        ResonareState.muteOriginal.value = state.muteOriginal
        ResonareState.profilesEnabled.value = state.profilesEnabled
        ResonareState.presets.value = state.presets
        ResonareState.effectPresets.value = state.effectPresets
        ResonareState.outputProfiles.value = state.outputs
        ResonareState.contentMode.value = state.contentMode
        ResonareState.contentSounds.value = state.contentSounds
        ResonareState.contentAuto.value = state.contentAuto
        ResonareState.appRules.value = state.appRules
        ResonareState.analyzer.value = state.analyzer
        ResonareState.home.value = state.home
        ResonareState.captureApps.value = state.captureApps
        ResonareState.comboWarnings.value = state.comboWarnings
        ResonareState.ignoredCombos.value = state.ignoredCombos
        Rc.theme = AppTheme.byId(state.theme)
    }

    fun snapshot() = SavedState(
        master = ResonareState.eq.value.enabled,
        current = ResonareState.eq.value,
        sessionMode = ResonareState.sessionModeEnabled.value,
        muteOriginal = ResonareState.muteOriginal.value,
        profilesEnabled = ResonareState.profilesEnabled.value,
        presets = ResonareState.presets.value,
        effectPresets = ResonareState.effectPresets.value,
        outputs = ResonareState.outputProfiles.value,
        contentMode = ResonareState.contentMode.value,
        contentSounds = ResonareState.contentSounds.value,
        contentAuto = ResonareState.contentAuto.value,
        appRules = ResonareState.appRules.value,
        analyzer = ResonareState.analyzer.value,
        theme = Rc.theme.id,
        home = ResonareState.home.value,
        captureApps = ResonareState.captureApps.value,
        comboWarnings = ResonareState.comboWarnings.value,
        ignoredCombos = ResonareState.ignoredCombos.value,
    )

    /** Grava agora (fora do thread principal). */
    @Synchronized
    fun save(context: Context, state: SavedState = snapshot()) {
        val f = file(context)
        val out = runCatching { f.startWrite() }.getOrElse {
            Log.w(TAG, "Não consegui salvar os ajustes", it)
            return
        }
        try {
            out.write(state.toJson().toString().toByteArray())
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            Log.w(TAG, "Não consegui salvar os ajustes", e)
        }
    }

    /** Salva sozinho um pouco depois de cada mudança (arrastar um slider vira uma gravação só). */
    @OptIn(FlowPreview::class)
    fun autoSave(context: Context, scope: CoroutineScope) {
        val app = context.applicationContext
        scope.launch {
            merge(
                ResonareState.eq,
                ResonareState.sessionModeEnabled,
                ResonareState.muteOriginal,
                ResonareState.profilesEnabled,
                ResonareState.presets,
                ResonareState.effectPresets,
                ResonareState.outputProfiles,
                ResonareState.contentMode,
                ResonareState.contentSounds,
                ResonareState.contentAuto,
                ResonareState.appRules,
                ResonareState.analyzer,
                ResonareState.home,
                ResonareState.captureApps,
                ResonareState.comboWarnings,
                ResonareState.ignoredCombos,
                snapshotFlow { Rc.theme },
            )
                .map { snapshot() }
                .distinctUntilChanged()
                .debounce(SAVE_DELAY_MS)
                .collect { state -> withContext(Dispatchers.IO) { save(app, state) } }
        }
    }
}
