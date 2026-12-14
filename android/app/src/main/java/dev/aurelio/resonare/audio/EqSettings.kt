package dev.aurelio.resonare.audio

/**
 * Ajustes do app: equalizador (gráfico ou paramétrico), EQ dinâmico,
 * pré-amplificação, reforço de graves, grave psicoacústico, clarity, extensão
 * de espectro, simulador de válvula, realce de diálogo, modo jogo, imagem
 * estéreo, EQ espacial, crossfeed, volume uniforme (nivelador), compressor
 * FET, compressor multibanda, otimização de alto-falante, volume/balanço,
 * convolver, surround virtual, reverberação e limitador final. A mesma
 * configuração alimenta o modo sessão (DynamicsProcessing) e o modo captura
 * (núcleo C++). EQ dinâmico, grave psicoacústico, imagem estéreo, EQ espacial, convolver,
 * surround, crossfeed, volume uniforme, os quatro do pacote Viper (válvula,
 * extensão de espectro, compressor FET e reverb), a saturação na curva do
 * EQ, o gravador de fita, o brilho do clarity e o grave
 * virtual/proteção do alto-falante só existem no modo captura; realce de
 * diálogo e modo jogo têm no modo sessão só a parte que é EQ fixo.
 *
 * O EQ gráfico e o paramétrico ficam guardados os dois; [eqMode] diz qual
 * está valendo. Trocar de modo não perde o que foi ajustado no outro.
 */
data class EqSettings(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val eqMode: EqMode = EqMode.GRAPHIC,
    val graphic: GraphicEq = GraphicEq(),
    val parametric: ParametricEq = ParametricEq(),
    /** Saturação na curva (ajustes gerais; quanto e o tipo ficam em cada banda do paramétrico). */
    val eqSaturation: EqSaturationSettings = EqSaturationSettings(),
    val dynamicEq: DynamicEqSettings = DynamicEqSettings(),
    val bass: BassSettings = BassSettings(),
    val psychoBass: PsychoBassSettings = PsychoBassSettings(),
    val clarity: ClaritySettings = ClaritySettings(),
    val spectrumExtension: SpectrumExtensionSettings = SpectrumExtensionSettings(),
    val tube: TubeSettings = TubeSettings(),
    val tape: TapeSettings = TapeSettings(),
    val dialogue: DialogueSettings = DialogueSettings(),
    val gameMode: GameModeSettings = GameModeSettings(),
    val stereoImage: StereoImageSettings = StereoImageSettings(),
    val spatialEq: SpatialEqSettings = SpatialEqSettings(),
    val convolver: ConvolverSettings = ConvolverSettings(),
    val surround: SurroundSettings = SurroundSettings(),
    val reverb: ReverbSettings = ReverbSettings(),
    val crossfeed: CrossfeedSettings = CrossfeedSettings(),
    val leveler: LevelerSettings = LevelerSettings(),
    val fetCompressor: FetCompressorSettings = FetCompressorSettings(),
    val compressor: CompressorSettings = CompressorSettings(),
    val speaker: SpeakerSettings = SpeakerSettings(),
    val output: OutputSettings = OutputSettings(),
    val limiter: LimiterSettings = LimiterSettings(),
    /** Correção do fone (AutoEQ ou arquivo do Equalizer APO). null = sem correção. */
    val correction: HeadphoneCorrection? = null,
    /** Perfil por teste auditivo (uma curva por ouvido). null = sem perfil. */
    val hearing: HearingProfile? = null,
) {
    /**
     * Filtros na ordem em que vão para o núcleo: primeiro a correção do fone
     * (se ligada), depois o perfil auditivo (filtros marcados por ouvido) e
     * por fim o EQ que está valendo.
     */
    fun bands(): List<EqBand> = correctionBands() + hearingBands() + userBands()

    /** Filtros que agem no canal [channel] (0 = esquerda, 1 = direita). */
    fun bandsForChannel(channel: Int): List<EqBand> =
        bands().filter { it.channelMask == 0 || (it.channelMask shr channel) and 1 == 1 }

    /** Tem filtro só de um lado (o perfil auditivo): o modo sessão manda um EQ por canal. */
    fun hasPerChannelBands(): Boolean = hearingBands().isNotEmpty()

    fun hearingBands(): List<EqBand> = hearing?.bands().orEmpty()

    /**
     * Copia de [from] o que é da saída e não do gosto: a correção do fone e o
     * perfil auditivo (os dois são medidos com o fone que está tocando).
     */
    fun withDeviceParts(from: EqSettings): EqSettings = copy(correction = from.correction, hearing = from.hearing)

    /** Sem o que é da saída (para presets). */
    fun withoutDeviceParts(): EqSettings = copy(correction = null, hearing = null)

    /** Mesma correção do fone e mesmo perfil auditivo. */
    fun sameDeviceParts(other: EqSettings): Boolean = correction == other.correction && hearing == other.hearing

    /** Só o EQ do usuário (gráfico ou paramétrico), sem a correção do fone. */
    fun userBands(): List<EqBand> = when (eqMode) {
        EqMode.GRAPHIC -> graphic.bands()
        EqMode.PARAMETRIC -> parametric.bands()
    }

    fun correctionBands(): List<EqBand> = correction?.takeIf { it.enabled }?.bands().orEmpty()

    /**
     * Bandas com saturação que valem agora: só no paramétrico, com a chave da
     * "Saturação na curva" ligada, banda ligada e quantidade acima de zero.
     */
    fun saturatedBands(): List<ParametricBand> =
        if (eqMode != EqMode.PARAMETRIC || !eqSaturation.enabled) emptyList()
        else parametric.bands.filter { it.enabled && it.saturation > 0f }

    /** Pré-amplificação total: a do usuário mais a da correção do fone e a do perfil auditivo (se ligados). */
    fun totalPreampDb(): Float =
        preampDb + (correction?.takeIf { it.enabled }?.preampDb ?: 0f) + (hearing?.preampDb() ?: 0f)

    /**
     * Os ajustes que valem na saída atual: com "só no alto-falante" ligado, a
     * otimização de alto-falante fica desligada em fone, Bluetooth etc.; com
     * "só em fones", o surround virtual fica desligado no alto-falante do
     * celular; o perfil auditivo nunca vale no alto-falante.
     * [outputIsSpeaker] null = saída ainda desconhecida (vale o que está salvo).
     */
    fun forOutput(outputIsSpeaker: Boolean?): EqSettings {
        var e = this
        if (speaker.enabled && speaker.onlySpeaker && outputIsSpeaker == false) {
            e = e.copy(speaker = speaker.copy(enabled = false))
        }
        if (surround.enabled && surround.onlyHeadphones && outputIsSpeaker == true) {
            e = e.copy(surround = surround.copy(enabled = false))
        }
        // O perfil auditivo é medido com fone (um ouvido de cada vez): no
        // alto-falante do celular ele não vale.
        if (hearing?.enabled == true && outputIsSpeaker == true) {
            e = e.copy(hearing = hearing.copy(enabled = false))
        }
        return e
    }

    data class BandDef(val label: String, val type: FilterType, val frequencyHz: Double, val q: Double)

    companion object {
        /** Limite do ganho de cada banda do EQ gráfico. */
        const val MAX_GAIN_DB = 12f
    }
}

