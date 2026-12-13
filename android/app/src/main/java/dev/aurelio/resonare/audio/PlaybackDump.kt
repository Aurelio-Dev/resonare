package dev.aurelio.resonare.audio

import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.FileInputStream

/**
 * Lê a lista de players ativos do sistema (`dumpsys audio`), que é o único jeito
 * sem root de descobrir a sessão de áudio de apps que não a anunciam (ex.: YouTube,
 * jogos). Precisa da permissão DUMP, dada uma vez pelo ADB:
 *
 *     adb shell pm grant dev.aurelio.resonare android.permission.DUMP
 *
 * Mesma técnica do RootlessJamesDSP. Só funciona no Android 12+ (antes disso a
 * linha do dump não traz o id da sessão).
 */
object PlaybackDump {

    data class Player(
        val uid: Int,
        val pid: Int,
        val usage: String,
        val content: String,
        val flags: Int,
        val sessionId: Int,
        val state: String,
    )

    // Ex.: "AudioPlaybackConfiguration piid:79 deviceId:2 u/pid:10184/5872 type:android.media.MediaPlayer
    //       state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x800
    //       tags= bundle=null sessionId:1234 ..."
    private val lineRegex = Regex(
        """AudioPlaybackConfiguration.*?u/pid:(\d+)/(\d+)(?:.*?state:(\w+))?.*?usage=(\w+).*?content=(\w+)""" +
            """(?:.*?flags=0x([0-9a-fA-F]+))?.*?sessionId:(\d+)""",
    )

    fun parse(dump: String): List<Player> = dump.lineSequence().mapNotNull { line ->
        val m = lineRegex.find(line) ?: return@mapNotNull null
        val g = m.groupValues
        Player(
            uid = g[1].toIntOrNull() ?: return@mapNotNull null,
            pid = g[2].toIntOrNull() ?: 0,
            state = g[3],
            usage = g[4],
            content = g[5],
            flags = g[6].takeIf { it.isNotEmpty() }?.toIntOrNull(16) ?: 0,
            sessionId = g[7].toIntOrNull() ?: 0,
        )
    }.toList()

    /** Faz o dump de um serviço do sistema. Lança exceção se não der (sem DUMP, API bloqueada...). */
    fun dumpService(name: String): String {
        // android.os.ServiceManager é API oculta, mas acessível (lista "unsupported").
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, name) as? IBinder
            ?: error("serviço '$name' não encontrado")
        val (read, write) = ParcelFileDescriptor.createPipe()
        try {
            binder.dumpAsync(write.fileDescriptor, emptyArray())
        } finally {
            write.close()
        }
        return read.use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
    }
}
