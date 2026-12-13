package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.DialogueSettings
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GameModeSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LimiterSettings
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Tipo de conteúdo, no estilo do Dolby. [id] vai para o arquivo salvo (não mudar).
 */
enum class ContentMode(val id: String, val label: String, val hint: String, val short: String = label) {
    MUSIC("musica", "Música", "graves e agudos um pouco mais cheios"),
    VIDEO("video", "Filme e vídeo", "diálogo à frente e volume mais constante", "Filme"),
    GAME("jogo", "Jogo", "passos e detalhes em destaque"),
    VOICE("voz", "Voz e podcast", "voz limpa, sem ronco, volume constante", "Voz"),
    CUSTOM("personalizado", "Personalizado", "o seu som, do jeito que você deixar", "Pessoal"),
    ;

    companion object {
        /** Quem atualiza do app 0.10 cai aqui: o som que já estava tocando. */
        val DEFAULT = CUSTOM

        fun byId(id: String?): ContentMode? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Perfis por conteúdo. Cada perfil (Música, Filme e vídeo, Jogo, Voz e
 * podcast, Personalizado) é um som completo e separado. Eles convivem com os
 * perfis por saída assim: cada saída guarda um som para cada perfil
 * ("Música no fone Bluetooth" é diferente de "Música no alto-falante"). A
 * correção do fone (AutoEQ) é da saída: vale para todos os perfis dela.
 *
 * Um perfil que ainda não foi usado numa saída começa com o ajuste pronto
 * ([template]); depois o que o usuário mexer fica guardado nele.
 *
 * Funções puras; quem guarda os mapas é o ResonareState.
 */
/** Sons guardados de cada perfil (de uma saída, ou de todas quando os perfis por saída estão desligados). */
typealias ContentBook = Map<ContentMode, EqSettings>

object ContentProfiles {

    /**
     * Curvas de EQ dos ajustes prontos: (Hz, dB), ligadas em escala log. Suaves
     * de propósito (no máximo 3 dB para cima): é um ponto de partida.
     */
    private val CURVES: Map<ContentMode, List<Pair<Double, Float>>> = mapOf(
        ContentMode.MUSIC to listOf(
            31.0 to 2.5f, 62.0 to 2f, 125.0 to 1f, 250.0 to 0f, 1000.0 to 0f, 2000.0 to 0.5f,
            4000.0 to 1f, 8000.0 to 2f, 16000.0 to 2.5f,
        ),
        ContentMode.VIDEO to listOf(
            31.0 to -1f, 62.0 to 1f, 125.0 to 1f, 250.0 to -1f, 500.0 to 0f, 1000.0 to 0.5f,
            2000.0 to 2.5f, 4000.0 to 2f, 8000.0 to 0.5f, 16000.0 to 0f,
        ),
        ContentMode.GAME to listOf(
            31.0 to 1f, 62.0 to 1.5f, 125.0 to 0.5f, 250.0 to -1f, 500.0 to -1f, 1000.0 to 0f,
            2000.0 to 2f, 4000.0 to 3f, 8000.0 to 2f, 16000.0 to 1f,
        ),
        ContentMode.VOICE to listOf(
            31.0 to -8f, 62.0 to -5f, 125.0 to -2f, 250.0 to -1f, 500.0 to 0f, 1000.0 to 1f,
            2000.0 to 3f, 4000.0 to 3f, 8000.0 to 1f, 16000.0 to -1f,
        ),
    )

    /** Ganho da curva pronta de [mode] em [hz] (0 para o Personalizado). */
    fun curveAt(mode: ContentMode, hz: Double): Float {
        val pts = CURVES[mode] ?: return 0f
        if (hz <= pts.first().first) return pts.first().second
        if (hz >= pts.last().first) return pts.last().second
        val i = pts.indexOfFirst { it.first >= hz }
        val (f0, g0) = pts[i - 1]
        val (f1, g1) = pts[i]
        val t = (ln(hz) - ln(f0)) / (ln(f1) - ln(f0))
        return (g0 + (g1 - g0) * t).toFloat()
    }

    /**
     * O ajuste pronto de [mode]. De [base] ficam a chave geral, a correção do
     * fone, a otimização de alto-falante, o volume/balanço, o crossfeed (são
     * da saída, não do conteúdo), o EQ paramétrico guardado e a disposição
     * do EQ gráfico (se o usuário escolheu 31 bandas, continua 31).
     */
    fun template(mode: ContentMode, base: EqSettings = EqSettings()): EqSettings {
        val layout = if (base.eqMode == EqMode.GRAPHIC) base.graphic.layout else GraphicLayout.DEFAULT
        val gains = layout.bands.map { (curveAt(mode, it.frequencyHz) * 2).roundToInt() / 2f }
        val sound = when (mode) {
            ContentMode.MUSIC -> EqSettings(
                preampDb = -2f,
                bass = BassSettings(enabled = true, gainDb = 3f, frequencyHz = 70f, dynamic = true),
            )
            ContentMode.VIDEO -> EqSettings(
                preampDb = -2f,
                leveler = LevelerSettings(enabled = true, targetDb = -18f, maxGainDb = 9f, speedDbPerS = LevelerSettings.NORMAL),
                compressor = CompressorSettings(enabled = true).withPreset(CompressorSettings.PRESETS[0]),
                dialogue = DialogueSettings(enabled = true).withPreset(DialogueSettings.PRESETS[1]),
            )
            // O modo jogo já sobe os sons baixos: sem o compressor junto.
            ContentMode.GAME -> EqSettings(
                preampDb = -2f,
                gameMode = GameModeSettings(enabled = true),
            )
            ContentMode.VOICE -> EqSettings(
                preampDb = -1f,
                leveler = LevelerSettings(enabled = true, targetDb = -16f, maxGainDb = 12f, speedDbPerS = LevelerSettings.NORMAL),
                compressor = CompressorSettings(enabled = true).withPreset(CompressorSettings.PRESETS[0]),
                dialogue = DialogueSettings(enabled = true).withPreset(DialogueSettings.PRESETS[0]),
            )
            ContentMode.CUSTOM -> EqSettings()
        }
        return sound.copy(
            enabled = base.enabled,
            eqMode = EqMode.GRAPHIC,
            graphic = GraphicEq(layout, gains),
            parametric = base.parametric,
            crossfeed = base.crossfeed,
            speaker = base.speaker,
            output = base.output,
            limiter = LimiterSettings(),
            correction = base.correction,
        )
    }

    /** O que o livro guarda: sem a chave geral. */
    fun normalize(s: EqSettings) = s.copy(enabled = true)

    /**
     * Guarda [settings] em [mode]. A correção do fone vale para todos os
     * perfis do mesmo livro (é da saída). Sem mudança: devolve o mesmo mapa.
     */
    fun store(book: ContentBook, mode: ContentMode, settings: EqSettings): ContentBook {
        val s = normalize(settings)
        if (book[mode] == s && book.values.all { it.correction == s.correction }) return book
        return book.mapValues { (_, v) -> v.copy(correction = s.correction) } + (mode to s)
    }

    /** Som de [mode] no livro, ou o ajuste pronto (com a correção e as partes da saída de [current]). */
    fun soundFor(book: ContentBook, mode: ContentMode, current: EqSettings): EqSettings {
        val saved = book[mode] ?: template(mode, current)
        return saved.copy(enabled = current.enabled, correction = current.correction)
    }

    data class Switch(val book: ContentBook, val apply: EqSettings?)

    /**
     * Troca de perfil: guarda [current] em [from] e devolve o som de [to]
     * (null: já é o mesmo som). O livro já sai com [to] guardado.
     */
    fun switchMode(book: ContentBook, from: ContentMode, to: ContentMode, current: EqSettings): Switch {
        val stored = store(book, from, current)
        if (from == to) return Switch(stored, null)
        val target = soundFor(stored, to, current)
        val out = store(stored, to, target)
        return Switch(out, if (Presets.sameSound(target, current)) null else target)
    }

    /** Volta [mode] ao ajuste pronto (mantendo o que é da saída). */
    fun reset(mode: ContentMode, current: EqSettings): EqSettings = template(mode, current)
}
