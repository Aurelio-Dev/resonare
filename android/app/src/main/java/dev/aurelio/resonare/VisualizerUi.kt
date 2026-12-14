package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.audio.History3d
import dev.aurelio.resonare.audio.Needle
import dev.aurelio.resonare.audio.PeakHold
import dev.aurelio.resonare.audio.SpectrumFeed
import dev.aurelio.resonare.audio.VisualMath
import dev.aurelio.resonare.settings.AnalyzerView
import dev.aurelio.resonare.settings.BarStyle
import dev.aurelio.resonare.settings.Camera3d
import dev.aurelio.resonare.settings.VisualPrefs
import dev.aurelio.resonare.settings.VuScale
import dev.aurelio.resonare.settings.VuShow
import dev.aurelio.resonare.settings.WaveLines
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// Estilos do grupo "Visualizar" do analisador: onda, barras, 3D e ponteiros.
// Todos desenham a partir do SpectrumFeed (só roda com a tela visível).

internal val WaveLeft get() = Rc.accent
internal val WaveRight get() = Rc.cyan

/** Faixa de nível das barras e do 3D (escala do analisador). */
private const val BARS_TOP_DB = -10f
private const val BARS_BOTTOM_DB = -80f

private const val COLS_3D = 20
private const val ROWS_3D = 14

internal fun updateVisual(change: (VisualPrefs) -> VisualPrefs) =
    ResonareState.analyzer.update { it.copy(visual = change(it.visual)) }

/**
 * Pede a forma de onda ao SpectrumFeed enquanto [enabled] ([frames] amostras
 * por lado; o pedido mais recente vale). Quem chama também precisa estar com
 * o feed ligado (rememberSpectrum).
 */
@Composable
internal fun rememberWaveRequest(frames: Int, after: Boolean, enabled: Boolean) {
    val request = remember { SpectrumFeed.WaveRequest(frames, after) }
    request.frames = frames
    request.after = after
    DisposableEffect(enabled) {
        if (enabled) SpectrumFeed.addWaveRequest(request)
        onDispose { SpectrumFeed.removeWaveRequest(request) }
    }
}

/** Amostras por lado que a onda precisa (a janela e uma folga para o "trigger"). */
internal fun waveFramesFor(prefs: VisualPrefs, sampleRate: Int): Int {
    val window = prefs.waveMs * sampleRate / 1000
    return (window * 3 / 2).coerceIn(256, SpectrumFeed.MAX_WAVE_FRAMES)
}

/** Amostras para a correlação dos ponteiros (~40 ms a 48 kHz). */
internal const val VU_WAVE_FRAMES = 2048

/** Um dos estilos do grupo "Visualizar", ocupando a área toda. */
@Composable
internal fun VisualCanvas(
    view: AnalyzerView,
    frame: () -> SpectrumFeed.Frame?,
    tick: () -> Int,
    prefs: VisualPrefs,
    background: Color,
    modifier: Modifier = Modifier,
) {
    when (view) {
        AnalyzerView.WAVE -> WaveView(frame, prefs, modifier)
        AnalyzerView.BARS -> BarsView(frame, tick, prefs, modifier)
        AnalyzerView.BARS_3D -> Bars3dView(frame, tick, prefs, background, modifier)
        AnalyzerView.VU -> VuView(frame, tick, prefs, modifier)
        else -> Unit
    }
}

// ---------------------------------------------------------------------- onda

/** Ganho automático da onda: a música baixa também aparece grande. */
private class AutoGain {
    var peak = 0.3f

    fun update(left: FloatArray, right: FloatArray, from: Int, to: Int): Float {
        var m = 0f
        for (i in from until to) m = max(m, max(abs(left[i]), abs(right[i])))
        // Sobe na hora, desce devagar (sem "respirar" a cada batida).
        peak = if (m > peak) m else peak * 0.97f + m * 0.03f
        return 0.9f / peak.coerceAtLeast(0.02f)
    }
}

