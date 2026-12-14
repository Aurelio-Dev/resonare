package dev.aurelio.resonare

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.TapeSettings
import dev.aurelio.resonare.audio.TubeSettings
import dev.aurelio.resonare.settings.EffectKind
import dev.aurelio.resonare.settings.EffectPreset
import dev.aurelio.resonare.settings.EffectPresets
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

/** O efeito na lista de "Meus prontos" (Volume e balanço não tem). */
internal val Effect.kind: EffectKind?
    get() = when (this) {
        Effect.BASS -> EffectKind.BASS
        Effect.PSYCHO_BASS -> EffectKind.PSYCHO_BASS
        Effect.CLARITY -> EffectKind.CLARITY
        Effect.DIALOGUE -> EffectKind.DIALOGUE
        Effect.GAME -> EffectKind.GAME
        Effect.DYNAMIC_EQ -> EffectKind.DYNAMIC_EQ
        Effect.COMPRESSOR -> EffectKind.COMPRESSOR
        Effect.LEVELER -> EffectKind.LEVELER
        Effect.LIMITER -> EffectKind.LIMITER
        Effect.CONVOLVER -> EffectKind.CONVOLVER
        Effect.SURROUND -> EffectKind.SURROUND
        Effect.CROSSFEED -> EffectKind.CROSSFEED
        Effect.STEREO_IMAGE -> EffectKind.STEREO_IMAGE
        Effect.SPATIAL_EQ -> EffectKind.SPATIAL_EQ
        Effect.SPEAKER -> EffectKind.SPEAKER
        Effect.TUBE -> EffectKind.TUBE
        Effect.TAPE -> EffectKind.TAPE
        Effect.SPECTRUM_EXTENSION -> EffectKind.SPECTRUM_EXTENSION
        Effect.FET_COMPRESSOR -> EffectKind.FET_COMPRESSOR
        Effect.REVERB -> EffectKind.REVERB
        Effect.OUTPUT -> null
    }

/**
 * Pronto que vem com o app ("Prontos" do EQ dinâmico e do EQ espacial): não se
 * renomeia nem se apaga. [group] e [about] aparecem na lista.
 */
internal class AppPreset(
    val label: String,
    val group: String,
    val about: String,
    val isActive: (EqSettings) -> Boolean,
    val apply: (EqSettings) -> EqSettings,
)

private val DYNAMIC_APP_PRESETS = DynamicEqSettings.PRESETS.map { p ->
    AppPreset(
        p.label, p.group, p.about,
        isActive = { it.dynamicEq.bands == p.bands },
        apply = { it.copy(dynamicEq = it.dynamicEq.copy(bands = p.bands)) },
    )
}

private val SPATIAL_APP_PRESETS = SpatialEqSettings.PRESETS.map { p ->
    AppPreset(
        p.label, p.group, p.about,
        isActive = { it.spatialEq.bands == p.bands && it.spatialEq.room == p.room },
        apply = { it.copy(spatialEq = it.spatialEq.withPreset(p)) },
    )
}

private val TUBE_APP_PRESETS = TubeSettings.PRESETS.map { p ->
    AppPreset(p.label, p.group, p.about, isActive = { it.tube.preset() == p }, apply = { it.copy(tube = it.tube.withPreset(p)) })
}

private val TAPE_APP_PRESETS = TapeSettings.PRESETS.map { p ->
    AppPreset(p.label, p.group, p.about, isActive = { it.tape.preset() == p }, apply = { it.copy(tape = it.tape.withPreset(p)) })
}

private val SPECTRUM_APP_PRESETS = SpectrumExtensionSettings.PRESETS.map { p ->
    AppPreset(
        p.label, p.group, p.about,
        isActive = { it.spectrumExtension.preset() == p },
        apply = { it.copy(spectrumExtension = it.spectrumExtension.withPreset(p)) },
    )
}

private val FET_APP_PRESETS = FetCompressorSettings.PRESETS.map { p ->
    AppPreset(
        p.label, p.group, p.about,
        isActive = { it.fetCompressor.preset() == p },
        apply = { it.copy(fetCompressor = it.fetCompressor.withPreset(p)) },
    )
}

private val REVERB_APP_PRESETS = ReverbSettings.PRESETS.map { p ->
    AppPreset(p.label, p.group, p.about, isActive = { it.reverb.preset() == p }, apply = { it.copy(reverb = it.reverb.withPreset(p)) })
}