enum class EqMode { GRAPHIC, PARAMETRIC }

/**
 * Uma disposição de bandas do EQ gráfico. [id] é o que vai para o arquivo
 * salvo (não mudar). As de 10, 15, 25 e 31 bandas usam as mesmas frequências
 * do EQ do ViPER4Android; a de 5 é a do Resonare até a versão 0.7.
 */
data class GraphicLayout(val id: String, val label: String, val bands: List<EqSettings.BandDef>) {
    val size: Int get() = bands.size

    companion object {
        private fun peaks(q: Double, vararg hz: Double) = hz.map { EqSettings.BandDef(hzLabel(it), FilterType.PEAKING, it, q) }

        // Q das bandas: mais largo que a distância entre elas (o "1/3 de oitava"
        // daria Q 4,3). Assim as bandas vizinhas se somam numa curva lisa, sem
        // ondulação entre os controles, e os presets do Viper (em que a curva
        // passa exatamente pelos pontos) ficam a menos de 1 dB do original.
        // Para cortes estreitos existe o EQ paramétrico.
        private const val Q_10 = 1.0
        private const val Q_DENSE = 1.41

        val CLASSIC_5 = GraphicLayout(
            "5", "5 (clássico)",
            listOf(
                EqSettings.BandDef("60 Hz", FilterType.LOW_SHELF, 60.0, 0.7071),
                EqSettings.BandDef("230 Hz", FilterType.PEAKING, 230.0, 1.0),
                EqSettings.BandDef("910 Hz", FilterType.PEAKING, 910.0, 1.0),
                EqSettings.BandDef("3,6 kHz", FilterType.PEAKING, 3600.0, 1.0),
                EqSettings.BandDef("14 kHz", FilterType.HIGH_SHELF, 14000.0, 0.7071),
            ),
        )
        val BANDS_10 = GraphicLayout(
            "10", "10",
            peaks(Q_10, 31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0),
        )
        val BANDS_15 = GraphicLayout(
            "15", "15",
            peaks(
                Q_DENSE, 25.0, 40.0, 63.0, 100.0, 160.0, 250.0, 400.0, 630.0, 1000.0, 1600.0, 2500.0,
                4000.0, 6300.0, 10000.0, 16000.0,
            ),
        )
        // Espaçamento irregular (é o do Viper).
        val BANDS_25 = GraphicLayout(
            "25", "25",
            peaks(
                Q_DENSE, 20.0, 31.0, 40.0, 50.0, 80.0, 100.0, 125.0, 160.0, 250.0, 315.0, 400.0, 500.0, 800.0,
                1000.0, 1250.0, 1600.0, 2500.0, 3150.0, 4000.0, 5000.0, 8000.0, 10000.0, 12500.0, 16000.0, 20000.0,
            ),
        )
        val BANDS_31 = GraphicLayout(
            "31", "31",
            peaks(
                Q_DENSE, 20.0, 25.0, 31.0, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0,
                400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0,
                8000.0, 10000.0, 12500.0, 16000.0, 20000.0,
            ),
        )

        val ALL = listOf(CLASSIC_5, BANDS_10, BANDS_15, BANDS_25, BANDS_31)
        val DEFAULT = BANDS_10

        fun byId(id: String?): GraphicLayout? = ALL.firstOrNull { it.id == id }

        /** A disposição com exatamente [count] bandas, se existir. */
        fun bySize(count: Int): GraphicLayout? = ALL.firstOrNull { it.size == count }

        fun hzLabel(hz: Double): String = when {
            hz >= 1000 -> {
                val k = hz / 1000
                val txt = when {
                    k == Math.floor(k) -> k.toInt().toString()
                    k * 10 == Math.floor(k * 10) -> String.format(java.util.Locale.ROOT, "%.1f", k)
                    else -> String.format(java.util.Locale.ROOT, "%.2f", k)
                }
                txt.replace('.', ',') + "k"
            }
            else -> hz.toInt().toString()
        }
    }
}

/** EQ gráfico: frequências e Q fixos ([layout]), o usuário mexe só no ganho de cada banda. */
data class GraphicEq(
    val layout: GraphicLayout = GraphicLayout.DEFAULT,
    val gainsDb: List<Float> = List(layout.size) { 0f },
) {
    fun bands(): List<EqBand> = layout.bands.mapIndexed { i, def ->
        EqBand(def.type, def.frequencyHz, gainsDb.getOrElse(i) { 0f }.toDouble(), def.q)
    }

    fun withGain(index: Int, db: Float) = copy(gainsDb = gainsDb.toMutableList().also { it[index] = db })

    fun flat() = copy(gainsDb = List(layout.size) { 0f })

    val isFlat: Boolean get() = gainsDb.all { it == 0f }
}

/**
 * Uma banda do EQ paramétrico. [enabled] = false deixa a banda guardada, mas sem efeito.
 * [saturation]/[saturationKind]: saturação harmônica só na faixa da banda
 * ("Saturação na curva", ajustes gerais em [EqSaturationSettings]).
 * [slopeDbPerOct] só vale no passa-baixa e no passa-alta: 12 (um filtro) ou
 * 24 dB/oitava (dois em série, Butterworth de 4ª ordem).
 */
