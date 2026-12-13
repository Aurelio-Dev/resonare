package dev.aurelio.resonare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.OutputSettings
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.settings.OutputKind
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Aviso de "só no modo captura" (ou parcial), em destaque quando a captura está desligada. */
@Composable
private fun CaptureOnlyNote(text: String) {
    val status by ResonareState.capture.collectAsState()
    val running = status is CaptureStatus.Running
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (running) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary,
    )
}

@Composable
internal fun ClarityCard() {
    val eq by ResonareState.eq.collectAsState()
    val c = eq.clarity
    fun update(n: ClaritySettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(clarity = n)
    }
    Section("Clarity (agudos e presença)") {
        LabeledSwitch("Ligado", c.enabled) { update(c.copy(enabled = it)) }
        Text(
            "Deixa o som mais claro e com mais detalhe, como o ViPER Clarity. Natural: realça os agudos " +
                "de leve. Brilho: além disso, gera harmônicos e dá \"ar\" até em gravação abafada. Presença: " +
                "destaca a voz e o ataque dos instrumentos sem subir o chiado.",
            style = MaterialTheme.typography.bodySmall,
        )
        ChoiceRow(ClarityMode.entries.map { it.label }, ClarityMode.entries.indexOf(c.mode)) { i ->
            update(c.copy(mode = ClarityMode.entries[i]))
        }
        DbSlider("Ganho", c.gainDb, 0f, ClaritySettings.MAX_GAIN_DB) { update(c.copy(gainDb = it)) }
        ValueSlider(
            label = if (c.mode == ClarityMode.PRESENCE) "Em volta de" else "A partir de",
            value = c.frequencyHz,
            min = ClaritySettings.MIN_FREQ_HZ,
            max = ClaritySettings.MAX_FREQ_HZ,
            step = 100f,
            format = { String.format(Locale.ROOT, "%.1f kHz", it / 1000f) },
        ) { update(c.copy(frequencyHz = it)) }
        Text(
            "Comece com 3 a 6 dB. Fone escuro ou abafado: Natural em 3 a 5 kHz. Voz e podcast: Presença " +
                "em 2,5 a 3,5 kHz.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (c.mode == ClarityMode.BRIGHT) {
            CaptureOnlyNote("Os harmônicos do Brilho só existem no modo captura. No modo sessão (Spotify) ele soa como o Natural.")
        } else {
            CaptureOnlyNote("Funciona nos dois modos (no modo sessão entra na curva do EQ).")
        }
    }
}

@Composable
internal fun SpeakerCard() {
    val eq by ResonareState.eq.collectAsState()
    val current by ResonareState.currentOutput.collectAsState()
    val status by ResonareState.capture.collectAsState()
    val sp = eq.speaker
    fun update(n: SpeakerSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(speaker = n)
    }
    Section("Otimização de alto-falante") {
        LabeledSwitch("Ligado", sp.enabled) { update(sp.copy(enabled = it)) }
        Text(
            "Para o alto-falante do celular, que quase não toca grave: corta o grave que ele não " +
                "reproduz (só distorce e gasta volume), põe no lugar um grave \"virtual\" (harmônicos que o " +
                "ouvido entende como grave) e segura o grave forte antes de ele distorcer.",
            style = MaterialTheme.typography.bodySmall,
        )
        ValueSlider(
            label = "Corte",
            value = sp.cutoffHz,
            min = SpeakerSettings.MIN_CUTOFF_HZ,
            max = SpeakerSettings.MAX_CUTOFF_HZ,
            step = 10f,
            format = { String.format(Locale.ROOT, "%.0f Hz", it) },
        ) { update(sp.copy(cutoffHz = it)) }
        ValueSlider(
            label = "Grave virtual",
            value = sp.virtualBass * 100f,
            min = 0f,
            max = 100f,
            step = 5f,
            format = { String.format(Locale.ROOT, "%.0f%%", it) },
        ) { update(sp.copy(virtualBass = it / 100f)) }
        LabeledSwitch("Proteção (segura grave forte)", sp.protect) { update(sp.copy(protect = it)) }
        LabeledSwitch("Só no alto-falante", sp.onlySpeaker) { update(sp.copy(onlySpeaker = it)) }
        if (sp.enabled) {
            val out = current
            val onSpeaker = out?.kind == OutputKind.SPEAKER
            Text(
                when {
                    out == null -> "Saída atual ainda desconhecida: a otimização está valendo."
                    onSpeaker -> "Tocando no alto-falante: otimização ativa."
                    sp.onlySpeaker -> "Tocando em ${out.name}: otimização em pausa (volta sozinha no alto-falante)."
                    else -> "Tocando em ${out.name}: otimização ativa mesmo fora do alto-falante."
                },
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Text(
            "O corte certo depende do aparelho: comece em 150 Hz e suba até o grave parar de \"vibrar\" " +
                "ou distorcer no volume máximo. Combina com o reforço de graves em \"Alto-falante\".",
            style = MaterialTheme.typography.bodySmall,
        )
        CaptureOnlyNote(
            "No modo sessão (Spotify) só o corte funciona; grave virtual e proteção só no modo captura.",
        )
        if (status is CaptureStatus.Running && sp.enabled && sp.protect) {
            val r = rememberMeter { ResonareState.speakerProtectionDb }
            Text(String.format(Locale.ROOT, "Proteção agora: %.1f dB", -r), style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { (-r / 12f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun OutputCard() {
    val eq by ResonareState.eq.collectAsState()
    val o = eq.output
    fun update(n: OutputSettings) {
        ResonareState.eq.value = ResonareState.eq.value.copy(output = n)
    }
    Section("Volume e balanço") {
        DbSlider("Volume", o.volumeDb, OutputSettings.MIN_VOLUME_DB, OutputSettings.MAX_VOLUME_DB) {
            update(o.copy(volumeDb = it))
        }
        ValueSlider(
            label = "Balanço",
            value = o.balance * 100f,
            min = -100f,
            max = 100f,
            step = 5f,
            format = { balanceLabel(it) },
        ) { update(o.copy(balance = it / 100f)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { update(o.copy(balance = 0f)) }) { Text("Centralizar") }
            OutlinedButton(onClick = { update(OutputSettings()) }) { Text("Zerar") }
        }
        Text(
            "Volume: ganho final do Resonare (acima de 0 dB, o limitador segura os picos). Balanço: puxa o " +
                "som para um lado abaixando o outro, útil para fone com um lado mais fraco ou para ouvir " +
                "melhor de um ouvido. Funciona nos dois modos.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun balanceLabel(v: Float): String {
    val r = v.roundToInt()
    return when {
        r == 0 -> "Centro"
        r < 0 -> "Esq. ${abs(r)}%"
        else -> "Dir. $r%"
    }
}
