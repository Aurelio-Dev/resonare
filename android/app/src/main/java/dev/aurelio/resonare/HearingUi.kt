package dev.aurelio.resonare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.HearingProfile
import dev.aurelio.resonare.audio.HearingProfile.Ear
import dev.aurelio.resonare.audio.HearingTest
import dev.aurelio.resonare.audio.HearingTonePlayer
import dev.aurelio.resonare.settings.OutputKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.random.Random

private fun setHearing(h: HearingProfile?) = ResonareState.eq.update { it.copy(hearing = h) }

/** Cores da convenção dos audiogramas: esquerdo azul (✕), direito vermelho (○). */
private val LeftColor = Color(0xFF5AA9FF)
private val RightColor = Color(0xFFFF6B6B)
private fun earColor(ear: Ear) = if (ear == Ear.LEFT) LeftColor else RightColor

/**
 * Cartão "Perfil auditivo" da aba Saída: fazer o teste, ver a curva de cada
 * ouvido, intensidade, refazer e apagar.
 */
@Composable
internal fun HearingProfileCard() {
    val eq by ResonareState.eq.collectAsState()
    val current by ResonareState.currentOutput.collectAsState()
    var testing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val h = eq.hearing

    if (testing) HearingTestDialog(onClose = { testing = false })
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Apagar o perfil auditivo?") },
            text = { Text("A curva de compensação sai desta saída. Para ter de novo, é só refazer o teste.") },
            confirmButton = {
                TextButton(onClick = {
                    setHearing(null)
                    confirmDelete = false
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }

    Section(
        "Perfil auditivo",
        Infos.HEARING,
        trailing = if (h != null) ({ Switch(checked = h.enabled, onCheckedChange = { on -> setHearing(h.copy(enabled = on)) }) }) else null,
    ) {
        if (h == null) {
            Text(
                "Um teste de uns 5 minutos com bipes em cada ouvido. O Resonare reforça só as frequências em que você " +
                    "ouve menos, com uma curva para cada ouvido. Não é exame médico.",
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
            )
            if (current?.kind == OutputKind.SPEAKER) {
                Note("Conecte o fone que você vai usar: o teste precisa separar os ouvidos.", Rc.warn)
            }
            PrimaryButton("Fazer o teste", Modifier.fillMaxWidth(), enabled = current?.kind != OutputKind.SPEAKER) { testing = true }
        } else {
            Text(
                listOf("Medido em ${fmtDate(h.measuredAt)}", h.deviceName).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = Rc.muted,
            )
            HearingChart(h, compensation = true, height = 120.dp)
            EarLegend()
            ValueSlider("Intensidade", h.intensity * 100f, 0f, 100f, step = 5f, format = { "${Math.round(it)}%" }) {
                setHearing(h.copy(intensity = it / 100f))
            }
            val boost = -h.preampDb()
            if (h.enabled && boost >= 0.5f) {
                Text(
                    "Reforço máximo ${fmtDb(boost)} · a pré-amplificação desce o mesmo tanto para não estourar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
            }
            val out = current
            if (out?.kind == OutputKind.SPEAKER) {
                Note("Está tocando no alto-falante do celular: o perfil auditivo só vale em fones e fica parado aqui.", Rc.warn)
            } else if (out != null && h.deviceName.isNotBlank() && out.name != h.deviceName) {
                Note("Medido com ${h.deviceName}. Com outro fone, o ideal é refazer o teste.", Rc.warn)
            }
            if (h.unreliable) Note(unreliableText(h.falseAlarms, h.catchTrials), Rc.warn)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SoftButton("Refazer teste", Modifier.weight(1f), enabled = out?.kind != OutputKind.SPEAKER) { testing = true }
                GhostButton("Apagar", Modifier.weight(1f)) { confirmDelete = true }
            }
        }
    }
}

@Composable
private fun EarLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Ear.entries.forEach { ear ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(earColor(ear)))
                Text(
                    "${ear.label} ${if (ear == Ear.LEFT) "✕" else "○"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Rc.muted,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ teste

private enum class Phase { INTRO, SIDE, RUN, RESULT }

/** Teste em tela cheia: instruções → conferir o lado do fone → bipes → resultado. */
@Composable
private fun HearingTestDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember { HearingTonePlayer(context) }
    val test = remember { HearingTest() }
    val startEq = remember { ResonareState.eq.value }
    val startOutput = remember { ResonareState.currentOutput.value }
    val current by ResonareState.currentOutput.collectAsState()
    val correction = remember { startEq.correction?.takeIf { it.enabled } }
    // Os bipes saem como se o fone já estivesse corrigido (mede o ouvido, não o fone).
    val corrDb: (Double) -> Float = remember(correction) {
        { f -> correction?.let { EqCurve.totalDb(it.bands(), f).toFloat() + it.preampDb } ?: 0f }
    }

    var phase by remember { mutableStateOf(Phase.INTRO) }
    var confirmExit by remember { mutableStateOf(false) }
    var aborted by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<HearingProfile?>(null) }

    DisposableEffect(Unit) { onDispose { player.stop() } }

    // Trocou de saída no meio (ex.: o fone Bluetooth desconectou): o teste não vale.
    LaunchedEffect(current) {
        if ((phase == Phase.SIDE || phase == Phase.RUN) && current?.key != startOutput?.key) {
            player.stop()
            aborted = "A saída de áudio mudou no meio do teste (${current?.name ?: "desconhecida"}). Conecte o fone de novo e refaça."
        }
    }

    fun exit() {
        player.stop()
        onClose()
    }

    Dialog(
        onDismissRequest = { if (phase == Phase.INTRO || phase == Phase.RESULT) exit() else confirmExit = true },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Rc.bg) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(RIcons.Ear, null, tint = Rc.accent, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("Teste auditivo", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    InfoButton(Infos.HEARING)
                }
                val msg = aborted
                when {
                    msg != null -> {
                        Note(msg, Rc.warn)
                        PrimaryButton("Fechar", Modifier.fillMaxWidth()) { exit() }
                    }
                    phase == Phase.INTRO -> IntroStep(startOutput?.kind == OutputKind.SPEAKER, correction != null, onCancel = { exit() }) {
                        player.start()
                        phase = Phase.SIDE
                    }
                    phase == Phase.SIDE -> SideStep(player, corrDb, onCancel = { confirmExit = true }) { phase = Phase.RUN }
                    phase == Phase.RUN -> RunStep(test, player, corrDb, onCancel = { confirmExit = true }) {
                        player.stop()
                        result = HearingProfile(
                            measuredAt = System.currentTimeMillis(),
                            deviceName = startOutput?.name.orEmpty().take(HearingProfile.MAX_NAME_LENGTH),
                            withCorrection = correction != null,
                            left = test.thresholds(Ear.LEFT),
                            right = test.thresholds(Ear.RIGHT),
                            falseAlarms = test.falseAlarms,
                            catchTrials = test.catchTrials,
                        )
                        phase = Phase.RESULT
                    }
                    phase == Phase.RESULT -> result?.let { r ->
                        ResultStep(r, test, onChange = { result = it }, onDiscard = { exit() }) {
                            setHearing(r)
                            exit()
                        }
                    }
                }
            }
        }
        if (confirmExit) {
            AlertDialog(
                onDismissRequest = { confirmExit = false },
                title = { Text("Sair do teste?") },
                text = { Text("O que já foi medido se perde. O volume de mídia volta ao que estava.") },
                confirmButton = { TextButton(onClick = { confirmExit = false; exit() }) { Text("Sair") } },
                dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Continuar o teste") } },
            )
        }
    }
}

