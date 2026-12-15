package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.audio.CaptureProcessor
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSaturationSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.SaturationKind
import kotlin.math.pow
import kotlin.math.roundToInt

// Saturação na curva do EQ: os controles da banda (no editor do paramétrico),
// a linha "Saturação na curva" da aba EQ, a janela dela e o desenho na curva.

/** Resumo da linha "Saturação na curva". */
internal fun eqSaturationSummary(eq: EqSettings): String {
    val n = eq.parametric.bands.count { it.enabled && it.saturation > 0f }
    val es = eq.eqSaturation
    return when {
        n == 0 -> "Nenhuma banda com saturação"
        es.dose == 0f -> (if (n == 1) "1 banda" else "$n bandas") + " · dose 0% (desligada)"
        else -> (if (n == 1) "1 banda" else "$n bandas") + " · dose ${pct(es.dose * 100f)}"
    }
}

/** Linha da aba EQ (só no paramétrico): chave liga/desliga e toque abre a janela. */
@Composable
internal fun EqSaturationRow(eq: EqSettings, onOpen: () -> Unit) {
    EffectRow(
        title = "Saturação na curva",
        summary = eqSaturationSummary(eq),
        icon = RIcons.Saturation,
        on = eq.eqSaturation.enabled,
        info = Infos.EQ_SATURATION,
        captureOnly = true,
        onToggle = { on -> updateEq { it.copy(eqSaturation = it.eqSaturation.copy(enabled = on)) } },
        onClick = onOpen,
    )
}

/** Saturação da banda escolhida, no editor do paramétrico. */
@Composable
internal fun BandSaturationControls(b: ParametricBand, settings: EqSaturationSettings, onChange: (ParametricBand) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Saturação", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        InfoButton(Infos.EQ_SATURATION, size = 15.dp)
    }
    ValueSlider("Saturação", b.saturation * 100f, 0f, 100f, 5f, { if (it == 0f) "Sem" else pct(it) }) {
        onChange(b.copy(saturation = it / 100f))
    }
    if (b.saturation > 0f) {
        ChoiceRow(SaturationKind.entries.map { it.label }, b.saturationKind.ordinal) { i ->
            onChange(b.copy(saturationKind = SaturationKind.entries[i]))
        }
        val hint = when {
            !settings.enabled -> "A saturação na curva está desligada (chave logo abaixo do editor)."
            settings.dose == 0f -> "A dose geral está em 0%: a saturação está guardada, mas sem efeito."
            !b.enabled -> "A banda está desligada: a saturação volta quando ligar."
            b.saturationKind == SaturationKind.TUBE -> "Válvula: harmônicos pares, calor e corpo só nesta faixa."
            else -> "Fita: harmônicos ímpares e compressão suave, arredonda os picos desta faixa."
        }
        Text(hint, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
    } else {
        Text(
            "Esquenta só a faixa desta banda, mesmo com o ganho em 0 dB. Só no modo captura.",
            style = MaterialTheme.typography.bodySmall,
            color = Rc.muted,
        )
    }
}

