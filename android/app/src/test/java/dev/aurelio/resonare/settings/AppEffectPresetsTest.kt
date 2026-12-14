package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.DynamicBandSettings
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.SpatialBandSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.SpatialRoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prontos do app do EQ dinâmico e do EQ espacial (lista única "Prontos"). */
class AppEffectPresetsTest {

    /** Cada grupo aparece uma vez só, em sequência (a lista mostra um título por grupo). */
    private fun assertGroupsContiguous(groups: List<String>) {
        val seen = mutableListOf<String>()
        groups.forEach { g -> if (seen.lastOrNull() != g) { assertTrue("grupo $g repetido", g !in seen); seen += g } }
    }

    @Test
    fun dinamicoListaCompleta() {
        val ps = DynamicEqSettings.PRESETS
        assertEquals(12, ps.size)
        assertEquals(ps.size, ps.map { it.label }.toSet().size)
        assertEquals(listOf("Corrigir", "Realçar", "Situações"), ps.map { it.group }.distinct())
        assertGroupsContiguous(ps.map { it.group })
        // O padrão de fábrica continua o mesmo de antes.
        assertEquals("Equilibrado", DynamicEqSettings().preset()?.label)
        ps.forEach { p ->
            assertTrue(p.about.isNotBlank())
            assertTrue(p.bands.size in 1..DynamicEqSettings.MAX_BANDS)
            p.bands.forEach { b ->
                assertTrue(b.frequencyHz in DynamicBandSettings.MIN_FREQ_HZ..DynamicBandSettings.MAX_FREQ_HZ)
                assertTrue(b.q in DynamicBandSettings.MIN_Q..DynamicBandSettings.MAX_Q)
                assertTrue(b.thresholdDb in DynamicBandSettings.MIN_THRESHOLD_DB..0f)
                assertTrue(kotlin.math.abs(b.rangeDb) in 1f..DynamicBandSettings.MAX_RANGE_DB)
                assertTrue(b.attackMs in DynamicBandSettings.MIN_ATTACK_MS..DynamicBandSettings.MAX_ATTACK_MS)
                assertTrue(b.releaseMs in DynamicBandSettings.MIN_RELEASE_MS..DynamicBandSettings.MAX_RELEASE_MS)
            }
            // Sobrevive a salvar e abrir de novo: o nome continua reconhecido.
            val s = EqSettings(dynamicEq = DynamicEqSettings(enabled = true, bands = p.bands))
            assertEquals(p.label, SettingsJson.fromJson(SettingsJson.toJson(s)).dynamicEq.preset()?.label)
        }
        // Cada pronto é diferente dos outros (senão dois ganhariam o ✓ juntos).
        assertEquals(ps.size, ps.map { it.bands }.toSet().size)
    }

    @Test
    fun espacialListaCompleta() {
        val ps = SpatialEqSettings.PRESETS
        assertEquals(10, ps.size)
        assertEquals(ps.size, ps.map { it.label }.toSet().size)
        assertEquals(listOf("Música", "Voz, fone e filmes"), ps.map { it.group }.distinct())
        assertGroupsContiguous(ps.map { it.group })
        // O padrão de fábrica continua "Voz à frente", mesmo ele não sendo o primeiro da lista.
        val def = SpatialEqSettings()
        assertEquals("Voz à frente", def.preset()?.label)
        assertEquals(SpatialRoom.MEDIUM, def.room)
        ps.forEach { p ->
            assertTrue(p.about.isNotBlank())
            assertTrue(p.bands.size in 1..SpatialEqSettings.MAX_BANDS)
            p.bands.forEach { b ->
                assertTrue(b.frequencyHz in SpatialBandSettings.MIN_FREQ_HZ..SpatialBandSettings.MAX_FREQ_HZ)
                assertTrue(b.q in SpatialBandSettings.MIN_Q..SpatialBandSettings.MAX_Q)
                assertTrue(kotlin.math.abs(b.gainDb) <= SpatialBandSettings.MAX_GAIN_DB)
                assertTrue(kotlin.math.abs(b.depth) <= SpatialBandSettings.MAX_DEPTH)
                // Valores "limpos", como o mapa mostra.
                assertEquals(SpatialEqSettings.roundHz(b.frequencyHz), b.frequencyHz)
            }
            val s = EqSettings(spatialEq = SpatialEqSettings(enabled = true).withPreset(p))
            assertEquals(p.label, SettingsJson.fromJson(SettingsJson.toJson(s)).spatialEq.preset()?.label)
        }
        assertEquals(ps.size, ps.map { it.room to it.bands }.toSet().size)
    }
}