@Composable
private fun IntroStep(onSpeaker: Boolean, withCorrection: Boolean, onCancel: () -> Unit, onStart: () -> Unit) {
    SafetyCard("Não é exame médico", "É um ajuste de som. Toque para ver o que o teste faz e os cuidados.", Infos.HEARING)
    StepText(
        "1. Vá para um lugar silencioso e coloque o fone que você vai usar (com ANC ligado, se tiver).\n" +
            "2. Desligue Dolby Atmos e Adapt Sound do sistema durante o teste (Samsung: Configurações > Sons e " +
            "vibração > Qualidade e efeitos de som).\n" +
            "3. O app pausa a música e põe o volume de mídia em 50%. Não mexa no volume até o fim; ele volta ao seu " +
            "quando o teste terminar.\n" +
            "4. Em cada etapa tocam 3 bipes curtos em um ouvido. Responda \"Ouvi\" só se tiver certeza. Às vezes não " +
            "toca nada de propósito.\n\n" +
            "Leva uns 5 minutos. O primeiro bipe é baixo e nenhum passa de um teto seguro.",
    )
    if (withCorrection) Note("A correção do fone (AutoEQ) está ligada: os bipes já saem corrigidos, então o teste mede o seu ouvido.", Rc.cyan)
    if (onSpeaker) Note("Está tocando no alto-falante do celular. Conecte um fone: o teste precisa separar os ouvidos.", Rc.warn)
    PrimaryButton("Começar", Modifier.fillMaxWidth(), enabled = !onSpeaker, onClick = onStart)
    GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = onCancel)
}

