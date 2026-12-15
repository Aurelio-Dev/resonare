package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// ------------------------------------------------------------ informação

internal enum class Support { YES, PARTIAL, NO }

/** Uma linha de "Onde funciona" na janela de informação. */
internal data class Where(val support: Support, val mode: String, val detail: String)

/**
 * Texto informativo de uma função: sai da tela e aparece numa janela
 * (bottom sheet) ao tocar no ⓘ ou segurar a opção.
 */
internal data class InfoContent(
    val title: String,
    val body: String,
    val icon: ImageVector? = null,
    val kicker: String = "O QUE FAZ",
    val subtitle: String? = null,
    val points: List<Pair<String, String>> = emptyList(),
    val where: List<Where> = emptyList(),
    val tip: String? = null,
    val box: InfoBox? = null,
)

/**
 * Quadro extra da janela de informação: [items] em chips ligados por "›"
 * ([chain], ex.: a ordem da cadeia) ou em lista com marcadores.
 */
internal data class InfoBox(val title: String, val items: List<String>, val chain: Boolean = false, val note: String? = null)

/** Ícone ⓘ que abre a janela de informação. */
@Composable
internal fun InfoButton(info: InfoContent, size: Dp = 18.dp, tint: Color = Rc.muted) {
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(size + 14.dp)
            .clip(CircleShape)
            .combinedClickable(onClick = { open = true }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(RIcons.Info, contentDescription = "Sobre ${info.title}", tint = tint, modifier = Modifier.size(size))
    }
    if (open) InfoSheet(info) { open = false }
}

/**
 * Altura padrão das janelas (bottom sheets): fração da altura disponível. Assim nenhuma
 * janela sobe até a barra de status e sempre sobra uma faixa da tela de trás à mostra.
 */
internal const val SHEET_HEIGHT = 0.88f

/** Limita a janela a [SHEET_HEIGHT]; o conteúdo menor fica do tamanho dele, o maior rola. */
internal fun Modifier.sheetMaxHeight(): Modifier = layout { measurable, constraints ->
    val cap = if (constraints.hasBoundedHeight) (constraints.maxHeight * SHEET_HEIGHT).toInt() else constraints.maxHeight
    val placeable = measurable.measure(constraints.copy(minHeight = minOf(constraints.minHeight, cap), maxHeight = cap))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InfoSheet(info: InfoContent, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .sheetMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBox(info.icon ?: RIcons.Info, on = true, size = 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(info.kicker, style = MaterialTheme.typography.labelSmall, color = Rc.muted, fontWeight = FontWeight.SemiBold)
                    Text(info.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    info.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Rc.cyan) }
                }
            }
            if (info.body.isNotEmpty()) Text(info.body, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
            info.points.forEach { (t, d) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Mark(Support.YES)
                    Column(Modifier.weight(1f)) {
                        Text(t, style = MaterialTheme.typography.titleSmall)
                        Text(d, style = MaterialTheme.typography.bodySmall, color = Rc.muted, lineHeight = 18.sp)
                    }
                }
            }
            if (info.where.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Rc.surface2)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Onde funciona", style = MaterialTheme.typography.labelLarge, color = Rc.muted)
                    info.where.forEach { w ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Mark(w.support)
                            Column(Modifier.weight(1f)) {
                                Text(w.mode, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(w.detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                            }
                        }
                    }
                }
            }
            info.box?.let { InfoBoxView(it) }
            info.tip?.let {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Dica", style = MaterialTheme.typography.labelLarge, color = Rc.accent)
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Rc.muted, lineHeight = 18.sp)
                }
            }
            PrimaryButton("Entendi", Modifier.fillMaxWidth()) {
                scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoBoxView(b: InfoBox) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(b.title, style = MaterialTheme.typography.titleSmall)
        if (b.chain) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                b.items.forEachIndexed { i, s ->
                    Text(
                        s,
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Rc.accentSoft)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (i < b.items.lastIndex) Text("›", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                }
            }
        } else {
            b.items.forEach { s ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("•", color = Rc.accent, style = MaterialTheme.typography.bodySmall)
                    Text(s, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
                }
            }
        }
        b.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Rc.muted, lineHeight = 18.sp) }
    }
}

