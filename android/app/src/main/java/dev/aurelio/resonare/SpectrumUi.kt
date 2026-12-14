package dev.aurelio.resonare

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.SpectrumFeed
import dev.aurelio.resonare.settings.AnalyzerPrefs
import dev.aurelio.resonare.settings.AnalyzerShow
import dev.aurelio.resonare.settings.AnalyzerSpeed
import dev.aurelio.resonare.settings.AnalyzerView
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

/** Cor do som que sai do Resonare ("depois") e do que chega dos apps ("antes"). */
internal val SpectrumAfter = Rc.cyan
internal val SpectrumBefore = Color(0xFFC9CCD6)

private fun updatePrefs(change: (AnalyzerPrefs) -> AnalyzerPrefs) = ResonareState.analyzer.update(change)

/**
 * Pede o espectro enquanto [enabled] e a tela está visível (o app na frente).
 * O analisador só roda nesse intervalo: fora dele não gasta bateria nem mexe
 * no thread de áudio. Ler o .value dentro de um Canvas redesenha só o Canvas.
 */
@Composable
internal fun rememberSpectrum(enabled: Boolean): State<SpectrumFeed.Frame?> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled, lifecycle) {
        var acquired = false
        fun sync() {
            val want = enabled && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (want == acquired) return
            acquired = want
            if (want) SpectrumFeed.acquire() else SpectrumFeed.release()
        }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        onDispose {
            lifecycle.removeObserver(observer)
            if (acquired) SpectrumFeed.release()
        }
    }
    return SpectrumFeed.frame.collectAsState()
}

/** Captura rodando (o analisador só tem dados no modo captura). */
@Composable
internal fun captureRunning(): Boolean {
    val status by ResonareState.capture.collectAsState()
    return status is CaptureStatus.Running
}

// ------------------------------------------------------------------ desenho

/** Posição (0 a 1) de uma faixa do analisador no eixo de frequência log de 20 Hz a 20 kHz. */
private fun pointX(i: Int, w: Float) = i * w / (SpectrumFeed.POINTS - 1)

/**
 * Desenha o espectro (antes como linha, depois como área preenchida) em
 * [top]..[bottom] dB, ocupando a área inteira do Canvas.
 */
internal fun DrawScope.drawSpectrum(
    frame: SpectrumFeed.Frame,
    show: AnalyzerShow,
    peaks: Boolean,
    topDb: Float,
    bottomDb: Float,
    strong: Boolean = false,
) {
    val w = size.width
    val h = size.height
    fun y(db: Float) = ((topDb - db) / (topDb - bottomDb)).coerceIn(0f, 1f) * h
    fun line(values: FloatArray): Path = Path().apply {
        for (i in values.indices) {
            val x = pointX(i, w)
            if (i == 0) moveTo(x, y(values[i])) else lineTo(x, y(values[i]))
        }
    }
    if (show.after && frame.hasAfter) {
        val p = line(frame.after)
        val fill = Path().apply {
            addPath(p)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        val a = if (strong) 0.45f else 0.30f
        drawPath(fill, Brush.verticalGradient(listOf(SpectrumAfter.copy(alpha = a), SpectrumAfter.copy(alpha = 0.04f)), 0f, h))
        drawPath(p, SpectrumAfter.copy(alpha = if (strong) 0.95f else 0.6f), style = Stroke(width = (if (strong) 1.6f else 1.2f) * density))
        if (peaks) drawPath(line(frame.afterPeak), SpectrumAfter.copy(alpha = 0.45f), style = Stroke(width = 1f * density))
    }
    if (show.before && frame.hasBefore) {
        drawPath(
            line(frame.before),
            SpectrumBefore.copy(alpha = if (strong) 0.85f else 0.55f),
            style = Stroke(width = (if (strong) 1.6f else 1.2f) * density),
        )
        if (peaks) drawPath(line(frame.beforePeak), SpectrumBefore.copy(alpha = 0.35f), style = Stroke(width = 1f * density))
    }
}

// --------------------------------------------------- barra do analisador no EQ

/** Linha "Analisador" do cartão da curva: liga/desliga o espectro e abre a tela cheia. */
@Composable
internal fun AnalyzerBar(prefs: AnalyzerPrefs, running: Boolean, onOpen: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(RIcons.Spectrum, null, tint = if (prefs.onEq) SpectrumAfter else Rc.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Analisador", style = MaterialTheme.typography.bodyMedium)
        InfoButton(Infos.ANALYZER, size = 15.dp)
        Spacer(Modifier.weight(1f))
        Switch(checked = prefs.onEq, onCheckedChange = { on -> updatePrefs { it.copy(onEq = on) } })
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onOpen) { Icon(RIcons.Expand, "Abrir o analisador em tela cheia", tint = Rc.text) }
    }
    if (prefs.onEq && !running) {
        Note("O analisador mostra o som do modo captura. Ligue a captura em Ajustes para ver o espectro aqui.")
    }
}

