package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.CompressorBandSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LimiterSettings
import dev.aurelio.resonare.audio.OutputSettings
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.SurroundSource
import dev.aurelio.resonare.settings.ImpulseLibrary
import dev.aurelio.resonare.settings.ImpulseNames
import dev.aurelio.resonare.settings.OutputKind
import dev.aurelio.resonare.settings.SofaLibrary
import dev.aurelio.resonare.settings.SofaNames
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Os efeitos que têm janela de ajuste (aba Efeitos, blocos do Início e aba Saída). */
internal enum class Effect(
    val title: String,
    val short: String,
    val icon: ImageVector,
    val captureOnly: Boolean,
    val hasSwitch: Boolean = true,
) {
    BASS("Reforço de graves", "Graves", RIcons.Bass, false),
    CLARITY("Clarity", "Clarity", RIcons.Clarity, false),
    COMPRESSOR("Compressor", "Compressor", RIcons.Compressor, false),
    LEVELER("Nivelador de volume", "Nivelador", RIcons.Leveler, true),
    LIMITER("Limitador", "Limitador", RIcons.Limiter, false),
    CONVOLVER("Convolver", "Convolver", RIcons.Convolver, true),
    SURROUND("Surround virtual", "Surround", RIcons.Surround, true),
    CROSSFEED("Crossfeed", "Crossfeed", RIcons.Crossfeed, true),
    SPEAKER("Otimização de alto-falante", "Alto-falante", RIcons.Phone, false),
    OUTPUT("Volume e balanço", "Volume", RIcons.Volume, false, hasSwitch = false),
    ;

    fun isOn(eq: EqSettings): Boolean = when (this) {
        BASS -> eq.bass.enabled
        CLARITY -> eq.clarity.enabled
        COMPRESSOR -> eq.compressor.enabled
        LEVELER -> eq.leveler.enabled
        LIMITER -> eq.limiter.enabled
        CONVOLVER -> eq.convolver.enabled
        SURROUND -> eq.surround.enabled
        CROSSFEED -> eq.crossfeed.enabled
        SPEAKER -> eq.speaker.enabled
        OUTPUT -> true
    }

    fun withOn(eq: EqSettings, on: Boolean): EqSettings = when (this) {
        BASS -> eq.copy(bass = eq.bass.copy(enabled = on))
        CLARITY -> eq.copy(clarity = eq.clarity.copy(enabled = on))
        COMPRESSOR -> eq.copy(compressor = eq.compressor.copy(enabled = on))
        LEVELER -> eq.copy(leveler = eq.leveler.copy(enabled = on))
        LIMITER -> eq.copy(limiter = eq.limiter.copy(enabled = on))
        CONVOLVER -> eq.copy(convolver = eq.convolver.copy(enabled = on))
        SURROUND -> eq.copy(surround = eq.surround.copy(enabled = on))
        CROSSFEED -> eq.copy(crossfeed = eq.crossfeed.copy(enabled = on))
        SPEAKER -> eq.copy(speaker = eq.speaker.copy(enabled = on))
        OUTPUT -> eq
    }

    /** Resumo de uma linha dos ajustes atuais. */
    fun summary(eq: EqSettings): String = when (this) {
        BASS -> "${fmtDb(eq.bass.gainDb)} até ${fmtHz(eq.bass.frequencyHz)}" + if (eq.bass.dynamic) " · dinâmico" else ""
        CLARITY -> "${eq.clarity.mode.label} · ${fmtDb(eq.clarity.gainDb)}"
        COMPRESSOR -> "3 bandas · " + (CompressorSettings.PRESETS.firstOrNull { eq.compressor.withPreset(it) == eq.compressor }?.label ?: "Personalizado")
        LEVELER -> "Alvo ${fmtDb(eq.leveler.targetDb)} · ${levelerSpeedLabel(eq.leveler.speedDbPerS)}"
        LIMITER -> "Teto ${fmtDb(eq.limiter.ceilingDb)}" + if (eq.limiter.driveDb > 0f) " · ganho ${fmtDb(eq.limiter.driveDb)}" else ""
        CONVOLVER -> (eq.convolver.irName?.let { ImpulseNames.display(it) } ?: "Nenhum arquivo") +
            if (eq.convolver.mix < 1f) " · mistura ${(eq.convolver.mix * 100).roundToInt()}%" else ""
        SURROUND -> surroundSummary(eq.surround)
        CROSSFEED -> (CrossfeedSettings.PRESETS.firstOrNull { it.cutoffHz == eq.crossfeed.cutoffHz && it.feedDb == eq.crossfeed.feedDb }?.label ?: "Personalizado") + " · só no fone"
        SPEAKER -> "Corte ${fmtHz(eq.speaker.cutoffHz)}" + if (eq.speaker.onlySpeaker) " · só no alto-falante" else ""
        OUTPUT -> "Volume ${fmtDb(eq.output.volumeDb)} · ${balanceLabel(eq.output.balance * 100f)}"
    }

    /** O que aparece no bloco do Início. */
    fun tileValue(eq: EqSettings): String = if (!isOn(eq)) "Desligado" else when (this) {
        BASS -> fmtDb(eq.bass.gainDb) + if (eq.bass.dynamic) " · dinâmico" else ""
        LIMITER -> "Teto ${fmtDb(eq.limiter.ceilingDb)}"
        CROSSFEED -> summary(eq).removeSuffix(" · só no fone")
        COMPRESSOR -> summary(eq).removePrefix("3 bandas · ")
        else -> summary(eq)
    }

    @Composable
    fun info(): InfoContent = when (this) {
        BASS -> Infos.BASS
        CLARITY -> Infos.CLARITY
        COMPRESSOR -> {
            val unsupported by ResonareState.sessionCompressorUnsupported.collectAsState()
            Infos.compressor(unsupported)
        }
        LEVELER -> Infos.LEVELER
        LIMITER -> Infos.LIMITER
        CONVOLVER -> Infos.CONVOLVER
        SURROUND -> Infos.SURROUND
        CROSSFEED -> Infos.CROSSFEED
        SPEAKER -> Infos.SPEAKER
        OUTPUT -> Infos.OUTPUT
    }
}

