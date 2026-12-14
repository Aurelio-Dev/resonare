package dev.aurelio.resonare.audio

import kotlin.math.log10

// Pacote Viper: simulador de válvula, extensão de espectro, compressor FET e
// reverberação. Os quatro só existem no modo captura (nenhum é um EQ fixo).
// Cada um tem a lista de prontos do app (lista única "Prontos", como o EQ
// dinâmico): [label] na lista, [group] e [about] (grupo e frase de uso).

/** Caráter da válvula. A ordem é a do núcleo (TubeCharacter). */
enum class TubeCharacter(val label: String) {
    SOFT("Macio"),
    WARM("Quente"),
    GRITTY("Rasgado"),
    /** Dois estágios em série (Calor no 1º, [TubeSettings.density] no 2º) + [TubeSettings.air]. */
    DUAL("Duplo"),
}

/**
 * Simulador de válvula: [drive] ("Calor") de 0 a 1 empurra o som contra uma
 * curva de válvula, que cria harmônicos. [character] escolhe a curva (pares =
 * quente, ímpares = rasgado); [mix] de 0 a 1 mistura com o som original. No
 * avançado: [bias] de -1 a +1 ajusta o viés do caráter (mais ou menos pares),
 * [toneDb] (-6 a +6) mexe nos agudos depois da válvula e [autoGain] mantém o
 * volume. Só no caráter Duplo: [density] de 0 a 1 é o quanto o 2º estágio
 * satura e [air] de 0 a 1 é um brilho suave acima de 10 kHz.
 */
data class TubeSettings(
    val enabled: Boolean = false,
    val drive: Float = 0.45f,
    val character: TubeCharacter = TubeCharacter.WARM,
    val mix: Float = 1f,
    val bias: Float = 0f,
    val toneDb: Float = 0f,
    val autoGain: Boolean = true,
    val density: Float = 0.4f,
    val air: Float = 0.3f,
) {
    /** Os ajustes de [p], mantendo a chave liga/desliga. */
    fun withPreset(p: Preset) = p.value.copy(enabled = enabled)

    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    data class Preset(val label: String, val group: String, val about: String, val value: TubeSettings)

    companion object {
        const val MIN_TONE_DB = -6f
        const val MAX_TONE_DB = 6f

        private const val MUSIC = "Música"
        private const val VOICE = "Voz"
        private const val VIPER = "Do Viper"
        private const val DUAL = "Dois estágios"

        /** Chave liga/desliga + "Clássico do Viper" (o Tube Simulator do Viper só liga e desliga). */
        val VIPER_CLASSIC = TubeSettings(drive = 0.5f, character = TubeCharacter.WARM)

        val PRESETS = listOf(
            Preset("Quente", MUSIC, "Encorpa sem sujar: o pronto para quase tudo", TubeSettings()),
            Preset("Sutil", MUSIC, "Só um toque de calor, quase sem perceber", TubeSettings(drive = 0.25f, character = TubeCharacter.SOFT)),
            Preset("Vinil e jazz", MUSIC, "Médios redondos e agudo mais macio", TubeSettings(drive = 0.4f, mix = 0.8f, toneDb = -2f)),
            Preset("Rock com pegada", MUSIC, "Guitarra e bateria com mais drive", TubeSettings(drive = 0.6f, character = TubeCharacter.GRITTY, mix = 0.7f)),
            Preset("Duplo suave", DUAL, "Dois estágios de leve: corpo e um pouco de brilho",
                TubeSettings(drive = 0.3f, character = TubeCharacter.DUAL, density = 0.25f, air = 0.2f)),
            Preset("Estúdio quente", DUAL, "Mais densidade e um pouco de ar, som de mesa de estúdio",
                TubeSettings(drive = 0.45f, character = TubeCharacter.DUAL, density = 0.55f, air = 0.4f)),
            Preset("Voz encorpada", VOICE, "Podcast e voz com mais corpo e presença", TubeSettings(drive = 0.35f, mix = 0.7f, bias = 0.3f, toneDb = 1f)),
            Preset("Clássico do Viper", VIPER, "Parecido com o Tube Simulator do ViPER4Android", VIPER_CLASSIC),
        )
    }
}

