package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.settings.FactoryPreset
import dev.aurelio.resonare.settings.FactoryPresets
import dev.aurelio.resonare.settings.OutputProfiles
import dev.aurelio.resonare.settings.Presets
import dev.aurelio.resonare.settings.UserPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A predefinição do app que bate com o EQ atual, ou null. A conta (levar cada
 * predefinição para as bandas em uso) roda fora da thread principal; enquanto
 * isso fica a resposta anterior.
 */
@Composable
internal fun rememberFactoryActive(eq: EqSettings): FactoryPreset? {
    val state = produceState(FactoryPresets.active(eq, computeMissing = false), eq) {
        value = withContext(Dispatchers.Default) { FactoryPresets.active(eq) }
    }
    return state.value
}

/** Nome do que está tocando: um preset seu, uma predefinição do app, ou null. */
@Composable
internal fun rememberPresetName(eq: EqSettings, presets: List<UserPreset>): String? {
    val factory = rememberFactoryActive(eq)
    return Presets.active(presets, eq)?.name ?: factory?.name
}

/**
 * Barra de presets da aba EQ: o seletor (abre a lista de presets), salvar o som
 * atual e zerar o EQ. Aplicar, renomear, apagar, exportar e importar (do
 * Resonare e do ViPER4Android) ficam na janela da lista, junto com as
 * predefinições do app (Rock, Pop, Reforço vocal...).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PresetBar(
    onImport: () -> Unit,
    onExportFile: (List<UserPreset>) -> Unit,
    onShare: (List<UserPreset>) -> Unit,
    onResetEq: () -> Unit,
) {
    val eq by ResonareState.eq.collectAsState()
    val presets by ResonareState.presets.collectAsState()
    val active = Presets.active(presets, eq)
    val factory = rememberFactoryActive(eq)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<UserPreset?>(null) }
    var deleting by remember { mutableStateOf<UserPreset?>(null) }
    var exporting by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = { listing = true },
            shape = RoundedCornerShape(16.dp),
            color = Rc.surface,
            modifier = Modifier.weight(1f).height(52.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Preset", style = MaterialTheme.typography.labelSmall, color = Rc.muted)
                    Text(
                        active?.name ?: factory?.name ?: "Som atual (não salvo)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                Icon(RIcons.Down, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
            }
        }
        IconSquare(RIcons.Save, "Salvar som atual") { saving = true }
        IconSquare(RIcons.Reset, "Zerar EQ", onClick = onResetEq)
    }

    // Deixa as predefinições do app prontas para as bandas em uso (a conta é
    // feita uma vez por disposição e fica guardada).
    val layout = eq.graphic.layout
    LaunchedEffect(layout) { withContext(Dispatchers.Default) { FactoryPresets.warmUp(layout) } }

    if (listing) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { listing = false; managing = false }, sheetState = state, containerColor = Rc.surface) {
            Column(
                Modifier
                    .sheetMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TitleInfo("Presets", Infos.PRESETS, Modifier.weight(1f))
                    if (presets.isNotEmpty()) {
                        TextButton(onClick = { managing = !managing }) { Text(if (managing) "Pronto" else "Gerenciar") }
                    }
                }
                GroupLabel("Seus presets")
                if (presets.isEmpty()) {
                    Text(
                        "Nenhum preset salvo ainda. Aplique uma predefinição do app e ajuste por cima, ou monte o seu e toque em Salvar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Rc.muted,
                    )
                }
                presets.forEach { p ->
                    val isActive = p.id == active?.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) Rc.accentSoft else Rc.surface2)
                            .clickable(enabled = !managing) { ResonareState.eq.value = Presets.apply(p, ResonareState.eq.value) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            p.name,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isActive) Rc.accent else Rc.text,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (managing) {
                            TextButton(onClick = { renaming = p }) { Text("Renomear") }
                            TextButton(onClick = { deleting = p }) { Text("Apagar", color = Rc.warn) }
                        } else if (isActive) {
                            Icon(RIcons.Check, "Tocando", tint = Rc.accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                PrimaryButton("Salvar som atual", Modifier.fillMaxWidth()) { saving = true }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Importar", Modifier.weight(1f)) { listing = false; onImport() }
                    SoftButton("Exportar", Modifier.weight(1f), enabled = presets.isNotEmpty()) { exporting = true }
                }
                FactoryPresets.Group.entries.forEach { group ->
                    GroupLabel("Do app · ${group.label}", Modifier.padding(top = 8.dp))
                    FactoryPresets.ALL.filter { it.group == group }.forEach { p ->
                        FactoryRow(p, isActive = active == null && factory?.id == p.id, enabled = !managing) {
                            scope.launch {
                                // Rápido depois da primeira vez (fica guardado); fora da tela por via das dúvidas.
                                withContext(Dispatchers.Default) { FactoryPresets.graphic(p, ResonareState.eq.value.graphic.layout) }
                                updateEq { FactoryPresets.apply(p, it) }
                            }
                        }
                    }
                }
                Text(
                    if (eq.eqMode == EqMode.PARAMETRIC) "As predefinições do app mexem só no EQ (bandas e pré-amp). No paramétrico entram como poucas bandas suaves, que você pode ajustar."
                    else "As predefinições do app mexem só no EQ (bandas e pré-amp), nas ${eq.graphic.layout.size} bandas que você escolheu. Efeitos, correção do fone e volume ficam como estão.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Rc.muted,
                )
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
            initial = active?.name ?: factory?.let { suggestCopyName(presets, it) } ?: Presets.suggestName(presets),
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
private fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, style = MaterialTheme.typography.labelSmall, color = Rc.muted, fontWeight = FontWeight.SemiBold)
}

/** Linha de uma predefinição do app: nome e uma linha sobre o som. Toque aplica. */
@Composable
private fun FactoryRow(p: FactoryPreset, isActive: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isActive) Rc.accentSoft else Rc.surface2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                p.name,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isActive) Rc.accent else Rc.text,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(p.summary, style = MaterialTheme.typography.labelSmall, color = Rc.muted)
        }
        if (isActive) Icon(RIcons.Check, "Tocando", tint = Rc.accent, modifier = Modifier.size(20.dp))
    }
}

