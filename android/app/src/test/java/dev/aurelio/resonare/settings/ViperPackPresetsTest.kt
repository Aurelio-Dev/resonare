package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.TubeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prontos do app do pacote Viper (válvula, extensão, FET e reverb). */
class ViperPackPresetsTest {

    private fun <T> check(labels: List<String>, groups: List<String>, values: List<T>, count: Int) {
        assertEquals(count, labels.size)
        assertEquals(labels.size, labels.toSet().size)
        // Um título por grupo: cada grupo aparece em sequência.
        val seen = mutableListOf<String>()
        groups.forEach { g -> if (seen.lastOrNull() != g) { assertTrue("grupo $g repetido", g !in seen); seen += g } }
        // Cada pronto é diferente dos outros (senão dois ganhariam o ✓ juntos).
        assertEquals(values.size, values.toSet().size)
        assertEquals("Do Viper", groups.last())
    }

    @Test
    fun valvula() {
        val ps = TubeSettings.PRESETS
        check(ps.map { it.label }, ps.map { it.group }, ps.map { it.value }, 8)
        assertEquals("Quente", TubeSettings().preset()?.label)
        assertEquals("Clássico do Viper", TubeSettings.VIPER_CLASSIC.preset()?.label)
        ps.forEach { p ->
            val s = EqSettings(tube = p.value.copy(enabled = true))
            assertEquals(p.label, SettingsJson.fromJson(SettingsJson.toJson(s)).tube.preset()?.label)
        }
    }

    @Test
    fun extensao() {
        val ps = SpectrumExtensionSettings.PRESETS
        check(ps.map { it.label }, ps.map { it.group }, ps.map { it.value }, 5)
        assertEquals("Streaming e MP3", SpectrumExtensionSettings().preset()?.label)
        ps.forEach { p ->
            val s = EqSettings(spectrumExtension = p.value.copy(enabled = true))
            assertEquals(p.label, SettingsJson.fromJson(SettingsJson.toJson(s)).spectrumExtension.preset()?.label)
        }
    }

    @Test
    fun fet() {
        val ps = FetCompressorSettings.PRESETS
        check(ps.map { it.label }, ps.map { it.group }, ps.map { it.value }, 8)
        assertEquals("Com pegada", FetCompressorSettings().preset()?.label)
        ps.forEach { p ->
            assertTrue(p.value.effectiveRatio() in FetCompressorSettings.RATIOS)
            val s = EqSettings(fetCompressor = p.value.copy(enabled = true))
            assertEquals(p.label, SettingsJson.fromJson(SettingsJson.toJson(s)).fetCompressor.preset()?.label)
        }
        // "Tudo": razão máxima e joelho automático largo.
        val all = FetCompressorSettings(allButtons = true)
        assertEquals(FetCompressorSettings.MAX_RATIO, all.effectiveRatio())
        // Ganho automático: metade da redução parada com o pico em 0 dBFS.
        val d = FetCompressorSettings(thresholdDb = -20f, ratio = 4f, autoKnee = false, kneeDb = 0f)
        assertEquals(7.5f, d.effectiveMakeupDb(), 0.01f)
    }

    @Test
    fun reverb() {
        val ps = ReverbSettings.PRESETS
        check(ps.map { it.label }, ps.map { it.group }, ps.map { it.value }, 10)
        assertEquals("Sala média", ReverbSettings().preset()?.label)
        ps.forEach { p ->
            val s = EqSettings(reverb = p.value.copy(enabled = true))
            assertEquals(p.label, SettingsJson.fromJson(SettingsJson.toJson(s)).reverb.preset()?.label)
        }
        // Sala maior = cauda mais longa.
        assertTrue(ReverbSettings.decaySeconds(0.9f) > ReverbSettings.decaySeconds(0.3f))
    }
}