/** Confere se o fone está do lado certo (e se o som não está em mono). */
@Composable
private fun SideStep(player: HearingTonePlayer, corrDb: (Double) -> Float, onCancel: () -> Unit, onOk: () -> Unit) {
    var round by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(round) {
        playing = true
        delay(600)
        player.play(1000.0, SIDE_CHECK_DB + corrDb(1000.0), Ear.LEFT, silent = false)
        delay(HearingTonePlayer.TRIAL_MS + LATENCY_MS)
        playing = false
    }
    StepTitle("Antes de começar", "De que lado veio o som?")
    StepText(if (playing) "Escute…" else "Toca 3 bipes em um ouvido só. Responda de que lado você ouviu.")
    problem?.let { Note(it, Rc.warn) }
    val enabled = !playing
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftButton("Esquerdo", Modifier.weight(1f), enabled = enabled) { onOk() }
        SoftButton("Direito", Modifier.weight(1f), enabled = enabled) {
            problem = "O som saiu no esquerdo. Confira se o fone está do lado certo (L no ouvido esquerdo) e toque de novo."
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftButton("Nos dois", Modifier.weight(1f), enabled = enabled) {
            problem = "O som deveria sair só no esquerdo. Veja se o \"Áudio mono\" está ligado nas configurações de " +
                "acessibilidade do celular e desligue durante o teste."
        }
        SoftButton("Não ouvi", Modifier.weight(1f), enabled = enabled) {
            problem = "Confira se o fone está conectado e tocando o som do celular, e se a música de outro app não " +
                "voltou a tocar. Depois toque de novo."
        }
    }
    GhostButton("Tocar de novo", Modifier.fillMaxWidth(), color = Rc.accent) {
        problem = null
        round++
    }
    GhostButton("Cancelar", Modifier.fillMaxWidth(), onClick = onCancel)
}

