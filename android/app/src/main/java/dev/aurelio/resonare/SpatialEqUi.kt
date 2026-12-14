package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.audio.SpatialBandSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.SpatialRoom
import dev.aurelio.resonare.audio.SpectrumFeed
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

// EQ espacial: mapa (frequência x profundidade) com o espectro ao fundo,
// prontos, sala e a lista de bandas.

private val NearColor get() = Rc.cyan
private val FarColor get() = Rc.accent

private fun depthColor(depth: Float): Color = when {
    depth < 0f -> NearColor
    depth > 0f -> FarColor
    else -> Rc.muted
}

/** "Normal", "Perto 80", "Longe 60". */
internal fun fmtDepth(d: Float): String {
    val r = d.roundToInt()
    return when {
        r == 0 -> "Normal"
        r < 0 -> "Perto ${-r}"
        else -> "Longe $r"
    }
}

private fun fmtQ(q: Float) = String.format(Locale.ROOT, "%.2f", q).replace('.', ',')

private fun bandSummary(b: SpatialBandSettings): String =
    fmtHz(b.frequencyHz) + " · " + fmtDepth(b.depth) + if (b.gainDb != 0f) " · ${fmtDb(b.gainDb)}" else ""

/** Meia largura da região de um sino, em oitavas (fórmula do Audio EQ Cookbook). */
private fun halfOctaves(q: Float): Double = asinh(1.0 / (2.0 * q)) / ln(2.0)

private val LOG_SPAN = ln(SpectrumFeed.MAX_HZ / SpectrumFeed.MIN_HZ)

private fun xOf(f: Double, w: Float): Float = (ln(f / SpectrumFeed.MIN_HZ) / LOG_SPAN).toFloat().coerceIn(0f, 1f) * w

private fun fOf(x: Float, w: Float): Float =
    (SpectrumFeed.MIN_HZ * (SpectrumFeed.MAX_HZ / SpectrumFeed.MIN_HZ).pow((x / w).coerceIn(0f, 1f).toDouble())).toFloat()

/** Profundidade (-100 perto .. +100 longe) para y: longe em cima, perto embaixo. */
private fun yOf(depth: Float, h: Float, pad: Float): Float =
    pad + (1f - (depth / SpatialBandSettings.MAX_DEPTH + 1f) / 2f) * (h - 2 * pad)

private fun depthOf(y: Float, h: Float, pad: Float): Float =
    ((1f - (y - pad) / (h - 2 * pad)) * 2f - 1f).coerceIn(-1f, 1f) * SpatialBandSettings.MAX_DEPTH

@Composable
internal fun SpatialEqControls(se: SpatialEqSettings, surroundOn: Boolean) {
    var open by remember { mutableIntStateOf(-1) }
    fun update(n: SpatialEqSettings) = updateEq { it.copy(spatialEq = n) }
    CaptureOnlyNote("O EQ espacial")
    SpatialMap(se, selected = open, onSelect = { open = it })
    Note("Arraste os pontos: para os lados muda a frequência; para cima vai para longe, para baixo vem para perto.")
    SubTitle("Pronto para")
    ChoiceRow(SpatialEqSettings.PRESETS.map { it.label }, se.preset()?.let { SpatialEqSettings.PRESETS.indexOf(it) } ?: -1) { i ->
        open = -1
        update(se.withPreset(SpatialEqSettings.PRESETS[i]))
    }
    MyPresetsRow(Effect.SPATIAL_EQ)
    SubTitle("Sala do \"longe\"")
    ChoiceRow(SpatialRoom.entries.map { it.label }, SpatialRoom.entries.indexOf(se.room)) { i ->
        update(se.copy(room = SpatialRoom.entries[i]))
    }
    if (surroundOn) {
        Note("O surround também está ligado: o que estiver longe aqui vai ainda mais para o fundo da sala virtual.")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SubTitle("Bandas")
        Grow()
        SmallButton("Adicionar banda", soft = false, enabled = se.bands.size < SpatialEqSettings.MAX_BANDS) {
            update(se.added())
            open = se.bands.size
        }
    }
    if (se.bands.isEmpty()) Note("Nenhuma banda. Escolha um pronto acima ou adicione uma banda.")
    se.bands.forEachIndexed { i, band ->
        key(i) {
            SpatialBandCard(
                index = i,
                band = band,
                expanded = open == i,
                onToggleOpen = { open = if (open == i) -1 else i },
                onChange = { update(se.withBand(i, it)) },
                onRemove = {
                    open = -1
                    update(se.removeAt(i))
                },
            )
        }
    }
}

