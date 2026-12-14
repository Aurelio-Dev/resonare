package dev.aurelio.resonare

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.aurelio.resonare.audio.ContentWatcher
import dev.aurelio.resonare.audio.OriginalAudioMuter
import dev.aurelio.resonare.settings.CaptureApps
import dev.aurelio.resonare.settings.CaptureAppsMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Um app da lista "Apps na captura". */
private data class AppEntry(val pkg: String, val label: String, val kind: String, val blocked: Boolean)

/** Resumo da escolha ("Todos", "Só 2 apps"...), com os nomes dos apps. */
@Composable
internal fun captureAppsSummary(apps: CaptureApps): String {
    val context = LocalContext.current
    return remember(apps) { apps.summary { ContentWatcher.appLabel(context, it) } }
}

/** Nomes dos apps marcados, para o detalhe da linha em Ajustes. */
@Composable
internal fun captureAppsDetail(apps: CaptureApps): String {
    val context = LocalContext.current
    return remember(apps) {
        when (apps.mode) {
            CaptureAppsMode.ALL -> "Todo app que deixa capturar"
            else -> apps.marked.map { ContentWatcher.appLabel(context, it) }.sortedBy { it.lowercase() }
                .joinToString().ifEmpty { "Nenhum app marcado" }
        }
    }
}

/** Janela "Apps na captura": Todos / Só estes / Menos estes, com a lista de apps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaptureAppsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps by ResonareState.captureApps.collectAsState()
    val playing by ResonareState.playingNow.collectAsState()
    val seen by ResonareState.seenPlayers.collectAsState()
    val capture by ResonareState.capture.collectAsState()
    val running = capture is ResonareState.CaptureStatus.Running
    var query by remember { mutableStateOf("") }
    val all by produceState<List<AppEntry>?>(null) { value = withContext(Dispatchers.IO) { loadApps(context) } }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Rc.surface) {
        Column(
            Modifier
                .fillMaxHeight(SHEET_HEIGHT)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text("Apps na captura", style = displayStyle(MaterialTheme.typography.titleLarge), fontWeight = FontWeight.SemiBold)
                Text("Quais apps passam pelo Resonare no modo captura", style = MaterialTheme.typography.bodyMedium, color = Rc.muted)
            }
            Pick(CaptureAppsMode.entries.map { it.label }, apps.mode.ordinal) { i ->
                ResonareState.captureApps.update { it.copy(mode = CaptureAppsMode.entries[i]) }
            }
            Text(
                when (apps.mode) {
                    CaptureAppsMode.ALL -> "Todo app que toca mídia ou jogo e deixa capturar passa pelo Resonare (como sempre foi)."
                    CaptureAppsMode.ONLY -> "Só os apps marcados passam pelo Resonare. Os outros tocam normal, sem efeito."
                    CaptureAppsMode.EXCEPT -> "Todos os apps passam pelo Resonare, menos os marcados. Bom para deixar um jogo ou uma chamada de fora."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Rc.muted,
            )
            if (apps.mode == CaptureAppsMode.ONLY && apps.only.isEmpty()) {
                Text("Marque pelo menos um app: sem nenhum, a captura não pega som.", style = MaterialTheme.typography.bodySmall, color = Rc.warn)
            }
            val list = all
            val choosing = apps.mode != CaptureAppsMode.ALL
            if (choosing) SearchField(query, "Buscar app") { query = it }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (list == null) {
                    item { Text("Carregando os apps…", style = MaterialTheme.typography.bodySmall, color = Rc.muted) }
                } else {
                    val q = query.trim().lowercase()
                    val shown = list.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q) }
                    val now = System.currentTimeMillis()
                    fun recent(e: AppEntry) = e.pkg in playing || (seen[e.pkg] ?: 0L) > now - RECENT_MS
                    val (blocked, ok) = shown.partition { it.blocked }
                    val (recentApps, others) = ok.partition(::recent)
                    val toggle = { pkg: String -> ResonareState.captureApps.update { it.toggle(pkg) } }
                    if (choosing) {
                        if (recentApps.isNotEmpty()) {
                            item { GroupLabel("TOCANDO AGORA") }
                            group("r", recentApps.sortedByDescending { if (it.pkg in playing) Long.MAX_VALUE else seen[it.pkg] ?: 0L }) { e ->
                                val on = e.pkg in playing
                                AppLine(e, if (on) "● tocando agora" else agoText(now - (seen[e.pkg] ?: now)), if (on) Rc.cyan else Rc.muted, e.pkg in apps.marked) { toggle(e.pkg) }
                            }
                        }
                        // Marcados primeiro, depois por nome.
                        val sorted = others.sortedWith(compareBy<AppEntry>({ it.pkg !in apps.marked }, { it.label.lowercase() }))
                        if (sorted.isNotEmpty()) {
                            item { GroupLabel(if (recentApps.isEmpty()) "APPS" else "OUTROS APPS") }
                            group("o", sorted) { e -> AppLine(e, e.kind, Rc.muted, e.pkg in apps.marked) { toggle(e.pkg) } }
                        }
                    }
                    if (blocked.isNotEmpty()) {
                        item { GroupLabel("NÃO DEIXAM CAPTURAR") }
                        group("b", blocked.sortedBy { it.label.lowercase() }) { e ->
                            AppLine(e, "Bloqueia a captura · funciona no modo sessão", Rc.muted, null) {}
                        }
                    }
                    item {
                        Text(
                            if (running) "Muda na hora, sem pedir a permissão de novo (o som corta por meio segundo)."
                            else "Vale quando a captura começar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Rc.muted,
                            modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Box(Modifier.padding(top = 12.dp, bottom = 6.dp)) { SheetLabel(text) }
}

/** Apps de um grupo: um cartão só, com cantos arredondados no primeiro e no último. */
private fun LazyListScope.group(prefix: String, entries: List<AppEntry>, line: @Composable (AppEntry) -> Unit) {
    itemsIndexed(entries, key = { _, e -> prefix + e.pkg }) { i, e ->
        val top = if (i == 0) 16.dp else 0.dp
        val bottom = if (i == entries.lastIndex) 16.dp else 0.dp
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(top, top, bottom, bottom))
                .background(Rc.surface2),
        ) {
            line(e)
            if (i < entries.lastIndex) HorizontalDivider(color = Rc.outline.copy(alpha = 0.6f))
        }
    }
}

