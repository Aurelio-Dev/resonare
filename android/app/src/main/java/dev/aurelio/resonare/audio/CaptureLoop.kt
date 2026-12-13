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
import dev.aurelio.resonare.ResonareState
import dev.aurelio.resonare.settings.Impulse
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Captura o áudio dos outros apps (AudioPlaybackCapture), passa pelo núcleo
 * C++ e toca de novo num AudioTrack.
 *
 * Tudo é criado no construtor. O laço em [run] não aloca nada: lê num
 * ByteBuffer direto, processa em C++ no próprio buffer e escreve no AudioTrack.
 */
@SuppressLint("MissingPermission") // RECORD_AUDIO é verificado pela tela antes de iniciar
class CaptureLoop(context: Context, projection: MediaProjection) : Thread("ResonareCapture") {

    val sampleRate: Int
    val isFloat: Boolean
    val blockFrames: Int
    private val record: AudioRecord
    private val track: AudioTrack
    private val processor: CaptureProcessor
    private val meters = FloatArray(CaptureProcessor.METERS)
    private val buffer: ByteBuffer
    private val frameBytes: Int

    @Volatile private var running = true

    init {
        val am = context.getSystemService(AudioManager::class.java)
        sampleRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000
        blockFrames = sampleRate * BLOCK_MS / 1000

        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            // Nunca capturar o próprio Resonare (viraria microfonia).
            .excludeUid(Process.myUid())
            .build()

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

    private fun build(encoding: Int, captureConfig: AudioPlaybackCaptureConfiguration): Pair<AudioRecord, AudioTrack> {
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

    fun updateEq(settings: EqSettings) = processor.setParams(settings)

    private val impulseLock = Any()
    private var closed = false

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

    /** HRTF do surround: o .sofa inteiro, ou null (thread de fundo). */
    fun setSurroundHrtf(sofa: ByteArray?): Int = synchronized(impulseLock) {
        if (closed) return 0
        processor.setSurroundHrtf(sofa)
    }

    override fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val bytes = blockFrames * frameBytes
        try {
            record.startRecording()
            track.play()
            while (running) {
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
                // read() não mexe na posição; write() consome a partir dela.
                buffer.position(0)
                track.write(buffer, frames * frameBytes, AudioTrack.WRITE_BLOCKING)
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
        record.release()
        track.release()
        synchronized(impulseLock) {
            closed = true
            processor.close()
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
    }

    companion object {
        private const val TAG = "Resonare"
        const val CHANNELS = 2
        /** Tamanho do bloco: menor = menos latência, mais risco de falhas no som. */
        const val BLOCK_MS = 20
    }
}
