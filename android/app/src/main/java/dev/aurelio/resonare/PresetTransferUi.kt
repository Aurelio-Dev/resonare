package dev.aurelio.resonare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.settings.FileImport
import dev.aurelio.resonare.settings.ImportNote
import dev.aurelio.resonare.settings.ImportedPreset
import dev.aurelio.resonare.settings.PresetFile
import dev.aurelio.resonare.settings.Presets
import dev.aurelio.resonare.settings.UserPreset

/** Escolher quais presets exportar e como (arquivo ou compartilhar). */
@Composable
internal fun ExportDialog(
    presets: List<UserPreset>,
    onDismiss: () -> Unit,
    onSaveFile: (List<UserPreset>) -> Unit,
    onShare: (List<UserPreset>) -> Unit,
) {
    val chosen = remember { mutableStateListOf<String>().apply { addAll(presets.map { it.id }) } }
    val selected = presets.filter { it.id in chosen }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exportar presets") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Gera um arquivo .resonare.json que outro aparelho com o Resonare importa " +
                        "(e que serve de backup).",
                    style = MaterialTheme.typography.bodySmall,
                )
                presets.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = p.id in chosen, onCheckedChange = { on ->
                            if (on) chosen.add(p.id) else chosen.remove(p.id)
                        })
                        Text(p.name)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = selected.isNotEmpty(), onClick = { onSaveFile(selected) }) { Text("Salvar arquivo") }
                TextButton(enabled = selected.isNotEmpty(), onClick = { onShare(selected) }) { Text("Compartilhar") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/**
 * Relatório da importação: cada arquivo, cada preset e o que aconteceu com
 * cada ajuste (veio igual, aproximado ou ignorado). Nada é salvo antes de o
 * usuário confirmar.
 */
@Composable
internal fun ImportDialog(
    results: List<FileImport>,
    existing: List<UserPreset>,
    onDismiss: () -> Unit,
    onConfirm: (presets: List<ImportedPreset>, applyNow: Boolean) -> Unit,
    onUseCorrection: (HeadphoneCorrection) -> Unit,
) {
    val presets = results.filterIsInstance<FileImport.Ok>().flatMap { it.presets }
    // Nomes como vão ficar (sem substituir nenhum preset que já existe).
    val finalNames = run {
        var list = existing
        presets.map { p ->
            val name = PresetFile.uniqueName(list, p.name)
            list = list + UserPreset("", name, p.settings)
            name
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (presets.isEmpty()) "Não deu para importar" else "Importar presets") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                var index = 0
                results.forEachIndexed { fi, r ->
                    if (fi > 0) HorizontalDivider()
                    when (r) {
                        is FileImport.Failed -> {
                            Text(r.fileName, style = MaterialTheme.typography.titleSmall)
                            Text(r.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        is FileImport.Ok -> r.presets.forEach { p ->
                            val name = finalNames[index++]
                            Text(name, style = MaterialTheme.typography.titleSmall)
                            val from = if (r.presets.size > 1) "${r.fileName} · ${p.source}" else "${p.source} · ${r.fileName}"
                            Text(from, style = MaterialTheme.typography.labelSmall)
                            if (name != Presets.cleanName(p.name)) {
                                Text("Já existe \"${p.name}\": este entra como \"$name\".", style = MaterialTheme.typography.bodySmall)
                            }
                            NoteList(p.notes)
                        }
                    }
                }
                if (presets.any { p -> p.notes.any { it.kind == ImportNote.Kind.IGNORED } }) {
                    Text(
                        "Itens ignorados não mudam nada no som do Resonare. O resto do preset funciona normalmente.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (presets.isNotEmpty()) {
                // Arquivo do AutoEQ / Equalizer APO: o mais comum é ser a correção de um fone.
                val correction = presets.singleOrNull()?.correction
                Row {
                    if (correction != null) {
                        TextButton(onClick = { onUseCorrection(correction) }) { Text("Usar como correção do fone") }
                    }
                    if (correction != null) {
                        TextButton(onClick = { onConfirm(presets, false) }) { Text("Importar como preset") }
                    } else {
                        if (presets.size == 1) TextButton(onClick = { onConfirm(presets, true) }) { Text("Importar e usar") }
                        TextButton(onClick = { onConfirm(presets, false) }) {
                            Text(if (presets.size == 1) "Só importar" else "Importar ${presets.size}")
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (presets.isEmpty()) "Fechar" else "Cancelar") } },
    )
}

@Composable
private fun NoteList(notes: List<ImportNote>) {
    if (notes.isEmpty()) {
        Text("✓ Todos os ajustes vieram iguais.", style = MaterialTheme.typography.bodySmall)
        return
    }
    // Ordem: o que veio, o aproximado, o ignorado, avisos.
    val order = listOf(ImportNote.Kind.OK, ImportNote.Kind.APPROX, ImportNote.Kind.IGNORED, ImportNote.Kind.INFO)
    notes.sortedBy { order.indexOf(it.kind) }.forEach { n ->
        val (mark, color) = when (n.kind) {
            ImportNote.Kind.OK -> "✓" to Color.Unspecified
            ImportNote.Kind.APPROX -> "≈" to Color.Unspecified
            ImportNote.Kind.IGNORED -> "✗ Ignorado:" to MaterialTheme.colorScheme.error
            ImportNote.Kind.INFO -> "ℹ" to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Text("$mark ${n.text}", style = MaterialTheme.typography.bodySmall, color = color)
    }
}
