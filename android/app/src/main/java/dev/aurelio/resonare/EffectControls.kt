package dev.aurelio.resonare

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.CompressorBandSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.DialogueSettings
import dev.aurelio.resonare.audio.GameModeSettings
import dev.aurelio.resonare.audio.LevelerWindow
import dev.aurelio.resonare.audio.DynamicBandSettings
import dev.aurelio.resonare.audio.DynamicBandType
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.StereoImageSettings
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
    PSYCHO_BASS("Grave psicoacústico", "Grave virtual", RIcons.PsychoBass, true),
    CLARITY("Clarity", "Clarity", RIcons.Clarity, false),
    SPECTRUM_EXTENSION("Extensão de espectro", "Extensão", RIcons.SpectrumExt, true),
    TUBE("Simulador de válvula", "Válvula", RIcons.Tube, true),
    TAPE("Gravador de fita", "Fita", RIcons.Tape, true),
    DIALOGUE("Realce de diálogo", "Diálogo", RIcons.Dialogue, false),
    GAME("Modo jogo", "Jogo", RIcons.Game, false),
    DYNAMIC_EQ("EQ dinâmico", "EQ dinâmico", RIcons.DynamicEq, true),
    COMPRESSOR("Compressor multibanda", "Compressor", RIcons.Compressor, false),
    FET_COMPRESSOR("Compressor FET", "FET", RIcons.Fet, true),
    LEVELER("Volume uniforme", "Vol. uniforme", RIcons.Leveler, true),
    LIMITER("Limitador", "Limitador", RIcons.Limiter, false),
    CONVOLVER("Convolver", "Convolver", RIcons.Convolver, true),
    SURROUND("Surround virtual", "Surround", RIcons.Surround, true),
    REVERB("Reverberação", "Reverb", RIcons.Reverb, true),
    CROSSFEED("Crossfeed", "Crossfeed", RIcons.Crossfeed, true),
    STEREO_IMAGE("Imagem estéreo", "Imagem", RIcons.StereoImage, true),
    SPATIAL_EQ("EQ espacial", "EQ espacial", RIcons.SpatialEq, true),
    SPEAKER("Otimização de alto-falante", "Alto-falante", RIcons.Phone, false),
    OUTPUT("Volume e balanço", "Volume", RIcons.Volume, false, hasSwitch = false),
    ;

    /**
     * Muda o desenho do espectro (tom). Os outros (dinâmica e espaço) mostram
     * nível e correlação na janela de ajuste.
     */
    val tonal: Boolean
        get() = this in setOf(BASS, PSYCHO_BASS, CLARITY, SPECTRUM_EXTENSION, TUBE, TAPE, DIALOGUE, GAME, DYNAMIC_EQ, SPEAKER, CONVOLVER)

    fun isOn(eq: EqSettings): Boolean = when (this) {
        BASS -> eq.bass.enabled
        PSYCHO_BASS -> eq.psychoBass.enabled
        CLARITY -> eq.clarity.enabled
        DIALOGUE -> eq.dialogue.enabled
        GAME -> eq.gameMode.enabled
        DYNAMIC_EQ -> eq.dynamicEq.enabled
        STEREO_IMAGE -> eq.stereoImage.enabled
        SPATIAL_EQ -> eq.spatialEq.enabled
        COMPRESSOR -> eq.compressor.enabled
        LEVELER -> eq.leveler.enabled
        LIMITER -> eq.limiter.enabled
        CONVOLVER -> eq.convolver.enabled
        SURROUND -> eq.surround.enabled
        CROSSFEED -> eq.crossfeed.enabled
        SPEAKER -> eq.speaker.enabled
        TUBE -> eq.tube.enabled
        TAPE -> eq.tape.enabled
        SPECTRUM_EXTENSION -> eq.spectrumExtension.enabled
        FET_COMPRESSOR -> eq.fetCompressor.enabled
        REVERB -> eq.reverb.enabled
        OUTPUT -> true
    }

    fun withOn(eq: EqSettings, on: Boolean): EqSettings = when (this) {
        BASS -> eq.copy(bass = eq.bass.copy(enabled = on))
        PSYCHO_BASS -> eq.copy(psychoBass = eq.psychoBass.copy(enabled = on))
        CLARITY -> eq.copy(clarity = eq.clarity.copy(enabled = on))
        DIALOGUE -> eq.copy(dialogue = eq.dialogue.copy(enabled = on))
        GAME -> eq.copy(gameMode = eq.gameMode.copy(enabled = on))
        DYNAMIC_EQ -> eq.copy(dynamicEq = eq.dynamicEq.copy(enabled = on))
        STEREO_IMAGE -> eq.copy(stereoImage = eq.stereoImage.copy(enabled = on))
        SPATIAL_EQ -> eq.copy(spatialEq = eq.spatialEq.copy(enabled = on))
        COMPRESSOR -> eq.copy(compressor = eq.compressor.copy(enabled = on))
        LEVELER -> eq.copy(leveler = eq.leveler.copy(enabled = on))
        LIMITER -> eq.copy(limiter = eq.limiter.copy(enabled = on))
        CONVOLVER -> eq.copy(convolver = eq.convolver.copy(enabled = on))
        SURROUND -> eq.copy(surround = eq.surround.copy(enabled = on))
        CROSSFEED -> eq.copy(crossfeed = eq.crossfeed.copy(enabled = on))
        SPEAKER -> eq.copy(speaker = eq.speaker.copy(enabled = on))
        TUBE -> eq.copy(tube = eq.tube.copy(enabled = on))
        TAPE -> eq.copy(tape = eq.tape.copy(enabled = on))
        SPECTRUM_EXTENSION -> eq.copy(spectrumExtension = eq.spectrumExtension.copy(enabled = on))
        FET_COMPRESSOR -> eq.copy(fetCompressor = eq.fetCompressor.copy(enabled = on))
        REVERB -> eq.copy(reverb = eq.reverb.copy(enabled = on))
        OUTPUT -> eq
    }

    /**
     * Resumo de uma linha dos ajustes atuais. [mine] é o nome do pronto do usuário que
     * bate com o efeito agora: entra no lugar de "Personalizado" (ou na frente do resumo).
     */
    fun summary(eq: EqSettings, mine: String? = null): String {
        val base = baseSummary(eq)
        return when {
            mine == null -> base
            "Personalizado" in base -> base.replace("Personalizado", mine)
            else -> "$mine · $base"
        }
    }

    private fun baseSummary(eq: EqSettings): String = when (this) {
        BASS -> "${fmtDb(eq.bass.gainDb)} até ${fmtHz(eq.bass.frequencyHz)}" + if (eq.bass.dynamic) " · dinâmico" else ""
        CLARITY -> "${eq.clarity.mode.label} · ${fmtDb(eq.clarity.gainDb)}"
        DIALOGUE -> (eq.dialogue.preset()?.label ?: "Personalizado") + if (eq.dialogue.adaptive) " · automático" else " · sempre"
        GAME -> (eq.gameMode.preset()?.label ?: "Personalizado") + if (eq.gameMode.lowLatency) " · baixa latência" else ""
        PSYCHO_BASS -> (eq.psychoBass.preset()?.label ?: "Personalizado") + " · até ${fmtHz(eq.psychoBass.cutoffHz)}"
        DYNAMIC_EQ -> dynamicSummary(eq.dynamicEq)
        STEREO_IMAGE -> stereoSummary(eq.stereoImage)
        SPATIAL_EQ -> spatialSummary(eq.spatialEq)
        COMPRESSOR -> "3 bandas · " + (CompressorSettings.PRESETS.firstOrNull { eq.compressor.withPreset(it) == eq.compressor }?.label ?: "Personalizado")
        LEVELER -> "Alvo ${fmtLufs(eq.leveler.targetDb)} · ${eq.leveler.window.label}"
        LIMITER -> "Teto ${fmtDb(eq.limiter.ceilingDb)}" + if (eq.limiter.driveDb > 0f) " · ganho ${fmtDb(eq.limiter.driveDb)}" else ""
        CONVOLVER -> (eq.convolver.irName?.let { ImpulseNames.display(it) } ?: "Nenhum arquivo") +
            if (eq.convolver.mix < 1f) " · mistura ${(eq.convolver.mix * 100).roundToInt()}%" else ""
        SURROUND -> surroundSummary(eq.surround)
        CROSSFEED -> (CrossfeedSettings.PRESETS.firstOrNull { it.cutoffHz == eq.crossfeed.cutoffHz && it.feedDb == eq.crossfeed.feedDb }?.label ?: "Personalizado") + " · só no fone"
        SPEAKER -> "Corte ${fmtHz(eq.speaker.cutoffHz)}" + if (eq.speaker.onlySpeaker) " · só no alto-falante" else ""
        OUTPUT -> "Volume ${fmtDb(eq.output.volumeDb)} · ${balanceLabel(eq.output.balance * 100f)}"
        TUBE -> tubeSummary(eq.tube)
        TAPE -> tapeSummary(eq.tape)
        SPECTRUM_EXTENSION -> spectrumExtensionSummary(eq.spectrumExtension)
        FET_COMPRESSOR -> fetSummary(eq.fetCompressor)
        REVERB -> reverbSummary(eq.reverb)
    }

    /** O que aparece no bloco do Início. */
    fun tileValue(eq: EqSettings, mine: String? = null): String = if (!isOn(eq)) "Desligado" else when (this) {
        BASS -> mine ?: (fmtDb(eq.bass.gainDb) + if (eq.bass.dynamic) " · dinâmico" else "")
        LIMITER -> mine ?: "Teto ${fmtDb(eq.limiter.ceilingDb)}"
        CROSSFEED -> summary(eq, mine).removeSuffix(" · só no fone")
        COMPRESSOR -> summary(eq, mine).removePrefix("3 bandas · ")
        else -> summary(eq, mine)
    }

    @Composable
    fun info(): InfoContent = when (this) {
        BASS -> Infos.BASS
        CLARITY -> Infos.CLARITY
        DIALOGUE -> Infos.DIALOGUE
        GAME -> Infos.GAME
        PSYCHO_BASS -> Infos.PSYCHO_BASS
        DYNAMIC_EQ -> Infos.DYNAMIC_EQ
        STEREO_IMAGE -> Infos.STEREO_IMAGE
        SPATIAL_EQ -> Infos.SPATIAL_EQ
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
        TUBE -> Infos.TUBE
        TAPE -> Infos.TAPE
        SPECTRUM_EXTENSION -> Infos.SPECTRUM_EXTENSION
        FET_COMPRESSOR -> Infos.FET_COMPRESSOR
        REVERB -> Infos.REVERB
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

internal fun pct(v: Float) = String.format(Locale.ROOT, "%.0f%%", v)

private fun stereoSummary(s: StereoImageSettings): String =
    s.preset()?.label?.let { "$it · ${pct(s.midWidth)}" }
        ?: ("Largura ${pct(s.midWidth)}" + if (s.lowWidth == 0f) " · grave no centro" else " · graves ${pct(s.lowWidth)}")

private fun spatialSummary(s: SpatialEqSettings): String {
    val n = s.bands.count { it.enabled }
    val count = if (n == 1) "1 banda" else "$n bandas"
    return count + " · " + (s.preset()?.label ?: "Personalizado") + " · sala " + s.room.label.lowercase(Locale.ROOT)
}

private fun dynamicSummary(d: DynamicEqSettings): String {
    val n = d.bands.count { it.enabled }
    val count = if (n == 1) "1 banda" else "$n bandas"
    return count + " · " + (d.preset()?.label ?: "Personalizado")
}

/** "-16 LUFS", "-14,5 LUFS". */
internal fun fmtLufs(v: Float): String = fmtDb(v).removeSuffix(" dB") + " LUFS"

internal fun balanceLabel(v: Float): String {
    val r = v.roundToInt()
    return when {
        r == 0 -> "Centro"
        r < 0 -> "Esq. ${abs(r)}%"
        else -> "Dir. $r%"
    }
}

internal fun updateEq(change: (EqSettings) -> EqSettings) = ResonareState.eq.update(change)

/** Linha da lista de efeitos, ligada ao estado. */
@Composable
internal fun EffectListRow(effect: Effect, onOpen: (Effect) -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    EffectRow(
        title = effect.title,
        summary = effect.summary(eq, rememberActiveMine(effect, eq)),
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
        // Altura fixa para todas as janelas de efeito: trocar de pronto, adicionar ou tirar
        // banda não muda o tamanho da janela; o que não cabe rola aqui dentro, para baixo.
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
            EffectMonitor(effect, eq)
            when (effect) {
                Effect.BASS -> BassControls(eq.bass)
                Effect.PSYCHO_BASS -> PsychoBassControls(eq.psychoBass, eq.bass.enabled)
                Effect.CLARITY -> ClarityControls(eq.clarity)
                Effect.DIALOGUE -> DialogueControls(eq.dialogue, eq.clarity.enabled && eq.clarity.mode == ClarityMode.PRESENCE)
                Effect.GAME -> GameControls(eq.gameMode, eq.compressor.enabled)
                Effect.DYNAMIC_EQ -> DynamicEqControls(eq.dynamicEq)
                Effect.STEREO_IMAGE -> StereoImageControls(eq.stereoImage, eq.surround.enabled || eq.crossfeed.enabled)
                Effect.SPATIAL_EQ -> SpatialEqControls(eq.spatialEq, eq.surround.enabled)
                Effect.COMPRESSOR -> CompressorControls(eq.compressor)
                Effect.LEVELER -> LevelerControls(eq.leveler)
                Effect.LIMITER -> LimiterControls(eq.limiter)
                Effect.CONVOLVER -> ConvolverControls(eq.convolver, onImportImpulse)
                Effect.SURROUND -> SurroundControls(eq.surround, eq.crossfeed.enabled, onImportSofa)
                Effect.CROSSFEED -> CrossfeedControls(eq.crossfeed)
                Effect.SPEAKER -> SpeakerControls(eq.speaker)
                Effect.OUTPUT -> OutputControls(eq.output)
                Effect.TUBE -> TubeControls(eq.tube)
                Effect.TAPE -> TapeControls(eq.tape)
                Effect.SPECTRUM_EXTENSION -> SpectrumExtensionControls(eq.spectrumExtension)
                Effect.FET_COMPRESSOR -> FetControls(eq.fetCompressor, eq.compressor.enabled)
                Effect.REVERB -> ReverbControls(eq.reverb, eq.convolver.enabled || eq.surround.enabled)
            }
        }
    }
}

