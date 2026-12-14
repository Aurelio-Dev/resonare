package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.unit.Dp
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import dev.aurelio.resonare.audio.EqAb
import dev.aurelio.resonare.audio.EqBand
import dev.aurelio.resonare.audio.SpectrumFeed
import dev.aurelio.resonare.settings.AnalyzerShow
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSaturationSettings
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


/**
 * Aba EQ: presets, a curva (com a correção do fone tracejada e o espectro do
 * analisador atrás), gráfico ou paramétrico, as bandas e o pré-amp. A curva
 * fica presa no topo ao rolar (e encolhe), para continuar à vista enquanto
 * você mexe nas bandas.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EqTab(
    modifier: Modifier,
    onOpenAnalyzer: () -> Unit,
    onImport: () -> Unit,
    onExportFile: (List<dev.aurelio.resonare.settings.UserPreset>) -> Unit,
    onShare: (List<dev.aurelio.resonare.settings.UserPreset>) -> Unit,
) {
    val eq by ResonareState.eq.collectAsState()
    val sessionMode by ResonareState.sessionModeEnabled.collectAsState()
    val sessionBands by ResonareState.sessionEqBands.collectAsState()
    var selected by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var saturationOpen by remember { mutableStateOf(false) }
    val parametric = eq.eqMode == EqMode.PARAMETRIC
    val analyzer by ResonareState.analyzer.collectAsState()
    val running = captureRunning()
    val spectrum = rememberSpectrum(enabled = analyzer.onEq && running)
    val showSpectrum = analyzer.onEq && running

    val list = rememberLazyListState()
    // A curva é o 3º item: presa no topo, fica compacta.
    val compact by remember { derivedStateOf { list.firstVisibleItemIndex >= 2 } }
    val curveHeight by animateDpAsState(if (compact) 112.dp else 170.dp, label = "curva")

    LazyColumn(
        modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader("Equalizador", Infos.EQ) }
        item {
            PresetBar(
                onImport = onImport,
                onExportFile = onExportFile,
                onShare = onShare,
                onResetEq = {
                    message = null
                    updateEq {
                        if (it.eqMode == EqMode.PARAMETRIC) it.copy(preampDb = 0f, parametric = it.parametric.flat())
                        else it.copy(preampDb = 0f, graphic = it.graphic.flat())
                    }
                },
            )
        }
        stickyHeader {
            Box(Modifier.fillMaxWidth().background(Rc.bg).padding(bottom = if (compact) 6.dp else 0.dp)) {
                RCard(padding = if (compact) 10.dp else 14.dp, spacing = if (compact) 2.dp else 8.dp) {
                    EqCurveView(
                        bands = eq.userBands(),
                        correction = eq.correctionBands(),
                        markers = if (parametric) eq.parametric.bands else emptyList(),
                        selected = if (parametric) selected else -1,
                        onSelect = { selected = it },
                        height = curveHeight,
                        spectrum = if (showSpectrum) ({ spectrum.value }) else null,
                        spectrumShow = analyzer.show,
                        saturationDose = if (parametric && eq.eqSaturation.enabled) eq.eqSaturation.dose else 0f,
                    )
                    if (compact) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Legend("Seu EQ", Rc.accent)
                            if (showSpectrum && analyzer.show.after) Legend("Depois", SpectrumAfter)
                            if (showSpectrum && analyzer.show.before) Legend("Antes", SpectrumBefore)
                            Spacer(Modifier.weight(1f))
                            AnalyzerQuickToggle(analyzer.onEq)
                            IconButton(onClick = onOpenAnalyzer, modifier = Modifier.size(36.dp)) {
                                Icon(RIcons.Expand, "Abrir o analisador em tela cheia", tint = Rc.text, modifier = Modifier.size(20.dp))
                            }
                        }
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Legend("Seu EQ", Rc.accent)
                            if (eq.correctionBands().isNotEmpty()) Legend("Correção do fone", Rc.cyan, dashed = true)
                            if (showSpectrum) {
                                if (analyzer.show.before) Legend("Antes", SpectrumBefore)
                                if (analyzer.show.after) Legend("Depois", SpectrumAfter)
                            }
                        }
                        AnalyzerBar(analyzer, running, onOpenAnalyzer)
                    }
                }
            }
        }
        item { AbCard(eq) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Segmented(listOf("Gráfico", "Paramétrico"), if (parametric) 1 else 0, Modifier.weight(1f)) { i ->
                    message = null
                    updateEq { it.copy(eqMode = if (i == 1) EqMode.PARAMETRIC else EqMode.GRAPHIC) }
                }
                if (!parametric) BandLayoutMenu(eq.graphic) { message = it }
            }
        }
        item {
            RCard(padding = 12.dp, spacing = 8.dp) {
                if (parametric) {
                    ParametricEditor(eq.parametric, eq.eqSaturation, selected) { selected = it }
                } else {
                    GraphicEditor(eq.graphic, message, onMessage = { message = it }) { selected = 0 }
                }
            }
        }
        if (parametric) {
            item { EqSaturationRow(eq) { saturationOpen = true } }
        }
        item {
            RCard(padding = 14.dp, spacing = 4.dp) {
                DbSlider("Pré-amp", eq.preampDb, SettingsJson.PREAMP_MIN_DB, SettingsJson.PREAMP_MAX_DB) { v ->
                    updateEq { it.copy(preampDb = v) }
                }
            }
        }
        if (sessionMode) {
            item {
                Note("Modo sessão (Spotify): a curva vai em $sessionBands faixas, uma aproximação bem próxima. No modo captura vale a curva exata.")
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    if (saturationOpen) EqSaturationSheet { saturationOpen = false }
}

@Composable
private fun Legend(label: String, color: Color, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dashed) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(2) { Box(Modifier.width(6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(color)) }
            }
        } else {
            Box(Modifier.width(14.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(color))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = Rc.muted)
    }
}

/**
 * Comparação A/B: troca o EQ inteiro (modo, bandas e pré-amp) entre duas
 * versões com um toque. Os outros efeitos ficam como estão.
 */