@Composable
private fun Mark(s: Support) {
    val (txt, color) = when (s) {
        Support.YES -> "✓" to Rc.cyan
        Support.PARTIAL -> "≈" to Rc.accent
        Support.NO -> "✕" to Rc.warn
    }
    Box(Modifier.size(22.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text(txt, color = Rc.bg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

// --------------------------------------------------------------- blocos

/** Cartão arredondado do tema. */
@Composable
internal fun RCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    spacing: Dp = 12.dp,
    color: Color = Rc.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(color)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/** Título com ⓘ opcional ao lado. */
@Composable
internal fun TitleInfo(title: String, info: InfoContent?, modifier: Modifier = Modifier, big: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = if (big) FontWeight.Bold else FontWeight.SemiBold,
        )
        if (info != null) InfoButton(info, size = if (big) 18.dp else 16.dp)
    }
}

/** Cartão com título (e ⓘ). */
@Composable
internal fun Section(
    title: String,
    info: InfoContent? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    RCard(spacing = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TitleInfo(title, info, Modifier.weight(1f))
            trailing?.invoke()
        }
        content()
    }
}

/** Cabeçalho de tela: título grande + ⓘ + algo à direita. */
@Composable
internal fun ScreenHeader(title: String, info: InfoContent? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TitleInfo(title, info, Modifier.weight(1f), big = true)
        trailing?.invoke()
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(Locale.ROOT),
        modifier.padding(top = 8.dp, start = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = Rc.muted,
    )
}

@Composable
internal fun IconBox(icon: ImageVector, on: Boolean, size: Dp = 40.dp, color: Color = Rc.accent) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(if (on) Rc.accentSoft else Rc.surface2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (on) color else Rc.muted, modifier = Modifier.size(size * 0.55f))
    }
}

/** Selo pequeno (ex.: "captura", "pendente", "✓ ok"). */
@Composable
internal fun StatusBadge(text: String, color: Color) {
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(Rc.surface2)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        // Nunca quebra a linha: sem isso, se faltar largura, o selo vira uma coluna de letras.
        maxLines = 1,
        softWrap = false,
    )
}

/** Caixa de aviso/dica discreta. */
@Composable
internal fun Note(text: String, color: Color = Rc.muted, icon: ImageVector = RIcons.Info) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Rc.surface2)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color, lineHeight = 17.sp)
    }
}

/**
 * Linha de efeito: ícone, nome, resumo e chave. Tocar abre os ajustes (a janela
 * tem o ⓘ); segurar abre a informação direto. [on] nulo = sem chave (mostra a seta).
 */
@Composable
internal fun EffectRow(
    title: String,
    summary: String,
    icon: ImageVector,
    on: Boolean?,
    info: InfoContent,
    captureOnly: Boolean = false,
    onToggle: (Boolean) -> Unit = {},
    /** Ponto de cor no ícone (efeito citado num aviso de combinação). */
    dot: Color? = null,
    onClick: () -> Unit,
) {
    var infoOpen by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Rc.surface)
            .combinedClickable(onClick = onClick, onLongClick = { infoOpen = true })
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box {
            IconBox(icon, on = on != false)
            if (dot != null) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp)) { ComboDot(dot) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            // O selo "captura" fica na linha do resumo: ao lado do título ele não cabe em
            // títulos longos ("Nivelador de volume") e a linha ficava bem mais alta que as outras.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (captureOnly) StatusBadge("captura", Rc.warn)
                Text(
                    summary,
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Sem ⓘ aqui: a janela do efeito já tem o seu, e o resumo ganha a largura.
        if (on != null) Switch(checked = on, onCheckedChange = onToggle)
        else Icon(RIcons.Chevron, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
    }
    if (infoOpen) InfoSheet(info) { infoOpen = false }
}

/** Grupo de itens de ajuste num cartão, com rótulo em cima. */
@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionLabel(title)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Rc.surface),
        content = content,
    )
}

@Composable
internal fun SettingsItem(
    title: String,
    detail: String? = null,
    value: String? = null,
    valueColor: Color = Rc.muted,
    titleColor: Color = Rc.text,
    checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {},
    divider: Boolean = true,
    chevron: Boolean = checked == null,
    info: InfoContent? = null,
    onClick: (() -> Unit)? = null,
) {
    var infoOpen by remember { mutableStateOf(false) }
    val click = onClick ?: checked?.let { { onCheckedChange(!it) } }
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (click != null || info != null) {
                    Modifier.combinedClickable(
                        enabled = true,
                        onClick = { click?.invoke() ?: run { infoOpen = true } },
                        onLongClick = info?.let { { infoOpen = true } },
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = titleColor)
                if (info != null) InfoButton(info, size = 15.dp)
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Rc.muted) }
        }
        value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = valueColor) }
        if (checked != null) Switch(checked = checked, onCheckedChange = onCheckedChange)
        if (chevron && onClick != null) Icon(RIcons.Chevron, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
    }
    if (divider) HorizontalDivider(color = Rc.outline, modifier = Modifier.padding(horizontal = 16.dp))
    if (infoOpen && info != null) InfoSheet(info) { infoOpen = false }
}

