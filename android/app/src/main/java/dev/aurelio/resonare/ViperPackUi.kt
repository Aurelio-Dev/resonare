package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.FetDetection
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.SpectrumFeed
import dev.aurelio.resonare.audio.TapeSettings
import dev.aurelio.resonare.audio.TapeSpeed
import dev.aurelio.resonare.audio.TubeCharacter
import dev.aurelio.resonare.audio.TubeMeter
import dev.aurelio.resonare.audio.TubeSettings
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Janelas do pacote Viper: simulador de válvula, extensão de espectro,
// compressor FET e reverberação (todos só no modo captura).

// ------------------------------------------------------------------ resumos

internal fun tubeSummary(t: TubeSettings): String =
    (t.preset()?.label ?: "Personalizado") + " · ${t.character.label.lowercase(Locale.ROOT)} · calor ${pct(t.drive * 100f)}"

internal fun tapeSummary(t: TapeSettings): String =
    (t.preset()?.label ?: "Personalizado") + " · ${t.speed.label} · ${pct(t.drive * 100f)}"

internal fun spectrumExtensionSummary(e: SpectrumExtensionSettings): String =
    (e.preset()?.label ?: "Personalizado") + " · " + (if (e.autoStart) "automático" else "de ${fmtHz(e.startHz)}") +
        " · ${pct(e.intensity * 100f)}"

internal fun fetSummary(f: FetCompressorSettings): String =
    (f.preset()?.label ?: "Personalizado") + " · " + ratioLabel(f) + " · ${fmtDb(f.thresholdDb)}"

internal fun reverbSummary(r: ReverbSettings): String =
    (r.preset()?.label ?: "Personalizado") + " · cauda ${fmtSeconds(r.decaySeconds())}"

private fun ratioLabel(f: FetCompressorSettings): String =
    if (f.allButtons) "Tudo" else String.format(Locale.ROOT, "%.0f:1", f.ratio)

private fun fmtSeconds(s: Float): String = String.format(Locale.ROOT, "%.1f s", s).replace('.', ',')

private fun fmtDbPlain(v: Float): String = String.format(Locale.ROOT, "%.1f dB", v).replace('.', ',').replace("-", "−")

private fun ordinalLabel(k: Int) = "${k}ª"

// -------------------------------------------------------- simulador de válvula

@Composable
internal fun TubeControls(t: TubeSettings) {
    val running = captureRunning()
    fun update(n: TubeSettings) = updateEq { it.copy(tube = n) }
    CaptureOnlyNote("O simulador de válvula")
    MyPresetsRow(Effect.TUBE)
    if (running && t.enabled) HarmonicsMeter()
    ValueSlider("Calor", t.drive * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(drive = it / 100f)) }
    Hint("Quanto a válvula é empurrada. Mais calor = mais harmônicos e picos mais redondos.")
    SubTitle("Caráter")
    ChoiceRow(TubeCharacter.entries.map { it.label }, t.character.ordinal) { i -> update(t.copy(character = TubeCharacter.entries[i])) }
    Hint(
        when (t.character) {
            TubeCharacter.SOFT -> "Macio: pouco calor e pouco viés. Encorpa quase sem perceber."
            TubeCharacter.WARM -> "Quente: mais harmônicos pares (a oitava), o som de válvula clássico."
            TubeCharacter.GRITTY -> "Rasgado: joelho duro e mais ímpares (3ª, 5ª), com pegada de guitarra."
            TubeCharacter.DUAL -> "Duplo: duas válvulas em série. O Calor empurra a 1ª; a Densidade, a 2ª."
        },
    )
    if (t.character == TubeCharacter.DUAL) {
        ValueSlider("Densidade", t.density * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(density = it / 100f)) }
        Hint("Quanto a 2ª válvula satura: mais densidade = som mais cheio e compacto.")
        ValueSlider("Ar", t.air * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(air = it / 100f)) }
        Hint("Brilho suave acima de 10 kHz, sem chiar. Só aparece no Duplo.")
    }
    ValueSlider("Mistura", t.mix * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(mix = it / 100f)) }
    Advanced("Viés · tom · volume automático") {
        ValueSlider("Viés", t.bias * 100f, -100f, 100f, 5f, { v ->
            when {
                v == 0f -> "Do caráter"
                v > 0f -> "+" + pct(v)
                else -> pct(v)
            }
        }) { update(t.copy(bias = it / 100f)) }
        Hint("Mais viés = mais harmônicos pares (mais quente). Menos = só os ímpares do caráter.")
        DbSlider("Tom", t.toneDb, TubeSettings.MIN_TONE_DB, TubeSettings.MAX_TONE_DB) { update(t.copy(toneDb = it)) }
        Hint("Agudos depois da válvula: abaixe se o calor deixar o som áspero.")
        LabeledSwitch("Volume automático", t.autoGain) { update(t.copy(autoGain = it)) }
        Hint("Mantém o volume com qualquer calor. Desligado, mais calor também fica mais alto, como num amplificador.")
    }
}