@Composable
private fun AbCard(eq: EqSettings) {
    val ab by ResonareState.eqAb.collectAsState()
    RCard(padding = 12.dp, spacing = 4.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Comparar A/B", style = MaterialTheme.typography.bodyMedium)
            InfoButton(Infos.AB, size = 15.dp)
            Spacer(Modifier.weight(1f))
            Segmented(EqAb.LABELS, ab.active, Modifier.width(128.dp)) { side ->
                val (newEq, newAb) = ab.select(side, ResonareState.eq.value)
                ResonareState.eqAb.value = newAb
                ResonareState.eq.value = newEq
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (ab.same(eq)) "A e B iguais. Mexa no EQ e troque de lado para comparar."
                else "Tocando ${ab.activeLabel}. Toque em ${ab.otherLabel} para ouvir o outro.",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = Rc.muted,
            )
            TextButton(onClick = { ResonareState.eqAb.value = ab.copyActiveToOther(ResonareState.eq.value) }) {
                Text("Copiar ${ab.activeLabel} → ${ab.otherLabel}")
            }
        }
    }
}

/** Escolha do número de bandas do gráfico. Troca sem mudar o som (a curva é recalculada). */
@Composable
private fun BandLayoutMenu(g: GraphicEq, onMessage: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var converting by remember { mutableStateOf(false) }
    Box {
        Surface(onClick = { expanded = true }, shape = RoundedCornerShape(14.dp), color = Rc.surface) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(if (converting) "…" else "${g.layout.bands.size} bandas", style = MaterialTheme.typography.labelLarge)
                Icon(RIcons.Down, null, tint = Rc.muted, modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Rc.surface2) {
            GraphicLayout.ALL.forEach { to ->
                DropdownMenuItem(
                    text = { Text(to.label + if (to == g.layout) "  ✓" else "") },
                    onClick = {
                        expanded = false
                        if (to == g.layout || converting) return@DropdownMenuItem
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
                            onMessage(
                                if (g.isFlat || r.maxErrorDb <= 0.5f) null
                                else "Curva levada para ${to.size} bandas (diferença máxima ${fmt1(r.maxErrorDb)} dB).",
                            )
                            converting = false
                        }
                    },
                )
            }
        }
    }
}

