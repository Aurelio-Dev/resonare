package dev.aurelio.resonare.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/** A parte Android de exportar/importar: ler e gravar arquivos escolhidos pelo usuário e compartilhar. */
object PresetTransfer {

    private const val TAG = "Resonare"
    private const val EXPORT_DIR = "exports"

    /** É uma resposta ao impulso (.irs/.wav, ou um WAV com outro nome)? Lê só o começo. */
    fun isImpulse(context: Context, uri: Uri): Boolean {
        val name = displayName(context, uri)
        if (ImpulseFile.looksLikeImpulse(name)) return true
        val head = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(12) }
        }.getOrNull()
        return ImpulseFile.looksLikeImpulse(name, head)
    }

    /** É uma HRTF do surround (.sofa, ou um HDF5 com outro nome)? Lê só o começo. */
    fun isSofa(context: Context, uri: Uri): Boolean {
        val name = displayName(context, uri)
        if (SofaNames.looksLikeSofa(name)) return true
        val head = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(8) }
        }.getOrNull()
        return SofaNames.looksLikeSofa(null, head)
    }

    /**
     * Lê os arquivos (chamar fora do thread principal). [impulses]: arquivos
     * do convolver que já estão no app (ver [PresetFile.read]).
     */
    fun read(context: Context, uris: List<Uri>, impulses: Collection<String> = emptyList()): List<FileImport> = uris.distinct().map { uri ->
        val name = displayName(context, uri)
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = input.readNBytesCompat(PresetFile.MAX_BYTES + 1)
                buf
            } ?: return@map FileImport.Failed(name, "Não consegui abrir o arquivo.")
            PresetFile.read(name, bytes, impulses).also { r ->
                Log.i(TAG, "Importar \"$name\": " + when (r) {
                    is FileImport.Ok -> "${r.presets.size} preset(s), ${r.presets.firstOrNull()?.source}"
                    is FileImport.Failed -> "falhou (${r.message})"
                })
            }
        }.getOrElse { e ->
            Log.w(TAG, "Importar \"$name\" falhou", e)
            FileImport.Failed(name, "Não consegui ler o arquivo (${e.javaClass.simpleName}).")
        }
    }

    fun displayName(context: Context, uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo"
    }

    /** Grava o texto no arquivo que o usuário criou no seletor. */
    fun write(context: Context, uri: Uri, text: String): Boolean = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
    }.onFailure { Log.w(TAG, "Exportar falhou", it) }.getOrDefault(false)

    /** Intent de compartilhar (WhatsApp, Drive, e-mail...) com o arquivo de presets. */
    fun shareIntent(context: Context, fileName: String, text: String): Intent {
        val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // só o último compartilhamento fica
        val file = File(dir, fileName)
        file.writeText(text)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = PresetFile.MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName.removeSuffix(PresetFile.EXTENSION))
            clipData = ClipData.newRawUri(fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Compartilhar presets")
    }

    /** Arquivos que chegaram por "Abrir com" ou "Compartilhar" de outro app. */
    @Suppress("DEPRECATION")
    fun urisFrom(intent: Intent?): List<Uri> {
        intent ?: return emptyList()
        return when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < max) {
            val n = read(buf, 0, minOf(buf.size, max - total))
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