// ------------------------------------------------------------- tela cheia

private const val FULL_TOP_DB = -6f
private const val FULL_BOTTOM_DB = -96f
private const val WATERFALL_LINES = 40
private const val SPECTROGRAM_ROWS = 180

/**
 * Analisador em tela cheia: espectro com leitura ao tocar, cascata 3D ou
 * espectrograma, medidores de nível e de correlação estéreo.
 */
@Composable
internal fun AnalyzerScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val prefs by ResonareState.analyzer.collectAsState()
    val running = captureRunning()
    val eq by ResonareState.eq.collectAsState()
    var paused by remember { mutableStateOf(false) }
    val live = rememberSpectrum(enabled = true)
    // Quadro mostrado (o último antes de pausar fica parado na tela).
    var shown by remember { mutableStateOf<SpectrumFeed.Frame?>(null) }
    val history = remember { SpectrumHistory() }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        SpectrumFeed.frame.collect { f ->
            if (paused || f == null) return@collect
            shown = f
            val p = ResonareState.analyzer.value
            history.push(if (p.show == AnalyzerShow.BEFORE) f.before else f.after, f.serial)
            tick++
        }
    }
    LaunchedEffect(prefs.show) { history.clear() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Rc.bg)
            // Não deixa os toques passarem para a tela de baixo.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(RIcons.Back, "Voltar", tint = Rc.text) }
                Text("Analisador", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                InfoButton(Infos.ANALYZER)
                Spacer(Modifier.weight(1f))
                SmallButton(if (paused) "Continuar" else "Pausar", soft = !paused) { paused = !paused }
            }
            Segmented(AnalyzerView.entries.map { it.label }, prefs.view.ordinal) { i ->
                updatePrefs { it.copy(view = AnalyzerView.entries[i]) }
            }
            RCard(padding = 10.dp, spacing = 6.dp) {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    when (prefs.view) {
                        AnalyzerView.SPECTRUM -> FullSpectrum(
                            frame = { live.value.takeIf { !paused } ?: shown },
                            prefs = prefs,
                            eqBands = if (prefs.eqCurve) eq.correctionBands() + eq.userBands() else emptyList(),
                        )
                        AnalyzerView.WATERFALL -> Waterfall(history) { tick }
                        AnalyzerView.SPECTROGRAM -> Spectrogram(history) { tick }
                    }
                    if (!running) {
                        Text(
                            "Sem som para medir: o analisador precisa do modo captura ligado.",
                            Modifier.align(Alignment.Center).padding(24.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Rc.muted,
                        )
                    }
                }
                Legends(prefs)
            }
            if (prefs.view == AnalyzerView.SPECTRUM) {
                Text(
                    "Toque ou arraste no gráfico para ler a frequência e o nível.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Rc.muted,
                )
            }
            LevelMeters { live.value.takeIf { !paused } ?: shown }
            RCard(padding = 14.dp, spacing = 10.dp) {
                Text("Mostrar", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                Segmented(AnalyzerShow.entries.map { it.label }, prefs.show.ordinal) { i ->
                    updatePrefs { it.copy(show = AnalyzerShow.entries[i]) }
                }
                Text("Velocidade da queda", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                Segmented(AnalyzerSpeed.entries.map { it.label }, prefs.speed.ordinal) { i ->
                    updatePrefs { it.copy(speed = AnalyzerSpeed.entries[i]) }
                }
                LabeledSwitch("Linha de picos", prefs.peaks) { on -> updatePrefs { it.copy(peaks = on) } }
                LabeledSwitch("Curva do EQ por cima (espectro)", prefs.eqCurve) { on -> updatePrefs { it.copy(eqCurve = on) } }
                LabeledSwitch("Espectro atrás da curva na aba EQ", prefs.onEq) { on -> updatePrefs { it.copy(onEq = on) } }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Legends(prefs: AnalyzerPrefs) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (prefs.view == AnalyzerView.SPECTRUM) {
            if (prefs.show.before) LegendDot("Antes (dos apps)", SpectrumBefore)
            if (prefs.show.after) LegendDot("Depois (Resonare)", SpectrumAfter)
            if (prefs.eqCurve) LegendDot("EQ", Rc.accent)
        } else {
            LegendDot(if (prefs.show == AnalyzerShow.BEFORE) "Antes (dos apps)" else "Depois (Resonare)", SpectrumAfter)
        }
    }
}

@Composable
internal fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(14.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Rc.muted)
    }
}

