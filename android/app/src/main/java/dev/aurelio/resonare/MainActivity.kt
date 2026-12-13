package dev.aurelio.resonare

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.CaptureService
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.NativeEngine
import kotlinx.coroutines.delay
import java.util.Locale

class MainActivity : ComponentActivity() {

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
        setContent {
            MaterialTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                    HomeScreen(
                        coreVersion = coreVersion,
                        onStartCapture = ::startCapture,
                        onStopCapture = { CaptureService.stop(this) },
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }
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
        EqCard()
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
        OutlinedButton(onClick = { ResonareState.eq.value = EqSettings(enabled = eq.enabled) }) { Text("Zerar") }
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
private fun DbSlider(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = value,
            onValueChange = { onChange((it * 2).toInt() / 2f) }, // passos de 0,5 dB
            valueRange = min..max,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            String.format(Locale.ROOT, "%+.1f dB", value),
            modifier = Modifier.width(64.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