/** Os prontos do app que entram na lista do efeito (vazio: a lista é só "Meus prontos"). */
internal val Effect.appPresets: List<AppPreset>
    get() = when (this) {
        Effect.DYNAMIC_EQ -> DYNAMIC_APP_PRESETS
        Effect.SPATIAL_EQ -> SPATIAL_APP_PRESETS
        Effect.TUBE -> TUBE_APP_PRESETS
        Effect.TAPE -> TAPE_APP_PRESETS
        Effect.SPECTRUM_EXTENSION -> SPECTRUM_APP_PRESETS
        Effect.FET_COMPRESSOR -> FET_APP_PRESETS
        Effect.REVERB -> REVERB_APP_PRESETS
        else -> emptyList()
    }

/** Nome do pronto do usuário que bate com o efeito agora (para os resumos), ou null. */
@Composable
internal fun rememberActiveMine(effect: Effect, eq: dev.aurelio.resonare.audio.EqSettings): String? {
    val kind = effect.kind ?: return null
    val all by ResonareState.effectPresets.collectAsState()
    val part = kind.part(eq)
    return remember(all, part) { EffectPresets.active(all, kind, eq)?.name }
}

private fun savedCount(n: Int) = if (n == 1) "1 salvo" else "$n salvos"

/** "12 do app, 3 seus" / "12 do app" (efeitos com prontos do app). */
private fun mixedCount(app: Int, mine: Int) =
    "$app do app" + when (mine) {
        0 -> ""
        1 -> ", 1 seu"
        else -> ", $mine seus"
    }

/**
 * Linha "Meus prontos" na janela do efeito: mostra o pronto ativo e quantos há.
 * Tocar abre a lista; o botão ao lado salva os ajustes atuais como pronto.
 */