@Composable
private fun WaveView(frame: () -> SpectrumFeed.Frame?, prefs: VisualPrefs, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val gain = remember { AutoGain() }
    val buf = remember { Array(2) { FloatArray(512) } }
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val wave = frame()?.wave
        val label = TextStyle(fontSize = 11.sp, color = Rc.muted, fontWeight = FontWeight.Medium)
        if (wave == null) {
            if (prefs.waveLines == WaveLines.SEPARATE) {
                drawLine(Rc.outline, Offset(0f, h / 4), Offset(w, h / 4), 1.dp.toPx())
                drawLine(Rc.outline, Offset(0f, h * 3 / 4), Offset(w, h * 3 / 4), 1.dp.toPx())
            } else {
                drawLine(Rc.outline, Offset(0f, h / 2), Offset(w, h / 2), 1.dp.toPx())
            }
            return@Canvas
        }
        val l = wave.left
        val r = wave.right
        val window = (prefs.waveMs * wave.sampleRate / 1000).coerceIn(64, l.size)
        val start = VisualMath.triggerStart(l, r, window, wave.sampleRate)
        val g = gain.update(l, r, start, start + window)
        if (prefs.waveLines == WaveLines.XY) {
            drawGoniometer(l, r, start, window, g)
            return@Canvas
        }
        val points = minOf(window, (w / 1.5f).toInt().coerceIn(64, 512))
        VisualMath.decimate(l, start, window, points, buf[0])
        VisualMath.decimate(r, start, window, points, buf[1])
        val levels = listOf(VisualMath.rmsDb(l, start, start + window), VisualMath.rmsDb(r, start, start + window))
        if (prefs.waveLines == WaveLines.SEPARATE) {
            val lane = h / 2
            for (side in 0..1) {
                val top = side * lane
                drawLane(buf[side], points, top + 8.dp.toPx(), lane - 16.dp.toPx(), g, if (side == 0) WaveLeft else WaveRight, fill = true)
                drawTag(measurer, if (side == 0) "E" else "D", if (side == 0) WaveLeft else WaveRight, Offset(10.dp.toPx(), top + 8.dp.toPx()))
                val t = levelText(levels[side])
                val m = measurer.measure(t, label)
                drawText(m, topLeft = Offset(w - m.size.width - 10.dp.toPx(), top + 10.dp.toPx()))
            }
        } else {
            drawLane(buf[1], points, 8.dp.toPx(), h - 16.dp.toPx(), g, WaveRight, fill = false)
            drawLane(buf[0], points, 8.dp.toPx(), h - 16.dp.toPx(), g, WaveLeft, fill = false)
        }
    }
}

