package dev.aurelio.resonare.settings

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.util.zip.GZIPInputStream

/** Carrega o banco do AutoEQ dos assets uma vez só (uns 100 ms, fora do thread principal). */
object AutoEqAssets {

    private val lock = Mutex()

    @Volatile
    private var cached: AutoEqDb? = null

    suspend fun load(context: Context): AutoEqDb {
        cached?.let { return it }
        return lock.withLock {
            cached ?: withContext(Dispatchers.IO) {
                val db = runCatching { read(context) }
                    .onFailure { Log.w("Resonare", "Banco do AutoEQ não abriu", it) }
                    .getOrDefault(AutoEqDb(emptyList()))
                Log.i("Resonare", "AutoEQ: ${db.entries.size} fones (${db.date})")
                db
            }.also { if (it.entries.isNotEmpty()) cached = it }
        }
    }

    /**
     * O arquivo é gzip, mas sem a extensão .gz: o build do Android descompacta
     * assets .gz e tira a extensão, e aí o nome não bate. Por garantia, aceita
     * o conteúdo compactado ou não.
     */
    private fun read(context: Context): AutoEqDb {
        val input = BufferedInputStream(context.applicationContext.assets.open(AutoEqDb.ASSET))
        return input.use { raw ->
            raw.mark(2)
            val gzip = raw.read() == 0x1f && raw.read() == 0x8b
            raw.reset()
            val stream = if (gzip) GZIPInputStream(raw) else raw
            stream.bufferedReader(Charsets.UTF_8).useLines { AutoEqDb.parse(it) }
        }
    }
}
