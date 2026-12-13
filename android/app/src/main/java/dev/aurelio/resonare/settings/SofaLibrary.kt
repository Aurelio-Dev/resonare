package dev.aurelio.resonare.settings

import android.content.Context
import android.net.Uri
import android.util.Log
import dev.aurelio.resonare.ResonareState
import dev.aurelio.resonare.audio.SofaNative
import java.io.File

/** Um arquivo .sofa guardado no app. [info] = "710 direções · 44,1 kHz · 1,4 m" (null = arquivo com problema). */
data class SofaEntry(val name: String, val bytes: Long, val info: String?)

/**
 * HRTFs do surround virtual: a do KEMAR (MIT) que vem no app (assets) e os
 * arquivos .sofa importados, copiados para a pasta privada do app
 * (filesDir/sofa). Os ajustes guardam só o nome do arquivo.
 *
 * Tudo aqui lê ou grava arquivo: chamar fora do thread principal.
 */
object SofaLibrary {

    private const val TAG = "Resonare"
    private const val DIR = "sofa"
    private const val KEMAR_ASSET = "hrtf/mit_kemar.sofa"

    sealed interface ImportResult {
        data class Ok(val name: String, val info: String) : ImportResult
        data class Failed(val fileName: String, val message: String) : ImportResult
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    /** A HRTF do KEMAR embutida no app. */
    fun kemar(context: Context): ByteArray = context.assets.open(KEMAR_ASSET).use { it.readBytes() }

    /** Lista os arquivos e atualiza [ResonareState.sofaFiles]. */
    fun refresh(context: Context): List<SofaEntry> {
        val list = dir(context).listFiles().orEmpty()
            .filter { f -> f.isFile && f.name.lowercase().endsWith(SofaNames.EXTENSION) }
            .sortedBy { it.name.lowercase() }
            .map { f -> SofaEntry(f.name, f.length(), infoOf(f)) }
        ResonareState.sofaFiles.value = list
        return list
    }

    private val infoCache = mutableMapOf<String, Pair<Long, String?>>()

    private fun infoOf(f: File): String? = synchronized(infoCache) {
        infoCache[f.name]?.takeIf { it.first == f.lastModified() }?.let { return it.second }
        val info = runCatching { SofaNative.inspect(f.readBytes()) }.getOrNull()
            ?.takeIf { it.ok }
            ?.let { SofaNames.describe(it.directions, it.sampleRate, it.minDistance) }
        infoCache[f.name] = f.lastModified() to info
        info
    }

    /** Copia o arquivo para o app (mesmo nome substitui). Confere antes se é um SOFA utilizável. */
    fun import(context: Context, uri: Uri): ImportResult {
        val original = PresetTransfer.displayName(context, uri)
        return runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(256 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > SofaNames.MAX_BYTES) return ImportResult.Failed(original, "Arquivo grande demais (máximo 64 MB).")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: return ImportResult.Failed(original, "Não consegui abrir o arquivo.")
            val check = SofaNative.inspect(bytes)
            if (!check.ok) return ImportResult.Failed(original, SofaNames.errorMessage(check.status))
            val name = SofaNames.clean(original)
            File(dir(context), name).writeBytes(bytes)
            val info = SofaNames.describe(check.directions, check.sampleRate, check.minDistance)
            Log.i(TAG, "SOFA importado: $name ($info)")
            refresh(context)
            ImportResult.Ok(name, info)
        }.getOrElse { e ->
            Log.w(TAG, "Importar SOFA \"$original\" falhou", e)
            ImportResult.Failed(original, "Não consegui ler o arquivo (${e.javaClass.simpleName}).")
        }
    }

    fun delete(context: Context, name: String) {
        File(dir(context), SofaNames.clean(name)).delete()
        refresh(context)
    }

    /** O arquivo inteiro, ou null se não existir. */
    fun load(context: Context, name: String): ByteArray? {
        val f = File(dir(context), SofaNames.clean(name))
        if (!f.isFile || f.length() > SofaNames.MAX_BYTES) return null
        return runCatching { f.readBytes() }.getOrNull()
    }
}
