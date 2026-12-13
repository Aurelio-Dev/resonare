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
import dev.aurelio.resonare.settings.EqApoImport
import dev.aurelio.resonare.settings.ImportedPreset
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
            MaterialTheme {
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
                Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                    if (showSetup.value) {
                        BackHandler { closeSetup() }
                        SetupScreen(
                            status = setupStatus.value,
                            onRequestPermissions = ::requestSetupPermissions,
                            onBattery = ::requestBatteryExemption,
                            onOpenSoundSettings = { open(Intent(Settings.ACTION_SOUND_SETTINGS)) },
                            onInstallShizuku = ::openShizukuStore,
                            onOpenShizuku = {
                                packageManager.getLaunchIntentForPackage(ShizukuHelper.PACKAGE)?.let { open(it) }
                            },
                            onRefresh = ::refreshSetup,
                            onDone = ::closeSetup,
                            modifier = Modifier.padding(padding),
                        )
                    } else {
                        HomeScreen(
                            coreVersion = coreVersion,
                            pendingSetup = setupStatus.value.pending,
                            onOpenSetup = { showSetup.value = true },
                            onStartCapture = ::startCapture,
                            onStopCapture = { CaptureService.stop(this) },
                            onImport = { importLauncher.launch(arrayOf("*/*")) },
                            onImportCorrection = { correctionLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
                            onExportFile = ::exportToFile,
                            onShare = ::sharePresets,
                            modifier = Modifier.padding(padding),
                        )
                    }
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
        Thread { ResonareState.pendingImport.value = PresetTransfer.read(ctx, uris) }.start()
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

@Composable
fun HomeScreen(
    coreVersion: String,
    pendingSetup: Int,
    onOpenSetup: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onImport: () -> Unit,
    onImportCorrection: () -> Unit,
    onExportFile: (List<UserPreset>) -> Unit,
    onShare: (List<UserPreset>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MasterSwitch(coreVersion)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenSetup) {
                Text(if (pendingSetup == 0) "Permissões ✓" else "Permissões: $pendingSetup pendentes")
            }
            OutlinedButton(onClick = {
                // Volta tudo ao padrão (EQ plano; graves, clarity, compressor,
                // nivelador, crossfeed e alto-falante desligados; volume 0 dB e
                // balanço no centro; limitador de fábrica), mantendo a chave
                // geral. Entra com rampa, sem estalo.
                ResonareState.eq.value = EqSettings(enabled = ResonareState.eq.value.enabled)
            }) { Text("Zerar tudo") }
        }
        ContentProfilesCard()
        PresetsCard(onImport, onExportFile, onShare)
        OutputProfilesCard()
        HeadphoneCorrectionCard(onImportCorrection)
        EqCard()
        BassCard()
        ClarityCard()
        CompressorCard()
        LevelerCard()
        CrossfeedCard()
        SpeakerCard()
        OutputCard()
        LimiterCard()
        SessionCard()
        CaptureCard(onStartCapture, onStopCapture)
    }
}

/** Chave geral no topo: liga/desliga todo o processamento. Ligar também reconecta o modo sessão. */
@Composable
private fun MasterSwitch(coreVersion: String) {
    val eq by ResonareState.eq.collectAsState()
    val mode by ResonareState.contentMode.collectAsState()
    val auto by ResonareState.contentAuto.collectAsState()
    val playing by ResonareState.nowPlaying.collectAsState()
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Resonare", style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (eq.enabled) "Ligado" else "Desligado: som original",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(contentSummary(mode, auto, playing), style = MaterialTheme.typography.bodyMedium)
                Text("Protótipo · núcleo DSP $coreVersion", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = eq.enabled, onCheckedChange = { on ->
                ResonareState.eq.value = ResonareState.eq.value.copy(enabled = on)
                // Ligando: solta e anexa de novo os efeitos do modo sessão
                // (resolve quando o Android ou outro app tomou o controle).
                if (on) ResonareState.reconnectRequests.value++
            })
        }
    }
}

