package dev.aurelio.resonare.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import dev.aurelio.resonare.ResonareState

/**
 * No modo captura o som original do app continua tocando: sem silenciá-lo,
 * ouviríamos o original e o processado juntos. Truque do RootlessJamesDSP:
 * anexar um DynamicsProcessing com ganho de entrada -200 dB e prioridade
 * máxima na sessão de cada player. A captura (AudioPlaybackCapture) pega o
 * áudio antes desse efeito, então o app continua capturável.
 *
 * Não silencia apps que bloqueiam captura (eles ficariam mudos), nem o
 * próprio Resonare. Roda num thread próprio, nunca no thread de áudio.
 */
class OriginalAudioMuter(private val context: Context) {

    private val thread = HandlerThread("ResonareMuter").apply { start() }
    private val handler = Handler(thread.looper)
    private val effects = HashMap<Int, Pair<DynamicsProcessing, String>>()
    private val myUid = Process.myUid()
    @Volatile private var enabled = true

    private val pollTask = object : Runnable {
        override fun run() {
            poll()
            handler.postDelayed(this, POLL_MS)
        }
    }

    fun start() = handler.post(pollTask)

    fun setEnabled(value: Boolean) {
        enabled = value
        refresh()
    }

    /** Lê as sessões de novo agora (ex.: mudou a escolha dos apps da captura). */
    fun refresh() {
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        handler.post {
            releaseAll()
            thread.quitSafely()
        }
    }

    private fun poll() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            publish("Precisa do Android 12+ para descobrir as sessões dos apps")
            return
        }
        if (context.checkSelfPermission(PERMISSION_DUMP) != PackageManager.PERMISSION_GRANTED) {
            publish("Sem a permissão DUMP: o som original toca junto. Veja as instruções de teste.")
            return
        }
        val players = try {
            PlaybackDump.parse(PlaybackDump.dumpService("audio"))
        } catch (e: Throwable) {
            Log.w(TAG, "Falha ao ler as sessões", e)
            publish("Não consegui ler as sessões: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
            return
        }
        notePlayers(players)
        if (!enabled) {
            releaseAll()
            publish("Desligado: o som original toca junto com o processado")
            return
        }

        // Só silencia o original dos apps que a captura processa (os outros tocam normal).
        val apps = ResonareState.captureApps.value
        val wanted = HashMap<Int, String>()
        for (p in players) {
            if (p.sessionId <= 0 || p.uid == myUid || p.state == "released") continue
            if (p.usage !in CAPTURED_USAGES) continue
            if (p.flags and (FLAG_NO_MEDIA_PROJECTION or FLAG_NO_SYSTEM_CAPTURE) != 0) continue
            val pkg = packageOf(p.uid) ?: continue
            if (blocksCapture(context, pkg)) continue
            if (!apps.processes(pkg)) continue
            wanted[p.sessionId] = pkg
        }

        (effects.keys - wanted.keys).forEach { sid -> effects.remove(sid)?.first?.release() }
        for ((sid, pkg) in wanted) {
            if (effects.containsKey(sid)) continue
            try {
                val dp = DynamicsProcessing(Int.MAX_VALUE, sid, null)
                dp.setInputGainAllChannelsTo(-200f)
                dp.enabled = true
                effects[sid] = dp to pkg
                Log.i(TAG, "Original silenciado: $pkg (sessão $sid)")
            } catch (e: RuntimeException) {
                Log.w(TAG, "Não consegui silenciar $pkg (sessão $sid)", e)
            }
        }
        publish(
            if (effects.isEmpty()) "Nenhum app tocando agora" else "Silenciando o original de:",
            effects.values.map { it.second }.distinct().sorted(),
        )
    }

    /** Guarda quem está tocando (para a janela "Apps na captura" mostrar primeiro). */
    private fun notePlayers(players: List<PlaybackDump.Player>) {
        val now = System.currentTimeMillis()
        val playing = HashSet<String>()
        val seen = HashMap(ResonareState.seenPlayers.value)
        for (p in players) {
            if (p.uid == myUid || p.state == "released" || p.usage !in CAPTURED_USAGES) continue
            val pkg = packageOf(p.uid) ?: continue
            if (p.state == "started") {
                playing += pkg
                seen[pkg] = now
            } else if (pkg !in seen) {
                seen[pkg] = 0L
            }
        }
        ResonareState.playingNow.value = playing
        ResonareState.seenPlayers.value = seen
    }

    private fun releaseAll() {
        effects.values.forEach { it.first.release() }
        effects.clear()
    }

    private fun publish(message: String, packages: List<String> = emptyList()) {
        ResonareState.mute.value = ResonareState.MuteStatus(message, packages)
    }

    private fun packageOf(uid: Int): String? =
        context.packageManager.getPackagesForUid(uid)?.firstOrNull()

    companion object {
        /** Apps que não deixam capturar: silenciar deixaria o app mudo. */
        fun blocksCapture(context: Context, pkg: String): Boolean {
            if (pkg in KNOWN_BLOCKED) return true
            val info = try {
                context.packageManager.getApplicationInfo(pkg, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                return true
            }
            // Apps feitos para antes do Android 10 bloqueiam captura por padrão.
            // (O atributo allowAudioPlaybackCapture="false" do manifesto não é
            // visível para outros apps; por isso a lista conhecida acima.)
            return info.targetSdkVersion < Build.VERSION_CODES.Q
        }

        private const val TAG = "Resonare"
        private const val POLL_MS = 2000L
        const val PERMISSION_DUMP = Manifest.permission.DUMP

        // Valores de AudioAttributes (ocultos na API pública).
        private const val FLAG_NO_MEDIA_PROJECTION = 1 shl 10
        private const val FLAG_NO_SYSTEM_CAPTURE = 1 shl 12

        /** Precisa bater com os usos capturados em [CaptureLoop]. */
        val CAPTURED_USAGES = setOf("USAGE_MEDIA", "USAGE_GAME", "USAGE_UNKNOWN")

        val KNOWN_BLOCKED = setOf(
            "com.spotify.music",
            "com.android.chrome",
        )
    }
}