private fun surroundSummary(s: SurroundSettings): String {
    val source = when (s.source) {
        SurroundSource.FILE -> s.sofaName?.let { SofaNames.display(it) } ?: "Arquivo SOFA"
        else -> s.source.label
    }
    val level = s.intensity()?.label ?: "Personalizado"
    return "$source · $level" + if (s.onlyHeadphones) " · só em fones" else ""
}

private fun levelerSpeedLabel(v: Float) = when (v) {
    LevelerSettings.SLOW -> "Lento"
    LevelerSettings.FAST -> "Rápido"
    LevelerSettings.NORMAL -> "Normal"
    else -> "Personalizado"
}

internal fun balanceLabel(v: Float): String {
    val r = v.roundToInt()
    return when {
        r == 0 -> "Centro"
        r < 0 -> "Esq. ${abs(r)}%"
        else -> "Dir. $r%"
    }
}

private fun updateEq(change: (EqSettings) -> EqSettings) = ResonareState.eq.update(change)

/** Linha da lista de efeitos, ligada ao estado. */
@Composable
internal fun EffectListRow(effect: Effect, onOpen: (Effect) -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    EffectRow(
        title = effect.title,
        summary = effect.summary(eq),
        icon = effect.icon,
        on = if (effect.hasSwitch) effect.isOn(eq) else null,
        info = effect.info(),
        captureOnly = effect.captureOnly,
        onToggle = { on -> updateEq { effect.withOn(it, on) } },
        onClick = { onOpen(effect) },
    )
}

/** Janela de ajuste de um efeito: cabeçalho com ⓘ e chave, controles principais, avançado recolhido. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EffectSheet(effect: Effect, onImportImpulse: () -> Unit, onImportSofa: () -> Unit, onDismiss: () -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBox(effect.icon, on = !effect.hasSwitch || effect.isOn(eq), size = 44.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(effect.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        InfoButton(effect.info())
                    }
                    if (effect.captureOnly) Text("Só no modo captura", style = MaterialTheme.typography.bodySmall, color = Rc.warn)
                }
                if (effect.hasSwitch) Switch(checked = effect.isOn(eq), onCheckedChange = { on -> updateEq { effect.withOn(it, on) } })
            }
            when (effect) {
                Effect.BASS -> BassControls(eq.bass)
                Effect.CLARITY -> ClarityControls(eq.clarity)
                Effect.COMPRESSOR -> CompressorControls(eq.compressor)
                Effect.LEVELER -> LevelerControls(eq.leveler)
                Effect.LIMITER -> LimiterControls(eq.limiter)
                Effect.CONVOLVER -> ConvolverControls(eq.convolver, onImportImpulse)
                Effect.SURROUND -> SurroundControls(eq.surround, eq.crossfeed.enabled, onImportSofa)
                Effect.CROSSFEED -> CrossfeedControls(eq.crossfeed)
                Effect.SPEAKER -> SpeakerControls(eq.speaker)
                Effect.OUTPUT -> OutputControls(eq.output)
            }
        }
    }
}

@Composable
private fun SubTitle(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

/** Bloco recolhível "Ajustes avançados". */
@Composable
private fun Advanced(detail: String, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Ajustes avançados", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            }
            Icon(
                if (open) RIcons.Close else RIcons.Down,
                if (open) "Esconder" else "Mostrar",
                tint = Rc.muted,
                modifier = Modifier.size(20.dp),
            )
        }
        if (open) {
            Column(
                Modifier.padding(start = 16.dp, end = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { content() }
        }
    }
}

