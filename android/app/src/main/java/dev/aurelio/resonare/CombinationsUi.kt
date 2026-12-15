package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.ComboContext
import dev.aurelio.resonare.audio.ComboFix
import dev.aurelio.resonare.audio.ComboPart
import dev.aurelio.resonare.audio.ComboSeverity
import dev.aurelio.resonare.audio.Combination
import dev.aurelio.resonare.audio.Combinations
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.LimiterWatch
import dev.aurelio.resonare.settings.OutputKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

// Telas do verificador de combinações: faixa na aba Efeitos, ponto nos ícones,
// janela "Combinações" (cartões com Resolver/Ignorar), janela "Resolver"
// (opções com "o que muda" e segurar para ouvir) e a linha compacta dentro da
// janela de cada efeito. As regras ficam em audio/Combinations.kt.

/** O efeito (janela) de cada parte citada; o EQ e a saturação na curva não têm. */
internal val ComboPart.effect: Effect?
    get() = Effect.entries.firstOrNull { it.name == name }

internal val ComboPart.icon: ImageVector
    get() = when (this) {
        ComboPart.EQ -> RIcons.Eq
        ComboPart.EQ_SATURATION -> RIcons.Saturation
        else -> effect?.icon ?: RIcons.Effects
    }

internal fun Effect.comboPart(): ComboPart? = ComboPart.entries.firstOrNull { it.name == name }

internal val ComboSeverity.color: Color
    get() = if (this == ComboSeverity.ATTENTION) Rc.warn else Rc.cyan

/** O que o verificador vê agora. [visible] = sem os ignorados e resolvidos. */
internal data class ComboView(
    val enabled: Boolean,
    val all: List<Combination>,
    val visible: List<Combination>,
    val ignored: List<Combination>,
    val ctx: ComboContext,
) {
    val attention: Int get() = visible.count { it.severity == ComboSeverity.ATTENTION }
    val tips: Int get() = visible.count { it.severity == ComboSeverity.TIP }

    /** O pior aviso que cita [effect] (para o ponto no ícone). */
    fun worstFor(effect: Effect): ComboSeverity? {
        if (!enabled) return null
        val p = effect.comboPart() ?: return null
        return visible.filter { p in it.parts }.minOfOrNull { it.severity.ordinal }?.let { ComboSeverity.entries[it] }
    }
}

@Composable
internal fun rememberCombos(): ComboView {
    val eq by ResonareState.eq.collectAsState()
    val status by ResonareState.capture.collectAsState()
    val output by ResonareState.currentOutput.collectAsState()
    val session by ResonareState.sessionModeEnabled.collectAsState()
    val noMbc by ResonareState.sessionCompressorUnsupported.collectAsState()
    val held by ResonareState.limiterHeldDb.collectAsState()
    val ignoredMap by ResonareState.ignoredCombos.collectAsState()
    val enabled by ResonareState.comboWarnings.collectAsState()
    val ctx = ComboContext(
        capture = status is CaptureStatus.Running,
        onSpeaker = output?.let { it.kind == OutputKind.SPEAKER },
        sessionMode = session,
        sessionCompressorWorks = !noMbc,
        limiterHeldDb = held,
    )
    val all = remember(eq, ctx) { Combinations.check(eq, ctx) }
    return ComboView(enabled, all, Combinations.visible(all, ignoredMap), Combinations.ignoredOnes(all, ignoredMap), ctx)
}

/**
 * Lê a redução do limitador a cada meio segundo enquanto a captura toca e
 * publica quanto ele segura de forma contínua (em dB inteiros, para o aviso
 * não piscar). Fica na tela principal.
 */
@Composable
internal fun LimiterWatcher() {
    val status by ResonareState.capture.collectAsState()
    val running = status is CaptureStatus.Running
    LaunchedEffect(running) {
        val watch = LimiterWatch()
        ResonareState.limiterHeldDb.value = 0f
        while (running) {
            watch.add(System.currentTimeMillis(), ResonareState.limiterReductionDb)
            // Histerese: só muda o número quando passa de 1 dB do anterior.
            val h = watch.held()
            val shown = ResonareState.limiterHeldDb.value
            if (kotlin.math.abs(h - shown) >= 1f || (h < 0.5f && shown != 0f)) {
                ResonareState.limiterHeldDb.value = if (h < 0.5f) 0f else h.roundToInt().toFloat()
            }
            delay(500)
        }
    }
}

