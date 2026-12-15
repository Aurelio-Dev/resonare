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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.audio.ContentWatcher
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.settings.CaptureAppsMode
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
    // Modo de edição do Início (segurar um cartão) e "voltas" ao Início (o aviso
    // "espectro ao vivo" pisca de novo a cada uma).
    var homeEditing by rememberSaveable { mutableStateOf(false) }
    var homeVisit by remember { mutableIntStateOf(0) }
    LaunchedEffect(analyzerOpen) { if (!analyzerOpen) homeVisit++ }
    LaunchedEffect(tab) { if (tab != Tab.HOME) homeEditing = false }
    BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }
    BackHandler(enabled = homeEditing) { homeEditing = false }

    LimiterWatcher()
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Rc.bg,
            bottomBar = {
                if (homeEditing) HomeEditBar { homeEditing = false } else TabBar(tab) { tab = it }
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
                        Tab.HOME -> HomeTab(
                            editing = homeEditing,
                            visit = homeVisit,
                            onEdit = { homeEditing = true },
                            onGo = { tab = it },
                            onOpenEffect = { sheet = it },
                            onOpenAnalyzer = { analyzerOpen = true },
                        )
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

/** Barra das 5 abas. */
@Composable
private fun TabBar(tab: Tab, onSelect: (Tab) -> Unit) {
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
                onClick = { onSelect(t) },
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
}

// -------------------------------------------------------------------- Início
// (o Início está em HomeUi.kt)

/** Blocos rápidos de efeito do Início. */
internal val HOME_TILES = listOf(Effect.BASS, Effect.CLARITY, Effect.COMPRESSOR, Effect.LEVELER, Effect.LIMITER, Effect.CROSSFEED)

/** Os efeitos da aba Efeitos (os do Início mais os de "Espaço" e os da v2). */
private val EFFECTS_TAB = HOME_TILES + Effect.PSYCHO_BASS + Effect.DYNAMIC_EQ + Effect.CONVOLVER + Effect.SURROUND + Effect.STEREO_IMAGE + Effect.SPATIAL_EQ +
    Effect.DIALOGUE + Effect.GAME + Effect.SPECTRUM_EXTENSION + Effect.TUBE + Effect.TAPE + Effect.FET_COMPRESSOR + Effect.REVERB

internal fun outputIcon(o: OutputDevice?): ImageVector = when (o?.kind) {
    OutputKind.BLUETOOTH -> RIcons.Bluetooth
    OutputKind.SPEAKER -> RIcons.Phone
    OutputKind.USB -> RIcons.Usb
    else -> RIcons.Headphones
}

// ------------------------------------------------------------------- Efeitos

@Composable
private fun EffectsTab(onOpenAnalyzer: () -> Unit, onOpen: (Effect) -> Unit) {
    val eq by ResonareState.eq.collectAsState()
    val combos = rememberCombos()
    var combosOpen by remember { mutableStateOf(false) }
    var assistantOpen by remember { mutableStateOf(false) }
    val count = EFFECTS_TAB.count { it.isOn(eq) }
    ScreenHeader("Efeitos") {
        // O contador saiu do lado do título para caber o botão do assistente; fica embaixo.
        AssistantButton { assistantOpen = true }
        IconButton(onClick = onOpenAnalyzer) { Icon(RIcons.Spectrum, "Abrir o analisador", tint = SpectrumAfter) }
    }
    Text("$count de ${EFFECTS_TAB.size} ligados", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = Rc.muted)
    ComboBanner(combos) { combosOpen = true }
    val row: @Composable (Effect) -> Unit = { EffectListRow(it, onOpen, combos) }
    SectionLabel("Tom")
    row(Effect.BASS)
    row(Effect.PSYCHO_BASS)
    row(Effect.CLARITY)
    row(Effect.SPECTRUM_EXTENSION)
    row(Effect.TUBE)
    row(Effect.TAPE)
    SectionLabel("Dinâmica")
    row(Effect.DYNAMIC_EQ)
    row(Effect.COMPRESSOR)
    row(Effect.FET_COMPRESSOR)
    row(Effect.LEVELER)
    row(Effect.LIMITER)
    SectionLabel("Espaço")
    row(Effect.STEREO_IMAGE)
    row(Effect.SPATIAL_EQ)
    row(Effect.SURROUND)
    row(Effect.CONVOLVER)
    row(Effect.REVERB)
    row(Effect.CROSSFEED)
    SectionLabel("Filme e jogo")
    row(Effect.DIALOGUE)
    row(Effect.GAME)
    Note("Toque no efeito para ajustar. Toque em ⓘ (ou segure o efeito) para ver o que ele faz. O ícone do analisador, no topo, mostra como os efeitos mudam o som.")
    if (combosOpen) CombinationsSheet { combosOpen = false }
    if (assistantOpen) AssistantSheet { assistantOpen = false }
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
    SettingsGroup("Combinações") {
        val warn by ResonareState.comboWarnings.collectAsState()
        var combosOpen by remember { mutableStateOf(false) }
        SettingsItem(
            "Avisar sobre combinações",
            "Mostra quando dois efeitos ligados brigam, com sugestões para resolver",
            checked = warn,
            onCheckedChange = { ResonareState.comboWarnings.value = it },
            info = Infos.COMBINATIONS,
            divider = false,
            onClick = { combosOpen = true },
        )
        if (combosOpen) CombinationsSheet { combosOpen = false }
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
        val apps by ResonareState.captureApps.collectAsState()
        var choosingApps by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { choosingApps = true }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Apps na captura", style = MaterialTheme.typography.bodyMedium)
                Text(captureAppsDetail(apps), style = MaterialTheme.typography.bodySmall, color = Rc.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                captureAppsSummary(apps),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (apps.mode == CaptureAppsMode.ALL) Rc.muted else Rc.accent,
                maxLines = 1,
            )
            Icon(RIcons.Chevron, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
        }
        if (choosingApps) CaptureAppsSheet { choosingApps = false }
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