/** Uma onda centrada em [top] + [height]/2, com brilho em volta e preenchimento até o centro. */
private fun DrawScope.drawLane(v: FloatArray, n: Int, top: Float, height: Float, gain: Float, color: Color, fill: Boolean) {
    val w = size.width
    val cy = top + height / 2
    val amp = height / 2
    drawLine(Rc.outline, Offset(0f, cy), Offset(w, cy), 1.dp.toPx())
    val path = Path()
    for (i in 0 until n) {
        val x = i * w / (n - 1)
        val y = cy - (v[i] * gain).coerceIn(-1f, 1f) * amp
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    if (fill) {
        val area = Path().apply {
            addPath(path)
            lineTo(w, cy)
            lineTo(0f, cy)
            close()
        }
        drawPath(
            area,
            Brush.verticalGradient(
                0f to color.copy(alpha = 0.28f),
                0.5f to color.copy(alpha = 0.04f),
                1f to color.copy(alpha = 0.28f),
                startY = top,
                endY = top + height,
            ),
        )
    }
    drawPath(path, color.copy(alpha = 0.22f), style = Stroke(width = 7.dp.toPx(), join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
}

/**
 * Estéreo X-Y (goniômetro): som no meio (mono) desenha uma linha em pé;
 * som aberto vira uma nuvem; linha deitada = fase invertida.
 */
private fun DrawScope.drawGoniometer(l: FloatArray, r: FloatArray, start: Int, window: Int, gain: Float) {
    val c = center
    val radius = minOf(size.width, size.height) / 2 - 12.dp.toPx()
    // Eixos: M (meio, em pé), S (lados, deitado) e os de cada lado (diagonais).
    drawLine(Rc.outline, Offset(c.x, c.y - radius), Offset(c.x, c.y + radius), 1.dp.toPx())
    drawLine(Rc.outline, Offset(c.x - radius, c.y), Offset(c.x + radius, c.y), 1.dp.toPx())
    val d = radius * 0.7071f
    drawLine(Rc.outline.copy(alpha = 0.6f), Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), 1.dp.toPx())
    drawLine(Rc.outline.copy(alpha = 0.6f), Offset(c.x + d, c.y - d), Offset(c.x - d, c.y + d), 1.dp.toPx())
    val path = Path()
    val k = radius * gain * 0.7071f
    val step = (window / 1200).coerceAtLeast(1)
    var i = start
    var first = true
    while (i < start + window) {
        val x = c.x + ((r[i] - l[i]) * k).coerceIn(-radius, radius)
        val y = c.y - ((l[i] + r[i]) * k).coerceIn(-radius, radius)
        if (first) path.moveTo(x, y) else path.lineTo(x, y)
        first = false
        i += step
    }
    drawPath(path, Brush.linearGradient(listOf(WaveLeft, WaveRight), Offset(c.x - radius, 0f), Offset(c.x + radius, 0f)), alpha = 0.75f, style = Stroke(width = 1.4f.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.drawTag(measurer: TextMeasurer, text: String, color: Color, at: Offset) {
    val m = measurer.measure(text, TextStyle(fontSize = 12.sp, color = color, fontWeight = FontWeight.SemiBold))
    drawRoundRect(
        Rc.surface2,
        topLeft = at,
        size = Size(m.size.width + 16.dp.toPx(), m.size.height + 4.dp.toPx()),
        cornerRadius = CornerRadius(8.dp.toPx()),
    )
    drawText(m, topLeft = Offset(at.x + 8.dp.toPx(), at.y + 2.dp.toPx()))
}

private fun levelText(db: Float): String =
    if (db <= -119f) "—" else String.format(Locale.ROOT, "%.1f dB", db).replace('.', ',').replace("-", "−")

// -------------------------------------------------------------------- barras

private fun barsOf(f: SpectrumFeed.Frame, after: Boolean, count: Int, out: FloatArray): FloatArray {
    val src = if (after && f.hasAfter) f.after else if (!after && f.hasBefore) f.before else if (f.hasAfter) f.after else f.before
    VisualMath.bars(src, SpectrumFeed.MIN_HZ, SpectrumFeed.MAX_HZ, count, out = out)
    for (i in out.indices) out[i] = VisualMath.unit(out[i], BARS_BOTTOM_DB, BARS_TOP_DB)
    return out
}

private class BarsState(val count: Int) {
    val values = FloatArray(count)
    val peaks = PeakHold(count)
    var lastSerial = -1L
    var lastNanos = 0L
}

@Composable
private fun BarsView(frame: () -> SpectrumFeed.Frame?, tick: () -> Int, prefs: VisualPrefs, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val state = remember(prefs.barCount) { BarsState(prefs.barCount) }
    Canvas(modifier.fillMaxSize()) {
        tick()
        val f = frame()
        if (f != null && f.serial != state.lastSerial) {
            val now = System.nanoTime()
            val dt = if (state.lastNanos == 0L) 0.033f else ((now - state.lastNanos) / 1e9f).coerceIn(0f, 0.2f)
            state.lastNanos = now
            state.lastSerial = f.serial
            barsOf(f, prefs.after, state.count, state.values)
            state.peaks.update(state.values, dt)
        }
        val labelH = 16.dp.toPx()
        val pad = 14.dp.toPx()
        val w = size.width - 2 * pad
        val base = (size.height - labelH) * 0.80f
        val height = base - 12.dp.toPx()
        val n = state.count
        val gap = if (n > 64) 1.dp.toPx() else 2.5f.dp.toPx()
        val bw = (w - gap * (n - 1)) / n
        // No Retrô as barras são de fósforo puro (o âmbar fica para os picos).
        val top = if (Rc.retro) Rc.accent else Rc.cyan
        val brush = Brush.verticalGradient(listOf(top, Rc.accent), startY = base - height, endY = base)
        val reflect = Brush.verticalGradient(listOf(Rc.accent.copy(alpha = 0.35f), Rc.accent.copy(alpha = 0f)), startY = base, endY = base + height * 0.3f)
        // Linhas de referência.
        for (q in 1..3) {
            val y = base - height * q / 4f
            drawLine(Rc.outline, Offset(pad, y), Offset(pad + w, y), 1.dp.toPx())
        }
        when (prefs.barStyle) {
            BarStyle.BARS -> for (i in 0 until n) {
                val x = pad + i * (bw + gap)
                val bh = state.values[i] * height
                if (bh > 0.5f) {
                    drawRoundRect(brush, Offset(x, base - bh), Size(bw, bh), CornerRadius(minOf(bw / 2, 3.dp.toPx())))
                    drawRect(reflect, Offset(x, base + 3.dp.toPx()), Size(bw, bh * 0.28f))
                }
            }
            BarStyle.BLOCKS -> {
                val seg = 6.dp.toPx()
                val sgap = 2.dp.toPx()
                val total = (height / (seg + sgap)).toInt()
                for (i in 0 until n) {
                    val x = pad + i * (bw + gap)
                    val lit = (state.values[i] * total).roundToInt()
                    for (s in 0 until total) {
                        val y = base - (s + 1) * (seg + sgap) + sgap
                        val on = s < lit
                        val c = when {
                            Rc.retro -> if (on) Rc.accent else Rc.ghost
                            on -> lerp(Rc.accent, Rc.cyan, s / total.toFloat())
                            else -> Rc.surface2.copy(alpha = 0.6f)
                        }
                        drawRect(c, Offset(x, y), Size(bw, seg))
                    }
                }
            }
            BarStyle.LINE -> {
                val path = Path()
                for (i in 0 until n) {
                    val x = pad + i * (bw + gap) + bw / 2
                    val y = base - state.values[i] * height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val area = Path().apply {
                    addPath(path)
                    lineTo(pad + w - bw / 2, base)
                    lineTo(pad + bw / 2, base)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(Rc.cyan.copy(alpha = 0.40f), Rc.accent.copy(alpha = 0.05f)), startY = base - height, endY = base))
                drawPath(path, Rc.cyan.copy(alpha = 0.25f), style = Stroke(width = 7.dp.toPx(), join = StrokeJoin.Round))
                drawPath(path, Rc.cyan, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
            }
        }
        if (prefs.barPeaks && prefs.barStyle != BarStyle.LINE) {
            for (i in 0 until n) {
                val p = state.peaks.peaks[i]
                if (p <= 0.01f) continue
                val x = pad + i * (bw + gap)
                drawRect(if (Rc.retro) Rc.cyan else Rc.text.copy(alpha = 0.85f), Offset(x, base - p * height - 4.dp.toPx()), Size(bw, 2.dp.toPx()))
            }
        }
        // Frequências embaixo (a mesma escala log das barras: 30 Hz a 16 kHz).
        val style = TextStyle(fontSize = 10.sp, color = Rc.muted, fontWeight = FontWeight.Medium)
        for ((hz, t) in listOf(30.0 to "30", 100.0 to "100", 300.0 to "300", 1000.0 to "1k", 3000.0 to "3k", 10000.0 to "10k")) {
            val x = pad + (ln(hz / 30.0) / ln(16000.0 / 30.0)).toFloat() * w
            val m = measurer.measure(t, style)
            drawText(m, topLeft = Offset((x - m.size.width / 2).coerceIn(4f, size.width - m.size.width - 4f), size.height - labelH))
        }
    }
}

// ------------------------------------------------------------------------ 3D

private class Scene3dState {
    val history = History3d(COLS_3D, ROWS_3D)
    val row = FloatArray(COLS_3D)
    var lastSerial = -1L
    var lastNanos = 0L
    var yawDrag = 0f
    var zoom = 1f
    // Ordem de desenho (do fundo para a frente), refeita a cada quadro.
    val order = IntArray(COLS_3D * ROWS_3D)
    val depth = FloatArray(COLS_3D * ROWS_3D)
    val path = Path()
}

/**
 * Campo de barras em perspectiva: graves à esquerda, agudos à direita, e o som
 * que passou indo para o fundo. Arrastar gira, pinça aproxima.
 */
@Composable
private fun Bars3dView(frame: () -> SpectrumFeed.Frame?, tick: () -> Int, prefs: VisualPrefs, background: Color, modifier: Modifier) {
    val state = remember { Scene3dState() }
    val measurer = rememberTextMeasurer()
    var gestureTick by remember { mutableIntStateOf(0) }
    Canvas(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    state.yawDrag = (state.yawDrag + pan.x / size.width * 120f).coerceIn(-75f, 75f)
                    state.zoom = (state.zoom * zoom).coerceIn(0.6f, 2.2f)
                    gestureTick++
                }
            },
    ) {
        tick()
        gestureTick
        val f = frame()
        val now = System.nanoTime()
        if (f != null && f.serial != state.lastSerial) {
            val dt = if (state.lastNanos == 0L) 0.033f else ((now - state.lastNanos) / 1e9f).coerceIn(0f, 0.2f)
            state.lastNanos = now
            state.lastSerial = f.serial
            barsOf(f, prefs.after, COLS_3D, state.row)
            state.history.push(state.row, dt, prefs.depthSeconds / ROWS_3D)
        }
        // Câmera (unidades de um desenho de 380 x 330, depois escalado).
        val (camH, baseYaw) = when (prefs.camera) {
            Camera3d.FRONT -> 330f to 0f
            Camera3d.TOP -> 620f to 0f
            Camera3d.ORBIT -> 455f to (sin(now / 1e9 * 0.35) * 32.0).toFloat()
        }
        val yaw = ((baseYaw + state.yawDrag) * PI / 180).toFloat()
        val cs = cos(yaw)
        val sn = sin(yaw)
        val focal = 280f
        val horizon = 300f - camH
        val bw = 11f
        val gap = 4.5f
        val dZ = 24f
        val dep = 16f
        val hMax = 120f
        val totalW = COLS_3D * bw + (COLS_3D - 1) * gap
        val zc = ROWS_3D * dZ / 2
        val scale = minOf(size.width / 380f, size.height / 330f) * state.zoom
        val ox = size.width / 2
        val oy = (size.height - 330f * scale) / 2 + (1 - state.zoom) * 60f * scale
        // Ponto 3D -> tela. Gira em volta do centro do campo e põe a câmera em z = -focal.
        fun px(x: Float, z: Float): Float {
            val xr = x * cs - (z - zc) * sn
            val zr = x * sn + (z - zc) * cs + zc + focal
            return ox + xr * (focal / zr) * scale
        }
        fun py(x: Float, y: Float, z: Float): Float {
            val zr = x * sn + (z - zc) * cs + zc + focal
            return oy + (horizon + (camH - y) * (focal / zr)) * scale
        }
        // Chão.
        for (k in 0..ROWS_3D step 2) {
            val z = k * dZ
            drawLine(
                Rc.outline,
                Offset(px(-totalW / 2 - 8, z), py(-totalW / 2 - 8, 0f, z)),
                Offset(px(totalW / 2 + 8, z), py(totalW / 2 + 8, 0f, z)),
                1.dp.toPx(),
            )
        }
        // Ordem: do mais longe para o mais perto da câmera.
        val n = COLS_3D * ROWS_3D
        for (i in 0 until n) {
            val c = i % COLS_3D
            val k = i / COLS_3D
            val x = -totalW / 2 + c * (bw + gap) + bw / 2
            val z = k * dZ + dep / 2
            state.depth[i] = x * sn + (z - zc) * cs
            state.order[i] = i
        }
        val sorted = state.order.sortedByDescending { state.depth[it] }
        val p = state.path
        fun face(x0: Float, z0: Float, x1: Float, z1: Float, h: Float, color: Color) {
            p.reset()
            p.moveTo(px(x0, z0), py(x0, 0f, z0))
            p.lineTo(px(x1, z1), py(x1, 0f, z1))
            p.lineTo(px(x1, z1), py(x1, h, z1))
            p.lineTo(px(x0, z0), py(x0, h, z0))
            p.close()
            drawPath(p, color)
        }
        for (i in sorted) {
            val c = i % COLS_3D
            val k = i / COLS_3D
            val v = state.history.row(k)[c]
            val h = (v * hMax).coerceAtLeast(1.5f)
            val x0 = -totalW / 2 + c * (bw + gap)
            val x1 = x0 + bw
            val z0 = k * dZ
            val z1 = z0 + dep
            val fog = k / (ROWS_3D - 1f) * 0.6f
            val base = lerp(lerp(Rc.accent, Rc.cyan, v), background, fog)
            val front = lerp(base, background, 0.18f)
            val side = lerp(base, background, 0.5f)
            val top = lerp(base, Color.White, 0.2f * (1 - fog))
            // Centro da barra no espaço da câmera, para saber que lados aparecem.
            val cx = (x0 + x1) / 2
            val cz = (z0 + z1) / 2
            fun visible(nx: Float, nz: Float, fx: Float, fz: Float): Boolean {
                val nxr = nx * cs - nz * sn
                val nzr = nx * sn + nz * cs
                val xr = fx * cs - (fz - zc) * sn
                val zr = fx * sn + (fz - zc) * cs + zc + focal
                return nxr * xr + nzr * zr < 0f
            }
            if (visible(-1f, 0f, x0, cz)) face(x0, z1, x0, z0, h, side)
            if (visible(1f, 0f, x1, cz)) face(x1, z0, x1, z1, h, side)
            if (visible(0f, 1f, cx, z1)) face(x1, z1, x0, z1, h, front)
            if (visible(0f, -1f, cx, z0)) face(x0, z0, x1, z0, h, front)
            // Topo.
            p.reset()
            p.moveTo(px(x0, z0), py(x0, h, z0))
            p.lineTo(px(x1, z0), py(x1, h, z0))
            p.lineTo(px(x1, z1), py(x1, h, z1))
            p.lineTo(px(x0, z1), py(x0, h, z1))
            p.close()
            drawPath(p, top)
        }
        val style = TextStyle(fontSize = 10.sp, color = Rc.muted, fontWeight = FontWeight.Medium)
        drawText(measurer, "graves", Offset(12.dp.toPx(), size.height - 16.dp.toPx()), style)
        val ag = measurer.measure("agudos", style)
        drawText(ag, topLeft = Offset(size.width - ag.size.width - 12.dp.toPx(), size.height - 16.dp.toPx()))
    }
}

// ------------------------------------------------------------------ ponteiros

private class VuState {
    val left = Needle()
    val right = Needle()
    val ledLeft = Needle(tauSeconds = 0.05f, holdSeconds = 2f)
    val ledRight = Needle(tauSeconds = 0.05f, holdSeconds = 2f)
    var peakDb = -120f
    var peakAge = 0f
    var rmsDb = -120f
    var corr = 1f
    var lastSerial = -1L
    var lastNanos = 0L
}

/** Leituras embaixo dos ponteiros. */
private class VuReadout(val peakDb: Float, val rmsDb: Float, val correlation: Float)

@Composable
private fun VuView(frame: () -> SpectrumFeed.Frame?, tick: () -> Int, prefs: VisualPrefs, modifier: Modifier) {
    val state = remember { VuState() }
    val measurer = rememberTextMeasurer()
    var readout by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(prefs)
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            tick()
            val f = frame()
            val p = latest
            val vu = p.vuScale == VuScale.VU
            if (f != null && f.serial != state.lastSerial) {
                val now = System.nanoTime()
                val dt = if (state.lastNanos == 0L) 0.033f else ((now - state.lastNanos) / 1e9f).coerceIn(0f, 0.2f)
                state.lastNanos = now
                state.lastSerial = f.serial
                val after = p.after
                val rl = if (after) f.rmsLeftDb else f.beforeRmsLeftDb
                val rr = if (after) f.rmsRightDb else f.beforeRmsRightDb
                val pk = max(if (after) f.peakLeftDb else f.beforePeakLeftDb, if (after) f.peakRightDb else f.beforePeakRightDb)
                state.left.update(VisualMath.needleFraction(rl, vu), dt)
                state.right.update(VisualMath.needleFraction(rr, vu), dt)
                state.ledLeft.update(VisualMath.unit(rl, -60f, 0f), dt)
                state.ledRight.update(VisualMath.unit(rr, -60f, 0f), dt)
                state.peakAge += dt
                if (pk >= state.peakDb || !p.vuHold || state.peakAge > 2f) {
                    state.peakDb = pk
                    state.peakAge = 0f
                }
                state.rmsDb = state.rmsDb + (((rl + rr) / 2) - state.rmsDb) * 0.2f
                val w = f.wave
                val c = if (w != null) VisualMath.correlation(w.left, w.right) else ResonareState.stereoCorrelation
                state.corr += (c - state.corr) * 0.2f
                readout++
            }
            val showNeedles = p.vuShow.needles
            val showBars = p.vuShow.bars
            val barsH = if (showBars) 64.dp.toPx() else 0f
            val dialH = size.height - barsH - (if (showBars && showNeedles) 10.dp.toPx() else 0f)
            if (showNeedles) {
                val gapX = 12.dp.toPx()
                val dw = (size.width - gapX) / 2
                drawDial(measurer, Offset(0f, 0f), Size(dw, dialH), "E", WaveLeft, state.left, vu, p.vuHold)
                drawDial(measurer, Offset(dw + gapX, 0f), Size(dw, dialH), "D", WaveRight, state.right, vu, p.vuHold)
            }
            if (showBars) {
                val top = if (showNeedles) size.height - barsH else (size.height - barsH) / 2
                drawLeds(measurer, top, "E", WaveLeft, state.ledLeft, p.vuHold)
                drawLeds(measurer, top + 22.dp.toPx(), "D", WaveRight, state.ledRight, p.vuHold)
                val style = TextStyle(fontSize = 9.sp, color = Rc.muted)
                val x0 = 26.dp.toPx()
                val bw = size.width - x0
                for ((db, t) in listOf(-60 to "−60", -40 to "−40", -20 to "−20", -10 to "−10", -6 to "−6", -3 to "−3", 0 to "0")) {
                    val m = measurer.measure(t, style)
                    val x = x0 + bw * (db + 60) / 60f
                    drawText(m, topLeft = Offset((x - m.size.width / 2).coerceIn(x0, size.width - m.size.width), top + 44.dp.toPx()))
                }
            }
        }
        // Pico, média e correlação (relidos a cada quadro novo).
        val stats = remember(readout) { VuReadout(state.peakDb, state.rmsDb, state.corr) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("Pico", dbStat(stats.peakDb), Rc.text, Modifier.weight(1f))
            Stat("Média (RMS)", dbStat(stats.rmsDb), Rc.text, Modifier.weight(1f))
            Stat(
                "Correlação",
                String.format(Locale.ROOT, "%+.2f", stats.correlation).replace('.', ',').replace("-", "−"),
                if (stats.correlation < 0f) Rc.error else Rc.cyan,
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Rc.surface2)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Rc.muted, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

private fun dbStat(db: Float) = if (db <= -119f) "—" else levelText(db)

/** Um ponteiro de VU com escala, zona laranja no topo e marca de pico. */
private fun DrawScope.drawDial(
    measurer: TextMeasurer,
    at: Offset,
    box: Size,
    label: String,
    color: Color,
    needle: Needle,
    vu: Boolean,
    hold: Boolean,
) {
    drawRoundRect(Rc.surface2, at, box, CornerRadius(18.dp.toPx()))
    val half = 48f
    val cx = at.x + box.width / 2
    val cy = at.y + box.height - 18.dp.toPx()
    val radius = minOf(box.width * 0.42f, (box.height - 34.dp.toPx()) / 0.95f)
    fun angle(fr: Float) = ((-half + 2 * half * fr) * PI / 180).toFloat()
    fun point(fr: Float, r: Float) = Offset(cx + r * sin(angle(fr)), cy - r * cos(angle(fr)))
    val start = -90f - half
    val arcBox = Size(radius * 2, radius * 2)
    val arcAt = Offset(cx - radius, cy - radius)
    val zero = if (vu) VisualMath.needleFraction(VisualMath.VU_REFERENCE_DBFS, true) else VisualMath.needleFraction(-6f, false)
    drawArc(Rc.outline, start, 2 * half * zero, false, arcAt, arcBox, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    drawArc(Rc.warn, start + 2 * half * zero, 2 * half * (1 - zero), false, arcAt, arcBox, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    val inner = radius - 14.dp.toPx()
    if (needle.value > 0.002f) {
        drawArc(
            color.copy(alpha = 0.85f), start, 2 * half * needle.value, false,
            Offset(cx - inner, cy - inner), Size(inner * 2, inner * 2), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    val marks = if (vu) listOf(-20f, -10f, -7f, -5f, -3f, -2f, -1f, 0f, 1f, 2f, 3f) else listOf(-60f, -50f, -40f, -30f, -20f, -12f, -6f, -3f, 0f)
    val labels = if (vu) mapOf(-20f to "−20", -10f to "−10", -5f to "−5", -3f to "−3", 0f to "0", 3f to "+3") else mapOf(-60f to "−60", -40f to "−40", -20f to "−20", -6f to "−6", 0f to "0")
    val ls = TextStyle(fontSize = 9.sp, color = Rc.muted, fontWeight = FontWeight.Medium)
    for (m in marks) {
        val fr = if (vu) VisualMath.needleFraction(m + VisualMath.VU_REFERENCE_DBFS, true) else VisualMath.needleFraction(m, false)
        val major = labels.containsKey(m)
        val hot = fr > zero + 1e-3f
        drawLine(if (hot) Rc.warn else Rc.muted, point(fr, radius + 1), point(fr, radius - (if (major) 9 else 5).dp.toPx()), 1.5f.dp.toPx(), StrokeCap.Round)
        labels[m]?.let { t ->
            val tm = measurer.measure(t, ls.copy(color = if (hot || (vu && m > 0)) Rc.warn else Rc.muted))
            val pt = point(fr, radius + 11.dp.toPx())
            drawText(tm, topLeft = Offset(pt.x - tm.size.width / 2, pt.y - tm.size.height / 2))
        }
    }
    if (hold && needle.peak > needle.value + 0.01f) {
        drawLine(Rc.text.copy(alpha = 0.5f), point(needle.peak, radius - 2.dp.toPx()), point(needle.peak, radius - 12.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
    val tip = point(needle.value, radius - 2.dp.toPx())
    drawLine(color.copy(alpha = 0.25f), Offset(cx, cy), tip, 7.dp.toPx(), StrokeCap.Round)
    drawLine(Rc.text, Offset(cx, cy), tip, 2.dp.toPx(), StrokeCap.Round)
    drawCircle(color, 6.dp.toPx(), Offset(cx, cy))
    val lm = measurer.measure(label, TextStyle(fontSize = 13.sp, color = color, fontWeight = FontWeight.Bold))
    drawText(lm, topLeft = Offset(at.x + 14.dp.toPx(), at.y + box.height - lm.size.height - 10.dp.toPx()))
    val units = if (vu) "VU" else "dB"
    val vm = measurer.measure(units, TextStyle(fontSize = 10.sp, color = Rc.muted, fontWeight = FontWeight.Medium))
    drawText(vm, topLeft = Offset(at.x + box.width - vm.size.width - 14.dp.toPx(), at.y + box.height - vm.size.height - 10.dp.toPx()))
}

/** Barra de LEDs de -60 a 0 dBFS (laranja nos últimos 4). */
private fun DrawScope.drawLeds(measurer: TextMeasurer, top: Float, label: String, color: Color, level: Needle, hold: Boolean) {
    val x0 = 26.dp.toPx()
    val w = size.width - x0
    val n = 40
    val gap = 2.dp.toPx()
    val sw = (w - gap * (n - 1)) / n
    val h = 12.dp.toPx()
    val lit = (level.value * n).roundToInt()
    val peak = ((level.peak * n).roundToInt() - 1).coerceIn(-1, n - 1)
    drawText(measurer, label, Offset(4.dp.toPx(), top - 2.dp.toPx()), TextStyle(fontSize = 12.sp, color = color, fontWeight = FontWeight.Bold))
    for (i in 0 until n) {
        val hot = i >= n - 4
        val on = i < lit || (hold && i == peak)
        val c = when {
            !on -> Rc.surface2
            hot -> Rc.warn
            else -> color.copy(alpha = 0.55f + 0.45f * i / n)
        }
        drawRoundRect(c, Offset(x0 + i * (sw + gap), top), Size(sw, h), CornerRadius(1.5f.dp.toPx()))
    }
}

// ------------------------------------------------------------------- opções

/** Ajustes do estilo do grupo "Visualizar" escolhido. */
@Composable
internal fun VisualOptions(view: AnalyzerView, prefs: VisualPrefs) {
    RCard(padding = 16.dp, spacing = 10.dp) {
        when (view) {
            AnalyzerView.WAVE -> {
                OptionLabel("Linhas")
                ChoiceRow(WaveLines.entries.map { it.label }, prefs.waveLines.ordinal) { i -> updateVisual { it.copy(waveLines = WaveLines.entries[i]) } }
                SideChoice(prefs)
                SliderRow("Tempo na tela", "${prefs.waveMs} ms", prefs.waveMs.toFloat(), VisualPrefs.MIN_WAVE_MS.toFloat(), VisualPrefs.MAX_WAVE_MS.toFloat()) { v ->
                    updateVisual { it.copy(waveMs = (v / 5f).roundToInt() * 5) }
                }
            }
            AnalyzerView.BARS -> {
                OptionLabel("Quantidade de barras")
                ChoiceRow(VisualPrefs.BAR_COUNTS.map { it.toString() }, VisualPrefs.BAR_COUNTS.indexOf(prefs.barCount)) { i ->
                    updateVisual { it.copy(barCount = VisualPrefs.BAR_COUNTS[i]) }
                }
                OptionLabel("Estilo")
                ChoiceRow(BarStyle.entries.map { it.label }, prefs.barStyle.ordinal) { i -> updateVisual { it.copy(barStyle = BarStyle.entries[i]) } }
                SideChoice(prefs)
                SwitchRow("Marcar os picos", "Um tracinho fica no ponto mais alto por um instante", prefs.barPeaks) { on -> updateVisual { it.copy(barPeaks = on) } }
            }
            AnalyzerView.BARS_3D -> {
                OptionLabel("Câmera")
                ChoiceRow(Camera3d.entries.map { it.label }, prefs.camera.ordinal) { i -> updateVisual { it.copy(camera = Camera3d.entries[i]) } }
                SideChoice(prefs)
                SliderRow(
                    "Profundidade",
                    "${fmtSeconds(prefs.depthSeconds)} de música",
                    prefs.depthSeconds,
                    VisualPrefs.MIN_DEPTH_S,
                    VisualPrefs.MAX_DEPTH_S,
                ) { v -> updateVisual { it.copy(depthSeconds = (v * 2).roundToInt() / 2f) } }
            }
            AnalyzerView.VU -> {
                OptionLabel("Mostrar")
                ChoiceRow(VuShow.entries.map { it.label }, prefs.vuShow.ordinal) { i -> updateVisual { it.copy(vuShow = VuShow.entries[i]) } }
                OptionLabel("Escala")
                ChoiceRow(VuScale.entries.map { it.label }, prefs.vuScale.ordinal) { i -> updateVisual { it.copy(vuScale = VuScale.entries[i]) } }
                SideChoice(prefs)
                SwitchRow("Segurar o pico", "O ponto mais alto fica marcado por 2 s", prefs.vuHold) { on -> updateVisual { it.copy(vuHold = on) } }
            }
            else -> Unit
        }
        SwitchRow("Manter a tela ligada", "Só enquanto o analisador está aberto", prefs.keepScreenOn) { on -> updateVisual { it.copy(keepScreenOn = on) } }
    }
}

@Composable
private fun OptionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SideChoice(prefs: VisualPrefs) {
    OptionLabel("Som")
    ChoiceRow(listOf("Depois do Resonare", "Antes"), if (prefs.after) 0 else 1) { i -> updateVisual { it.copy(after = i == 0) } }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(title: String, value: String, current: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    var local by remember { mutableFloatStateOf(current) }
    LaunchedEffect(current) { local = current }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = Rc.muted)
        }
        RSlider(value = local, onValueChange = { local = it; onChange(it) }, valueRange = min..max)
    }
}

private fun fmtSeconds(s: Float): String =
    if (s == s.roundToInt().toFloat()) "${s.roundToInt()} s" else String.format(Locale.ROOT, "%.1f s", s).replace('.', ',')

// ---------------------------------------------------------------- mini onda

/**
 * Mini onda do atalho no Início: o som que sai agora, desenhado pequeno.
 * Sem captura, uma linha parada.
 */
@Composable
internal fun MiniWave(frame: () -> SpectrumFeed.Frame?, modifier: Modifier) {
    val gain = remember { AutoGain() }
    val buf = remember { Array(2) { FloatArray(96) } }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val wave = frame()?.wave
        if (wave == null) {
            drawLine(Rc.outline, Offset(0f, h / 2), Offset(w, h / 2), 1.5f.dp.toPx())
            return@Canvas
        }
        val l = wave.left
        val r = wave.right
        val window = minOf(l.size, wave.sampleRate / 50) // 20 ms
        val start = VisualMath.triggerStart(l, r, window, wave.sampleRate)
        val g = gain.update(l, r, start, start + window)
        VisualMath.decimate(l, start, window, 96, buf[0])
        VisualMath.decimate(r, start, window, 96, buf[1])
        for ((side, color) in listOf(1 to WaveRight, 0 to WaveLeft)) {
            val path = Path()
            for (i in 0 until 96) {
                val x = i * w / 95
                val y = h / 2 - (buf[side][i] * g).coerceIn(-1f, 1f) * (h / 2 - 2.dp.toPx())
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, alpha = 0.9f, style = Stroke(width = 1.7f.dp.toPx(), join = StrokeJoin.Round))
        }
        // Esmaece a ponta da esquerda (a onda "entra" no cartão).
        drawRect(Brush.horizontalGradient(0f to Rc.surface, 0.18f to Rc.surface.copy(alpha = 0f), startX = 0f, endX = w))
    }
}