// ------------------------------------------------------------------ efeitos

@Composable
private fun BassControls(bass: BassSettings) {
    fun update(b: BassSettings) = updateEq { it.copy(bass = b) }
    DbSlider("Ganho", bass.gainDb, 0f, BassSettings.MAX_GAIN_DB) { update(bass.copy(gainDb = it)) }
    ValueSlider("Até", bass.frequencyHz, BassSettings.MIN_FREQ_HZ, BassSettings.MAX_FREQ_HZ, 5f, { fmtHz(it) }) {
        update(bass.copy(frequencyHz = it))
    }
    SubTitle("Pronto para")
    ChoiceRow(
        listOf("Fone", "Alto-falante"),
        when (bass.frequencyHz) {
            BassSettings.HEADPHONE_FREQ_HZ -> 0
            BassSettings.SPEAKER_FREQ_HZ -> 1
            else -> -1
        },
    ) { i -> update(bass.copy(frequencyHz = if (i == 0) BassSettings.HEADPHONE_FREQ_HZ else BassSettings.SPEAKER_FREQ_HZ)) }
    LabeledSwitch("Dinâmico (segura grave forte)", bass.dynamic) { update(bass.copy(dynamic = it)) }
}

@Composable
private fun ClarityControls(c: ClaritySettings) {
    fun update(n: ClaritySettings) = updateEq { it.copy(clarity = n) }
    SubTitle("Tipo")
    ChoiceRow(ClarityMode.entries.map { it.label }, ClarityMode.entries.indexOf(c.mode)) { i ->
        update(c.copy(mode = ClarityMode.entries[i]))
    }
    DbSlider("Ganho", c.gainDb, 0f, ClaritySettings.MAX_GAIN_DB) { update(c.copy(gainDb = it)) }
    ValueSlider(
        if (c.mode == ClarityMode.PRESENCE) "Em volta de" else "A partir de",
        c.frequencyHz, ClaritySettings.MIN_FREQ_HZ, ClaritySettings.MAX_FREQ_HZ, 100f, { fmtHz(it) },
    ) { update(c.copy(frequencyHz = it)) }
    if (c.mode == ClarityMode.BRIGHT) {
        Note("Os harmônicos do Brilho só existem no modo captura. No Spotify (modo sessão) ele soa como o Natural.", Rc.warn)
    }
}