/** Último "Resolver" aplicado, para a linha "Resolvido · Desfazer". */
internal data class ComboResolved(val combo: Combination, val fix: ComboFix, val before: EqSettings, val ignoredBefore: Map<String, String>)

internal object ComboUi {
    var resolved by mutableStateOf<ComboResolved?>(null)

    fun apply(view: ComboView, combo: Combination, fix: ComboFix) {
        val eq = ResonareState.eq.value
        val ignored = ResonareState.ignoredCombos.value
        val r = Combinations.resolve(eq, view.ctx, combo, fix, ignored)
        resolved = ComboResolved(combo, fix, eq, ignored)
        ResonareState.ignoredCombos.value = r.ignored
        ResonareState.eq.value = r.settings
    }

    fun undo() {
        val r = resolved ?: return
        ResonareState.eq.value = r.before.copy(enabled = ResonareState.eq.value.enabled)
        ResonareState.ignoredCombos.value = r.ignoredBefore
        resolved = null
    }

    fun ignore(c: Combination) = ResonareState.ignoredCombos.update { it + (c.id to c.signature) }

    fun restore(c: Combination) = ResonareState.ignoredCombos.update { it - c.id }
}

/** "Saturação 4 kHz e Saturação 8 kHz em 0%", "Pré-amp em -6 dB". */
private fun changesSummary(fix: ComboFix): String =
    fix.changes.groupBy { it.after }.entries.joinToString(" · ") { (after, list) ->
        Combinations.andList(list.map { it.what }) + " " + (if (after.endsWith("ado") || after.endsWith("ada")) after else "em $after")
    }

// ------------------------------------------------------------ aba Efeitos

/** Faixa "N combinações para revisar · M dicas" no topo da aba Efeitos. */
@Composable
internal fun ComboBanner(view: ComboView, onOpen: () -> Unit) {
    if (!view.enabled || view.visible.isEmpty()) return
    val a = view.attention
    val t = view.tips
    val text = buildList {
        if (a > 0) add(if (a == 1) "1 combinação para revisar" else "$a combinações para revisar")
        if (t > 0) add(if (t == 1) "1 dica" else "$t dicas")
    }.joinToString(" · ").let { if (a == 0) "Combinações: $it" else it }
    val color = if (a > 0) Rc.warn else Rc.cyan
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (a > 0) RIcons.Alert else RIcons.Combinations, null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = color, fontWeight = FontWeight.Medium)
        Icon(RIcons.Chevron, null, tint = color, modifier = Modifier.size(18.dp))
    }
}

// ------------------------------------------------------- janela Combinações