@Composable
private fun BassCard() {
    val eq by ResonareState.eq.collectAsState()
    val bass = eq.bass
    fun update(b: BassSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(bass = b)
    }
    Section("Reforço de graves") {
        LabeledSwitch("Ligado", bass.enabled) { update(bass.copy(enabled = it)) }
        DbSlider("Ganho", bass.gainDb, 0f, BassSettings.MAX_GAIN_DB) { update(bass.copy(gainDb = it)) }
        ValueSlider(
            label = "Até",
            value = bass.frequencyHz,
            min = BassSettings.MIN_FREQ_HZ,
            max = BassSettings.MAX_FREQ_HZ,
            step = 5f,
            format = { String.format(Locale.ROOT, "%.0f Hz", it) },
        ) { update(bass.copy(frequencyHz = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { update(bass.copy(frequencyHz = BassSettings.HEADPHONE_FREQ_HZ)) }) {
                Text("Fone")
            }
            OutlinedButton(onClick = { update(bass.copy(frequencyHz = BassSettings.SPEAKER_FREQ_HZ)) }) {
                Text("Alto-falante")
            }
        }
        LabeledSwitch("Dinâmico (segura grave forte)", bass.dynamic) { update(bass.copy(dynamic = it)) }
        Text(
            "Fone: reforce embaixo (50 a 80 Hz). Alto-falante do celular: ele quase não toca abaixo " +
                "de 150 Hz, então reforce mais alto (140 a 180 Hz) e deixe o dinâmico ligado. " +
                "O modo dinâmico só existe no modo captura.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun CompressorCard() {
    val eq by ResonareState.eq.collectAsState()
    val status by ResonareState.capture.collectAsState()
    val comp = eq.compressor
    var advanced by remember { mutableStateOf(false) }
    fun update(c: CompressorSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(compressor = c)
    }
    Section("Compressor multibanda") {
        LabeledSwitch("Ligado", comp.enabled) { update(comp.copy(enabled = it)) }
        val sessionUnsupported by ResonareState.sessionCompressorUnsupported.collectAsState()
        if (sessionUnsupported) {
            Text(
                "Este aparelho não aceita o compressor no modo sessão (Spotify, Samsung Music). " +
                    "Ele funciona no modo captura.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            "Divide o som em graves, médios e agudos e comprime cada parte sozinha: o que é baixo sobe, " +
                "o que é alto segura. Deixa o som mais \"cheio\" e constante, bom para ouvir com barulho " +
                "em volta e no alto-falante do celular.",
            style = MaterialTheme.typography.bodySmall,
        )
        ChoiceRow(
            options = CompressorSettings.PRESETS.map { it.label },
            selected = CompressorSettings.PRESETS.indexOfFirst { comp.withPreset(it) == comp },
        ) { i -> update(comp.withPreset(CompressorSettings.PRESETS[i])) }
        if (status is CaptureStatus.Running && comp.enabled) {
            val low = rememberMeter { ResonareState.compressorLowDb }
            val mid = rememberMeter { ResonareState.compressorMidDb }
            val high = rememberMeter { ResonareState.compressorHighDb }
            listOf(low, mid, high).forEachIndexed { i, r ->
                Text(
                    String.format(Locale.ROOT, "%s: redução %.1f dB", CompressorSettings.BAND_LABELS[i], -r),
                    style = MaterialTheme.typography.labelMedium,
                )
                LinearProgressIndicator(progress = { (-r / 18f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
        OutlinedButton(onClick = { advanced = !advanced }) {
            Text(if (advanced) "Esconder ajustes" else "Ajustes por banda")
        }
        if (advanced) {
            comp.bands.forEachIndexed { i, band ->
                fun updateBand(b: CompressorBandSettings) = update(comp.withBand(i, b))
                Text(CompressorSettings.BAND_LABELS[i], style = MaterialTheme.typography.titleSmall)
                DbSlider("Limiar", band.thresholdDb, CompressorSettings.MIN_THRESHOLD_DB, 0f) {
                    updateBand(band.copy(thresholdDb = it))
                }
                ValueSlider(
                    label = "Razão",
                    value = band.ratio,
                    min = 1f,
                    max = CompressorSettings.MAX_RATIO,
                    step = 0.5f,
                    format = { String.format(Locale.ROOT, "%.1f:1", it) },
                ) { updateBand(band.copy(ratio = it)) }
                DbSlider("Ganho", band.gainDb, CompressorSettings.MIN_GAIN_DB, CompressorSettings.MAX_GAIN_DB) {
                    updateBand(band.copy(gainDb = it))
                }
            }
            Text("Divisão e tempos", style = MaterialTheme.typography.titleSmall)
            ValueSlider(
                label = "Graves até",
                value = comp.lowCrossoverHz,
                min = CompressorSettings.MIN_LOW_CROSSOVER_HZ,
                max = CompressorSettings.MAX_LOW_CROSSOVER_HZ,
                step = 10f,
                format = { String.format(Locale.ROOT, "%.0f Hz", it) },
            ) { update(comp.copy(lowCrossoverHz = it)) }
            ValueSlider(
                label = "Agudos de",
                value = comp.highCrossoverHz,
                min = CompressorSettings.MIN_HIGH_CROSSOVER_HZ,
                max = CompressorSettings.MAX_HIGH_CROSSOVER_HZ,
                step = 100f,
                format = { String.format(Locale.ROOT, "%.1f kHz", it / 1000f) },
            ) { update(comp.copy(highCrossoverHz = it)) }
            ValueSlider(
                label = "Ataque",
                value = comp.attackMs,
                min = CompressorSettings.MIN_ATTACK_MS,
                max = CompressorSettings.MAX_ATTACK_MS,
                step = 1f,
                format = { String.format(Locale.ROOT, "%.0f ms", it) },
            ) { update(comp.copy(attackMs = it)) }
            ValueSlider(
                label = "Soltura",
                value = comp.releaseMs,
                min = CompressorSettings.MIN_RELEASE_MS,
                max = CompressorSettings.MAX_RELEASE_MS,
                step = 10f,
                format = { String.format(Locale.ROOT, "%.0f ms", it) },
            ) { update(comp.copy(releaseMs = it)) }
            Text(
                "Limiar: a partir de onde comprime. Razão: quanto comprime (4:1 = cada 4 dB acima do limiar " +
                    "viram 1). Ganho: sobe a banda depois de comprimir. Ataque curto segura picos; soltura " +
                    "longa soa mais natural.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun LevelerCard() {
    val eq by ResonareState.eq.collectAsState()
    val status by ResonareState.capture.collectAsState()
    val lev = eq.leveler
    fun update(l: LevelerSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(leveler = l)
    }
    Section("Nivelador de volume") {
        LabeledSwitch("Ligado", lev.enabled) { update(lev.copy(enabled = it)) }
        Text(
            "Deixa músicas e vídeos com volume parecido: o que está baixo sobe devagar, o que está alto " +
                "desce. Só no modo captura.",
            style = MaterialTheme.typography.bodySmall,
        )
        DbSlider("Alvo", lev.targetDb, LevelerSettings.MIN_TARGET_DB, LevelerSettings.MAX_TARGET_DB) {
            update(lev.copy(targetDb = it))
        }
        DbSlider("Sobe até", lev.maxGainDb, 0f, LevelerSettings.MAX_GAIN_DB) { update(lev.copy(maxGainDb = it)) }
        val speeds = listOf(LevelerSettings.SLOW, LevelerSettings.NORMAL, LevelerSettings.FAST)
        ChoiceRow(listOf("Lento", "Normal", "Rápido"), speeds.indexOf(lev.speedDbPerS)) { i ->
            update(lev.copy(speedDbPerS = speeds[i]))
        }
        if (status is CaptureStatus.Running && lev.enabled) {
            val gain = rememberMeter { ResonareState.levelerGainDb }
            Text(String.format(Locale.ROOT, "Ganho agora: %+.1f dB", gain), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun CrossfeedCard() {
    val eq by ResonareState.eq.collectAsState()
    val xf = eq.crossfeed
    fun update(x: CrossfeedSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(crossfeed = x)
    }
    Section("Crossfeed (fone)") {
        LabeledSwitch("Ligado", xf.enabled) { update(xf.copy(enabled = it)) }
        Text(
            "No fone, cada ouvido só escuta o seu lado. O crossfeed passa um pouco de cada lado para o " +
                "outro, como numa caixa de som: músicas com instrumento só de um lado cansam menos. " +
                "Use só no fone. Só no modo captura.",
            style = MaterialTheme.typography.bodySmall,
        )
        ChoiceRow(
            options = CrossfeedSettings.PRESETS.map { it.label },
            selected = CrossfeedSettings.PRESETS.indexOfFirst { it.cutoffHz == xf.cutoffHz && it.feedDb == xf.feedDb },
        ) { i ->
            val p = CrossfeedSettings.PRESETS[i]
            update(xf.copy(cutoffHz = p.cutoffHz, feedDb = p.feedDb))
        }
        ValueSlider(
            label = "Corte",
            value = xf.cutoffHz,
            min = CrossfeedSettings.MIN_CUTOFF_HZ,
            max = CrossfeedSettings.MAX_CUTOFF_HZ,
            step = 10f,
            format = { String.format(Locale.ROOT, "%.0f Hz", it) },
        ) { update(xf.copy(cutoffHz = it)) }
        ValueSlider(
            label = "Separação",
            value = xf.feedDb,
            min = CrossfeedSettings.MIN_FEED_DB,
            max = CrossfeedSettings.MAX_FEED_DB,
            step = 0.5f,
            format = { String.format(Locale.ROOT, "%.1f dB", it) },
        ) { update(xf.copy(feedDb = it)) }
        Text(
            "Separação menor = mais mistura (som mais \"no meio\" da cabeça).",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Lê um medidor escrito pelo thread de áudio, 10 vezes por segundo. */
@Composable
internal fun rememberMeter(read: () -> Float): Float {
    var value by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            value = read()
            delay(100)
        }
    }
    return value
}

/** Linha de botões em que um está escolhido (ou nenhum, com selected = -1). Quebra a linha se não couber. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            if (i == selected) {
                Button(onClick = { onSelect(i) }) { Text(label) }
            } else {
                OutlinedButton(onClick = { onSelect(i) }) { Text(label) }
            }
        }
    }
}

@Composable
private fun LimiterCard() {
    val eq by ResonareState.eq.collectAsState()
    val status by ResonareState.capture.collectAsState()
    val lim = eq.limiter
    fun update(l: LimiterSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(limiter = l)
    }
    Section("Limitador") {
        LabeledSwitch("Ligado", lim.enabled) { update(lim.copy(enabled = it)) }
        DbSlider("Ganho", lim.driveDb, 0f, LimiterSettings.MAX_DRIVE_DB) { update(lim.copy(driveDb = it)) }
        DbSlider("Teto", lim.ceilingDb, LimiterSettings.MIN_CEILING_DB, 0f) { update(lim.copy(ceilingDb = it)) }
        ValueSlider(
            label = "Soltura",
            value = lim.releaseMs,
            min = LimiterSettings.MIN_RELEASE_MS,
            max = LimiterSettings.MAX_RELEASE_MS,
            step = 10f,
            format = { String.format(Locale.ROOT, "%.0f ms", it) },
        ) { update(lim.copy(releaseMs = it)) }
        Text(
            "Nenhum pico passa do teto. \"Ganho\" é o maximizador: deixa o som mais alto sem estourar. " +
                "Soltura curta = mais alto e mais \"apertado\"; longa = mais natural.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (status is CaptureStatus.Running) {
            var reduction by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(Unit) {
                while (true) {
                    reduction = ResonareState.limiterReductionDb
                    delay(100)
                }
            }
            Text(
                String.format(Locale.ROOT, "Redução agora: %.1f dB", -reduction),
                style = MaterialTheme.typography.labelMedium,
            )
            LinearProgressIndicator(
                progress = { (-reduction / 12f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SessionCard() {
    val enabled by ResonareState.sessionModeEnabled.collectAsState()
    val sessions by ResonareState.announcedSessions.collectAsState()
    val attached by ResonareState.attachedSessions.collectAsState()
    val problems by ResonareState.sessionProblems.collectAsState()
    Section("Modo sessão") {
        Text(
            "Usa o efeito do próprio Android nos players que anunciam a sessão de áudio " +
                "(é o caminho do Spotify). Abra o player, dê play e veja se ele aparece aqui.",
            style = MaterialTheme.typography.bodySmall,
        )
        LabeledSwitch("Ligado", enabled) { ResonareState.sessionModeEnabled.value = it }
        if (sessions.isEmpty()) {
            Text("Nenhum player anunciou sessão ainda.")
        } else {
            sessions.toSortedMap().forEach { (sid, pkg) ->
                val mark = if (sid in attached) "EQ aplicado" else "sem EQ"
                Text("• $pkg (sessão $sid): $mark")
                problems[sid]?.let { parts ->
                    Text(
                        "  O Android recusou: ${parts.joinToString()}. Feche o player (deslize nos recentes) e " +
                            "abra de novo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptureCard(onStart: () -> Unit, onStop: () -> Unit) {
    val status by ResonareState.capture.collectAsState()
    val muteOn by ResonareState.muteOriginal.collectAsState()
    val mute by ResonareState.mute.collectAsState()
    val running = status is CaptureStatus.Running || status is CaptureStatus.Starting
    Section("Modo captura") {
        Text(
            "Captura o som dos outros apps, processa no núcleo C++ e toca de novo. " +
                "Spotify e Chrome bloqueiam captura e ficam de fora.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            when (val s = status) {
                CaptureStatus.Idle -> "Desligado"
                CaptureStatus.Starting -> "Iniciando…"
                is CaptureStatus.Running -> "Ligado · ${s.sampleRate} Hz · ${s.encoding} · bloco de ${s.blockMs} ms"
                is CaptureStatus.Failed -> "Erro: ${s.message}"
            },
        )
        if (running) Button(onClick = onStop) { Text("Parar captura") } else Button(onClick = onStart) { Text("Iniciar captura") }

        if (status is CaptureStatus.Running) {
            var peak by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(Unit) {
                while (true) {
                    peak = ResonareState.inputPeak
                    delay(100)
                }
            }
            Text("Sinal capturado", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { peak.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }

        LabeledSwitch("Silenciar o som original", muteOn) { ResonareState.muteOriginal.value = it }
        Text(mute.message, style = MaterialTheme.typography.bodySmall)
        mute.mutedPackages.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun DbSlider(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) =
    ValueSlider(label, value, min, max, step = 0.5f, format = { String.format(Locale.ROOT, "%+.1f dB", it) }, onChange)

@Composable
internal fun ValueSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(80.dp), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = value,
            onValueChange = { onChange((Math.round(it / step) * step).coerceIn(min, max)) },
            valueRange = min..max,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(format(value), modifier = Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
    }
}