@Composable
internal fun MyPresetsRow(effect: Effect) {
    val kind = effect.kind ?: return
    val eq by ResonareState.eq.collectAsState()
    val all by ResonareState.effectPresets.collectAsState()
    val mine = remember(all, kind) { EffectPresets.of(all, kind) }
    val app = effect.appPresets
    val active = rememberActiveMine(effect, eq) ?: app.firstOrNull { it.isActive(eq) }?.label
    var listing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .clickable { listing = true }
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (app.isEmpty()) "Meus prontos" else "Prontos", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                InfoButton(if (app.isEmpty()) Infos.MY_PRESETS else Infos.PRESETS_WITH_APP, size = 16.dp)
            }
            Text(
                buildAnnotatedString {
                    when {
                        app.isNotEmpty() -> {
                            if (active != null) {
                                withStyle(SpanStyle(color = Rc.accent, fontWeight = FontWeight.Medium)) { append(active) }
                                append(" · ")
                            }
                            append(mixedCount(app.size, mine.size))
                        }
                        mine.isEmpty() -> append("Nenhum salvo ainda")
                        active != null -> {
                            withStyle(SpanStyle(color = Rc.accent, fontWeight = FontWeight.Medium)) { append(active) }
                            append(" · " + savedCount(mine.size))
                        }
                        else -> append(savedCount(mine.size))
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(onClick = { saving = true }, shape = RoundedCornerShape(12.dp), color = Rc.accentSoft, modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(RIcons.Save, "Salvar como pronto", tint = Rc.accent, modifier = Modifier.size(20.dp))
            }
        }
        Icon(RIcons.Chevron, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
    }

    if (listing) MyPresetsSheet(effect, kind) { listing = false }
    if (saving) SavePresetDialog(effect, kind) { saving = false }
}

/** Diálogo de nome para salvar os ajustes atuais do efeito como pronto. */
@Composable
private fun SavePresetDialog(effect: Effect, kind: EffectKind, onDone: () -> Unit) {
    val all = ResonareState.effectPresets.value
    val active = EffectPresets.active(all, kind, ResonareState.eq.value)
    NameDialog(
        title = "Salvar pronto",
        subtitle = effect.title,
        initial = active?.name ?: EffectPresets.suggestName(all, kind),
        confirm = "Salvar",
        check = { EffectPresets.checkName(ResonareState.effectPresets.value, kind, it) },
        allowTaken = true,
        help = "Guarda só os ajustes deste efeito. O resto do som não muda.",
        onDismiss = onDone,
        onConfirm = { name ->
            val now = ResonareState.eq.value
            ResonareState.effectPresets.update { EffectPresets.save(it, kind, name, now) }
            onDone()
        },
    )
}

/** Lista dos prontos do efeito, na altura padrão das janelas, com busca e "Salvar ajustes atuais". */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun MyPresetsSheet(effect: Effect, kind: EffectKind, onDismiss: () -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val all by ResonareState.effectPresets.collectAsState()
    val mine = remember(all, kind) { EffectPresets.of(all, kind) }
    val activeId = remember(all, kind.part(eq)) { EffectPresets.active(all, kind, eq)?.id }
    val app = effect.appPresets
    // Os seus têm prioridade: o do app só ganha o ✓ se nenhum seu bate com o som.
    val activeApp = remember(kind.part(eq), activeId) { if (activeId != null) null else app.firstOrNull { it.isActive(eq) }?.label }
    var query by remember { mutableStateOf("") }
    val shown = remember(mine, query) { EffectPresets.search(mine, query) }
    val shownApp = remember(app, query) { app.filter { EffectPresets.matches(it.label, query) } }
    var options by remember { mutableStateOf<EffectPreset?>(null) }
    var saving by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<EffectPreset?>(null) }
    // Último excluído (com a posição na lista inteira), para o "Desfazer".
    var deleted by remember { mutableStateOf<Pair<EffectPreset, Int>?>(null) }
    LaunchedEffect(deleted) {
        if (deleted != null) {
            delay(UNDO_MS)
            deleted = null
        }
    }

    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .fillMaxHeight(SHEET_HEIGHT)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(if (app.isEmpty()) "Meus prontos" else "Prontos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    effect.title + when {
                        app.isNotEmpty() -> " · " + mixedCount(app.size, mine.size)
                        mine.isNotEmpty() -> " · " + savedCount(mine.size)
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Rc.muted,
                )
            }
            if (mine.size + app.size > SEARCH_FROM) {
                SearchField(query, if (app.isEmpty()) "Buscar pelo nome" else "Buscar nos seus e nos do app") { query = it }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    app.isNotEmpty() -> if (shown.isEmpty() && shownApp.isEmpty()) {
                        Note("Nenhum pronto com \"${query.trim()}\" no nome.")
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Seus em cima (com ⋮); na busca, o grupo some se nada bate.
                            if (shown.isNotEmpty() || query.isBlank()) {
                                item(key = "h-mine") { ListGroupLabel("Seus") }
                                if (mine.isEmpty()) {
                                    item(key = "hint") { EmptyMineHint() }
                                }
                                items(shown, key = { it.id }) { p ->
                                    PresetLine(
                                        preset = p,
                                        active = p.id == activeId,
                                        onClick = { updateEq { EffectPresets.apply(p, it) } },
                                        onOptions = { options = p },
                                    )
                                }
                            }
                            appGroups(shownApp, activeApp)
                        }
                    }
                    mine.isEmpty() -> Note(
                        "Nenhum pronto salvo ainda. Ajuste o efeito do seu jeito e toque em \"Salvar ajustes atuais como pronto\".",
                    )
                    shown.isEmpty() -> Note("Nenhum pronto com \"${query.trim()}\" no nome.")
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shown, key = { it.id }) { p ->
                            PresetLine(
                                preset = p,
                                active = p.id == activeId,
                                onClick = { updateEq { EffectPresets.apply(p, it) } },
                                onOptions = { options = p },
                            )
                        }
                    }
                }
            }

            deleted?.let { (p, index) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Rc.surface2)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "\"${p.name}\" excluído",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = {
                        ResonareState.effectPresets.update { EffectPresets.restore(it, p, index) }
                        deleted = null
                    }) { Text("Desfazer", color = Rc.accent, fontWeight = FontWeight.SemiBold) }
                }
            }
            PrimaryButton("+ Salvar ajustes atuais como pronto", Modifier.fillMaxWidth()) { saving = true }
        }
    }

    options?.let { p ->
        PresetOptionsSheet(
            preset = p,
            effect = effect,
            onDismiss = { options = null },
            onUse = {
                updateEq { EffectPresets.apply(p, it) }
                options = null
            },
            onOverwrite = {
                val now = ResonareState.eq.value
                ResonareState.effectPresets.update { EffectPresets.overwrite(it, p.id, now) }
                options = null
            },
            onRename = {
                options = null
                renaming = p
            },
            onDelete = {
                val index = ResonareState.effectPresets.value.indexOfFirst { it.id == p.id }
                ResonareState.effectPresets.update { EffectPresets.delete(it, p.id) }
                if (index >= 0) deleted = p to index
                options = null
            },
        )
    }
    if (saving) SavePresetDialog(effect, kind) { saving = false }
    renaming?.let { p ->
        NameDialog(
            title = "Renomear \"${p.name}\"",
            subtitle = effect.title,
            initial = p.name,
            confirm = "Renomear",
            check = { EffectPresets.checkName(ResonareState.effectPresets.value, kind, it, ignoreId = p.id) },
            allowTaken = false,
            taken = "Já existe um pronto com esse nome neste efeito.",
            onDismiss = { renaming = null },
            onConfirm = { name ->
                ResonareState.effectPresets.update { EffectPresets.rename(it, p.id, name) }
                renaming = null
            },
        )
    }
}

