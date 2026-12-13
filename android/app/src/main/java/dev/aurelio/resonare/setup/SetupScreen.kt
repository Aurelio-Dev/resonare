package dev.aurelio.resonare.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Configuração inicial: explica e pede cada permissão que o app usa, mostra o
 * que já está ok e entrega prontos os comandos do ADB (que o app não consegue
 * pedir sozinho). Abre sozinha na primeira vez e depois pelo botão da tela
 * principal.
 */
@Composable
fun SetupScreen(
    status: SetupStatus,
    onRequestPermissions: () -> Unit,
    onBattery: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenShizuku: () -> Unit,
    onRefresh: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val pkg = context.packageName
    val dumpCmd = "adb shell pm grant $pkg android.permission.DUMP"
    val projectCmd = "adb shell appops set $pkg PROJECT_MEDIA allow"

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Configuração inicial", style = MaterialTheme.typography.headlineMedium)
        Text(
            "O Resonare funciona sem root, mas precisa de algumas permissões. Cada item abaixo diz para que " +
                "serve. Os itens com ✓ já estão ok; você pode voltar aqui quando quiser pelo botão " +
                "\"Permissões\" da tela principal.",
            style = MaterialTheme.typography.bodyMedium,
        )

        Text("No próprio celular", style = MaterialTheme.typography.titleMedium)

        val permsOk = status.notifications && status.recordAudio
        Step(
            title = "Notificações e áudio",
            done = permsOk,
            body = buildString {
                append("• Gravar áudio: o modo captura lê o som dos outros apps para processar. ")
                append("Nada é gravado nem enviado para lugar nenhum.\n")
                append("• Notificações: o modo captura roda como serviço e mostra uma notificação fixa ")
                append("com o botão Parar. Sem ela, o Android pode encerrar a captura.")
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    append(" (Nesta versão do Android a notificação já vem liberada.)")
                }
            },
        ) {
            Button(onClick = onRequestPermissions, enabled = !permsOk) { Text(if (permsOk) "Concedidas" else "Permitir") }
        }

        Step(
            title = "Bateria sem restrições",
            done = status.batteryUnrestricted,
            body = "A One UI da Samsung fecha apps em segundo plano para economizar bateria. O modo sessão " +
                "(Spotify) só funciona com o Resonare vivo, e a captura pode cair. Toque em Liberar e " +
                "escolha Permitir. Se o celular abrir a lista de apps, procure o Resonare e marque " +
                "\"Sem restrições\".",
        ) {
            Button(onClick = onBattery, enabled = !status.batteryUnrestricted) {
                Text(if (status.batteryUnrestricted) "Liberada" else "Liberar")
            }
        }

        Step(
            title = "Desligar os efeitos da Samsung (recomendado)",
            done = null,
            body = "Dolby Atmos, Equalizador e Adapt Sound da Samsung disputam o áudio com o Resonare e " +
                "mudam o som. Em Qualidade de som e efeitos, desligue o Dolby Atmos, deixe o Equalizador " +
                "em Normal e desligue o Adapt Sound.",
        ) {
            OutlinedButton(onClick = onOpenSoundSettings) { Text("Abrir configurações de som") }
        }

        Text("Permissões avançadas (opcionais)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Duas permissões o Android não deixa nenhum app pedir sozinho, nem com a sua autorização: só o " +
                "\"modo de depuração\" do sistema pode dá-las. Elas são opcionais, mas melhoram muito o modo " +
                "captura:\n" +
                "• DUMP: deixa o Resonare ver quais apps estão tocando, para silenciar o som original deles " +
                "(sem ela você ouve o som duplicado).\n" +
                "• PROJECT_MEDIA: o Android para de perguntar \"Iniciar gravação?\" toda vez que a captura liga.\n\n" +
                "Há dois jeitos de dar, e você só precisa fazer uma vez (as permissões continuam depois de " +
                "reiniciar o celular e de atualizar o Resonare):\n" +
                "1. Sem computador, pelo Shizuku (logo abaixo).\n" +
                "2. Com computador, pelo ADB (mais abaixo).",
            style = MaterialTheme.typography.bodySmall,
        )
        val adbDone = status.dump && status.projectMedia
        SafetyNote()
        ShizukuStep(adbDone, onInstallShizuku, onOpenShizuku, onRefresh)

        Text("Com computador (ADB)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Se preferir não instalar o Shizuku, dá para rodar os mesmos dois comandos pelo computador.\n\n" +
                "Como preparar:\n" +
                "1. No celular: Configurações > Sobre o telefone > Informações do software > toque 7 vezes " +
                "em Número de compilação. Isso libera as Opções do desenvolvedor.\n" +
                "2. Em Opções do desenvolvedor, ative a Depuração USB.\n" +
                "3. No computador, instale o Android Platform Tools (o programa adb) e ligue o celular no USB. " +
                "Aceite a pergunta \"Permitir depuração USB?\" no celular.\n" +
                "4. Rode os comandos abaixo num terminal (Prompt de Comando ou PowerShell, na pasta do adb).",
            style = MaterialTheme.typography.bodySmall,
        )

        Step(
            title = "Silenciar o som original (DUMP)",
            done = status.dump,
            body = "No modo captura, o Resonare toca o som processado, mas o original continua tocando: sem " +
                "esta permissão você ouve os dois (som duplicado, com eco). Com ela, o app descobre quais " +
                "apps estão tocando e silencia o original deles. Precisa de Android 12 ou mais novo.",
        ) {
            Command(dumpCmd)
        }

        Step(
            title = "Não perguntar a captura toda vez (PROJECT_MEDIA)",
            done = status.projectMedia,
            body = "Sem esta, o Android pergunta \"Iniciar gravação ou transmissão?\" a cada vez que você " +
                "liga a captura. Com ela, a captura liga direto.",
        ) {
            Command(projectCmd)
        }

        OutlinedButton(onClick = { copy(context, "$dumpCmd\n$projectCmd") }) { Text("Copiar os dois comandos") }
        Text(
            "Depois de rodar, volte para o Resonare: os itens viram ✓ sozinhos. Se um continuar pendente, " +
                "feche o Resonare e abra de novo.",
            style = MaterialTheme.typography.bodySmall,
        )

        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(if (status.pending == 0) "Tudo pronto, continuar" else "Continuar (dá para voltar depois)")
        }
    }
}

