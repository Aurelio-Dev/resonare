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
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.LimiterSettings
import dev.aurelio.resonare.audio.NativeEngine
import dev.aurelio.resonare.setup.SetupScreen
import dev.aurelio.resonare.setup.SetupStatus
import dev.aurelio.resonare.setup.ShizukuHelper
import kotlinx.coroutines.delay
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
        setContent {
            MaterialTheme {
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
                            modifier = Modifier.padding(padding),
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // O usuário pode ter voltado das configurações, do Shizuku ou rodado um comando no ADB.
        ShizukuHelper.refresh()
        refreshSetup()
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Resonare", style = MaterialTheme.typography.headlineMedium)
        Text("Protótipo · núcleo DSP $coreVersion", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenSetup) {
                Text(if (pendingSetup == 0) "Permissões ✓" else "Permissões: $pendingSetup pendentes")
            }
            OutlinedButton(onClick = {
                // Volta tudo ao padrão (EQ plano, graves desligados, limitador de
                // fábrica), mantendo a chave geral. Entra com rampa, sem estalo.
                ResonareState.eq.value = EqSettings(enabled = ResonareState.eq.value.enabled)
            }) { Text("Zerar tudo") }
        }
        EqCard()
        BassCard()
        LimiterCard()
        SessionCard()
        CaptureCard(onStartCapture, onStopCapture)
    }
}

@Composable
private fun EqCard() {
    val eq by ResonareState.eq.collectAsState()
    Section("Equalizador") {
        LabeledSwitch("Efeito ligado", eq.enabled) { on -> ResonareState.eq.value = eq.copy(enabled = on) }
        DbSlider("Pré-amp", eq.preampDb, -12f, 6f) { v -> ResonareState.eq.value = eq.copy(preampDb = v) }
        EqSettings.BANDS.forEachIndexed { i, band ->
            DbSlider(band.label, eq.gainsDb[i], -EqSettings.MAX_GAIN_DB, EqSettings.MAX_GAIN_DB) { v ->
                ResonareState.eq.value = eq.withGain(i, v)
            }
        }
        OutlinedButton(onClick = {
            ResonareState.eq.value = eq.copy(preampDb = 0f, gainsDb = List(EqSettings.BANDS.size) { 0f })
        }) { Text("Zerar EQ") }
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
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DbSlider(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) =
    ValueSlider(label, value, min, max, step = 0.5f, format = { String.format(Locale.ROOT, "%+.1f dB", it) }, onChange)

@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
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
