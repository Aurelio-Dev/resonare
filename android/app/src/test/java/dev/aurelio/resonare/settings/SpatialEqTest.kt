package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.SpatialBandSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.SpatialRoom
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialEqTest {

    private val custom = SpatialEqSettings(
        enabled = true,
        room = SpatialRoom.LARGE,
        bands = listOf(
            SpatialBandSettings(frequencyHz = 120f, q = 0.7f, gainDb = 2.5f, depth = -80f),
            SpatialBandSettings(enabled = false, frequencyHz = 6000f, q = 2f, gainDb = -1f, depth = 65f),
        ),
    )

    @Test
    fun salvaELeDeVolta() {
        val s = EqSettings().copy(spatialEq = custom)
        val back = SettingsJson.fromJson(SettingsJson.toJson(s))
        assertEquals(custom, back.spatialEq)
    }

    @Test
    fun arquivoAntigoFicaComOPadrao() {
        val old = SettingsJson.fromJson(JSONObject().put("enabled", true))
        assertEquals(SpatialEqSettings(), old.spatialEq)
        assertFalse(old.spatialEq.enabled)
    }

    @Test
    fun valoresForaDaFaixaSaoLimitados() {
        val o = JSONObject(
            """
            {"spatialEq": {"enabled": true, "room": "enorme", "bands": [
              {"frequencyHz": 5, "q": 50, "gainDb": 40, "depth": -400},
              {"frequencyHz": 90000, "q": 0.01, "gainDb": -40, "depth": 300}
            ]}}
            """.trimIndent(),
        )
        val s = SettingsJson.fromJson(o).spatialEq
        assertTrue(s.enabled)
        assertEquals(SpatialRoom.MEDIUM, s.room)
        assertEquals(SpatialBandSettings(true, 20f, 6f, 12f, -100f), s.bands[0])
        assertEquals(SpatialBandSettings(true, 20000f, 0.3f, -12f, 100f), s.bands[1])
    }

    @Test
    fun prontosEBandaNova() {
        val p = SpatialEqSettings.PRESETS[1]
        val s = SpatialEqSettings().withPreset(p)
        assertEquals(p, s.preset())
        assertNull(s.withBand(0, s.bands[0].copy(depth = 5f)).preset())
        // Banda nova vai para o maior buraco do mapa e começa neutra.
        val one = SpatialEqSettings(bands = listOf(SpatialBandSettings(frequencyHz = 100f)))
        val added = one.added().bands.last()
        assertTrue(added.frequencyHz > 1000f && added.frequencyHz < 2000f)
        assertEquals(0f, added.depth)
        assertEquals(0f, added.gainDb)
        var full = SpatialEqSettings(bands = emptyList())
        repeat(10) { full = full.added() }
        assertEquals(SpatialEqSettings.MAX_BANDS, full.bands.size)
        assertEquals(1000f, SpatialEqSettings.roundHz(1004f))
        assertEquals(47f, SpatialEqSettings.roundHz(47.4f))
    }
}