/** "Harmônicos agora": quanto de cada harmônico a válvula cria com a música que está entrando. */
@Composable
private fun HarmonicsMeter() {
    val eq by ResonareState.eq.collectAsState()
    val peak = rememberMeter { ResonareState.tubeInputPeak }
    val h = remember(eq.tube, peak) { TubeMeter.harmonicsDb(eq, peak) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Harmônicos agora", style = MaterialTheme.typography.titleSmall)
        if (peak < 1e-4f) {
            Text("Sem som entrando agora.", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        } else {
            h.forEachIndexed { i, db ->
                val label = ordinalLabel(i + 2) + if (i == 0) " oitava" else ""
                val value = if (db <= -119f) "—" else "${db.roundToInt()} dB".replace("-", "−")
                MeterRow(label, ((db + 60f) / 60f).coerceIn(0f, 1f), value, if (i % 2 == 0) Rc.accent else Rc.cyan)
            }
            Text(
                "Em relação à nota. Pares (2ª, 4ª) soam quentes; ímpares (3ª, 5ª) soam ásperos.",
                style = MaterialTheme.typography.labelSmall,
                color = Rc.muted,
            )
        }
    }
}

// ------------------------------------------------------------ gravador de fita

@Composable
internal fun TapeControls(t: TapeSettings) {
    val running = captureRunning()
    fun update(n: TapeSettings) = updateEq { it.copy(tape = n) }
    CaptureOnlyNote("O gravador de fita")
    MyPresetsRow(Effect.TAPE)
    TapeColorGraph(t)
    if (running && t.enabled) TapeMeters()
    ValueSlider("Saturação", t.drive * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(drive = it / 100f)) }
    Hint("Quanto a fita é empurrada: picos mais redondos e mais harmônicos.")
    SubTitle("Velocidade")
    ChoiceRow(TapeSpeed.entries.map { it.label }, t.speed.ordinal) { i -> update(t.copy(speed = TapeSpeed.entries[i])) }
    Hint(
        when (t.speed) {
            TapeSpeed.SLOW -> "19 cm/s: grave mais gordo e agudo mais macio, como num cassete."
            TapeSpeed.MEDIUM -> "38 cm/s: o meio-termo das fitas de estúdio."
            TapeSpeed.FAST -> "76 cm/s: mais limpa e aberta, só a cola da fita."
        },
    )
    ValueSlider("Mistura", t.mix * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(mix = it / 100f)) }
    Advanced("Grave encorpado · agudo · oscilação (wow e flutter) · chiado · volume automático") {
        ValueSlider("Grave", t.bump * 100f, 0f, TapeSettings.MAX_BUMP * 100f, 5f, { pct(it) }) { update(t.copy(bump = it / 100f)) }
        Hint("Grave encorpado: o inchaço do grave da fita (${fmtDbPlain(t.bumpDb()).let { if (t.bumpDb() > 0f) "+$it" else it }} perto de ${fmtHz(t.speed.bumpHz)}).")
        ValueSlider("Agudo", t.treble * 100f, -100f, 100f, 5f, { v ->
            when {
                v == 0f -> "Da velocidade"
                v > 0f -> "+" + pct(v)
                else -> pct(v)
            }
        }) { update(t.copy(treble = it / 100f)) }
        Hint("Onde os agudos começam a cair: ${fmtHz(t.trebleHz())}.")
        ValueSlider("Oscilação", t.wow * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(wow = it / 100f)) }
        Hint("Wow e flutter: a variação de velocidade da fita, que balança a afinação de leve.")
        ValueSlider("Chiado", t.hiss * 100f, 0f, 100f, 5f, { pct(it) }) { update(t.copy(hiss = it / 100f)) }
        Hint("Ruído de fita bem baixo, que só aparece com música tocando.")
        LabeledSwitch("Volume automático", t.autoGain) { update(t.copy(autoGain = it)) }
        Hint("Mantém o volume com qualquer saturação.")
    }
}

