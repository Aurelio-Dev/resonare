package dev.aurelio.resonare.settings

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
                val db = runCatching {
                    context.applicationContext.assets.open(AutoEqDb.ASSET).use { raw ->
                        GZIPInputStream(raw).bufferedReader(Charsets.UTF_8).useLines { AutoEqDb.parse(it) }
                    }
                }.onFailure { Log.w("Resonare", "Banco do AutoEQ não abriu", it) }.getOrDefault(AutoEqDb(emptyList()))
                Log.i("Resonare", "AutoEQ: ${db.entries.size} fones (${db.date})")
                db
            }.also { cached = it }
        }
    }
}
