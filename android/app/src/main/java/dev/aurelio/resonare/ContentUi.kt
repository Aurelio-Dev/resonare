package dev.aurelio.resonare

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.aurelio.resonare.audio.ContentWatcher
import dev.aurelio.resonare.settings.ContentDetection
import dev.aurelio.resonare.settings.ContentMode
import dev.aurelio.resonare.setup.ShizukuHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Perfis por conteúdo (Música, Filme e vídeo, Jogo, Voz e podcast,
 * Personalizado) e a troca automática pelo app que está tocando.
 */
@Composable
internal fun ContentProfilesCard() {
    val mode by ResonareState.contentMode.collectAsState()
    val auto by ResonareState.contentAuto.collectAsState()
    val profilesOn by ResonareState.profilesEnabled.collectAsState()
    val output by ResonareState.currentOutput.collectAsState()
    var resetting by remember { mutableStateOf(false) }
    val modes = ContentMode.entries

    Section("Perfis por conteúdo") {
        Text(
            "Cada perfil é um som separado, como no Dolby. Os prontos (Música, Filme e vídeo, Jogo, Voz e " +
                "podcast) começam com um ajuste pensado para aquele tipo de conteúdo, e o que você mexer fica " +
                "guardado no perfil. O Personalizado é o seu som de sempre.",
            style = MaterialTheme.typography.bodySmall,
        )
        ChoiceRow(modes.map { it.label }, modes.indexOf(mode)) { ContentModes.select(modes[it], manual = true) }
        Text("${mode.label}: ${mode.hint}.", style = MaterialTheme.typography.bodyMedium)
        Text(
            if (profilesOn && output != null) {
                "Este perfil é guardado para \"${output!!.name}\": cada saída tem os seus perfis. A correção do " +
                    "fone vale em todos os perfis da saída."
            } else {
                "Perfis por saída desligados: os perfis valem para qualquer saída."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Presets e \"Zerar tudo\" mudam o som do perfil atual.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (mode != ContentMode.CUSTOM) {
            OutlinedButton(onClick = { resetting = true }) { Text("Voltar ao ajuste pronto") }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        LabeledSwitch("Trocar sozinho pelo app que está tocando", auto) { ResonareState.contentAuto.value = it }
        Text(
            "Ex.: Spotify vira Música, YouTube e Netflix viram Filme e vídeo, jogos viram Jogo, Pocket Casts " +
                "vira Voz e podcast. Se você escolher um perfil na mão, ele fica até tocar outro app.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (auto) AutoSection()
    }

    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false },
            title = { Text("Voltar \"${mode.label}\" ao ajuste pronto?") },
            text = {
                Text(
                    "O que você mudou neste perfil se perde. A correção do fone, o volume, o balanço, o crossfeed " +
                        "e a otimização de alto-falante continuam como estão.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ContentModes.resetCurrent()
                    resetting = false
                }) { Text("Voltar ao pronto") }
            },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun AutoSection() {
    val context = LocalContext.current
    val status by ResonareState.contentWatchStatus.collectAsState()
    val playing by ResonareState.nowPlaying.collectAsState()
    val rules by ResonareState.appRules.collectAsState()
    var usageAccess by remember { mutableStateOf(ContentWatcher.hasUsageAccess(context)) }
    var hasDump by remember { mutableStateOf(ContentWatcher.hasDump(context)) }
    var editing by remember { mutableStateOf<String?>(null) }

    // O usuário pode ligar o acesso nas configurações e voltar: confere de tempos em tempos.
    LaunchedEffect(Unit) {
        while (true) {
            usageAccess = ContentWatcher.hasUsageAccess(context)
            hasDump = ContentWatcher.hasDump(context)
            delay(2000)
        }
    }

    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.labelMedium)
    val p = playing
    if (p == null) {
        Text("Nada tocando agora (fica o perfil atual).", style = MaterialTheme.typography.bodyMedium)
    } else {
        val who = p.packageName?.let { ContentWatcher.appLabel(context, it) } ?: "Um app"
        val what = p.mode?.label ?: "não trocar"
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tocando: $who → $what (${p.reason.label})", Modifier.weight(1f))
            p.packageName?.let { pkg -> TextButton(onClick = { editing = pkg }) { Text("Mudar") } }
        }
    }

    if (!hasDump) {
        Text(
            "Para saber qual app toca cada som, libere a permissão DUMP em \"Permissões\" (a mesma do modo " +
                "captura). Sem ela, o Resonare só vê o tipo de áudio que o app declara.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (!usageAccess) UsageAccessOffer()

    if (rules.isNotEmpty()) {
        Text("Regras dos apps", style = MaterialTheme.typography.titleSmall)
        rules.entries.sortedBy { ContentWatcher.appLabel(context, it.key).lowercase() }.forEach { (pkg, m) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ContentWatcher.appLabel(context, pkg))
                    Text(m?.label ?: "Não trocar", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { editing = pkg }) { Text("Mudar") }
                TextButton(onClick = { ResonareState.appRules.update { it - pkg } }) { Text("Remover") }
            }
        }
    }

    editing?.let { pkg ->
        RuleDialog(
            appName = ContentWatcher.appLabel(context, pkg),
            current = rules[pkg],
            hasRule = rules.containsKey(pkg),
            onDismiss = { editing = null },
            onPick = { choice ->
                ResonareState.appRules.update {
                    when (choice) {
                        RuleChoice.Automatic -> it - pkg
                        RuleChoice.Keep -> it + (pkg to null)
                        is RuleChoice.Mode -> it + (pkg to choice.mode)
                    }
                }
                editing = null
            },
        )
    }
}