@Composable
private fun RunStep(
    test: HearingTest,
    player: HearingTonePlayer,
    corrDb: (Double) -> Float,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) {
    var round by remember { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(round, paused) {
        if (paused) return@LaunchedEffect
        if (test.done) {
            onDone()
            return@LaunchedEffect
        }
        if (player.volumeChanged()) {
            player.restoreTestVolume()
            test.restartCurrent()
            notice = "O volume mudou, então esta frequência recomeçou. Deixe o volume como está até o fim."
        }
        val t = test.current() ?: return@LaunchedEffect
        waiting = true
        // Espera variável: não dá para adivinhar quando vem o bipe.
        delay(400L + Random.nextLong(0L, 700L))
        player.play(t.frequencyHz, t.levelDb + corrDb(t.frequencyHz), t.ear, t.silent)
        delay(HearingTonePlayer.TRIAL_MS + LATENCY_MS)
        waiting = false
    }

    fun answer(heard: Boolean) {
        if (waiting || paused) return
        test.answer(heard)
        round++
    }

    val trial = remember(round) { test.current() }
    val ear = trial?.ear ?: Ear.LEFT
    StepTitle("Ouvido ${ear.label.lowercase(Locale.ROOT)}", trial?.let { "Frequência ${fmtHz(it.frequencyHz.toFloat())}" } ?: "")
    LinearProgressIndicator(progress = { test.progress }, modifier = Modifier.fillMaxWidth())
    Text("${Math.round(test.progress * 100)}% do teste", style = MaterialTheme.typography.labelSmall, color = Rc.muted)
    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(if (waiting && !paused) earColor(ear).copy(alpha = 0.25f) else Rc.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(RIcons.Ear, null, tint = earColor(ear), modifier = Modifier.size(48.dp))
        }
    }
    Text(
        when {
            paused -> "Pausado"
            waiting -> "Escute…"
            else -> "Ouviu os bipes?"
        },
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    notice?.let { Note(it, Rc.warn) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PrimaryButton("Ouvi", Modifier.weight(1f), enabled = !waiting && !paused) { answer(true) }
        SoftButton("Não ouvi", Modifier.weight(1f), enabled = !waiting && !paused) { answer(false) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GhostButton(if (paused) "Continuar" else "Pausar", Modifier.weight(1f), color = Rc.accent) { paused = !paused }
        GhostButton("Sair", Modifier.weight(1f), onClick = onCancel)
    }
}

@Composable
private fun ResultStep(
    profile: HearingProfile,
    test: HearingTest,
    onChange: (HearingProfile) -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    StepTitle("Resultado", "Quanto você ouve menos em cada frequência")
    StepText("Comparado com a audição normal, a partir do ponto em que você ouve melhor (0 dB = sem diferença).")
    HearingChart(profile, compensation = false, height = 170.dp)
    EarLegend()
    StepTitle("Compensação", "O EQ de cada ouvido")
    HearingChart(profile, compensation = true, height = 120.dp)
    ValueSlider("Intensidade", profile.intensity * 100f, 0f, 100f, step = 5f, format = { "${Math.round(it)}%" }) {
        onChange(profile.copy(intensity = it / 100f))
    }
    resultNotes(profile, test).forEach { (text, warn) -> Note(text, if (warn) Rc.warn else Rc.muted) }
    PrimaryButton("Salvar e usar", Modifier.fillMaxWidth(), onClick = onSave)
    GhostButton("Descartar", Modifier.fillMaxWidth(), onClick = onDiscard)
}

/** Avisos do resultado: (texto, é alerta). */
private fun resultNotes(p: HearingProfile, test: HearingTest): List<Pair<String, Boolean>> {
    val notes = mutableListOf<Pair<String, Boolean>>()
    if (p.unreliable) notes += unreliableText(p.falseAlarms, p.catchTrials) to true
    Ear.entries.forEach { ear ->
        val d = test.retestDiffDb(ear)
        if (d != null && d > HearingTest.RETEST_WARN_DB) {
            notes += "As duas medidas de 1 kHz no ouvido ${ear.label.lowercase(Locale.ROOT)} ficaram ${Math.round(d)} dB " +
                "longe uma da outra. Se estava com barulho em volta, vale refazer." to true
        }
        val none = test.noResponse(ear)
        if (none.isNotEmpty()) {
            notes += "Ouvido ${ear.label.lowercase(Locale.ROOT)}: não ouviu nem no nível mais alto do teste em " +
                none.joinToString(", ") { fmtHz(HearingProfile.FREQS[it].toFloat()) } + ". O reforço ali fica no " +
                "máximo (+12 dB)." to true
        }
    }
    if (p.maxLossDb() >= HearingProfile.ADVICE_LOSS_DB || p.asymmetryDb() >= HearingProfile.ADVICE_ASYMMETRY_DB) {
        notes += "O teste mostrou uma diferença grande" +
            (if (p.asymmetryDb() >= HearingProfile.ADVICE_ASYMMETRY_DB) " entre os ouvidos" else "") +
            ". Isto não é um exame, mas vale procurar um otorrino ou fonoaudiólogo para uma audiometria." to true
    }
    if (notes.isEmpty()) notes += "Respostas consistentes. Você pode mudar a intensidade depois, no cartão da aba Saída." to false
    return notes
}

private fun unreliableText(falseAlarms: Int, catchTrials: Int) =
    "Você respondeu \"Ouvi\" em $falseAlarms de $catchTrials pausas sem bipe. O resultado pode não estar confiável: " +
        "refaça com calma, num lugar silencioso."

@Composable
private fun StepTitle(title: String, subtitle: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Rc.muted)
    }
}

