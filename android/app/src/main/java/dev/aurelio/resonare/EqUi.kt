package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.audio.EqBand
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import dev.aurelio.resonare.audio.label
import dev.aurelio.resonare.settings.EqFit
import dev.aurelio.resonare.settings.SettingsJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

private fun updateEq(change: (EqSettings) -> EqSettings) = ResonareState.eq.update(change)

/**
 * Cartão do equalizador: pré-amplificação, escolha entre EQ gráfico (5, 10,
 * 15, 25 ou 31 bandas) e paramétrico (até 16 bandas livres), e a curva
 * resultante desenhada em cima.
 */
@Composable
internal fun EqCard() {
    val eq by ResonareState.eq.collectAsState()
    val sessionMode by ResonareState.sessionModeEnabled.collectAsState()
    val sessionBands by ResonareState.sessionEqBands.collectAsState()
    var selected by remember { mutableIntStateOf(0) }
    val parametric = eq.eqMode == EqMode.PARAMETRIC

    Section("Equalizador") {
        DbSlider("Pré-amp", eq.preampDb, SettingsJson.PREAMP_MIN_DB, SettingsJson.PREAMP_MAX_DB) { v ->
            updateEq { it.copy(preampDb = v) }
        }
        ChoiceRow(listOf("Gráfico", "Paramétrico"), if (parametric) 1 else 0) { i ->
            updateEq { it.copy(eqMode = if (i == 1) EqMode.PARAMETRIC else EqMode.GRAPHIC) }
        }
        EqCurveView(
            bands = eq.userBands(),
            markers = if (parametric) eq.parametric.bands else emptyList(),
            selected = if (parametric) selected else -1,
            onSelect = { selected = it },
        )
        if (parametric) {
            ParametricEditor(eq.parametric, selected) { selected = it }
        } else {
            GraphicEditor(eq.graphic) { selected = 0 }
        }
        if (sessionMode) {
            Text(
                "Modo sessão: o Android não tem filtros paramétricos, então a curva acima vai em " +
                    "$sessionBands faixas (aproximação bem próxima). No modo captura vale a curva exata.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ------------------------------------------------------------------ gráfico

@Composable
private fun GraphicEditor(g: GraphicEq, onCopiedToParametric: () -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var converting by remember { mutableStateOf(false) }

    Text("Bandas", style = MaterialTheme.typography.bodySmall)
    ChoiceRow(GraphicLayout.ALL.map { it.label }, GraphicLayout.ALL.indexOf(g.layout)) { i ->
        val to = GraphicLayout.ALL[i]
        if (to == g.layout || converting) return@ChoiceRow
        converting = true
        // Troca de disposição sem mudar o som: a curva atual é recalculada nas
        // bandas novas (alguns décimos de segundo com 31 bandas, fora da tela).
        scope.launch {
            val r = withContext(Dispatchers.Default) { EqFit.convert(g, to) }
            updateEq { cur ->
                if (cur.graphic != g) return@updateEq cur // mudou no meio: não atropela
                cur.copy(
                    graphic = GraphicEq(to, r.gainsDb),
                    preampDb = (cur.preampDb + r.offsetDb).coerceIn(SettingsJson.PREAMP_MIN_DB, SettingsJson.PREAMP_MAX_DB),
                )
            }
            message = if (g.isFlat || r.maxErrorDb <= 0.5f) {
                null
            } else {
                "Curva levada para ${to.size} bandas (diferença máxima ${fmt1(r.maxErrorDb)} dB)."
            }
            converting = false
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        g.layout.bands.forEachIndexed { i, def ->
            VerticalDbSlider(
                label = GraphicLayout.hzLabel(def.frequencyHz),
                value = g.gainsDb.getOrElse(i) { 0f },
                max = EqSettings.MAX_GAIN_DB,
                onChange = { v -> updateEq { it.copy(graphic = it.graphic.withGain(i, v)) } },
            )
        }
    }
    Text("Arraste cada banda. Toque duas vezes para voltar a 0 dB.", style = MaterialTheme.typography.bodySmall)
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            message = null
            updateEq { it.copy(preampDb = 0f, graphic = it.graphic.flat()) }
        }) { Text("Zerar EQ") }
        OutlinedButton(onClick = {
            val p = ParametricEq.fromGraphic(g)
            if (p == null) {
                message = "Mais de ${ParametricEq.MAX_BANDS} bandas mexidas: não cabe no paramétrico."
            } else {
                message = null
                updateEq { it.copy(eqMode = EqMode.PARAMETRIC, parametric = p) }
                onCopiedToParametric()
            }
        }) { Text("Copiar para o paramétrico") }
    }
}

/** Controle vertical de ganho (como num EQ gráfico de verdade). */
@Composable
private fun VerticalDbSlider(label: String, value: Float, max: Float, onChange: (Float) -> Unit) {
    val active = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val change by rememberUpdatedState(onChange)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(40.dp)) {
        Text(
            if (value == 0f) "0" else String.format(Locale.ROOT, "%+.1f", value).replace('.', ','),
            style = MaterialTheme.typography.labelSmall,
        )
        Canvas(
            Modifier
                .width(36.dp)
                .height(168.dp)
                .pointerInput(max) { detectTapGestures(onDoubleTap = { change(0f) }) }
                .pointerInput(max) {
                    val pad = 10.dp.toPx()
                    fun toDb(y: Float): Float {
                        val t = ((y - pad) / (size.height - 2 * pad)).coerceIn(0f, 1f)
                        return (Math.round((1 - 2 * t) * max * 2) / 2f).coerceIn(-max, max)
                    }
                    detectVerticalDragGestures(onDragStart = { change(toDb(it.y)) }) { c, _ ->
                        c.consume()
                        change(toDb(c.position.y))
                    }
                },
        ) {
            val pad = 10.dp.toPx()
            val cx = size.width / 2
            val h = size.height - 2 * pad
            val zeroY = pad + h / 2
            val y = pad + (0.5f - value / (2 * max)) * h
            drawLine(track, Offset(cx, pad), Offset(cx, pad + h), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(track, Offset(cx - 9.dp.toPx(), zeroY), Offset(cx + 9.dp.toPx(), zeroY), strokeWidth = 1.dp.toPx())
            drawLine(active, Offset(cx, zeroY), Offset(cx, y), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(active, radius = 8.dp.toPx(), center = Offset(cx, y))
        }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

// --------------------------------------------------------------- paramétrico

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParametricEditor(p: ParametricEq, selectedIn: Int, onSelect: (Int) -> Unit) {
    val selected = if (p.bands.isEmpty()) -1 else selectedIn.coerceIn(0, p.bands.size - 1)
    fun setBand(i: Int, b: ParametricBand) = updateEq { cur ->
        if (i < cur.parametric.bands.size) cur.copy(parametric = cur.parametric.withBand(i, b)) else cur
    }

    if (p.bands.isEmpty()) {
        Text("Nenhuma banda. Toque em \"Adicionar banda\".", style = MaterialTheme.typography.bodySmall)
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            p.bands.forEachIndexed { i, b ->
                val text = "${i + 1}: ${GraphicLayout.hzLabel(b.frequencyHz.toDouble())}" + if (b.enabled) "" else " (off)"
                if (i == selected) {
                    Button(onClick = { onSelect(i) }) { Text(text) }
                } else {
                    OutlinedButton(onClick = { onSelect(i) }) { Text(text) }
                }
            }
        }
    }

    if (selected >= 0) {
        val b = p.bands[selected]
        LabeledSwitch("Banda ${selected + 1} ligada", b.enabled) { setBand(selected, b.copy(enabled = it)) }
        Text("Tipo de filtro", style = MaterialTheme.typography.bodySmall)
        ChoiceRow(FilterType.entries.map { it.label }, b.type.ordinal) { t ->
            setBand(selected, b.copy(type = FilterType.entries[t]))
        }
        LogSlider(
            label = "Frequência",
            value = b.frequencyHz,
            min = ParametricEq.MIN_FREQ_HZ,
            max = ParametricEq.MAX_FREQ_HZ,
            format = { hzText(it) },
            round = { ParametricEq.roundHz(it) },
        ) { setBand(selected, b.copy(frequencyHz = it)) }
        if (b.hasGain) {
            DbSlider("Ganho", b.gainDb, -ParametricEq.MAX_GAIN_DB, ParametricEq.MAX_GAIN_DB) {
                setBand(selected, b.copy(gainDb = it))
            }
        }
        LogSlider(
            label = if (b.hasGain) "Q (largura)" else "Q (ressonância)",
            value = b.q,
            min = ParametricEq.MIN_Q,
            max = ParametricEq.MAX_Q,
            format = { String.format(Locale.ROOT, "%.2f", it).replace('.', ',') },
            round = { Math.round(it * 100) / 100f },
        ) { setBand(selected, b.copy(q = it)) }
        Text(qHint(b), style = MaterialTheme.typography.bodySmall)
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            enabled = p.bands.size < ParametricEq.MAX_BANDS,
            onClick = {
                updateEq { it.copy(parametric = it.parametric.added()) }
                onSelect(p.bands.size)
            },
        ) { Text("Adicionar banda") }
        if (selected >= 0) {
            OutlinedButton(onClick = {
                updateEq { cur ->
                    if (selected < cur.parametric.bands.size) cur.copy(parametric = cur.parametric.removeAt(selected)) else cur
                }
                onSelect((selected - 1).coerceAtLeast(0))
            }) { Text("Remover") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { updateEq { it.copy(preampDb = 0f, parametric = it.parametric.flat()) } }) {
            Text("Zerar ganhos")
        }
        TextButton(onClick = {
            updateEq { it.copy(parametric = ParametricEq()) }
            onSelect(0)
        }) { Text("Bandas iniciais") }
    }
    Text(
        "${p.bands.size} de ${ParametricEq.MAX_BANDS} bandas. Toque num ponto da curva para escolher a banda.",
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun qHint(b: ParametricBand): String = when (b.type) {
    FilterType.PEAKING -> "Q alto = sino estreito (cortar uma ressonância); Q baixo = largo e suave."
    FilterType.LOW_SHELF, FilterType.HIGH_SHELF -> "Q 0,71 é a prateleira normal; acima disso a transição fica mais marcada."
    FilterType.LOW_PASS, FilterType.HIGH_PASS -> "Q 0,71 corta sem pico; acima disso aparece um pico no corte."
}

/** Controle em escala log (frequência, Q). */
@Composable
private fun LogSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    format: (Float) -> String,
    round: (Float) -> Float,
    onChange: (Float) -> Unit,
) {
    val lmin = ln(min.toDouble())
    val lmax = ln(max.toDouble())
    val t = ((ln(value.toDouble().coerceIn(min.toDouble(), max.toDouble())) - lmin) / (lmax - lmin)).toFloat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(80.dp), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = t,
            onValueChange = { x ->
                val v = Math.exp(lmin + (lmax - lmin) * x).toFloat()
                onChange(round(v).coerceIn(min, max))
            },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(format(value), modifier = Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
    }
}

// -------------------------------------------------------------------- curva

private const val CURVE_MIN_HZ = 20.0
private const val CURVE_MAX_HZ = 20000.0
private const val CURVE_POINTS = 160

/**
 * A resposta do EQ (sem a pré-amplificação), de 20 Hz a 20 kHz, calculada
 * com os mesmos filtros do núcleo. No paramétrico mostra um ponto por banda;
 * tocar perto de um ponto escolhe a banda.
 */
@Composable
internal fun EqCurveView(bands: List<EqBand>, markers: List<ParametricBand>, selected: Int, onSelect: (Int) -> Unit) {
    val curve = remember(bands) {
        val fs = EqCurve.logGrid(CURVE_POINTS, CURVE_MIN_HZ, CURVE_MAX_HZ)
        FloatArray(CURVE_POINTS) { EqCurve.totalDb(bands, fs[it]).toFloat() }
    }
    val peak = curve.maxOf { abs(it) }
    val range = when {
        peak <= 12f -> 15f
        peak <= 21f -> 24f
        else -> 36f
    }
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val textColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val offColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    val measurer = rememberTextMeasurer()
    val select by rememberUpdatedState(onSelect)
    val markerList by rememberUpdatedState(markers)

    fun xOf(f: Double, w: Float) = (ln(f / CURVE_MIN_HZ) / ln(CURVE_MAX_HZ / CURVE_MIN_HZ)).toFloat() * w
    fun yOf(db: Float, h: Float) = h / 2 - db / range * (h / 2)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val list = markerList
                    if (list.isEmpty()) return@detectTapGestures
                    val best = list.indices.minBy { abs(xOf(list[it].frequencyHz.toDouble(), size.width.toFloat()) - pos.x) }
                    select(best)
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val label = TextStyle(fontSize = 9.sp, color = textColor)
        // Grade: 0 dB, ±metade do alcance; 100 Hz, 1 kHz, 10 kHz.
        for (db in listOf(-range / 2, 0f, range / 2)) {
            val y = yOf(db, h)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = if (db == 0f) 2f else 1f)
            drawText(measurer, (if (db > 0) "+" else "") + db.toInt() + " dB", Offset(2f, y - 12.dp.toPx()), label)
        }
        for ((f, t) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
            val x = xOf(f, w)
            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            drawText(measurer, t, Offset(x + 2f, h - 12.dp.toPx()), label)
        }
        val path = Path()
        for (i in 0 until CURVE_POINTS) {
            val x = i * w / (CURVE_POINTS - 1)
            val y = yOf(curve[i].coerceIn(-range, range), h)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx()))
        markers.forEachIndexed { i, b ->
            val f = b.frequencyHz.toDouble()
            val x = xOf(f, w)
            val y = yOf(EqCurve.totalDb(bands, f).toFloat().coerceIn(-range, range), h)
            val c: Color = if (b.enabled) lineColor else offColor
            if (i == selected) drawCircle(c, radius = 9.dp.toPx(), center = Offset(x, y), style = Stroke(2.dp.toPx()))
            drawCircle(c, radius = 5.dp.toPx(), center = Offset(x, y))
        }
    }
}

private fun hzText(f: Float): String =
    if (f >= 1000) String.format(Locale.ROOT, "%.2f kHz", f / 1000).replace('.', ',') else "${f.toInt()} Hz"

private fun fmt1(v: Float) = String.format(Locale.ROOT, "%.1f", v).replace('.', ',')
