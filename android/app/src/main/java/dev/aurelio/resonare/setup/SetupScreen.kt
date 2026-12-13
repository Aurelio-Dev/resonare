package dev.aurelio.resonare.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aurelio.resonare.GhostButton
import dev.aurelio.resonare.IconBox
import dev.aurelio.resonare.InfoButton
import dev.aurelio.resonare.InfoContent
import dev.aurelio.resonare.InfoSheet
import dev.aurelio.resonare.Infos
import dev.aurelio.resonare.Note
import dev.aurelio.resonare.PrimaryButton
import dev.aurelio.resonare.RCard
import dev.aurelio.resonare.RIcons
import dev.aurelio.resonare.Rc
import dev.aurelio.resonare.SafetyCard
import dev.aurelio.resonare.Segmented
import dev.aurelio.resonare.SmallButton
import dev.aurelio.resonare.SoftButton
import dev.aurelio.resonare.StatusBadge
import kotlinx.coroutines.launch

private enum class Page { WELCOME, ESSENTIALS, ADVANCED, DONE }

/**
 * Configuração inicial em passos: boas-vindas, essenciais (no próprio
 * celular), avançadas opcionais (Shizuku ou ADB, com o quadro "É seguro?") e
 * o resumo. Abre sozinha na primeira vez e depois por Ajustes > Permissões
 * (aí começa nos essenciais).
 */
@Composable
fun SetupScreen(
    status: SetupStatus,
    firstRun: Boolean,
    onRequestPermissions: () -> Unit,
    onBattery: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRefresh: () -> Unit,
    onDone: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(if (firstRun) Page.WELCOME else Page.ESSENTIALS) }
    val first = if (firstRun) Page.WELCOME else Page.ESSENTIALS
    BackHandler(enabled = page != first) { page = Page.entries[page.ordinal - 1] }

    Column(
        Modifier
            .fillMaxSize()
            .background(Rc.bg)
            .systemBarsPadding(),
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (page) {
                Page.WELCOME -> Welcome()
                Page.ESSENTIALS -> Essentials(status, onRequestPermissions, onBattery, onOpenSoundSettings)
                Page.ADVANCED -> Advanced(status, onInstallShizuku, onOpenShizuku, onRefresh)
                Page.DONE -> Done(status)
            }
        }
        Column(
            Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (page) {
                Page.WELCOME -> PrimaryButton("Começar", Modifier.fillMaxWidth()) { page = Page.ESSENTIALS }
                Page.ESSENTIALS -> {
                    PrimaryButton("Próximo", Modifier.fillMaxWidth()) { page = Page.ADVANCED }
                    GhostButton("Fazer depois", Modifier.fillMaxWidth(), onClick = onDone)
                }
                Page.ADVANCED -> {
                    PrimaryButton(if (status.dump && status.projectMedia) "Próximo" else "Concluir", Modifier.fillMaxWidth()) {
                        page = Page.DONE
                    }
                    if (!(status.dump && status.projectMedia)) {
                        GhostButton("Pular por agora", Modifier.fillMaxWidth()) { page = Page.DONE }
                    }
                }
                Page.DONE -> PrimaryButton(if (firstRun) "Começar a usar" else "Pronto", Modifier.fillMaxWidth(), onClick = onDone)
            }
        }
    }
}

// ------------------------------------------------------------------ páginas