/**
 * Extensão de espectro: recria os agudos que a compressão (MP3, streaming)
 * cortou. Com [autoStart], o núcleo acha o corte da música e começa em corte/2;
 * sem corte (ou no manual) começa em [startHz]. [intensity] de 0 a 1;
 * [harmonics] de 2 a 4; [smooth] de 0 a 1 suaviza o chiado.
 */
data class SpectrumExtensionSettings(
    val enabled: Boolean = false,
    val autoStart: Boolean = true,
    val startHz: Float = VIPER_START_HZ,
    val intensity: Float = 0.3f,
    val harmonics: Int = 3,
    val smooth: Float = 0.3f,
) {
    fun withPreset(p: Preset) = p.value.copy(enabled = enabled)

    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    data class Preset(val label: String, val group: String, val about: String, val value: SpectrumExtensionSettings)

    companion object {
        const val MIN_START_HZ = 2000f
        const val MAX_START_HZ = 16000f
        /** Frequência de referência padrão do ViPER4Android. */
        const val VIPER_START_HZ = 7600f
        const val MIN_HARMONICS = 2
        const val MAX_HARMONICS = 4

        private const val COMPRESSED = "Música comprimida"
        private const val BRIGHT = "Brilho"
        private const val VIPER = "Do Viper"

        val PRESETS = listOf(
            Preset("Streaming e MP3", COMPRESSED, "Acha o corte sozinho e recria o que falta", SpectrumExtensionSettings()),
            Preset("MP3 antigo", COMPRESSED, "Arquivos de 128 kbps, com corte forte perto de 16 kHz",
                SpectrumExtensionSettings(intensity = 0.5f, smooth = 0.4f)),
            Preset("Vídeo e chamadas", COMPRESSED, "Áudio de vídeo e de chamada, que corta bem cedo",
                SpectrumExtensionSettings(autoStart = false, startHz = 5000f, intensity = 0.4f, smooth = 0.5f)),
            Preset("Brilho suave", BRIGHT, "Um pouco mais de ar em qualquer música, sem chiado",
                SpectrumExtensionSettings(autoStart = false, startHz = 9000f, intensity = 0.2f, harmonics = 2, smooth = 0.5f)),
            Preset("Padrão do Viper", VIPER, "Começa em 7,6 kHz, como o Spectrum Extension do ViPER4Android",
                SpectrumExtensionSettings(autoStart = false, intensity = 0.1f, smooth = 0f)),
        )
    }
}

/** Como o compressor FET mede o nível. A ordem é a do núcleo (FetDetection). */
enum class FetDetection(val label: String) {
    PEAK("Pico"),
    BALANCED("Equilibrado"),
    RMS("Média"),
}

/**
 * Compressor FET: uma banda, rápido e com pegada. [thresholdDb] é a
 * "Compressão" (limiar); [ratio] de 1 a 20, ou [allButtons] ("Tudo": 20:1,
 * joelho largo e um pouco de saturação). [mix] de 0 a 1 é a compressão
 * paralela. No avançado, cada tempo/joelho/ganho tem o seu "Auto".
 */