// ------------------------------------------------------------------ gráfico

@Composable
private fun GraphicEditor(g: GraphicEq, message: String?, onMessage: (String?) -> Unit, onCopiedToParametric: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val n = g.layout.bands.size
        val fits = maxWidth / n >= 30.dp
        val w = if (fits) maxWidth / n else 34.dp
        Row(
            Modifier.fillMaxWidth().then(if (fits) Modifier else Modifier.horizontalScroll(rememberScrollState())),
        ) {
            g.layout.bands.forEachIndexed { i, def ->
                VerticalDbSlider(
                    label = GraphicLayout.hzLabel(def.frequencyHz),
                    value = g.gainsDb.getOrElse(i) { 0f },
                    max = EqSettings.MAX_GAIN_DB,
                    width = w,
                    onChange = { v -> updateEq { it.copy(graphic = it.graphic.withGain(i, v)) } },
                )
            }
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Rc.muted) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Toque duas vezes numa banda para voltar a 0", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = Rc.muted)
        TextButton(onClick = {
            val p = ParametricEq.fromGraphic(g)
            if (p == null) {
                onMessage("Mais de ${ParametricEq.MAX_BANDS} bandas mexidas: não cabe no paramétrico.")
            } else {
                onMessage(null)
                updateEq { it.copy(eqMode = EqMode.PARAMETRIC, parametric = p) }
                onCopiedToParametric()
            }
        }) { Text("Copiar p/ paramétrico") }
    }
}

