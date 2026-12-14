package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.audio.EqBand
import dev.aurelio.resonare.audio.EqCurve
import kotlinx.coroutines.launch

// --------------------------------------------------------- escolher o tema

/** Janela "Tema": Padrão ou Retrô, cada um com uma prévia nas próprias cores e fontes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeSheet(onDismiss: () -> Unit) {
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
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tema", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Só muda a aparência. O som e os seus ajustes continuam iguais.", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            }
            AppTheme.entries.forEach { t ->
                ThemeOption(t, selected = Rc.theme == t) { Rc.theme = t }
            }
            PrimaryButton("Pronto", Modifier.fillMaxWidth()) {
                scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
            }
        }
    }
}

@Composable
private fun ThemeOption(theme: AppTheme, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Rc.surface2 else Rc.bg)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) Rc.accent else Rc.outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(22.dp)
                .border(2.dp, if (selected) Rc.accent else Rc.muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(Rc.accent))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(theme.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(theme.description, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
        ThemePreview(theme)
    }
}

/** Miniatura com as cores e a fonte do tema (não do tema atual). */
@Composable
private fun ThemePreview(theme: AppTheme) {
    val p = theme.palette
    val retro = theme == AppTheme.RETRO
    Box(
        Modifier
            .size(112.dp, 76.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(p.bg)
            .border(1.dp, p.outline, RoundedCornerShape(10.dp))
            .padding(8.dp),
    ) {
        Text(
            "Resonare",
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = p.text,
                fontFamily = if (retro) DotoFamily else null,
                shadow = if (retro) Shadow(p.accent.copy(alpha = 0.6f), blurRadius = 10f) else null,
            ),
        )
        Canvas(Modifier.fillMaxWidth().height(38.dp).align(Alignment.BottomStart)) {
            val hs = floatArrayOf(0.8f, 1f, 0.7f, 0.48f, 0.38f, 0.52f, 0.74f, 0.9f, 0.62f)
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (hs.size - 1)) / hs.size
            hs.forEachIndexed { i, h ->
                val x = i * (w + gap)
                if (retro) {
                    // Blocos de LED, com os apagados aparecendo de leve.
                    val seg = 3.dp.toPx()
                    val sg = 1.5f.dp.toPx()
                    val total = ((size.height + sg) / (seg + sg)).toInt()
                    val lit = Math.round(h * total)
                    for (s in 0 until total) {
                        val y = size.height - (s + 1) * (seg + sg) + sg
                        drawRect(if (s < lit) p.accent else p.accent.copy(alpha = 0.13f), Offset(x, y), Size(w, seg))
                    }
                } else {
                    val bh = h * size.height
                    drawRoundRect(p.accent, Offset(x, size.height - bh), Size(w, bh), CornerRadius(2.dp.toPx()))
                }
            }
        }
    }
}

// ------------------------------------------------------- peças do Retrô

/** Botão cromado de fader/slider com a borda acesa. */
@Composable
internal fun ChromeCap(modifier: Modifier = Modifier) {
    Box(
        modifier
            .shadow(6.dp, RoundedCornerShape(3.dp), ambientColor = Rc.accent, spotColor = Rc.accent)
            .clip(RoundedCornerShape(3.dp))
            .background(Rc.chrome())
            .border(1.dp, Rc.accent, RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth(0.6f).height(1.5.dp).background(Rc.chromeText))
    }
}

/** Slider do app: o do Material no Padrão; no Retrô, trilho ciano e botão cromado. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    if (!Rc.retro) {
        Slider(value = value, onValueChange = onValueChange, modifier = modifier, valueRange = valueRange)
        return
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        colors = SliderDefaults.colors(
            thumbColor = Rc.accent,
            activeTrackColor = Rc.accent,
            inactiveTrackColor = Rc.surface2,
        ),
        thumb = { ChromeCap(Modifier.size(14.dp, 26.dp)) },
    )
}

/** Medidor em segmentos (redução, sinal) do Retrô. */
@Composable
internal fun LedMeter(fraction: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.height(8.dp)) {
        val seg = 8.dp.toPx()
        val gap = 2.dp.toPx()
        val n = ((size.width + gap) / (seg + gap)).toInt().coerceAtLeast(1)
        val w = (size.width - gap * (n - 1)) / n
        val lit = Math.round(fraction.coerceIn(0f, 1f) * n)
        for (i in 0 until n) {
            drawRect(if (i < lit) Rc.accent else Rc.ghost, Offset(i * (w + gap), 0f), Size(w, size.height))
        }
    }
}

/** Frequências das colunas do EQ em blocos (as do EQ de 10 bandas). */
private val BLOCK_FREQS = doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
private const val BLOCK_RANGE_DB = 12f
private const val BLOCK_ROWS = 12

/** A curva do EQ como display de blocos de som automotivo (cartão do preset, no Retrô). */
@Composable
internal fun EqBlocks(bands: List<EqBand>, modifier: Modifier = Modifier, height: Dp = 72.dp) {
    val gains = remember(bands) { FloatArray(BLOCK_FREQS.size) { EqCurve.totalDb(bands, BLOCK_FREQS[it]).toFloat() } }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val gap = 6.dp.toPx()
        val sg = 2.dp.toPx()
        val cols = gains.size
        val w = (size.width - gap * (cols - 1)) / cols
        val seg = (size.height - sg * (BLOCK_ROWS - 1)) / BLOCK_ROWS
        gains.forEachIndexed { c, g ->
            val t = ((g + BLOCK_RANGE_DB) / (2 * BLOCK_RANGE_DB)).coerceIn(0f, 1f)
            val lit = Math.round(t * BLOCK_ROWS).coerceAtLeast(1)
            for (r in 0 until BLOCK_ROWS) {
                val y = size.height - (r + 1) * (seg + sg) + sg
                drawRect(if (r < lit) Rc.accent else Rc.ghost, Offset(c * (w + gap), y), Size(w, seg))
            }
        }
    }
}