data class FetCompressorSettings(
    val enabled: Boolean = false,
    val thresholdDb: Float = -18f,
    val ratio: Float = 4f,
    val allButtons: Boolean = false,
    val kneeDb: Float = 6f,
    val autoKnee: Boolean = true,
    val attackMs: Float = 0.8f,
    val autoAttack: Boolean = false,
    val releaseMs: Float = 120f,
    val autoRelease: Boolean = true,
    val makeupDb: Float = 0f,
    val autoGain: Boolean = true,
    val detection: FetDetection = FetDetection.BALANCED,
    val noClip: Boolean = true,
    val mix: Float = 1f,
) {
    fun withPreset(p: Preset) = p.value.copy(enabled = enabled)

    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    /** Razão que vale (20 no "Tudo"). */
    fun effectiveRatio(): Float = if (allButtons) MAX_RATIO else ratio

    /** Joelho que vale (o automático é mais largo nas razões baixas; espelho de FetCompressor::autoKneeDb). */
    fun effectiveKneeDb(): Float {
        val k = if (autoKnee) (18f / effectiveRatio().coerceAtLeast(1f)).coerceIn(2f, 12f) else kneeDb
        return if (allButtons) maxOf(k, 8f) else k
    }

    /** Ganho de saída que vale (o automático devolve metade da redução em 0 dBFS). */
    fun effectiveMakeupDb(): Float =
        if (autoGain) (-0.5f * staticReductionDb(0f, thresholdDb, effectiveRatio(), effectiveKneeDb())).coerceIn(0f, MAX_MAKEUP_DB) else makeupDb

    data class Preset(val label: String, val group: String, val about: String, val value: FetCompressorSettings)

    companion object {
        const val MIN_THRESHOLD_DB = -60f
        const val MAX_RATIO = 20f
        const val MAX_KNEE_DB = 24f
        const val MIN_ATTACK_MS = 0.02f
        const val MAX_ATTACK_MS = 80f
        const val MIN_RELEASE_MS = 20f
        const val MAX_RELEASE_MS = 1500f
        const val MAX_MAKEUP_DB = 24f
        /** Botões de razão da janela. */
        val RATIOS = listOf(2f, 4f, 8f, 20f)

        /** Redução da curva estática (dB, <= 0); espelho de FetCompressor::staticReductionDb. */
        fun staticReductionDb(levelDb: Float, thresholdDb: Float, ratio: Float, kneeDb: Float): Float {
            val slope = 1f / ratio.coerceAtLeast(1f) - 1f
            val over = levelDb - thresholdDb
            if (kneeDb > 0f && 2f * kotlin.math.abs(over) <= kneeDb) {
                val t = over + kneeDb / 2f
                return slope * t * t / (2f * kneeDb)
            }
            return if (over > 0f) slope * over else 0f
        }

        private const val MUSIC = "Música"
        private const val VOICE = "Voz"
        private const val SITUATION = "Situações"
        private const val VIPER = "Do Viper"

        val PRESETS = listOf(
            Preset("Suave", MUSIC, "Segura os picos sem mudar o caráter da música",
                FetCompressorSettings(thresholdDb = -14f, ratio = 2f, attackMs = 3f)),
            Preset("Com pegada", MUSIC, "O som FET clássico: mais presença e punch", FetCompressorSettings()),
            Preset("Bateria paralela", MUSIC, "Bateria e grave com mais força, sem achatar a música",
                FetCompressorSettings(thresholdDb = -30f, ratio = 8f, attackMs = 0.2f, mix = 0.5f)),
            Preset("Tudo (agressivo)", MUSIC, "Todos os botões de razão juntos: som sujo e na cara",
                FetCompressorSettings(thresholdDb = -24f, allButtons = true, attackMs = 0.3f, detection = FetDetection.PEAK, mix = 0.7f)),
            Preset("Voz na frente", VOICE, "Podcast e vídeo com a voz sempre clara",
                FetCompressorSettings(thresholdDb = -22f, ratio = 4f, attackMs = 2f, detection = FetDetection.PEAK)),
            Preset("Filme à noite", SITUATION, "Abaixa explosões e música alta sem perder o diálogo",
                FetCompressorSettings(thresholdDb = -30f, ratio = 8f, autoAttack = true, detection = FetDetection.RMS)),
            Preset("Volume baixo", SITUATION, "Escuta os detalhes mesmo com o volume baixinho",
                FetCompressorSettings(thresholdDb = -36f, ratio = 4f, attackMs = 5f, detection = FetDetection.RMS)),
            Preset("Estilo Viper", VIPER, "Ataque, liberação, joelho e ganho no automático, como no ViPER4Android",
                FetCompressorSettings(thresholdDb = -12f, ratio = 4f, autoAttack = true)),
        )
    }
}

/**
 * Reverberação: uma sala ajustável. [roomSize], [amount] ("Quantidade"),
 * [damping] ("Abafamento"), [width] e [dry] ("Som original") de 0 a 1;
 * [preDelayMs] de 0 a 100; [lowCutHz]/[highCutHz] cortam grave e agudo só da
 * reverb.
 */
