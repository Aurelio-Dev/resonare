package dev.aurelio.resonare.audio

/** A ordem precisa bater com resonare_filter_type em core/include/resonare/resonare.h. */
enum class FilterType { PEAKING, LOW_SHELF, HIGH_SHELF, LOW_PASS, HIGH_PASS }

data class EqBand(
    val type: FilterType = FilterType.PEAKING,
    val frequencyHz: Double,
    val gainDb: Double = 0.0,
    val q: Double = 0.7071,
    /** Canais em que o filtro age (bit 0 = esquerda, bit 1 = direita). 0 = todos. */
    val channelMask: Int = 0,
) {
    companion object {
        const val LEFT = 1
        const val RIGHT = 2

        /** Achata para o núcleo: [tipo, freq, ganho, q, máscara] por banda. */
        fun flatten(bands: List<EqBand>): DoubleArray {
            val flat = DoubleArray(bands.size * STRIDE)
            bands.forEachIndexed { i, b ->
                flat[i * STRIDE] = b.type.ordinal.toDouble()
                flat[i * STRIDE + 1] = b.frequencyHz
                flat[i * STRIDE + 2] = b.gainDb
                flat[i * STRIDE + 3] = b.q
                flat[i * STRIDE + 4] = b.channelMask.toDouble()
            }
            return flat
        }

        const val STRIDE = 5
    }
}