/** Nome sugerido para guardar uma predefinição do app como preset seu: "Meu Rock", "Meu Rock 2"... */
private fun suggestCopyName(presets: List<UserPreset>, p: FactoryPreset): String {
    val base = "Meu ${p.name}"
    if (presets.none { it.name.equals(base, ignoreCase = true) }) return base
    var n = 2
    while (presets.any { it.name.equals("$base $n", ignoreCase = true) }) n++
    return "$base $n"
}

@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    check: (String) -> Presets.NameCheck,
    allowTaken: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    subtitle: String? = null,
    help: String? = null,
    taken: String = "Já existe um preset com esse nome.",
) {
    var name by remember { mutableStateOf(initial) }
    val result = check(name)
    val ok = result == Presets.NameCheck.Ok || (allowTaken && result is Presets.NameCheck.Taken)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Rc.muted) }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nome") })
                val hint = when (result) {
                    Presets.NameCheck.Ok -> null
                    Presets.NameCheck.Blank -> "Digite um nome."
                    Presets.NameCheck.TooLong -> "Nome muito longo (até ${Presets.MAX_NAME_LENGTH} letras)."
                    is Presets.NameCheck.Taken ->
                        if (allowTaken) "Já existe \"${result.name}\": salvar vai substituir."
                        else taken
                } ?: help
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

    SettingsGroup("Perfis por saída") {
        SettingsItem(
            title = "Cada saída lembra seus ajustes",
            detail = "EQ, efeitos e correção por aparelho",
            checked = enabled,
            onCheckedChange = { ResonareState.profilesEnabled.value = it },
            info = Infos.OUTPUT_PROFILES,
            divider = enabled && profiles.isNotEmpty(),
        )
        if (enabled) {
            val list = OutputProfiles.sorted(profiles)
            list.forEachIndexed { i, p ->
                val isCurrent = p.device.key == current?.key
                Row(
                    Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.device.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            p.device.kind.label + if (isCurrent) " · agora" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isCurrent) Rc.cyan else Rc.muted,
                        )
                    }
                    if (!isCurrent) {
                        p.sound(mode)?.let { sound ->
                            TextButton(onClick = {
                                val cur = ResonareState.eq.value
                                // Correção do fone e perfil auditivo são de quem está tocando: ficam os atuais.
                                ResonareState.eq.value = sound.copy(enabled = cur.enabled).withDeviceParts(cur)
                            }) { Text("Usar aqui") }
                        }
                        TextButton(onClick = {
                            ResonareState.outputProfiles.update { OutputProfiles.forget(it, p.device.key) }
                        }) { Text("Esquecer", color = Rc.muted) }
                    }
                }
                if (i < list.lastIndex) HorizontalDivider(color = Rc.outline, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}