/** "Cor da fita": a resposta em frequência da velocidade (inchaço do grave e agudo macio). */
@Composable
private fun TapeColorGraph(t: TapeSettings) {
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall
    val muted = Rc.muted
    val accent = Rc.accent
    val sat = Rc.saturation
    val bands = remember(t.speed, t.bump, t.treble) { t.colorBands() }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Cor da fita a ${t.speed.label}", style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val lo = ln(20.0)
            val hi = ln(20000.0)
            fun x(hz: Double) = ((ln(hz) - lo) / (hi - lo) * size.width).toFloat()
            // +4 dB em cima, -14 dB embaixo: o inchaço do grave é pequeno, a queda dos agudos é grande.
            fun y(db: Float) = (4f - db.coerceIn(-14f, 4f)) / 18f * size.height
            val mid = y(0f)
            drawLine(muted.copy(alpha = 0.5f), Offset(0f, mid), Offset(size.width, mid), strokeWidth = 1.dp.toPx())
            val path = Path()
            val steps = 120
            for (i in 0..steps) {
                val hz = exp(lo + (hi - lo) * i / steps)
                val db = EqCurve.totalDb(bands, hz).toFloat()
                val px = x(hz)
                if (i == 0) path.moveTo(px, y(db)) else path.lineTo(px, y(db))
            }
            val fill = Path().apply {
                addPath(path)
                lineTo(size.width, mid)
                lineTo(0f, mid)
                close()
            }
            drawPath(fill, sat.copy(alpha = 0.18f))
            drawPath(path, sat, style = Stroke(2.dp.toPx()))
            val bump = "grave ${fmtDbPlain(t.bumpDb()).let { if (t.bumpDb() > 0f) "+$it" else it }}"
            val bl = measurer.measure(bump, label.copy(color = accent))
            drawText(bl, topLeft = Offset((x(t.speed.bumpHz.toDouble()) + 6.dp.toPx()), mid + 2.dp.toPx()))
            val tl = measurer.measure("agudo macio", label.copy(color = muted))
            drawText(tl, topLeft = Offset(size.width - tl.size.width, size.height - tl.size.height))
        }
    }
}