private sealed interface RuleChoice {
    data object Automatic : RuleChoice
    data object Keep : RuleChoice
    data class Mode(val mode: ContentMode) : RuleChoice
}

@Composable
private fun RuleDialog(
    appName: String,
    current: ContentMode?,
    hasRule: Boolean,
    onDismiss: () -> Unit,
    onPick: (RuleChoice) -> Unit,
) {
    val options: List<Pair<String, RuleChoice>> =
        ContentMode.entries.map { it.label to RuleChoice.Mode(it) } +
            listOf("Não trocar" to RuleChoice.Keep, "Automático (sem regra)" to RuleChoice.Automatic)
    val selected = when {
        !hasRule -> options.lastIndex
        current == null -> options.lastIndex - 1
        else -> ContentMode.entries.indexOf(current)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Perfil para $appName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Quando $appName estiver tocando, o Resonare troca para o perfil escolhido. \"Não trocar\" " +
                        "deixa o perfil como estiver. \"Automático\" volta a decidir sozinho.",
                    style = MaterialTheme.typography.bodySmall,
                )
                ChoiceRow(options.map { it.first }, selected) { onPick(options[it].second) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

/** Acesso de uso: opcional, com texto claro do que é e do que não é. */
@Composable
private fun UsageAccessOffer() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shizuku by ShizukuHelper.state.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Opcional: acesso aos dados de uso", style = MaterialTheme.typography.titleSmall)
            Text(
                "Deixa o Resonare saber qual app está na tela. Ajuda quando dois apps tocam ao mesmo tempo e " +
                    "quando não há a permissão DUMP. A troca automática funciona sem isso.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("É seguro?", style = MaterialTheme.typography.titleSmall)
            Text(
                "Sim. É um acesso oficial do Android (Configurações > Apps > Acesso especial > Acesso aos dados " +
                    "de uso), o mesmo que apps de bem-estar digital usam:\n" +
                    "• O Resonare só lê o nome do app que está na tela, para escolher o perfil. Não lê mensagens, " +
                    "telas, senhas nem o que você digita.\n" +
                    "• Nada é guardado nem enviado: o Resonare não tem permissão de internet.\n" +
                    "• Não é root, não mexe no sistema e não afeta a garantia.\n" +
                    "• É reversível: desligue na mesma tela quando quiser, ou desinstale o app.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { openUsageSettings(context) }) { Text("Abrir configuração") }
                if (shizuku == ShizukuHelper.State.READY) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val err = ShizukuHelper.runCommands(listOf(ShizukuHelper.usageAccessCommand(context.packageName)))
                            message = err?.let { "Não deu: $it" } ?: "Liberado pelo Shizuku."
                        }
                    }) { Text("Liberar pelo Shizuku") }
                }
            }
            if (shizuku == ShizukuHelper.State.READY) {
                Text(
                    "O Shizuku roda só: appops set ${context.packageName} GET_USAGE_STATS allow",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private fun openUsageSettings(context: Context) {
    // Alguns aparelhos abrem direto no Resonare com o pacote; outros só aceitam a lista.
    val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${context.packageName}".toUri())
    val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    for (i in listOf(direct, list)) {
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}

/** Para o resumo do topo: "Perfil: Música (automático)". */
internal fun contentSummary(mode: ContentMode, auto: Boolean, playing: ContentDetection.Decision?): String =
    "Perfil: ${mode.label}" + if (auto && playing?.mode == mode) " (automático)" else ""