data class ReverbSettings(
    val enabled: Boolean = false,
    val roomSize: Float = 0.55f,
    val amount: Float = 0.18f,
    val damping: Float = 0.4f,
    val width: Float = 1f,
    val preDelayMs: Float = 12f,
    val dry: Float = 1f,
    val lowCutHz: Float = 80f,
    val highCutHz: Float = 12000f,
) {
    fun withPreset(p: Preset) = p.value.copy(enabled = enabled)

    fun preset(): Preset? = PRESETS.firstOrNull { withPreset(it) == this }

    /** Tempo da cauda (queda de 60 dB), em segundos; espelho de Reverb::decaySeconds. */
    fun decaySeconds(): Float = decaySeconds(roomSize)

    data class Preset(val label: String, val group: String, val about: String, val value: ReverbSettings)

    companion object {
        const val MAX_PRE_DELAY_MS = 100f
        const val MIN_LOW_CUT_HZ = 20f
        const val MAX_LOW_CUT_HZ = 500f
        const val MIN_HIGH_CUT_HZ = 2000f
        const val MAX_HIGH_CUT_HZ = 20000f

        // Afinação do Freeverb (média dos 8 pentes, em amostras a 44,1 kHz).
        private const val MEAN_COMB_SAMPLES = (1116 + 1188 + 1277 + 1356 + 1422 + 1491 + 1557 + 1617) / 8.0

        fun feedbackFor(roomSize: Float): Double = roomSize.coerceIn(0f, 1f) * 0.28 + 0.7

        fun decaySeconds(roomSize: Float): Float =
            (-3.0 * (MEAN_COMB_SAMPLES / 44100.0) / log10(feedbackFor(roomSize))).toFloat()

        private const val ROOMS = "Ambientes"
        private const val VOICE = "Voz e instrumentos"
        private const val HEADPHONE = "Fone"
        private const val VIPER = "Do Viper"

        val PRESETS = listOf(
            Preset("Quarto", ROOMS, "Pequeno e abafado: quase só a sensação de espaço",
                ReverbSettings(roomSize = 0.25f, amount = 0.12f, damping = 0.6f, width = 0.8f, preDelayMs = 4f)),
            Preset("Estúdio", ROOMS, "Sala tratada: ambiência curta e limpa",
                ReverbSettings(roomSize = 0.4f, amount = 0.15f, damping = 0.5f, preDelayMs = 8f)),
            Preset("Sala média", ROOMS, "Um pouco de sala em tudo, sem lavar o som", ReverbSettings()),
            Preset("Salão", ROOMS, "Auditório: cauda longa e aberta",
                ReverbSettings(roomSize = 0.75f, amount = 0.22f, damping = 0.35f, preDelayMs = 20f)),
            Preset("Igreja", ROOMS, "Cauda bem longa, para canto e órgão",
                ReverbSettings(roomSize = 0.92f, amount = 0.28f, damping = 0.25f, preDelayMs = 30f, highCutHz = 9000f)),
            Preset("Ao vivo", ROOMS, "Show numa casa de espetáculos",
                ReverbSettings(roomSize = 0.65f, amount = 0.25f, damping = 0.45f, preDelayMs = 15f, lowCutHz = 120f)),
            Preset("Placa vocal", VOICE, "O brilho de estúdio na voz, sem embolar",
                ReverbSettings(roomSize = 0.6f, amount = 0.2f, damping = 0.15f, preDelayMs = 25f, lowCutHz = 150f)),
            Preset("Violão e piano", VOICE, "Instrumentos acústicos com ar em volta",
                ReverbSettings(roomSize = 0.5f, amount = 0.16f, damping = 0.45f, width = 0.9f, preDelayMs = 10f)),
            Preset("Fora da cabeça", HEADPHONE, "Tira o som de dentro da cabeça no fone",
                ReverbSettings(roomSize = 0.35f, amount = 0.1f, damping = 0.5f, preDelayMs = 6f, lowCutHz = 200f)),
            Preset("Padrão do Viper", VIPER, "Parecida com a reverberação do ViPER4Android",
                ReverbSettings(roomSize = 0.5f, amount = 0.33f, damping = 0.5f, preDelayMs = 0f, lowCutHz = 20f, highCutHz = 20000f)),
        )
    }
}
