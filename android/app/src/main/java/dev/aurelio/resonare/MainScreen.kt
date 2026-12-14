package dev.aurelio.resonare

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.ContentWatcher
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.settings.OutputDevice
import dev.aurelio.resonare.settings.OutputKind
import dev.aurelio.resonare.settings.UserPreset

internal enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Início", RIcons.Home),
    EQ("EQ", RIcons.Eq),
    EFFECTS("Efeitos", RIcons.Effects),
    OUTPUT("Saída", RIcons.Headphones),
    SETTINGS("Ajustes", RIcons.Settings),
}

/** Tela principal: 5 abas na barra de baixo. Os efeitos abrem numa janela de ajuste. */
@Composable
fun MainScreen(
    coreVersion: String,
    appVersion: String,
    pendingSetup: Int,
    onOpenSetup: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onImport: () -> Unit,
    onImportCorrection: () -> Unit,
    onImportImpulse: () -> Unit,
    onImportSofa: () -> Unit,
    onExportFile: (List<UserPreset>) -> Unit,
    onShare: (List<UserPreset>) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var sheet by remember { mutableStateOf<Effect?>(null) }
    var analyzerOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Rc.bg,
            bottomBar = {
                val retro = Rc.retro
                // No Retrô a barra é um painel cromado: abas em texto escuro e a ativa
                // numa tecla preta com o ícone aceso.
                NavigationBar(
                    modifier = if (retro) Modifier.background(Rc.chrome()).drawBehind {
                        drawLine(Rc.chromeEdge, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                    } else Modifier,
                    containerColor = if (retro) Color.Transparent else Rc.surface,
                ) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = t == tab,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, null) },
                            label = { Text(t.label, fontWeight = if (t == tab) FontWeight.SemiBold else FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Rc.accent,
                                selectedTextColor = if (retro) Rc.chromeText else Rc.text,
                                indicatorColor = if (retro) Rc.bg else Rc.accentSoft,
                                unselectedIconColor = if (retro) Rc.chromeText else Rc.muted,
                                unselectedTextColor = if (retro) Rc.chromeText else Rc.muted,
                            ),
                        )
                    }
                }
            },
        ) { padding ->
            key(tab) {
                // A aba EQ tem lista própria (a curva fica presa no topo ao rolar).
                if (tab == Tab.EQ) {
                    EqTab(Modifier.padding(padding), { analyzerOpen = true }, onImport, onExportFile, onShare)
                } else Column(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (tab) {
                        Tab.HOME -> HomeTab(onGo = { tab = it }, onOpenEffect = { sheet = it }, onOpenAnalyzer = { analyzerOpen = true })
                        Tab.EQ -> Unit
                        Tab.EFFECTS -> EffectsTab(onOpenAnalyzer = { analyzerOpen = true }) { sheet = it }
                        Tab.OUTPUT -> OutputTab(onImportCorrection) { sheet = it }
                        Tab.SETTINGS -> SettingsTab(
                            coreVersion, appVersion, pendingSetup, onOpenSetup, onStartCapture, onStopCapture,
                            onImport, onImportCorrection, onExportFile, onShare,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        sheet?.let { EffectSheet(it, onImportImpulse, onImportSofa) { sheet = null } }
        if (analyzerOpen) {
            AnalyzerScreen(onOpenSettings = {
                analyzerOpen = false
                tab = Tab.SETTINGS
            }) { analyzerOpen = false }
        }
    }
}

// -------------------------------------------------------------------- Início

/** Amostras da mini onda do Início (~40 ms a 48 kHz; ela mostra 20 ms). */
private const val MINI_WAVE_FRAMES = 2048

private val HOME_TILES = listOf(Effect.BASS, Effect.CLARITY, Effect.COMPRESSOR, Effect.LEVELER, Effect.LIMITER, Effect.CROSSFEED)

/** Os efeitos da aba Efeitos (os do Início mais os de "Espaço" e os da v2). */
private val EFFECTS_TAB = HOME_TILES + Effect.PSYCHO_BASS + Effect.DYNAMIC_EQ + Effect.CONVOLVER + Effect.SURROUND + Effect.STEREO_IMAGE + Effect.SPATIAL_EQ +
    Effect.DIALOGUE + Effect.GAME

@Composable
private fun HomeTab(onGo: (Tab) -> Unit, onOpenEffect: (Effect) -> Unit, onOpenAnalyzer: () -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val presets by ResonareState.presets.collectAsState()
    val capture by ResonareState.capture.collectAsState()
    val attached by ResonareState.attachedSessions.collectAsState()
    val output by ResonareState.currentOutput.collectAsState()
    val mode by ResonareState.contentMode.collectAsState()
    val auto by ResonareState.contentAuto.collectAsState()
    val playing by ResonareState.nowPlaying.collectAsState()
    // Espectro ao vivo atrás da curva do preset e mini onda do atalho do analisador.
    val analyzer by ResonareState.analyzer.collectAsState()
    val running = captureRunning()
    val spectrum = rememberSpectrum(enabled = running)
    rememberWaveRequest(MINI_WAVE_FRAMES, after = true, enabled = running)
    val showSpectrum = analyzer.onEq && running

    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Resonare", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val (label, color) = when {
            capture is CaptureStatus.Running -> "Captura ativa" to Rc.cyan
            capture is CaptureStatus.Starting -> "Iniciando…" to Rc.warn
            attached.isNotEmpty() -> "Modo sessão" to Rc.cyan
            else -> "Sem áudio processado" to Rc.muted
        }
        Surface(onClick = { onGo(Tab.SETTINGS) }, shape = RoundedCornerShape(14.dp), color = Rc.surface) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    // Chave geral
    RCard(padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            PowerButton(eq.enabled) { on ->
                ResonareState.eq.value = ResonareState.eq.value.copy(enabled = on)
                // Ligando: solta e anexa de novo os efeitos do modo sessão
                // (resolve quando o Android ou outro app tomou o controle).
                if (on) ResonareState.reconnectRequests.value++
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (eq.enabled) "Ligado" else "Desligado",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (eq.enabled) Rc.text else Rc.muted,
                    )
                    InfoButton(Infos.MASTER)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(outputIcon(output), null, tint = Rc.cyan, modifier = Modifier.size(16.dp))
                    Text(output?.name ?: "Saída desconhecida", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
                Text(
                    if (!eq.enabled) "Som original, sem efeitos"
                    else listOfNotNull(
                        "Correção AutoEQ".takeIf { eq.correction?.enabled == true },
                        "Perfil auditivo".takeIf { eq.hearing?.enabled == true },
                        contentSummary(mode, auto, playing),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
            }
        }
    }

    // Atalho do analisador (medir e visualizar), com a onda ao vivo.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Rc.surface)
            .clickable(onClick = onOpenAnalyzer)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Analisador", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (!running) {
                Text("Precisa do modo captura", style = MaterialTheme.typography.bodySmall, color = Rc.muted, maxLines = 1)
            }
        }
        MiniWave({ spectrum.value }, Modifier.width(140.dp).height(34.dp))
        Icon(RIcons.Chevron, "Abrir o analisador", tint = Rc.accent, modifier = Modifier.size(20.dp))
    }

    // Preset e curva
    val presetName = rememberPresetName(eq, presets)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Rc.surface)
            .clickable { onGo(Tab.EQ) }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PRESET", style = MaterialTheme.typography.labelSmall, color = Rc.muted, fontWeight = FontWeight.SemiBold)
                Text(presetName ?: "Som atual", style = displayStyle(MaterialTheme.typography.titleMedium), fontWeight = FontWeight.SemiBold)
                if (showSpectrum) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Rc.cyan))
                        Text("espectro ao vivo", style = MaterialTheme.typography.labelSmall, color = Rc.cyan)
                    }
                }
            }
            Icon(RIcons.Chevron, "Abrir o EQ", tint = Rc.accent, modifier = Modifier.size(20.dp))
        }
        // No Retrô, sem o espectro ao vivo, a curva vira um display de blocos.
        if (Rc.retro && !showSpectrum) EqBlocks(eq.userBands()) else EqCurveView(
            bands = eq.userBands(),
            markers = emptyList(),
            selected = -1,
            onSelect = {},
            height = 72.dp,
            grid = false,
            spectrum = if (showSpectrum) ({ spectrum.value }) else null,
            spectrumShow = analyzer.show,
        )
    }

    ContentProfileChips()

    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Efeitos", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { onGo(Tab.EFFECTS) }) { Text("Ver todos") }
    }
    HOME_TILES.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { e -> EffectTile(e, eq, Modifier.weight(1f)) { onOpenEffect(e) } }
        }
    }
}