/** Grade de frequência e de nível (dB) comum às visualizações. */
private fun DrawScope.frequencyGrid(measurer: androidx.compose.ui.text.TextMeasurer, top: Float, bottom: Float, dbLines: Boolean) {
    val w = size.width
    val h = size.height
    val label = TextStyle(fontSize = 9.sp, color = Rc.muted)
    val grid = Rc.outline
    for ((f, t) in listOf(50.0 to "50", 100.0 to "100", 200.0 to "200", 500.0 to "500", 1000.0 to "1k", 2000.0 to "2k", 5000.0 to "5k", 10000.0 to "10k")) {
        val x = (ln(f / SpectrumFeed.MIN_HZ) / ln(SpectrumFeed.MAX_HZ / SpectrumFeed.MIN_HZ)).toFloat() * w
        drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
        drawText(measurer, t, Offset(x + 2f, h - 12.dp.toPx()), label)
    }
    if (dbLines) {
        var db = -12f
        while (db > bottom) {
            val y = (top - db) / (top - bottom) * h
            drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            drawText(measurer, "${db.toInt()}", Offset(2f, y - 12.dp.toPx()), label)
            db -= 12f
        }
    }
}

@Composable
private fun FullSpectrum(frame: () -> SpectrumFeed.Frame?, prefs: AnalyzerPrefs, eqBands: List<dev.aurelio.resonare.audio.EqBand>) {
    val measurer = rememberTextMeasurer()
    var touch by remember { mutableStateOf<Float?>(null) }
    val eqCurve: FloatArray? = remember(eqBands) {
        if (eqBands.isEmpty()) null else FloatArray(SpectrumFeed.POINTS) { EqCurve.totalDb(eqBands, SpectrumFeed.frequencies[it]).toFloat() }
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { touch = if (touch == null) it.x / size.width else null })
            }
            .pointerInput(Unit) {
                detectDragGestures(onDragEnd = {}) { c, _ ->
                    c.consume()
                    touch = (c.position.x / size.width).coerceIn(0f, 1f)
                }
            },
    ) {
        frequencyGrid(measurer, FULL_TOP_DB, FULL_BOTTOM_DB, dbLines = true)
        val f = frame()
        if (f != null) drawSpectrum(f, prefs.show, prefs.peaks, FULL_TOP_DB, FULL_BOTTOM_DB, strong = true)
        eqCurve?.let { c ->
            // A curva do EQ no meio da altura, ±18 dB.
            val h = size.height
            val path = Path()
            for (i in c.indices) {
                val y = h / 2 - c[i].coerceIn(-18f, 18f) / 18f * (h / 2)
                if (i == 0) path.moveTo(pointX(i, size.width), y) else path.lineTo(pointX(i, size.width), y)
            }
            drawPath(path, Rc.accent.copy(alpha = 0.9f), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
        touch?.let { t ->
            val i = (t * (SpectrumFeed.POINTS - 1)).roundToInt().coerceIn(0, SpectrumFeed.POINTS - 1)
            val x = pointX(i, size.width)
            drawLine(Rc.text.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            val parts = mutableListOf(hzReadout(SpectrumFeed.frequencies[i]))
            if (f != null) {
                if (prefs.show.before && f.hasBefore) parts += "antes ${dbReadout(f.before[i])}"
                if (prefs.show.after && f.hasAfter) parts += "depois ${dbReadout(f.after[i])}"
                if (prefs.show == AnalyzerShow.BOTH && f.hasBefore && f.hasAfter) {
                    val d = f.after[i] - f.before[i]
                    parts += "dif. " + (if (d >= 0) "+" else "") + fmtOne(d) + " dB"
                }
            }
            eqCurve?.let { parts += "EQ " + (if (it[i] >= 0) "+" else "") + fmtOne(it[i]) + " dB" }
            val text = parts.joinToString("  ·  ")
            val layout = measurer.measure(text, TextStyle(fontSize = 11.sp, color = Rc.text, fontWeight = FontWeight.Medium))
            val bx = (x - layout.size.width / 2f).coerceIn(4f, size.width - layout.size.width - 4f)
            drawRoundRect(
                Rc.surface2,
                topLeft = Offset(bx - 6.dp.toPx(), 4.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(layout.size.width + 12.dp.toPx(), layout.size.height + 8.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
            )
            drawText(layout, topLeft = Offset(bx, 8.dp.toPx()))
        }
    }
}

/** Últimos espectros (para a cascata e o espectrograma). */
internal class SpectrumHistory(val capacity: Int = SPECTROGRAM_ROWS) {
    private val rows = Array(capacity) { FloatArray(SpectrumFeed.POINTS) }
    var count = 0
        private set
    private var head = 0 // próxima posição a escrever
    private var lastSerial = -1L

    /** Mapa de cores do espectrograma (0 = silêncio, 255 = máximo). */
    val palette = IntArray(256) { heat(it / 255f).toArgb() }
    val pixels = IntArray(SpectrumFeed.POINTS * SPECTROGRAM_ROWS) { palette[0] }
    val bitmap: Bitmap = Bitmap.createBitmap(SpectrumFeed.POINTS, SPECTROGRAM_ROWS, Bitmap.Config.ARGB_8888).apply {
        eraseColor(palette[0])
    }
    val image = bitmap.asImageBitmap()

    fun clear() {
        count = 0
        head = 0
        pixels.fill(palette[0])
        bitmap.eraseColor(palette[0])
    }

    fun push(values: FloatArray, serial: Long) {
        if (serial == lastSerial) return
        lastSerial = serial
        values.copyInto(rows[head])
        head = (head + 1) % capacity
        if (count < capacity) count++
        // Espectrograma: rola uma linha para baixo e pinta a nova em cima.
        val p = SpectrumFeed.POINTS
        System.arraycopy(pixels, 0, pixels, p, p * (SPECTROGRAM_ROWS - 1))
        for (i in 0 until p) {
            val t = (values[i] - FULL_BOTTOM_DB) / (FULL_TOP_DB - FULL_BOTTOM_DB)
            pixels[i] = palette[(t * 255).roundToInt().coerceIn(0, 255)]
        }
        bitmap.setPixels(pixels, 0, p, 0, 0, p, SPECTROGRAM_ROWS)
    }

    /** O k-ésimo mais recente (0 = o último). */
    fun recent(k: Int): FloatArray = rows[((head - 1 - k) % capacity + capacity) % capacity]

    companion object {
        private val STOPS = listOf(
            0f to Rc.bg,
            0.30f to Rc.accentSoft,
            0.55f to Rc.accent,
            0.80f to Rc.cyan,
            1f to Color(0xFFF7FFFD),
        )

        fun heat(t: Float): Color {
            val x = t.coerceIn(0f, 1f)
            for (i in 1 until STOPS.size) {
                val (b, cb) = STOPS[i]
                val (a, ca) = STOPS[i - 1]
                if (x <= b) return lerp(ca, cb, (x - a) / (b - a))
            }
            return STOPS.last().second
        }
    }
}

/** Cascata 3D: os últimos espectros em perspectiva, o mais novo na frente. */
@Composable
private fun Waterfall(history: SpectrumHistory, tick: () -> Int) {
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        tick() // redesenha a cada quadro novo
        val w = size.width
        val h = size.height
        // Uma linha a cada 2 quadros: ~2,6 s de história.
        val step = 2
        val lines = minOf(history.count / step, WATERFALL_LINES)
        val p = SpectrumFeed.POINTS
        for (j in lines - 1 downTo 0) {
            val values = history.recent(j * step)
            val d = if (lines <= 1) 0f else j / (lines - 1f) // 0 = frente, 1 = fundo
            val left = w * 0.16f * d
            val width = w * (1f - 0.26f * d)
            val base = h - 16.dp.toPx() - d * h * 0.50f
            val amp = h * 0.48f * (1f - 0.30f * d)
            val path = Path().apply {
                moveTo(left, base)
                var i = 0
                while (i < p) {
                    val t = ((values[i] - FULL_BOTTOM_DB) / (FULL_TOP_DB - FULL_BOTTOM_DB)).coerceIn(0f, 1f)
                    lineTo(left + i * width / (p - 1), base - t * amp)
                    i += 2
                }
                lineTo(left + width, base)
                close()
            }
            val color = lerp(SpectrumAfter, Rc.accent, d)
            drawPath(path, Rc.bg) // esconde as linhas de trás
            drawPath(path, color.copy(alpha = 0.10f * (1f - d) + 0.02f))
            drawPath(path, color.copy(alpha = 1f - 0.75f * d), style = Stroke(width = (1.6f - 0.8f * d) * density))
        }
        val label = TextStyle(fontSize = 9.sp, color = Rc.muted)
        for ((f, t) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
            val x = (ln(f / SpectrumFeed.MIN_HZ) / ln(SpectrumFeed.MAX_HZ / SpectrumFeed.MIN_HZ)).toFloat() * w
            drawText(measurer, t, Offset(x + 2f, h - 12.dp.toPx()), label)
        }
    }
}

/** Espectrograma: tempo descendo, frequência na horizontal, cor = nível. */
@Composable
private fun Spectrogram(history: SpectrumHistory, tick: () -> Int) {
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        tick()
        drawImage(
            history.image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(SpectrumFeed.POINTS, SPECTROGRAM_ROWS),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = FilterQuality.Low,
        )
        frequencyGrid(measurer, FULL_TOP_DB, FULL_BOTTOM_DB, dbLines = false)
    }
}

/** Nível de cada lado (RMS e pico do som que sai) e correlação estéreo, num cartão. */
@Composable
private fun LevelMeters(frame: () -> SpectrumFeed.Frame?) {
    RCard(padding = 14.dp, spacing = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nível na saída", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            InfoButton(Infos.ANALYZER_LEVELS, size = 15.dp)
        }
        LevelCanvas(frame)
        Text(
            "Barra = média (RMS), traço = pico, em dBFS. C = correlação estéreo: +1 mono, perto de 0 bem aberto, negativo = fase invertida.",
            style = MaterialTheme.typography.labelSmall,
            color = Rc.muted,
        )
    }
}

/** Barras E/D (RMS e pico, dBFS) e correlação estéreo (C). */
@Composable
internal fun LevelCanvas(frame: () -> SpectrumFeed.Frame?) {
    var corr by remember { mutableStateOf(1f) }
    LaunchedEffect(Unit) {
        while (true) {
            corr = ResonareState.stereoCorrelation
            kotlinx.coroutines.delay(100)
        }
    }
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val f = frame()
        val rowH = size.height / 3f
        val labelW = 22.dp.toPx()
        val valueW = 64.dp.toPx()
        val barW = size.width - labelW - valueW
        fun frac(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f)
        val style = TextStyle(fontSize = 10.sp, color = Rc.muted)
        val bar = androidx.compose.ui.geometry.Size(barW, 8.dp.toPx())
        val round = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
        val rows = listOf(
            Triple("E", f?.rmsLeftDb ?: -120f, f?.peakLeftDb ?: -120f),
            Triple("D", f?.rmsRightDb ?: -120f, f?.peakRightDb ?: -120f),
        )
        rows.forEachIndexed { r, (name, rms, peak) ->
            val y = r * rowH + rowH / 2
            drawText(measurer, name, Offset(0f, y - 7.dp.toPx()), style)
            drawRoundRect(Rc.surface2, Offset(labelW, y - 4.dp.toPx()), bar, round)
            val color = if (peak > -1f) Rc.warn else SpectrumAfter
            drawRoundRect(color, Offset(labelW, y - 4.dp.toPx()), bar.copy(width = barW * frac(rms)), round)
            val px = labelW + barW * frac(peak)
            drawLine(Rc.text, Offset(px, y - 6.dp.toPx()), Offset(px, y + 6.dp.toPx()), strokeWidth = 2.dp.toPx())
            drawText(measurer, if (f == null) "—" else "${dbReadout(rms)} / ${dbReadout(peak)}", Offset(labelW + barW + 6.dp.toPx(), y - 7.dp.toPx()), style)
        }
        // Correlação: -1 (fase invertida) a +1 (mono).
        val y = 2 * rowH + rowH / 2
        drawText(measurer, "C", Offset(0f, y - 7.dp.toPx()), style)
        drawRoundRect(Rc.surface2, Offset(labelW, y - 4.dp.toPx()), bar, round)
        val mid = labelW + barW / 2
        val cx = mid + barW / 2 * corr.coerceIn(-1f, 1f)
        drawLine(Rc.outline, Offset(mid, y - 6.dp.toPx()), Offset(mid, y + 6.dp.toPx()), strokeWidth = 1.dp.toPx())
        drawCircle(if (corr < 0f) Rc.error else Rc.accent, radius = 5.dp.toPx(), center = Offset(cx, y))
        drawText(measurer, String.format(Locale.ROOT, "%+.2f", corr).replace('.', ','), Offset(labelW + barW + 6.dp.toPx(), y - 7.dp.toPx()), style)
    }
}

