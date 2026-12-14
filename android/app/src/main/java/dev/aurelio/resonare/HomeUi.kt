package dev.aurelio.resonare

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.Needle
import dev.aurelio.resonare.audio.PeakHold
import dev.aurelio.resonare.audio.SpectrumFeed
import dev.aurelio.resonare.audio.VisualMath
import dev.aurelio.resonare.settings.CaptureAppsMode
import dev.aurelio.resonare.settings.AnalyzerOpens
import dev.aurelio.resonare.settings.AnalyzerShow
import dev.aurelio.resonare.settings.CardEdge
import dev.aurelio.resonare.settings.CardSize
import dev.aurelio.resonare.settings.CurveStyle
import dev.aurelio.resonare.settings.HomeCard
import dev.aurelio.resonare.settings.HomeLayout
import dev.aurelio.resonare.settings.HomeVisual
import dev.aurelio.resonare.settings.LiveBadge
import dev.aurelio.resonare.settings.PresetBackdrop
import kotlinx.coroutines.flow.update
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Início personalizável (app 0.24): segurar um cartão abre o modo de edição,
 * no jeito do painel da One UI. Todos os cartões se movem pela alça ⠿ (ou
 * segurando e arrastando); o Analisador e o cartão do preset mudam de tamanho
 * pelas bordas (acesa = aumenta, apagada = só diminui) e, tocando neles,
 * escolhe-se o que mostram. Tudo fica salvo em ResonareState.home.
 */

/** Amostras da mini onda (~40 ms a 48 kHz; ela mostra 20 ms). */
private const val MINI_WAVE_FRAMES = 2048

/** Altura dos cartões de meia largura (os dois da linha ficam iguais). */
private val HALF_HEIGHT = 184.dp

/** Área do desenho do Analisador "Grande" e curva do preset "Alto". */
private val LARGE_VISUAL = 120.dp
private val TALL_CURVE = 170.dp

/** Escala das barras do cartão (a mesma do visualizador). */
private const val BARS_TOP_DB = -10f
private const val BARS_BOTTOM_DB = -80f

/** Cartão sendo arrastado no modo de edição. */
private class HomeDrag {
    var card by mutableStateOf<HomeCard?>(null)

    /** Canto de cima, à esquerda, de onde o cartão arrastado está desenhado (na tela). */
    var pos by mutableStateOf(Offset.Zero)

    /** Onde cada cartão está no layout (sem o deslocamento do arraste). */
    val bounds = mutableStateMapOf<HomeCard, Rect>()
}