@Composable
private fun PowerButton(on: Boolean, onChange: (Boolean) -> Unit) {
    if (Rc.retro) {
        // Botão giratório cromado; ligado, o anel acende.
        Box(
            Modifier
                .size(84.dp)
                .then(if (on) Modifier.shadow(22.dp, CircleShape, ambientColor = Rc.accent, spotColor = Rc.accent) else Modifier)
                .clip(CircleShape)
                .background(Rc.knob)
                .border(3.dp, if (on) Rc.accent else Rc.outline, CircleShape)
                .clickable { onChange(!on) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(RIcons.Power, if (on) "Desligar" else "Ligar", tint = Rc.chromeText, modifier = Modifier.size(34.dp))
        }
        return
    }
    Box(
        Modifier
            .size(84.dp)
            .then(if (on) Modifier.shadow(20.dp, CircleShape, ambientColor = Rc.accent, spotColor = Rc.accent) else Modifier)
            .clip(CircleShape)
            .background(if (on) Rc.accent else Rc.surface2)
            .then(if (on) Modifier else Modifier.border(2.dp, Rc.outline, CircleShape))
            .clickable { onChange(!on) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(RIcons.Power, if (on) "Desligar" else "Ligar", tint = if (on) Rc.bg else Rc.muted, modifier = Modifier.size(34.dp))
    }
}

@Composable
private fun EffectTile(e: Effect, eq: EqSettings, modifier: Modifier, onClick: () -> Unit) {
    val on = e.isOn(eq)
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Rc.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(e.icon, null, tint = if (on) Rc.accent else Rc.muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { v -> ResonareState.eq.value = e.withOn(ResonareState.eq.value, v) })
        }
        Spacer(Modifier.height(6.dp))
        Text(e.short, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        Text(e.tileValue(eq, rememberActiveMine(e, eq)), style = MaterialTheme.typography.bodySmall, color = Rc.muted, maxLines = 1)
    }
}

private fun outputIcon(o: OutputDevice?): ImageVector = when (o?.kind) {
    OutputKind.BLUETOOTH -> RIcons.Bluetooth
    OutputKind.SPEAKER -> RIcons.Phone
    OutputKind.USB -> RIcons.Usb
    else -> RIcons.Headphones
}

// ------------------------------------------------------------------- Efeitos

@Composable
private fun EffectsTab(onOpenAnalyzer: () -> Unit, onOpen: (Effect) -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val count = EFFECTS_TAB.count { it.isOn(eq) }
    ScreenHeader("Efeitos") {
        Text("$count de ${EFFECTS_TAB.size} ligados", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        IconButton(onClick = onOpenAnalyzer) { Icon(RIcons.Spectrum, "Abrir o analisador", tint = SpectrumAfter) }
    }
    SectionLabel("Tom")
    EffectListRow(Effect.BASS, onOpen)
    EffectListRow(Effect.PSYCHO_BASS, onOpen)
    EffectListRow(Effect.CLARITY, onOpen)
    SectionLabel("Dinâmica")
    EffectListRow(Effect.DYNAMIC_EQ, onOpen)
    EffectListRow(Effect.COMPRESSOR, onOpen)
    EffectListRow(Effect.LEVELER, onOpen)
    EffectListRow(Effect.LIMITER, onOpen)
    SectionLabel("Espaço")
    EffectListRow(Effect.STEREO_IMAGE, onOpen)
    EffectListRow(Effect.SPATIAL_EQ, onOpen)
    EffectListRow(Effect.SURROUND, onOpen)
    EffectListRow(Effect.CONVOLVER, onOpen)
    EffectListRow(Effect.CROSSFEED, onOpen)
    SectionLabel("Filme e jogo")
    EffectListRow(Effect.DIALOGUE, onOpen)
    EffectListRow(Effect.GAME, onOpen)
    Note("Toque no efeito para ajustar. Toque em ⓘ (ou segure o efeito) para ver o que ele faz. O ícone do analisador, no topo, mostra como os efeitos mudam o som.")
}

// --------------------------------------------------------------------- Saída

@Composable
private fun OutputTab(onImportCorrection: () -> Unit, onOpen: (Effect) -> Unit) {
    val output by ResonareState.currentOutput.collectAsState()
    val profilesOn by ResonareState.profilesEnabled.collectAsState()
    ScreenHeader("Saída", Infos.OUTPUT_PROFILES)
    RCard(padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBox(outputIcon(output), on = true, size = 56.dp)
            Column(Modifier.weight(1f)) {
                Text("TOCANDO EM", style = MaterialTheme.typography.labelSmall, color = Rc.muted, fontWeight = FontWeight.SemiBold)
                Text(output?.name ?: "Ainda não sei", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    (output?.kind?.label ?: "Saída") + if (profilesOn) " · ajustes próprios" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rc.muted,
                )
            }
        }
    }
    HeadphoneCorrectionCard(onImportCorrection)
    HearingProfileCard()
    SectionLabel("Ajustes desta saída")
    EffectListRow(Effect.OUTPUT, onOpen)
    EffectListRow(Effect.SPEAKER, onOpen)
    OutputProfilesCard()
}

// ------------------------------------------------------------------- Ajustes

@Composable
private fun SettingsTab(
    coreVersion: String,
    appVersion: String,
    pendingSetup: Int,
    onOpenSetup: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onImport: () -> Unit,
    onImportCorrection: () -> Unit,
    onExportFile: (List<UserPreset>) -> Unit,
    onShare: (List<UserPreset>) -> Unit,
) {
    val presets by ResonareState.presets.collectAsState()
    var exporting by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var themeOpen by remember { mutableStateOf(false) }

    ScreenHeader("Ajustes")
    SettingsGroup("Aparência") {
        SettingsItem(
            "Tema",
            if (Rc.retro) "Retrô · display de som automotivo" else "Padrão · escuro com roxo",
            value = Rc.theme.label,
            valueColor = Rc.accent,
            divider = false,
            onClick = { themeOpen = true },
        )
    }
    SectionLabel("Motor de áudio")
    CaptureCard(onStartCapture, onStopCapture)
    SessionCard()
    ContentSettings()
    SettingsGroup("Presets") {
        SettingsItem("Importar presets", "Resonare e ViPER4Android (.xml, .json, .prf)", info = Infos.PRESETS, onClick = onImport)
        SettingsItem("Importar correção do fone", "ParametricEQ.txt do AutoEQ ou Equalizer APO", onClick = onImportCorrection)
        SettingsItem(
            "Exportar e compartilhar",
            if (presets.isEmpty()) "Nenhum preset salvo ainda" else "${presets.size} preset(s) salvos",
            divider = false,
            onClick = if (presets.isEmpty()) null else ({ exporting = true }),
        )
    }
    SettingsGroup("Sistema") {
        SettingsItem(
            "Permissões",
            "Captura, bateria, Shizuku ou ADB",
            value = if (pendingSetup == 0) "✓ tudo ok" else "$pendingSetup pendente(s)",
            valueColor = if (pendingSetup == 0) Rc.cyan else Rc.warn,
            onClick = onOpenSetup,
        )
        SettingsItem(
            "Zerar tudo",
            "Volta os ajustes do perfil atual ao padrão",
            titleColor = Rc.warn,
            chevron = false,
            info = Infos.RESET_ALL,
            onClick = { resetting = true },
        )
        SettingsItem("Sobre", "App $appVersion · núcleo DSP $coreVersion · sem internet", divider = false)
    }

    if (themeOpen) ThemeSheet { themeOpen = false }
    if (exporting) {
        ExportDialog(
            presets = presets,
            onDismiss = { exporting = false },
            onSaveFile = { exporting = false; onExportFile(it) },
            onShare = { exporting = false; onShare(it) },
        )
    }
    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false },
            title = { Text("Zerar tudo?") },
            text = { Text(Infos.RESET_ALL.body) },
            confirmButton = {
                TextButton(onClick = {
                    // Mantém a chave geral. Entra com rampa, sem estalo.
                    ResonareState.eq.value = EqSettings(enabled = ResonareState.eq.value.enabled)
                    resetting = false
                }) { Text("Zerar", color = Rc.warn) }
            },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun CaptureCard(onStart: () -> Unit, onStop: () -> Unit) {
    val status by ResonareState.capture.collectAsState()
    val muteOn by ResonareState.muteOriginal.collectAsState()
    val mute by ResonareState.mute.collectAsState()
    val running = status is CaptureStatus.Running || status is CaptureStatus.Starting
    Section("Modo captura", Infos.CAPTURE) {
        val (text, color) = when (val s = status) {
            CaptureStatus.Idle -> "Desligado" to Rc.muted
            CaptureStatus.Starting -> "Iniciando…" to Rc.warn
            is CaptureStatus.Running -> "Ativo · ${s.sampleRate} Hz · ${s.encoding} · bloco de ${s.blockMs} ms" to Rc.cyan
            is CaptureStatus.Failed -> "Erro: ${s.message}" to Rc.error
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Text(text, style = MaterialTheme.typography.bodySmall, color = color)
        }
        if (status is CaptureStatus.Running) {
            val peak = rememberMeter { ResonareState.inputPeak }
            MeterRow("Sinal", peak, "")
        }
        if (running) SoftButton("Parar captura", Modifier.fillMaxWidth(), onClick = onStop)
        else PrimaryButton("Iniciar captura", Modifier.fillMaxWidth(), onClick = onStart)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Silenciar o som original", style = MaterialTheme.typography.bodyMedium)
            InfoButton(Infos.MUTE, size = 15.dp)
            Spacer(Modifier.weight(1f))
            Switch(checked = muteOn, onCheckedChange = { ResonareState.muteOriginal.value = it })
        }
        Text(mute.message, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        mute.mutedPackages.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Rc.muted) }
    }
}

