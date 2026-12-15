package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.Assistant
import dev.aurelio.resonare.audio.AssistantGoal
import dev.aurelio.resonare.audio.AssistantGroup
import dev.aurelio.resonare.audio.AssistantPlan
import dev.aurelio.resonare.audio.AssistantStrength
import dev.aurelio.resonare.audio.ComboPart
import dev.aurelio.resonare.audio.Combinations
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.PlanStep
import dev.aurelio.resonare.settings.ContentMode
import dev.aurelio.resonare.settings.OutputKind
import dev.aurelio.resonare.settings.Presets
import kotlinx.coroutines.flow.update
import java.util.Locale

// Assistente guiado: objetivo → plano (o que vai ligar e desligar, e por quê)
// → aplicado (comparar, salvar como preset, desfazer). As receitas ficam em
// audio/Assistant.kt; tudo local, sem internet.

/** Botão "Assistente" no topo da aba Efeitos. */
@Composable
internal fun AssistantButton(onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = Rc.accentSoft) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(RIcons.Assistant, null, tint = Rc.accent, modifier = Modifier.size(18.dp))
            Text("Assistente", style = MaterialTheme.typography.labelLarge, color = Rc.accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

private enum class AssistantStep { GOAL, PLAN, DONE }

/** O objetivo que já combina com o perfil de conteúdo em uso (ou nenhum). */
private fun goalFor(mode: ContentMode): AssistantGoal? = when (mode) {
    ContentMode.VIDEO -> AssistantGoal.MOVIE_NIGHT
    ContentMode.GAME -> AssistantGoal.COMPETITIVE
    ContentMode.VOICE -> AssistantGoal.PODCAST
    else -> null
}

private val FEMININE = setOf(ComboPart.EQ_SATURATION, ComboPart.SPECTRUM_EXTENSION, ComboPart.REVERB, ComboPart.STEREO_IMAGE, ComboPart.SPEAKER)

private fun offWord(p: ComboPart) = if (p in FEMININE) "desligada" else "desligado"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantSheet(onDismiss: () -> Unit) {
    val output by ResonareState.currentOutput.collectAsState()
    val mode by ResonareState.contentMode.collectAsState()
    var step by remember { mutableStateOf(AssistantStep.GOAL) }
    var goal by remember { mutableStateOf(goalFor(mode)) }
    var speaker by remember { mutableStateOf(output?.kind == OutputKind.SPEAKER) }
    var strength by remember { mutableStateOf(AssistantStrength.MEDIUM) }
    var plan by remember { mutableStateOf<AssistantPlan?>(null) }
    var skip by remember { mutableStateOf(emptySet<Int>()) }
    /** Os ajustes de antes de aplicar (para comparar e desfazer). */
    var before by remember { mutableStateOf<EqSettings?>(null) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    DisposableEffect(Unit) { onDispose { ResonareState.heldBypass.value = null } }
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
            when (step) {
                AssistantStep.GOAL -> GoalContent(
                    goal = goal,
                    speaker = speaker,
                    strength = strength,
                    outputName = output?.takeIf { it.kind != OutputKind.SPEAKER }?.name,
                    onGoal = { goal = it },
                    onSpeaker = { speaker = it },
                    onStrength = { strength = it },
                ) {
                    val g = goal ?: return@GoalContent
                    plan = Assistant.plan(g, strength, speaker, ResonareState.eq.value)
                    skip = emptySet()
                    step = AssistantStep.PLAN
                }
                AssistantStep.PLAN -> plan?.let { p ->
                    PlanContent(
                        plan = p,
                        mode = mode,
                        skip = skip,
                        onToggle = { i, on -> skip = if (on) skip - i else skip + i },
                        onBack = { step = AssistantStep.GOAL },
                    ) {
                        val prev = ResonareState.eq.value
                        // O plano foi montado com os ajustes de quando tocou em "Montar"; aplica sobre os de agora.
                        ResonareState.eq.value = Assistant.apply(p, prev, skip).copy(enabled = prev.enabled)
                        before = prev
                        step = AssistantStep.DONE
                    }
                }
                AssistantStep.DONE -> plan?.let { p ->
                    DoneContent(
                        plan = p,
                        mode = mode,
                        skip = skip,
                        before = before,
                        onUndo = {
                            before?.let { b -> ResonareState.eq.value = b.copy(enabled = ResonareState.eq.value.enabled) }
                            before = null
                            plan = Assistant.plan(p.goal, p.strength, p.onSpeaker, ResonareState.eq.value)
                            step = AssistantStep.PLAN
                        },
                        onClose = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantHeader(title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBox(RIcons.Assistant, on = true, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                InfoButton(Infos.ASSISTANT)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalContent(
    goal: AssistantGoal?,
    speaker: Boolean,
    strength: AssistantStrength,
    outputName: String?,
    onGoal: (AssistantGoal) -> Unit,
    onSpeaker: (Boolean) -> Unit,
    onStrength: (AssistantStrength) -> Unit,
    onBuild: () -> Unit,
) {
    AssistantHeader("Assistente", "Monta os efeitos para um objetivo")
    Text("O que você quer ouvir?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    AssistantGroup.entries.forEach { g ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(g.label, Modifier.padding(top = 0.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistantGoal.entries.filter { it.group == g }.forEach { x -> ChipButton(x.label, x == goal) { onGoal(x) } }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Onde vai ouvir")
        ChoiceRow(listOf(outputName?.let { "Fone · $it" } ?: "Fone", "Alto-falante"), if (speaker) 1 else 0) { onSpeaker(it == 1) }
        SectionLabel("Quanto")
        ChoiceRow(AssistantStrength.entries.map { it.label }, strength.ordinal) { onStrength(AssistantStrength.entries[it]) }
    }
    PrimaryButton(if (goal == null) "Escolha um objetivo" else "Montar os efeitos", Modifier.fillMaxWidth(), enabled = goal != null, onClick = onBuild)
    Text(
        "Nada é aplicado ainda: no próximo passo você vê o que ele vai ligar e desligar.",
        style = MaterialTheme.typography.bodySmall,
        color = Rc.muted,
    )
}

private fun planSubtitle(p: AssistantPlan, mode: ContentMode) =
    (if (p.onSpeaker) "Alto-falante" else "Fone") + " · " + p.strength.label.lowercase(Locale.ROOT) + " · no perfil ${mode.short}"

@Composable
private fun PlanContent(
    plan: AssistantPlan,
    mode: ContentMode,
    skip: Set<Int>,
    onToggle: (Int, Boolean) -> Unit,
    onBack: () -> Unit,
    onApply: () -> Unit,
) {
    val status by ResonareState.capture.collectAsState()
    AssistantHeader(plan.goal.label, planSubtitle(plan, mode))
    // Confere de novo com os passos que a pessoa deixou ligados.
    val after = remember(plan, skip) { Assistant.apply(plan, ResonareState.eq.value, skip) }
    val left = remember(after, plan) { Combinations.check(after, dev.aurelio.resonare.audio.ComboContext(capture = true, onSpeaker = plan.onSpeaker)) }
    val ok = left.isEmpty()
    val color = if (ok) Rc.cyan else Rc.warn
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (ok) RIcons.Check else RIcons.Alert, null, tint = color, modifier = Modifier.size(18.dp))
        Text(
            if (ok) "Combinações conferidas: nada brigando"
            else "Combinações conferidas: " + left.joinToString(" · ") { it.title.replaceFirstChar { c -> c.lowercase() } } +
                " (veja em Combinações depois de aplicar)",
            style = MaterialTheme.typography.bodySmall,
            color = color,
            fontWeight = FontWeight.Medium,
        )
    }
    plan.note?.let { Note(it) }
    val captureOnly = plan.captureOnly
    if (status !is CaptureStatus.Running && captureOnly.isNotEmpty()) {
        val rest = plan.turnOn.map { it.part }.filter { !it.captureOnly }.distinct()
        val names = Combinations.andList(captureOnly.map { it.title })
        Text(
            "$names só ${if (captureOnly.size == 1) "toca" else "tocam"} no modo captura." +
                if (rest.isEmpty()) " No Spotify (modo sessão) nada disso toca." else " No Spotify (modo sessão) fica só " + Combinations.andList(rest.map { it.title.lowercase(Locale.ROOT) }) + ".",
            style = MaterialTheme.typography.bodySmall,
            color = Rc.warn,
        )
    }
    val indexed = plan.steps.withIndex().toList()
    val on = indexed.filter { it.value.on }
    val off = indexed.filter { !it.value.on }
    if (on.isNotEmpty()) {
        SectionLabel("Vai ligar e ajustar")
        on.forEach { (i, s) -> PlanRow(s, i !in skip) { onToggle(i, it) } }
    }
    if (off.isNotEmpty()) {
        SectionLabel("Vai desligar")
        off.forEach { (i, s) -> PlanRow(s, i !in skip) { onToggle(i, it) } }
    }
    Text(
        "Não mexo no EQ, na correção do fone (AutoEQ) nem no perfil auditivo. Desligue a chave de um item para deixá-lo como está.",
        style = MaterialTheme.typography.bodySmall,
        color = Rc.muted,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton("Voltar", onClick = onBack)
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(160.dp)) {
            PrimaryButton("Aplicar", Modifier.fillMaxWidth(), enabled = skip.size < plan.steps.size, onClick = onApply)
        }
    }
}

@Composable
private fun PlanRow(s: PlanStep, checked: Boolean, onChange: (Boolean) -> Unit) {
    val lit = s.on && checked
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Rc.surface2)
            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBox(s.part.icon, on = lit)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    s.part.title,
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (s.on) Rc.text else Rc.muted,
                )
                s.detail?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Rc.accent, maxLines = 1) }
            }
            Text(s.why, style = MaterialTheme.typography.bodySmall, color = Rc.muted, lineHeight = 17.sp)
        }
        // Ligar: chave ligada = vai ligar. Desligar: chave ligada = vai desligar (mostrada apagada como no desenho).
        Switch(checked = if (s.on) checked else !checked, onCheckedChange = { v -> onChange(if (s.on) v else !v) })
    }
}

