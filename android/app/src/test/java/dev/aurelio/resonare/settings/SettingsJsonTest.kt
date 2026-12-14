package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.OutputSettings
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.SurroundSource
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.DynamicBandSettings
import dev.aurelio.resonare.audio.DynamicBandType
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.StereoImageSettings
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.FetDetection
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.TubeCharacter
import dev.aurelio.resonare.audio.TubeSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsJsonTest {

    private val custom = EqSettings(
        preampDb = -3.5f,
        graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(4f, -2f, 0.5f, 3f, -6f)),
        bass = BassSettings(enabled = true, gainDb = 9f, frequencyHz = 160f, dynamic = false),
    ).let {
        it.copy(
            crossfeed = it.crossfeed.copy(enabled = true, cutoffHz = 650f, feedDb = 9.5f),
            leveler = it.leveler.copy(enabled = true, targetDb = -20f, speedDbPerS = 8f),
            compressor = it.compressor.withPreset(CompressorSettings.PRESETS[2]).copy(enabled = true),
            limiter = it.limiter.copy(driveDb = 4f, ceilingDb = -0.5f, releaseMs = 120f),
            clarity = ClaritySettings(enabled = true, mode = ClarityMode.PRESENCE, gainDb = 7.5f, frequencyHz = 3200f),
            speaker = SpeakerSettings(enabled = true, cutoffHz = 220f, virtualBass = 0.8f, protect = false, onlySpeaker = false),
            output = OutputSettings(volumeDb = -4.5f, balance = -0.25f),
            surround = SurroundSettings(
                enabled = true, source = SurroundSource.FILE, sofaName = "Minha HRTF.sofa", angleDeg = 45f,
                distanceM = 3.5f, roomSize = 0.8f, reverb = 0.1f, mix = 0.7f, gainDb = -2f, onlyHeadphones = false,
            ),
            stereoImage = StereoImageSettings(true, 20f, 130f, 165f, 150f, 6000f),
            psychoBass = PsychoBassSettings(true, 140f, 0.65f, 5, 0.25f),
            tube = TubeSettings(true, 0.7f, TubeCharacter.GRITTY, 0.6f, -0.3f, 2.5f, false),
            spectrumExtension = SpectrumExtensionSettings(true, false, 9000f, 0.45f, 4, 0.2f),
            fetCompressor = FetCompressorSettings(
                true, -27f, 8f, true, 4f, false, 0.3f, true, 300f, false, 2.5f, false, FetDetection.RMS, false, 0.6f,
            ),
            reverb = ReverbSettings(true, 0.8f, 0.3f, 0.2f, 0.7f, 35f, 0.9f, 150f, 9000f),
            dynamicEq = DynamicEqSettings(
                enabled = true,
                bands = listOf(
                    DynamicBandSettings(type = DynamicBandType.HIGH_SHELF, frequencyHz = 9000f, thresholdDb = -40f, rangeDb = -9f),
                    DynamicBandSettings(
                        enabled = false, type = DynamicBandType.LOW_SHELF, frequencyHz = 80f, q = 0.7f,
                        thresholdDb = -35f, rangeDb = 4.5f, attackMs = 40f, releaseMs = 900f, below = true,
                    ),
                ),
            ),
        )
    }

    @Test
    fun stereoPsychoDynamicDefaultsAndClamping() {
        // Arquivo antigo (sem os efeitos novos): padrão, desligados.
        val old = SettingsJson.fromJson(JSONObject("""{"bass": {"enabled": true}}"""))
        assertEquals(StereoImageSettings(), old.stereoImage)
        assertEquals(PsychoBassSettings(), old.psychoBass)
        assertEquals(DynamicEqSettings(), old.dynamicEq)
        assertFalse(old.stereoImage.enabled || old.psychoBass.enabled || old.dynamicEq.enabled)

        val o = JSONObject(
            """{
              "stereoImage": {"enabled": true, "lowWidth": -5, "midWidth": 400, "lowCrossoverHz": 10, "highCrossoverHz": 50000},
              "psychoBass": {"enabled": true, "cutoffHz": 5, "intensity": 3, "harmonics": 9, "originalLevel": -1},
              "dynamicEq": {"enabled": true, "bands": [
                {"type": "nada", "frequencyHz": 5, "q": 50, "thresholdDb": -90, "rangeDb": 40, "attackMs": 0, "releaseMs": 9999},
                "lixo",
                {"type": "highShelf"}
              ]}
            }""",
        )
        val s = SettingsJson.fromJson(o)
        assertEquals(StereoImageSettings(true, 0f, 200f, 150f, 60f, 10000f), s.stereoImage)
        assertEquals(PsychoBassSettings(true, 40f, 1f, 5, 0f), s.psychoBass)
        assertEquals(2, s.dynamicEq.bands.size)
        val b = s.dynamicEq.bands[0]
        assertEquals(DynamicBandType.PEAK, b.type)
        assertEquals(20f, b.frequencyHz)
        assertEquals(10f, b.q)
        assertEquals(-60f, b.thresholdDb)
        assertEquals(18f, b.rangeDb)
        assertEquals(0.5f, b.attackMs)
        assertEquals(2000f, b.releaseMs)
        assertEquals(DynamicBandType.HIGH_SHELF, s.dynamicEq.bands[1].type)

        // Lista vazia de bandas continua vazia (o usuário apagou todas).
        val empty = SettingsJson.fromJson(JSONObject("""{"dynamicEq": {"enabled": true, "bands": []}}"""))
        assertEquals(0, empty.dynamicEq.bands.size)
    }

    @Test
    fun stereoPsychoDynamicModelHelpers() {
        val st = StereoImageSettings().withPreset(StereoImageSettings.PRESETS[0])
        assertEquals("Grave no centro", st.preset()?.label)
        // Largura mexe em médios e agudos, mantendo a diferença entre eles.
        val wide = StereoImageSettings(midWidth = 140f, highWidth = 150f).withWidth(180f)
        assertEquals(180f, wide.midWidth)
        assertEquals(190f, wide.highWidth)
        assertEquals(200f, StereoImageSettings(midWidth = 140f, highWidth = 150f).withWidth(195f).highWidth)
        assertEquals(null, wide.preset())

        assertEquals("Fone", PsychoBassSettings().withPreset(PsychoBassSettings.PRESETS[0]).preset()?.label)

        var d = DynamicEqSettings(bands = emptyList())
        repeat(DynamicEqSettings.MAX_BANDS + 3) { d = d.added() }
        assertEquals(DynamicEqSettings.MAX_BANDS, d.bands.size)
        assertEquals("Equilibrado", DynamicEqSettings().preset()?.label)
        assertEquals(null, DynamicEqSettings().removeAt(0).preset())
    }

    @Test
    fun surroundFileWithoutNameFallsBackToSimple() {
        val o = JSONObject("""{"surround": {"enabled": true, "source": "file", "angleDeg": 200, "reverb": -1}}""")
        val s = SettingsJson.fromJson(o).surround
        assertEquals(SurroundSource.SIMPLE, s.source)
        assertEquals(SurroundSettings.MAX_ANGLE, s.angleDeg)
        assertEquals(0f, s.reverb)
        assertEquals(true, s.enabled)
        assertEquals(true, s.onlyHeadphones)
    }

    @Test
    fun surroundPausesOnPhoneSpeaker() {
        val e = EqSettings(surround = SurroundSettings(enabled = true))
        assertFalse(e.forOutput(outputIsSpeaker = true).surround.enabled)
        assertEquals(true, e.forOutput(outputIsSpeaker = false).surround.enabled)
        assertEquals(true, e.forOutput(outputIsSpeaker = null).surround.enabled)
        val always = EqSettings(surround = SurroundSettings(enabled = true, onlyHeadphones = false))
        assertEquals(true, always.forOutput(outputIsSpeaker = true).surround.enabled)
    }

    @Test
    fun roundTripKeepsEverything() {
        val back = SettingsJson.fromJson(JSONObject(SettingsJson.toJson(custom).toString()))
        assertEquals(custom, back)
    }

    @Test
    fun masterSwitchComesFromOutside() {
        val back = SettingsJson.fromJson(SettingsJson.toJson(custom), enabled = false)
        assertFalse(back.enabled)
        assertEquals(custom, back.copy(enabled = true))
    }

    @Test
    fun missingFieldsFallBackToDefaults() {
        val partial = JSONObject("""{"preampDb": 2, "bass": {"enabled": true}}""")
        val back = SettingsJson.fromJson(partial)
        val d = EqSettings()
        assertEquals(2f, back.preampDb)
        assertEquals(true, back.bass.enabled)
        assertEquals(d.bass.gainDb, back.bass.gainDb)
        assertEquals(d.graphic, back.graphic)
        assertEquals(d.parametric, back.parametric)
        assertEquals(d.compressor, back.compressor)
        assertEquals(d.limiter, back.limiter)
    }

    @Test
    fun nullOrEmptyIsDefault() {
        assertEquals(EqSettings(), SettingsJson.fromJson(null))
        assertEquals(EqSettings(), SettingsJson.fromJson(JSONObject()))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val bad = JSONObject(
            """{"preampDb": 99, "eq": [{"gainDb": 40}, {"gainDb": -40}],
               "limiter": {"ceilingDb": 5, "driveDb": -3},
               "compressor": {"bands": [{"ratio": 0.2}]}}""",
        )
        val back = SettingsJson.fromJson(bad)
        assertEquals(SettingsJson.PREAMP_MAX_DB, back.preampDb)
        assertEquals(EqSettings.MAX_GAIN_DB, back.graphic.gainsDb[0])
        assertEquals(-EqSettings.MAX_GAIN_DB, back.graphic.gainsDb[1])
        assertEquals(0f, back.graphic.gainsDb[2])
        assertEquals(0f, back.limiter.ceilingDb)
        assertEquals(0f, back.limiter.driveDb)
        assertEquals(1f, back.compressor.bands[0].ratio)
        assertEquals(3, back.compressor.bands.size)
    }

    @Test
    fun newEffectsClampedAndOldFilesGetDefaults() {
        val bad = JSONObject(
            """{"clarity": {"enabled": true, "mode": "laser", "gainDb": 40, "frequencyHz": 50},
               "speaker": {"enabled": true, "cutoffHz": 5000, "virtualBass": 3},
               "output": {"volumeDb": -99, "balance": 7}}""",
        )
        val back = SettingsJson.fromJson(bad)
        assertEquals(ClarityMode.NATURAL, back.clarity.mode)
        assertEquals(ClaritySettings.MAX_GAIN_DB, back.clarity.gainDb)
        assertEquals(ClaritySettings.MIN_FREQ_HZ, back.clarity.frequencyHz)
        assertEquals(SpeakerSettings.MAX_CUTOFF_HZ, back.speaker.cutoffHz)
        assertEquals(1f, back.speaker.virtualBass)
        assertEquals(OutputSettings.MIN_VOLUME_DB, back.output.volumeDb)
        assertEquals(1f, back.output.balance)
        // Arquivo de uma versão anterior (sem os campos novos): tudo no padrão.
        val old = SettingsJson.fromJson(JSONObject("""{"preampDb": 1, "bass": {"enabled": true}}"""))
        assertEquals(ClaritySettings(), old.clarity)
        assertEquals(SpeakerSettings(), old.speaker)
        assertEquals(OutputSettings(), old.output)
        assertEquals(TubeSettings(), old.tube)
        assertEquals(SpectrumExtensionSettings(), old.spectrumExtension)
        assertEquals(FetCompressorSettings(), old.fetCompressor)
        assertEquals(ReverbSettings(), old.reverb)
    }

    @Test
    fun viperPackClampedAndUnknownNames() {
        val bad = JSONObject(
            """{"tube": {"enabled": true, "drive": 3, "character": "laser", "toneDb": 40},
               "spectrumExtension": {"enabled": true, "startHz": 50000, "harmonics": 9, "intensity": -1},
               "fetCompressor": {"enabled": true, "thresholdDb": -200, "ratio": 0.2, "attackMs": 0, "releaseMs": 99999, "detection": "x"},
               "reverb": {"enabled": true, "roomSize": 5, "preDelayMs": 500, "lowCutHz": 1, "highCutHz": 1}}""",
        )
        val b = SettingsJson.fromJson(bad)
        assertEquals(1f, b.tube.drive)
        assertEquals(TubeCharacter.WARM, b.tube.character)
        assertEquals(TubeSettings.MAX_TONE_DB, b.tube.toneDb)
        assertEquals(SpectrumExtensionSettings.MAX_START_HZ, b.spectrumExtension.startHz)
        assertEquals(SpectrumExtensionSettings.MAX_HARMONICS, b.spectrumExtension.harmonics)
        assertEquals(0f, b.spectrumExtension.intensity)
        assertEquals(FetCompressorSettings.MIN_THRESHOLD_DB, b.fetCompressor.thresholdDb)
        assertEquals(1f, b.fetCompressor.ratio)
        assertEquals(FetCompressorSettings.MIN_ATTACK_MS, b.fetCompressor.attackMs)
        assertEquals(FetCompressorSettings.MAX_RELEASE_MS, b.fetCompressor.releaseMs)
        assertEquals(FetDetection.BALANCED, b.fetCompressor.detection)
        assertEquals(1f, b.reverb.roomSize)
        assertEquals(ReverbSettings.MAX_PRE_DELAY_MS, b.reverb.preDelayMs)
        assertEquals(ReverbSettings.MIN_LOW_CUT_HZ, b.reverb.lowCutHz)
        assertEquals(ReverbSettings.MIN_HIGH_CUT_HZ, b.reverb.highCutHz)
    }

    @Test
    fun speakerOptimizationOnlyOnSpeaker() {
        val s = EqSettings(speaker = SpeakerSettings(enabled = true))
        assertEquals(true, s.forOutput(true).speaker.enabled)
        assertEquals(false, s.forOutput(false).speaker.enabled)
        assertEquals(true, s.forOutput(null).speaker.enabled)
        val always = s.copy(speaker = s.speaker.copy(onlySpeaker = false))
        assertEquals(true, always.forOutput(false).speaker.enabled)
    }

    @Test
    fun balanceGains() {
        val (l, r) = OutputSettings(volumeDb = -2f, balance = 0.5f).channelGainsDb()
        assertEquals(-2f - 6.0206f, l, 0.01f)
        assertEquals(-2f, r, 0.001f)
        val (l2, r2) = OutputSettings(balance = -1f).channelGainsDb()
        assertEquals(0f, l2, 0.001f)
        assertEquals(-100f, r2, 0.001f)
    }

    @Test
    fun wrongTypesDoNotCrash() {
        val bad = JSONObject("""{"preampDb": "alto", "eq": "nada", "bass": 3}""")
        assertEquals(EqSettings(), SettingsJson.fromJson(bad))
    }

    @Test
    fun savedStateRoundTrip() {
        val presets = Presets.save(emptyList(), "Rock", custom) { "id-1" }
        val bt = OutputDevice("bt:AA:BB", "QCY AilyBuds Pro", OutputKind.BLUETOOTH)
        val state = SavedState(
            master = false,
            current = custom.copy(enabled = false),
            sessionMode = false,
            muteOriginal = false,
            profilesEnabled = false,
            presets = presets,
            outputs = OutputProfiles.store(emptyMap(), bt, ContentMode.CUSTOM, custom),
            contentMode = ContentMode.VIDEO,
            contentSounds = mapOf(ContentMode.GAME to ContentProfiles.template(ContentMode.GAME)),
            contentAuto = true,
            appRules = mapOf("com.google.android.youtube" to ContentMode.MUSIC, "com.whatsapp" to null),
        )
        val back = SavedState.fromJson(JSONObject(state.toJson().toString()))
        assertEquals(state, back)
    }

    @Test
    fun savedStateSkipsBrokenEntries() {
        val json = JSONObject(
            """{"presets": [{"id": "", "name": "x"}, {"id": "a", "name": "  "}, {"id": "b", "name": "Ok"},
                            {"id": "b", "name": "Dup"}],
                "outputs": [{"key": ""}, {"key": "speaker", "kind": "???"}]}""",
        )
        val back = SavedState.fromJson(json)
        assertEquals(listOf("Ok"), back.presets.map { it.name })
        assertEquals(setOf("speaker"), back.outputs.keys)
        assertEquals(OutputKind.OTHER, back.outputs["speaker"]!!.device.kind)
        assertEquals(true, back.master)
    }

    /** Ajustes salvos pelo app 0.7.0 (formato 1): EQ de 5 bandas como lista. */
    private val v1 = JSONObject(
        """{"version": 1, "preampDb": -1.5,
           "eq": [{"frequencyHz": 60, "gainDb": 5}, {"frequencyHz": 230, "gainDb": 2},
                  {"frequencyHz": 910, "gainDb": -1}, {"frequencyHz": 3600, "gainDb": 1.5},
                  {"frequencyHz": 14000, "gainDb": 4}],
           "bass": {"enabled": true, "gainDb": 7}}""",
    )

    @Test
    fun format1MigratesToClassicLayoutWithSameFilters() {
        val back = SettingsJson.fromJson(v1)
        assertEquals(EqMode.GRAPHIC, back.eqMode)
        assertEquals(GraphicLayout.CLASSIC_5, back.graphic.layout)
        assertEquals(listOf(5f, 2f, -1f, 1.5f, 4f), back.graphic.gainsDb)
        assertEquals(-1.5f, back.preampDb)
        assertEquals(7f, back.bass.gainDb)
        // Os filtros que vão para o núcleo são os mesmos da 0.7.0 (shelf em 60 Hz e 14 kHz).
        val bands = back.bands()
        assertEquals(FilterType.LOW_SHELF, bands[0].type)
        assertEquals(60.0, bands[0].frequencyHz, 0.0)
        assertEquals(5.0, bands[0].gainDb, 0.0)
        assertEquals(FilterType.HIGH_SHELF, bands[4].type)
        // E salvar de novo (formato 2) não perde nada.
        assertEquals(back, SettingsJson.fromJson(JSONObject(SettingsJson.toJson(back).toString())))
    }

    @Test
    fun format1InsideSavedStateMigratesPresetsAndProfiles() {
        val saved = JSONObject(
            """{"format": "resonare-settings", "version": 1, "master": true, "current": $v1,
               "presets": [{"id": "p1", "name": "V", "settings": $v1}],
               "outputs": [{"key": "speaker", "name": "Alto-falante", "kind": "SPEAKER", "settings": $v1}]}""",
        )
        val st = SavedState.fromJson(saved)
        val speaker = st.outputs.getValue("speaker").sound(ContentMode.CUSTOM)!!
        listOf(st.current, st.presets.single().settings, speaker).forEach {
            assertEquals(GraphicLayout.CLASSIC_5, it.graphic.layout)
            assertEquals(5f, it.graphic.gainsDb[0])
        }
    }

    @Test
    fun parametricRoundTrip() {
        val s = EqSettings(
            eqMode = EqMode.PARAMETRIC,
            graphic = GraphicEq(GraphicLayout.BANDS_31, List(31) { (it % 7 - 3).toFloat() }),
            parametric = ParametricEq(
                listOf(
                    ParametricBand(type = FilterType.HIGH_PASS, frequencyHz = 30f, q = 0.7f),
                    ParametricBand(frequencyHz = 3150f, gainDb = -4.5f, q = 6f),
                    ParametricBand(enabled = false, type = FilterType.HIGH_SHELF, frequencyHz = 9000f, gainDb = 3f, q = 0.7f),
                ),
            ),
        )
        val back = SettingsJson.fromJson(JSONObject(SettingsJson.toJson(s).toString()))
        assertEquals(s, back)
        // A banda desligada fica guardada, mas não vai para o núcleo.
        assertEquals(2, back.bands().size)
    }

    @Test
    fun parametricOutOfRangeAndUnknownStuff() {
        val o = JSONObject(
            """{"eq": {"mode": "parametric", "graphic": {"layout": "64", "bands": [{"gainDb": 3}]},
               "parametric": [{"type": "peaking", "frequencyHz": 5, "gainDb": 90, "q": 99},
                              {"type": "notch", "frequencyHz": 1000}]}}""",
        )
        val back = SettingsJson.fromJson(o)
        assertEquals(EqMode.PARAMETRIC, back.eqMode)
        // Disposição que não existe: cai na padrão, sem quebrar.
        assertEquals(GraphicLayout.DEFAULT, back.graphic.layout)
        assertEquals(3f, back.graphic.gainsDb[0])
        val b = back.parametric.bands.single() // tipo desconhecido fica de fora
        assertEquals(ParametricEq.MIN_FREQ_HZ, b.frequencyHz)
        assertEquals(ParametricEq.MAX_GAIN_DB, b.gainDb)
        assertEquals(ParametricEq.MAX_Q, b.q)
    }

    @Test
    fun correctionRoundTrip() {
        val c = HeadphoneCorrection(
            enabled = false, name = "QCY T13", source = "AutoEQ · medição Regan Cipher", preampDb = -5.5f,
            filters = listOf(
                ParametricBand(type = FilterType.LOW_SHELF, frequencyHz = 105f, gainDb = 6.7f, q = 0.7f),
            ),
        )
        val s = custom.copy(correction = c)
        assertEquals(s, SettingsJson.fromJson(JSONObject(SettingsJson.toJson(s).toString())))
        // Sem correção, nada é gravado (arquivo de versão antiga continua igual).
        assertFalse(SettingsJson.toJson(custom).has("correction"))
    }
}