/** Medidores da fita: quanto ela comprime os picos e quanto de harmônico cria agora. */
@Composable
private fun TapeMeters() {
    val eq by ResonareState.eq.collectAsState()
    val peak = rememberMeter { ResonareState.tapeInputPeak }
    val m = remember(eq.tape, peak) { TubeMeter.tape(eq, peak) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("A fita agora", style = MaterialTheme.typography.titleSmall)
        if (peak < 1e-4f) {
            Text("Sem som entrando agora.", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        } else {
            MeterRow("Compressão", (-m[0] / 6f).coerceIn(0f, 1f), fmtDbPlain(m[0]), Rc.accent)
            val h = m[1]
            MeterRow("Harmônicos", ((h + 60f) / 60f).coerceIn(0f, 1f), if (h <= -119f) "—" else "${h.roundToInt()} dB".replace("-", "−"), Rc.saturation)
            Text(
                "Compressão: quanto os picos são arredondados. Harmônicos: em relação à nota.",
                style = MaterialTheme.typography.labelSmall,
                color = Rc.muted,
            )
        }
    }
}

// ----------------------------------------------------- extensão de espectro

@Composable
internal fun SpectrumExtensionControls(e: SpectrumExtensionSettings) {
    val running = captureRunning()
    fun update(n: SpectrumExtensionSettings) = updateEq { it.copy(spectrumExtension = n) }
    CaptureOnlyNote("A extensão de espectro")
    MyPresetsRow(Effect.SPECTRUM_EXTENSION)
    if (running && e.enabled) RecreatedHighsGraph(e)
    SubTitle("Começar em")
    ChoiceRow(listOf("Automático", "Manual"), if (e.autoStart) 0 else 1) { i -> update(e.copy(autoStart = i == 0)) }
    if (e.autoStart) {
        val cutoff = rememberMeter { ResonareState.spectrumCutoffHz }
        Hint(
            when {
                !running || !e.enabled -> "Acha sozinho onde a música corta (MP3, streaming) e recria a partir da metade dessa frequência."
                cutoff > 0f -> "Corte detectado em ${fmtHz(cutoff)}: recria a partir de ${fmtHz(cutoff / 2f)}."
                else -> "Sem corte na música agora (ou ainda medindo): começa em ${fmtHz(e.startHz)}, como no Manual."
            },
        )
    } else {
        Hint("Começa sempre em ${fmtHz(e.startHz)} (ajuste no avançado). 7,6 kHz é a frequência do ViPER4Android.")
    }
    ValueSlider("Intensidade", e.intensity * 100f, 0f, 100f, 5f, { pct(it) }) { update(e.copy(intensity = it / 100f)) }
    Hint("Comece baixo: agudo recriado demais vira chiado.")
    Advanced("Frequência manual (${fmtHz(e.startHz)}) · harmônicos · suavizar chiado") {
        LogValueSlider(
            "Frequência", e.startHz, SpectrumExtensionSettings.MIN_START_HZ, SpectrumExtensionSettings.MAX_START_HZ,
            { fmtHz(it) }, { roundHz(it) },
        ) { update(e.copy(startHz = it)) }
        Hint("Vale no Manual e no Automático quando a música não tem corte.")
        SubTitle("Harmônicos até o")
        val orders = (SpectrumExtensionSettings.MIN_HARMONICS..SpectrumExtensionSettings.MAX_HARMONICS).toList()
        ChoiceRow(orders.map { "${it}º" }, orders.indexOf(e.harmonics)) { i -> update(e.copy(harmonics = orders[i])) }
        ValueSlider("Suavizar", e.smooth * 100f, 0f, 100f, 5f, { pct(it) }) { update(e.copy(smooth = it / 100f)) }
        Hint("Tira o mais áspero dos agudos recriados (um filtro passa-baixa).")
    }
}

/** Gráfico "Agudos recriados agora": música antes e depois, de 2 a 20 kHz, com o início e o corte. */
@Composable
private fun RecreatedHighsGraph(e: SpectrumExtensionSettings) {
    val frame = rememberSpectrum(enabled = true)
    val start = rememberMeter { ResonareState.spectrumStartHz }
    val cutoff = rememberMeter { ResonareState.spectrumCutoffHz }
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall
    val muted = Rc.muted
    val accent = Rc.accent
    val amber = Rc.cyan
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Agudos recriados agora", style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val lo = ln(2000.0)
            val hi = ln(20000.0)
            fun x(hz: Double) = ((ln(hz) - lo) / (hi - lo) * size.width).toFloat()
            val top = -20f
            val bottom = -110f
            fun y(db: Float) = ((top - db.coerceIn(bottom, top)) / (top - bottom)) * size.height
            val f = frame.value
            if (f != null) {
                val fs = SpectrumFeed.frequencies
                val music = Path()
                val after = Path()
                var first = true
                for (i in fs.indices) {
                    if (fs[i] < 2000.0) continue
                    val px = x(fs[i])
                    if (first) {
                        music.moveTo(px, y(f.before[i]))
                        after.moveTo(px, y(f.after[i]))
                        first = false
                    } else {
                        music.lineTo(px, y(f.before[i]))
                        after.lineTo(px, y(f.after[i]))
                    }
                }
                val fill = Path().apply {
                    addPath(after)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(fill, accent.copy(alpha = 0.22f))
                drawPath(after, accent, style = Stroke(2.dp.toPx()))
                drawPath(music, muted, style = Stroke(1.5.dp.toPx()))
            }
            fun marker(hz: Float, color: androidx.compose.ui.graphics.Color, text: String, row: Int) {
                if (hz < 2000f || hz > 20000f) return
                val px = x(hz.toDouble())
                drawLine(color, Offset(px, 0f), Offset(px, size.height), strokeWidth = 1.5.dp.toPx())
                val layout = measurer.measure(text, label.copy(color = color))
                val tx = (px + 4.dp.toPx()).coerceAtMost(size.width - layout.size.width)
                drawText(layout, topLeft = Offset(tx, row * (layout.size.height + 2f)))
            }
            marker(start, accent, "recria a partir de ${fmtHz(start)}", 0)
            if (e.autoStart && cutoff > 0f) marker(cutoff, amber, "corte ${fmtHz(cutoff)}", 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendDot("Música", muted)
            LegendDot("Com os agudos recriados", accent)
        }
    }
}

// ------------------------------------------------------------ compressor FET

@Composable
internal fun FetControls(f: FetCompressorSettings, multibandOn: Boolean) {
    val running = captureRunning()
    fun update(n: FetCompressorSettings) = updateEq { it.copy(fetCompressor = n) }
    CaptureOnlyNote("O compressor FET")
    if (f.enabled && multibandOn) {
        Note("O compressor multibanda também está ligado. Os dois juntos comprimem em dobro: use menos em um deles.", Rc.muted)
    }
    MyPresetsRow(Effect.FET_COMPRESSOR)
    if (running && f.enabled) GainReductionNeedle()
    ValueSlider("Compressão", f.thresholdDb, FetCompressorSettings.MIN_THRESHOLD_DB, 0f, 0.5f, { fmtDb(it) }) {
        update(f.copy(thresholdDb = it))
    }
    Hint("O limiar: abaixo dele nada muda. Mais para a esquerda, comprime mais coisa.")
    SubTitle("Razão")
    val ratios = FetCompressorSettings.RATIOS
    val selected = if (f.allButtons) ratios.size else ratios.indexOf(f.ratio)
    ChoiceRow(ratios.map { String.format(Locale.ROOT, "%.0f:1", it) } + "Tudo", selected) { i ->
        update(if (i == ratios.size) f.copy(allButtons = true) else f.copy(allButtons = false, ratio = ratios[i]))
    }
    if (f.allButtons) Hint("Todos os botões de razão juntos: 20:1, joelho largo e um pouco de saturação. Agressivo de propósito.")
    ValueSlider("Mistura", f.mix * 100f, 0f, 100f, 5f, { pct(it) }) { update(f.copy(mix = it / 100f)) }
    Hint("Compressão paralela: abaixo de 100%, o som comprimido entra junto do original.")
    Advanced("Ataque · liberação · joelho · ganho · detecção") {
        AutoRow(f.autoAttack, { update(f.copy(autoAttack = it)) }) {
            LogValueSlider("Ataque", f.attackMs, FetCompressorSettings.MIN_ATTACK_MS, FetCompressorSettings.MAX_ATTACK_MS, { fmtFineMs(it) }, { roundFineMs(it) }) {
                update(f.copy(attackMs = it, autoAttack = false))
            }
        }
        AutoRow(f.autoRelease, { update(f.copy(autoRelease = it)) }) {
            LogValueSlider("Liberação", f.releaseMs, FetCompressorSettings.MIN_RELEASE_MS, FetCompressorSettings.MAX_RELEASE_MS, { fmtMs(it) }, { roundMs(it) }) {
                update(f.copy(releaseMs = it, autoRelease = false))
            }
        }
        AutoRow(f.autoKnee, { update(f.copy(autoKnee = it, kneeDb = if (it) f.kneeDb else f.effectiveKneeDb().roundHalf())) }) {
            ValueSlider("Joelho", if (f.autoKnee) f.effectiveKneeDb() else f.kneeDb, 0f, FetCompressorSettings.MAX_KNEE_DB, 0.5f, { fmtDbPlain(it).removePrefix("+") }) {
                update(f.copy(kneeDb = it, autoKnee = false))
            }
        }
        AutoRow(f.autoGain, { update(f.copy(autoGain = it, makeupDb = if (it) f.makeupDb else f.effectiveMakeupDb().roundHalf())) }) {
            ValueSlider("Ganho", if (f.autoGain) f.effectiveMakeupDb() else f.makeupDb, 0f, FetCompressorSettings.MAX_MAKEUP_DB, 0.5f, { fmtDb(it) }) {
                update(f.copy(makeupDb = it, autoGain = false))
            }
        }
        Hint("Auto: o ataque segue o quanto o som é \"pontudo\", a liberação cresce com a redução, o joelho abre nas razões baixas e o ganho devolve metade do que foi tirado.")
        SubTitle("Detecção")
        ChoiceRow(FetDetection.entries.map { it.label }, f.detection.ordinal) { i -> update(f.copy(detection = FetDetection.entries[i])) }
        Hint("Pico pega cada batida; Média é mais suave; Equilibrado fica no meio.")
        LabeledSwitch("Evitar estouro na saída", f.noClip) { update(f.copy(noClip = it)) }
    }
}

private fun Float.roundHalf(): Float = (this * 2f).roundToInt() / 2f

private fun fmtFineMs(v: Float) = when {
    v < 1f -> String.format(Locale.ROOT, "%.2f ms", v).replace('.', ',')
    else -> fmtMs(v)
}

private fun roundFineMs(v: Float) = if (v < 1f) (v * 50f).roundToInt() / 50f else roundMs(v)

/** Controle com o chip "Auto" ao lado: no automático, o controle fica apagado (mexer nele desliga o Auto). */
@Composable
private fun AutoRow(auto: Boolean, onAuto: (Boolean) -> Unit, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).alpha(if (auto) 0.45f else 1f)) { content() }
        ChipButton("Auto", auto) { onAuto(!auto) }
    }
}

