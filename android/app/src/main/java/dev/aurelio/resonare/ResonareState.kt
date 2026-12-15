package dev.aurelio.resonare

import dev.aurelio.resonare.audio.CaptureLoop
import dev.aurelio.resonare.audio.EqAb
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.settings.AnalyzerPrefs
import dev.aurelio.resonare.settings.CaptureApps
import dev.aurelio.resonare.settings.ContentDetection
import dev.aurelio.resonare.settings.ContentMode
import dev.aurelio.resonare.settings.EqApoImport
import dev.aurelio.resonare.settings.FileImport
import dev.aurelio.resonare.settings.HomeLayout
import dev.aurelio.resonare.settings.ImpulseEntry
import dev.aurelio.resonare.settings.SofaEntry
import dev.aurelio.resonare.settings.OutputDevice
import dev.aurelio.resonare.settings.OutputProfile
import dev.aurelio.resonare.settings.EffectPreset
import dev.aurelio.resonare.settings.UserPreset
import dev.aurelio.resonare.settings.OutputKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/** Estado compartilhado entre a tela, o serviço de captura e o modo sessão. */
object ResonareState {

    val eq = MutableStateFlow(EqSettings())

    /**
     * Os ajustes que de fato vão para o áudio: [eq] adaptado à saída atual
     * (ex.: otimização de alto-falante desligada no fone).
     */
    fun effectiveEq(): Flow<EqSettings> =
        combine(eq, currentOutput, heldBypass) { e, out, held -> effective(held?.invoke(e) ?: e, out) }

    /**
     * "Segure para ouvir sem este efeito": enquanto o dedo está no botão, o
     * áudio recebe os ajustes passados por esta função (com o efeito
     * desligado). Não mexe em [eq], então nada é salvo. null = normal.
     */
    val heldBypass = MutableStateFlow<((EqSettings) -> EqSettings)?>(null)

    fun effective(e: EqSettings, out: OutputDevice?): EqSettings =
        e.forOutput(out?.let { it.kind == OutputKind.SPEAKER })

    // ---- Presets e perfis (salvos pelo SettingsStore) ----
    val presets = MutableStateFlow<List<UserPreset>>(emptyList())

    /** Prontos do usuário de cada efeito ("Meus prontos" nas janelas dos efeitos). */
    val effectPresets = MutableStateFlow<List<EffectPreset>>(emptyList())

    /** Arquivos lidos para importar, esperando o usuário confirmar (null = nada). */
    val pendingImport = MutableStateFlow<List<FileImport>?>(null)

    /** Arquivo .txt lido para virar a correção do fone, esperando o usuário confirmar. */
    val pendingCorrection = MutableStateFlow<Pair<String, EqApoImport.CorrectionResult>?>(null)

    /** Cada saída de áudio lembra os próprios ajustes. */
    val profilesEnabled = MutableStateFlow(true)

    /** Saída -> ajustes lembrados (chave: [OutputDevice.key]). */
    val outputProfiles = MutableStateFlow<Map<String, OutputProfile>>(emptyMap())

    /** Saída de mídia atual (null até a primeira leitura). */
    val currentOutput = MutableStateFlow<OutputDevice?>(null)

    // ---- Perfis por conteúdo (Música, Filme e vídeo, Jogo, Voz, Personalizado) ----
    /** Perfil que está tocando. Trocar: use ContentModes.select (guarda e carrega os sons). */
    val contentMode = MutableStateFlow(ContentMode.DEFAULT)

    /** Sons de cada perfil quando os perfis por saída estão desligados. */
    val contentSounds = MutableStateFlow<Map<ContentMode, EqSettings>>(emptyMap())

    /** Trocar o perfil sozinho pelo app que está tocando. */
    val contentAuto = MutableStateFlow(false)

    /** Regras por app: pacote -> perfil (null = não trocar com este app). */
    val appRules = MutableStateFlow<Map<String, ContentMode?>>(emptyMap())

    /** Última leitura da troca automática (null = nada tocando ou desligada). */
    val nowPlaying = MutableStateFlow<ContentDetection.Decision?>(null)

    /** Como a troca automática está enxergando os apps (para a tela). */
    val contentWatchStatus = MutableStateFlow("")

    // ---- Modo sessão ----
    val sessionModeEnabled = MutableStateFlow(true)

