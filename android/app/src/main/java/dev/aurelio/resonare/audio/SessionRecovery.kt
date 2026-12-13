package dev.aurelio.resonare.audio

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.aurelio.resonare.ResonareState
import kotlinx.coroutines.flow.update

/**
 * Recupera as sessões do modo sessão quando o processo do app recomeça (depois
 * de atualizar o APK, de o sistema fechar o app em segundo plano etc.).
 *
 * Os players só anunciam a sessão quando começam a tocar. Se o Resonare
 * reinicia no meio da música, o anúncio já passou e o modo sessão fica sem
 * saber do Spotify até ele anunciar de novo. Por isso:
 *  - as sessões anunciadas ficam salvas (e saem quando o player avisa que
 *    fechou);
 *  - com a permissão DUMP (Android 12+), o app também procura na lista de
 *    players do sistema as sessões dos apps que já anunciaram alguma vez.
 */
object SessionRecovery {

    private const val PREFS = "resonare_sessions"
    private const val KEY_SESSIONS = "sessions"
    private const val KEY_ANNOUNCERS = "announcers"
    private const val TAG = "Resonare"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun onOpened(context: Context, sessionId: Int, pkg: String?) {
        val p = prefs(context)
        val sessions = p.getStringSet(KEY_SESSIONS, emptySet()).orEmpty().filterNot { it.startsWith("$sessionId:") }
        val announcers = p.getStringSet(KEY_ANNOUNCERS, emptySet()).orEmpty()
        p.edit()
            .putStringSet(KEY_SESSIONS, (sessions + "$sessionId:${pkg ?: "desconhecido"}").toSet())
            .putStringSet(KEY_ANNOUNCERS, if (pkg != null) announcers + pkg else announcers)
            .apply()
    }

    fun onClosed(context: Context, sessionId: Int) {
        val p = prefs(context)
        val sessions = p.getStringSet(KEY_SESSIONS, emptySet()).orEmpty().filterNot { it.startsWith("$sessionId:") }
        p.edit().putStringSet(KEY_SESSIONS, sessions.toSet()).apply()
    }

    /** Junta às sessões conhecidas as salvas e as achadas no sistema. Pode rodar fora do thread principal. */
    fun recover(context: Context) {
        val p = prefs(context)
        val found = HashMap<Int, String>()
        p.getStringSet(KEY_SESSIONS, emptySet()).orEmpty().forEach { entry ->
            val sid = entry.substringBefore(':').toIntOrNull() ?: return@forEach
            found[sid] = entry.substringAfter(':')
        }
        val announcers = p.getStringSet(KEY_ANNOUNCERS, emptySet()).orEmpty()
        if (announcers.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission("android.permission.DUMP") == PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { PlaybackDump.parse(PlaybackDump.dumpService("audio")) }
                .onFailure { Log.w(TAG, "Não consegui ler as sessões para recuperar", it) }
                .getOrDefault(emptyList())
                .forEach { player ->
                    if (player.sessionId <= 0 || player.state == "released") return@forEach
                    val pkg = context.packageManager.getPackagesForUid(player.uid)?.firstOrNull { it in announcers }
                    if (pkg != null) found[player.sessionId] = pkg
                }
        }
        if (found.isEmpty()) return
        Log.i(TAG, "Sessões recuperadas: $found")
        ResonareState.announcedSessions.update { found + it }
    }
}
