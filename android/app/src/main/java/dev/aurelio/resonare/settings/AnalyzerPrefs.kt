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

/**
 * Visualização da tela cheia do analisador. As três primeiras são do grupo
 * "Medir" (para ajustar); as de [visual] = true, do grupo "Visualizar" (para
 * ver a música).
 */
enum class AnalyzerView(val id: String, val label: String, val visual: Boolean = false) {
    SPECTRUM("spectrum", "Espectro"),
    WATERFALL("waterfall", "Cascata 3D"),
    SPECTROGRAM("spectrogram", "Espectrograma"),
    WAVE("wave", "Onda", true),
    BARS("bars", "Barras", true),
    BARS_3D("bars3d", "3D", true),
    VU("vu", "Ponteiros", true);

    companion object {
        fun byId(id: String?): AnalyzerView? = entries.firstOrNull { it.id == id }
        val measure: List<AnalyzerView> get() = entries.filter { !it.visual }
        val visuals: List<AnalyzerView> get() = entries.filter { it.visual }
    }
}

/** Como a onda desenha os dois lados. */
enum class WaveLines(val id: String, val label: String) {
    SEPARATE("separate", "Separadas"),
    TOGETHER("together", "Juntas"),
    XY("xy", "Estéreo X-Y");

    companion object {
        fun byId(id: String?): WaveLines? = entries.firstOrNull { it.id == id }
    }
}

/** Desenho das barras. */
enum class BarStyle(val id: String, val label: String) {
    BARS("bars", "Barras"),
    BLOCKS("blocks", "Blocos"),
    LINE("line", "Linha");

    companion object {
        fun byId(id: String?): BarStyle? = entries.firstOrNull { it.id == id }
    }
}

/** Câmera do visualizador 3D. */
enum class Camera3d(val id: String, val label: String) {
    FRONT("front", "De frente"),
    TOP("top", "De cima"),
    ORBIT("orbit", "Girando");

    companion object {
        fun byId(id: String?): Camera3d? = entries.firstOrNull { it.id == id }
    }
}

/** O que a tela dos ponteiros mostra. */
enum class VuShow(val id: String, val label: String) {
    NEEDLES("needles", "Ponteiros"),
    BARS("bars", "Barras"),
    BOTH("both", "Os dois");

    val needles: Boolean get() = this != BARS
    val bars: Boolean get() = this != NEEDLES

    companion object {
        fun byId(id: String?): VuShow? = entries.firstOrNull { it.id == id }
    }
}

/** Escala dos ponteiros: VU (0 VU = -18 dBFS, de -20 a +3) ou dBFS (-60 a 0). */
enum class VuScale(val id: String, val label: String) {
    VU("vu", "VU (−20 a +3)"),
    DB("db", "dB (−60 a 0)");

    companion object {
        fun byId(id: String?): VuScale? = entries.firstOrNull { it.id == id }
    }
}

/** Preferências dos estilos do grupo "Visualizar" (só de tela). */
data class VisualPrefs(
    /** Som desenhado: o que sai do Resonare (true) ou o que chega dos apps. */
    val after: Boolean = true,
    val waveLines: WaveLines = WaveLines.SEPARATE,
    /** Tempo de som na tela da onda (ms). */
    val waveMs: Int = 40,
    val barCount: Int = 48,
    val barStyle: BarStyle = BarStyle.BARS,
    val barPeaks: Boolean = true,
    val camera: Camera3d = Camera3d.ORBIT,
    /** Segundos de música do 3D (da frente até o fundo). */
    val depthSeconds: Float = 2f,
    val vuShow: VuShow = VuShow.BOTH,
    val vuScale: VuScale = VuScale.VU,
    val vuHold: Boolean = true,
    /** Não deixa a tela apagar com o analisador aberto. */
    val keepScreenOn: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("after", after)
        put("waveLines", waveLines.id)
        put("waveMs", waveMs)
        put("barCount", barCount)
        put("barStyle", barStyle.id)
        put("barPeaks", barPeaks)
        put("camera", camera.id)
        put("depth", depthSeconds.toDouble())
        put("vuShow", vuShow.id)
        put("vuScale", vuScale.id)
        put("vuHold", vuHold)
        put("keepScreenOn", keepScreenOn)
    }

    companion object {
        const val MIN_WAVE_MS = 10
        const val MAX_WAVE_MS = 100
        val BAR_COUNTS = listOf(24, 48, 96)
        const val MIN_DEPTH_S = 1f
        const val MAX_DEPTH_S = 4f

        fun fromJson(o: JSONObject?): VisualPrefs {
            val d = VisualPrefs()
            o ?: return d
            return VisualPrefs(
                after = o.optBoolean("after", d.after),
                waveLines = WaveLines.byId(o.optString("waveLines")) ?: d.waveLines,
                waveMs = o.optInt("waveMs", d.waveMs).coerceIn(MIN_WAVE_MS, MAX_WAVE_MS),
                barCount = o.optInt("barCount", d.barCount).takeIf { it in BAR_COUNTS } ?: d.barCount,
                barStyle = BarStyle.byId(o.optString("barStyle")) ?: d.barStyle,
                barPeaks = o.optBoolean("barPeaks", d.barPeaks),
                camera = Camera3d.byId(o.optString("camera")) ?: d.camera,
                depthSeconds = o.optDouble("depth", d.depthSeconds.toDouble()).toFloat()
                    .takeIf { !it.isNaN() }?.coerceIn(MIN_DEPTH_S, MAX_DEPTH_S) ?: d.depthSeconds,
                vuShow = VuShow.byId(o.optString("vuShow")) ?: d.vuShow,
                vuScale = VuScale.byId(o.optString("vuScale")) ?: d.vuScale,
                vuHold = o.optBoolean("vuHold", d.vuHold),
                keepScreenOn = o.optBoolean("keepScreenOn", d.keepScreenOn),
            )
        }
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
    /** Último estilo usado em cada grupo (para voltar nele ao trocar de grupo). */
    val lastMeasure: AnalyzerView = AnalyzerView.SPECTRUM,
    val lastVisual: AnalyzerView = AnalyzerView.WAVE,
    val visual: VisualPrefs = VisualPrefs(),
) {
    /** Troca o estilo, lembrando o último de cada grupo. */
    fun withView(v: AnalyzerView): AnalyzerPrefs =
        if (v.visual) copy(view = v, lastVisual = v) else copy(view = v, lastMeasure = v)

    /** Vai para o grupo "Visualizar" (true) ou "Medir", no último estilo usado nele. */
    fun withGroup(visual: Boolean): AnalyzerPrefs =
        if (visual == view.visual) this else withView(if (visual) lastVisual else lastMeasure)

    fun toJson(): JSONObject = JSONObject().apply {
        put("onEq", onEq)
        put("show", show.id)
        put("speed", speed.id)
        put("peaks", peaks)
        put("eqCurve", eqCurve)
        put("view", view.id)
        put("lastMeasure", lastMeasure.id)
        put("lastVisual", lastVisual.id)
        put("visual", visual.toJson())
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
                lastMeasure = AnalyzerView.byId(o.optString("lastMeasure"))?.takeIf { !it.visual } ?: d.lastMeasure,
                lastVisual = AnalyzerView.byId(o.optString("lastVisual"))?.takeIf { it.visual } ?: d.lastVisual,
                visual = VisualPrefs.fromJson(o.optJSONObject("visual")),
            )
        }
    }
}
