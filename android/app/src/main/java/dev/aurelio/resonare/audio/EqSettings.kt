package dev.aurelio.resonare.audio

/**
 * Ajustes do protótipo: um EQ gráfico de 5 bandas + pré-amplificação.
 * A mesma configuração alimenta o modo sessão (DynamicsProcessing) e o
 * modo captura (núcleo C++).
 */
data class EqSettings(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val gainsDb: List<Float> = List(BANDS.size) { 0f },
) {
    fun bands(): List<EqBand> = BANDS.mapIndexed { i, def ->
        EqBand(def.type, def.frequencyHz, gainsDb.getOrElse(i) { 0f }.toDouble(), def.q)
    }

    fun withGain(index: Int, db: Float) = copy(gainsDb = gainsDb.toMutableList().also { it[index] = db })

    data class BandDef(val label: String, val type: FilterType, val frequencyHz: Double, val q: Double)

    companion object {
        val BANDS = listOf(
            BandDef("60 Hz", FilterType.LOW_SHELF, 60.0, 0.7071),
            BandDef("230 Hz", FilterType.PEAKING, 230.0, 1.0),
            BandDef("910 Hz", FilterType.PEAKING, 910.0, 1.0),
            BandDef("3,6 kHz", FilterType.PEAKING, 3600.0, 1.0),
            BandDef("14 kHz", FilterType.HIGH_SHELF, 14000.0, 0.7071),
        )
        const val MAX_GAIN_DB = 12f
    }
}
