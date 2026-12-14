package dev.aurelio.resonare.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.os.Process
import android.util.Log
import android.content.pm.PackageManager
import dev.aurelio.resonare.ResonareState
import dev.aurelio.resonare.settings.CaptureApps
import dev.aurelio.resonare.settings.CaptureAppsMode
import dev.aurelio.resonare.settings.Impulse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/**
 * Captura o áudio dos outros apps (AudioPlaybackCapture), passa pelo núcleo
 * C++ e toca de novo num AudioTrack.
 *
 * Tudo é criado no construtor. O laço em [run] não aloca nada: lê num
 * ByteBuffer direto, processa em C++ no próprio buffer e escreve no AudioTrack.
 */
@SuppressLint("MissingPermission") // RECORD_AUDIO é verificado pela tela antes de iniciar
class CaptureLoop(context: Context, private val projection: MediaProjection) : Thread("ResonareCapture") {

    private val packageManager = context.packageManager

    val sampleRate: Int
    val isFloat: Boolean
    val blockFrames: Int
    private val lowBlockFrames: Int
    /** Trocado pelo próprio laço quando muda a escolha de apps ([setApps]). */
    @Volatile private var record: AudioRecord
    private val nextRecord = AtomicReference<AudioRecord?>(null)
    private val track: AudioTrack
    private val processor: CaptureProcessor
    private val meters = FloatArray(CaptureProcessor.METERS)
    private val buffer: ByteBuffer
    private val frameBytes: Int

    @Volatile private var running = true

    /** Modo jogo com baixa latência ligado (lido pelo laço a cada bloco). */
    @Volatile private var lowLatencyWanted = false

    init {
        val am = context.getSystemService(AudioManager::class.java)
        sampleRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000
        blockFrames = sampleRate * BLOCK_MS / 1000
        lowBlockFrames = sampleRate * LOW_BLOCK_MS / 1000

        val captureConfig = captureConfig(ResonareState.captureApps.value)

        // Tenta float (melhor para o DSP); se o aparelho não aceitar, cai para 16 bits.
        var pair = runCatching { build(AudioFormat.ENCODING_PCM_FLOAT, captureConfig) }.getOrNull()
        if (pair == null) pair = build(AudioFormat.ENCODING_PCM_16BIT, captureConfig)
        record = pair.first
        track = pair.second
        isFloat = record.audioFormat == AudioFormat.ENCODING_PCM_FLOAT
        frameBytes = CHANNELS * if (isFloat) 4 else 2

        processor = CaptureProcessor(sampleRate, CHANNELS, blockFrames)
        buffer = ByteBuffer.allocateDirect(blockFrames * frameBytes).order(ByteOrder.nativeOrder())
    }

    /** Quais sons capturar: mídia, jogo e desconhecido, dos apps escolhidos. */
    private fun captureConfig(apps: CaptureApps): AudioPlaybackCaptureConfiguration {
        val b = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
        val me = Process.myUid()
        val uids = apps.marked.mapNotNull(::uidOf).filter { it != me }.toSet()
        when (apps.mode) {
            CaptureAppsMode.ONLY -> {
                // Sem nenhum app marcado: casa só com o próprio Resonare, que não
                // deixa capturar a saída dele, ou seja, não captura nada.
                if (uids.isEmpty()) b.addMatchingUid(me) else uids.forEach { b.addMatchingUid(it) }
            }
            else -> {
                // Nunca capturar o próprio Resonare (viraria microfonia).
                b.excludeUid(me)
                if (apps.mode == CaptureAppsMode.EXCEPT) uids.forEach { b.excludeUid(it) }
            }
        }
        return b.build()
    }

