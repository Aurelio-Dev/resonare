package dev.aurelio.resonare.audio

/**
 * Acesso ao núcleo DSP em C++ (core/). Usado pelo modo de captura,
 * em que o próprio app processa o áudio (veja docs/ARCHITECTURE.md).
 */
class NativeEngine(sampleRate: Int, channels: Int) : AutoCloseable {

    private var handle: Long = nativeCreate(sampleRate, channels)

    init {
        require(handle != 0L) { "Parâmetros de áudio inválidos" }
    }

    fun setPreampDb(db: Double) = nativeSetPreamp(handle, db)

    fun setBands(bands: List<EqBand>) {
        nativeSetBands(handle, EqBand.flatten(bands))
    }

    /** Processa áudio float intercalado no próprio array. */
    fun process(buffer: FloatArray, frames: Int) = nativeProcess(handle, buffer, frames)

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(sampleRate: Int, channels: Int): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeSetPreamp(handle: Long, db: Double)
    private external fun nativeSetBands(handle: Long, bands: DoubleArray)
    private external fun nativeProcess(handle: Long, buffer: FloatArray, frames: Int)
    private external fun nativeVersion(): String

    companion object {
        init {
            System.loadLibrary("resonare_jni")
        }

        fun version(): String = NativeEngine(48_000, 2).use { it.nativeVersion() }
    }
}
