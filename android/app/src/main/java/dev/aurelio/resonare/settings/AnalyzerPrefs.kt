package dev.aurelio.resonare.settings

import org.json.JSONObject

/** O que o analisador desenha: o som que chega dos apps, o que sai do Resonare, ou os dois. */
enum class AnalyzerShow(val id: String, val label: String) {
    BEFORE("before", "Antes"),
    AFTER("after", "Depois"),
    BOTH("both", "Os dois");

    val before: Boolean get() = this != AFTER
    val after: Boolean get() = this != BEFORE

    companion object {
        fun byId(id: String?): AnalyzerShow? = entries.firstOrNull { it.id == id }
    }
}

/** Quão rápido o desenho desce quando o som diminui (sobe sempre na hora). */
enum class AnalyzerSpeed(val id: String, val label: String, val releaseDbPerS: Float) {
    FAST("fast", "Rápida", 48f),
    MEDIUM("medium", "Média", 20f),
    SLOW("slow", "Lenta", 8f);

    companion object {
        fun byId(id: String?): AnalyzerSpeed? = entries.firstOrNull { it.id == id }
    }
}

/** Visualização da tela cheia do analisador. */
enum class AnalyzerView(val id: String, val label: String) {
    SPECTRUM("spectrum", "Espectro"),
    WATERFALL("waterfall", "Cascata 3D"),
    SPECTROGRAM("spectrogram", "Espectrograma");

    companion object {
        fun byId(id: String?): AnalyzerView? = entries.firstOrNull { it.id == id }
    }
}

/** Preferências do analisador de espectro (só de tela: não mudam o som). */
data class AnalyzerPrefs(
    /** Espectro atrás da curva na aba EQ. */
    val onEq: Boolean = true,
    val show: AnalyzerShow = AnalyzerShow.BOTH,
    val speed: AnalyzerSpeed = AnalyzerSpeed.MEDIUM,
    val peaks: Boolean = true,
    /** Curva do EQ por cima do espectro na tela cheia. */
    val eqCurve: Boolean = true,
    val view: AnalyzerView = AnalyzerView.SPECTRUM,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("onEq", onEq)
        put("show", show.id)
        put("speed", speed.id)
        put("peaks", peaks)
        put("eqCurve", eqCurve)
        put("view", view.id)
    }

    companion object {
        fun fromJson(o: JSONObject?): AnalyzerPrefs {
            val d = AnalyzerPrefs()
            o ?: return d
            return AnalyzerPrefs(
                onEq = o.optBoolean("onEq", d.onEq),
                show = AnalyzerShow.byId(o.optString("show")) ?: d.show,
                speed = AnalyzerSpeed.byId(o.optString("speed")) ?: d.speed,
                peaks = o.optBoolean("peaks", d.peaks),
                eqCurve = o.optBoolean("eqCurve", d.eqCurve),
                view = AnalyzerView.byId(o.optString("view")) ?: d.view,
            )
        }
    }
}
