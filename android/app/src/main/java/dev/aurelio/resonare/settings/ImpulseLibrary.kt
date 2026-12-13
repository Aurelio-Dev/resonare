package dev.aurelio.resonare.settings

import android.content.Context
import android.net.Uri
import android.util.Log
import dev.aurelio.resonare.ResonareState
import java.io.File

/** Uma IR guardada no app. [info] = "2,1 s · estéreo · 48 kHz" (null se o arquivo estiver com problema). */
data class ImpulseEntry(val name: String, val bytes: Long, val info: String?, val modified: Long = 0)

/**
 * Acervo de respostas ao impulso do convolver: os arquivos .irs/.wav
 * importados ficam copiados na pasta privada do app (filesDir/irs). Os
 * ajustes guardam só o nome do arquivo, então um preset do Viper que cita
 * "Sala.irs" passa a funcionar assim que esse arquivo for importado.
 *
 * Tudo aqui lê ou grava arquivo: chamar fora do thread principal.
 */
object ImpulseLibrary {

    private const val TAG = "Resonare"
    private const val DIR = "irs"

    sealed interface ImportResult {
        data class Ok(val name: String, val info: String) : ImportResult
        data class Failed(val fileName: String, val message: String) : ImportResult
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    /** Lista os arquivos e atualiza [ResonareState.impulses]. */
    fun refresh(context: Context): List<ImpulseEntry> {
        val list = dir(context).listFiles().orEmpty()
            .filter { f -> f.isFile && ImpulseFile.EXTENSIONS.any { f.name.lowercase().endsWith(it) } }
            .sortedBy { it.name.lowercase() }
            .map { f -> ImpulseEntry(f.name, f.length(), infoOf(f), f.lastModified()) }
        ResonareState.impulses.value = list
        return list
    }

    fun names(context: Context): List<String> =
        dir(context).list().orEmpty().filter { n -> ImpulseFile.EXTENSIONS.any { n.lowercase().endsWith(it) } }

    private val infoCache = mutableMapOf<String, Pair<Long, String?>>()

    private fun infoOf(f: File): String? = synchronized(infoCache) {
        val key = f.name
        infoCache[key]?.takeIf { it.first == f.lastModified() }?.let { return it.second }
        val info = when (val r = runCatching { ImpulseFile.read(f.readBytes()) }.getOrNull()) {
            is ImpulseFile.Result.Ok -> ImpulseFile.describe(r.impulse.seconds, r.impulse.channels, r.impulse.sampleRate)
            else -> null
        }
        infoCache[key] = f.lastModified() to info
        info
    }

    /** Copia o arquivo para o acervo (mesmo nome substitui). Confere antes se é uma IR válida. */
    fun import(context: Context, uri: Uri): ImportResult {
        val original = PresetTransfer.displayName(context, uri)
        return runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > ImpulseFile.MAX_BYTES) {
                        return ImportResult.Failed(original, "Arquivo grande demais para uma resposta ao impulso.")
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: return ImportResult.Failed(original, "Não consegui abrir o arquivo.")
            importBytes(context, original, bytes)
        }.getOrElse { e ->
            Log.w(TAG, "Importar IR \"$original\" falhou", e)
            ImportResult.Failed(original, "Não consegui ler o arquivo (${e.javaClass.simpleName}).")
        }
    }

    fun importBytes(context: Context, fileName: String, bytes: ByteArray): ImportResult {
        val impulse = when (val r = ImpulseFile.read(bytes)) {
            is ImpulseFile.Result.Ok -> r.impulse
            is ImpulseFile.Result.Failed -> return ImportResult.Failed(fileName, r.message)
        }
        val name = ImpulseNames.clean(fileName)
        File(dir(context), name).writeBytes(bytes)
        val info = ImpulseFile.describe(impulse.seconds, impulse.channels, impulse.sampleRate)
        Log.i(TAG, "IR importada: $name ($info)")
        refresh(context)
        return ImportResult.Ok(name, info)
    }

    fun delete(context: Context, name: String) {
        File(dir(context), ImpulseNames.clean(name)).delete()
        refresh(context)
    }

    /** Lê a IR para o convolver. */
    fun load(context: Context, name: String): ImpulseFile.Result {
        val f = File(dir(context), ImpulseNames.clean(name))
        if (!f.isFile) return ImpulseFile.Result.Failed("Arquivo não encontrado no app: importe \"$name\".")
        if (f.length() > ImpulseFile.MAX_BYTES) return ImpulseFile.Result.Failed("Arquivo grande demais.")
        return runCatching { ImpulseFile.read(f.readBytes()) }
            .getOrElse { ImpulseFile.Result.Failed("Não consegui ler o arquivo (${it.javaClass.simpleName}).") }
    }
}