    /** Sessões que os players anunciaram (id da sessão -> pacote). */
    val announcedSessions = MutableStateFlow<Map<Int, String>>(emptyMap())

    /**
     * Cada incremento pede para soltar e anexar de novo os efeitos do modo
     * sessão (chave geral ligada, app voltando para a frente).
     */
    val reconnectRequests = MutableStateFlow(0)

    /** O aparelho recusou o compressor multibanda (MBC) do modo sessão. */
    val sessionCompressorUnsupported = MutableStateFlow(false)

    /**
     * Faixas do pré-EQ do modo sessão (a curva do EQ vai em faixas de ganho
     * fixo). Começa em 31 e desce para 16 ou 10 se o aparelho recusar.
     */
    val sessionEqBands = MutableStateFlow(31)

    /** Partes do efeito que o Android recusou em cada sessão (ex.: "compressor"). */
    val sessionProblems = MutableStateFlow<Map<Int, List<String>>>(emptyMap())

    /** Sessões em que o EQ do modo sessão foi anexado com sucesso. */
    val attachedSessions = MutableStateFlow<Set<Int>>(emptySet())

    fun onSessionOpened(sessionId: Int, packageName: String?) {
        if (sessionId <= 0) return
        announcedSessions.update { it + (sessionId to (packageName ?: "desconhecido")) }
    }

    fun onSessionClosed(sessionId: Int) {
        announcedSessions.update { it - sessionId }
    }

    // ---- Modo captura ----
    sealed interface CaptureStatus {
        data object Idle : CaptureStatus
        data object Starting : CaptureStatus
        data class Running(val sampleRate: Int, val encoding: String, val blockMs: Int) : CaptureStatus
        data class Failed(val message: String) : CaptureStatus
    }

    val capture = MutableStateFlow<CaptureStatus>(CaptureStatus.Idle)

    /** Pico do áudio capturado no último bloco. Escrito pelo thread de áudio, lido pela tela. */
    @Volatile
    var inputPeak: Float = 0f

    /** Redução de ganho do limitador (dB, <= 0) no último bloco. Escrito pelo thread de áudio. */
    @Volatile
    var limiterReductionDb: Float = 0f

    /** Ganho atual do nivelador (dB). Escrito pelo thread de áudio. */
    @Volatile
    var levelerGainDb: Float = 0f

    /** Redução de cada banda do compressor (dB, <= 0) no último bloco. Escritos pelo thread de áudio. */
    @Volatile
    var compressorLowDb: Float = 0f

    @Volatile
    var compressorMidDb: Float = 0f

    @Volatile
    var compressorHighDb: Float = 0f

    /** Redução da proteção do alto-falante (dB, <= 0). Escrito pelo thread de áudio. */
    @Volatile
    var speakerProtectionDb: Float = 0f

    /** Pico na entrada do simulador de válvula (linear, 0 = desligado). Escrito pelo thread de áudio. */
    @Volatile
    var tubeInputPeak: Float = 0f

    /** Pico na entrada do gravador de fita (linear, 0 = desligado). Escrito pelo thread de áudio. */
    @Volatile
    var tapeInputPeak: Float = 0f

    /**
     * Harmônicos criados agora por cada banda da saturação na curva (dBFS,
     * -100 = nada), na ordem de EqSettings.saturatedBands. Escrito pelo
     * thread de áudio; a tela só lê.
     */
    val eqSaturationDb = FloatArray(dev.aurelio.resonare.audio.CaptureProcessor.SATURATION_BANDS) { -100f }

    /** Extensão de espectro: corte detectado na música (Hz, 0 = nenhum) e onde começa agora (Hz). */
    @Volatile
    var spectrumCutoffHz: Float = 0f

    @Volatile
    var spectrumStartHz: Float = 0f

    /** Compressor FET: redução (dB, <= 0) e picos de entrada e saída (dBFS, -100 = nada). */
    @Volatile
    var fetReductionDb: Float = 0f

    @Volatile
    var fetInputDb: Float = -100f

    @Volatile
    var fetOutputDb: Float = -100f

    /** Correlação estéreo na saída (+1 mono, 0 bem aberto, < 0 fase invertida). Escrito pelo thread de áudio. */
    @Volatile
    var stereoCorrelation: Float = 1f

    /** Ganho atual de cada banda do EQ dinâmico (dB). O thread de áudio escreve os valores (não troca o array). */
    val dynamicEqGainDb = FloatArray(dev.aurelio.resonare.audio.CaptureProcessor.DYNAMIC_BANDS)