/** Janela "Saturação na curva": medidor por banda, dose geral, mistura e avançado. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EqSaturationSheet(onDismiss: () -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val es = eq.eqSaturation
    fun update(n: EqSaturationSettings) = updateEq { it.copy(eqSaturation = n) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBox(RIcons.Saturation, on = es.enabled, size = 44.dp, color = Rc.saturation)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Saturação na curva", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        InfoButton(Infos.EQ_SATURATION)
                    }
                    Text("Só no modo captura", style = MaterialTheme.typography.bodySmall, color = Rc.warn)
                }
                Switch(checked = es.enabled, onCheckedChange = { on -> update(es.copy(enabled = on)) })
            }
            ComboRows(dev.aurelio.resonare.audio.ComboPart.EQ_SATURATION)
            Note("No Spotify (modo sessão) a curva do EQ continua valendo, mas sem a saturação.", Rc.warn)
            if (eq.eqMode != EqMode.PARAMETRIC) {
                Note("A saturação só existe no EQ paramétrico. Troque para \"Paramétrico\" na aba EQ.", Rc.muted)
            }
            SaturationMeters(eq)
            ValueSlider("Dose geral", es.dose * 100f, 0f, EqSaturationSettings.MAX_DOSE * 100f, 5f, { pct(it) }) {
                update(es.copy(dose = it / 100f))
            }
            Text(
                "Multiplica a saturação de todas as bandas. Em 0% desliga sem perder o que foi ajustado em cada banda.",
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
            )
            ValueSlider("Mistura", es.mix * 100f, 0f, 100f, 5f, { pct(it) }) { update(es.copy(mix = it / 100f)) }
            LabeledSwitch("Compensar volume", es.autoGain) { update(es.copy(autoGain = it)) }
            Text(
                "Mantém o volume parecido quando a saturação sobe. Desligado, a faixa saturada fica um pouco mais alta.",
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
            )
            Advanced("Qualidade (sobreamostragem ${es.oversampling}x) · harmônicos pares e ímpares · antes ou depois do ganho da banda") {
                Text("Qualidade", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                ChoiceRow(EqSaturationSettings.OVERSAMPLING.map { "${it}x" }, EqSaturationSettings.OVERSAMPLING.indexOf(es.oversampling).coerceAtLeast(0)) { i ->
                    update(es.copy(oversampling = EqSaturationSettings.OVERSAMPLING[i]))
                }
                Text(
                    "4x tem menos ruído nos agudos (aliasing) e gasta um pouco mais de bateria.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
                ValueSlider("Harmônicos", es.character * 100f, -100f, 100f, 5f, { v ->
                    when {
                        v == 0f -> "Do tipo"
                        v > 0f -> "+" + pct(v) + " pares"
                        else -> pct(-v) + " ímpares"
                    }
                }) { update(es.copy(character = it / 100f)) }
                Text(
                    "Para a direita, mais pares (quente); para a esquerda, mais ímpares (áspero). Vale para todas as bandas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
                LabeledSwitch("Saturar antes do ganho da banda", es.beforeGain) { update(es.copy(beforeGain = it)) }
                Text(
                    "Desligado (padrão), um reforço na banda também satura mais, como num aparelho. Ligado, a saturação não muda com o ganho.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
            }
            Text("Fica salvo junto com o preset do EQ.", style = MaterialTheme.typography.labelSmall, color = Rc.muted)
        }
    }
}

/** "Harmônicos criados agora": um medidor por banda com saturação. */
@Composable
private fun SaturationMeters(eq: EqSettings) {
    val running = captureRunning()
    val bands = eq.parametric.bands.withIndex().filter { it.value.enabled && it.value.saturation > 0f }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Harmônicos criados agora", style = MaterialTheme.typography.titleSmall)
        when {
            bands.isEmpty() -> Text(
                "Nenhuma banda com saturação. No editor do paramétrico, escolha uma banda e suba \"Saturação\".",
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
            )
            !running -> Text("Ligue o modo captura para ver os medidores.", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            else -> {
                // O núcleo recebe as bandas na ordem de EqSettings.saturatedBands (as mesmas, na mesma ordem).
                val active = eq.saturatedBands()
                bands.forEach { (i, b) ->
                    val slot = active.indexOf(b).takeIf { it in 0 until CaptureProcessor.SATURATION_BANDS }
                    val db = key(i, slot) { rememberMeter { if (slot == null) -100f else ResonareState.eqSaturationDb[slot] } }
                    val label = "${i + 1}: ${GraphicLayout.hzLabel(b.frequencyHz.toDouble())}"
                    val value = if (db <= -99f || slot == null) "—" else "${db.roundToInt()} dB".replace("-", "−")
                    MeterRow(label, ((db + 80f) / 70f).coerceIn(0f, 1f), value, Rc.saturation)
                }
                Text(
                    "Nível dos harmônicos que cada banda (número: frequência) está criando, em dBFS. Mais alto = mais saturação naquela faixa.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Rc.muted,
                )
            }
        }
    }
}

/**
 * Zonas de saturação na curva do EQ: uma faixa laranja onde a banda satura
 * (mais alta = mais saturação), tracinhos onde nascem os harmônicos (2x, 3x
 * e 4x) e um anel em volta do ponto da banda. [dose] = dose geral (0 a 1,5).
 */
internal fun DrawScope.drawSaturationZones(
    markers: List<ParametricBand>,
    dose: Float,
    color: Color,
    xOf: (Double) -> Float,
    pointY: (Double) -> Float,
) {
    if (dose <= 0f) return
    val w = size.width
    val h = size.height
    markers.forEach { b ->
        if (!b.enabled || b.saturation <= 0f) return@forEach
        val amount = (b.saturation * dose).coerceIn(0f, 1.5f)
        val f = b.frequencyHz.toDouble()
        // Largura da faixa: sino = mais ou menos a largura do Q; prateleiras e cortes = até a ponta.
        val halfOct = (1.0 / b.q.coerceAtLeast(0.3f)).coerceIn(0.25, 2.0) / 2
        val (x0, x1) = when (b.type) {
            FilterType.PEAKING -> xOf(f / 2.0.pow(halfOct)) to xOf(f * 2.0.pow(halfOct))
            FilterType.LOW_SHELF, FilterType.LOW_PASS -> 0f to xOf(f * 1.4)
            FilterType.HIGH_SHELF, FilterType.HIGH_PASS -> xOf(f / 1.4) to w
        }
        val left = x0.coerceIn(0f, w)
        val right = x1.coerceIn(0f, w)
        if (right - left < 2f) return@forEach
        val top = h - h * 0.5f * (amount / 1.5f).coerceIn(0.08f, 1f)
        drawRoundRect(
            Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), color.copy(alpha = 0.04f)), top, h),
            topLeft = Offset(left, top),
            size = Size(right - left, h - top),
            cornerRadius = CornerRadius(6.dp.toPx()),
        )
        // Harmônicos: tracinhos em 2x, 3x e 4x (cada vez mais curtos).
        listOf(2.0, 3.0, 4.0).forEachIndexed { k, mult ->
            val hz = f * mult
            if (hz > 20000.0) return@forEachIndexed
            val x = xOf(hz)
            val len = (h * 0.16f) * (1f - k * 0.25f) * (0.5f + amount / 3f)
            drawLine(color.copy(alpha = 0.85f), Offset(x, h), Offset(x, h - len), strokeWidth = 2.dp.toPx())
        }
        // Anel no ponto da banda.
        drawCircle(color, radius = 12.dp.toPx(), center = Offset(xOf(f), pointY(f)), style = Stroke(1.5.dp.toPx()))
    }
}