@Composable
private fun CompressorControls(comp: CompressorSettings) {
    val status by ResonareState.capture.collectAsState()
    val sessionUnsupported by ResonareState.sessionCompressorUnsupported.collectAsState()
    fun update(c: CompressorSettings) = updateEq { it.copy(compressor = c) }
    if (sessionUnsupported) {
        Note("Neste aparelho ele só funciona no modo captura. No Spotify (modo sessão) fica desligado.", Rc.warn)
    }
    SubTitle("Intensidade")
    ChoiceRow(
        CompressorSettings.PRESETS.map { it.label },
        CompressorSettings.PRESETS.indexOfFirst { comp.withPreset(it) == comp },
    ) { i -> update(comp.withPreset(CompressorSettings.PRESETS[i])) }
    if (status is CaptureStatus.Running && comp.enabled) {
        SubTitle("Redução agora")
        val low = rememberMeter { ResonareState.compressorLowDb }
        val mid = rememberMeter { ResonareState.compressorMidDb }
        val high = rememberMeter { ResonareState.compressorHighDb }
        listOf(low, mid, high).forEachIndexed { i, r ->
            MeterRow(CompressorSettings.BAND_LABELS[i], -r / 18f, String.format(Locale.ROOT, "%.1f dB", r).replace('.', ','))
        }
    }
    Advanced("Limiar, razão e ganho por banda · divisão · tempos") {
        comp.bands.forEachIndexed { i, band ->
            fun updateBand(b: CompressorBandSettings) = update(comp.withBand(i, b))
            SubTitle(CompressorSettings.BAND_LABELS[i])
            DbSlider("Limiar", band.thresholdDb, CompressorSettings.MIN_THRESHOLD_DB, 0f) { updateBand(band.copy(thresholdDb = it)) }
            ValueSlider("Razão", band.ratio, 1f, CompressorSettings.MAX_RATIO, 0.5f, {
                String.format(Locale.ROOT, "%.1f:1", it).replace('.', ',')
            }) { updateBand(band.copy(ratio = it)) }
            DbSlider("Ganho", band.gainDb, CompressorSettings.MIN_GAIN_DB, CompressorSettings.MAX_GAIN_DB) {
                updateBand(band.copy(gainDb = it))
            }
        }
        SubTitle("Divisão e tempos")
        ValueSlider("Graves até", comp.lowCrossoverHz, CompressorSettings.MIN_LOW_CROSSOVER_HZ, CompressorSettings.MAX_LOW_CROSSOVER_HZ, 10f, { fmtHz(it) }) {
            update(comp.copy(lowCrossoverHz = it))
        }
        ValueSlider("Agudos de", comp.highCrossoverHz, CompressorSettings.MIN_HIGH_CROSSOVER_HZ, CompressorSettings.MAX_HIGH_CROSSOVER_HZ, 100f, { fmtHz(it) }) {
            update(comp.copy(highCrossoverHz = it))
        }
        ValueSlider("Ataque", comp.attackMs, CompressorSettings.MIN_ATTACK_MS, CompressorSettings.MAX_ATTACK_MS, 1f, {
            String.format(Locale.ROOT, "%.0f ms", it)
        }) { update(comp.copy(attackMs = it)) }
        ValueSlider("Soltura", comp.releaseMs, CompressorSettings.MIN_RELEASE_MS, CompressorSettings.MAX_RELEASE_MS, 10f, {
            String.format(Locale.ROOT, "%.0f ms", it)
        }) { update(comp.copy(releaseMs = it)) }
    }
}

@Composable
private fun LevelerControls(lev: LevelerSettings) {
    val status by ResonareState.capture.collectAsState()
    fun update(l: LevelerSettings) = updateEq { it.copy(leveler = l) }
    DbSlider("Alvo", lev.targetDb, LevelerSettings.MIN_TARGET_DB, LevelerSettings.MAX_TARGET_DB) { update(lev.copy(targetDb = it)) }
    DbSlider("Sobe até", lev.maxGainDb, 0f, LevelerSettings.MAX_GAIN_DB) { update(lev.copy(maxGainDb = it)) }
    SubTitle("Velocidade")
    val speeds = listOf(LevelerSettings.SLOW, LevelerSettings.NORMAL, LevelerSettings.FAST)
    ChoiceRow(listOf("Lento", "Normal", "Rápido"), speeds.indexOf(lev.speedDbPerS)) { i -> update(lev.copy(speedDbPerS = speeds[i])) }
    if (status is CaptureStatus.Running && lev.enabled) {
        val gain = rememberMeter { ResonareState.levelerGainDb }
        MeterRow("Ganho agora", abs(gain) / 12f, fmtDb(gain), Rc.accent)
    }
}

@Composable
private fun LimiterControls(lim: LimiterSettings) {
    val status by ResonareState.capture.collectAsState()
    fun update(l: LimiterSettings) = updateEq { it.copy(limiter = l) }
    DbSlider("Ganho", lim.driveDb, 0f, LimiterSettings.MAX_DRIVE_DB) { update(lim.copy(driveDb = it)) }
    DbSlider("Teto", lim.ceilingDb, LimiterSettings.MIN_CEILING_DB, 0f) { update(lim.copy(ceilingDb = it)) }
    ValueSlider("Soltura", lim.releaseMs, LimiterSettings.MIN_RELEASE_MS, LimiterSettings.MAX_RELEASE_MS, 10f, {
        String.format(Locale.ROOT, "%.0f ms", it)
    }) { update(lim.copy(releaseMs = it)) }
    if (status is CaptureStatus.Running) {
        val r = rememberMeter { ResonareState.limiterReductionDb }
        MeterRow("Redução", -r / 12f, String.format(Locale.ROOT, "%.1f dB", r).replace('.', ','))
    }
}

