package dev.aurelio.resonare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.settings.OutputProfiles
import dev.aurelio.resonare.settings.Presets
import dev.aurelio.resonare.settings.UserPreset
import kotlinx.coroutines.flow.update

/**
 * Presets do usuário: salvar o som atual com um nome, aplicar, renomear, apagar,
 * exportar e importar (do Resonare e do ViPER4Android).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetsCard(
    onImport: () -> Unit,
    onExportFile: (List<UserPreset>) -> Unit,
    onShare: (List<UserPreset>) -> Unit,
) {
    val eq by ResonareState.eq.collectAsState()
    val presets by ResonareState.presets.collectAsState()
    val active = Presets.active(presets, eq)
    var saving by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<UserPreset?>(null) }
    var deleting by remember { mutableStateOf<UserPreset?>(null) }
    var exporting by remember { mutableStateOf(false) }

    Section("Presets") {
        Text(
            "Guarde o som atual (EQ, graves, clarity, compressor, nivelador, crossfeed, alto-falante, volume e " +
                "limitador) com um nome e " +
                "volte para ele com um toque. A chave geral não muda ao aplicar.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (presets.isEmpty()) {
            Text("Nenhum preset salvo ainda.", style = MaterialTheme.typography.bodyMedium)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { p ->
                    val apply = { ResonareState.eq.value = Presets.apply(p, ResonareState.eq.value) }
                    if (p.id == active?.id) Button(onClick = apply) { Text(p.name) }
                    else OutlinedButton(onClick = apply) { Text(p.name) }
                }
            }
            Text(
                active?.let { "Tocando: ${it.name}" } ?: "Som atual não está salvo em nenhum preset.",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { saving = true }) { Text("Salvar som atual") }
            if (presets.isNotEmpty()) {
                OutlinedButton(onClick = { managing = !managing }) { Text(if (managing) "Pronto" else "Gerenciar") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onImport) { Text("Importar") }
            if (presets.isNotEmpty()) OutlinedButton(onClick = { exporting = true }) { Text("Exportar") }
        }
        Text(
            "Importar aceita arquivos do Resonare e presets do ViPER4Android (.xml, .json, .prf). " +
                "Você vê o que entrou e o que foi ignorado antes de salvar.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (managing) {
            presets.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, modifier = Modifier.weight(1f))
                    TextButton(onClick = { renaming = p }) { Text("Renomear") }
                    TextButton(onClick = { deleting = p }) { Text("Apagar") }
                }
            }
        }
    }

    if (exporting) {
        ExportDialog(
            presets = presets,
            onDismiss = { exporting = false },
            onSaveFile = { exporting = false; onExportFile(it) },
            onShare = { exporting = false; onShare(it) },
        )
    }
    if (saving) {
        NameDialog(
            title = "Salvar preset",
            initial = active?.name ?: Presets.suggestName(presets),
            confirm = "Salvar",
            check = { Presets.checkName(presets, it) },
            allowTaken = true,
            onDismiss = { saving = false },
            onConfirm = { name ->
                ResonareState.presets.update { Presets.save(it, name, ResonareState.eq.value) }
                saving = false
            },
        )
    }
    renaming?.let { p ->
        NameDialog(
            title = "Renomear \"${p.name}\"",
            initial = p.name,
            confirm = "Renomear",
            check = { Presets.checkName(presets, it, ignoreId = p.id) },
            allowTaken = false,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                ResonareState.presets.update { Presets.rename(it, p.id, name) }
                renaming = null
            },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Apagar \"${p.name}\"?") },
            text = { Text("O som que está tocando não muda. Só o preset some da lista.") },
            confirmButton = {
                TextButton(onClick = {
                    ResonareState.presets.update { Presets.delete(it, p.id) }
                    deleting = null
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    check: (String) -> Presets.NameCheck,
    allowTaken: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val result = check(name)
    val ok = result == Presets.NameCheck.Ok || (allowTaken && result is Presets.NameCheck.Taken)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nome") })
                val hint = when (result) {
                    Presets.NameCheck.Ok -> null
                    Presets.NameCheck.Blank -> "Digite um nome."
                    Presets.NameCheck.TooLong -> "Nome muito longo (até ${Presets.MAX_NAME_LENGTH} letras)."
                    is Presets.NameCheck.Taken ->
                        if (allowTaken) "Já existe \"${result.other.name}\": salvar vai substituir."
                        else "Já existe um preset com esse nome."
                }
                hint?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onConfirm(name) }) {
                Text(if (allowTaken && result is Presets.NameCheck.Taken) "Substituir" else confirm)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Perfis automáticos por saída: alto-falante, fone com fio, cada aparelho Bluetooth. */
@Composable
internal fun OutputProfilesCard() {
    val enabled by ResonareState.profilesEnabled.collectAsState()
    val current by ResonareState.currentOutput.collectAsState()
    val profiles by ResonareState.outputProfiles.collectAsState()
    val mode by ResonareState.contentMode.collectAsState()

    Section("Perfis por saída") {
        LabeledSwitch("Cada saída lembra seus ajustes", enabled) { ResonareState.profilesEnabled.value = it }
        Text(
            "Ligado: o que você ajusta fica guardado para a saída que está tocando (alto-falante, fone com " +
                "fio, cada fone Bluetooth), um som para cada perfil por conteúdo. Ao conectar ou desconectar, " +
                "o Resonare troca sozinho para os ajustes daquela saída, no mesmo perfil. Uma saída nova " +
                "começa com o som que estava tocando.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            current?.let { "Tocando em: ${it.name} (${it.kind.label})" } ?: "Saída atual: ainda não sei",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (enabled) {
            OutputProfiles.sorted(profiles).forEach { p ->
                val isCurrent = p.device.key == current?.key
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.device.name)
                        Text(
                            p.device.kind.label + if (isCurrent) " · agora" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!isCurrent) {
                        p.sound(mode)?.let { sound ->
                            TextButton(onClick = {
                                val cur = ResonareState.eq.value
                                // A correção do fone é de quem está tocando: fica a atual.
                                ResonareState.eq.value = sound.copy(enabled = cur.enabled, correction = cur.correction)
                            }) { Text("Usar aqui") }
                        }
                        TextButton(onClick = {
                            ResonareState.outputProfiles.update { OutputProfiles.forget(it, p.device.key) }
                        }) { Text("Esquecer") }
                    }
                }
            }
            Text(
                "\"Usar aqui\" copia o perfil ${mode.label} daquela saída para a atual. \"Esquecer\" apaga " +
                    "todos os perfis da saída: na próxima conexão ela começa com o som que estiver tocando.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