@Composable
private fun Welcome() {
    Spacer(Modifier.height(32.dp))
    Logo()
    Text("Bem-vindo ao\nResonare", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
    Text(
        "Equalizador e efeitos para todo o som do celular, sem root. Antes de começar, vamos liberar o que o app " +
            "precisa. Leva cerca de 1 minuto.",
        style = MaterialTheme.typography.bodyLarge,
        color = Rc.muted,
    )
    RCard(spacing = 14.dp) {
        NumberedLine("1", "Essenciais", "Notificações, áudio e bateria. Tudo pelo próprio celular.")
        NumberedLine("2", "Avançadas (opcional)", "Sem som duplicado e sem perguntar a captura toda vez. Pelo Shizuku ou pelo computador.")
    }
    Note("Nada é gravado nem enviado para a internet. O Resonare não tem permissão de internet.", Rc.cyan)
}

@Composable
private fun Logo() {
    Box(
        Modifier.size(96.dp).clip(RoundedCornerShape(30.dp)).background(Rc.accentSoft),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(64.dp)) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(0f, h * 0.6f)
                cubicTo(w * 0.18f, h * 0.6f, w * 0.2f, h * 0.15f, w * 0.36f, h * 0.15f)
                cubicTo(w * 0.52f, h * 0.15f, w * 0.52f, h * 0.85f, w * 0.68f, h * 0.85f)
                cubicTo(w * 0.84f, h * 0.85f, w * 0.86f, h * 0.45f, w, h * 0.45f)
            }
            drawPath(p, Rc.accent, style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun NumberedLine(n: String, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Rc.accentSoft), contentAlignment = Alignment.Center) {
            Text(n, color = Rc.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
    }
}

@Composable
private fun Progress(step: Int, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 1..2) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (i <= step) Rc.accent else Rc.surface2),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = Rc.muted)
    }
}

@Composable
private fun Essentials(
    status: SetupStatus,
    onRequestPermissions: () -> Unit,
    onBattery: () -> Unit,
    onOpenSoundSettings: () -> Unit,
) {
    Progress(1, "Passo 1 de 2")
    Text("Essenciais", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Text(
        "Sem isto o Resonare não consegue processar o som. Toque em ⓘ para ver para que serve cada item.",
        style = MaterialTheme.typography.bodyMedium,
        color = Rc.muted,
    )
    val permsOk = status.notifications && status.recordAudio
    StepCard(
        icon = RIcons.Bell,
        title = "Notificações e áudio",
        state = if (permsOk) StepState.OK else StepState.PENDING,
        detail = "Para o modo captura ler o som dos outros apps e mostrar o botão Parar." +
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) " (Nesta versão do Android a notificação já vem liberada.)" else "",
        info = Infos.NOTIFICATIONS,
    ) { if (!permsOk) SmallButton("Permitir", onClick = onRequestPermissions) }
    StepCard(
        icon = RIcons.Battery,
        title = "Bateria sem restrições",
        state = if (status.batteryUnrestricted) StepState.OK else StepState.PENDING,
        detail = "A One UI fecha apps em segundo plano. Sem isto o Spotify perde o EQ e a captura pode cair.",
        info = Infos.BATTERY,
    ) { if (!status.batteryUnrestricted) SmallButton("Liberar", onClick = onBattery) }
    StepCard(
        icon = RIcons.Settings,
        title = "Efeitos da Samsung",
        state = StepState.TIP,
        detail = "Desligue Dolby Atmos e Adapt Sound e deixe o Equalizador em Normal.",
        info = Infos.SAMSUNG,
    ) { SmallButton("Abrir config. de som", soft = false, onClick = onOpenSoundSettings) }
}

@Composable
private fun Advanced(
    status: SetupStatus,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRefresh: () -> Unit,
) {
    var method by rememberSaveable { mutableIntStateOf(0) }
    Progress(2, "Passo 2 de 2 · opcional")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Avançadas", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        InfoButton(Infos.ADVANCED)
    }
    RCard(padding = 0.dp, spacing = 0.dp) {
        PermissionLine("Silenciar o som original", "DUMP · evita som duplicado", status.dump, Infos.DUMP, divider = true)
        PermissionLine("Captura sem perguntar", "PROJECT_MEDIA · liga direto", status.projectMedia, Infos.PROJECT_MEDIA, divider = false)
    }
    SafetyCard("É seguro? Pode estragar o celular?", "Não é root, não mexe no sistema nem na garantia. Toque para ler tudo.", Infos.SAFETY)
    Segmented(listOf("Sem computador", "Com computador"), method, Modifier.fillMaxWidth()) { method = it }
    if (method == 0) ShizukuSteps(status.dump && status.projectMedia, onInstallShizuku, onOpenShizuku, onRefresh) else AdbSteps(status)
}

