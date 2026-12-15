package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.Assistant
import dev.aurelio.resonare.audio.AssistantGoal
import dev.aurelio.resonare.audio.AssistantStrength
import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.ComboContext
import dev.aurelio.resonare.audio.ComboPart
import dev.aurelio.resonare.audio.Combinations
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.DialogueSettings
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.GameModeSettings
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.StereoImageSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.TapeSettings
import dev.aurelio.resonare.audio.TubeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Assistente guiado: todo plano sai sem brigas entre os efeitos que ele liga. */
class AssistantTest {

    /** Quase tudo ligado ao mesmo tempo (o pior caso). */
    private val busy = EqSettings(
        bass = BassSettings(enabled = true),
        psychoBass = PsychoBassSettings(enabled = true),
        clarity = ClaritySettings(enabled = true, mode = ClarityMode.BRIGHT),
        spectrumExtension = SpectrumExtensionSettings(enabled = true),
        tube = TubeSettings(enabled = true),
        tape = TapeSettings(enabled = true),
        dialogue = DialogueSettings(enabled = true),
        gameMode = GameModeSettings(enabled = true),
        dynamicEq = DynamicEqSettings(enabled = true, bands = DynamicEqSettings.PRESETS.first { it.label == "Fone cansativo" }.bands),
        compressor = CompressorSettings(enabled = true),
        fetCompressor = FetCompressorSettings(enabled = true),
        leveler = LevelerSettings(enabled = true),
        convolver = ConvolverSettings(enabled = true),
        surround = SurroundSettings(enabled = true),
        reverb = ReverbSettings(enabled = true),
        crossfeed = CrossfeedSettings(enabled = true),
        stereoImage = StereoImageSettings(enabled = true, midWidth = 160f, highWidth = 160f),
        spatialEq = SpatialEqSettings(enabled = true, bands = SpatialEqSettings.PRESETS.first().bands),
    )

    private fun allPlans(current: EqSettings) = AssistantGoal.entries.flatMap { g ->
        AssistantStrength.entries.flatMap { s -> listOf(false, true).map { sp -> Assistant.plan(g, s, sp, current) } }
    }

    @Test
    fun `no padrão de fábrica nenhum plano deixa combinação`() {
        allPlans(EqSettings()).forEach { p ->
            assertEquals("${p.goal}/${p.strength}/alto-falante=${p.onSpeaker}", emptyList<String>(), p.remaining.map { it.id })
            assertTrue("${p.goal} sem passos", p.turnOn.isNotEmpty())
            // No padrão quase nada está ligado: só desliga o que estiver.
            p.turnOff.forEach { assertTrue(it.part.isOn(EqSettings())) }
        }
    }

    @Test
    fun `com tudo ligado o plano desliga o que briga`() {
        allPlans(busy).forEach { p ->
            val name = "${p.goal}/${p.strength}/alto-falante=${p.onSpeaker}"
            val after = Assistant.apply(p, busy)
            val left = Combinations.check(after, ComboContext(capture = true, onSpeaker = p.onSpeaker))
            assertEquals(name, p.remaining.map { it.id }, left.map { it.id })
            // O que fica não toca no que o plano liga (ou é do EQ, que ele não mexe, ou da folga).
            val mine = p.turnOn.map { it.part }.toSet()
            left.forEach { c ->
                assertTrue("$name: ${c.id} ${c.parts}", c.id == "pouca-folga" || c.parts.none { it in mine } ||
                    c.parts.any { it == ComboPart.EQ || it == ComboPart.EQ_SATURATION })
            }
            p.turnOff.forEach { assertTrue("$name desliga ${it.part} que já estava desligado", it.part.isOn(busy)) }
            p.steps.forEach { assertTrue("$name: ${it.part} sem porquê", it.why.isNotBlank()) }
            assertEquals("$name: parte repetida", p.steps.size, p.steps.map { it.part }.toSet().size)
        }
    }

    @Test
    fun `pular todos os passos não muda nada`() {
        val p = Assistant.plan(AssistantGoal.MOVIE_NIGHT, AssistantStrength.MEDIUM, false, busy)
        assertEquals(busy, Assistant.apply(p, busy, p.steps.indices.toSet()))
    }

    @Test
    fun `pular um passo deixa aquele efeito como estava`() {
        val p = Assistant.plan(AssistantGoal.MOVIE_NIGHT, AssistantStrength.MEDIUM, false, EqSettings())
        val i = p.steps.indexOfFirst { it.part == ComboPart.SURROUND }
        assertTrue(i >= 0)
        val after = Assistant.apply(p, EqSettings(), setOf(i))
        assertFalse(after.surround.enabled)
        assertTrue(after.dialogue.enabled)
    }

    @Test
    fun `assistente não mexe no EQ nem na correção do fone`() {
        val eq = busy.copy(preampDb = -3f)
        allPlans(eq).forEach { p ->
            val after = Assistant.apply(p, eq)
            assertEquals(eq.preampDb, after.preampDb)
            assertEquals(eq.userBands(), after.userBands())
            assertEquals(eq.correction, after.correction)
        }
    }

    @Test
    fun `mais grave no fone cabe antes do limitador`() {
        AssistantStrength.entries.forEach { s ->
            val p = Assistant.plan(AssistantGoal.MORE_BASS, s, false, EqSettings())
            val after = Assistant.apply(p, EqSettings())
            assertTrue(after.bass.enabled && after.limiter.enabled)
            assertTrue("$s: ${Combinations.peakBoost(after).db}", Combinations.peakBoost(after).db <= Combinations.HEADROOM_DB)
        }
    }

    @Test
    fun `fone estridente desliga a extensão e fica sem brigas`() {
        val p = Assistant.plan(AssistantGoal.HARSH, AssistantStrength.MEDIUM, false, busy)
        val after = Assistant.apply(p, busy)
        assertFalse(after.spectrumExtension.enabled)
        assertTrue(after.dynamicEq.enabled)
    }
}
