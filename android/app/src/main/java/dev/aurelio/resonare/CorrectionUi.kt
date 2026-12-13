package dev.aurelio.resonare

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.settings.AutoEqAssets
import dev.aurelio.resonare.settings.AutoEqDb
import dev.aurelio.resonare.settings.AutoEqEntry
import dev.aurelio.resonare.settings.EqApoImport
import dev.aurelio.resonare.settings.ImportNote
import dev.aurelio.resonare.settings.OutputDevice
import dev.aurelio.resonare.settings.OutputKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.util.Locale

private fun setCorrection(c: HeadphoneCorrection?) = ResonareState.eq.update { it.copy(correction = c) }

/**
 * Cartão "Correção do fone": escolher o modelo no banco do AutoEQ (embutido,
 * sem internet) ou importar um ParametricEQ.txt. A correção entra antes do EQ
 * do usuário e fica no perfil da saída que está tocando.
 */
@Composable
internal fun HeadphoneCorrectionCard(onImportFile: () -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val current by ResonareState.currentOutput.collectAsState()
    val profilesOn by ResonareState.profilesEnabled.collectAsState()
    val sessionMode by ResonareState.sessionModeEnabled.collectAsState()
    var searching by remember { mutableStateOf(false) }
    val c = eq.correction

    if (searching) {
        AutoEqSearchDialog(
            initialQuery = suggestedQuery(current),
            onDismiss = { searching = false },
            onPick = { entry ->
                setCorrection(AutoEqDb.toCorrection(entry))
                searching = false
            },
        )
    }

    Section("Correção do fone (AutoEQ)") {
        if (c == null) {
            Text(
                "Escolha o modelo do seu fone e o Resonare aplica a correção medida pelo projeto AutoEQ, que " +
                    "deixa o fone perto da curva de referência (Harman). O seu EQ continua valendo por cima dela.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(c.name, style = MaterialTheme.typography.titleSmall)
            Text(
                "${c.source} · ${c.filters.size} filtros · pré-amp ${fmtDb(c.preampDb)}",
                style = MaterialTheme.typography.bodySmall,
            )
            LabeledSwitch("Correção ligada", c.enabled) { on -> setCorrection(c.copy(enabled = on)) }
            if (c.enabled) {
                EqCurveView(bands = c.bands(), markers = emptyList(), selected = -1, onSelect = {})
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { searching = true }) { Text(if (c == null) "Buscar meu fone" else "Trocar modelo") }
            OutlinedButton(onClick = onImportFile) { Text("Importar .txt") }
            if (c != null) TextButton(onClick = { setCorrection(null) }) { Text("Remover") }
        }
        val out = current
        if (c != null && out?.kind == OutputKind.SPEAKER) {
            Text(
                "Atenção: está tocando no alto-falante do celular, e essa correção é feita para um fone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (profilesOn && out != null) {
            Text(
                "Fica guardada no perfil de \"${out.name}\": cada saída usa a sua correção. Presets não mexem nela.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (c != null && sessionMode) {
            Text(
                "Modo sessão: os filtros estreitos da correção ficam aproximados (o Android só aceita faixas). " +
                    "No modo captura a correção é exata.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            "Dados do AutoEQ (Jaakko Pasanen, licença MIT), embutidos no app: funciona sem internet. " +
                "\"Importar .txt\" aceita o ParametricEQ.txt do AutoEQ ou uma configuração do Equalizer APO.",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** Nome do fone Bluetooth/USB conectado, para já começar a busca por ele. */
private fun suggestedQuery(out: OutputDevice?): String = when (out?.kind) {
    OutputKind.BLUETOOTH, OutputKind.USB -> out.name
    else -> ""
}

@Composable
private fun AutoEqSearchDialog(initialQuery: String, onDismiss: () -> Unit, onPick: (AutoEqEntry) -> Unit) {
    val context = LocalContext.current
    var db by remember { mutableStateOf<AutoEqDb?>(null) }
    var query by remember { mutableStateOf(initialQuery) }
    var result by remember { mutableStateOf<AutoEqDb.Search?>(null) }

    LaunchedEffect(Unit) { db = AutoEqAssets.load(context) }
    LaunchedEffect(db, query) {
        val d = db ?: return@LaunchedEffect
        delay(120) // espera parar de digitar
        result = withContext(Dispatchers.Default) { d.search(query) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar fone no AutoEQ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Marca e modelo") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth(),
                )
                val d = db
                val r = result
                when {
                    d == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    d.entries.isEmpty() -> Text(
                        "O banco do AutoEQ não abriu neste aparelho. Dá para importar o ParametricEQ.txt do seu fone.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    query.isBlank() -> Text(
                        "Digite a marca e o modelo (ex.: QCY T13, Galaxy Buds2 Pro, Sony WH-1000XM4). " +
                            "São ${fmtCount(d.entries.size)} fones no banco.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    r == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> SearchResults(r, d.entries.size, onPick)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
private fun SearchResults(r: AutoEqDb.Search, total: Int, onPick: (AutoEqEntry) -> Unit) {
    if (r.hits.isEmpty()) {
        Text(
            "Nenhum fone com \"${r.query.trim()}\" entre os ${fmtCount(total)} do AutoEQ. Tente só a marca ou só " +
                "o número do modelo. Se o seu fone ainda não foi medido, dá para testar a correção de um modelo " +
                "irmão da mesma marca (com cuidado: pode não combinar) ou importar um ParametricEQ.txt.",
            style = MaterialTheme.typography.bodySmall,
        )
        return
    }
    if (!r.exact) {
        Text(
            "Não achei \"${r.query.trim()}\" exatamente. Parecidos (confira se é o mesmo modelo, " +
                "variações como Pro e Pro+ soam diferente):",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
        r.hits.forEachIndexed { i, hit ->
            if (i > 0) HorizontalDivider()
            val e = hit.entry
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(e) }
                    .padding(vertical = 8.dp),
            ) {
                Text(e.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    listOf("medição ${e.source}", e.formLabel).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

/** Confirmação do .txt escolhido em "Importar .txt" (ou o erro de leitura). */
@Composable
internal fun CorrectionImportDialog(fileName: String, result: EqApoImport.CorrectionResult, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (result is EqApoImport.CorrectionResult.Ok) "Usar como correção do fone?" else "Não deu para usar") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(fileName, style = MaterialTheme.typography.labelSmall)
                when (result) {
                    is EqApoImport.CorrectionResult.Failed -> Text(
                        result.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    is EqApoImport.CorrectionResult.Ok -> {
                        val c = result.correction
                        Text(c.name, style = MaterialTheme.typography.titleSmall)
                        Text("${c.filters.size} filtros · pré-amp ${fmtDb(c.preampDb)}", style = MaterialTheme.typography.bodySmall)
                        EqCurveView(bands = c.bands(), markers = emptyList(), selected = -1, onSelect = {})
                        result.notes.forEach { n -> Text(noteText(n), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
        confirmButton = {
            if (result is EqApoImport.CorrectionResult.Ok) {
                TextButton(onClick = {
                    setCorrection(result.correction)
                    onDismiss()
                }) { Text("Usar") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (result is EqApoImport.CorrectionResult.Ok) "Cancelar" else "Fechar") }
        },
    )
}

internal fun noteText(n: ImportNote): String = when (n.kind) {
    ImportNote.Kind.OK -> "✓ ${n.text}"
    ImportNote.Kind.APPROX -> "≈ ${n.text}"
    ImportNote.Kind.IGNORED -> "✗ Ignorado: ${n.text}"
    ImportNote.Kind.INFO -> "ℹ ${n.text}"
}

private fun fmtDb(v: Float) = String.format(Locale.ROOT, "%+.1f dB", v).replace('.', ',')

private fun fmtCount(n: Int) = String.format(Locale.forLanguageTag("pt-BR"), "%,d", n)