@Composable
private fun SafetyNote() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("É seguro? Pode estragar o celular?", style = MaterialTheme.typography.titleSmall)
            Text(
                "É seguro, e não danifica o aparelho:\n" +
                    "• Não é root e não desbloqueia nada. Não mexe no sistema, não apaga dados, não afeta a " +
                    "garantia nem o Knox da Samsung, e as atualizações do Android continuam normais.\n" +
                    "• A Depuração USB/sem fio é um recurso oficial do Android para desenvolvedores, o mesmo " +
                    "que o Android Studio usa.\n" +
                    "• O Shizuku é um app gratuito e de código aberto (github.com/RikkaApps/Shizuku), usado há " +
                    "anos por apps conhecidos como o RootlessJamesDSP. Ele só faz o que o computador faria pelo ADB.\n" +
                    "• O Resonare roda apenas os dois comandos mostrados nesta tela, nada além disso. As duas " +
                    "permissões só servem para o áudio. O Resonare não envia nada para a internet.\n" +
                    "• É reversível: desinstalar o Resonare remove as duas permissões. Depois de liberar, você " +
                    "pode parar ou desinstalar o Shizuku e desligar a Depuração sem fio.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ShizukuStep(
    done: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val state by ShizukuHelper.state.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val body = when (state) {
        ShizukuHelper.State.NOT_INSTALLED ->
            "1. Instale o Shizuku (gratuito, na Play Store).\n" +
                "2. Abra o Shizuku e siga \"Iniciar via Depuração sem fio\": ele pede para ativar as Opções " +
                "do desenvolvedor (Configurações > Sobre o telefone > Informações do software > toque 7 vezes " +
                "em Número de compilação) e a Depuração sem fio, e para parear com um código. Precisa estar " +
                "num Wi-Fi.\n" +
                "3. Volte aqui e toque em Liberar."
        ShizukuHelper.State.NOT_RUNNING ->
            "O Shizuku está instalado, mas não está rodando. Abra o Shizuku e toque em Iniciar (via " +
                "Depuração sem fio). Depois de reiniciar o celular ele para, mas você só precisa dele de novo " +
                "se quiser liberar outra vez."
        ShizukuHelper.State.OUTDATED -> "Seu Shizuku é antigo. Atualize pela Play Store e abra de novo."
        ShizukuHelper.State.NEEDS_PERMISSION ->
            "O Shizuku está rodando. Toque em Autorizar: o Shizuku vai perguntar se o Resonare pode usá-lo. " +
                "Escolha Permitir."
        ShizukuHelper.State.READY ->
            "Tudo pronto. Toque em Liberar e o Resonare roda os dois comandos pelo Shizuku:\n" +
                ShizukuHelper.commands(context.packageName).joinToString("\n") { "  " + it.joinToString(" ") }
    }

    Step(title = "Sem computador: Shizuku (recomendado)", done = done, body = body) {
        if (!done) {
            when (state) {
                ShizukuHelper.State.NOT_INSTALLED, ShizukuHelper.State.OUTDATED ->
                    Button(onClick = onInstall) { Text("Baixar o Shizuku") }
                ShizukuHelper.State.NOT_RUNNING -> Button(onClick = onOpen) { Text("Abrir o Shizuku") }
                ShizukuHelper.State.NEEDS_PERMISSION ->
                    Button(onClick = { ShizukuHelper.requestPermission() }) { Text("Autorizar") }
                ShizukuHelper.State.READY -> Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val err = ShizukuHelper.grantAll(context.packageName)
                            message = err?.let { "Não deu certo: $it" } ?: "Pronto! As duas permissões foram liberadas."
                            busy = false
                            onRefresh()
                        }
                    },
                ) { Text(if (busy) "Liberando…" else "Liberar") }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** done: true = ok, false = pendente, null = só uma dica (o app não tem como conferir). */
@Composable
private fun Step(title: String, done: Boolean?, body: String, action: @Composable () -> Unit) {
    val colors = when (done) {
        true -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        else -> CardDefaults.cardColors()
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                    when (done) {
                        true -> "✓ ok"
                        false -> "pendente"
                        null -> "dica"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (done == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            Text(body, style = MaterialTheme.typography.bodySmall)
            action()
        }
    }
}

@Composable
private fun Command(cmd: String) {
    val context = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        SelectionContainer {
            Text(
                cmd,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
    OutlinedButton(onClick = { copy(context, cmd) }) { Text("Copiar comando") }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Comando ADB", text))
    // Android 13+ já mostra um aviso próprio ao copiar.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copiado", Toast.LENGTH_SHORT).show()
    }
}