/** Uma linha de app: ícone, nome, detalhe e caixa de marcar ([checked] null = sem caixa). */
@Composable
private fun AppLine(e: AppEntry, detail: String, detailColor: androidx.compose.ui.graphics.Color, checked: Boolean?, onToggle: () -> Unit) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, e.pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(e.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (checked != null) Modifier.clickable(onClick = onToggle) else Modifier.alpha(0.55f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Rc.surface), contentAlignment = Alignment.Center) {
            icon?.let { Image(it, null, Modifier.size(36.dp)) }
                ?: Text(e.label.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(e.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (checked != null) CheckBox(checked)
    }
}

@Composable
private fun CheckBox(on: Boolean) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(22.dp)
            .clip(shape)
            .then(if (on) Modifier.background(Rc.accent) else Modifier.border(2.dp, Rc.muted, shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Icon(RIcons.Check, "Marcado", tint = Rc.bg, modifier = Modifier.size(16.dp))
    }
}

private fun agoText(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "tocou agora há pouco"
        min < 60 -> "tocou há $min min"
        else -> "tocou há ${min / 60} h"
    }
}

/** Apps com ícone na gaveta (menos o Resonare), com o tipo e se bloqueiam a captura. */
private fun loadApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    val pkgs = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.toSet() - context.packageName
    // Também quem já tocou ou já foi marcado (ex.: app sem ícone na gaveta).
    val extra = ResonareState.seenPlayers.value.keys + ResonareState.captureApps.value.let { it.only + it.except }
    return (pkgs + extra).mapNotNull { pkg ->
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
        if (pkg == context.packageName) return@mapNotNull null
        AppEntry(
            pkg = pkg,
            label = pm.getApplicationLabel(info).toString(),
            kind = when {
                info.category == ApplicationInfo.CATEGORY_GAME -> "jogo"
                info.category == ApplicationInfo.CATEGORY_AUDIO -> "música e áudio"
                info.category == ApplicationInfo.CATEGORY_VIDEO -> "vídeo"
                info.category == ApplicationInfo.CATEGORY_SOCIAL -> "social"
                info.category == ApplicationInfo.CATEGORY_NEWS -> "notícias"
                else -> ""
            },
            blocked = OriginalAudioMuter.blocksCapture(context, pkg),
        )
    }.sortedBy { it.label.lowercase() }
}

/** Quanto tempo um app que tocou fica em "Tocando agora". */
private const val RECENT_MS = 60 * 60_000L