/** Ponteiro "Redução de ganho" (0 a 20 dB), com entrada e saída embaixo. */
@Composable
private fun GainReductionNeedle() {
    val gr = rememberMeter { ResonareState.fetReductionDb }
    val inDb = rememberMeter { ResonareState.fetInputDb }
    val outDb = rememberMeter { ResonareState.fetOutputDb }
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall
    val muted = Rc.muted
    val accent = Rc.accent
    val outline = Rc.outline
    val warn = Rc.warn
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Redução de ganho", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val cx = size.width / 2f
            val cy = size.height * 0.95f
            val r = minOf(size.width / 2f - 12.dp.toPx(), size.height * 0.85f)
            // Escala em raiz quadrada: espaço para os primeiros dB, onde está quase tudo.
            fun angleOf(db: Float): Double {
                val t = sqrt((db / 20f).coerceIn(0f, 1f).toDouble())
                return PI * (1.0 - 0.15) - t * PI * 0.7
            }
            fun at(db: Float, radius: Float) = Offset(cx + (cos(angleOf(db)) * radius).toFloat(), cy - (sin(angleOf(db)) * radius).toFloat())
            drawArcPath(cx, cy, r, angleOf(0f), angleOf(20f), outline)
            for (db in listOf(0, 1, 2, 3, 5, 7, 10, 20)) {
                drawLine(muted, at(db.toFloat(), r - 6.dp.toPx()), at(db.toFloat(), r), strokeWidth = 1.5.dp.toPx())
                val layout = measurer.measure(db.toString(), label.copy(color = muted, fontSize = 10.sp))
                val p = at(db.toFloat(), r - 16.dp.toPx())
                drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f))
            }
            val needle = (-gr).coerceIn(0f, 20f)
            drawLine(if (needle > 10f) warn else accent, Offset(cx, cy), at(needle, r - 4.dp.toPx()), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        }
        Text(
            fmtDbPlain(gr.coerceAtMost(0f)),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        Text(
            "entrada ${levelLabel(inDb)} · saída ${levelLabel(outDb)}",
            style = MaterialTheme.typography.labelSmall,
            color = muted,
        )
    }
}

