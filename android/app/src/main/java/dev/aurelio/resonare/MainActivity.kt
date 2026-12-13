package dev.aurelio.resonare

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.CaptureService
import dev.aurelio.resonare.audio.CompressorBandSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LimiterSettings
import dev.aurelio.resonare.audio.NativeEngine
import dev.aurelio.resonare.audio.SessionRecovery
import dev.aurelio.resonare.audio.SurroundSource
import dev.aurelio.resonare.settings.EqApoImport
import dev.aurelio.resonare.settings.ImportedPreset
import dev.aurelio.resonare.settings.ImpulseLibrary
import dev.aurelio.resonare.settings.ImpulseNames
import dev.aurelio.resonare.settings.SofaLibrary
import dev.aurelio.resonare.settings.SofaNames
import dev.aurelio.resonare.settings.PresetFile
import dev.aurelio.resonare.settings.PresetTransfer
import dev.aurelio.resonare.settings.Presets
import dev.aurelio.resonare.settings.SettingsStore
import dev.aurelio.resonare.settings.UserPreset
import dev.aurelio.resonare.setup.SetupScreen
import dev.aurelio.resonare.setup.SetupStatus
import dev.aurelio.resonare.setup.ShizukuHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val setupStatus = mutableStateOf(SetupStatus())
    private val showSetup = mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences(SetupStatus.PREFS, MODE_PRIVATE) }

    private val setupPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshSetup() }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                CaptureService.start(this, result.resultCode, data)
            } else {
                ResonareState.capture.value = CaptureStatus.Failed("Você não autorizou a captura")
            }
        }

    // ---- Exportar / importar presets ----
    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) startImport(uris)
        }

    // ---- Correção do fone: ParametricEQ.txt / Equalizer APO ----
    private val correctionLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) startCorrectionImport(uri)
        }

    // ---- Convolver: arquivos .irs / .wav ----
    private val impulseLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) startImpulseImport(uris, select = true)
        }

    // ---- Surround virtual: arquivos .sofa ----
    private val sofaLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) {
                val ctx = applicationContext
                Thread { importSofas(ctx, uris, select = true) }.start()
            }
        }

    /** Texto esperando o usuário escolher onde salvar. */
    private var pendingExport: String? = null

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument(PresetFile.MIME)) { uri ->
            val text = pendingExport
            pendingExport = null
            if (uri == null || text == null) return@registerForActivityResult
            val ctx = applicationContext
            Thread {
                val ok = PresetTransfer.write(ctx, uri, text)
                runOnUiThread {
                    Toast.makeText(ctx, if (ok) "Presets exportados" else "Não consegui salvar o arquivo", Toast.LENGTH_SHORT).show()
                }
            }.start()
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted[Manifest.permission.RECORD_AUDIO] == true) {
                requestProjection()
            } else {
                ResonareState.capture.value =
                    CaptureStatus.Failed("O modo captura precisa da permissão de áudio (gravar áudio)")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val coreVersion = runCatching { NativeEngine.version() }.getOrDefault("indisponível")
        refreshSetup()
        // Primeira vez: abre a configuração inicial.
        showSetup.value = !prefs.getBoolean(SetupStatus.KEY_SEEN, false)
        // Aberto por "Abrir com"/"Compartilhar" com um arquivo de preset (só na criação,
        // para não importar de novo ao girar a tela).
        if (savedInstanceState == null) handleFileIntent(intent)
        setContent {
            ResonareTheme {
                val pending by ResonareState.pendingImport.collectAsState()
                pending?.let { results ->
                    val existing by ResonareState.presets.collectAsState()
                    ImportDialog(
                        results = results,
                        existing = existing,
                        onDismiss = { ResonareState.pendingImport.value = null },
                        onConfirm = { list, applyNow -> confirmImport(list, applyNow) },
                        onUseCorrection = { c ->
                            ResonareState.eq.update { it.copy(correction = c) }
                            ResonareState.pendingImport.value = null
                            Toast.makeText(this, "Correção do fone: ${c.name}", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
                val pendingCorrection by ResonareState.pendingCorrection.collectAsState()
                pendingCorrection?.let { (name, result) ->
                    CorrectionImportDialog(name, result) { ResonareState.pendingCorrection.value = null }
                }
                if (showSetup.value) {
                    BackHandler { closeSetup() }
                    SetupScreen(
                        status = setupStatus.value,
                        firstRun = !prefs.getBoolean(SetupStatus.KEY_SEEN, false),
                        onRequestPermissions = ::requestSetupPermissions,
                        onBattery = ::requestBatteryExemption,
                        onOpenSoundSettings = { open(Intent(Settings.ACTION_SOUND_SETTINGS)) },
                        onInstallShizuku = ::openShizukuStore,
                        onOpenShizuku = {
                            packageManager.getLaunchIntentForPackage(ShizukuHelper.PACKAGE)?.let { open(it) }
                        },
                        onRefresh = ::refreshSetup,
                        onDone = ::closeSetup,
                    )
                } else {
                    MainScreen(
                        coreVersion = coreVersion,
                        appVersion = appVersion(),
                        pendingSetup = setupStatus.value.pending,
                        onOpenSetup = { showSetup.value = true },
                        onStartCapture = ::startCapture,
                        onStopCapture = { CaptureService.stop(this) },
                        onImport = { importLauncher.launch(arrayOf("*/*")) },
                        onImportCorrection = { correctionLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
                        onImportImpulse = { impulseLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "application/octet-stream", "*/*")) },
                        onImportSofa = { sofaLauncher.launch(arrayOf("application/x-hdf5", "application/x-netcdf", "application/octet-stream", "*/*")) },
                        onExportFile = ::exportToFile,
                        onShare = ::sharePresets,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleFileIntent(intent)
    }

    private fun handleFileIntent(intent: Intent?) {
        val uris = PresetTransfer.urisFrom(intent)
        if (uris.isNotEmpty()) startImport(uris)
    }

    private fun startImport(uris: List<Uri>) {
        val ctx = applicationContext
        // Precisa ler aqui (a permissão do arquivo vale para esta tela), mas fora do thread principal.
        Thread {
            // .sofa vai para o surround, .irs/.wav para o convolver; o resto é preset.
            val (sofas, others) = uris.distinct().partition { PresetTransfer.isSofa(ctx, it) }
            val (irs, presets) = others.partition { PresetTransfer.isImpulse(ctx, it) }
            if (sofas.isNotEmpty()) importSofas(ctx, sofas, select = irs.isEmpty() && presets.isEmpty())
            if (irs.isNotEmpty()) importImpulses(ctx, irs, select = presets.isEmpty())
            if (presets.isNotEmpty()) {
                ResonareState.pendingImport.value = PresetTransfer.read(ctx, presets, ImpulseLibrary.names(ctx))
            }
        }.start()
    }

    private fun startImpulseImport(uris: List<Uri>, select: Boolean) {
        val ctx = applicationContext
        Thread { importImpulses(ctx, uris, select) }.start()
    }

    /**
     * Copia as IRs para o acervo. Com [select], a primeira que deu certo passa
     * a ser a do convolver, que liga. Roda fora do thread principal.
     */
    private fun importImpulses(ctx: android.content.Context, uris: List<Uri>, select: Boolean) {
        val results = uris.map { ImpulseLibrary.import(ctx, it) }
        val ok = results.filterIsInstance<ImpulseLibrary.ImportResult.Ok>()
        val failed = results.filterIsInstance<ImpulseLibrary.ImportResult.Failed>()
        if (select) ok.firstOrNull()?.let { first ->
            ResonareState.eq.update { it.copy(convolver = it.convolver.copy(enabled = true, irName = first.name)) }
        }
        val msg = buildList {
            when {
                ok.size == 1 && select -> add("Convolver: ${ImpulseNames.display(ok[0].name)} (${ok[0].info}). Só funciona no modo captura.")
                ok.size == 1 -> add("IR \"${ImpulseNames.display(ok[0].name)}\" importada para o convolver.")
                ok.size > 1 -> add("${ok.size} IRs importadas para o convolver.")
            }
            failed.forEach { add("${it.fileName}: ${it.message}") }
        }.joinToString("\n")
        if (msg.isNotEmpty()) runOnUiThread { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
    }

    /**
     * Copia os .sofa para o app. Com [select], o primeiro que deu certo passa
     * a ser a HRTF do surround, que liga. Roda fora do thread principal.
     */
    private fun importSofas(ctx: android.content.Context, uris: List<Uri>, select: Boolean) {
        val results = uris.map { SofaLibrary.import(ctx, it) }
        val ok = results.filterIsInstance<SofaLibrary.ImportResult.Ok>()
        val failed = results.filterIsInstance<SofaLibrary.ImportResult.Failed>()
        if (select) ok.firstOrNull()?.let { first ->
            ResonareState.eq.update {
                it.copy(surround = it.surround.copy(enabled = true, source = SurroundSource.FILE, sofaName = first.name))
            }
        }
        val msg = buildList {
            when {
                ok.size == 1 && select -> add("Surround: ${SofaNames.display(ok[0].name)} (${ok[0].info}). Só funciona no modo captura.")
                ok.size == 1 -> add("HRTF \"${SofaNames.display(ok[0].name)}\" importada para o surround.")
                ok.size > 1 -> add("${ok.size} arquivos SOFA importados para o surround.")
            }
            failed.forEach { add("${it.fileName}: ${it.message}") }
        }.joinToString("\n")
        if (msg.isNotEmpty()) runOnUiThread { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
    }

    private fun startCorrectionImport(uri: Uri) {
        val ctx = applicationContext
        Thread {
            val name = PresetTransfer.displayName(ctx, uri)
            val result = runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                when {
                    bytes == null -> EqApoImport.CorrectionResult.Failed("Não consegui abrir o arquivo.")
                    bytes.size > PresetFile.MAX_BYTES -> EqApoImport.CorrectionResult.Failed("Arquivo grande demais.")
                    else -> EqApoImport.toCorrection(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"), name)
                }
            }.getOrElse { EqApoImport.CorrectionResult.Failed("Não consegui ler o arquivo (${it.javaClass.simpleName}).") }
            ResonareState.pendingCorrection.value = name to result
        }.start()
    }

    private fun confirmImport(list: List<ImportedPreset>, applyNow: Boolean) {
        val (out, added) = PresetFile.addAll(ResonareState.presets.value, list)
        ResonareState.presets.value = out
        if (applyNow) added.firstOrNull()?.let { ResonareState.eq.value = Presets.apply(it, ResonareState.eq.value) }
        ResonareState.pendingImport.value = null
        val msg = if (added.size == 1) "Preset \"${added[0].name}\" importado" else "${added.size} presets importados"
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun appVersion(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"

    private fun exportName(presets: List<UserPreset>) =
        PresetFile.fileName(if (presets.size == 1) presets[0].name else "Resonare presets (${presets.size})")

    private fun exportToFile(presets: List<UserPreset>) {
        pendingExport = PresetFile.export(presets, appVersion())
        exportLauncher.launch(exportName(presets))
    }

    private fun sharePresets(presets: List<UserPreset>) {
        val text = PresetFile.export(presets, appVersion())
        runCatching { startActivity(PresetTransfer.shareIntent(this, exportName(presets), text)) }
            .onFailure { Toast.makeText(this, "Não consegui compartilhar", Toast.LENGTH_SHORT).show() }
    }

    override fun onResume() {
        super.onResume()
        // O usuário pode ter voltado das configurações, do Shizuku ou rodado um comando no ADB.
        ShizukuHelper.refresh()
        refreshSetup()
        // Pode ter perdido o anúncio do player enquanto o app estava fechado.
        val ctx = applicationContext
        Thread { SessionRecovery.recover(ctx) }.start()
        // A saída pode ter mudado pelo painel do sistema sem conectar/desconectar nada.
        (application as ResonareApp).outputs.check()
    }

    override fun onStop() {
        super.onStop()
        // Garante a gravação antes de o sistema poder fechar o app.
        val ctx = applicationContext
        val state = SettingsStore.snapshot()
        Thread { SettingsStore.save(ctx, state) }.start()
    }

    private fun refreshSetup() {
        setupStatus.value = SetupStatus.read(this)
    }

    private fun closeSetup() {
        prefs.edit().putBoolean(SetupStatus.KEY_SEEN, true).apply()
        showSetup.value = false
    }

    private fun setupPermissions(): List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun requestSetupPermissions() {
        val missing = setupPermissions()
        if (missing.isEmpty()) return
        // Depois de duas recusas o Android não mostra mais a pergunta: aí só
        // pelas configurações do app.
        val askedBefore = prefs.getBoolean(KEY_ASKED, false)
        if (askedBefore && missing.none { shouldShowRequestPermissionRationale(it) }) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
            return
        }
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        setupPermissionLauncher.launch(missing.toTypedArray())
    }

    private fun requestBatteryExemption() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri())
        if (!open(direct)) open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    private fun openShizukuStore() {
        val market = Intent(Intent.ACTION_VIEW, "market://details?id=${ShizukuHelper.PACKAGE}".toUri())
        if (!open(market)) {
            open(Intent(Intent.ACTION_VIEW, "https://shizuku.rikka.app/download/".toUri()))
        }
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private companion object {
        const val KEY_ASKED = "permissions_asked"
    }

    private fun startCapture() {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) requestProjection() else permissionLauncher.launch(needed.toTypedArray())
    }

    private fun requestProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