@Composable
private fun ConvolverControls(conv: ConvolverSettings, onImportImpulse: () -> Unit) {
    val status by ResonareState.capture.collectAsState()
    val loaded by ResonareState.convolverStatus.collectAsState()
    val library by ResonareState.impulses.collectAsState()
    val context = LocalContext.current.applicationContext
    fun update(c: ConvolverSettings) = updateEq { it.copy(convolver = c) }
    val selected = conv.irName
    val inLibrary = selected != null && library.any { it.name.equals(selected, ignoreCase = true) }

    when {
        status !is CaptureStatus.Running ->
            Note("O convolver só toca no modo captura. Ligue a captura em Ajustes para ouvir.", Rc.warn)
        selected != null && !inLibrary -> Unit // aviso logo abaixo
        conv.enabled -> when (val l = loaded) {
            is ResonareState.ImpulseStatus.Loaded -> Note("Tocando ${ImpulseNames.display(l.name)} · ${l.info}", Rc.cyan)
            is ResonareState.ImpulseStatus.Failed -> Note(l.message, Rc.warn)
            ResonareState.ImpulseStatus.None -> if (selected == null) Note("Escolha um arquivo abaixo.", Rc.muted)
        }
    }
    if (selected != null && !inLibrary) {
        Note("Este som usa \"$selected\", que ainda não está no app. Importe o arquivo para o convolver funcionar.", Rc.warn)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SubTitle("Arquivo (IR)")
        Grow()
        SmallButton("Importar .irs / .wav", soft = false, onClick = onImportImpulse)
    }
    if (library.isEmpty()) {
        Note("Nenhum arquivo ainda. Importe um .irs do ViPER4Android ou um .wav (veja ⓘ).")
    }
    library.forEach { entry ->
        val isSel = entry.name.equals(selected, ignoreCase = true)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (isSel) Rc.accentSoft else Rc.surface2)
                .clickable { update(conv.copy(irName = entry.name, enabled = true)) }
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    ImpulseNames.display(entry.name),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                )
                Text(entry.info ?: "Arquivo com problema", style = MaterialTheme.typography.bodySmall, color = if (entry.info == null) Rc.warn else Rc.muted)
            }
            if (isSel) Icon(RIcons.Check, "Escolhido", tint = Rc.accent, modifier = Modifier.size(20.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        if (isSel) update(conv.copy(irName = null, enabled = false))
                        Thread { ImpulseLibrary.delete(context, entry.name) }.start()
                    }
                    .padding(10.dp),
            ) { Icon(RIcons.Close, "Apagar ${entry.name}", tint = Rc.muted, modifier = Modifier.size(18.dp)) }
        }
    }

    ValueSlider("Mistura", conv.mix * 100f, 0f, 100f, 5f, { String.format(Locale.ROOT, "%.0f%%", it) }) {
        update(conv.copy(mix = it / 100f))
    }
    DbSlider("Ganho", conv.gainDb, ConvolverSettings.MIN_GAIN_DB, ConvolverSettings.MAX_GAIN_DB) { update(conv.copy(gainDb = it)) }
    Advanced("Cross-channel") {
        ValueSlider("Cross-channel", conv.crossChannel * 100f, 0f, 100f, 5f, { String.format(Locale.ROOT, "%.0f%%", it) }) {
            update(conv.copy(crossChannel = it / 100f))
        }
        Note("Mistura o outro canal antes da convolução. 100% = mono (útil com IR feita para um canal só).")
    }
}

