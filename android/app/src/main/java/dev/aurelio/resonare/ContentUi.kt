package dev.aurelio.resonare

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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

/** Início: título "Perfil" com ⓘ, chave "Automático" e os perfis em chips. */
@Composable
internal fun ContentProfileChips() {
    val mode by ResonareState.contentMode.collectAsState()
    val auto by ResonareState.contentAuto.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TitleInfo("Perfil", Infos.CONTENT, Modifier.weight(1f))
            Text("Automático", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
            Spacer(Modifier.width(8.dp))
            Switch(checked = auto, onCheckedChange = { ResonareState.contentAuto.value = it })
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ContentMode.entries.forEach { m ->
                ChipButton(m.label, m == mode) { ContentModes.select(m, manual = true) }
            }
        }
    }
}

/** Ajustes: troca automática, regras dos apps e voltar o perfil ao ajuste pronto. */
@Composable
internal fun ContentSettings() {
    val mode by ResonareState.contentMode.collectAsState()
    val auto by ResonareState.contentAuto.collectAsState()
    var resetting by remember { mutableStateOf(false) }

    SettingsGroup("Perfis por conteúdo") {
        SettingsItem(
            title = "Trocar sozinho pelo app",
            detail = "Perfil atual: ${mode.label}",
            checked = auto,
            onCheckedChange = { ResonareState.contentAuto.value = it },
            info = Infos.CONTENT_AUTO,
        )
        if (auto) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { AutoSection() }
            HorizontalDivider(color = Rc.outline, modifier = Modifier.padding(horizontal = 16.dp))
        }
        SettingsItem(
            title = "Voltar perfil ao ajuste pronto",
            detail = if (mode == ContentMode.CUSTOM) "O Personalizado não tem ajuste pronto" else "Só o perfil atual (${mode.label})",
            divider = false,
            info = Infos.CONTENT,
            onClick = if (mode == ContentMode.CUSTOM) null else ({ resetting = true }),
        )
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

    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.labelMedium, color = Rc.muted)
    val p = playing
    if (p == null) {
        Text("Nada tocando agora (fica o perfil atual).", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
    } else {
        val who = p.packageName?.let { ContentWatcher.appLabel(context, it) } ?: "Um app"
        val what = p.mode?.label ?: "não trocar"
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tocando: $who → $what (${p.reason.label})", Modifier.weight(1f))
            p.packageName?.let { pkg -> TextButton(onClick = { editing = pkg }) { Text("Mudar") } }
        }
    }

    if (!hasDump) {
        Note("Sem a permissão DUMP o Resonare só vê o tipo de áudio que o app declara. Libere em Permissões.", Rc.warn)
    }
    if (!usageAccess) UsageAccessOffer()

    if (rules.isNotEmpty()) {
        Text("Regras dos apps", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        rules.entries.sortedBy { ContentWatcher.appLabel(context, it.key).lowercase() }.forEach { (pkg, m) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ContentWatcher.appLabel(context, pkg))
                    Text(m?.label ?: "Não trocar", style = MaterialTheme.typography.bodySmall, color = Rc.muted)
                }
                TextButton(onClick = { editing = pkg }) { Text("Mudar") }
                TextButton(onClick = { ResonareState.appRules.update { it - pkg } }) { Text("Remover", color = Rc.muted) }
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

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Rc.surface2)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Opcional: acesso aos dados de uso", style = MaterialTheme.typography.titleSmall)
        Text(
            "Ajuda a saber qual app está na tela quando dois tocam juntos. A troca automática funciona sem isso.",
            style = MaterialTheme.typography.bodySmall,
            color = Rc.muted,
        )
        SafetyCard("É seguro? O que o Resonare vê?", "Só o nome do app na tela. Toque para ler tudo.", Infos.USAGE_ACCESS)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Abrir configuração") { openUsageSettings(context) }
            if (shizuku == ShizukuHelper.State.READY) {
                SmallButton("Liberar pelo Shizuku", soft = false) {
                    scope.launch {
                        val err = ShizukuHelper.runCommands(listOf(ShizukuHelper.usageAccessCommand(context.packageName)))
                        message = err?.let { "Não deu: $it" } ?: "Liberado pelo Shizuku."
                    }
                }
            }
        }
        if (shizuku == ShizukuHelper.State.READY) {
            Text(
                "O Shizuku roda só: appops set ${context.packageName} GET_USAGE_STATS allow",
                style = MaterialTheme.typography.labelSmall,
                color = Rc.muted,
            )
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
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
