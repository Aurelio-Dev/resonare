package dev.aurelio.resonare.audio

import java.nio.ByteBuffer

/**
 * Núcleo nativo usado pelo modo captura. O processamento acontece em C++ direto
 * sobre um ByteBuffer direto (sem cópia nem alocação a cada bloco).
 *
 * - [setParams] pode ser chamado de qualquer thread (ex.: a interface).
 * - [processFloat]/[processPcm16] só no thread de áudio. Devolvem o pico do
 *   sinal capturado (0 = silêncio), usado no medidor da tela.
 */
class CaptureProcessor(sampleRate: Int, channels: Int, maxFrames: Int) : AutoCloseable {

    private var handle: Long = nativeCreate(sampleRate, channels, maxFrames)

    init {
        require(handle != 0L) { "Parâmetros de áudio inválidos" }
    }

    fun setParams(settings: EqSettings) {
        val bands = settings.bands()
        val flat = DoubleArray(bands.size * 4)
        bands.forEachIndexed { i, b ->
            flat[i * 4] = b.type.ordinal.toDouble()
            flat[i * 4 + 1] = b.frequencyHz
            flat[i * 4 + 2] = b.gainDb
            flat[i * 4 + 3] = b.q
        }
        val bass = settings.bass
        val lim = settings.limiter
        nativeSetParams(
            handle, settings.enabled, settings.preampDb.toDouble(), flat,
            bass.enabled, bass.gainDb.toDouble(), bass.frequencyHz.toDouble(), bass.dynamic,
            lim.enabled, lim.driveDb.toDouble(), lim.ceilingDb.toDouble(), lim.releaseMs.toDouble(),
        )
    }

    /** Redução de ganho do limitador no último bloco, em dB (0 = nada; negativo = limitando). */
    fun limiterReductionDb(): Float = nativeLimiterReduction(handle)

    fun processFloat(buffer: ByteBuffer, frames: Int): Float = nativeProcessFloat(handle, buffer, frames)

    fun processPcm16(buffer: ByteBuffer, frames: Int): Float = nativeProcessPcm16(handle, buffer, frames)

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(sampleRate: Int, channels: Int, maxFrames: Int): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeSetParams(
        handle: Long, enabled: Boolean, preampDb: Double, bands: DoubleArray,
        bassEnabled: Boolean, bassGainDb: Double, bassFreqHz: Double, bassDynamic: Boolean,
        limiterEnabled: Boolean, limiterDriveDb: Double, limiterCeilingDb: Double, limiterReleaseMs: Double,
    )
    private external fun nativeLimiterReduction(handle: Long): Float
    private external fun nativeProcessFloat(handle: Long, buffer: ByteBuffer, frames: Int): Float
    private external fun nativeProcessPcm16(handle: Long, buffer: ByteBuffer, frames: Int): Float

    companion object {
        init {
            System.loadLibrary("resonare_jni")
        }
    }
}
