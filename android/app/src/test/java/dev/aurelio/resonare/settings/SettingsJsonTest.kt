package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.EqSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsJsonTest {

    private val custom = EqSettings(
        preampDb = -3.5f,
        gainsDb = listOf(4f, -2f, 0.5f, 3f, -6f),
        bass = BassSettings(enabled = true, gainDb = 9f, frequencyHz = 160f, dynamic = false),
    ).let {
        it.copy(
            crossfeed = it.crossfeed.copy(enabled = true, cutoffHz = 650f, feedDb = 9.5f),
            leveler = it.leveler.copy(enabled = true, targetDb = -20f, speedDbPerS = 8f),
            compressor = it.compressor.withPreset(CompressorSettings.PRESETS[2]).copy(enabled = true),
            limiter = it.limiter.copy(driveDb = 4f, ceilingDb = -0.5f, releaseMs = 120f),
        )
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
        assertEquals(d.gainsDb, back.gainsDb)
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
        assertEquals(EqSettings.MAX_GAIN_DB, back.gainsDb[0])
        assertEquals(-EqSettings.MAX_GAIN_DB, back.gainsDb[1])
        assertEquals(0f, back.gainsDb[2])
        assertEquals(0f, back.limiter.ceilingDb)
        assertEquals(0f, back.limiter.driveDb)
        assertEquals(1f, back.compressor.bands[0].ratio)
        assertEquals(3, back.compressor.bands.size)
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
            outputs = OutputProfiles.store(emptyMap(), bt, custom),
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
}