@Composable
private fun DoneContent(
    plan: AssistantPlan,
    mode: ContentMode,
    skip: Set<Int>,
    before: EqSettings?,
    onUndo: () -> Unit,
    onClose: () -> Unit,
) {
    val presets by ResonareState.presets.collectAsState()
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    val applied = plan.steps.withIndex().filter { it.index !in skip }.map { it.value }
    val nOn = applied.count { it.on }
    val nOff = applied.size - nOn
    AssistantHeader("Assistente", "${plan.goal.label} · aplicado no perfil ${mode.short}")
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Rc.cyan.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(RIcons.Check, null, tint = Rc.cyan, modifier = Modifier.size(34.dp))
        }
    }
    Text(
        "Pronto: ${plan.goal.label}",
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
    val counts = buildList {
        if (nOn > 0) add(if (nOn == 1) "1 efeito ligado" else "$nOn efeitos ligados")
        if (nOff > 0) add(if (nOff == 1) "1 desligado" else "$nOff desligados")
    }.joinToString(" e ")
    Text(
        "$counts. Para ajustar fino, toque no efeito na aba Efeitos.",
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodySmall,
        color = Rc.muted,
        textAlign = TextAlign.Center,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        applied.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (s.on) Rc.accent else Rc.muted))
                Text(s.part.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    if (s.on) (s.detail ?: "ligado") else offWord(s.part),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (s.on) Rc.accent else Rc.muted,
                    maxLines = 1,
                )
            }
        }
    }
    before?.let { HoldBefore(it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftButton(saved?.let { "Salvo: $it" } ?: "Salvar como preset", Modifier.weight(1f), enabled = saved == null) { saving = true }
        GhostButton("Desfazer", onClick = onUndo)
    }
    PrimaryButton("Fechar", Modifier.fillMaxWidth(), onClick = onClose)
    if (saving) {
        NameDialog(
            title = "Salvar como preset",
            initial = plan.goal.label.takeIf { Presets.checkName(presets, it) == Presets.NameCheck.Ok } ?: Presets.suggestName(presets, plan.goal.label),
            confirm = "Salvar",
            check = { Presets.checkName(presets, it) },
            allowTaken = true,
            onDismiss = { saving = false },
            onConfirm = { name ->
                ResonareState.presets.update { Presets.save(it, name, ResonareState.eq.value) }
                saved = Presets.cleanName(name)
                saving = false
            },
        )
    }
}

/** "Segure para ouvir como estava antes". */
@Composable
private fun HoldBefore(before: EqSettings) {
    var holding by remember { mutableStateOf(false) }
    DisposableEffect(before) { onDispose { if (holding) ResonareState.heldBypass.value = null } }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (holding) Rc.accent else Rc.surface)
            .border(1.dp, Rc.outline, RoundedCornerShape(16.dp))
            .pointerInput(before) {
                detectTapGestures(onPress = {
                    holding = true
                    ResonareState.heldBypass.value = { e -> before.copy(enabled = e.enabled) }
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
            if (holding) "Ouvindo como estava · solte para voltar" else "Segure para ouvir como estava antes",
            style = MaterialTheme.typography.labelLarge,
            color = if (holding) Rc.bg else Rc.text,
            fontWeight = FontWeight.SemiBold,
        )
    }
    Spacer(Modifier.height(0.dp))
}
