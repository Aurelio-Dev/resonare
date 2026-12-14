package dev.aurelio.resonare.settings

import org.json.JSONArray
import org.json.JSONObject

/** Quais apps o modo captura processa. */
enum class CaptureAppsMode(val id: String, val label: String) {
    /** Todo app que deixa capturar (como sempre foi). */
    ALL("all", "Todos"),

    /** Só os marcados. */
    ONLY("only", "Só estes"),

    /** Todos, menos os marcados. */
    EXCEPT("except", "Menos estes");

    companion object {
        fun byId(id: String?): CaptureAppsMode? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Escolha dos apps da captura. [packages] guarda as marcas dos dois modos com
 * lista (Só estes / Menos estes), para trocar de modo sem perder as marcas.
 */
data class CaptureApps(
    val mode: CaptureAppsMode = CaptureAppsMode.ALL,
    val only: Set<String> = emptySet(),
    val except: Set<String> = emptySet(),
) {
    /** Marcas do modo atual (vazio em Todos). */
    val marked: Set<String>
        get() = when (mode) {
            CaptureAppsMode.ALL -> emptySet()
            CaptureAppsMode.ONLY -> only
            CaptureAppsMode.EXCEPT -> except
        }

    /** Este app passa pelo Resonare? */
    fun processes(pkg: String): Boolean = when (mode) {
        CaptureAppsMode.ALL -> true
        CaptureAppsMode.ONLY -> pkg in only
        CaptureAppsMode.EXCEPT -> pkg !in except
    }

    /** Marca/desmarca um app no modo atual (em Todos não faz nada). */
    fun toggle(pkg: String): CaptureApps = when (mode) {
        CaptureAppsMode.ALL -> this
        CaptureAppsMode.ONLY -> copy(only = if (pkg in only) only - pkg else only + pkg)
        CaptureAppsMode.EXCEPT -> copy(except = if (pkg in except) except - pkg else except + pkg)
    }

    /** Resumo curto ("Todos", "Só 2 apps", "Menos YouTube"...), com o nome do app vindo de [label]. */
    fun summary(label: (String) -> String): String {
        val list = marked.map(label).sortedBy { it.lowercase() }
        return when (mode) {
            CaptureAppsMode.ALL -> "Todos"
            CaptureAppsMode.ONLY -> when (list.size) {
                0 -> "Nenhum app"
                1 -> "Só ${list[0]}"
                else -> "Só ${list.size} apps"
            }
            CaptureAppsMode.EXCEPT -> when (list.size) {
                0 -> "Todos"
                1 -> "Menos ${list[0]}"
                else -> "Menos ${list.size} apps"
            }
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("mode", mode.id)
        put("only", JSONArray(only.sorted()))
        put("except", JSONArray(except.sorted()))
    }

    companion object {
        fun fromJson(o: JSONObject?): CaptureApps {
            if (o == null) return CaptureApps()
            fun set(key: String): Set<String> {
                val a = o.optJSONArray(key) ?: return emptySet()
                return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
            }
            return CaptureApps(
                mode = CaptureAppsMode.byId(o.optString("mode")) ?: CaptureAppsMode.ALL,
                only = set("only"),
                except = set("except"),
            )
        }
    }
}