    private fun uidOf(pkg: String): Int? = try {
        packageManager.getApplicationInfo(pkg, 0).uid
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun buildRecord(encoding: Int, captureConfig: AudioPlaybackCaptureConfiguration): AudioRecord {
        val bytesPerFrame = CHANNELS * if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val inFormat = AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minIn = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_STEREO, encoding)
        val rec = AudioRecord.Builder()
            .setAudioFormat(inFormat)
            .setBufferSizeInBytes(maxOf(minIn, blockFrames * bytesPerFrame * 2))
            .setAudioPlaybackCaptureConfig(captureConfig)
            .build()
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            error("AudioRecord não inicializou (encoding $encoding)")
        }
        return rec
    }

    private fun build(encoding: Int, captureConfig: AudioPlaybackCaptureConfiguration): Pair<AudioRecord, AudioTrack> {
        val bytesPerFrame = CHANNELS * if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val rec = buildRecord(encoding, captureConfig)
        val outFormat = AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            // Ninguém (nem nós) captura o áudio processado.
            .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
            .build()
        val minOut = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, encoding)
        val trk = try {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(outFormat)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(maxOf(minOut, blockFrames * bytesPerFrame * 2))
                .build()
        } catch (e: Exception) {
            rec.release()
            throw e
        }
        if (trk.state != AudioTrack.STATE_INITIALIZED) {
            rec.release()
            trk.release()
            error("AudioTrack não inicializou (encoding $encoding)")
        }
        return rec to trk
    }

    /**
     * Troca os apps capturados sem parar o resto (efeitos, IR, surround ficam
     * carregados). Monta a captura nova aqui (thread de fundo) e o laço troca
     * na próxima volta. Devolve false se o Android recusou.
     */
    fun setApps(apps: CaptureApps): Boolean {
        val rec = try {
            buildRecord(if (isFloat) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT, captureConfig(apps))
        } catch (e: Exception) {
            Log.e(TAG, "Não consegui trocar os apps da captura", e)
            return false
        }
        if (!running) {
            rec.release()
            return false
        }
        nextRecord.getAndSet(rec)?.release()
        Log.i(TAG, "Apps da captura: ${apps.mode.id} ${apps.marked.sorted()}")
        return true
    }

    /** No thread de áudio: passa a ler da captura nova. */
    private fun swapRecord(rec: AudioRecord) {
        val old = record
        runCatching { old.stop() }
        old.release()
        record = rec
        try {
            rec.startRecording()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "A captura nova não começou", e)
        }
    }

    fun updateEq(settings: EqSettings) {
        processor.setParams(settings)
        lowLatencyWanted = settings.enabled && settings.gameMode.enabled && settings.gameMode.lowLatency
    }

    private val impulseLock = Any()
    private val spectrumLock = Any()
    private var closed = false

    /** Analisador de espectro: liga a gravação no thread de áudio (só com a tela aberta). */
    fun setSpectrumActive(on: Boolean) = synchronized(spectrumLock) {
        if (!closed) processor.setSpectrumActive(on)
    }

    /** Lê o espectro (thread de fundo; ver CaptureProcessor.readSpectrum). 0 = nada (ou captura fechada). */
    fun readSpectrum(out: FloatArray, dtSeconds: Float, releaseDbPerS: Float, reset: Boolean): Int =
        synchronized(spectrumLock) {
            if (closed) 0 else processor.readSpectrum(out, dtSeconds, releaseDbPerS, reset)
        }

    /** Forma de onda para o visualizador (thread de fundo; ver CaptureProcessor.readWave). */
    fun readWave(out: FloatArray, frames: Int, after: Boolean): Boolean =
        synchronized(spectrumLock) {
            !closed && processor.readWave(out, frames, after)
        }

    /**
     * Troca a IR do convolver (null tira). Prepara no thread que chama: usar
     * um thread de fundo. Devolve 0 (ok) ou o código de erro do núcleo.
     */
    fun setImpulse(impulse: Impulse?): Int = synchronized(impulseLock) {
        if (closed) return 0
        if (impulse == null) processor.setImpulse(null, 0, 0, 0)
        else processor.setImpulse(impulse.samples, impulse.frames, impulse.channels, impulse.sampleRate)
    }

    /** Geometria do surround (thread de fundo; ver CaptureProcessor.setSurroundDesign). */
    fun setSurroundDesign(s: SurroundSettings): Int = synchronized(impulseLock) {
        if (closed) return 0
        processor.setSurroundDesign(s)
    }

    /** Sala do "longe" do EQ espacial (thread de fundo; ver CaptureProcessor.setSpatialRoom). */
    fun setSpatialRoom(room: SpatialRoom): Int = synchronized(impulseLock) {
        if (closed) return 0
        processor.setSpatialRoom(room)
    }

    /** HRTF do surround: o .sofa inteiro, ou null (thread de fundo). */
    fun setSurroundHrtf(sofa: ByteArray?): Int = synchronized(impulseLock) {
        if (closed) return 0
        processor.setSurroundHrtf(sofa)
    }

    /**
     * Baixa latência (modo jogo): blocos de [LOW_BLOCK_MS] e buffer de saída
     * pequeno, que cresce sozinho um bloco a cada falha (underrun) até parar
     * de falhar. A escrita não espera: se a saída estiver cheia (atrasada), o
     * excesso é descartado, para o atraso não ir se acumulando.
     */
    private var low = false
    private var lowTarget = 0
    private var lastUnderruns = 0

    private fun setLowLatency(on: Boolean) {
        low = on
        val capacity = track.bufferCapacityInFrames
        if (on) {
            lowTarget = track.setBufferSizeInFrames(minOf(capacity, lowBlockFrames * LOW_START_BLOCKS)).takeIf { it > 0 }
                ?: capacity
            lastUnderruns = track.underrunCount
            // Joga fora o que já estava esperando na captura (era o atraso do modo normal).
            buffer.clear()
            var guard = 0
            while (guard++ < 64 && record.read(buffer, blockFrames * frameBytes, AudioRecord.READ_NON_BLOCKING) > 0) buffer.clear()
        } else {
            track.setBufferSizeInFrames(capacity)
        }
        publishLatency()
    }

    private fun publishLatency() {
        val chunk = if (low) lowBlockFrames else blockFrames
        val out = if (low) lowTarget else track.bufferSizeInFrames
        ResonareState.captureLatencyMs = (out + chunk) * 1000f / sampleRate
        ResonareState.lowLatencyActive = low
    }

    override fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        try {
            record.startRecording()
            track.play()
            publishLatency()
            while (running) {
                nextRecord.getAndSet(null)?.let(::swapRecord)
                if (lowLatencyWanted != low) setLowLatency(lowLatencyWanted)
                val bytes = (if (low) lowBlockFrames else blockFrames) * frameBytes
                buffer.clear()
                val n = record.read(buffer, bytes, AudioRecord.READ_BLOCKING)
                if (n < 0) {
                    Log.e(TAG, "Erro na leitura da captura: $n")
                    ResonareState.capture.value = ResonareState.CaptureStatus.Failed("Erro na captura ($n)")
                    break
                }
                if (n == 0) continue
                val frames = n / frameBytes
                ResonareState.inputPeak =
                    if (isFloat) processor.processFloat(buffer, frames) else processor.processPcm16(buffer, frames)
                processor.readMeters(meters)
                ResonareState.limiterReductionDb = meters[0]
                ResonareState.levelerGainDb = meters[1]
                ResonareState.compressorLowDb = meters[2]
                ResonareState.compressorMidDb = meters[3]
                ResonareState.compressorHighDb = meters[4]
                ResonareState.speakerProtectionDb = meters[5]
                ResonareState.stereoCorrelation = meters[6]
                for (b in 0 until CaptureProcessor.DYNAMIC_BANDS) ResonareState.dynamicEqGainDb[b] = meters[7 + b]
                ResonareState.levelerLoudnessLufs = meters[15]
                ResonareState.dialogueActivity = meters[16]
                ResonareState.gameFootstepDb = meters[17]
                ResonareState.gameBoomDb = meters[18]
                ResonareState.gameQuietDb = meters[19]
                ResonareState.tubeInputPeak = meters[20]
                ResonareState.spectrumCutoffHz = meters[21]
                ResonareState.spectrumStartHz = meters[22]
                ResonareState.fetReductionDb = meters[23]
                ResonareState.fetInputDb = meters[24]
                ResonareState.fetOutputDb = meters[25]
                ResonareState.tapeInputPeak = meters[26]
                for (b in 0 until CaptureProcessor.SATURATION_BANDS) {
                    ResonareState.eqSaturationDb[b] = meters[CaptureProcessor.SATURATION_METER + b]
                }
                // read() não mexe na posição; write() consome a partir dela.
                buffer.position(0)
                if (low) {
                    val underruns = track.underrunCount
                    if (underruns > lastUnderruns && lowTarget < track.bufferCapacityInFrames) {
                        lowTarget = track.setBufferSizeInFrames(minOf(track.bufferCapacityInFrames, lowTarget + lowBlockFrames))
                            .takeIf { it > 0 } ?: lowTarget
                        publishLatency()
                    }
                    lastUnderruns = underruns
                    track.write(buffer, frames * frameBytes, AudioTrack.WRITE_NON_BLOCKING)
                } else {
                    track.write(buffer, frames * frameBytes, AudioTrack.WRITE_BLOCKING)
                }
            }
        } catch (e: IllegalStateException) {
            if (running) Log.e(TAG, "Captura interrompida", e)
        }
    }

    /** Para o laço e libera tudo. Chamar fora do thread de áudio. */
    fun shutdown() {
        running = false
        runCatching { record.stop() } // destrava o read() bloqueante
        runCatching { track.pause(); track.flush() }
        join(1000)
        nextRecord.getAndSet(null)?.release()
        record.release()
        track.release()
        synchronized(impulseLock) {
            synchronized(spectrumLock) {
                closed = true
                processor.close()
            }
        }
        ResonareState.inputPeak = 0f
        ResonareState.limiterReductionDb = 0f
        ResonareState.levelerGainDb = 0f
        ResonareState.compressorLowDb = 0f
        ResonareState.compressorMidDb = 0f
        ResonareState.compressorHighDb = 0f
        ResonareState.speakerProtectionDb = 0f
        ResonareState.stereoCorrelation = 1f
        ResonareState.dynamicEqGainDb.fill(0f)
        ResonareState.levelerLoudnessLufs = -70f
        ResonareState.dialogueActivity = 0f
        ResonareState.gameFootstepDb = 0f
        ResonareState.gameBoomDb = 0f
        ResonareState.gameQuietDb = 0f
        ResonareState.tubeInputPeak = 0f
        ResonareState.spectrumCutoffHz = 0f
        ResonareState.spectrumStartHz = 0f
        ResonareState.fetReductionDb = 0f
        ResonareState.fetInputDb = -100f
        ResonareState.fetOutputDb = -100f
        ResonareState.tapeInputPeak = 0f
        ResonareState.eqSaturationDb.fill(-100f)
        ResonareState.captureLatencyMs = 0f
        ResonareState.lowLatencyActive = false
    }

    companion object {
        private const val TAG = "Resonare"
        const val CHANNELS = 2
        /** Tamanho do bloco: menor = menos latência, mais risco de falhas no som. */
        const val BLOCK_MS = 20
        /** Bloco no modo jogo com baixa latência. */
        const val LOW_BLOCK_MS = 5
        /** Buffer de saída inicial na baixa latência, em blocos de [LOW_BLOCK_MS]. */
        const val LOW_START_BLOCKS = 3
    }
}