    /** Volume medido pelo volume uniforme na entrada (LUFS; -70 = silêncio/desligado). Escrito pelo thread de áudio. */
    @Volatile
    var levelerLoudnessLufs: Float = -70f

    /** Realce de diálogo agindo agora (0 a 1). Escrito pelo thread de áudio. */
    @Volatile
    var dialogueActivity: Float = 0f

    /** Modo jogo: reforço dos passos, redução dos graves e reforço dos sons baixos (dB). Escritos pelo thread de áudio. */
    @Volatile
    var gameFootstepDb: Float = 0f

    @Volatile
    var gameBoomDb: Float = 0f

    @Volatile
    var gameQuietDb: Float = 0f

    /** Atraso estimado do próprio Resonare no modo captura (bloco + buffer de saída, ms). 0 = parado. */
    @Volatile
    var captureLatencyMs: Float = 0f

    /** Captura em baixa latência agora (modo jogo). */
    @Volatile
    var lowLatencyActive: Boolean = false

    // ---- Convolver ----
    /** Arquivos .irs/.wav guardados no app (ver ImpulseLibrary). */
    val impulses = MutableStateFlow<List<ImpulseEntry>>(emptyList())

    sealed interface ImpulseStatus {
        /** Nenhuma IR carregada (ou captura desligada). */
        data object None : ImpulseStatus
        data class Loaded(val name: String, val info: String) : ImpulseStatus
        data class Failed(val name: String, val message: String) : ImpulseStatus
    }

    /** O que a captura carregou no convolver. */
    val convolverStatus = MutableStateFlow<ImpulseStatus>(ImpulseStatus.None)

    // ---- Surround virtual ----
    /** Arquivos .sofa importados (ver SofaLibrary). */
    val sofaFiles = MutableStateFlow<List<SofaEntry>>(emptyList())

    sealed interface SurroundStatus {
        /** Nada montado ainda (ou captura desligada). */
        data object None : SurroundStatus
        /** Tocando: [hrtf] = "Modelo de cabeça", "KEMAR (MIT)" ou o nome do arquivo. */
        data class Ready(val hrtf: String) : SurroundStatus
        data class Failed(val message: String) : SurroundStatus
    }

    /** O que a captura montou no surround. */
    val surroundStatus = MutableStateFlow<SurroundStatus>(SurroundStatus.None)

    // ---- Analisador de espectro e A/B ----
    /** Preferências do analisador (salvas). */
    val analyzer = MutableStateFlow(AnalyzerPrefs())

    /** Como o Início está montado (ordem, tamanhos, o que os cartões mostram; salvo). */
    val home = MutableStateFlow(HomeLayout())

    /** Comparação A/B do EQ (não é salva). */
    val eqAb = MutableStateFlow(EqAb())

    /** Captura rodando agora (o analisador lê o espectro dela). null = parada. */
    @Volatile
    var captureLoop: CaptureLoop? = null

    /** Silenciar o som original dos apps capturados (precisa da permissão DUMP via ADB). */
    val muteOriginal = MutableStateFlow(true)

    data class MuteStatus(val message: String, val mutedPackages: List<String> = emptyList())

    /** Quais apps o modo captura processa (salvo). */
    val captureApps = MutableStateFlow(CaptureApps())

    /**
     * Apps vistos tocando (mídia/jogo) desde que o app abriu: pacote → última vez (ms).
     * Vem da leitura das sessões (precisa de DUMP). Não é salvo.
     */
    val seenPlayers = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Apps tocando agora (última leitura das sessões). */
    val playingNow = MutableStateFlow<Set<String>>(emptySet())

    val mute = MutableStateFlow(MuteStatus("Captura desligada"))

    // ---- Verificador de combinações ----
    /** Avisar quando dois efeitos ligados brigam (Ajustes; salvo). */
    val comboWarnings = MutableStateFlow(true)

    /** Avisos ignorados ou resolvidos: id → assinatura (ver Combinations.visible; salvo). */
    val ignoredCombos = MutableStateFlow<Map<String, String>>(emptyMap())

    /**
     * Quanto o limitador segura de forma contínua agora (dB, >= 0), lido da
     * redução a cada meio segundo enquanto a captura toca (ver LimiterWatch).
     */
    val limiterHeldDb = MutableStateFlow(0f)
}
