package dev.aurelio.resonare.audio

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Resposta em frequência (dB) do clarity e do corte do alto-falante, com os
 * mesmos filtros do núcleo (core/src/clarity.cpp e core/src/speaker.cpp). O
 * modo sessão não tem esses efeitos; eles entram somados na curva do pré-EQ
 * do DynamicsProcessing. O que não é linear (harmônicos do "Brilho", grave
 * virtual, proteção) não dá para fazer com um EQ e fica só no modo captura.
 */
object EffectCurves {

    private const val BUTTERWORTH_Q = 0.7071067811865476
    // Butterworth de 4ª ordem = dois biquads com estes Q (como no núcleo).
    private const val Q1 = 0.5411961001461970
    private const val Q2 = 1.3065629648763766

    /** Clarity em [f]: |1 + k·H(f)|, com H o filtro de cada modo. "Brilho" = "Natural" aqui. */
    fun clarityDb(c: ClaritySettings, f: Double, fs: Double = EqCurve.SAMPLE_RATE): Double {
        if (!c.enabled || c.gainDb <= 0f) return 0.0
        val k = 10.0.pow(c.gainDb.coerceIn(0f, ClaritySettings.MAX_GAIN_DB) / 20.0) - 1
        val f0 = c.frequencyHz.toDouble().coerceIn(ClaritySettings.MIN_FREQ_HZ.toDouble(), ClaritySettings.MAX_FREQ_HZ.toDouble())
        val (re, im) = when (c.mode) {
            ClarityMode.NATURAL, ClarityMode.BRIGHT ->
                EqCurve.biquadResponse(FilterType.HIGH_PASS, f0, 0.0, BUTTERWORTH_Q, f, fs)
            ClarityMode.PRESENCE -> {
                val (ar, ai) = EqCurve.biquadResponse(FilterType.HIGH_PASS, f0 / 1.7, 0.0, BUTTERWORTH_Q, f, fs)
                val (br, bi) = EqCurve.biquadResponse(FilterType.LOW_PASS, minOf(f0 * 1.7, fs * 0.45), 0.0, BUTTERWORTH_Q, f, fs)
                (ar * br - ai * bi) to (ar * bi + ai * br)
            }
        }
        val r = 1 + k * re
        val i = k * im
        return 20 * log10(sqrt(r * r + i * i).coerceAtLeast(1e-6))
    }

    /** Corte do alto-falante em [f] (passa-alta de 4ª ordem). */
    fun speakerCutDb(s: SpeakerSettings, f: Double, fs: Double = EqCurve.SAMPLE_RATE): Double {
        if (!s.enabled) return 0.0
        val fc = s.cutoffHz.toDouble().coerceIn(SpeakerSettings.MIN_CUTOFF_HZ.toDouble(), SpeakerSettings.MAX_CUTOFF_HZ.toDouble())
        return EqCurve.biquadDb(FilterType.HIGH_PASS, fc, 0.0, Q1, f, fs) +
            EqCurve.biquadDb(FilterType.HIGH_PASS, fc, 0.0, Q2, f, fs)
    }

    /** Tudo que o modo sessão soma à curva do EQ. */
    fun sessionExtraDb(s: EqSettings, f: Double): Double = clarityDb(s.clarity, f) + speakerCutDb(s.speaker, f)
}