/**
 * Janela "Combinações". Com [resolveId] ela já abre no "Resolver" daquele
 * aviso (vindo da linha dentro da janela de um efeito) e fecha ao aplicar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CombinationsSheet(resolveId: String? = null, onDismiss: () -> Unit) {
    val view = rememberCombos()
    var resolving by remember { mutableStateOf(resolveId) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    DisposableEffect(Unit) {
        onDispose {
            ResonareState.heldBypass.value = null
            if (resolveId == null) ComboUi.resolved = null
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .fillMaxHeight(SHEET_HEIGHT)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val current = resolving?.let { id -> view.all.firstOrNull { it.id == id } }
            if (resolving != null && current != null && current.fixes.isNotEmpty()) {
                ResolveContent(
                    combo = current,
                    onCancel = { if (resolveId != null) onDismiss() else resolving = null },
                    onApply = { fix ->
                        ComboUi.apply(view, current, fix)
                        if (resolveId != null) onDismiss() else resolving = null
                    },
                )
            } else {
                LaunchedEffect(Unit) { resolving = null }
                CombinationsContent(view) { resolving = it.id }
            }
        }
    }
}

@Composable
private fun SheetHeader(icon: ImageVector, title: String, subtitle: String, info: InfoContent, color: Color = Rc.accent) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBox(icon, on = true, size = 44.dp, color = color)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                InfoButton(info)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
    }
}

@Composable
private fun CombinationsContent(view: ComboView, onResolve: (Combination) -> Unit) {
    val a = view.attention
    val t = view.tips
    val sub = when {
        !view.enabled -> "Avisos desligados em Ajustes"
        view.visible.isEmpty() -> "Verificado agora · tudo combinando"
        else -> "Verificado agora · " + buildList {
            if (a > 0) add("$a para revisar")
            if (t > 0) add(if (t == 1) "1 dica" else "$t dicas")
        }.joinToString(", ")
    }
    SheetHeader(RIcons.Combinations, "Combinações", sub, Infos.COMBINATIONS, color = if (a > 0) Rc.warn else Rc.accent)
    ComboUi.resolved?.let { ResolvedRow(it) }
    if (view.visible.isEmpty()) {
        Note(
            if (view.ctx.capture) "Nenhum efeito ligado está brigando com outro agora."
            else "Nenhum efeito ligado está brigando com outro. Com a captura parada, só os efeitos do modo sessão contam.",
            Rc.cyan,
            RIcons.Check,
        )
    }
    view.visible.forEach { c -> ComboCard(c, onResolve = { onResolve(c) }, onIgnore = { ComboUi.ignore(c) }) }
    if (view.ignored.isNotEmpty()) IgnoredBlock(view.ignored)
    Text(
        "Os avisos olham só o que está ligado agora, na ordem da cadeia. Nada muda sem você tocar em Aplicar.",
        style = MaterialTheme.typography.bodySmall,
        color = Rc.muted,
    )
}

@Composable
private fun ResolvedRow(r: ComboResolved) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.cyan.copy(alpha = 0.12f))
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(RIcons.Check, null, tint = Rc.cyan, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text("Resolvido: ${r.combo.title.replaceFirstChar { it.lowercase() }}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(changesSummary(r.fix), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
        Text(
            "Desfazer",
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { ComboUi.undo() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = Rc.accent,
        )
    }
}

@Composable
private fun SeverityPill(s: ComboSeverity) {
    Text(
        s.label,
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(s.color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = s.color,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        softWrap = false,
    )
}

/** Chip de um efeito citado (ícone + nome), com "+" entre eles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartChips(parts: List<ComboPart>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        parts.forEachIndexed { i, p ->
            if (i > 0) Text("+", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Rc.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(p.icon, null, tint = Rc.accent, modifier = Modifier.size(15.dp))
                Text(p.title, style = MaterialTheme.typography.labelMedium, color = Rc.text)
            }
        }
    }
}

@Composable
private fun ComboCard(c: Combination, onResolve: () -> Unit, onIgnore: () -> Unit) {
    val attention = c.severity == ComboSeverity.ATTENTION
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Rc.surface2)
            .then(if (attention) Modifier.border(1.dp, Rc.warn.copy(alpha = 0.5f), RoundedCornerShape(20.dp)) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.padding(top = 2.dp)) { SeverityPill(c.severity) }
            Text(c.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        PartChips(c.parts)
        Text(c.body, style = MaterialTheme.typography.bodySmall, color = Rc.muted, lineHeight = 18.sp)
        if (c.liveReductionDb > 0f) LimiterHeldMeter()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (c.fixes.isNotEmpty()) PillButton("Resolver", onResolve)
            Text(
                "Ignorar",
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onIgnore)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = Rc.muted,
            )
        }
    }
}

@Composable
private fun PillButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Rc.accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = Rc.bg,
    )
}

/** Barra "Agora · limitador segura −7 dB" (ao vivo). */
@Composable
private fun LimiterHeldMeter() {
    val r = rememberMeter { ResonareState.limiterReductionDb }
    val held by ResonareState.limiterHeldDb.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Agora", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Rc.bg),
        ) {
            Box(
                Modifier
                    .fillMaxWidth((kotlin.math.abs(r) / 12f).coerceIn(0f, 1f))
                    .height(6.dp)
                    .background(Rc.warn),
            )
        }
        Text("limitador segura −${held.roundToInt()} dB", style = MaterialTheme.typography.bodySmall, color = Rc.warn)
    }
}

@Composable
private fun IgnoredBlock(list: List<Combination>) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Ignoradas (${list.size})", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (!open) {
                    Text(
                        list.joinToString(" · ") { c -> c.title + ": " + c.parts.joinToString(" + ") { it.title } },
                        style = MaterialTheme.typography.bodySmall,
                        color = Rc.muted,
                        maxLines = 2,
                    )
                }
            }
            Icon(if (open) RIcons.Close else RIcons.Down, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
        }
        if (open) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Voltam sozinhas quando um dos efeitos citados mudar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
                list.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.title, style = MaterialTheme.typography.bodyMedium)
                            Text(c.parts.joinToString(" + ") { it.title }, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                        }
                        Text(
                            "Mostrar",
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { ComboUi.restore(c) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = Rc.accent,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------ Resolver

@Composable
private fun ResolveContent(combo: Combination, onCancel: () -> Unit, onApply: (ComboFix) -> Unit) {
    var chosen by remember(combo.id) { mutableStateOf(combo.fixes.indexOfFirst { it.recommended }.coerceAtLeast(0)) }
    val fix = combo.fixes[chosen.coerceIn(0, combo.fixes.lastIndex)]
    SheetHeader(RIcons.Combinations, "Resolver", combo.title, Infos.COMBINATIONS)
    Text(
        "Escolha como resolver. O som muda na hora em que você toca em Aplicar, e dá para desfazer depois.",
        style = MaterialTheme.typography.bodyMedium,
        color = Rc.muted,
    )
    combo.fixes.forEachIndexed { i, f -> FixOption(f, i == chosen) { chosen = i } }
    HoldToHear(fix)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.weight(1f))
        GhostButton("Cancelar", onClick = onCancel)
        Box(Modifier.width(140.dp)) { PrimaryButton("Aplicar", Modifier.fillMaxWidth()) { onApply(fix) } }
    }
}

