package dev.aurelio.resonare.audio

/** A ordem precisa bater com resonare_filter_type em core/include/resonare/resonare.h. */
enum class FilterType { PEAKING, LOW_SHELF, HIGH_SHELF, LOW_PASS, HIGH_PASS }

data class EqBand(
    val type: FilterType = FilterType.PEAKING,
    val frequencyHz: Double,
    val gainDb: Double = 0.0,
    val q: Double = 0.7071,
)
