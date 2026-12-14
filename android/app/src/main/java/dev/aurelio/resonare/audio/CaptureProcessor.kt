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
        val flat = EqBand.flatten(settings.bands())
        nativeSetParams(handle, settings.enabled, settings.totalPreampDb().toDouble(), flat, effects(settings))
    }

    /**
     * Troca a resposta ao impulso do convolver (null tira). Prepara a IR no
     * thread que chama: chamar fora do thread principal e do de áudio.
     * Devolve 0 (ok) ou o código de erro do núcleo.
     */
    fun setImpulse(samples: FloatArray?, frames: Int, channels: Int, sampleRate: Int): Int =
        nativeSetImpulse(handle, samples, frames, channels, sampleRate)

    /**
     * Geometria do surround virtual (fonte, ângulo, distância, sala). Monta a
     * IR no thread que chama: chamar fora do thread principal e do de áudio.
     * Devolve 0 (ok) ou o código de erro do núcleo (-4 = sem HRTF carregada).
     */
    fun setSurroundDesign(s: SurroundSettings): Int = nativeSetSurroundDesign(
        handle, s.source.core, s.angleDeg.toDouble(), s.distanceM.toDouble(), s.roomSize.toDouble(), s.reverb.toDouble(),
    )

    /**
     * Sala virtual do "longe" do EQ espacial. Monta a IR no thread que chama
     * (alguns ms): chamar fora do thread principal e do de áudio. Repetir a
     * mesma sala não refaz nada. Devolve 0 (ok) ou o código de erro do núcleo.
     */
    fun setSpatialRoom(room: SpatialRoom): Int = nativeSetSpatialRoom(handle, room.core)

    /**
     * Troca a HRTF medida (o arquivo .sofa inteiro; null tira). Mesmas regras
     * de thread de [setSurroundDesign]. Devolve 0, 10 + erro de leitura do
     * SOFA (ver SofaNames.errorMessage) ou o código negativo do núcleo.
     */
    fun setSurroundHrtf(sofa: ByteArray?): Int = nativeSetSurroundHrtf(handle, sofa)

    /**
     * Medidores do último bloco, em [out] (tamanho [METERS]): redução do
     * limitador, ganho do nivelador, redução de cada banda do compressor,
     * redução da proteção do alto-falante (dB), correlação estéreo (-1 a 1)
     * ganho de cada banda do EQ dinâmico (dB), volume medido (LUFS),
     * atividade do diálogo e medidores do modo jogo. Não aloca: chamar no
     * thread de áudio logo depois do process.
     */
    fun readMeters(out: FloatArray) = nativeMeters(handle, out)

    /** Liga/desliga a gravação do analisador de espectro (custo zero desligado). Qualquer thread. */
    fun setSpectrumActive(on: Boolean) = nativeSpectrumActive(handle, on)

    /**
     * Espectro de antes e de depois do processamento, em [out] (tamanho
     * [SPECTRUM_OUT]; ver SpectrumFeed). Faz a FFT: chamar num thread de
     * fundo, nunca no de áudio, e um thread por vez. Devolve 1 (antes) + 2
     * (depois) para o que foi atualizado; 0 = sem dados novos.
     */
    fun readSpectrum(out: FloatArray, dtSeconds: Float, releaseDbPerS: Float, reset: Boolean): Int =
        nativeSpectrumRead(handle, out, dtSeconds, releaseDbPerS, reset)

    /**
     * Forma de onda para o visualizador: as últimas [frames] amostras de cada
     * lado, de antes ([after] = false) ou de depois do processamento, em
     * [out] (2 * frames: esquerdo, depois direito). Só com o analisador ligado
     * ([setSpectrumActive]). Thread de fundo. Devolve false sem dados novos.
     */
    fun readWave(out: FloatArray, frames: Int, after: Boolean): Boolean = nativeWaveRead(handle, out, frames, after) != 0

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
        handle: Long, enabled: Boolean, preampDb: Double, bands: DoubleArray, effects: DoubleArray,
    )
    private external fun nativeSetImpulse(
        handle: Long, samples: FloatArray?, frames: Int, channels: Int, sampleRate: Int,
    ): Int
    private external fun nativeSetSurroundDesign(
        handle: Long, source: Int, angle: Double, distance: Double, roomSize: Double, reverb: Double,
    ): Int
    private external fun nativeSetSurroundHrtf(handle: Long, sofa: ByteArray?): Int
    private external fun nativeSetSpatialRoom(handle: Long, room: Int): Int
    private external fun nativeMeters(handle: Long, out: FloatArray)
    private external fun nativeSpectrumActive(handle: Long, on: Boolean)
    private external fun nativeSpectrumRead(handle: Long, out: FloatArray, dt: Float, releaseDbPerS: Float, reset: Boolean): Int
    private external fun nativeWaveRead(handle: Long, out: FloatArray, frames: Int, after: Boolean): Int
    private external fun nativeProcessFloat(handle: Long, buffer: ByteBuffer, frames: Int): Float
    private external fun nativeProcessPcm16(handle: Long, buffer: ByteBuffer, frames: Int): Float

    companion object {
        /** Bandas da saturação na curva no núcleo (EqSaturation::kMaxBands). */
        const val SATURATION_BANDS = 16

        /**
         * Medidores: [0] limitador, [1] nivelador, [2..4] compressor (graves,
         * médios, agudos), [5] alto-falante, [6] correlação estéreo, [7..14]
         * ganho de cada banda do EQ dinâmico, [15] volume medido pelo
         * nivelador (LUFS), [16] atividade do realce de diálogo (0 a 1),
         * [17..19] modo jogo: passos, graves, sons baixos (dB), [20] pico na
         * entrada da válvula (linear), [21] corte detectado pela extensão de
         * espectro (Hz, 0 = nenhum), [22] onde ela começa (Hz), [23..25]
         * compressor FET: redução (dB), picos de entrada e saída (dBFS), [26]
         * pico na entrada do gravador de fita (linear), [27..42] harmônicos
         * criados por cada banda da saturação na curva (dBFS, -100 = nada; na
         * ordem de [EqSettings.saturatedBands]).
         */
        const val METERS = 27 + SATURATION_BANDS

        /** Primeiro medidor da saturação na curva. */
        const val SATURATION_METER = 27

        /** Faixas do analisador de espectro (kSpectrumPoints no C++): 1/24 de oitava de 20 Hz a 20 kHz. */
        const val SPECTRUM_POINTS = 240

        /** Tamanho do vetor de [readSpectrum]: 4 curvas de [SPECTRUM_POINTS] + 8 níveis. */
        const val SPECTRUM_OUT = 4 * SPECTRUM_POINTS + 8

        /** Bandas do EQ dinâmico no núcleo (DynamicEq::kMaxBands). */
        const val DYNAMIC_BANDS = 8

        /** Bandas do EQ espacial no núcleo (SpatialEq::kMaxBands). */
        const val SPATIAL_BANDS = 6

        private fun Boolean.d() = if (this) 1.0 else 0.0

        /**
         * Ajustes dos efeitos num vetor só, na ordem que o C++ espera
         * (enum Effect em capture_processor.cpp). Mudar os dois juntos.
         */
        fun effects(s: EqSettings): DoubleArray {
            val b = s.bass
            val l = s.limiter
            val x = s.crossfeed
            val v = s.leveler
            val c = s.compressor
            val out = mutableListOf(
                b.enabled.d(), b.gainDb.toDouble(), b.frequencyHz.toDouble(), b.dynamic.d(),
                l.enabled.d(), l.driveDb.toDouble(), l.ceilingDb.toDouble(), l.releaseMs.toDouble(),
                x.enabled.d(), x.cutoffHz.toDouble(), x.feedDb.toDouble(),
                v.enabled.d(), v.targetDb.toDouble(), v.maxGainDb.toDouble(), v.speedDbPerS.toDouble(),
                c.enabled.d(), c.lowCrossoverHz.toDouble(), c.highCrossoverHz.toDouble(),
                c.attackMs.toDouble(), c.releaseMs.toDouble(),
            )
            for (i in 0 until 3) {
                val band = c.bands.getOrElse(i) { CompressorBandSettings(ratio = 1f) }
                out += listOf(band.thresholdDb.toDouble(), band.ratio.toDouble(), band.gainDb.toDouble())
            }
            val k = s.clarity
            out += listOf(k.enabled.d(), k.mode.ordinal.toDouble(), k.gainDb.toDouble(), k.frequencyHz.toDouble())
            val sp = s.speaker
            out += listOf(sp.enabled.d(), sp.cutoffHz.toDouble(), sp.virtualBass.toDouble(), sp.protect.d())
            out += listOf(s.output.volumeDb.toDouble(), s.output.balance.toDouble())
            val cv = s.convolver
            out += listOf(cv.enabled.d(), cv.mix.toDouble(), cv.gainDb.toDouble(), cv.crossChannel.toDouble())
            val su = s.surround
            out += listOf(su.enabled.d(), su.mix.toDouble(), su.gainDb.toDouble())
            val st = s.stereoImage
            out += listOf(
                st.enabled.d(), st.lowWidth / 100.0, st.midWidth / 100.0, st.highWidth / 100.0,
                st.lowCrossoverHz.toDouble(), st.highCrossoverHz.toDouble(),
            )
            val pb = s.psychoBass
            out += listOf(pb.enabled.d(), pb.cutoffHz.toDouble(), pb.intensity.toDouble(), pb.harmonics.toDouble(), pb.originalLevel.toDouble())
            val de = s.dynamicEq
            val bands = de.bands.take(DYNAMIC_BANDS)
            out += listOf(de.enabled.d(), bands.size.toDouble())
            for (i in 0 until DYNAMIC_BANDS) {
                val b = bands.getOrNull(i) ?: DynamicBandSettings(enabled = false)
                out += listOf(
                    b.enabled.d(), b.type.ordinal.toDouble(), b.frequencyHz.toDouble(), b.q.toDouble(),
                    b.thresholdDb.toDouble(), b.rangeDb.toDouble(), b.attackMs.toDouble(), b.releaseMs.toDouble(), b.below.d(),
                )
            }
            out += if (v.window == LevelerWindow.CONSTANT) 0.0 else 1.0
            val dl = s.dialogue
            out += listOf(dl.enabled.d(), dl.amount.toDouble(), dl.background.toDouble(), dl.adaptive.d())
            val g = s.gameMode
            out += listOf(g.enabled.d(), g.footsteps.toDouble(), g.boom.toDouble(), g.quiet.toDouble(), g.spatial.toDouble())
            val se = s.spatialEq
            val sb = se.bands.take(SPATIAL_BANDS)
            out += listOf(se.enabled.d(), sb.size.toDouble())
            for (i in 0 until SPATIAL_BANDS) {
                val b = sb.getOrNull(i) ?: SpatialBandSettings(enabled = false)
                out += listOf(
                    b.enabled.d(), b.frequencyHz.toDouble(), b.q.toDouble(), b.gainDb.toDouble(),
                    b.depth / SpatialBandSettings.MAX_DEPTH.toDouble(),
                )
            }
            val t = s.tube
            out += listOf(t.enabled.d(), t.drive.toDouble(), t.character.ordinal.toDouble(), t.mix.toDouble(), t.bias.toDouble(), t.toneDb.toDouble(), t.autoGain.d())
            val e = s.spectrumExtension
            out += listOf(e.enabled.d(), e.autoStart.d(), e.startHz.toDouble(), e.intensity.toDouble(), e.harmonics.toDouble(), e.smooth.toDouble())
            val f = s.fetCompressor
            out += listOf(
                f.enabled.d(), f.thresholdDb.toDouble(), f.ratio.toDouble(), f.allButtons.d(), f.kneeDb.toDouble(), f.autoKnee.d(),
                f.attackMs.toDouble(), f.autoAttack.d(), f.releaseMs.toDouble(), f.autoRelease.d(), f.makeupDb.toDouble(), f.autoGain.d(),
                f.detection.ordinal.toDouble(), f.noClip.d(), f.mix.toDouble(),
            )
            val r = s.reverb
            out += listOf(
                r.enabled.d(), r.roomSize.toDouble(), r.amount.toDouble(), r.damping.toDouble(), r.width.toDouble(),
                r.preDelayMs.toDouble(), r.dry.toDouble(), r.lowCutHz.toDouble(), r.highCutHz.toDouble(),
            )
            out += listOf(t.density.toDouble(), t.air.toDouble())
            val tp = s.tape
            out += listOf(
                tp.enabled.d(), tp.drive.toDouble(), tp.speed.ordinal.toDouble(), tp.mix.toDouble(), tp.bump.toDouble(),
                tp.treble.toDouble(), tp.wow.toDouble(), tp.hiss.toDouble(), tp.autoGain.d(),
            )
            val es = s.eqSaturation
            val sat = s.saturatedBands().take(SATURATION_BANDS)
            out += listOf(
                sat.isNotEmpty().d(), sat.size.toDouble(), es.dose.toDouble(), es.mix.toDouble(), es.autoGain.d(),
                es.oversampling.toDouble(), es.character.toDouble(), es.beforeGain.d(),
            )
            for (i in 0 until SATURATION_BANDS) {
                val b = sat.getOrNull(i)
                if (b == null) {
                    out += listOf(0.0, 1000.0, 1.0, 0.0, 0.0, 0.0)
                } else {
                    // Corte de 24 dB/oitava: a faixa é a do filtro de 12 (mesma frequência).
                    out += listOf(
                        b.type.ordinal.toDouble(), b.frequencyHz.toDouble(), b.q.toDouble(), b.gainDb.toDouble(),
                        b.saturation.toDouble(), b.saturationKind.ordinal.toDouble(),
                    )
                }
            }
            return out.toDoubleArray()
        }

        init {
            System.loadLibrary("resonare_jni")
        }
    }
}
