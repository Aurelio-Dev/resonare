package dev.aurelio.resonare.audio

// Saturação harmônica: por banda do EQ paramétrico ("Saturação na curva") e o
// efeito Gravador de fita. Os dois só existem no modo captura.

/** Tipo de saturação de uma banda do EQ. A ordem é a do núcleo (SaturationKind). */
enum class SaturationKind(val label: String) {
    /** Harmônicos pares: calor e corpo. */
    TUBE("Válvula"),
    /** Ímpares e compressão suave: "cola" e arredonda os picos. */
    TAPE("Fita"),
}

/**
 * Ajustes gerais da saturação na curva (a quantidade e o tipo ficam em cada
 * [ParametricBand]). [enabled] é a chave da linha "Saturação na curva";
 * [dose] de 0 a 1,5 multiplica a quantidade de todas as bandas (0 desliga sem
 * perder o que foi ajustado); [mix] de 0 a 1. No avançado: [oversampling]
 * (2 ou 4), [character] de -1 (mais ímpares) a +1 (mais pares) e
 * [beforeGain] (a quantidade vale para o som antes do ganho da banda).
 * Só vale no EQ paramétrico. Fica salvo junto com o preset do EQ.
 */
data class EqSaturationSettings(
    val enabled: Boolean = true,
    val dose: Float = 1f,
    val mix: Float = 1f,
    val autoGain: Boolean = true,
    val oversampling: Int = 2,
    val character: Float = 0f,
    val beforeGain: Boolean = false,
) {
    companion object {
        const val MAX_DOSE = 1.5f
        val OVERSAMPLING = listOf(2, 4)
    }
}

/** Velocidade da fita. A ordem é a do núcleo (TapeSpeed). */
enum class TapeSpeed(val label: String, val cmPerSecond: Int, val bumpHz: Float, val bumpDb: Float, val trebleHz: Float) {
    SLOW("19 cm/s", 19, 40f, 2.0f, 11000f),
    MEDIUM("38 cm/s", 38, 55f, 1.6f, 16000f),
    FAST("76 cm/s", 76, 90f, 1.2f, 20000f),
}

/**
 * Gravador de fita: [drive] ("Saturação") de 0 a 1, [speed] e [mix] de 0 a 1.
 * No avançado: [bump] de 0 a 2 ("Grave encorpado", multiplica o inchaço do
 * grave da velocidade), [treble] de -1 a +1 (corte dos agudos uma oitava
 * abaixo/acima), [wow] ("Oscilação") e [hiss] ("Chiado") de 0 a 1 e
 * [autoGain] (volume automático).
 */
data class TapeSettings(
    val enabled: Boolean = false,
    val drive: Float = 0.4f,
    val speed: TapeSpeed = TapeSpeed.MEDIUM,
    val mix: Float = 1f,
    val bump: Float = 1f,
    val treble: Float = 0f,
    val wow: Float = 0f,
    val hiss: Float = 0f,
    val autoGain: Boolean = true,
) {
    fun withPreset(p: Preset) = p.value.copy(enabled = enabled)

    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    /** Inchaço do grave que vale (dB). */
    fun bumpDb(): Float = speed.bumpDb * bump

    /** Onde os agudos começam a cair (Hz). */
    fun trebleHz(): Float = (speed.trebleHz * Math.pow(2.0, treble.toDouble()).toFloat()).coerceAtMost(21600f)

    /**
     * A "cor" da fita como filtros (para o gráfico): inchaço do grave, vale
     * pequeno acima dele e agudo macio. Espelho de TapeMachine::designFilters
     * (a pré-ênfase e a de-ênfase se anulam).
     */
    fun colorBands(): List<EqBand> {
        val f = speed.bumpHz.toDouble()
        val db = bumpDb().toDouble()
        return listOf(
            EqBand(FilterType.PEAKING, f, db, 1.2),
            EqBand(FilterType.PEAKING, f * 2.2, -0.35 * db, 1.4),
            EqBand(FilterType.LOW_PASS, trebleHz().toDouble(), 0.0, 0.6),
        )
    }

    data class Preset(val label: String, val group: String, val about: String, val value: TapeSettings)

    companion object {
        const val MAX_BUMP = 2f

        private const val REEL = "Fita de rolo"
        private const val CASSETTE = "Cassete e lo-fi"

        val PRESETS = listOf(
            Preset("Fita 38 padrão", REEL, "A cor de fita de estúdio: grave firme e agudo macio", TapeSettings()),
            Preset("Master de estúdio", REEL, "Bem leve e aberta, só a cola da fita rápida",
                TapeSettings(drive = 0.2f, speed = TapeSpeed.FAST)),
            Preset("Grave gordo", REEL, "Fita lenta com o grave mais encorpado",
                TapeSettings(drive = 0.5f, speed = TapeSpeed.SLOW, bump = 1.8f)),
            Preset("Cola da mix", REEL, "Saturação baixa misturada: une a música sem mudar o caráter",
                TapeSettings(drive = 0.25f, mix = 0.6f)),
            Preset("Cassete", CASSETTE, "Fita de 19 cm/s com um pouco de oscilação e chiado",
                TapeSettings(drive = 0.45f, speed = TapeSpeed.SLOW, treble = -0.3f, wow = 0.25f, hiss = 0.25f)),
            Preset("Lo-fi", CASSETTE, "Bastante oscilação, chiado e agudo abafado",
                TapeSettings(drive = 0.55f, speed = TapeSpeed.SLOW, treble = -0.8f, wow = 0.7f, hiss = 0.5f)),
        )
    }
}