@Composable
private fun Done(status: SetupStatus) {
    Spacer(Modifier.height(40.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Rc.cyan.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(Rc.cyan), contentAlignment = Alignment.Center) {
                Icon(RIcons.Check, null, tint = Rc.bg, modifier = Modifier.size(34.dp))
            }
        }
    }
    Text(
        if (status.pending == 0) "Tudo pronto" else "Quase pronto",
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
    Text(
        "O Resonare já pode processar o som. Dá para rever as permissões quando quiser em Ajustes > Permissões.",
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = Rc.muted,
        textAlign = TextAlign.Center,
    )
    RCard(padding = 0.dp, spacing = 0.dp) {
        val rows = listOf(
            "Notificações e áudio" to (status.notifications && status.recordAudio),
            "Bateria sem restrições" to status.batteryUnrestricted,
            "Silenciar o som original" to status.dump,
            "Captura sem perguntar" to status.projectMedia,
        )
        rows.forEachIndexed { i, (name, ok) ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (ok) StatusBadge("✓ ok", Rc.cyan) else StatusBadge("pendente", Rc.warn)
            }
            if (i < rows.lastIndex) HorizontalDivider(color = Rc.outline, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
    if (!status.projectMedia) {
        Note("Sem \"Captura sem perguntar\", o Android pede confirmação cada vez que a captura liga. O resto funciona normalmente.", Rc.warn)
    }
    if (!status.dump) {
        Note("Sem \"Silenciar o som original\", no modo captura você ouve o som duplicado. O modo sessão (Spotify) não precisa dela.", Rc.warn)
    }
}

// ----------------------------------------------------------------- pedaços

private enum class StepState { OK, PENDING, TIP }

@Composable
private fun StepCard(
    icon: ImageVector,
    title: String,
    state: StepState,
    detail: String,
    info: InfoContent,
    action: @Composable () -> Unit,
) {
    RCard(spacing = 10.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            IconBox(icon, on = state != StepState.OK, color = Rc.accent)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                    InfoButton(info, size = 16.dp)
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            }
            when (state) {
                StepState.OK -> StatusBadge("✓ ok", Rc.cyan)
                StepState.PENDING -> StatusBadge("pendente", Rc.warn)
                StepState.TIP -> StatusBadge("dica", Rc.muted)
            }
        }
        Row(Modifier.padding(start = 52.dp)) { action() }
    }
}