/** Quadro "É seguro?" em destaque: toque abre o texto completo numa janela. */
@Composable
internal fun SafetyCard(title: String, subtitle: String, info: InfoContent) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Rc.accentSoft)
            .combinedClickable(onClick = { open = true })
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(RIcons.Shield, null, tint = Rc.accent, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
        Icon(RIcons.Chevron, null, tint = Rc.accent, modifier = Modifier.size(20.dp))
    }
    if (open) InfoSheet(info) { open = false }
}

// --------------------------------------------------------------- botões

@Composable
internal fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    RButton(text, modifier, if (enabled) Rc.accent else Rc.surface2, if (enabled) Rc.bg else Rc.muted, enabled, onClick)

@Composable
internal fun SoftButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    RButton(text, modifier, Rc.accentSoft, if (enabled) Rc.accent else Rc.muted, enabled, onClick)

@Composable
internal fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color = Rc.muted, onClick: () -> Unit) =
    RButton(text, modifier, Color.Transparent, color, true, onClick)

@Composable
internal fun SmallButton(text: String, soft: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (soft) Rc.accentSoft else Rc.surface2,
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (!enabled) Rc.muted else if (soft) Rc.accent else Rc.text,
        )
    }
}

@Composable
private fun RButton(text: String, modifier: Modifier, bg: Color, fg: Color, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(18.dp), color = bg, modifier = modifier) {
        Text(
            text,
            Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            textAlign = TextAlign.Center,
        )
    }
}

/** Botão quadrado só com ícone. */
@Composable
internal fun IconSquare(icon: ImageVector, description: String, size: Dp = 52.dp, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = Rc.surface, modifier = Modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, description, tint = Rc.text, modifier = Modifier.size(22.dp)) }
    }
}

@Composable
internal fun ChipButton(label: String, selected: Boolean, modifier: Modifier = Modifier, dot: Color? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = if (selected) Rc.accent else Rc.surface2, modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Rc.bg else Rc.text,
                textAlign = TextAlign.Center,
            )
            // Ponto de cor (ex.: banda do EQ com saturação).
            if (dot != null) Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        }
    }
}

/** Opções em chips (uma escolhida, ou nenhuma com selected = -1). Quebra a linha se não couber. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label -> ChipButton(label, i == selected) { onSelect(i) } }
    }
}

/** Controle segmentado (ex.: Gráfico | Paramétrico). */
@Composable
internal fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Rc.surface)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Surface(
                onClick = { onSelect(i) },
                shape = RoundedCornerShape(10.dp),
                color = if (sel) Rc.surface2 else Color.Transparent,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    label,
                    Modifier.padding(vertical = 9.dp, horizontal = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (sel) Rc.text else Rc.muted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ------------------------------------------------------------ controles

@Composable
internal fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun DbSlider(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) =
    ValueSlider(label, value, min, max, step = 0.5f, format = { fmtDb(it) }, onChange)

@Composable
internal fun ValueSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(84.dp), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        RSlider(
            value = value,
            onValueChange = { onChange((Math.round(it / step) * step).coerceIn(min, max)) },
            valueRange = min..max,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(format(value), modifier = Modifier.width(66.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
    }
}

/** Barra de medidor (redução, ganho) com rótulo e valor. */
@Composable
internal fun MeterRow(label: String, fraction: Float, value: String, color: Color = Rc.cyan) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        if (Rc.retro) LedMeter(fraction, Modifier.weight(1f)) else Box(
            Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Rc.surface2),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color),
            )
        }
        Text(value, Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
    }
}

/** Lê um medidor escrito pelo thread de áudio, 10 vezes por segundo. */
@Composable
internal fun rememberMeter(read: () -> Float): Float {
    var value by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            value = read()
            delay(100)
        }
    }
    return value
}

@Composable
internal fun RowScope.Grow() = Spacer(Modifier.weight(1f))

// -------------------------------------------------------------- números

/** "+6 dB", "-1,5 dB" (sem ",0"). */
internal fun fmtDb(v: Float): String {
    val r = Math.round(v * 10) / 10f
    if (r == 0f) return "0 dB"
    val whole = r == Math.round(r).toFloat()
    val s = if (whole) String.format(Locale.ROOT, "%+d", Math.round(r)) else String.format(Locale.ROOT, "%+.1f", r).replace('.', ',')
    return "$s dB"
}

internal fun fmtHz(f: Float): String =
    if (f >= 1000) String.format(Locale.ROOT, "%.1f kHz", f / 1000).replace('.', ',').replace(",0 kHz", " kHz")
    else "${Math.round(f)} Hz"
