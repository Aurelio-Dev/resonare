package dev.aurelio.resonare.audio

/** Leitor nativo de arquivos SOFA (libmysofa), só para conferir um arquivo antes de importar. */
object SofaNative {

    /** Resultado da leitura: [status] 0 = ok (ver SofaNames.errorMessage). */
    data class Info(
        val status: Int,
        val directions: Int = 0,
        val length: Int = 0,
        val sampleRate: Double = 0.0,
        val minDistance: Double = 0.0,
        val maxDistance: Double = 0.0,
        val conventionsOk: Boolean = false,
    ) {
        val ok: Boolean get() = status == 0
    }

    fun inspect(data: ByteArray): Info {
        val v = nativeInspect(data)
        if (v.size < 7) return Info(1)
        return Info(v[0].toInt(), v[1].toInt(), v[2].toInt(), v[3], v[4], v[5], v[6] != 0.0)
    }

    /** [status, direções, amostras, taxa, distância mín., distância máx., convenções ok]. */
    @JvmStatic
    private external fun nativeInspect(data: ByteArray): DoubleArray

    init {
        System.loadLibrary("resonare_jni")
    }
}