@Composable
private fun FixOption(f: ComboFix, selected: Boolean, onSelect: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Rc.accentSoft.copy(alpha = 0.55f) else Rc.surface2)
            .then(if (selected) Modifier.border(1.5.dp, Rc.accent, RoundedCornerShape(18.dp)) else Modifier)
            .clickable(onClick = onSelect)
            .padding(start = 6.dp, end = 14.dp, top = 8.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(selectedColor = Rc.accent, unselectedColor = Rc.muted),
            )
            Text(f.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (f.recommended) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "Recomendado",
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Rc.accentSoft)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    color = Rc.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Column(Modifier.padding(start = 42.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(f.about, style = MaterialTheme.typography.bodySmall, color = Rc.muted, lineHeight = 18.sp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Rc.bg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                f.changes.forEach { ch ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ch.what, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text(ch.before, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                        Text("  →  ", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                        Text(ch.after, style = MaterialTheme.typography.bodySmall, color = if (selected) Rc.accent else Rc.text, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** "Segure para ouvir com o ajuste escolhido": o áudio recebe o ajuste enquanto o dedo está no botão. */
@Composable
private fun HoldToHear(fix: ComboFix) {
    var holding by remember { mutableStateOf(false) }
    DisposableEffect(fix) { onDispose { if (holding) ResonareState.heldBypass.value = null } }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (holding) Rc.accent else Rc.surface)
            .border(1.dp, Rc.outline, RoundedCornerShape(16.dp))
            .pointerInput(fix) {
                detectTapGestures(onPress = {
                    holding = true
                    ResonareState.heldBypass.value = { e -> fix.apply(e) }
                    try {
                        tryAwaitRelease()
                    } finally {
                        holding = false
                        ResonareState.heldBypass.value = null
                    }
                })
            }
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(RIcons.Headphones, null, tint = if (holding) Rc.bg else Rc.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            if (holding) "Ouvindo com o ajuste · solte para voltar" else "Segure para ouvir com o ajuste escolhido",
            style = MaterialTheme.typography.labelLarge,
            color = if (holding) Rc.bg else Rc.text,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

// ----------------------------------------------- linha dentro de cada efeito

/** "Combina mal com X · Resolver" no topo da janela de um efeito. */
@Composable
internal fun ComboRows(effect: Effect) {
    effect.comboPart()?.let { ComboRows(it) }
}

@Composable
internal fun ComboRows(part: ComboPart) {
    val view = rememberCombos()
    var resolving by remember { mutableStateOf<String?>(null) }
    DisposableEffect(part) { onDispose { ComboUi.resolved = null } }
    ComboUi.resolved?.takeIf { part in it.combo.parts }?.let { ResolvedRow(it) }
    if (!view.enabled) return
    view.visible.filter { part in it.parts }.forEach { c ->
        val color = c.severity.color
        val others = c.others(part)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(color.copy(alpha = 0.10f))
                .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(if (c.severity == ComboSeverity.ATTENTION) RIcons.Alert else RIcons.Combinations, null, tint = color, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (others.isEmpty()) c.title else "Combina mal com " + Combinations.andList(others.map { it.title }),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = color,
                )
                Text(c.hint(part), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            }
            if (c.fixes.isNotEmpty()) {
                Text(
                    "Resolver",
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { resolving = c.id }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = Rc.accent,
                )
            }
        }
    }
    resolving?.let { id -> CombinationsSheet(resolveId = id) { resolving = null } }
}

/** Ponto de cor no canto do ícone de um efeito citado num aviso. */
@Composable
internal fun ComboDot(color: Color) {
    Box(
        Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(Rc.bg)
            .padding(1.5.dp)
            .clip(CircleShape)
            .background(color),
    )
}
