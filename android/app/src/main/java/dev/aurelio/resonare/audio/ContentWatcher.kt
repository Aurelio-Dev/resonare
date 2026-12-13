package dev.aurelio.resonare.audio

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Process
import android.util.Log
import dev.aurelio.resonare.ContentModes
import dev.aurelio.resonare.ResonareState
import dev.aurelio.resonare.settings.ContentDetection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Olha, de tempos em tempos, quais apps estão tocando e troca o perfil por
 * conteúdo (só com a troca automática ligada). Nada sai do aparelho: só lê
 * a lista de players do sistema, e o app da tela se o usuário der o acesso
 * de uso (opcional).
 *
 * - Com a permissão DUMP (a mesma do modo captura): sabe qual app toca cada som.
 * - Sem ela: só o tipo de áudio que o app declara (música, filme, fala, jogo).
 * - Acesso de uso (opcional): sabe o app que está na tela; ajuda a escolher
 *   quando dois apps tocam ou quando não há DUMP.
 */
class ContentWatcher(private val context: Context) {

    private val pm = context.packageManager
    private val audio = context.getSystemService(AudioManager::class.java)
    private val kinds = HashMap<String, ContentDetection.AppKind>()

    fun start(scope: CoroutineScope) = scope.launch {
        ResonareState.contentAuto.collectLatest { on ->
            if (!on) {
                ResonareState.nowPlaying.value = null
                ResonareState.contentWatchStatus.value = ""
                return@collectLatest
            }
            while (true) {
                if (ResonareState.eq.value.enabled) {
                    val decision = withContext(Dispatchers.IO) { runCatching { read() }.getOrElse {
                        Log.w(TAG, "Troca automática: falha ao ler os apps", it)
                        null
                    } }
                    ResonareState.nowPlaying.value = decision
                    ContentModes.switcher.onDecision(decision, ResonareState.contentMode.value)
                        ?.let { ContentModes.select(it, manual = false) }
                }
                delay(POLL_MS)
            }
        }
    }

    private fun read(): ContentDetection.Decision? {
        val withDump = hasDump(context)
        val foreground = if (hasUsageAccess(context)) foregroundApp() else null
        val players = if (withDump) playersFromDump() else playersFromAudioManager()
        ResonareState.contentWatchStatus.value = when {
            withDump && foreground != null -> "Vendo qual app toca cada som (DUMP) e o app da tela."
            withDump -> "Vendo qual app toca cada som (DUMP)."
            foreground != null -> "Sem DUMP: usando o app da tela e o tipo de áudio."
            else -> "Sem DUMP e sem acesso de uso: só pelo tipo de áudio que o app declara (menos preciso)."
        }
        return ContentDetection.decide(
            players, foreground, ResonareState.appRules.value, ::kindOf, context.packageName,
        )
    }

    private fun playersFromDump(): List<ContentDetection.Player> {
        val myUid = Process.myUid()
        return PlaybackDump.parse(PlaybackDump.dumpService("audio"))
            .filter { it.uid != myUid && (it.state.isEmpty() || it.state == "started") }
            .map { ContentDetection.Player(pm.getPackagesForUid(it.uid)?.firstOrNull(), it.usage, it.content) }
    }

    /**
     * Sem DUMP o Android não diz de quem é cada player, só o tipo de áudio.
     * (A lista pode incluir players pausados há pouco: o estado de cada um é API oculta.)
     */
    private fun playersFromAudioManager(): List<ContentDetection.Player> =
        audio.activePlaybackConfigurations
            .map { ContentDetection.Player(null, usageName(it.audioAttributes), contentName(it.audioAttributes)) }

    private fun foregroundApp(): String? {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 10 * 60_000L, now)
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        return last
    }

    private fun kindOf(pkg: String): ContentDetection.AppKind = kinds.getOrPut(pkg) {
        val info = try {
            pm.getApplicationInfo(pkg, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return@getOrPut ContentDetection.AppKind.OTHER
        }
        @Suppress("DEPRECATION")
        when {
            info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0 ->
                ContentDetection.AppKind.GAME
            info.category == ApplicationInfo.CATEGORY_VIDEO -> ContentDetection.AppKind.VIDEO
            info.category == ApplicationInfo.CATEGORY_AUDIO -> ContentDetection.AppKind.AUDIO
            else -> ContentDetection.AppKind.OTHER
        }
    }

    companion object {
        private const val TAG = "Resonare"
        private const val POLL_MS = 2500L

        fun hasDump(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(OriginalAudioMuter.PERMISSION_DUMP) == PackageManager.PERMISSION_GRANTED

        /** "Acesso aos dados de uso" (Configurações > Apps > Acesso especial). */
        fun hasUsageAccess(context: Context): Boolean = runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            if (mode == AppOpsManager.MODE_DEFAULT) {
                context.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                mode == AppOpsManager.MODE_ALLOWED
            }
        }.getOrDefault(false)

        /** Nome do app para a tela (ou o pacote, se não achar). */
        fun appLabel(context: Context, pkg: String): String = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)

        fun usageName(a: AudioAttributes): String = when (a.usage) {
            AudioAttributes.USAGE_MEDIA -> "USAGE_MEDIA"
            AudioAttributes.USAGE_GAME -> "USAGE_GAME"
            AudioAttributes.USAGE_UNKNOWN -> "USAGE_UNKNOWN"
            else -> "USAGE_OTHER"
        }

        fun contentName(a: AudioAttributes): String = when (a.contentType) {
            AudioAttributes.CONTENT_TYPE_MUSIC -> "CONTENT_TYPE_MUSIC"
            AudioAttributes.CONTENT_TYPE_MOVIE -> "CONTENT_TYPE_MOVIE"
            AudioAttributes.CONTENT_TYPE_SPEECH -> "CONTENT_TYPE_SPEECH"
            else -> "CONTENT_TYPE_UNKNOWN"
        }
    }
}