/**
 * Mapa do EQ espacial: frequência na horizontal (escala log, 20 Hz a 20 kHz),
 * profundidade na vertical (longe em cima, perto embaixo, normal no meio).
 * O espectro de saída fica ao fundo, com a captura ligada.
 */
@Composable
private fun SpatialMap(se: SpatialEqSettings, selected: Int, onSelect: (Int) -> Unit) {
    val running = captureRunning()
    val prefs by ResonareState.analyzer.collectAsState()
    val frame = rememberSpectrum(enabled = running)
    val measurer = rememberTextMeasurer()
    val bands by rememberUpdatedState(se.bands)
    val select by rememberUpdatedState(onSelect)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .pointerInput(Unit) {
                val pad = 18.dp.toPx()
                val grab = 30.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    // A banda mais perto do toque (só se o toque estiver perto dela).
                    val hit = bands.withIndex()
                        .map { (i, b) ->
                            val dx = xOf(b.frequencyHz.toDouble(), w) - down.position.x
                            val dy = yOf(b.depth, h, pad) - down.position.y
                            i to (dx * dx + dy * dy)
                        }
                        .filter { it.second <= grab * grab }
                        .minByOrNull { it.second }?.first
                        ?: return@awaitEachGesture
                    down.consume()
                    select(hit)
                    drag(down.id) { change ->
                        change.consume()
                        val f = SpatialEqSettings.roundHz(fOf(change.position.x, w))
                        val d = (depthOf(change.position.y, h, pad) / 5f).roundToInt() * 5f
                        updateEq { eq ->
                            val cur = eq.spatialEq.bands.getOrNull(hit) ?: return@updateEq eq
                            eq.copy(spatialEq = eq.spatialEq.withBand(hit, cur.copy(frequencyHz = f, depth = d)))
                        }
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val pad = 18.dp.toPx()
        // Espectro ao fundo (fraco, para não competir com os pontos).
        frame.value?.let { drawSpectrum(it, prefs.show, peaks = false, topDb = -6f, bottomDb = -96f) }
        mapGrid(measurer, pad)
        bands.forEachIndexed { i, b -> drawBand(measurer, i, b, i == selected, w, h, pad) }
    }
}

private fun DrawScope.mapGrid(measurer: androidx.compose.ui.text.TextMeasurer, pad: Float) {
    val w = size.width
    val h = size.height
    val label = TextStyle(fontSize = 9.sp, color = Rc.muted)
    for ((f, t) in listOf(50.0 to "50", 100.0 to "100", 200.0 to "200", 500.0 to "500", 1000.0 to "1k", 2000.0 to "2k", 5000.0 to "5k", 10000.0 to "10k")) {
        val x = xOf(f, w)
        drawLine(Rc.outline, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
        drawText(measurer, t, Offset(x + 2f, h - 12.dp.toPx()), label)
    }
    val mid = yOf(0f, h, pad)
    drawLine(Rc.muted.copy(alpha = 0.6f), Offset(0f, mid), Offset(w, mid), strokeWidth = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
    val side = TextStyle(fontSize = 10.sp, color = Rc.muted, fontWeight = FontWeight.Medium)
    drawText(measurer, "Longe", Offset(6.dp.toPx(), 4.dp.toPx()), side.copy(color = FarColor))
    drawText(measurer, "Normal", Offset(6.dp.toPx(), mid - 14.dp.toPx()), side)
    drawText(measurer, "Perto", Offset(6.dp.toPx(), h - 28.dp.toPx()), side.copy(color = NearColor))
}

private fun DrawScope.drawBand(
    measurer: androidx.compose.ui.text.TextMeasurer,
    index: Int,
    b: SpatialBandSettings,
    selected: Boolean,
    w: Float,
    h: Float,
    pad: Float,
) {
    val color = if (b.enabled) depthColor(b.depth) else Rc.muted.copy(alpha = 0.5f)
    val x = xOf(b.frequencyHz.toDouble(), w)
    val y = yOf(b.depth, h, pad)
    val mid = yOf(0f, h, pad)
    // Região que a banda pega (largura pelo Q).
    val half = halfOctaves(b.q)
    val x0 = xOf(b.frequencyHz / 2.0.pow(half), w)
    val x1 = xOf(b.frequencyHz * 2.0.pow(half), w)
    val barH = 10.dp.toPx()
    drawRoundRect(color.copy(alpha = 0.22f), Offset(x0, y - barH / 2), Size(x1 - x0, barH), CornerRadius(barH / 2))
    // Haste do "normal" até o ponto.
    if (abs(y - mid) > 1f) drawLine(color.copy(alpha = 0.6f), Offset(x, mid), Offset(x, y), strokeWidth = 2.dp.toPx())
    val r = 11.dp.toPx()
    drawCircle(color, radius = r, center = Offset(x, y))
    if (selected) drawCircle(Rc.text, radius = r + 3.dp.toPx(), center = Offset(x, y), style = Stroke(width = 2.dp.toPx()))
    val num = measurer.measure("${index + 1}", TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Rc.bg))
    drawText(num, topLeft = Offset(x - num.size.width / 2f, y - num.size.height / 2f))
    if (b.gainDb != 0f) {
        val g = measurer.measure(fmtDb(b.gainDb), TextStyle(fontSize = 9.sp, color = Rc.text))
        val gy = if (y + r + g.size.height + 2.dp.toPx() < h) y + r + 2.dp.toPx() else y - r - g.size.height - 2.dp.toPx()
        drawText(g, topLeft = Offset((x - g.size.width / 2f).coerceIn(0f, w - g.size.width), gy))
    }
}

@Composable
private fun SpatialBandCard(
    index: Int,
    band: SpatialBandSettings,
    expanded: Boolean,
    onToggleOpen: () -> Unit,
    onChange: (SpatialBandSettings) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleOpen)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(12.dp)) { drawCircle(if (band.enabled) depthColor(band.depth) else Rc.muted) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text("Banda ${index + 1}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(bandSummary(band), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            }
            Icon(if (expanded) RIcons.Close else RIcons.Down, if (expanded) "Fechar" else "Ajustar", tint = Rc.muted, modifier = Modifier.size(18.dp))
            Switch(checked = band.enabled, onCheckedChange = { onChange(band.copy(enabled = it)) })
        }
        if (expanded) {
            Column(
                Modifier.padding(start = 16.dp, end = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ValueSlider(
                    "Profundidade", band.depth, -SpatialBandSettings.MAX_DEPTH, SpatialBandSettings.MAX_DEPTH, 5f, ::fmtDepth,
                ) { onChange(band.copy(depth = it)) }
                DbSlider("Ganho", band.gainDb, -SpatialBandSettings.MAX_GAIN_DB, SpatialBandSettings.MAX_GAIN_DB) {
                    onChange(band.copy(gainDb = it))
                }
                LogValueSlider(
                    "Frequência", band.frequencyHz, SpatialBandSettings.MIN_FREQ_HZ, SpatialBandSettings.MAX_FREQ_HZ,
                    { fmtHz(it) }, { SpatialEqSettings.roundHz(it) },
                ) { onChange(band.copy(frequencyHz = it)) }
                LogValueSlider(
                    "Largura (Q)", band.q, SpatialBandSettings.MIN_Q, SpatialBandSettings.MAX_Q, ::fmtQ, { Math.round(it * 20) / 20f },
                ) { onChange(band.copy(q = it)) }
                Row {
                    Grow()
                    SmallButton("Remover banda", soft = false, onClick = onRemove)
                }
            }
        }
    }
}