@Composable
private fun StepText(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

// ------------------------------------------------------------------ gráfico

/**
 * [compensation] = false: "audiograma" relativo (perda em dB por frequência,
 * 0 em cima, pior para baixo, ✕ esquerdo e ○ direito). true: a curva do EQ
 * de cada ouvido (reforço em dB, para cima).
 */
@Composable
internal fun HearingChart(profile: HearingProfile, compensation: Boolean, height: Dp) {
    val measurer = rememberTextMeasurer()
    val curves = remember(profile, compensation) {
        if (!compensation) null else {
            val fs = EqCurve.logGrid(CHART_POINTS, CHART_MIN_HZ, CHART_MAX_HZ)
            Ear.entries.associateWith { ear ->
                val b = profile.copy(enabled = true).earBands(ear)
                FloatArray(CHART_POINTS) { EqCurve.totalDb(b, fs[it]).toFloat() }
            }
        }
    }
    val losses = remember(profile) { Ear.entries.associateWith { profile.lossDb(it) } }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(Rc.surface2),
    ) {
        val w = size.width
        val h = size.height
        val pad = 6.dp.toPx()
        val label = TextStyle(fontSize = 9.sp, color = Rc.muted)
        fun xOf(f: Double) = pad + (ln(f / CHART_MIN_HZ) / ln(CHART_MAX_HZ / CHART_MIN_HZ)).toFloat() * (w - 2 * pad)
        for ((f, t) in listOf(250.0 to "250", 1000.0 to "1k", 4000.0 to "4k", 8000.0 to "8k")) {
            val x = xOf(f)
            drawLine(Rc.outline, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            drawText(measurer, t, Offset(x + 2f, h - 13.dp.toPx()), label)
        }
        if (curves != null) {
            val top = COMP_RANGE_DB
            fun yOf(db: Float) = h - pad - (db.coerceIn(0f, top) / top) * (h - 2 * pad - 10.dp.toPx())
            for (db in listOf(0f, 6f, 12f)) {
                val y = yOf(db)
                drawLine(Rc.outline, Offset(0f, y), Offset(w, y), strokeWidth = if (db == 0f) 2f else 1f)
                drawText(measurer, "+${db.toInt()} dB", Offset(pad, y - 12.dp.toPx()), label)
            }
            curves.forEach { (ear, c) ->
                val path = Path()
                for (i in 0 until CHART_POINTS) {
                    val x = pad + i * (w - 2 * pad) / (CHART_POINTS - 1)
                    val y = yOf(c[i])
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, earColor(ear), style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
            }
        } else {
            val bottom = LOSS_RANGE_DB
            fun yOf(db: Float) = pad + 10.dp.toPx() + (db.coerceIn(0f, bottom) / bottom) * (h - 2 * pad - 24.dp.toPx())
            for (db in listOf(0f, 20f, 40f, 60f)) {
                val y = yOf(db)
                drawLine(Rc.outline, Offset(0f, y), Offset(w, y), strokeWidth = if (db == 0f) 2f else 1f)
                drawText(measurer, "${db.toInt()} dB", Offset(pad, y - 12.dp.toPx()), label)
            }
            losses.forEach { (ear, list) ->
                val color = earColor(ear)
                var prev: Offset? = null
                list.forEachIndexed { i, v ->
                    if (v == null) {
                        prev = null
                        return@forEachIndexed
                    }
                    val p = Offset(xOf(HearingProfile.FREQS[i]), yOf(v))
                    prev?.let { drawLine(color, it, p, strokeWidth = 2.dp.toPx()) }
                    marker(ear, p, color)
                    prev = p
                }
            }
        }
    }
}

private fun DrawScope.marker(ear: Ear, c: Offset, color: Color) {
    val r = 5.dp.toPx()
    if (ear == Ear.LEFT) {
        drawLine(color, Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), strokeWidth = 2.dp.toPx())
        drawLine(color, Offset(c.x - r, c.y + r), Offset(c.x + r, c.y - r), strokeWidth = 2.dp.toPx())
    } else {
        drawCircle(Rc.surface2, radius = r, center = c)
        drawCircle(color, radius = r, center = c, style = Stroke(2.dp.toPx()))
    }
}

private fun fmtDate(ms: Long): String =
    if (ms <= 0L) "?" else DateFormat.getDateInstance(DateFormat.SHORT, Locale.forLanguageTag("pt-BR")).format(Date(ms))

private const val SIDE_CHECK_DB = -30f
/** Folga depois dos bipes antes de liberar a resposta (o Bluetooth atrasa o som). */
private const val LATENCY_MS = 350L
private const val CHART_POINTS = 96
private const val CHART_MIN_HZ = 150.0
private const val CHART_MAX_HZ = 14000.0
private const val COMP_RANGE_DB = 15f
private const val LOSS_RANGE_DB = 70f