// ------------------------------------------------- monitor nas janelas dos efeitos

/** Liga/desliga o espectro na aba EQ (versão compacta, curva presa no topo). */
@Composable
internal fun AnalyzerQuickToggle(on: Boolean) {
    IconButton(onClick = { updatePrefs { it.copy(onEq = !on) } }, modifier = Modifier.size(36.dp)) {
        Icon(
            RIcons.Spectrum,
            if (on) "Esconder o analisador" else "Mostrar o analisador",
            tint = if (on) SpectrumAfter else Rc.muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Topo da janela de ajuste de um efeito: mini analisador (efeitos de tom) ou
 * nível e correlação (dinâmica e espaço), e o botão "segure para ouvir sem
 * este efeito", que desliga só ele enquanto o dedo está em cima.
 */
@Composable
internal fun EffectMonitor(effect: Effect, eq: dev.aurelio.resonare.audio.EqSettings) {
    val running = captureRunning()
    val prefs by ResonareState.analyzer.collectAsState()
    val frame = rememberSpectrum(enabled = running)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (effect.tonal) {
            val measurer = rememberTextMeasurer()
            Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                frequencyGrid(measurer, FULL_TOP_DB, FULL_BOTTOM_DB, dbLines = false)
                frame.value?.let { drawSpectrum(it, prefs.show, peaks = false, topDb = FULL_TOP_DB, bottomDb = FULL_BOTTOM_DB, strong = true) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (prefs.show.before) LegendDot("Antes", SpectrumBefore)
                if (prefs.show.after) LegendDot("Depois (com tudo)", SpectrumAfter)
            }
        } else {
            LevelCanvas { frame.value }
        }
        if (!running) {
            Text(
                "Ligue o modo captura para ver aqui como o som muda.",
                style = MaterialTheme.typography.labelSmall,
                color = Rc.muted,
            )
        }
        if (effect.hasSwitch && effect.isOn(eq)) HoldToBypass(effect)
    }
}

/** Botão "segure para ouvir sem este efeito". */
@Composable
private fun HoldToBypass(effect: Effect) {
    var holding by remember { mutableStateOf(false) }
    DisposableEffect(effect) {
        onDispose {
            if (holding) ResonareState.heldBypass.value = null
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (holding) Rc.warn else Rc.surface)
            .pointerInput(effect) {
                detectTapGestures(onPress = {
                    holding = true
                    ResonareState.heldBypass.value = { e -> effect.withOn(e, false) }
                    try {
                        tryAwaitRelease()
                    } finally {
                        holding = false
                        ResonareState.heldBypass.value = null
                    }
                })
            }
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (holding) "Sem ${effect.short.lowercase()} · solte para voltar" else "Segure para ouvir sem este efeito",
            style = MaterialTheme.typography.labelLarge,
            color = if (holding) Rc.bg else Rc.text,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun hzReadout(f: Double): String =
    if (f >= 1000) String.format(Locale.ROOT, "%.2f kHz", f / 1000).replace('.', ',') else "${f.roundToInt()} Hz"

private fun dbReadout(db: Float): String = if (db <= -119f) "—" else "${db.roundToInt()} dB"

private fun fmtOne(v: Float) = String.format(Locale.ROOT, "%.1f", v).replace('.', ',')