@Composable
private fun SurroundControls(su: SurroundSettings, crossfeedOn: Boolean, onImportSofa: () -> Unit) {
    val status by ResonareState.capture.collectAsState()
    val built by ResonareState.surroundStatus.collectAsState()
    val files by ResonareState.sofaFiles.collectAsState()
    val current by ResonareState.currentOutput.collectAsState()
    val context = LocalContext.current.applicationContext
    fun update(n: SurroundSettings) = updateEq { it.copy(surround = n) }
    val onSpeaker = current?.kind == OutputKind.SPEAKER

    when {
        status !is CaptureStatus.Running ->
            Note("O surround só toca no modo captura. Ligue a captura em Ajustes para ouvir.", Rc.warn)
        su.enabled && su.onlyHeadphones && onSpeaker ->
            Note("Tocando no alto-falante do celular: surround em pausa (volta sozinho no fone).", Rc.muted)
        su.enabled -> when (val b = built) {
            is ResonareState.SurroundStatus.Ready -> Note("Tocando com ${b.hrtf}" + (current?.let { " em ${it.name}" } ?: ""), Rc.cyan)
            is ResonareState.SurroundStatus.Failed -> Note(b.message, Rc.warn)
            ResonareState.SurroundStatus.None -> Unit
        }
    }
    if (su.enabled && crossfeedOn) {
        Note("O crossfeed também está ligado. Com o surround, ele costuma sobrar: desligue se o som ficar estreito.", Rc.muted)
    }

    SubTitle("HRTF")
    ChoiceRow(SurroundSource.entries.map { it.label }, SurroundSource.entries.indexOf(su.source)) { i ->
        val src = SurroundSource.entries[i]
        update(su.copy(source = src, sofaName = if (src == SurroundSource.FILE) su.sofaName ?: files.firstOrNull()?.name else su.sofaName))
    }
    if (su.source == SurroundSource.FILE) {
        val selected = su.sofaName
        Row(verticalAlignment = Alignment.CenterVertically) {
            SubTitle("Arquivo .sofa")
            Grow()
            SmallButton("Importar .sofa", soft = false, onClick = onImportSofa)
        }
        if (files.isEmpty()) Note("Nenhum arquivo ainda. Importe um .sofa de HRIR (veja ⓘ para onde baixar).")
        if (selected != null && files.none { it.name.equals(selected, ignoreCase = true) }) {
            Note("Este som usa \"${SofaNames.display(selected)}\", que não está no app. Importe o arquivo.", Rc.warn)
        }
        files.forEach { entry ->
            val isSel = entry.name.equals(selected, ignoreCase = true)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isSel) Rc.accentSoft else Rc.surface2)
                    .clickable { update(su.copy(sofaName = entry.name, enabled = true)) }
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        SofaNames.display(entry.name),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Text(entry.info ?: "Arquivo com problema", style = MaterialTheme.typography.bodySmall, color = if (entry.info == null) Rc.warn else Rc.muted)
                }
                if (isSel) Icon(RIcons.Check, "Escolhido", tint = Rc.accent, modifier = Modifier.size(20.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (isSel) update(su.copy(sofaName = null, source = SurroundSource.SIMPLE))
                            Thread { SofaLibrary.delete(context, entry.name) }.start()
                        }
                        .padding(10.dp),
                ) { Icon(RIcons.Close, "Apagar ${entry.name}", tint = Rc.muted, modifier = Modifier.size(18.dp)) }
            }
        }
    }

    SubTitle("Intensidade")
    val levels = SurroundSettings.Intensity.entries
    ChoiceRow(levels.map { it.label }, su.intensity()?.let { levels.indexOf(it) } ?: -1) { i -> update(su.withIntensity(levels[i])) }
    ValueSlider("Mistura", su.mix * 100f, 0f, 100f, 5f, { String.format(Locale.ROOT, "%.0f%%", it) }) {
        update(su.copy(mix = it / 100f))
    }
    LabeledSwitch("Só em fones (pausa no alto-falante)", su.onlyHeadphones) { update(su.copy(onlyHeadphones = it)) }
    Advanced("Ângulo · distância · tamanho e quantidade de sala · ganho") {
        ValueSlider("Ângulo", su.angleDeg, SurroundSettings.MIN_ANGLE, SurroundSettings.MAX_ANGLE, 5f, {
            String.format(Locale.ROOT, "±%.0f°", it)
        }) { update(su.copy(angleDeg = it)) }
        ValueSlider("Distância", su.distanceM, SurroundSettings.MIN_DISTANCE, SurroundSettings.MAX_DISTANCE, 0.5f, {
            String.format(Locale.ROOT, "%.1f m", it).replace('.', ',')
        }) { update(su.copy(distanceM = it)) }
        ValueSlider("Tamanho", su.roomSize * 100f, 0f, 100f, 5f, {
            when {
                it < 25f -> "Pequena"
                it < 60f -> "Média"
                else -> "Grande"
            }
        }) { update(su.copy(roomSize = it / 100f)) }
        ValueSlider("Sala", su.reverb * 100f, 0f, 100f, 5f, { String.format(Locale.ROOT, "%.0f%%", it) }) {
            update(su.copy(reverb = it / 100f))
        }
        DbSlider("Ganho", su.gainDb, SurroundSettings.MIN_GAIN_DB, SurroundSettings.MAX_GAIN_DB) { update(su.copy(gainDb = it)) }
        Note("Ângulo maior abre o palco. \"Tamanho\" é o tamanho da sala; \"Sala\" é quanto dela você ouve (0% = só a cabeça, som seco).")
    }
}