private fun levelLabel(db: Float) = if (db <= -99f) "—" else "${db.roundToInt()} dB".replace("-", "−")

private fun DrawScope.drawArcPath(cx: Float, cy: Float, r: Float, from: Double, to: Double, color: androidx.compose.ui.graphics.Color) {
    val path = Path()
    val steps = 40
    for (i in 0..steps) {
        val a = from + (to - from) * i / steps
        val p = Offset(cx + (cos(a) * r).toFloat(), cy - (sin(a) * r).toFloat())
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
}

// ------------------------------------------------------------- reverberação

@Composable
internal fun ReverbControls(r: ReverbSettings, spaceOn: Boolean) {
    fun update(n: ReverbSettings) = updateEq { it.copy(reverb = n) }
    CaptureOnlyNote("A reverberação")
    if (r.enabled && spaceOn && r.amount > 0.2f) {
        Note("O convolver ou o surround também estão ligados: eles já põem sala no som. Use pouca reverb junto.", Rc.muted)
    }
    MyPresetsRow(Effect.REVERB)
    RoomGraph(r)
    ValueSlider("Tamanho", r.roomSize * 100f, 0f, 100f, 5f, { pct(it) }) { update(r.copy(roomSize = it / 100f)) }
    ValueSlider("Quantidade", r.amount * 100f, 0f, 100f, 1f, { pct(it) }) { update(r.copy(amount = it / 100f)) }
    Hint("Volume da reverb junto do som. Pouco já faz diferença.")
    ValueSlider("Abafamento", r.damping * 100f, 0f, 100f, 5f, { pct(it) }) { update(r.copy(damping = it / 100f)) }
    ValueSlider("Largura", r.width * 100f, 0f, 100f, 5f, { pct(it) }) { update(r.copy(width = it / 100f)) }
    Advanced("Pré-atraso · som original · cortes de grave e agudo da reverb") {
        ValueSlider("Pré-atraso", r.preDelayMs, 0f, ReverbSettings.MAX_PRE_DELAY_MS, 1f, { String.format(Locale.ROOT, "%.0f ms", it) }) {
            update(r.copy(preDelayMs = it))
        }
        Hint("Espera antes da cauda: separa a voz da reverb e deixa tudo mais claro.")
        ValueSlider("Som original", r.dry * 100f, 0f, 100f, 5f, { pct(it) }) { update(r.copy(dry = it / 100f)) }
        LogValueSlider("Corta grave", r.lowCutHz, ReverbSettings.MIN_LOW_CUT_HZ, ReverbSettings.MAX_LOW_CUT_HZ, { fmtHz(it) }, { roundHz(it) }) {
            update(r.copy(lowCutHz = it))
        }
        LogValueSlider("Corta agudo", r.highCutHz, ReverbSettings.MIN_HIGH_CUT_HZ, ReverbSettings.MAX_HIGH_CUT_HZ, { fmtHz(it) }, { roundHz(it) }) {
            update(r.copy(highCutHz = it))
        }
        Hint("Os cortes valem só para a reverb: grave na cauda embola, agudo demais chia.")
    }
}

/** "Como a sala soa": o som, o pré-atraso e a cauda caindo no tempo. */
@Composable
private fun RoomGraph(r: ReverbSettings) {
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall
    val muted = Rc.muted
    val accent = Rc.accent
    val text = Rc.text
    val decay = r.decaySeconds()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Como a sala soa", style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val span = maxOf(2.5f, decay * 1.15f)  // segundos no eixo
            fun x(s: Float) = s / span * size.width
            val base = size.height - 14.dp.toPx()
            // Som original: um traço no começo.
            val dryH = base * (0.35f + 0.6f * r.dry)
            drawLine(text, Offset(2.dp.toPx(), base), Offset(2.dp.toPx(), base - dryH), strokeWidth = 3.dp.toPx())
            // Cauda: queda exponencial de 60 dB em `decay` (desenhada em escala linear de amplitude).
            val pre = r.preDelayMs / 1000f
            val h = base * (0.2f + 0.8f * r.amount.coerceIn(0f, 1f)).coerceAtMost(1f)
            val tail = Path().apply {
                moveTo(x(pre), base)
                val steps = 60
                for (i in 0..steps) {
                    val t = decay * i / steps
                    val amp = exp(-6.91f * t / decay)  // 60 dB em `decay`
                    lineTo(x(pre + t), base - h * amp.toFloat())
                }
                lineTo(x(pre + decay), base)
                close()
            }
            drawPath(tail, accent.copy(alpha = 0.25f))
            drawPath(tail, accent, style = Stroke(1.5.dp.toPx()))
            drawLine(muted, Offset(0f, base), Offset(size.width, base), strokeWidth = 1.dp.toPx())
            val info = "pré-atraso ${r.preDelayMs.roundToInt()} ms · cauda ${fmtSeconds(decay)}"
            val layout = measurer.measure(info, label.copy(color = muted))
            drawText(layout, topLeft = Offset(size.width - layout.size.width, size.height - layout.size.height))
        }
    }
}

// ------------------------------------------------------------------ comuns

/** Frase curta de ajuda logo abaixo de um controle. */
@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
}

