package dev.aurelio.resonare.audio

/**
 * Medidor de harmônicos da janela do simulador de válvula: quanto de cada
 * harmônico (2ª a 5ª) a válvula cria agora, com os ajustes atuais e o nível
 * que está entrando nela. Conta pura no núcleo (a mesma curva do áudio), sem
 * tocar no thread de áudio: pode chamar da interface.
 */
object TubeMeter {
    const val HARMONICS = 4

    /** dB de cada harmônico (2ª a 5ª) em relação à fundamental; -120 = nada. */
    fun harmonicsDb(settings: EqSettings, amplitude: Float): FloatArray {
        val out = FloatArray(HARMONICS) { -120f }
        nativeHarmonics(CaptureProcessor.effects(settings), amplitude.toDouble(), out)
        return out
    }

    /**
     * Medidor da janela do gravador de fita: [compressão dos picos (dB, <= 0),
     * harmônicos somados (dB em relação à fundamental; -120 = nada)].
     */
    fun tape(settings: EqSettings, amplitude: Float): FloatArray {
        val out = floatArrayOf(0f, -120f)
        nativeTape(CaptureProcessor.effects(settings), amplitude.toDouble(), out)
        return out
    }

    @JvmStatic
    private external fun nativeTape(effects: DoubleArray, amplitude: Double, out: FloatArray)

    @JvmStatic
    private external fun nativeHarmonics(effects: DoubleArray, amplitude: Double, out: FloatArray)

    init {
        System.loadLibrary("resonare_jni")
    }
}