/** Os prontos do app em grupos ("Do app · Corrigir"...), na ordem da lista. */
private fun LazyListScope.appGroups(list: List<AppPreset>, activeLabel: String?) {
    var group: String? = null
    list.forEach { p ->
        if (p.group != group) {
            group = p.group
            val g = p.group
            item(key = "h-app-$g") { ListGroupLabel("Do app · $g") }
        }
        item(key = "app-${p.label}") {
            AppPresetLine(p, active = p.label == activeLabel) { updateEq(p.apply) }
        }
    }
}

@Composable
private fun ListGroupLabel(text: String) {
    Text(
        text.uppercase(),
        Modifier.padding(top = 10.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Rc.muted,
        fontWeight = FontWeight.SemiBold,
    )
}

/** Lugar dos seus prontos quando ainda não há nenhum. */
@Composable
private fun EmptyMineHint() {
    Text(
        "Os prontos que você salvar aparecem aqui em cima.",
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Rc.surface2, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = Rc.muted,
    )
}

/** Pronto do app: nome e para que serve. Toque usa; não tem opções (não se renomeia nem se apaga). */
@Composable
private fun AppPresetLine(preset: AppPreset, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Rc.accentSoft else Rc.surface2)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                preset.label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (active) Rc.accent else Rc.text,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(preset.about, style = MaterialTheme.typography.bodySmall, color = Rc.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (active) Icon(RIcons.Check, "Em uso", tint = Rc.accent, modifier = Modifier.size(20.dp))
    }
}

/** Uma linha da lista: toque usa, segurar ou ⋯ abre as opções. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetLine(preset: EffectPreset, active: Boolean, onClick: () -> Unit, onOptions: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Rc.accentSoft else Rc.surface2)
            .combinedClickable(onClick = onClick, onLongClick = onOptions)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            preset.name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (active) Rc.accent else Rc.text,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (active) Icon(RIcons.Check, "Em uso", tint = Rc.accent, modifier = Modifier.size(20.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onOptions),
            contentAlignment = Alignment.Center,
        ) {
            Icon(RIcons.More, "Opções de ${preset.name}", tint = Rc.muted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun SearchField(query: String, placeholder: String = "Buscar pelo nome", onChange: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Rc.surface2)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(RIcons.Search, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = Rc.muted)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Rc.text),
                cursorBrush = SolidColor(Rc.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                RIcons.Close,
                "Limpar busca",
                tint = Rc.muted,
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable { onChange("") },
            )
        }
    }
}

/** Janela curta de opções de um pronto do usuário. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetOptionsSheet(
    preset: EffectPreset,
    effect: Effect,
    onDismiss: () -> Unit,
    onUse: () -> Unit,
    onOverwrite: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .sheetMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.padding(bottom = 4.dp)) {
                Text(preset.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Pronto seu · ${effect.title}", style = MaterialTheme.typography.bodyMedium, color = Rc.muted)
            }
            OptionLine("Usar este pronto", onClick = onUse)
            OptionLine("Salvar ajustes atuais neste pronto", "Troca o que ele guarda pelo que está na janela agora", onClick = onOverwrite)
            OptionLine("Renomear", onClick = onRename)
            OptionLine("Excluir", color = Rc.warn, onClick = onDelete)
        }
    }
}

@Composable
internal fun OptionLine(title: String, detail: String? = null, color: androidx.compose.ui.graphics.Color = Rc.text, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = color)
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Rc.muted) }
    }
}

/** A busca aparece quando a lista passa disso. */
private const val SEARCH_FROM = 6

/** Tempo do "Desfazer" depois de excluir. */
internal const val UNDO_MS = 6000L