@Composable
private fun SessionCard() {
    val context = LocalContext.current
    val enabled by ResonareState.sessionModeEnabled.collectAsState()
    val sessions by ResonareState.announcedSessions.collectAsState()
    val attached by ResonareState.attachedSessions.collectAsState()
    val problems by ResonareState.sessionProblems.collectAsState()
    Section(
        "Modo sessão",
        Infos.SESSION,
        trailing = { Switch(checked = enabled, onCheckedChange = { ResonareState.sessionModeEnabled.value = it }) },
    ) {
        if (sessions.isEmpty()) {
            Text(
                "Nenhum player anunciou sessão ainda. Abra o player (ex.: Spotify) e dê play.",
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
            )
        } else {
            sessions.toSortedMap().forEach { (sid, pkg) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ContentWatcher.appLabel(context, pkg), style = MaterialTheme.typography.bodyMedium)
                        Text("sessão $sid", style = MaterialTheme.typography.labelSmall, color = Rc.muted)
                    }
                    if (sid in attached) StatusBadge("EQ aplicado", Rc.cyan) else StatusBadge("sem EQ", Rc.warn)
                }
                problems[sid]?.let { parts ->
                    Note("O Android recusou: ${parts.joinToString()}. Feche o player (deslize nos recentes) e abra de novo.", Rc.warn)
                }
            }
        }
    }
}