@Composable
private fun PermissionLine(title: String, detail: String, ok: Boolean, info: InfoContent, divider: Boolean) {
    Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                InfoButton(info, size = 15.dp)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
        if (ok) StatusBadge("✓ ok", Rc.cyan) else StatusBadge("pendente", Rc.warn)
    }
    if (divider) HorizontalDivider(color = Rc.outline, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun ShizukuSteps(done: Boolean, onInstall: () -> Unit, onOpen: () -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val state by ShizukuHelper.state.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val installed = state != ShizukuHelper.State.NOT_INSTALLED && state != ShizukuHelper.State.OUTDATED
    val running = state == ShizukuHelper.State.NEEDS_PERMISSION || state == ShizukuHelper.State.READY
    val authorized = state == ShizukuHelper.State.READY
    val steps = listOf(
        Triple(
            "Instalar o Shizuku",
            if (state == ShizukuHelper.State.OUTDATED) "Seu Shizuku é antigo: atualize pela Play Store" else "Gratuito, na Play Store",
            installed || done,
        ),
        Triple("Iniciar o Shizuku", "\"Iniciar via Depuração sem fio\" (precisa de Wi-Fi)", running || done),
        Triple("Autorizar o Resonare", "O Shizuku pergunta: escolha Permitir", authorized || done),
        Triple("Liberar as duas permissões", "O Resonare roda só os 2 comandos", done),
    )
    val current = steps.indexOfFirst { !it.third }

    RCard(spacing = 0.dp) {
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Pelo Shizuku", style = MaterialTheme.typography.titleSmall)
            InfoButton(Infos.SHIZUKU, size = 16.dp)
        }
        steps.forEachIndexed { i, (title, detail, ok) ->
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val bg = when {
                    ok -> Rc.cyan
                    i == current -> Rc.accent
                    else -> Rc.surface2
                }
                Box(Modifier.size(24.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                    if (ok) Icon(RIcons.Check, null, tint = Rc.bg, modifier = Modifier.size(14.dp))
                    else Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (i == current) Rc.bg else Rc.muted)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (i == current) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (ok || i == current) Rc.text else Rc.muted,
                    )
                    if (i == current || ok) Text(detail, style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                }
            }
        }
    }
    if (!done) {
        when (state) {
            ShizukuHelper.State.NOT_INSTALLED, ShizukuHelper.State.OUTDATED ->
                SoftButton("Baixar o Shizuku", Modifier.fillMaxWidth(), onClick = onInstall)
            ShizukuHelper.State.NOT_RUNNING -> SoftButton("Abrir o Shizuku", Modifier.fillMaxWidth(), onClick = onOpen)
            ShizukuHelper.State.NEEDS_PERMISSION ->
                SoftButton("Autorizar", Modifier.fillMaxWidth()) { ShizukuHelper.requestPermission() }
            ShizukuHelper.State.READY -> SoftButton(if (busy) "Liberando…" else "Liberar", Modifier.fillMaxWidth(), enabled = !busy) {
                busy = true
                scope.launch {
                    val err = ShizukuHelper.grantAll(context.packageName)
                    message = err?.let { "Não deu certo: $it" } ?: "Pronto! As duas permissões foram liberadas."
                    busy = false
                    onRefresh()
                }
            }
        }
        if (state == ShizukuHelper.State.READY) {
            Text(
                "Comandos que o Resonare vai rodar:\n" +
                    ShizukuHelper.commands(context.packageName).joinToString("\n") { it.joinToString(" ") },
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Rc.muted,
            )
        }
    }
    message?.let { Note(it, if (it.startsWith("Pronto")) Rc.cyan else Rc.warn) }
}

@Composable
private fun AdbSteps(status: SetupStatus) {
    val context = LocalContext.current
    val pkg = context.packageName
    val dumpCmd = "adb shell pm grant $pkg android.permission.DUMP"
    val projectCmd = "adb shell appops set $pkg PROJECT_MEDIA allow"
    var prepOpen by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Rc.surface)
            .clickable { prepOpen = true }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Como preparar o computador", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text("Depuração USB + Platform Tools · 4 passos", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
        }
        Icon(RIcons.Chevron, null, tint = Rc.muted, modifier = Modifier.size(20.dp))
    }
    if (prepOpen) InfoSheet(Infos.ADB) { prepOpen = false }
    CommandCard("Silenciar o som original (DUMP)", dumpCmd, status.dump, Infos.DUMP)
    CommandCard("Captura sem perguntar (PROJECT_MEDIA)", projectCmd, status.projectMedia, Infos.PROJECT_MEDIA)
    SmallButton("Copiar os dois comandos") { copy(context, "$dumpCmd\n$projectCmd") }
    Note("Depois de rodar, volte para o Resonare: os itens viram ✓ sozinhos. Se um continuar pendente, feche o Resonare e abra de novo.")
}

@Composable
private fun CommandCard(title: String, cmd: String, ok: Boolean, info: InfoContent) {
    val context = LocalContext.current
    RCard(spacing = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
            InfoButton(info, size = 15.dp)
            Spacer(Modifier.weight(1f))
            if (ok) StatusBadge("✓ ok", Rc.cyan) else StatusBadge("pendente", Rc.warn)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Rc.bg)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(cmd, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Rc.cyan, lineHeight = 17.sp)
            }
            Text(
                "Copiar",
                Modifier.clickable { copy(context, cmd) }.padding(4.dp),
                color = Rc.accent,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Comando ADB", text))
    // Android 13+ já mostra um aviso próprio ao copiar.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copiado", Toast.LENGTH_SHORT).show()
    }
}