@Composable
internal fun SubTitle(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

/** Bloco recolhível "Ajustes avançados". */
@Composable
internal fun Advanced(detail: String, content: @Composable () -> Unit) {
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
    MyPresetsRow(Effect.BASS)
    LabeledSwitch("Dinâmico (segura grave forte)", bass.dynamic) { update(bass.copy(dynamic = it)) }
}

/** Aviso dos efeitos que só tocam no modo captura (com a captura parada). */
@Composable
internal fun CaptureOnlyNote(name: String) {
    val status by ResonareState.capture.collectAsState()
    if (status !is CaptureStatus.Running) {
        Note("$name só toca no modo captura. Ligue a captura em Ajustes para ouvir. No Spotify (modo sessão) fica desligado.", Rc.warn)
    }
}

/** Controle em escala log (frequência, Q, tempos), no estilo do ValueSlider. */
@Composable
internal fun LogValueSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    format: (Float) -> String,
    round: (Float) -> Float = { it },
    onChange: (Float) -> Unit,
) {
    val lmin = kotlin.math.ln(min.toDouble())
    val lmax = kotlin.math.ln(max.toDouble())
    val t = ((kotlin.math.ln(value.toDouble().coerceIn(min.toDouble(), max.toDouble())) - lmin) / (lmax - lmin)).toFloat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(84.dp), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        RSlider(
            value = t,
            onValueChange = { x -> onChange(round(Math.exp(lmin + (lmax - lmin) * x).toFloat()).coerceIn(min, max)) },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(format(value), modifier = Modifier.width(66.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
    }
}

internal fun roundHz(f: Float): Float = when {
    f < 100 -> Math.round(f).toFloat()
    f < 1000 -> Math.round(f / 5) * 5f
    f < 10000 -> Math.round(f / 50) * 50f
    else -> Math.round(f / 100) * 100f
}

internal fun fmtMs(v: Float) =
    if (v < 10f) String.format(Locale.ROOT, "%.1f ms", v).replace('.', ',') else String.format(Locale.ROOT, "%.0f ms", v)

internal fun roundMs(v: Float) = if (v < 10f) Math.round(v * 2) / 2f else if (v < 100f) Math.round(v).toFloat() else Math.round(v / 10) * 10f

@Composable
private fun PsychoBassControls(pb: PsychoBassSettings, bassOn: Boolean) {
    fun update(n: PsychoBassSettings) = updateEq { it.copy(psychoBass = n) }
    CaptureOnlyNote("O grave psicoacústico")
    SubTitle("Pronto para")
    ChoiceRow(PsychoBassSettings.PRESETS.map { it.label }, pb.preset()?.let { PsychoBassSettings.PRESETS.indexOf(it) } ?: -1) { i ->
        update(pb.withPreset(PsychoBassSettings.PRESETS[i]))
    }
    MyPresetsRow(Effect.PSYCHO_BASS)
    ValueSlider("Abaixo de", pb.cutoffHz, PsychoBassSettings.MIN_CUTOFF_HZ, PsychoBassSettings.MAX_CUTOFF_HZ, 5f, { fmtHz(it) }) {
        update(pb.copy(cutoffHz = it))
    }
    ValueSlider("Intensidade", pb.intensity * 100f, 0f, 100f, 5f, { pct(it) }) { update(pb.copy(intensity = it / 100f)) }
    SubTitle("Harmônicos até o")
    val orders = (PsychoBassSettings.MIN_HARMONICS..PsychoBassSettings.MAX_HARMONICS).toList()
    ChoiceRow(orders.map { "${it}º" }, orders.indexOf(pb.harmonics)) { i -> update(pb.copy(harmonics = orders[i])) }
    ValueSlider("Grave original", pb.originalLevel * 100f, 0f, 100f, 5f, { pct(it) }) { update(pb.copy(originalLevel = it / 100f)) }
    if (pb.enabled && bassOn) {
        Note("O reforço de graves também está ligado. Se o grave embolar, abaixe um dos dois.", Rc.muted)
    }
}

@Composable
private fun StereoImageControls(st: StereoImageSettings, spaceOn: Boolean) {
    val status by ResonareState.capture.collectAsState()
    fun update(n: StereoImageSettings) = updateEq { it.copy(stereoImage = n) }
    CaptureOnlyNote("A imagem estéreo")
    if (st.enabled && spaceOn && st.midWidth > 130f) {
        Note("O surround ou o crossfeed também estão ligados: eles já mexem no palco. Use pouca largura junto com eles.", Rc.muted)
    }
    SubTitle("Palco")
    ChoiceRow(StereoImageSettings.PRESETS.map { it.label }, st.preset()?.let { StereoImageSettings.PRESETS.indexOf(it) } ?: -1) { i ->
        update(st.withPreset(StereoImageSettings.PRESETS[i]))
    }
    MyPresetsRow(Effect.STEREO_IMAGE)
    ValueSlider("Largura", st.midWidth, 0f, StereoImageSettings.MAX_WIDTH, 5f, { pct(it) }) { update(st.withWidth(it)) }
    ValueSlider("Graves", st.lowWidth, 0f, StereoImageSettings.MAX_WIDTH, 5f, { if (it == 0f) "Centro" else pct(it) }) {
        update(st.copy(lowWidth = it))
    }
    if (status is CaptureStatus.Running) {
        val c = rememberMeter { ResonareState.stereoCorrelation }
        MeterRow(
            "Correlação",
            (c + 1f) / 2f,
            String.format(Locale.ROOT, "%+.2f", c).replace('.', ','),
            if (c < 0f) Rc.warn else Rc.cyan,
        )
        Note("+1 = quase mono · 0 = bem aberto · negativo = fase invertida (abaixe a largura).")
    }
    Advanced("Agudos separados · divisão das faixas") {
        ValueSlider("Agudos", st.highWidth, 0f, StereoImageSettings.MAX_WIDTH, 5f, { pct(it) }) { update(st.copy(highWidth = it)) }
        ValueSlider(
            "Graves até", st.lowCrossoverHz, StereoImageSettings.MIN_LOW_CROSSOVER_HZ, StereoImageSettings.MAX_LOW_CROSSOVER_HZ, 10f, { fmtHz(it) },
        ) { update(st.copy(lowCrossoverHz = it)) }
        ValueSlider(
            "Agudos de", st.highCrossoverHz, StereoImageSettings.MIN_HIGH_CROSSOVER_HZ, StereoImageSettings.MAX_HIGH_CROSSOVER_HZ, 100f, { fmtHz(it) },
        ) { update(st.copy(highCrossoverHz = it)) }
        Note("\"Largura\" mexe em médios e agudos juntos; aqui os agudos podem ir mais longe (ou menos) que os médios.")
    }
}

private fun bandSummary(b: DynamicBandSettings): String {
    val where = when (b.type) {
        DynamicBandType.PEAK -> "Sino ${fmtHz(b.frequencyHz)}"
        DynamicBandType.LOW_SHELF -> "Graves até ${fmtHz(b.frequencyHz)}"
        DynamicBandType.HIGH_SHELF -> "Agudos de ${fmtHz(b.frequencyHz)}"
    }
    val action = if (b.rangeDb < 0f) "corta até ${fmtDb(b.rangeDb)}" else "reforça até ${fmtDb(b.rangeDb)}"
    val side = if (b.below) "abaixo de" else "acima de"
    return "$where · $action $side ${fmtDb(b.thresholdDb).removeSuffix(" dB")} dB"
}

@Composable
private fun DynamicEqControls(de: DynamicEqSettings) {
    val status by ResonareState.capture.collectAsState()
    var open by remember { mutableStateOf(-1) }
    fun update(n: DynamicEqSettings) = updateEq { it.copy(dynamicEq = n) }
    // Um pronto (da lista "Prontos") pode trazer menos bandas: a aberta some junto.
    LaunchedEffect(de.bands.size) { if (open >= de.bands.size) open = -1 }
    CaptureOnlyNote("O EQ dinâmico")
    MyPresetsRow(Effect.DYNAMIC_EQ)
    Row(verticalAlignment = Alignment.CenterVertically) {
        SubTitle("Bandas")
        Grow()
        SmallButton("Adicionar banda", soft = false, enabled = de.bands.size < DynamicEqSettings.MAX_BANDS) {
            update(de.added())
            open = de.bands.size
        }
    }
    if (de.bands.isEmpty()) Note("Nenhuma banda. Escolha um em \"Prontos\" acima ou adicione uma banda.")
    val running = status is CaptureStatus.Running && de.enabled
    de.bands.forEachIndexed { i, band ->
        key(i) {
            DynamicBandCard(
                index = i,
                band = band,
                expanded = open == i,
                showMeter = running && band.enabled,
                onToggleOpen = { open = if (open == i) -1 else i },
                onChange = { update(de.withBand(i, it)) },
                onRemove = {
                    open = -1
                    update(de.removeAt(i))
                },
            )
        }
    }
}

@Composable
private fun DynamicBandCard(
    index: Int,
    band: DynamicBandSettings,
    expanded: Boolean,
    showMeter: Boolean,
    onToggleOpen: () -> Unit,
    onChange: (DynamicBandSettings) -> Unit,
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
            Column(Modifier.weight(1f)) {
                Text("Banda ${index + 1}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(bandSummary(band), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            }
            Icon(if (expanded) RIcons.Close else RIcons.Down, if (expanded) "Fechar" else "Ajustar", tint = Rc.muted, modifier = Modifier.size(18.dp))
            Switch(checked = band.enabled, onCheckedChange = { onChange(band.copy(enabled = it)) })
        }
        Column(
            Modifier.padding(start = 16.dp, end = 12.dp, bottom = if (expanded || showMeter) 14.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showMeter) {
                val g = rememberMeter { ResonareState.dynamicEqGainDb.getOrElse(index) { 0f } }
                val range = kotlin.math.abs(band.rangeDb).coerceAtLeast(1f)
                MeterRow("Agindo", kotlin.math.abs(g) / range, fmtDb(g), if (g < 0f) Rc.cyan else Rc.accent)
            }
            if (expanded) {
                SubTitle("Tipo")
                ChoiceRow(DynamicBandType.entries.map { it.label }, DynamicBandType.entries.indexOf(band.type)) { t ->
                    onChange(band.copy(type = DynamicBandType.entries[t]))
                }
                LogValueSlider(
                    when (band.type) {
                        DynamicBandType.PEAK -> "Frequência"
                        DynamicBandType.LOW_SHELF -> "Até"
                        DynamicBandType.HIGH_SHELF -> "A partir de"
                    },
                    band.frequencyHz, DynamicBandSettings.MIN_FREQ_HZ, DynamicBandSettings.MAX_FREQ_HZ, { fmtHz(it) }, ::roundHz,
                ) { onChange(band.copy(frequencyHz = it)) }
                if (band.type == DynamicBandType.PEAK) {
                    LogValueSlider(
                        "Q", band.q, DynamicBandSettings.MIN_Q, DynamicBandSettings.MAX_Q,
                        { String.format(Locale.ROOT, "%.2f", it).replace('.', ',') }, { Math.round(it * 20) / 20f },
                    ) { onChange(band.copy(q = it)) }
                }
                DbSlider("Limiar", band.thresholdDb, DynamicBandSettings.MIN_THRESHOLD_DB, 0f) { onChange(band.copy(thresholdDb = it)) }
                DbSlider("Faixa", band.rangeDb, -DynamicBandSettings.MAX_RANGE_DB, DynamicBandSettings.MAX_RANGE_DB) {
                    onChange(band.copy(rangeDb = it))
                }
                SubTitle("Age quando o som está")
                ChoiceRow(listOf("Acima do limiar", "Abaixo do limiar"), if (band.below) 1 else 0) { w -> onChange(band.copy(below = w == 1)) }
                LogValueSlider(
                    "Ataque", band.attackMs, DynamicBandSettings.MIN_ATTACK_MS, DynamicBandSettings.MAX_ATTACK_MS, ::fmtMs, ::roundMs,
                ) { onChange(band.copy(attackMs = it)) }
                LogValueSlider(
                    "Soltura", band.releaseMs, DynamicBandSettings.MIN_RELEASE_MS, DynamicBandSettings.MAX_RELEASE_MS, ::fmtMs, ::roundMs,
                ) { onChange(band.copy(releaseMs = it)) }
                Row {
                    Grow()
                    SmallButton("Remover banda", soft = false, onClick = onRemove)
                }
            }
        }
    }
}

@Composable
private fun ClarityControls(c: ClaritySettings) {
    fun update(n: ClaritySettings) = updateEq { it.copy(clarity = n) }
    SubTitle("Tipo")
    ChoiceRow(ClarityMode.entries.map { it.label }, ClarityMode.entries.indexOf(c.mode)) { i ->
        update(c.copy(mode = ClarityMode.entries[i]))
    }
    MyPresetsRow(Effect.CLARITY)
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
    MyPresetsRow(Effect.COMPRESSOR)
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
    CaptureOnlyNote("O volume uniforme")
    MyPresetsRow(Effect.LEVELER)
    SubTitle("Medida")
    ChoiceRow(LevelerWindow.entries.map { it.label }, LevelerWindow.entries.indexOf(lev.window)) { i ->
        update(lev.copy(window = LevelerWindow.entries[i]))
    }
    Note(
        if (lev.window == LevelerWindow.SONGS) {
            "Mede os últimos 3 s: iguala músicas, vídeos e apps sem achatar a dinâmica de cada faixa."
        } else {
            "Mede os últimos 0,4 s: segura o volume quase o tempo todo (bom para TV e vídeo à noite)."
        },
    )
    ValueSlider("Alvo", lev.targetDb, LevelerSettings.MIN_TARGET_DB, LevelerSettings.MAX_TARGET_DB, 0.5f, { fmtLufs(it) }) {
        update(lev.copy(targetDb = it))
    }
    DbSlider("Sobe até", lev.maxGainDb, 0f, LevelerSettings.MAX_GAIN_DB) { update(lev.copy(maxGainDb = it)) }
    SubTitle("Velocidade")
    val speeds = listOf(LevelerSettings.SLOW, LevelerSettings.NORMAL, LevelerSettings.FAST)
    ChoiceRow(listOf("Lento", "Normal", "Rápido"), speeds.indexOf(lev.speedDbPerS)) { i -> update(lev.copy(speedDbPerS = speeds[i])) }
    if (status is CaptureStatus.Running && lev.enabled) {
        val lufs = rememberMeter { ResonareState.levelerLoudnessLufs }
        val gain = rememberMeter { ResonareState.levelerGainDb }
        val silent = lufs <= -69.5f
        MeterRow("Medido", (lufs + 60f) / 60f, if (silent) "silêncio" else fmtLufs(lufs), Rc.cyan)
        MeterRow("Ganho agora", abs(gain) / 12f, fmtDb(gain), Rc.accent)
        if (!silent) Note("Saída perto de ${fmtLufs(lufs + gain)} (alvo ${fmtLufs(lev.targetDb)}).")
    }
}

@Composable
private fun DialogueControls(d: DialogueSettings, presenceOn: Boolean) {
    val status by ResonareState.capture.collectAsState()
    fun update(n: DialogueSettings) = updateEq { it.copy(dialogue = n) }
    if (status !is CaptureStatus.Running) {
        Note(
            "No modo sessão (Spotify) só entra o realce fixo da voz. Detectar a fala e abaixar o fundo só funcionam no modo captura.",
            Rc.warn,
        )
    }
    SubTitle("Intensidade")
    ChoiceRow(DialogueSettings.PRESETS.map { it.label }, d.preset()?.let { DialogueSettings.PRESETS.indexOf(it) } ?: -1) { i ->
        update(d.withPreset(DialogueSettings.PRESETS[i]))
    }
    MyPresetsRow(Effect.DIALOGUE)
    ValueSlider("Voz", d.amount * 100f, 0f, 100f, 5f, { fmtDb(it / 100f * DialogueSettings.MAX_BOOST_DB) }) {
        update(d.copy(amount = it / 100f))
    }
    ValueSlider("Fundo", d.background * 100f, 0f, 100f, 5f, {
        val k = 1f - DialogueSettings.MAX_DUCK * it / 100f
        fmtDb((20 * kotlin.math.log10(k.toDouble())).toFloat())
    }) { update(d.copy(background = it / 100f)) }
    LabeledSwitch("Só quando houver fala (automático)", d.adaptive) { update(d.copy(adaptive = it)) }
    if (status is CaptureStatus.Running && d.enabled) {
        val a = rememberMeter { ResonareState.dialogueActivity }
        MeterRow("Voz agora", a, pct(a * 100f), Rc.cyan)
        if (d.adaptive) Note("A barra sobe quando há fala no centro; em música ou silêncio o realce recua sozinho.")
    }
    if (d.enabled && presenceOn) {
        Note("O Clarity em Presença também realça a região da voz. Se ficar estridente, abaixe um dos dois.", Rc.muted)
    }
}

@Composable
private fun GameControls(g: GameModeSettings, compressorOn: Boolean) {
    val status by ResonareState.capture.collectAsState()
    fun update(n: GameModeSettings) = updateEq { it.copy(gameMode = n) }
    val running = status is CaptureStatus.Running
    if (!running) {
        Note(
            "No modo sessão (Spotify) só a presença dos passos e um corte leve de graves funcionam. Para jogos, ligue o modo captura.",
            Rc.warn,
        )
    }
    SubTitle("Estilo")
    ChoiceRow(GameModeSettings.PRESETS.map { it.label }, g.preset()?.let { GameModeSettings.PRESETS.indexOf(it) } ?: -1) { i ->
        update(g.withPreset(GameModeSettings.PRESETS[i]))
    }
    MyPresetsRow(Effect.GAME)
    ValueSlider("Passos", g.footsteps * 100f, 0f, 100f, 5f, { pct(it) }) { update(g.copy(footsteps = it / 100f)) }
    ValueSlider("Explosões", g.boom * 100f, 0f, 100f, 5f, { if (it == 0f) "Livres" else pct(it) }) {
        update(g.copy(boom = it / 100f))
    }
    ValueSlider("Sons baixos", g.quiet * 100f, 0f, 100f, 5f, { pct(it) }) { update(g.copy(quiet = it / 100f)) }
    ValueSlider("Posição", g.spatial * 100f, 0f, 100f, 5f, { pct(it) }) { update(g.copy(spatial = it / 100f)) }
    LabeledSwitch("Baixa latência (modo captura)", g.lowLatency) { update(g.copy(lowLatency = it)) }
    if (running) {
        val ms = rememberMeter { ResonareState.captureLatencyMs }
        val low = ResonareState.lowLatencyActive
        Note(
            "Atraso do Resonare agora: ~${ms.roundToInt()} ms" + (if (low) " (baixa latência)" else "") +
                ". O Android soma mais um pouco para levar o som até o app e de volta.",
            Rc.cyan,
        )
        if (g.enabled) {
            val foot = rememberMeter { ResonareState.gameFootstepDb }
            val boom = rememberMeter { ResonareState.gameBoomDb }
            val quiet = rememberMeter { ResonareState.gameQuietDb }
            MeterRow("Passos", foot / 9f, fmtDb(foot), Rc.accent)
            MeterRow("Explosões", -boom / 12f, fmtDb(boom), Rc.cyan)
            MeterRow("Baixos", quiet / 12f, fmtDb(quiet), Rc.accent)
        }
    } else {
        Note("O modo sessão não atrasa o som. A baixa latência vale para o modo captura.", Rc.muted)
    }
    if (g.enabled && compressorOn && g.quiet > 0f) {
        Note("O compressor também está ligado. Junto com \"Sons baixos\" o som pode ficar achatado; se cansar, desligue um dos dois.", Rc.muted)
    }
}

@Composable
private fun LimiterControls(lim: LimiterSettings) {
    val status by ResonareState.capture.collectAsState()
    fun update(l: LimiterSettings) = updateEq { it.copy(limiter = l) }
    MyPresetsRow(Effect.LIMITER)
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

    MyPresetsRow(Effect.CONVOLVER)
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
    MyPresetsRow(Effect.SURROUND)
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
    MyPresetsRow(Effect.CROSSFEED)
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
    MyPresetsRow(Effect.SPEAKER)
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
