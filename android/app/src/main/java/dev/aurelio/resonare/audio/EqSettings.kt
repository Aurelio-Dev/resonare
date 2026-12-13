package dev.aurelio.resonare.audio

/**
 * Ajustes do app: EQ gráfico de 5 bandas, pré-amplificação, reforço de graves
 * e limitador final. A mesma configuração alimenta o modo sessão
 * (DynamicsProcessing) e o modo captura (núcleo C++).
 */
data class EqSettings(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val gainsDb: List<Float> = List(BANDS.size) { 0f },
    val bass: BassSettings = BassSettings(),
    val limiter: LimiterSettings = LimiterSettings(),
) {
    fun bands(): List<EqBand> = BANDS.mapIndexed { i, def ->
        EqBand(def.type, def.frequencyHz, gainsDb.getOrElse(i) { 0f }.toDouble(), def.q)
    }

    fun withGain(index: Int, db: Float) = copy(gainsDb = gainsDb.toMutableList().also { it[index] = db })

    data class BandDef(val label: String, val type: FilterType, val frequencyHz: Double, val q: Double)

    companion object {
        val BANDS = listOf(
            BandDef("60 Hz", FilterType.LOW_SHELF, 60.0, 0.7071),
            BandDef("230 Hz", FilterType.PEAKING, 230.0, 1.0),
            BandDef("910 Hz", FilterType.PEAKING, 910.0, 1.0),
            BandDef("3,6 kHz", FilterType.PEAKING, 3600.0, 1.0),
            BandDef("14 kHz", FilterType.HIGH_SHELF, 14000.0, 0.7071),
        )
        const val MAX_GAIN_DB = 12f
    }
}

/**
 * Reforço de graves: soma os graves abaixo de [frequencyHz] com [gainDb].
 * [dynamic] reduz o reforço quando o grave já vem forte (evita distorção,
 * principalmente no alto-falante do celular). No modo sessão o modo dinâmico
 * não existe (o DynamicsProcessing não tem como fazer igual).
 */
data class BassSettings(
    val enabled: Boolean = false,
    val gainDb: Float = 6f,
    val frequencyHz: Float = 80f,
    val dynamic: Boolean = true,
) {
    companion object {
        const val MAX_GAIN_DB = 18f
        const val MIN_FREQ_HZ = 30f
        const val MAX_FREQ_HZ = 250f
        /** Fone: o grave de verdade (subgrave) existe, dá para reforçar embaixo. */
        const val HEADPHONE_FREQ_HZ = 60f
        /** Alto-falante do celular: quase não toca abaixo de ~150 Hz. */
        const val SPEAKER_FREQ_HZ = 160f
    }
}

/**
 * Limitador final: nenhuma amostra passa de [ceilingDb]. [driveDb] empurra o
 * som contra o teto (maximizador: mais alto sem distorcer).
 */
data class LimiterSettings(
    val enabled: Boolean = true,
    val driveDb: Float = 0f,
    val ceilingDb: Float = -1f,
    val releaseMs: Float = 60f,
) {
    companion object {
        const val MAX_DRIVE_DB = 12f
        const val MIN_CEILING_DB = -12f
        const val MIN_RELEASE_MS = 10f
        const val MAX_RELEASE_MS = 500f
    }
}