/** Controle vertical de ganho (como num EQ gráfico de verdade). */
@Composable
private fun VerticalDbSlider(label: String, value: Float, max: Float, width: Dp = 40.dp, onChange: (Float) -> Unit) {
    val active = MaterialTheme.colorScheme.primary
    val track = Rc.surface2
    val knob = Rc.text
    val change by rememberUpdatedState(onChange)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(width)) {
        Text(
            if (value == 0f) "0" else String.format(Locale.ROOT, "%+.1f", value).replace('.', ',').replace(",0", ""),
            style = MaterialTheme.typography.labelSmall,
            color = if (value == 0f) Rc.muted else Rc.text,
            maxLines = 1,
        )
        Canvas(
            Modifier
                .width(width)
                .height(190.dp)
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
            if (Rc.retro) {
                drawLedFader(cx, pad, h, zeroY, y, value, max)
                return@Canvas
            }
            drawLine(track, Offset(cx, pad), Offset(cx, pad + h), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(track, Offset(cx - 9.dp.toPx(), zeroY), Offset(cx + 9.dp.toPx(), zeroY), strokeWidth = 1.dp.toPx())
            drawLine(active, Offset(cx, zeroY), Offset(cx, y), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(knob, radius = 9.dp.toPx(), center = Offset(cx, y))
            drawCircle(active, radius = 9.dp.toPx(), center = Offset(cx, y), style = Stroke(3.dp.toPx()))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = Rc.muted, maxLines = 1)
    }
}

/** Retrô: coluna de LEDs acesa do 0 até o ganho, com o botão cromado do fader por cima. */
private fun DrawScope.drawLedFader(cx: Float, top: Float, h: Float, zeroY: Float, y: Float, value: Float, max: Float) {
    val rows = 24
    val sg = 2.dp.toPx()
    val seg = (h - sg * (rows - 1)) / rows
    val segW = 16.dp.toPx()
    for (r in 0 until rows) {
        val sy = top + r * (seg + sg)
        val mid = sy + seg / 2
        val lit = if (value >= 0f) mid < zeroY && mid > y else mid > zeroY && mid < y
        drawRect(if (lit) Rc.accent else Rc.ghost, Offset(cx - segW / 2, sy), Size(segW, seg))
    }
    val capW = 26.dp.toPx()
    val capH = 10.dp.toPx()
    val capTop = y - capH / 2
    val r = CornerRadius(2.dp.toPx())
    drawRoundRect(Rc.accent.copy(alpha = 0.35f), Offset(cx - capW / 2 - 2.dp.toPx(), capTop - 2.dp.toPx()), Size(capW + 4.dp.toPx(), capH + 4.dp.toPx()), CornerRadius(4.dp.toPx()))
    drawRoundRect(Rc.chrome(capTop, capTop + capH), Offset(cx - capW / 2, capTop), Size(capW, capH), r)
    drawRoundRect(Rc.accent, Offset(cx - capW / 2, capTop), Size(capW, capH), r, style = Stroke(1.dp.toPx()))
    drawLine(Rc.chromeText, Offset(cx - 8.dp.toPx(), y), Offset(cx + 8.dp.toPx(), y), 1.5f.dp.toPx())
}

// --------------------------------------------------------------- paramétrico

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParametricEditor(p: ParametricEq, saturation: EqSaturationSettings, selectedIn: Int, onSelect: (Int) -> Unit) {
    val selected = if (p.bands.isEmpty()) -1 else selectedIn.coerceIn(0, p.bands.size - 1)
    fun setBand(i: Int, b: ParametricBand) = updateEq { cur ->
        if (i < cur.parametric.bands.size) cur.copy(parametric = cur.parametric.withBand(i, b)) else cur
    }

    if (p.bands.isEmpty()) {
        Text("Nenhuma banda. Toque em \"Adicionar banda\".", style = MaterialTheme.typography.bodySmall)
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            p.bands.forEachIndexed { i, b ->
                val text = "${i + 1}: ${GraphicLayout.hzLabel(b.frequencyHz.toDouble())}" +
                    (if (b.steep) " ·24" else "") + if (b.enabled) "" else " (off)"
                val saturated = b.saturation > 0f && saturation.enabled && saturation.dose > 0f
                ChipButton(text, i == selected, dot = if (saturated) Rc.saturation else null) { onSelect(i) }
            }
        }
    }

    if (selected >= 0) {
        val b = p.bands[selected]
        LabeledSwitch("Banda ${selected + 1} ligada", b.enabled) { setBand(selected, b.copy(enabled = it)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tipo de filtro", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            InfoButton(Infos.PARAMETRIC_Q, size = 15.dp)
        }
        ChoiceRow(FilterType.entries.map { it.label }, b.type.ordinal) { t ->
            setBand(selected, b.copy(type = FilterType.entries[t]))
        }
        if (b.hasSlope) {
            Text("Inclinação", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            ChoiceRow(ParametricBand.SLOPES.map { "$it dB/oitava" }, ParametricBand.SLOPES.indexOf(b.slopeDbPerOct).coerceAtLeast(0)) { i ->
                setBand(selected, b.copy(slopeDbPerOct = ParametricBand.SLOPES[i]))
            }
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
        BandSaturationControls(b, saturation) { setBand(selected, it) }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Adicionar banda", enabled = p.bands.size < ParametricEq.MAX_BANDS) {
            updateEq { it.copy(parametric = it.parametric.added()) }
            onSelect(p.bands.size)
        }
        if (selected >= 0) {
            SmallButton("Remover", soft = false) {
                updateEq { cur ->
                    if (selected < cur.parametric.bands.size) cur.copy(parametric = cur.parametric.removeAt(selected)) else cur
                }
                onSelect((selected - 1).coerceAtLeast(0))
            }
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
        "${p.bands.size} de ${ParametricEq.MAX_BANDS} bandas · toque num ponto da curva para escolher",
        style = MaterialTheme.typography.labelSmall,
        color = Rc.muted,
    )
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
        RSlider(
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

/** Faixa de nível (dB) do espectro desenhado atrás da curva do EQ. */
private const val OVERLAY_TOP_DB = -6f
private const val OVERLAY_BOTTOM_DB = -90f

/**
 * A resposta do EQ (sem a pré-amplificação), de 20 Hz a 20 kHz, calculada
 * com os mesmos filtros do núcleo. No paramétrico mostra um ponto por banda;
 * tocar perto de um ponto escolhe a banda.
 */
@Composable
internal fun EqCurveView(
    bands: List<EqBand>,
    markers: List<ParametricBand>,
    selected: Int,
    onSelect: (Int) -> Unit,
    correction: List<EqBand> = emptyList(),
    height: Dp = 150.dp,
    grid: Boolean = true,
    spectrum: (() -> SpectrumFeed.Frame?)? = null,
    spectrumShow: AnalyzerShow = AnalyzerShow.BOTH,
    /** Dose geral da saturação na curva (0 = não desenha as zonas de saturação). */
    saturationDose: Float = 0f,
) {
    val curve = remember(bands) {
        val fs = EqCurve.logGrid(CURVE_POINTS, CURVE_MIN_HZ, CURVE_MAX_HZ)
        FloatArray(CURVE_POINTS) { EqCurve.totalDb(bands, fs[it]).toFloat() }
    }
    val corr = remember(correction) {
        if (correction.isEmpty()) null else {
            val fs = EqCurve.logGrid(CURVE_POINTS, CURVE_MIN_HZ, CURVE_MAX_HZ)
            FloatArray(CURVE_POINTS) { EqCurve.totalDb(correction, fs[it]).toFloat() }
        }
    }
    val peak = maxOf(curve.maxOf { abs(it) }, corr?.maxOf { abs(it) } ?: 0f)
    val range = when {
        peak <= 12f -> 15f
        peak <= 21f -> 24f
        else -> 36f
    }
    val lineColor = Rc.accent
    val gridColor = Rc.outline
    val textColor = Rc.muted
    val offColor = Rc.muted.copy(alpha = 0.5f)
    val satColor = Rc.saturation
    val measurer = rememberTextMeasurer()
    val select by rememberUpdatedState(onSelect)
    val markerList by rememberUpdatedState(markers)

    fun xOf(f: Double, w: Float) = (ln(f / CURVE_MIN_HZ) / ln(CURVE_MAX_HZ / CURVE_MIN_HZ)).toFloat() * w
    fun yOf(db: Float, h: Float) = h / 2 - db / range * (h / 2)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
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
        // Espectro do analisador atrás de tudo (escala própria, em dB do sinal).
        spectrum?.invoke()?.let { drawSpectrum(it, spectrumShow, peaks = false, topDb = OVERLAY_TOP_DB, bottomDb = OVERLAY_BOTTOM_DB) }
        // Grade: 0 dB, ±metade do alcance; 100 Hz, 1 kHz, 10 kHz.
        if (!grid) {
            drawLine(gridColor, Offset(0f, h / 2), Offset(w, h / 2), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        } else for (db in listOf(-range / 2, 0f, range / 2)) {
            val y = yOf(db, h)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = if (db == 0f) 2f else 1f)
            drawText(measurer, (if (db > 0) "+" else "") + db.toInt() + " dB", Offset(2f, y - 12.dp.toPx()), label)
        }
        if (grid) for ((f, t) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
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
        val fillPath = Path().apply {
            addPath(path)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        // Com o espectro atrás, o preenchimento da curva fica mais leve para não escondê-lo.
        val fillAlpha = if (spectrum != null) 0.20f else 0.40f
        drawPath(fillPath, Brush.verticalGradient(listOf(lineColor.copy(alpha = fillAlpha), lineColor.copy(alpha = 0f)), 0f, h))
        corr?.let { c ->
            val cp = Path()
            for (i in 0 until CURVE_POINTS) {
                val x = i * w / (CURVE_POINTS - 1)
                val y = yOf(c[i].coerceIn(-range, range), h)
                if (i == 0) cp.moveTo(x, y) else cp.lineTo(x, y)
            }
            drawPath(cp, Rc.cyan, style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 9f))))
        }
        drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        drawSaturationZones(markers, saturationDose, satColor, { xOf(it, w) }) { f ->
            yOf(EqCurve.totalDb(bands, f).toFloat().coerceIn(-range, range), h)
        }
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
