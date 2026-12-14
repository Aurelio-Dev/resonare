package dev.aurelio.resonare.audio

import dev.aurelio.resonare.ResonareState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * Alimenta as telas do analisador de espectro: enquanto alguma tela que
 * mostra o espectro está visível ([acquire]/[release]), liga a gravação no
 * thread de áudio e, num thread de fundo, calcula o espectro ~30 vezes por
 * segundo. Sem ninguém olhando, nada roda (nem a gravação no áudio).
 *
 * Só existe no modo captura: no modo sessão o Android não entrega o áudio
 * ao app, então não há o que medir.
 */
object SpectrumFeed {

    const val POINTS = CaptureProcessor.SPECTRUM_POINTS
    const val MIN_HZ = 20.0
    const val MAX_HZ = 20000.0

    /** Frequência central de cada faixa (a mesma conta do núcleo). */
    val frequencies: DoubleArray = DoubleArray(POINTS) { MIN_HZ * (MAX_HZ / MIN_HZ).pow(it / (POINTS - 1.0)) }

    /**
     * Máximo de amostras por lado da forma de onda (metade do anel do tap,
     * que tem o dobro da FFT de 8192: ~170 ms a 48 kHz).
     */
    const val MAX_WAVE_FRAMES = 8192

    /** Intervalo entre quadros (~30 por segundo). */
    private const val FRAME_MS = 33L

    /**
     * Um quadro do analisador. Níveis por faixa em dB (0 dB = seno de
     * amplitude máxima; -120 = silêncio). [hasBefore]/[hasAfter] dizem se
     * aquele lado já tem leitura.
     */
    class Frame(
        val before: FloatArray,
        val after: FloatArray,
        val beforePeak: FloatArray,
        val afterPeak: FloatArray,
        /** RMS e pico (dBFS) de cada lado: esq., dir. (do som que sai do Resonare). */
        val rmsLeftDb: Float,
        val rmsRightDb: Float,
        val peakLeftDb: Float,
        val peakRightDb: Float,
        /** O mesmo do som que chega dos apps (antes do Resonare). */
        val beforeRmsLeftDb: Float,
        val beforeRmsRightDb: Float,
        val beforePeakLeftDb: Float,
        val beforePeakRightDb: Float,
        val hasBefore: Boolean,
        val hasAfter: Boolean,
        /** Conta os quadros (para quem guarda histórico saber que é novo). */
        val serial: Long,
        /** Forma de onda, se alguma tela pediu ([WaveRequest]). */
        val wave: Wave? = null,
    )

    /** Últimas amostras de cada lado (-1 a 1), a mais antiga primeiro. */
    class Wave(val left: FloatArray, val right: FloatArray, val sampleRate: Int, val after: Boolean)

    /**
     * Pedido de forma de onda de uma tela (visualizador, mini onda do Início).
     * [frames]: amostras por lado; [after]: som que sai do Resonare (true) ou
     * o que chega dos apps. Vale o pedido mais recente ainda registrado.
     */
    class WaveRequest(@Volatile var frames: Int, @Volatile var after: Boolean)

    private val waveRequests = mutableListOf<WaveRequest>()

    fun addWaveRequest(r: WaveRequest) = synchronized(waveRequests) { waveRequests += r }

    fun removeWaveRequest(r: WaveRequest) = synchronized(waveRequests) { waveRequests -= r }

    private fun currentWaveRequest(): WaveRequest? = synchronized(waveRequests) { waveRequests.lastOrNull() }

    private val _frame = MutableStateFlow<Frame?>(null)

    /** Último quadro (null = analisador parado ou sem captura). */
    val frame: StateFlow<Frame?> = _frame

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var users = 0
    private var job: Job? = null

    /** Uma tela passou a mostrar o espectro (chamar [release] ao sair). */
    fun acquire() = synchronized(lock) {
        users++
        if (users == 1) start()
    }

    fun release() = synchronized(lock) {
        if (users == 0) return
        users--
        if (users == 0) {
            job?.cancel()
            _frame.value = null
        }
    }

    private fun start() {
        val previous = job
        job = scope.launch {
            // A anterior desliga a gravação no finally: esperar para não desligar a nossa.
            previous?.cancelAndJoin()
            val out = FloatArray(CaptureProcessor.SPECTRUM_OUT)
            var waveBuf = FloatArray(0)
            var loop: CaptureLoop? = null
            var reset = true
            var last = System.nanoTime()
            var serial = 0L
            var hasBefore = false
            var hasAfter = false
            try {
                while (isActive) {
                    val l = ResonareState.captureLoop
                    if (l !== loop) {
                        loop?.setSpectrumActive(false)
                        l?.setSpectrumActive(true)
                        loop = l
                        reset = true
                        hasBefore = false
                        hasAfter = false
                        _frame.value = null
                    }
                    if (l != null) {
                        val now = System.nanoTime()
                        val dt = ((now - last) / 1e9).toFloat()
                        last = now
                        val ok = l.readSpectrum(out, dt, ResonareState.analyzer.value.speed.releaseDbPerS, reset)
                        if (ok != 0) {
                            reset = false
                            hasBefore = hasBefore || ok and 1 != 0
                            hasAfter = hasAfter || ok and 2 != 0
                            val p = POINTS
                            var wave: Wave? = null
                            currentWaveRequest()?.let { r ->
                                val n = r.frames.coerceIn(64, MAX_WAVE_FRAMES)
                                val after = r.after
                                if (waveBuf.size != 2 * n) waveBuf = FloatArray(2 * n)
                                if (l.readWave(waveBuf, n, after)) {
                                    wave = Wave(waveBuf.copyOfRange(0, n), waveBuf.copyOfRange(n, 2 * n), l.sampleRate, after)
                                }
                            }
                            _frame.value = Frame(
                                before = out.copyOfRange(0, p),
                                after = out.copyOfRange(p, 2 * p),
                                beforePeak = out.copyOfRange(2 * p, 3 * p),
                                afterPeak = out.copyOfRange(3 * p, 4 * p),
                                rmsLeftDb = out[4 * p + 4],
                                rmsRightDb = out[4 * p + 5],
                                peakLeftDb = out[4 * p + 6],
                                peakRightDb = out[4 * p + 7],
                                beforeRmsLeftDb = out[4 * p],
                                beforeRmsRightDb = out[4 * p + 1],
                                beforePeakLeftDb = out[4 * p + 2],
                                beforePeakRightDb = out[4 * p + 3],
                                hasBefore = hasBefore,
                                hasAfter = hasAfter,
                                serial = ++serial,
                                wave = wave,
                            )
                        }
                    }
                    delay(FRAME_MS)
                }
            } finally {
                loop?.setSpectrumActive(false)
            }
        }
    }
}