data class ParametricBand(
    val enabled: Boolean = true,
    val type: FilterType = FilterType.PEAKING,
    val frequencyHz: Float = 1000f,
    val gainDb: Float = 0f,
    val q: Float = 1f,
    val slopeDbPerOct: Int = 12,
    /** Saturação só na faixa desta banda, de 0 a 1 (vale mesmo com ganho 0 dB). Só no modo captura. */
    val saturation: Float = 0f,
    val saturationKind: SaturationKind = SaturationKind.TUBE,
) {
    /** O filtro principal (o único, menos no corte de 24 dB/oitava: veja [toEqBands]). */
    fun toEqBand() = EqBand(type, frequencyHz.toDouble(), gainDb.toDouble(), q.toDouble())

    /**
     * Os filtros que vão para o núcleo. Corte de 24 dB/oitava = dois filtros
     * com os Q do Butterworth de 4ª ordem (0,54 e 1,31); o Q da banda mexe
     * no segundo, então Q 0,71 corta sem pico, como no de 12 dB/oitava.
     */
    fun toEqBands(): List<EqBand> {
        if (!steep) return listOf(toEqBand())
        val f = frequencyHz.toDouble()
        return listOf(
            EqBand(type, f, 0.0, BW4_Q1),
            EqBand(type, f, 0.0, BW4_Q2 * q / BW2_Q),
        )
    }

    /** Passa-baixa e passa-alta não têm ganho: o Q é a ressonância no corte. */
    val hasGain: Boolean get() = type.hasGain

    /** Tem inclinação ajustável (passa-baixa e passa-alta). */
    val hasSlope: Boolean get() = !type.hasGain

    /** Corte de 24 dB/oitava (dois filtros). */
    val steep: Boolean get() = hasSlope && slopeDbPerOct >= 24

    companion object {
        val SLOPES = listOf(12, 24)
        private const val BW2_Q = 0.70710678
        private const val BW4_Q1 = 0.54119610
        private const val BW4_Q2 = 1.30656296
    }
}

val FilterType.hasGain: Boolean
    get() = this == FilterType.PEAKING || this == FilterType.LOW_SHELF || this == FilterType.HIGH_SHELF

val FilterType.label: String
    get() = when (this) {
        FilterType.PEAKING -> "Sino"
        FilterType.LOW_SHELF -> "Prateleira grave"
        FilterType.HIGH_SHELF -> "Prateleira aguda"
        FilterType.LOW_PASS -> "Passa-baixa"
        FilterType.HIGH_PASS -> "Passa-alta"
    }

/**
 * EQ paramétrico: cada banda tem tipo de filtro, frequência, ganho e Q livres.
 * Até [MAX_BANDS] bandas.
 */
data class ParametricEq(val bands: List<ParametricBand> = DEFAULT_BANDS) {

    fun bands(): List<EqBand> = bands.filter { it.enabled }.flatMap { it.toEqBands() }

    fun withBand(index: Int, band: ParametricBand) = copy(bands = bands.toMutableList().also { it[index] = band })

    fun removeAt(index: Int) = copy(bands = bands.toMutableList().also { it.removeAt(index) })

    /** Banda nova numa frequência livre (no meio do maior buraco entre as que existem). */
    fun added(): ParametricEq {
        if (bands.size >= MAX_BANDS) return this
        val fs = (listOf(MIN_FREQ_HZ) + bands.map { it.frequencyHz }.sorted() + listOf(MAX_FREQ_HZ))
        var best = 1000f
        var gap = -1.0
        for (i in 0 until fs.size - 1) {
            val g = Math.log(fs[i + 1].toDouble() / fs[i])
            if (g > gap) {
                gap = g
                best = Math.sqrt(fs[i].toDouble() * fs[i + 1]).toFloat()
            }
        }
        return copy(bands = bands + ParametricBand(frequencyHz = roundHz(best)))
    }

    fun flat() = copy(bands = bands.map { if (it.hasGain) it.copy(gainDb = 0f) else it })

    companion object {
        const val MAX_BANDS = 16
        const val MIN_FREQ_HZ = 20f
        const val MAX_FREQ_HZ = 20000f
        const val MAX_GAIN_DB = 15f
        const val MIN_Q = 0.1f
        const val MAX_Q = 12f

        /** Ponto de partida: 5 bandas planas cobrindo graves, médios e agudos. */
        val DEFAULT_BANDS = listOf(
            ParametricBand(type = FilterType.LOW_SHELF, frequencyHz = 80f, q = 0.7071f),
            ParametricBand(frequencyHz = 250f, q = 1f),
            ParametricBand(frequencyHz = 1000f, q = 1f),
            ParametricBand(frequencyHz = 4000f, q = 1f),
            ParametricBand(type = FilterType.HIGH_SHELF, frequencyHz = 10000f, q = 0.7071f),
        )

        /**
         * As bandas do EQ gráfico como bandas paramétricas (mesmo som). Bandas em
         * 0 dB ficam de fora (não mudam nada). null se sobrarem mais de [MAX_BANDS].
         */
        fun fromGraphic(g: GraphicEq): ParametricEq? {
            val list = g.bands().filter { it.gainDb != 0.0 }.map {
                ParametricBand(true, it.type, it.frequencyHz.toFloat(), it.gainDb.toFloat(), it.q.toFloat())
            }
            return if (list.size > MAX_BANDS) null else ParametricEq(list)
        }

        /** Arredonda para um valor "redondo" de acordo com a faixa. */
        fun roundHz(f: Float): Float = when {
            f < 100 -> Math.round(f).toFloat()
            f < 1000 -> Math.round(f / 5) * 5f
            f < 10000 -> Math.round(f / 10) * 10f
            else -> Math.round(f / 100) * 100f
        }
    }
}

/**
 * Correção de um modelo de fone: filtros paramétricos prontos (AutoEQ, ou um
 * arquivo do Equalizer APO) que deixam o fone perto de uma curva de
 * referência (Harman). Vem antes do EQ do usuário, que continua livre para
 * ajustar o gosto por cima. [preampDb] (quase sempre negativa) evita que os
 * reforços da correção estourem.
 *
 * Fica nos ajustes de cada saída (o perfil do fone Bluetooth lembra a
 * correção dele), mas não nos presets: aplicar um preset troca o gosto e
 * mantém a correção do fone que está tocando.
 */