@Composable
internal fun HomeTab(
    editing: Boolean,
    visit: Int,
    onEdit: () -> Unit,
    onGo: (Tab) -> Unit,
    onOpenEffect: (Effect) -> Unit,
    onOpenAnalyzer: () -> Unit,
) {
    val eq by ResonareState.eq.collectAsState()
    val layout by ResonareState.home.collectAsState()
    val running = captureRunning()
    // O feed só roda se algum cartão desenha o som (e no modo captura).
    val needsFeed = layout.analyzerVisual != HomeVisual.NAME || layout.presetSpectrum
    val spectrum = rememberSpectrum(enabled = running && needsFeed)
    rememberWaveRequest(MINI_WAVE_FRAMES, after = layout.analyzerAfter, enabled = running && layout.analyzerVisual == HomeVisual.WAVE)
    val frame: () -> SpectrumFeed.Frame? = { spectrum.value }
    // Cascata 3D e espectrograma precisam dos últimos espectros (um histórico por cartão).
    val feed = rememberHistoryFeed(running && layout.analyzerVisual.history, layout.analyzerAfter)
    val presetFeed = rememberHistoryFeed(
        running && layout.presetSpectrum && layout.presetBackdrop.visual.history,
        layout.presetShow != AnalyzerShow.BEFORE,
    )
    val drag = remember { HomeDrag() }
    val haptic = LocalHapticFeedback.current
    var customizing by remember { mutableStateOf<HomeCard?>(null) }
    LaunchedEffect(editing) {
        if (!editing) {
            drag.card = null
            customizing = null
        }
    }

    val enterEdit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onEdit()
    }

    fun startDrag(card: HomeCard) {
        val b = drag.bounds[card] ?: return
        drag.pos = b.topLeft
        drag.card = card
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun moveDrag(card: HomeCard, delta: Offset) {
        if (drag.card != card) return
        drag.pos += delta
        val b = drag.bounds[card] ?: return
        val c = drag.pos + Offset(b.width / 2, b.height / 2)
        // Troca de lugar só depois de passar do meio do outro cartão (sem ficar
        // indo e voltando quando os dois têm alturas diferentes).
        val target = drag.bounds.entries.firstOrNull { (k, r) ->
            k != card && r.contains(c) && when {
                r.top > b.top + 1f -> c.y > r.center.y
                r.top < b.top - 1f -> c.y < r.center.y
                r.left > b.left -> c.x > r.center.x
                else -> c.x < r.center.x
            }
        }?.key ?: return
        val now = ResonareState.home.value
        val moved = now.move(card, target)
        if (moved !== now) {
            ResonareState.home.value = moved
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun resize(card: HomeCard, edge: CardEdge, grow: Boolean) {
        val now = ResonareState.home.value
        val next = now.drag(card, edge, grow)
        if (next !== now) {
            ResonareState.home.value = next
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    HomeHeader(editing, onGo)
    if (editing) {
        Text(
            "Arraste pela alça ⠿ para mover. Puxe a borda acesa para aumentar; a apagada só diminui. Toque no Analisador ou no Preset para escolher o que mostram.",
            style = MaterialTheme.typography.bodySmall,
            color = Rc.muted,
        )
    }

    layout.rows().forEach { row ->
        key(row.first(), row.size) {
            val lifted = drag.card != null && drag.card in row
            @Composable
            fun slot(card: HomeCard, modifier: Modifier) = CardSlot(
                card = card,
                layout = layout,
                editing = editing,
                drag = drag,
                modifier = modifier,
                onLongPress = enterEdit,
                onTap = { if (card.customizable) customizing = card },
                onDragStart = { startDrag(card) },
                onDrag = { moveDrag(card, it) },
                onDragEnd = { drag.card = null },
                onResize = { edge, grow -> resize(card, edge, grow) },
            ) {
                when (card) {
                    HomeCard.MASTER -> MasterCard(eq)
                    HomeCard.ANALYZER -> AnalyzerCard(layout, running, frame, feed, editing) {
                        when (layout.analyzerOpens) {
                            AnalyzerOpens.MEASURE -> ResonareState.analyzer.update { it.withGroup(false) }
                            AnalyzerOpens.VISUAL -> ResonareState.analyzer.update { it.withGroup(true) }
                            AnalyzerOpens.LAST -> Unit
                        }
                        onOpenAnalyzer()
                    }
                    HomeCard.PRESET -> PresetCard(layout, eq, running, frame, presetFeed, editing, visit) { onGo(Tab.EQ) }
                    HomeCard.PROFILE -> Column(if (editing) Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 12.dp) else Modifier) {
                        ContentProfileChips()
                    }
                    HomeCard.EFFECTS -> EffectsBlock(eq, editing, onGo, onOpenEffect)
                }
            }
            when {
                row.size == 2 -> Row(Modifier.fillMaxWidth().zIndex(if (lifted) 1f else 0f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    slot(row[0], Modifier.weight(1f))
                    slot(row[1], Modifier.weight(1f))
                }
                layout.isHalf(row[0]) -> Row(Modifier.fillMaxWidth().zIndex(if (lifted) 1f else 0f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    slot(row[0], Modifier.weight(1f))
                    Spacer(Modifier.weight(1f))
                }
                else -> slot(row[0], Modifier.fillMaxWidth().zIndex(if (lifted) 1f else 0f))
            }
        }
    }

    customizing?.let { HomeCardSheet(it) { customizing = null } }
}

// ----------------------------------------------------------- cabeçalho

@Composable
private fun HomeHeader(editing: Boolean, onGo: (Tab) -> Unit) {
    val capture by ResonareState.capture.collectAsState()
    val attached by ResonareState.attachedSessions.collectAsState()
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (editing) "Editar Início" else "Resonare",
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        if (editing) return@Row
        val (label, color) = when {
            capture is CaptureStatus.Running -> "Captura ativa" to Rc.cyan
            capture is CaptureStatus.Starting -> "Iniciando…" to Rc.warn
            attached.isNotEmpty() -> "Modo sessão" to Rc.cyan
            else -> "Sem áudio processado" to Rc.muted
        }
        Surface(onClick = { onGo(Tab.SETTINGS) }, shape = RoundedCornerShape(14.dp), color = Rc.surface) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Barra de baixo no modo de edição (no lugar das abas). */
@Composable
internal fun HomeEditBar(onDone: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Surface(color = Rc.surface) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RestoreButton(Modifier.weight(1f)) { confirm = true }
            PrimaryButton("Pronto", Modifier.weight(1f), onClick = onDone)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Voltar o Início ao padrão?") },
            text = { Text("A ordem, os tamanhos e o que o Analisador e o cartão do preset mostram voltam ao de fábrica. O som não muda.") },
            confirmButton = {
                TextButton(onClick = {
                    ResonareState.home.value = HomeLayout()
                    confirm = false
                }) { Text("Restaurar") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun RestoreButton(modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = Rc.surface2, modifier = modifier) {
        Text(
            "Restaurar padrão",
            Modifier.padding(horizontal = 12.dp, vertical = 15.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Rc.text,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

// ------------------------------------------------------- moldura do cartão

/** Raio das bordas de cada cartão (o mesmo do desenho dele). */
private fun HomeCard.radius(): Dp = if (this == HomeCard.ANALYZER) 20.dp else 24.dp

/**
 * Um cartão do Início. Fora da edição: segurar abre o modo de edição. Na
 * edição: contorno, alça, bordas e gestos por cima do conteúdo (que deixa de
 * responder ao toque).
 */
@Composable
private fun CardSlot(
    card: HomeCard,
    layout: HomeLayout,
    editing: Boolean,
    drag: HomeDrag,
    modifier: Modifier,
    onLongPress: () -> Unit,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onResize: (CardEdge, Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val lifted = editing && drag.card == card
    val radius = card.radius()
    // Se o cartão sair da tela no meio do arraste (mudou de linha), o arraste acaba.
    DisposableEffect(card) { onDispose { if (drag.card == card) drag.card = null } }
    Box(
        modifier
            .onGloballyPositioned { c ->
                val r = c.boundsInRoot()
                if (drag.bounds[card] != r) drag.bounds[card] = r
            }
            // Lugar onde o cartão arrastado vai cair.
            .drawBehind {
                if (!lifted) return@drawBehind
                drawRoundRect(
                    Rc.accentSoft.copy(alpha = 0.35f),
                    cornerRadius = CornerRadius(radius.toPx()),
                )
                drawRoundRect(
                    Rc.accent,
                    topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                    size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                    cornerRadius = CornerRadius(radius.toPx()),
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
                )
            }
            .zIndex(if (lifted) 1f else 0f)
            .graphicsLayer {
                if (lifted) {
                    val b = drag.bounds[card]
                    if (b != null) {
                        translationX = drag.pos.x - b.left
                        translationY = drag.pos.y - b.top
                    }
                    scaleX = 1.02f
                    scaleY = 1.02f
                    rotationZ = -1.2f
                    shadowElevation = 18.dp.toPx()
                    shape = RoundedCornerShape(radius)
                }
            }
            .then(if (editing) Modifier else Modifier.longPressToEdit(onLongPress)),
    ) {
        content()
        if (editing) {
            EditOverlay(card, layout, radius, onTap, onDragStart, onDrag, onDragEnd, onResize, Modifier.matchParentSize())
        }
    }
}

/**
 * Segurar sem mexer abre o modo de edição, mesmo em cima de botões e chaves
 * (o toque curto continua indo para eles; arrastar continua rolando a tela).
 */
private fun Modifier.longPressToEdit(onLongPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var released = false
        val stillHolding = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id }
                if (c == null || !c.pressed) {
                    released = true
                    break
                }
                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
            false
        }
        // Passou o tempo com o dedo parado: é um "segurar".
        if (stillHolding == null && !released) {
            onLongPress()
            // O resto do gesto é do modo de edição (não aciona o que está embaixo).
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                ev.changes.forEach { it.consume() }
                if (ev.changes.none { it.pressed }) break
            }
        }
    }
}

@Composable
private fun EditOverlay(
    card: HomeCard,
    layout: HomeLayout,
    radius: Dp,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onResize: (CardEdge, Boolean) -> Unit,
    modifier: Modifier,
) {
    val tap by rememberUpdatedState(onTap)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val resizable = card.resizable
    Box(
        modifier
            .drawBehind {
                val sw = (if (resizable) 2.dp else 1.5.dp).toPx()
                drawRoundRect(
                    if (resizable) Rc.accent else Rc.outline,
                    topLeft = Offset(sw / 2, sw / 2),
                    size = Size(size.width - sw, size.height - sw),
                    cornerRadius = CornerRadius(radius.toPx() - sw / 2),
                    style = Stroke(
                        sw,
                        pathEffect = if (resizable) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                    ),
                )
            }
            .pointerInput(card) { detectTapGestures(onTap = { tap() }) }
            .pointerInput(card) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { start() },
                    onDragEnd = { end() },
                    onDragCancel = { end() },
                ) { change, amount ->
                    change.consume()
                    move(amount)
                }
            },
    ) {
        // Alça ⠿: arrasta na hora, sem precisar segurar.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .size(64.dp, 26.dp)
                .pointerInput(card) {
                    detectDragGestures(
                        onDragStart = { start() },
                        onDragEnd = { end() },
                        onDragCancel = { end() },
                    ) { change, amount ->
                        change.consume()
                        move(amount)
                    }
                }
                .drawBehind { drawGrip() },
        )
        layout.sizeOf(card)?.let { s ->
            Text(
                s.label,
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Rc.accentSoft)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Rc.accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
        layout.edges(card).forEach { (edge, grow) ->
            key(edge) {
                EdgeHandle(
                    edge = edge,
                    grow = grow,
                    modifier = if (edge == CardEdge.BOTTOM) Modifier.align(Alignment.BottomCenter).offset(y = 8.dp)
                    else Modifier.align(Alignment.CenterEnd).offset(x = 6.dp),
                ) { g -> onResize(edge, g) }
            }
        }
    }
}

/** Seis pontinhos da alça de mover. */
private fun DrawScope.drawGrip() {
    val r = 1.6.dp.toPx()
    val gap = 6.dp.toPx()
    val cx = size.width / 2
    val cy = 10.dp.toPx()
    for (i in -1..1) for (j in 0..1) {
        drawCircle(Rc.muted, r, Offset(cx + i * gap, cy - gap / 2 + j * gap))
    }
}

/**
 * Borda que dá para puxar. Acesa (com seta para fora) = aumenta; apagada = só
 * diminui. Puxar ~28 dp troca de tamanho; tocar também troca.
 */
@Composable
private fun EdgeHandle(edge: CardEdge, grow: Boolean, modifier: Modifier, onResize: (Boolean) -> Unit) {
    val bottom = edge == CardEdge.BOTTOM
    val threshold = with(LocalDensity.current) { 28.dp.toPx() }
    val cb by rememberUpdatedState(onResize)
    val growNow by rememberUpdatedState(grow)
    Box(
        modifier
            .size(if (bottom) 88.dp else 30.dp, if (bottom) 30.dp else 80.dp)
            .pointerInput(edge) { detectTapGestures { cb(growNow) } }
            .pointerInput(edge) {
                var acc = 0f
                detectDragGestures(onDragStart = { acc = 0f }) { change, amount ->
                    change.consume()
                    acc += if (bottom) amount.y else amount.x
                    if (acc > threshold) {
                        cb(true)
                        acc = 0f
                    } else if (acc < -threshold) {
                        cb(false)
                        acc = 0f
                    }
                }
            }
            .drawBehind {
                val color = if (grow) Rc.accent else Rc.muted
                // A barra fica em cima da borda do cartão.
                val edgeC = if (bottom) Offset(size.width / 2, size.height - 11.dp.toPx()) else Offset(size.width - 9.dp.toPx(), size.height / 2)
                val bar = if (bottom) Size(56.dp.toPx(), 6.dp.toPx()) else Size(6.dp.toPx(), 44.dp.toPx())
                if (grow) {
                    val glow = Size(bar.width + 10.dp.toPx(), bar.height + 10.dp.toPx())
                    drawRoundRect(color.copy(alpha = 0.22f), edgeC - Offset(glow.width / 2, glow.height / 2), glow, CornerRadius(8.dp.toPx()))
                }
                drawRoundRect(color, edgeC - Offset(bar.width / 2, bar.height / 2), bar, CornerRadius(3.dp.toPx()))
                if (grow) {
                    // Seta para o lado que aumenta, por dentro do cartão.
                    val s = 5.dp.toPx()
                    val p = Path()
                    if (bottom) {
                        val y = edgeC.y - 12.dp.toPx()
                        p.moveTo(edgeC.x - s, y - s / 2)
                        p.lineTo(edgeC.x, y + s / 2)
                        p.lineTo(edgeC.x + s, y - s / 2)
                    } else {
                        val x = edgeC.x - 12.dp.toPx()
                        p.moveTo(x - s / 2, edgeC.y - s)
                        p.lineTo(x + s / 2, edgeC.y)
                        p.lineTo(x - s / 2, edgeC.y + s)
                    }
                    drawPath(p, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            },
    )
}

// ------------------------------------------------------------- cartões

@Composable
private fun MasterCard(eq: EqSettings) {
    val output by ResonareState.currentOutput.collectAsState()
    val mode by ResonareState.contentMode.collectAsState()
    val auto by ResonareState.contentAuto.collectAsState()
    val playing by ResonareState.nowPlaying.collectAsState()
    val apps by ResonareState.captureApps.collectAsState()
    val captureOn = captureRunning()
    var choosingApps by remember { mutableStateOf(false) }
    RCard(padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            PowerButton(eq.enabled) { on ->
                ResonareState.eq.value = ResonareState.eq.value.copy(enabled = on)
                // Ligando: solta e anexa de novo os efeitos do modo sessão
                // (resolve quando o Android ou outro app tomou o controle).
                if (on) ResonareState.reconnectRequests.value++
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (eq.enabled) "Ligado" else "Desligado",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (eq.enabled) Rc.text else Rc.muted,
                    )
                    InfoButton(Infos.MASTER)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(outputIcon(output), null, tint = Rc.cyan, modifier = Modifier.size(16.dp))
                    Text(output?.name ?: "Saída desconhecida", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
                Text(
                    if (!eq.enabled) "Som original, sem efeitos"
                    else listOfNotNull(
                        "Correção AutoEQ".takeIf { eq.correction?.enabled == true },
                        "Perfil auditivo".takeIf { eq.hearing?.enabled == true },
                        contentSummary(mode, auto, playing),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
                // Atalho: quais apps a captura processa (só com a captura ligada).
                if (captureOn) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { choosingApps = true }
                            .padding(top = 4.dp, bottom = 2.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val text = "Captura: " + captureAppsSummary(apps).replaceFirstChar { it.lowercase() }
                            .let { if (apps.mode == CaptureAppsMode.ALL || apps.marked.isEmpty() && apps.mode == CaptureAppsMode.EXCEPT) "todos os apps" else it }
                        Text(
                            if (Rc.retro) text.uppercase() else text,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = Rc.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(RIcons.Chevron, null, tint = Rc.accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
    if (choosingApps) CaptureAppsSheet { choosingApps = false }
}

@Composable
private fun PowerButton(on: Boolean, onChange: (Boolean) -> Unit) {
    if (Rc.retro) {
        // Botão giratório cromado; ligado, o anel acende.
        Box(
            Modifier
                .size(84.dp)
                .then(if (on) Modifier.shadow(22.dp, CircleShape, ambientColor = Rc.accent, spotColor = Rc.accent) else Modifier)
                .clip(CircleShape)
                .background(Rc.knob)
                .border(3.dp, if (on) Rc.accent else Rc.outline, CircleShape)
                .clickable { onChange(!on) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(RIcons.Power, if (on) "Desligar" else "Ligar", tint = Rc.chromeText, modifier = Modifier.size(34.dp))
        }
        return
    }
    Box(
        Modifier
            .size(84.dp)
            .then(if (on) Modifier.shadow(20.dp, CircleShape, ambientColor = Rc.accent, spotColor = Rc.accent) else Modifier)
            .clip(CircleShape)
            .background(if (on) Rc.accent else Rc.surface2)
            .then(if (on) Modifier else Modifier.border(2.dp, Rc.outline, CircleShape))
            .clickable { onChange(!on) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(RIcons.Power, if (on) "Desligar" else "Ligar", tint = if (on) Rc.bg else Rc.muted, modifier = Modifier.size(34.dp))
    }
}

/** Atalho do analisador, com o som desenhado no estilo escolhido. */
@Composable
private fun AnalyzerCard(
    layout: HomeLayout,
    running: Boolean,
    frame: () -> SpectrumFeed.Frame?,
    feed: HistoryFeed,
    editing: Boolean,
    onOpen: () -> Unit,
) {
    val visual = layout.analyzerVisual
    val shape = RoundedCornerShape(HomeCard.ANALYZER.radius())
    val base = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(Rc.surface)
        .clickable(enabled = !editing, onClick = onOpen)
    val title = @Composable { Text("Analisador", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    when (layout.analyzerSize) {
        CardSize.STRIP -> Row(
            base.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                title()
                if (!running) {
                    Text("Precisa do modo captura", style = MaterialTheme.typography.bodySmall, color = Rc.muted, maxLines = 1)
                }
            }
            if (visual != HomeVisual.NAME) HomeVisualView(visual, layout.analyzerAfter, frame, feed, Modifier.width(140.dp).height(34.dp))
            if (!editing) Icon(RIcons.Chevron, "Abrir o analisador", tint = Rc.accent, modifier = Modifier.size(20.dp))
        }
        else -> {
            val half = layout.analyzerSize.half
            Column(
                base
                    .then(if (half) Modifier.height(HALF_HEIGHT) else Modifier)
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { title() }
                    if (!editing) Icon(RIcons.Chevron, "Abrir o analisador", tint = Rc.accent, modifier = Modifier.size(20.dp))
                }
                val area = if (half) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth().height(LARGE_VISUAL)
                Box(area, contentAlignment = Alignment.Center) {
                    when {
                        !running -> Text(
                            "Precisa do modo captura",
                            style = MaterialTheme.typography.bodySmall,
                            color = Rc.muted,
                            textAlign = TextAlign.Center,
                        )
                        visual == HomeVisual.NAME -> Text(
                            "Medir e ver o som",
                            style = MaterialTheme.typography.bodySmall,
                            color = Rc.muted,
                            textAlign = TextAlign.Center,
                        )
                        else -> HomeVisualView(visual, layout.analyzerAfter, frame, feed, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** Preset que está tocando, com a curva (e o espectro ao vivo atrás, se ligado). */
@Composable
private fun PresetCard(
    layout: HomeLayout,
    eq: EqSettings,
    running: Boolean,
    frame: () -> SpectrumFeed.Frame?,
    feed: HistoryFeed,
    editing: Boolean,
    visit: Int,
    onOpen: () -> Unit,
) {
    val presets by ResonareState.presets.collectAsState()
    val presetName = rememberPresetName(eq, presets)
    val showSpectrum = layout.presetSpectrum && running
    val half = layout.presetSize.half
    val bands = eq.userBands()

    // Cascata 3D ou espectrograma ficam desenhados atrás da curva.
    val backdrop = layout.presetBackdrop.takeIf { showSpectrum && it.visual.history }

    @Composable
    fun curve(height: Dp) {
        Box(Modifier.fillMaxWidth().height(height)) {
            when (backdrop) {
                PresetBackdrop.WATERFALL -> Waterfall(
                    feed.history, { feed.tick }, Modifier.fillMaxSize().graphicsLayer { alpha = 0.75f },
                    labels = false, bg = Rc.surface, maxLines = if (height > 100.dp) 24 else 14,
                )
                PresetBackdrop.SPECTROGRAM -> Spectrogram(
                    feed.history, { feed.tick }, Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).graphicsLayer { alpha = 0.7f },
                    labels = false,
                )
                else -> Unit
            }
            if (layout.curveStyle == CurveStyle.BLOCKS) EqBlocks(bands, height = height)
            else EqCurveView(
                bands = bands,
                markers = emptyList(),
                selected = -1,
                onSelect = {},
                height = height,
                grid = false,
                spectrum = if (showSpectrum && backdrop == null) frame else null,
                spectrumShow = layout.presetShow,
            )
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .then(if (half) Modifier.height(HALF_HEIGHT) else Modifier)
            .clip(RoundedCornerShape(HomeCard.PRESET.radius()))
            .background(Rc.surface)
            .clickable(enabled = !editing, onClick = onOpen)
            .padding(if (half) 14.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (half) 8.dp else 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PRESET", style = MaterialTheme.typography.labelSmall, color = Rc.muted, fontWeight = FontWeight.SemiBold)
                Text(
                    presetName ?: "Som atual",
                    style = displayStyle(MaterialTheme.typography.titleMedium),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showSpectrum && layout.liveBadge != LiveBadge.NEVER) LiveBadgeView(layout.liveBadge, visit)
            }
            if (!editing && !half) Icon(RIcons.Chevron, "Abrir o EQ", tint = Rc.accent, modifier = Modifier.size(20.dp))
        }
        if (half) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) { curve(maxHeight) }
        } else {
            curve(if (layout.presetSize == CardSize.TALL) TALL_CURVE else 72.dp)
        }
    }
}

/**
 * Aviso "● espectro ao vivo". No modo "Pisca e some": pulsa 3 vezes (~3 s) e
 * some devagar; volta toda vez que o Início aparece ([visit] muda, a aba é
 * aberta de novo ou o app volta para a frente). O espaço dele fica (a curva
 * não pula). No Retrô o ponto pisca como um display.
 */
@Composable
private fun LiveBadgeView(mode: LiveBadge, visit: Int) {
    val alpha = remember { Animatable(1f) }
    val pulse = remember { Animatable(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var started by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) started++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(mode, visit, started) {
        alpha.snapTo(1f)
        pulse.snapTo(0f)
        if (mode != LiveBadge.PULSE) return@LaunchedEffect
        repeat(PULSES) { pulse.snapTo(0f); pulse.animateTo(1f, tween(PULSE_MS, easing = LinearEasing)) }
        pulse.snapTo(0f)
        alpha.animateTo(0f, tween(FADE_MS))
    }
    val retro = Rc.retro
    Row(
        Modifier.graphicsLayer { this.alpha = alpha.value },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Canvas(Modifier.size(14.dp)) {
            val p = pulse.value
            val c = center
            val r = 3.dp.toPx()
            if (retro) {
                // Acende e apaga (metade do ciclo cada), com brilho.
                val on = p < 0.5f || mode == LiveBadge.ALWAYS
                if (on && p > 0f) drawCircle(Rc.cyan.copy(alpha = 0.3f), r * 2f, c)
                drawCircle(Rc.cyan.copy(alpha = if (on) 1f else 0.18f), r, c)
            } else {
                if (p > 0f) drawCircle(Rc.cyan.copy(alpha = 0.45f * (1f - p)), r + 4.dp.toPx() * p, c)
                drawCircle(Rc.cyan, r * (1f + 0.5f * sin(PI.toFloat() * p)), c)
            }
        }
        Text("espectro ao vivo", style = MaterialTheme.typography.labelSmall, color = Rc.cyan)
    }
}

private const val PULSES = 3
private const val PULSE_MS = 1000
private const val FADE_MS = 1000

/** Título "Efeitos" e os blocos rápidos. */
@Composable
private fun EffectsBlock(eq: EqSettings, editing: Boolean, onGo: (Tab) -> Unit, onOpenEffect: (Effect) -> Unit) {
    Column(
        if (editing) Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 12.dp) else Modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Efeitos", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { onGo(Tab.EFFECTS) }, enabled = !editing) { Text("Ver todos") }
        }
        HOME_TILES.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { e -> EffectTile(e, eq, Modifier.weight(1f)) { onOpenEffect(e) } }
            }
        }
    }
}

@Composable
private fun EffectTile(e: Effect, eq: EqSettings, modifier: Modifier, onClick: () -> Unit) {
    val on = e.isOn(eq)
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Rc.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(e.icon, null, tint = if (on) Rc.accent else Rc.muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { v -> ResonareState.eq.value = e.withOn(ResonareState.eq.value, v) })
        }
        Spacer(Modifier.height(6.dp))
        Text(e.short, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        Text(e.tileValue(eq, rememberActiveMine(e, eq)), style = MaterialTheme.typography.bodySmall, color = Rc.muted, maxLines = 1)
    }
}

// ------------------------------------------------- desenhos do Analisador

/** Últimos espectros de um cartão (cascata 3D e espectrograma). */
private class HistoryFeed {
    val history = SpectrumHistory()
    var tick by mutableIntStateOf(0)
}

/** Guarda os espectros que chegam enquanto [enabled] (som depois do Resonare se [after]). */
@Composable
private fun rememberHistoryFeed(enabled: Boolean, after: Boolean): HistoryFeed {
    val feed = remember { HistoryFeed() }
    LaunchedEffect(enabled, after) {
        feed.history.clear()
        feed.tick++
        if (!enabled) return@LaunchedEffect
        SpectrumFeed.frame.collect { f ->
            if (f == null) return@collect
            feed.history.push(if (after) f.after else f.before, f.serial)
            feed.tick++
        }
    }
    return feed
}

/** O som desenhado no cartão do Analisador, no estilo escolhido. */
@Composable
private fun HomeVisualView(
    visual: HomeVisual,
    after: Boolean,
    frame: () -> SpectrumFeed.Frame?,
    feed: HistoryFeed,
    modifier: Modifier,
) {
    when (visual) {
        HomeVisual.WAVE -> MiniWave(frame, modifier)
        HomeVisual.BARS -> HomeBars(frame, after, modifier)
        HomeVisual.SPECTRUM -> Canvas(modifier) {
            val f = frame() ?: return@Canvas
            drawSpectrum(f, if (after) AnalyzerShow.AFTER else AnalyzerShow.BEFORE, peaks = false, topDb = -10f, bottomDb = -90f, strong = true)
        }
        HomeVisual.WATERFALL -> Waterfall(feed.history, { feed.tick }, modifier, labels = false, bg = Rc.surface, maxLines = 14)
        HomeVisual.SPECTROGRAM -> Spectrogram(feed.history, { feed.tick }, modifier.clip(RoundedCornerShape(6.dp)), labels = false)
        HomeVisual.NEEDLES -> HomeNeedles(frame, after, modifier)
        HomeVisual.LEVEL -> HomeLevel(frame, after, modifier)
        HomeVisual.NAME -> Unit
    }
}

/** Tempo desde o último quadro desenhado (para a inércia de barras e ponteiros). */
private class FrameClock {
    var lastSerial = -1L
    private var lastNanos = 0L

    /** null = o quadro já foi usado. */
    fun step(f: SpectrumFeed.Frame): Float? {
        if (f.serial == lastSerial) return null
        lastSerial = f.serial
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0.033f else ((now - lastNanos) / 1e9f).coerceIn(0f, 0.2f)
        lastNanos = now
        return dt
    }
}

private class BarsMini(count: Int) {
    val values = FloatArray(count)
    val peaks = PeakHold(count)
    val clock = FrameClock()
}

private const val MINI_BARS = 24

@Composable
private fun HomeBars(frame: () -> SpectrumFeed.Frame?, after: Boolean, modifier: Modifier) {
    val state = remember { BarsMini(MINI_BARS) }
    Canvas(modifier) {
        val f = frame()
        if (f != null) state.clock.step(f)?.let { dt ->
            val src = if (after && f.hasAfter) f.after else if (!after && f.hasBefore) f.before else if (f.hasAfter) f.after else f.before
            VisualMath.bars(src, SpectrumFeed.MIN_HZ, SpectrumFeed.MAX_HZ, MINI_BARS, out = state.values)
            for (i in state.values.indices) state.values[i] = VisualMath.unit(state.values[i], BARS_BOTTOM_DB, BARS_TOP_DB)
            state.peaks.update(state.values, dt)
        }
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (MINI_BARS - 1)) / MINI_BARS
        val h = size.height
        for (i in 0 until MINI_BARS) {
            val x = i * (w + gap)
            val v = if (f == null) 0f else state.values[i]
            if (Rc.retro) {
                // Blocos de LED, como o resto do tema.
                val sg = 1.5.dp.toPx()
                val rows = ((h + sg) / (4.dp.toPx() + sg)).toInt().coerceAtLeast(4)
                val seg = (h - sg * (rows - 1)) / rows
                val lit = (v * rows).roundToInt()
                for (r in 0 until rows) {
                    val y = h - (r + 1) * (seg + sg) + sg
                    drawRect(if (r < lit) (if (r >= rows - 2) Rc.cyan else Rc.accent) else Rc.ghost, Offset(x, y), Size(w, seg))
                }
            } else {
                val bh = (v * h).coerceAtLeast(2.dp.toPx())
                drawRoundRect(Rc.accent.copy(alpha = 0.85f), Offset(x, h - bh), Size(w, bh), CornerRadius(1.5.dp.toPx()))
                if (f != null) {
                    val py = h - state.peaks.peaks[i] * h
                    drawRect(Rc.cyan, Offset(x, (py - 2.dp.toPx()).coerceAtLeast(0f)), Size(w, 2.dp.toPx()))
                }
            }
        }
    }
}

private class NeedlesMini {
    val left = Needle()
    val right = Needle()
    val clock = FrameClock()
}

/** Dois ponteiros de VU (E e D) pequenos. */
@Composable
private fun HomeNeedles(frame: () -> SpectrumFeed.Frame?, after: Boolean, modifier: Modifier) {
    val state = remember { NeedlesMini() }
    Canvas(modifier) {
        val f = frame()
        if (f != null) state.clock.step(f)?.let { dt ->
            state.left.update(VisualMath.needleFraction(if (after) f.rmsLeftDb else f.beforeRmsLeftDb, true), dt)
            state.right.update(VisualMath.needleFraction(if (after) f.rmsRightDb else f.beforeRmsRightDb, true), dt)
        }
        val gap = 10.dp.toPx()
        val dw = (size.width - gap) / 2
        listOf(state.left to WaveLeft, state.right to WaveRight).forEachIndexed { i, (n, color) ->
            val r = min(dw / 2f, size.height) - 3.dp.toPx()
            val pivot = Offset(i * (dw + gap) + dw / 2, size.height - 3.dp.toPx())
            val tl = Offset(pivot.x - r, pivot.y - r)
            val arc = Size(2 * r, 2 * r)
            val sw = 2.5.dp.toPx()
            drawArc(Rc.outline, START_DEG, SWEEP_DEG * 0.78f, false, tl, arc, style = Stroke(sw))
            drawArc(Rc.warn, START_DEG + SWEEP_DEG * 0.78f, SWEEP_DEG * 0.22f, false, tl, arc, style = Stroke(sw))
            val a = Math.toRadians((START_DEG + SWEEP_DEG * n.value.coerceIn(0f, 1f)).toDouble())
            val tip = Offset(pivot.x + (r * 0.92f * cos(a)).toFloat(), pivot.y + (r * 0.92f * sin(a)).toFloat())
            drawLine(color, pivot, tip, 2.dp.toPx(), StrokeCap.Round)
            drawCircle(color, 3.dp.toPx(), pivot)
        }
    }
}

private const val START_DEG = 205f
private const val SWEEP_DEG = 130f

private class LevelMini {
    val left = Needle(tauSeconds = 0.08f, holdSeconds = 1.2f)
    val right = Needle(tauSeconds = 0.08f, holdSeconds = 1.2f)
    val clock = FrameClock()
}

/** Nível E/D em segmentos de LED, com o pico segurado. */
@Composable
private fun HomeLevel(frame: () -> SpectrumFeed.Frame?, after: Boolean, modifier: Modifier) {
    val state = remember { LevelMini() }
    Canvas(modifier) {
        val f = frame()
        if (f != null) state.clock.step(f)?.let { dt ->
            state.left.update(VisualMath.unit(if (after) f.rmsLeftDb else f.beforeRmsLeftDb, -60f, 0f), dt)
            state.right.update(VisualMath.unit(if (after) f.rmsRightDb else f.beforeRmsRightDb, -60f, 0f), dt)
        }
        val rowGap = 6.dp.toPx()
        val rowH = ((size.height - rowGap) / 2).coerceAtMost(14.dp.toPx())
        val top0 = (size.height - (2 * rowH + rowGap)) / 2
        val seg = 6.dp.toPx()
        val gap = 2.dp.toPx()
        val n = ((size.width + gap) / (seg + gap)).toInt().coerceAtLeast(4)
        val w = (size.width - gap * (n - 1)) / n
        listOf(state.left, state.right).forEachIndexed { row, needle ->
            val y = top0 + row * (rowH + rowGap)
            val lit = (needle.value * n).roundToInt()
            val peak = (needle.peak * n).roundToInt() - 1
            for (i in 0 until n) {
                val hot = i >= n * 0.85f
                val on = i < lit || (f != null && i == peak)
                drawRect(if (on) (if (hot) Rc.cyan else Rc.accent) else Rc.ghost, Offset(i * (w + gap), y), Size(w, rowH))
            }
        }
    }
}

// ------------------------------------------------- janela "Cartão ..."

/** O que um cartão mostra (tocar nele no modo de edição). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeCardSheet(card: HomeCard, onDismiss: () -> Unit) {
    val layout by ResonareState.home.collectAsState()
    fun set(change: (HomeLayout) -> HomeLayout) = ResonareState.home.update(change)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .sheetMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.padding(bottom = 4.dp)) {
                Text("Cartão ${card.label}", style = displayStyle(MaterialTheme.typography.titleLarge), fontWeight = FontWeight.SemiBold)
                Text("O que ele mostra no Início", style = MaterialTheme.typography.bodyMedium, color = Rc.muted)
            }
            val sizes = card.sizes
            if (card == HomeCard.ANALYZER) {
                SheetLabel("MOSTRAR")
                HomeVisual.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { v ->
                            VisualTile(v, v == layout.analyzerVisual, Modifier.weight(1f)) { set { it.copy(analyzerVisual = v) } }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                SheetLabel("SOM")
                Pick(listOf("Depois do Resonare", "Antes"), if (layout.analyzerAfter) 0 else 1) { i -> set { it.copy(analyzerAfter = i == 0) } }
                SheetLabel("TAMANHO")
                Pick(sizes.map { it.label }, sizes.indexOf(layout.analyzerSize)) { i -> set { it.withSize(card, sizes[i]) } }
                SheetLabel("AO TOCAR, ABRE")
                Pick(AnalyzerOpens.entries.map { it.label }, layout.analyzerOpens.ordinal) { i -> set { it.copy(analyzerOpens = AnalyzerOpens.entries[i]) } }
                Text(
                    "Mostra o som ao vivo só no modo captura. No modo sessão o cartão fica só com o nome.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Rc.muted,
                )
            } else {
                SheetLabel("ATRÁS DA CURVA")
                val backdrops: List<PresetBackdrop?> = PresetBackdrop.entries + null
                backdrops.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { b ->
                            val sel = if (b == null) !layout.presetSpectrum else layout.presetSpectrum && layout.presetBackdrop == b
                            VisualTile(b?.visual, sel, Modifier.weight(1f), label = b?.label ?: "Nada") {
                                set { if (b == null) it.copy(presetSpectrum = false) else it.copy(presetSpectrum = true, presetBackdrop = b) }
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (layout.presetSpectrum) {
                    SheetLabel("O ESPECTRO MOSTRA")
                    if (layout.presetBackdrop.visual.history) {
                        // Cascata e espectrograma desenham um som só.
                        val opts = listOf(AnalyzerShow.AFTER, AnalyzerShow.BEFORE)
                        Pick(listOf("Depois do Resonare", "Antes"), if (layout.presetShow == AnalyzerShow.BEFORE) 1 else 0) { i ->
                            set { it.copy(presetShow = opts[i]) }
                        }
                    } else {
                        Pick(AnalyzerShow.entries.map { it.label }, layout.presetShow.ordinal) { i -> set { it.copy(presetShow = AnalyzerShow.entries[i]) } }
                    }
                }
                SheetLabel("DESENHO DA CURVA")
                Pick(CurveStyle.entries.map { it.label }, layout.curveStyle.ordinal) { i -> set { it.copy(curveStyle = CurveStyle.entries[i]) } }
                if (layout.presetSpectrum) {
                    SheetLabel("AVISO \"● ESPECTRO AO VIVO\"")
                    Pick(LiveBadge.entries.map { it.label }, layout.liveBadge.ordinal) { i -> set { it.copy(liveBadge = LiveBadge.entries[i]) } }
                }
                SheetLabel("TAMANHO")
                Pick(sizes.map { it.label }, sizes.indexOf(layout.presetSize)) { i -> set { it.withSize(card, sizes[i]) } }
                Text(
                    "Vale só para o Início. A curva da aba EQ continua com os ajustes do analisador. O espectro aparece só no modo captura.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Rc.muted,
                )
            }
        }
    }
}

@Composable
internal fun SheetLabel(text: String) {
    Text(
        text,
        Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Rc.muted,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
    )
}

/** Escolha de uma opção, com a escolhida acesa. */
@Composable
internal fun Pick(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Rc.surface2)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Surface(
                onClick = { onSelect(i) },
                shape = RoundedCornerShape(10.dp),
                color = if (sel) Rc.accent else Rc.surface2,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    label,
                    Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (sel) Rc.bg else Rc.text,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Um estilo do Analisador, com um desenho parado de exemplo. */
@Composable
private fun VisualTile(v: HomeVisual?, selected: Boolean, modifier: Modifier, label: String = v?.label ?: "", onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Rc.accentSoft else Rc.surface2)
            .then(if (selected) Modifier.border(2.dp, Rc.accent, RoundedCornerShape(16.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
            when (v) {
                null -> Text("—", style = MaterialTheme.typography.titleMedium, color = Rc.muted)
                HomeVisual.NAME -> Text("Analisador", style = MaterialTheme.typography.labelMedium, color = Rc.muted)
                else -> Canvas(Modifier.fillMaxSize()) { drawPreview(v) }
            }
        }
        Text(
            label,
            style = if (label.length > 10) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = if (selected) Rc.accent else Rc.text,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Desenho de exemplo de cada estilo (parado). */
private fun DrawScope.drawPreview(v: HomeVisual) {
    val w = size.width
    val h = size.height
    when (v) {
        HomeVisual.WAVE -> for ((k, color) in listOf(0 to WaveLeft, 1 to WaveRight)) {
            val p = Path()
            for (i in 0..48) {
                val t = i / 48f
                val y = h / 2 - h * 0.38f * sin(t * 13f + k * 1.3f) * (0.55f + 0.45f * sin(t * 4.1f + k))
                if (i == 0) p.moveTo(t * w, y) else p.lineTo(t * w, y)
            }
            drawPath(p, color, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
        }
        HomeVisual.BARS -> {
            val n = 14
            val gap = 2.dp.toPx()
            val bw = (w - gap * (n - 1)) / n
            for (i in 0 until n) {
                val bh = h * (0.25f + 0.7f * kotlin.math.abs(sin(i * 0.9f + 0.5f)) * (1f - i / 20f))
                drawRect(Rc.accent, Offset(i * (bw + gap), h - bh), Size(bw, bh))
            }
        }
        HomeVisual.SPECTRUM -> {
            val p = Path()
            for (i in 0..48) {
                val t = i / 48f
                val y = h * (0.25f + 0.55f * t + 0.1f * sin(t * 17f))
                if (i == 0) p.moveTo(0f, y) else p.lineTo(t * w, y)
            }
            val fill = Path().apply {
                addPath(p)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(fill, SpectrumAfter.copy(alpha = 0.3f))
            drawPath(p, SpectrumAfter, style = Stroke(1.4.dp.toPx()))
        }
        HomeVisual.WATERFALL -> for (j in 5 downTo 0) {
            val d = j / 5f // 0 = frente, 1 = fundo
            val left = w * 0.16f * d
            val width = w * (1f - 0.26f * d)
            val base = h - 1.dp.toPx() - d * h * 0.5f
            val amp = h * 0.5f * (1f - 0.3f * d)
            val p = Path()
            p.moveTo(left, base)
            for (i in 0..32) {
                val t = i / 32f
                val v = (0.35f + 0.3f * sin(t * 9f + j * 0.8f) + 0.25f * sin(t * 3.1f)).coerceIn(0.05f, 1f) * (1f - 0.5f * t)
                p.lineTo(left + t * width, base - v * amp)
            }
            p.lineTo(left + width, base)
            p.close()
            val color = lerp(SpectrumAfter, Rc.accent, d)
            drawPath(p, Rc.surface2)
            drawPath(p, color.copy(alpha = 1f - 0.75f * d), style = Stroke((1.4f - 0.6f * d) * density))
        }
        HomeVisual.SPECTROGRAM -> {
            val cols = 24
            val rows = 8
            val cw = w / cols
            val rh = h / rows
            for (r in 0 until rows) for (c in 0 until cols) {
                val t = c / (cols - 1f)
                val v = (0.75f - 0.55f * t + 0.22f * sin(c * 0.9f + r * 1.7f) + 0.1f * sin(r * 0.6f)).coerceIn(0f, 1f)
                drawRect(SpectrumHistory.heat(v), Offset(c * cw, r * rh), Size(cw + 0.5f, rh + 0.5f))
            }
        }
        HomeVisual.NEEDLES -> for (i in 0..1) {
            val dw = (w - 8.dp.toPx()) / 2
            val r = min(dw / 2, h) - 2.dp.toPx()
            val pivot = Offset(i * (dw + 8.dp.toPx()) + dw / 2, h - 2.dp.toPx())
            drawArc(Rc.muted, START_DEG, SWEEP_DEG, false, Offset(pivot.x - r, pivot.y - r), Size(2 * r, 2 * r), style = Stroke(2.dp.toPx()))
            val a = Math.toRadians((START_DEG + SWEEP_DEG * (if (i == 0) 0.62f else 0.48f)).toDouble())
            drawLine(Rc.accent, pivot, Offset(pivot.x + (r * cos(a)).toFloat(), pivot.y + (r * sin(a)).toFloat()), 2.dp.toPx(), StrokeCap.Round)
        }
        HomeVisual.LEVEL -> {
            val n = 12
            val gap = 2.dp.toPx()
            val sw = (w - gap * (n - 1)) / n
            val rh = 9.dp.toPx()
            for (r in 0..1) for (i in 0 until n) {
                val on = i < (if (r == 0) 10 else 8)
                drawRect(if (on) (if (i >= 10) Rc.cyan else Rc.accent) else Rc.ghost, Offset(i * (sw + gap), h / 2 - rh - 2.dp.toPx() + r * (rh + 4.dp.toPx())), Size(sw, rh))
            }
        }
        HomeVisual.NAME -> Unit
    }
}
