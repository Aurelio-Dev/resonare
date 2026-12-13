package dev.aurelio.resonare.audio

/**
 * Ajustes do app: EQ gráfico de 5 bandas, pré-amplificação, reforço de graves,
 * crossfeed, nivelador de volume, compressor multibanda e limitador final. A
 * mesma configuração alimenta o modo sessão (DynamicsProcessing) e o modo
 * captura (núcleo C++). Crossfeed e nivelador só existem no modo captura.
 */
data class EqSettings(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val gainsDb: List<Float> = List(BANDS.size) { 0f },
    val bass: BassSettings = BassSettings(),
    val crossfeed: CrossfeedSettings = CrossfeedSettings(),
    val leveler: LevelerSettings = LevelerSettings(),
    val compressor: CompressorSettings = CompressorSettings(),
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

/**
 * Crossfeed para fone: mistura em cada ouvido um pouco do outro canal, sem
 * agudos, como acontece ouvindo caixas de som. Deixa o estéreo exagerado
 * (instrumento só de um lado) menos cansativo. [feedDb] é a separação: menos
 * dB = mais mistura. Só no modo captura.
 */
data class CrossfeedSettings(
    val enabled: Boolean = false,
    val cutoffHz: Float = 700f,
    val feedDb: Float = 4.5f,
) {
    data class Preset(val label: String, val cutoffHz: Float, val feedDb: Float)

    companion object {
        const val MIN_CUTOFF_HZ = 300f
        const val MAX_CUTOFF_HZ = 1000f
        const val MIN_FEED_DB = 1f
        const val MAX_FEED_DB = 15f
        val PRESETS = listOf(
            Preset("Padrão", 700f, 4.5f),
            Preset("Chu Moy", 700f, 6f),
            Preset("Jan Meier", 650f, 9.5f),
        )
    }
}

/**
 * Nivelador de volume: leva o volume médio devagar até [targetDb] (aprox.
 * LUFS). Música baixa sobe até [maxGainDb]; música alta desce até 12 dB.
 * [speedDbPerS] é a velocidade de subida (a descida é 4x mais rápida). Só no
 * modo captura.
 */
data class LevelerSettings(
    val enabled: Boolean = false,
    val targetDb: Float = -16f,
    val maxGainDb: Float = 12f,
    val speedDbPerS: Float = 3f,
) {
    companion object {
        const val MIN_TARGET_DB = -30f
        const val MAX_TARGET_DB = -6f
        const val MAX_GAIN_DB = 18f
        const val SLOW = 1f
        const val NORMAL = 3f
        const val FAST = 8f
    }
}

/** Uma banda do compressor: [thresholdDb] limiar, [ratio] razão, [gainDb] ganho de compensação. */
data class CompressorBandSettings(
    val thresholdDb: Float = -24f,
    val ratio: Float = 2f,
    val gainDb: Float = 0f,
)

/**
 * Compressor multibanda de 3 bandas (graves, médios e agudos), separadas em
 * [lowCrossoverHz] e [highCrossoverHz]. Cada banda é comprimida sozinha: um
 * grave forte não abaixa a voz, por exemplo. Funciona nos dois modos (no modo
 * sessão usa o compressor multibanda do próprio Android, quando o aparelho
 * aceita: o Galaxy S25 não aceita).
 */
data class CompressorSettings(
    val enabled: Boolean = false,
    val lowCrossoverHz: Float = 200f,
    val highCrossoverHz: Float = 3000f,
    val attackMs: Float = 10f,
    val releaseMs: Float = 150f,
    val bands: List<CompressorBandSettings> = PRESETS[1].bands,
) {
    fun withBand(index: Int, band: CompressorBandSettings) =
        copy(bands = bands.toMutableList().also { it[index] = band })

    /** Aplica um preset mantendo o liga/desliga. */
    fun withPreset(preset: Preset) = copy(
        lowCrossoverHz = preset.lowCrossoverHz,
        highCrossoverHz = preset.highCrossoverHz,
        attackMs = preset.attackMs,
        releaseMs = preset.releaseMs,
        bands = preset.bands,
    )

    data class Preset(
        val label: String,
        val bands: List<CompressorBandSettings>,
        val lowCrossoverHz: Float = 200f,
        val highCrossoverHz: Float = 3000f,
        val attackMs: Float = 10f,
        val releaseMs: Float = 150f,
    )

    companion object {
        val BAND_LABELS = listOf("Graves", "Médios", "Agudos")
        const val MIN_THRESHOLD_DB = -60f
        const val MAX_RATIO = 20f
        const val MIN_GAIN_DB = -12f
        const val MAX_GAIN_DB = 18f
        const val MIN_LOW_CROSSOVER_HZ = 60f
        const val MAX_LOW_CROSSOVER_HZ = 800f
        const val MIN_HIGH_CROSSOVER_HZ = 1000f
        const val MAX_HIGH_CROSSOVER_HZ = 8000f
        const val MIN_ATTACK_MS = 1f
        const val MAX_ATTACK_MS = 100f
        const val MIN_RELEASE_MS = 20f
        const val MAX_RELEASE_MS = 1000f

        val PRESETS = listOf(
            Preset(
                "Suave",
                List(3) { CompressorBandSettings(thresholdDb = -18f, ratio = 2f, gainDb = 2f) },
                attackMs = 20f, releaseMs = 250f,
            ),
            Preset(
                "Médio",
                List(3) { CompressorBandSettings(thresholdDb = -24f, ratio = 3f, gainDb = 5f) },
            ),
            Preset(
                // Alto-falante do celular: segura os graves (que ele não aguenta)
                // e sobe médios e agudos, onde ele toca bem.
                "Alto-falante",
                listOf(
                    CompressorBandSettings(thresholdDb = -30f, ratio = 4f, gainDb = 2f),
                    CompressorBandSettings(thresholdDb = -30f, ratio = 4f, gainDb = 8f),
                    CompressorBandSettings(thresholdDb = -26f, ratio = 3f, gainDb = 5f),
                ),
                lowCrossoverHz = 250f, attackMs = 5f, releaseMs = 120f,
            ),
        )
    }
}
