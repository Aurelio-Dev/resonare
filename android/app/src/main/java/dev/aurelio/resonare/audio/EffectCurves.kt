package dev.aurelio.resonare.audio

import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Resposta em frequência (dB) do clarity, do corte do alto-falante e da parte
 * fixa do realce de diálogo e do modo jogo, com os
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

    /**
     * Realce de diálogo no modo sessão: o realce da voz (passa-faixa em
     * 2,5 kHz somado ao sinal, como no núcleo) fixo, como se a voz estivesse
     * sempre presente. Sem detecção e sem abaixar o fundo (o Android não deixa
     * separar centro e lados ali).
     */
    fun dialogueDb(d: DialogueSettings, f: Double, fs: Double = EqCurve.SAMPLE_RATE): Double {
        if (!d.enabled || d.amount <= 0f) return 0.0
        val k = 10.0.pow(DialogueSettings.MAX_BOOST_DB * d.amount.coerceIn(0f, 1f) / 20.0) - 1
        val (re, im) = bandPass(DialogueSettings.PRESENCE_HZ, DialogueSettings.PRESENCE_Q, f, fs)
        val r = 1 + k * re
        val i = k * im
        return 20 * log10(sqrt(r * r + i * i).coerceAtLeast(1e-6))
    }

    /**
     * Modo jogo no modo sessão: só a parte fixa. As três faixas do núcleo
     * (cruzamentos LR4 em 200 Hz e 1,5 kHz) com os agudos em +3 dB x passos e
     * os graves em -3 dB x explosões (no lugar do compressor, que não existe
     * ali). Transientes, sons baixos e posição ficam só no modo captura.
     */
    fun gameDb(g: GameModeSettings, f: Double, fs: Double = EqCurve.SAMPLE_RATE): Double {
        if (!g.enabled) return 0.0
        val gLow = 10.0.pow(-GameModeSettings.SESSION_BOOM_CUT_DB * g.boom.coerceIn(0f, 1f) / 20.0)
        val gHigh = 10.0.pow(GameModeSettings.FOOTSTEP_STATIC_DB * g.footsteps.coerceIn(0f, 1f) / 20.0)
        if (gLow == 1.0 && gHigh == 1.0) return 0.0
        val lpL = sq(EqCurve.biquadResponse(FilterType.LOW_PASS, GameModeSettings.LOW_CROSSOVER_HZ, 0.0, BUTTERWORTH_Q, f, fs))
        val hpL = sq(EqCurve.biquadResponse(FilterType.HIGH_PASS, GameModeSettings.LOW_CROSSOVER_HZ, 0.0, BUTTERWORTH_Q, f, fs))
        val lpH = sq(EqCurve.biquadResponse(FilterType.LOW_PASS, GameModeSettings.HIGH_CROSSOVER_HZ, 0.0, BUTTERWORTH_Q, f, fs))
        val hpH = sq(EqCurve.biquadResponse(FilterType.HIGH_PASS, GameModeSettings.HIGH_CROSSOVER_HZ, 0.0, BUTTERWORTH_Q, f, fs))
        // graves · passa-tudo(1,5 kHz) + resto · (médios + agudos · ganho); passa-tudo = LR4 baixa + alta.
        val apH = add(lpH, hpH)
        val low = scale(mul(lpL, apH), gLow)
        val rest = mul(hpL, add(lpH, scale(hpH, gHigh)))
        val (re, im) = add(low, rest)
        return 20 * log10(sqrt(re * re + im * im).coerceAtLeast(1e-6))
    }

    /** Tudo que o modo sessão soma à curva do EQ. */
    fun sessionExtraDb(s: EqSettings, f: Double): Double =
        clarityDb(s.clarity, f) + speakerCutDb(s.speaker, f) + dialogueDb(s.dialogue, f) + gameDb(s.gameMode, f)

    // Passa-faixa do RBJ com ganho 1 no centro (como DialogueEnhancer::bandPass no núcleo).
    private fun bandPass(f0: Double, q: Double, f: Double, fs: Double): Pair<Double, Double> {
        val w0 = 2 * Math.PI * minOf(f0, fs * 0.45) / fs
        val alpha = sin(w0) / (2 * q)
        val a0 = 1 + alpha
        val b0 = alpha / a0
        val b2 = -alpha / a0
        val a1 = -2 * cos(w0) / a0
        val a2 = (1 - alpha) / a0
        val w = 2 * Math.PI * f.coerceAtMost(fs * 0.4999) / fs
        val nr = b0 + b2 * cos(2 * w)
        val ni = -(b2 * sin(2 * w))
        val dr = 1 + a1 * cos(w) + a2 * cos(2 * w)
        val di = -(a1 * sin(w) + a2 * sin(2 * w))
        val den = dr * dr + di * di
        return ((nr * dr + ni * di) / den) to ((ni * dr - nr * di) / den)
    }

    private fun mul(a: Pair<Double, Double>, b: Pair<Double, Double>) =
        (a.first * b.first - a.second * b.second) to (a.first * b.second + a.second * b.first)

    private fun add(a: Pair<Double, Double>, b: Pair<Double, Double>) = (a.first + b.first) to (a.second + b.second)

    private fun scale(a: Pair<Double, Double>, k: Double) = (a.first * k) to (a.second * k)

    private fun sq(a: Pair<Double, Double>) = mul(a, a)
}