data class HeadphoneCorrection(
    val enabled: Boolean = true,
    /** Modelo do fone ("QCY HT10 AilyBuds Pro+ (ANC off)") ou nome do arquivo importado. */
    val name: String,
    /** De onde veio ("AutoEQ · medição Regan Cipher", "Arquivo do Equalizer APO"). */
    val source: String,
    val preampDb: Float = 0f,
    val filters: List<ParametricBand> = emptyList(),
) {
    fun bands(): List<EqBand> = filters.filter { it.enabled }.flatMap { it.toEqBands() }

    companion object {
        const val MAX_FILTERS = 16
        const val MIN_PREAMP_DB = -30f
        const val MAX_PREAMP_DB = 12f
        const val MAX_NAME_LENGTH = 80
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
 * Grave psicoacústico ("grave virtual"): cria os harmônicos (2º até o
 * [harmonics]º) dos graves abaixo de [cutoffHz]. O ouvido escuta a nota pelos
 * harmônicos mesmo quando o fone ou o alto-falante não toca a fundamental.
 * [intensity] de 0 a 1 é o volume do grave virtual; [originalLevel] de 0 a 1
 * é quanto do grave de verdade fica (0 = tira, para o alto-falante do
 * celular). Só no modo captura (gerar harmônicos não é um EQ).
 */
data class PsychoBassSettings(
    val enabled: Boolean = false,
    val cutoffHz: Float = 100f,
    val intensity: Float = 0.5f,
    val harmonics: Int = 3,
    val originalLevel: Float = 1f,
) {
    fun withPreset(p: Preset) = copy(cutoffHz = p.cutoffHz, intensity = p.intensity, harmonics = p.harmonics, originalLevel = p.originalLevel)

    /** O preset que bate com os ajustes, ou null (personalizado). */
    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    data class Preset(val label: String, val cutoffHz: Float, val intensity: Float, val harmonics: Int, val originalLevel: Float)

    companion object {
        const val MIN_CUTOFF_HZ = 40f
        const val MAX_CUTOFF_HZ = 250f
        const val MIN_HARMONICS = 2
        const val MAX_HARMONICS = 5
        val PRESETS = listOf(
            // Fone pequeno: mantém o grave e soma o "punch" dos harmônicos.
            Preset("Fone", 90f, 0.5f, 3, 1f),
            Preset("Forte", 120f, 0.8f, 4, 1f),
            // Alto-falante do celular: tira metade do grave que ele não toca.
            Preset("Alto-falante", 160f, 0.7f, 4, 0.4f),
        )
    }
}

/**
 * Imagem estéreo: largura do palco em três faixas (graves, médios, agudos),
 * em %: 0 = mono, 100 = original, 200 = lados com o dobro. O centro (voz,
 * bumbo) não muda. [lowCrossoverHz] e [highCrossoverHz] separam as faixas.
 * Só no modo captura (o modo sessão não mistura canais).
 */
data class StereoImageSettings(
    val enabled: Boolean = false,
    val lowWidth: Float = 0f,
    val midWidth: Float = 140f,
    val highWidth: Float = 150f,
    val lowCrossoverHz: Float = 200f,
    val highCrossoverHz: Float = 4000f,
) {
    fun withPreset(p: Preset) = copy(lowWidth = p.low, midWidth = p.mid, highWidth = p.high)

    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    /** Médios e agudos juntos (o controle principal); mantém a diferença entre eles. */
    fun withWidth(w: Float): StereoImageSettings {
        val diff = highWidth - midWidth
        return copy(midWidth = w.coerceIn(0f, MAX_WIDTH), highWidth = (w + diff).coerceIn(0f, MAX_WIDTH))
    }

    data class Preset(val label: String, val low: Float, val mid: Float, val high: Float)

    companion object {
        const val MAX_WIDTH = 200f
        const val MIN_LOW_CROSSOVER_HZ = 60f
        const val MAX_LOW_CROSSOVER_HZ = 500f
        const val MIN_HIGH_CROSSOVER_HZ = 1500f
        const val MAX_HIGH_CROSSOVER_HZ = 10000f
        val PRESETS = listOf(
            Preset("Grave no centro", 0f, 100f, 100f),
            Preset("Amplo", 0f, 140f, 150f),
            Preset("Muito amplo", 0f, 170f, 190f),
            Preset("Mono", 0f, 0f, 0f),
        )
    }
}

/**
 * Uma banda do EQ espacial: a região do som (frequência central e largura
 * [q], como um sino), o ganho e a profundidade, de -100 (perto: mais seco e
 * no centro) a +100 (longe: vai para o fundo de uma sala virtual), 0 = normal.
 */
data class SpatialBandSettings(
    val enabled: Boolean = true,
    val frequencyHz: Float = 1000f,
    val q: Float = 1f,
    val gainDb: Float = 0f,
    val depth: Float = 0f,
) {
    companion object {
        const val MIN_FREQ_HZ = 20f
        const val MAX_FREQ_HZ = 20000f
        const val MIN_Q = 0.3f
        const val MAX_Q = 6f
        const val MAX_GAIN_DB = 12f
        const val MAX_DEPTH = 100f
    }
}

/** Tamanho da sala virtual do "longe". [core] é o código no núcleo; [id] vai para o arquivo salvo. */
enum class SpatialRoom(val id: String, val label: String, val core: Int) {
    SMALL("small", "Pequena", 0),
    MEDIUM("medium", "Média", 1),
    LARGE("large", "Grande", 2),
    ;

    companion object {
        fun byId(id: String?): SpatialRoom? = entries.firstOrNull { it.id == id }
    }
}

/**
 * EQ espacial (inspirado no Spatial EQ da Riverflux, com algoritmo nosso):
 * até [MAX_BANDS] bandas, cada uma com ganho e profundidade (perto/longe). O
 * "longe" manda a região para uma sala virtual (cabeça + reflexões, o mesmo
 * modelo do surround) do tamanho [room]; o "perto" tira os lados (a
 * reverberação da gravação) só naquela região. Só no modo captura e só em
 * estéreo.
 */
data class SpatialEqSettings(
    val enabled: Boolean = false,
    val room: SpatialRoom = SpatialRoom.MEDIUM,
    val bands: List<SpatialBandSettings> = DEFAULT.bands,
) {
    fun withBand(index: Int, band: SpatialBandSettings) = copy(bands = bands.toMutableList().also { it[index] = band })

    fun removeAt(index: Int) = copy(bands = bands.toMutableList().also { it.removeAt(index) })

    /** Banda nova num lugar livre do mapa (entre as que já existem), normal e sem ganho. */
    fun added(): SpatialEqSettings {
        if (bands.size >= MAX_BANDS) return this
        val used = bands.map { kotlin.math.ln(it.frequencyHz.toDouble()) }.sorted()
        val lo = kotlin.math.ln(40.0)
        val hi = kotlin.math.ln(16000.0)
        val edges = listOf(lo) + used + listOf(hi)
        val gap = edges.zipWithNext().maxByOrNull { (a, b) -> b - a } ?: (lo to hi)
        val f = kotlin.math.exp((gap.first + gap.second) / 2).toFloat()
        return copy(bands = bands + SpatialBandSettings(frequencyHz = roundHz(f)))
    }

    fun withPreset(p: Preset) = copy(bands = p.bands, room = p.room)

    fun preset(): Preset? = PRESETS.firstOrNull { it.bands == bands && it.room == room }

    /** Pronto do app. [group] e [about] aparecem na lista de prontos (grupo e frase de uso). */
    data class Preset(
        val label: String,
        val group: String,
        val about: String,
        val room: SpatialRoom,
        val bands: List<SpatialBandSettings>,
    )

    companion object {
        const val MAX_BANDS = 6

        /** Arredonda para um valor "limpo" (2 algarismos), como no mapa. */
        fun roundHz(f: Float): Float {
            val c = f.coerceIn(SpatialBandSettings.MIN_FREQ_HZ, SpatialBandSettings.MAX_FREQ_HZ)
            val step = when {
                c < 100f -> 1f
                c < 1000f -> 10f
                c < 10000f -> 100f
                else -> 1000f
            }
            return (kotlin.math.round(c / step) * step)
        }

        private fun b(f: Float, q: Float, depth: Float, gain: Float = 0f) =
            SpatialBandSettings(frequencyHz = f, q = q, gainDb = gain, depth = depth)

        private const val MUSIC = "Música"
        private const val VOICE = "Voz, fone e filmes"

        /**
         * Prontos do app, na ordem da lista (grupos seguidos). Longe = menos agudo e
         * mais sala (o ar come o agudo: o "longe" no agudo leva -1 a -2 dB); perto =
         * seco e no centro. Grave quase sempre perto.
         */
        val PRESETS = listOf(
            Preset(
                "Palco amplo", MUSIC, "Grave no centro, agudos abrindo em volta", SpatialRoom.MEDIUM,
                listOf(b(80f, 0.7f, -60f), b(1000f, 0.7f, 40f), b(6000f, 0.7f, 70f)),
            ),
            Preset(
                "Ao vivo", MUSIC, "Como no show, numa sala grande", SpatialRoom.LARGE,
                listOf(b(150f, 0.7f, 30f), b(1500f, 0.6f, 70f), b(8000f, 0.7f, 80f)),
            ),
            Preset(
                "Sala de concerto", MUSIC, "Clássica, orquestra e jazz", SpatialRoom.LARGE,
                listOf(b(100f, 0.7f, -20f), b(800f, 0.6f, 50f), b(3000f, 0.7f, 60f, -1f), b(10000f, 0.7f, 80f, -2f)),
            ),
            Preset(
                "Pista", MUSIC, "Bumbo na cara, agudos em volta", SpatialRoom.SMALL,
                listOf(b(55f, 0.9f, -100f, 2f), b(400f, 0.8f, -30f), b(5000f, 0.6f, 50f), b(12000f, 0.7f, 70f)),
            ),
            Preset(
                "Voz e violão", MUSIC, "Acústico e MPB", SpatialRoom.MEDIUM,
                listOf(b(200f, 0.8f, 20f), b(2500f, 0.8f, -60f, 1f), b(9000f, 0.8f, 40f)),
            ),
            Preset(
                "Grave na cara", MUSIC, "Grave bem perto e forte", SpatialRoom.SMALL,
                listOf(b(60f, 0.8f, -100f, 2f), b(200f, 1f, -60f), b(5000f, 0.7f, 30f)),
            ),
            Preset(
                "Voz à frente", VOICE, "Voz perto, o resto mais atrás", SpatialRoom.MEDIUM,
                listOf(b(250f, 0.7f, -30f), b(2000f, 0.8f, -80f, 1f), b(8000f, 0.8f, 60f)),
            ),
            Preset(
                "Fora da cabeça", VOICE, "Fone: tira o som de dentro da cabeça", SpatialRoom.MEDIUM,
                listOf(b(70f, 0.7f, -40f), b(700f, 0.5f, 30f), b(3000f, 0.5f, 35f), b(9000f, 0.6f, 40f, -1f)),
            ),
            Preset(
                "Cinema", VOICE, "Voz perto, efeitos e ambiente em volta", SpatialRoom.LARGE,
                listOf(b(80f, 0.7f, -30f, 1f), b(400f, 0.8f, 30f), b(2000f, 0.9f, -90f, 1f), b(7000f, 0.7f, 70f)),
            ),
            Preset(
                "Sem eco", VOICE, "Tira o eco da gravação (fica mais seco e estreito)", SpatialRoom.SMALL,
                listOf(b(150f, 0.7f, -40f), b(1000f, 0.6f, -60f), b(5000f, 0.7f, -50f)),
            ),
        )

        /** O que o efeito traz de fábrica (e depois de "Zerar tudo"). */
        val DEFAULT: Preset = PRESETS.first { it.label == "Voz à frente" }
    }
}

/** Tipo de uma banda do EQ dinâmico. [id] vai para o arquivo salvo; a ordem é a do núcleo (e a do Viper). */
enum class DynamicBandType(val id: String, val label: String) {
    PEAK("peak", "Sino"),
    LOW_SHELF("lowShelf", "Graves"),
    HIGH_SHELF("highShelf", "Agudos"),
    ;

    companion object {
        fun byId(id: String?): DynamicBandType? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Uma banda do EQ dinâmico. Mede o nível da própria faixa; quando ele passa
 * do [thresholdDb] (ou fica abaixo, com [below]), corta ou reforça até
 * [rangeDb] (negativo corta, positivo reforça). [attackMs]: quão rápido a
 * banda entra em ação; [releaseMs]: quão rápido ela solta.
 */
data class DynamicBandSettings(
    val enabled: Boolean = true,
    val type: DynamicBandType = DynamicBandType.PEAK,
    val frequencyHz: Float = 1000f,
    val q: Float = 1f,
    val thresholdDb: Float = -24f,
    val rangeDb: Float = -6f,
    val attackMs: Float = 10f,
    val releaseMs: Float = 150f,
    val below: Boolean = false,
) {
    companion object {
        const val MIN_FREQ_HZ = 20f
        const val MAX_FREQ_HZ = 20000f
        const val MIN_Q = 0.3f
        const val MAX_Q = 10f
        const val MIN_THRESHOLD_DB = -60f
        const val MAX_RANGE_DB = 18f
        const val MIN_ATTACK_MS = 0.5f
        const val MAX_ATTACK_MS = 200f
        const val MIN_RELEASE_MS = 10f
        const val MAX_RELEASE_MS = 2000f
    }
}

/**
 * EQ dinâmico: até [MAX_BANDS] bandas que só agem quando o som da faixa
 * passa do limiar (ou fica abaixo dele). Só no modo captura (o
 * DynamicsProcessing não tem EQ que reage ao nível por faixa; o compressor
 * multibanda dele seria o mais perto, e o Galaxy S25 recusa).
 */
data class DynamicEqSettings(
    val enabled: Boolean = false,
    val bands: List<DynamicBandSettings> = DEFAULT.bands,
) {
    fun withBand(index: Int, band: DynamicBandSettings) = copy(bands = bands.toMutableList().also { it[index] = band })

    fun removeAt(index: Int) = copy(bands = bands.toMutableList().also { it.removeAt(index) })

    /** Banda nova (sino em 1 kHz, corta 4 dB acima de -24 dBFS). */
    fun added(): DynamicEqSettings =
        if (bands.size >= MAX_BANDS) this else copy(bands = bands + DynamicBandSettings(rangeDb = -4f))

    fun preset(): Preset? = PRESETS.firstOrNull { it.bands == bands }

    /** Pronto do app. [group] e [about] aparecem na lista de prontos (grupo e frase de uso). */
    data class Preset(val label: String, val group: String, val about: String, val bands: List<DynamicBandSettings>)

    companion object {
        const val MAX_BANDS = 8

        private val TAME_BASS = DynamicBandSettings(
            type = DynamicBandType.LOW_SHELF, frequencyHz = 120f, q = 0.7f,
            thresholdDb = -18f, rangeDb = -5f, attackMs = 20f, releaseMs = 250f,
        )
        private val HARSH = DynamicBandSettings(
            type = DynamicBandType.PEAK, frequencyHz = 3000f, q = 1.4f,
            thresholdDb = -26f, rangeDb = -4f, attackMs = 5f, releaseMs = 120f,
        )
        private val SIBILANCE = DynamicBandSettings(
            type = DynamicBandType.PEAK, frequencyHz = 7000f, q = 2f,
            thresholdDb = -32f, rangeDb = -6f, attackMs = 1f, releaseMs = 60f,
        )
        private val QUIET_BASS = DynamicBandSettings(
            type = DynamicBandType.LOW_SHELF, frequencyHz = 100f, q = 0.7f,
            thresholdDb = -36f, rangeDb = 6f, attackMs = 50f, releaseMs = 500f, below = true,
        )

        private fun band(
            type: DynamicBandType, f: Float, q: Float, threshold: Float, range: Float,
            attack: Float, release: Float, below: Boolean = false,
        ) = DynamicBandSettings(
            type = type, frequencyHz = f, q = q, thresholdDb = threshold, rangeDb = range,
            attackMs = attack, releaseMs = release, below = below,
        )

        // Pancadas de grave (explosão, bumbo muito alto): corta só nelas.
        private val LOUD_THUMP = band(DynamicBandType.PEAK, 60f, 0.8f, -14f, -6f, 5f, 300f)

        private const val FIX = "Corrigir"
        private const val ENHANCE = "Realçar"
        private const val SITUATION = "Situações"

        /**
         * Prontos do app, na ordem da lista (grupos seguidos). Os números vêm das
         * práticas de mixagem e masterização (sibilância 5 a 8 kHz com ataque curto,
         * embolado 100 a 400 Hz, agudo ardido 2 a 5 kHz, pratos acima de 8 kHz),
         * com cortes pequenos; afinados com ruído rosa com bumbo e chimbal no núcleo.
         */
        val PRESETS = listOf(
            Preset("Equilibrado", FIX, "Grave embolado, agudo ardido e sibilância", listOf(TAME_BASS, HARSH, SIBILANCE)),
            Preset(
                "Fone cansativo", FIX, "Fone brilhante ou para ouvir por horas",
                listOf(
                    band(DynamicBandType.PEAK, 3200f, 1.2f, -24f, -4f, 5f, 150f),
                    band(DynamicBandType.PEAK, 6500f, 2.5f, -30f, -5f, 1f, 70f),
                    band(DynamicBandType.HIGH_SHELF, 10000f, 0.7f, -26f, -3f, 2f, 80f),
                ),
            ),
            Preset("Sibilância", FIX, "O \"s\" ardido da voz", listOf(SIBILANCE)),
            Preset("Grave embolado", FIX, "Grave que embola nas notas fortes", listOf(TAME_BASS)),
            Preset(
                "Médio abafado", FIX, "Som de caixa de papelão",
                listOf(
                    band(DynamicBandType.PEAK, 300f, 1f, -20f, -4f, 15f, 200f),
                    band(DynamicBandType.PEAK, 600f, 1.6f, -22f, -3f, 10f, 180f),
                ),
            ),
            Preset(
                "Pratos e chimbal", FIX, "Pratos estridentes no rock e no metal",
                listOf(band(DynamicBandType.HIGH_SHELF, 8000f, 0.7f, -26f, -4f, 1f, 40f)),
            ),
            Preset(
                "Caixinha sem estourar", FIX, "Alto-falante do celular ou caixinha Bluetooth",
                listOf(
                    band(DynamicBandType.LOW_SHELF, 90f, 0.7f, -16f, -8f, 5f, 150f),
                    band(DynamicBandType.PEAK, 180f, 1f, -18f, -3f, 10f, 150f),
                ),
            ),
            Preset(
                "Bumbo com pegada", ENHANCE, "Mais pancada só nas batidas fortes",
                listOf(band(DynamicBandType.PEAK, 60f, 1.2f, -20f, 3f, 5f, 80f)),
            ),
            Preset(
                "Gravação abafada", ENHANCE, "Devolve o brilho que falta (MP3 antigo, YouTube)",
                listOf(
                    band(DynamicBandType.HIGH_SHELF, 8000f, 0.7f, -36f, 4f, 20f, 300f, below = true),
                    band(DynamicBandType.PEAK, 3000f, 0.8f, -32f, 2f, 20f, 300f, below = true),
                ),
            ),
            Preset("Volume baixo", SITUATION, "Grave cheio nos trechos baixos", listOf(QUIET_BASS)),
            Preset(
                "Noturno", SITUATION, "Baixinho à noite, sem pancadas de grave",
                listOf(
                    band(DynamicBandType.LOW_SHELF, 100f, 0.7f, -36f, 5f, 50f, 500f, below = true),
                    band(DynamicBandType.HIGH_SHELF, 8000f, 0.7f, -40f, 3f, 40f, 400f, below = true),
                    LOUD_THUMP,
                ),
            ),
            Preset(
                "Filmes e séries", SITUATION, "Voz mais clara, explosões contidas",
                listOf(
                    LOUD_THUMP,
                    band(DynamicBandType.PEAK, 2500f, 1f, -34f, 3f, 30f, 300f, below = true),
                    band(DynamicBandType.HIGH_SHELF, 7000f, 0.7f, -24f, -4f, 2f, 120f),
                ),
            ),
        )

        /** O que o efeito traz de fábrica (e depois de "Zerar tudo"). */
        val DEFAULT: Preset get() = PRESETS[0]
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
 * Convolver: aplica uma resposta ao impulso (arquivo .irs do ViPER4Android ou
 * .wav) ao som: sala, caixa de som, fone virtual, correção por medição...
 * [irName] é o nome do arquivo no acervo do app (null = nenhum escolhido); se
 * o arquivo não estiver lá, o convolver deixa o som passar como está.
 * [mix] de 0 (só o original) a 1 (só o convolvido); [gainDb] no som
 * convolvido; [crossChannel] de 0 a 1 mistura o outro canal na entrada
 * (1 = mono), como o "cross-channel" do Viper. Só no modo captura.
 */
data class ConvolverSettings(
    val enabled: Boolean = false,
    val irName: String? = null,
    val mix: Float = 1f,
    val gainDb: Float = 0f,
    val crossChannel: Float = 0f,
) {
    companion object {
        const val MIN_GAIN_DB = -12f
        const val MAX_GAIN_DB = 12f
    }
}

/**
 * Surround virtual para fone: duas caixas de som virtuais na frente do
 * ouvinte (a ±[angleDeg]), numa sala, ouvidas pela HRTF (como a cabeça e a
 * orelha filtram o som que vem de fora). Tira o som "de dentro da cabeça".
 *
 * [source]: o modo simples usa um modelo de cabeça (sem arquivo); KEMAR é a
 * HRTF medida do MIT que vem no app; FILE usa o arquivo .sofa [sofaName]
 * importado pelo usuário. [roomSize] e [reverb] vão de 0 a 1 (sala pequena e
 * seca a grande; sem sala a muita sala). [mix] de 0 (só o original) a 1;
 * [gainDb] no som virtualizado. Com [onlyHeadphones], fica em pausa no
 * alto-falante do celular. Só no modo captura.
 */
data class SurroundSettings(
    val enabled: Boolean = false,
    val source: SurroundSource = SurroundSource.SIMPLE,
    val sofaName: String? = null,
    val angleDeg: Float = 30f,
    val distanceM: Float = 2f,
    val roomSize: Float = 0.4f,
    val reverb: Float = 0.35f,
    val mix: Float = 1f,
    val gainDb: Float = 0f,
    val onlyHeadphones: Boolean = true,
) {
    /** Aplica uma intensidade (ângulo e sala), mantendo o resto. */
    fun withIntensity(i: Intensity) = copy(angleDeg = i.angleDeg, roomSize = i.roomSize, reverb = i.reverb)

    /** A intensidade que bate exatamente com os ajustes, ou null (personalizado). */
    fun intensity(): Intensity? = Intensity.entries.firstOrNull { withIntensity(it) == this }

    /** Intensidades prontas. A ordem segue o "Headphone Surround+" do Viper (1 a 5 vira leve/médio/forte). */
    enum class Intensity(val label: String, val angleDeg: Float, val roomSize: Float, val reverb: Float) {
        LIGHT("Leve", 25f, 0.2f, 0.2f),
        MEDIUM("Médio", 30f, 0.4f, 0.35f),
        STRONG("Forte", 40f, 0.6f, 0.6f),
    }

    companion object {
        const val MIN_ANGLE = 10f
        const val MAX_ANGLE = 90f
        const val MIN_DISTANCE = 0.5f
        const val MAX_DISTANCE = 5f
        const val MIN_GAIN_DB = -12f
        const val MAX_GAIN_DB = 12f
    }
}

/** [id] vai para o arquivo salvo; [core] é o código da fonte no núcleo (0 = modelo de cabeça, 1 = HRTF). */
enum class SurroundSource(val id: String, val label: String, val core: Int) {
    SIMPLE("simple", "Simples", 0),
    KEMAR("kemar", "KEMAR", 1),
    FILE("file", "Arquivo SOFA", 1),
    ;

    companion object {
        fun byId(id: String?): SurroundSource? = entries.firstOrNull { it.id == id }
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
 * Volume uniforme (nivelador de volume): mede o volume em LUFS (o padrão do
 * Spotify e do YouTube) e leva o ganho devagar até [targetDb]. Música baixa
 * sobe até [maxGainDb]; música alta desce até 12 dB. [speedDbPerS] é a
 * velocidade de subida (a descida é 4x mais rápida, e mais ainda num susto).
 * [window]: "Entre músicas" mede 3 s (iguala músicas e apps sem mexer na
 * dinâmica de cada faixa); "Constante" mede 0,4 s (TV à noite). Só no modo
 * captura.
 */
data class LevelerSettings(
    val enabled: Boolean = false,
    val targetDb: Float = -16f,
    val maxGainDb: Float = 12f,
    val speedDbPerS: Float = 3f,
    val window: LevelerWindow = LevelerWindow.SONGS,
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

/** Janela de medida do volume uniforme. [id] vai para o arquivo salvo (não mudar). */
enum class LevelerWindow(val id: String, val label: String) {
    /** Volume curto do LUFS (3 s). */
    SONGS("musicas", "Entre músicas"),
    /** Volume momentâneo do LUFS (0,4 s). Era o único modo até o app 0.15. */
    CONSTANT("constante", "Constante"),
    ;

    companion object {
        fun byId(id: String?): LevelerWindow? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Realce de diálogo: realça a faixa da voz no centro do estéreo ([amount],
 * 0 a 1 = 0 a +9 dB em volta de 2,5 kHz) e abaixa os lados, onde ficam
 * trilha e ambiência ([background], 0 a 1 = 0 a -8 dB). Com [adaptive], só
 * age quando detecta fala no centro. No modo sessão vira um realce fixo da
 * faixa da voz (sem detecção e sem abaixar o fundo).
 */
data class DialogueSettings(
    val enabled: Boolean = false,
    val amount: Float = 0.55f,
    val background: Float = 0.35f,
    val adaptive: Boolean = true,
) {
    fun withPreset(p: Preset) = copy(amount = p.amount, background = p.background)

    /** O preset que bate com os ajustes, ou null (personalizado). */
    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    data class Preset(val label: String, val amount: Float, val background: Float)

    companion object {
        /** Realce máximo da voz (amount = 1), como no núcleo. */
        const val MAX_BOOST_DB = 9f
        /** Quanto os lados descem com background = 1 (fração), como no núcleo. */
        const val MAX_DUCK = 0.6f
        const val PRESENCE_HZ = 2500.0
        const val PRESENCE_Q = 0.8
        val PRESETS = listOf(
            Preset("Leve", 0.3f, 0.15f),
            Preset("Médio", 0.55f, 0.35f),
            Preset("Forte", 0.85f, 0.6f),
        )
    }
}

/**
 * Modo jogo. [footsteps]: presença e realce de transientes acima de 1,5 kHz
 * (passos, recargas); [boom]: compressão dos graves abaixo de 200 Hz
 * (explosões); [quiet]: compressão para cima (sons baixos sobem); [spatial]:
 * lados de médios e agudos (posição). Tudo de 0 a 1. [lowLatency]: no modo
 * captura, blocos e buffer menores enquanto o modo jogo está ligado (menos
 * atraso, um pouco mais de risco de falhas no som). No modo sessão só a parte
 * fixa (presença dos passos e um corte leve de graves) existe, como EQ.
 */
data class GameModeSettings(
    val enabled: Boolean = false,
    val footsteps: Float = 0.6f,
    val boom: Float = 0.5f,
    val quiet: Float = 0.5f,
    val spatial: Float = 0.3f,
    val lowLatency: Boolean = true,
) {
    fun withPreset(p: Preset) = copy(footsteps = p.footsteps, boom = p.boom, quiet = p.quiet, spatial = p.spatial)

    /** O preset que bate com os ajustes, ou null (personalizado). */
    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    data class Preset(val label: String, val footsteps: Float, val boom: Float, val quiet: Float, val spatial: Float)

    companion object {
        /** Presença fixa dos passos com footsteps = 1 (o realce de transientes soma até +6 dB no modo captura). */
        const val FOOTSTEP_STATIC_DB = 3f
        /** No modo sessão, o "segurar explosões" vira um corte fixo de graves de até este valor. */
        const val SESSION_BOOM_CUT_DB = 3f
        const val LOW_CROSSOVER_HZ = 200.0
        const val HIGH_CROSSOVER_HZ = 1500.0
        val PRESETS = listOf(
            Preset("Competitivo", 0.9f, 0.7f, 0.8f, 0.5f),
            Preset("Equilibrado", 0.6f, 0.5f, 0.5f, 0.3f),
            Preset("Imersivo", 0.3f, 0.1f, 0.2f, 0.2f),
        )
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

/**
 * Clarity: realce de agudos e presença (no espírito do ViPER Clarity). Os
 * modos seguem a ordem do Viper (Natural, OZone+, XHiFi), usada pelo
 * importador. No modo sessão o "Brilho" vira o Natural (os harmônicos só
 * existem no modo captura).
 */
data class ClaritySettings(
    val enabled: Boolean = false,
    val mode: ClarityMode = ClarityMode.NATURAL,
    val gainDb: Float = 4f,
    val frequencyHz: Float = 4000f,
) {
    companion object {
        const val MAX_GAIN_DB = 15f
        const val MIN_FREQ_HZ = 1500f
        const val MAX_FREQ_HZ = 10000f
    }
}

/** [id] vai para o arquivo salvo e para o núcleo (mesma ordem do enum ClarityMode do C++). */
enum class ClarityMode(val id: String, val label: String, val viperName: String) {
    NATURAL("natural", "Natural", "Natural"),
    BRIGHT("bright", "Brilho", "OZone+"),
    PRESENCE("presence", "Presença", "XHiFi"),
    ;

    companion object {
        fun byId(id: String?): ClarityMode? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Otimização para o alto-falante do celular: corta os graves abaixo de
 * [cutoffHz] (que ele não toca e só distorcem), põe no lugar um grave virtual
 * (harmônicos; [virtualBass] de 0 a 1) e, com [protect], segura os graves
 * fortes logo acima do corte. Com [onlySpeaker], só age quando o som está
 * saindo pelo alto-falante. No modo sessão só o corte existe.
 */
data class SpeakerSettings(
    val enabled: Boolean = false,
    val cutoffHz: Float = 150f,
    val virtualBass: Float = 0.5f,
    val protect: Boolean = true,
    val onlySpeaker: Boolean = true,
) {
    companion object {
        const val MIN_CUTOFF_HZ = 80f
        const val MAX_CUTOFF_HZ = 300f
    }
}

/**
 * Volume de saída e balanço. [balance] vai de -1 (só esquerda) a 1 (só
 * direita): o lado oposto ao balanço abaixa, o outro fica igual. Entra antes
 * do limitador: volume acima de 0 dB é segurado pelo teto.
 */
data class OutputSettings(
    val volumeDb: Float = 0f,
    val balance: Float = 0f,
) {
    /** Ganho (dB) de cada lado: esquerda e direita. -100 = mudo. */
    fun channelGainsDb(): Pair<Float, Float> {
        fun side(g: Float) = if (g <= 0.001f) -100f else volumeDb + 20f * kotlin.math.log10(g)
        val b = balance.coerceIn(-1f, 1f)
        return side(minOf(1f, 1f - b)) to side(minOf(1f, 1f + b))
    }

    companion object {
        const val MIN_VOLUME_DB = -30f
        const val MAX_VOLUME_DB = 12f
    }
}