@Composable
private fun CrossfeedControls(xf: CrossfeedSettings) {
    fun update(x: CrossfeedSettings) = updateEq { it.copy(crossfeed = x) }
    SubTitle("Intensidade")
    ChoiceRow(
        CrossfeedSettings.PRESETS.map { it.label },
        CrossfeedSettings.PRESETS.indexOfFirst { it.cutoffHz == xf.cutoffHz && it.feedDb == xf.feedDb },
    ) { i ->
        val p = CrossfeedSettings.PRESETS[i]
        update(xf.copy(cutoffHz = p.cutoffHz, feedDb = p.feedDb))
    }
    ValueSlider("Corte", xf.cutoffHz, CrossfeedSettings.MIN_CUTOFF_HZ, CrossfeedSettings.MAX_CUTOFF_HZ, 10f, { fmtHz(it) }) {
        update(xf.copy(cutoffHz = it))
    }
    ValueSlider("Separação", xf.feedDb, CrossfeedSettings.MIN_FEED_DB, CrossfeedSettings.MAX_FEED_DB, 0.5f, {
        String.format(Locale.ROOT, "%.1f dB", it).replace('.', ',')
    }) { update(xf.copy(feedDb = it)) }
}

@Composable
private fun SpeakerControls(sp: SpeakerSettings) {
    val current by ResonareState.currentOutput.collectAsState()
    val status by ResonareState.capture.collectAsState()
    fun update(n: SpeakerSettings) = updateEq { it.copy(speaker = n) }
    if (sp.enabled) {
        val out = current
        val onSpeaker = out?.kind == OutputKind.SPEAKER
        Note(
            when {
                out == null -> "Saída atual ainda desconhecida: a otimização está valendo."
                onSpeaker -> "Tocando no alto-falante: otimização ativa."
                sp.onlySpeaker -> "Tocando em ${out.name}: otimização em pausa (volta sozinha no alto-falante)."
                else -> "Tocando em ${out.name}: otimização ativa mesmo fora do alto-falante."
            },
            if (onSpeaker || out == null || !sp.onlySpeaker) Rc.cyan else Rc.muted,
        )
    }
    ValueSlider("Corte", sp.cutoffHz, SpeakerSettings.MIN_CUTOFF_HZ, SpeakerSettings.MAX_CUTOFF_HZ, 10f, { fmtHz(it) }) {
        update(sp.copy(cutoffHz = it))
    }
    ValueSlider("Grave virtual", sp.virtualBass * 100f, 0f, 100f, 5f, { String.format(Locale.ROOT, "%.0f%%", it) }) {
        update(sp.copy(virtualBass = it / 100f))
    }
    LabeledSwitch("Proteção (segura grave forte)", sp.protect) { update(sp.copy(protect = it)) }
    LabeledSwitch("Só no alto-falante", sp.onlySpeaker) { update(sp.copy(onlySpeaker = it)) }
    if (status is CaptureStatus.Running && sp.enabled && sp.protect) {
        val r = rememberMeter { ResonareState.speakerProtectionDb }
        MeterRow("Proteção", -r / 12f, String.format(Locale.ROOT, "%.1f dB", r).replace('.', ','))
    }
}

@Composable
private fun OutputControls(o: OutputSettings) {
    fun update(n: OutputSettings) = updateEq { it.copy(output = n) }
    DbSlider("Volume", o.volumeDb, OutputSettings.MIN_VOLUME_DB, OutputSettings.MAX_VOLUME_DB) { update(o.copy(volumeDb = it)) }
    ValueSlider("Balanço", o.balance * 100f, -100f, 100f, 5f, { balanceLabel(it) }) { update(o.copy(balance = it / 100f)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Centralizar", soft = false) { update(o.copy(balance = 0f)) }
        SmallButton("Zerar", soft = false) { update(OutputSettings()) }
    }
}
