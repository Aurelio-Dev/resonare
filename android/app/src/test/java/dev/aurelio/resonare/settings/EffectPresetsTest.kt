package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.LevelerWindow
import dev.aurelio.resonare.audio.SpatialRoom
import dev.aurelio.resonare.audio.SurroundSource
import dev.aurelio.resonare.audio.TapeSpeed
import dev.aurelio.resonare.audio.TubeCharacter
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectPresetsTest {

    private var next = 0
    private val ids = { "id-${next++}" }

    /** Todos os efeitos fora do padrão (e ligados), mais EQ e volume mexidos. */
    private val custom = EqSettings().let { d ->
        d.copy(
            graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(4f, 1f, 0f, 1f, 3f)),
            preampDb = -3f,
            bass = d.bass.copy(enabled = true, gainDb = 7f, frequencyHz = 90f, dynamic = false),
            psychoBass = d.psychoBass.copy(enabled = true, cutoffHz = 120f, intensity = 0.35f, harmonics = 3),
            clarity = d.clarity.copy(enabled = true, mode = ClarityMode.PRESENCE, gainDb = 4f),
            dialogue = d.dialogue.copy(enabled = true, amount = 0.8f, adaptive = false),
            gameMode = d.gameMode.copy(enabled = true, footsteps = 0.9f, lowLatency = true),
            dynamicEq = d.dynamicEq.copy(enabled = true, bands = DynamicEqSettings.PRESETS.last().bands),
            compressor = d.compressor.withPreset(CompressorSettings.PRESETS.last()).copy(enabled = true, lowCrossoverHz = 250f),
            leveler = d.leveler.copy(enabled = true, targetDb = -18f, window = LevelerWindow.CONSTANT),
            limiter = d.limiter.copy(enabled = true, ceilingDb = -2f, driveDb = 3f),
            convolver = d.convolver.copy(enabled = true, irName = "Sala.irs", mix = 0.6f),
            surround = d.surround.copy(enabled = true, source = SurroundSource.KEMAR, angleDeg = 45f),
            crossfeed = d.crossfeed.copy(enabled = true, cutoffHz = 650f, feedDb = 6f),
            stereoImage = d.stereoImage.copy(enabled = true, midWidth = 120f, lowWidth = 50f),
            spatialEq = d.spatialEq.copy(enabled = true, room = SpatialRoom.LARGE),
            speaker = d.speaker.copy(enabled = true, cutoffHz = 200f, protect = false),
            output = d.output.copy(volumeDb = -4f, balance = 0.2f),
            tube = d.tube.copy(enabled = true, drive = 0.7f, character = TubeCharacter.GRITTY),
            spectrumExtension = d.spectrumExtension.copy(enabled = true, autoStart = false, startHz = 9000f),
            fetCompressor = d.fetCompressor.copy(enabled = true, thresholdDb = -30f, ratio = 8f, autoAttack = true),
            reverb = d.reverb.copy(enabled = true, roomSize = 0.8f, preDelayMs = 30f),
            tape = d.tape.copy(enabled = true, drive = 0.6f, speed = TapeSpeed.SLOW, wow = 0.3f),
        )
    }

    @Test
    fun customDiffersFromDefaultInEveryEffect() {
        // Garante que os testes abaixo realmente mexem em cada efeito.
        EffectKind.entries.forEach { k -> assertNotEquals(k.name, k.part(EqSettings()), k.part(custom)) }
    }

    @Test
    fun applyChangesOnlyThatEffect() {
        EffectKind.entries.forEach { k ->
            val list = EffectPresets.save(emptyList(), k, "Meu", custom, ids)
            val target = EqSettings()
            val applied = EffectPresets.apply(list[0], target)
            assertEquals(k.name, k.part(custom), k.part(applied))
            // A chave do efeito não muda ao usar o pronto.
            assertEquals(k.name, k.copyPart(target, target), k.copyPart(applied, target))
            // Todo o resto continua o de antes.
            EffectKind.entries.filter { it != k }.forEach { other ->
                assertEquals("${k.name} mexeu em ${other.name}", other.part(target), other.part(applied))
            }
            assertEquals(target.graphic, applied.graphic)
            assertEquals(target.preampDb, applied.preampDb, 0f)
            assertEquals(target.output, applied.output)
        }
    }

    @Test
    fun applyKeepsEffectSwitch() {
        val list = EffectPresets.save(emptyList(), EffectKind.COMPRESSOR, "Forte", custom, ids)
        val off = EqSettings()
        assertFalse(off.compressor.enabled)
        assertFalse(EffectPresets.apply(list[0], off).compressor.enabled)
        val on = off.copy(compressor = off.compressor.copy(enabled = true))
        assertTrue(EffectPresets.apply(list[0], on).compressor.enabled)
    }

    @Test
    fun activeIgnoresSwitchAndOtherEffects() {
        val list = EffectPresets.save(emptyList(), EffectKind.LIMITER, "Alto", custom, ids)
        val now = EqSettings().let { it.copy(limiter = custom.limiter.copy(enabled = false), bass = custom.bass) }
        assertEquals("Alto", EffectPresets.active(list, EffectKind.LIMITER, now)?.name)
        assertNull(EffectPresets.active(list, EffectKind.LIMITER, EqSettings()))
        // Pronto de outro efeito não conta.
        assertNull(EffectPresets.active(list, EffectKind.BASS, now))
    }

    @Test
    fun namesAreUniquePerEffect() {
        var list = EffectPresets.save(emptyList(), EffectKind.COMPRESSOR, "Podcast", EqSettings(), ids)
        list = EffectPresets.save(list, EffectKind.LIMITER, "podcast", custom, ids)
        assertEquals(2, list.size)
        // Mesmo nome no mesmo efeito: substitui no lugar, sem novo id.
        list = EffectPresets.save(list, EffectKind.COMPRESSOR, "  PODCAST ", custom, ids)
        assertEquals(2, list.size)
        assertEquals("id-0", list[0].id)
        assertEquals("PODCAST", list[0].name)
        assertEquals(EffectKind.COMPRESSOR.part(custom), EffectKind.COMPRESSOR.part(list[0].sound))
        assertTrue(EffectPresets.checkName(list, EffectKind.COMPRESSOR, "podcast") is Presets.NameCheck.Taken)
        assertEquals(Presets.NameCheck.Ok, EffectPresets.checkName(list, EffectKind.BASS, "podcast"))
        assertEquals(Presets.NameCheck.Blank, EffectPresets.checkName(list, EffectKind.BASS, "   "))
    }

    @Test
    fun overwriteRenameDeleteRestore() {
        var list = EffectPresets.save(emptyList(), EffectKind.BASS, "A", EqSettings(), ids)
        list = EffectPresets.save(list, EffectKind.BASS, "B", EqSettings(), ids)
        list = EffectPresets.save(list, EffectKind.BASS, "C", EqSettings(), ids)
        list = EffectPresets.overwrite(list, "id-1", custom)
        assertEquals(EffectKind.BASS.part(custom), EffectKind.BASS.part(list[1].sound))
        assertEquals("B", list[1].name)

        assertEquals(list, EffectPresets.rename(list, "id-1", "a")) // nome de outro do mesmo efeito
        list = EffectPresets.rename(list, "id-1", " Bê ")
        assertEquals("Bê", list[1].name)

        val removed = list[1]
        list = EffectPresets.delete(list, "id-1")
        assertEquals(listOf("A", "C"), list.map { it.name })
        list = EffectPresets.restore(list, removed, 1)
        assertEquals(listOf("A", "Bê", "C"), list.map { it.name })
        // Restaurar de novo não duplica.
        assertEquals(list, EffectPresets.restore(list, removed, 1))

        // Se o nome foi pego nesse meio-tempo, o devolvido ganha número.
        list = EffectPresets.delete(list, "id-0")
        list = EffectPresets.save(list, EffectKind.BASS, "A", EqSettings(), ids)
        list = EffectPresets.restore(list, removed.copy(id = "id-0", name = "A"), 0)
        assertEquals("A 1", list[0].name)
    }

    @Test
    fun suggestAndSearch() {
        var list = EffectPresets.save(emptyList(), EffectKind.COMPRESSOR, "Meu compressor 1", EqSettings(), ids)
        assertEquals("Meu compressor 2", EffectPresets.suggestName(list, EffectKind.COMPRESSOR))
        assertEquals("Meu limitador 1", EffectPresets.suggestName(list, EffectKind.LIMITER))
        list = EffectPresets.save(list, EffectKind.COMPRESSOR, "Áudio livro", EqSettings(), ids)
        list = EffectPresets.save(list, EffectKind.COMPRESSOR, "Show ao vivo", EqSettings(), ids)
        assertEquals(listOf("Áudio livro"), EffectPresets.search(list, " audio ").map { it.name })
        assertEquals(listOf("Show ao vivo"), EffectPresets.search(list, "VIVO").map { it.name })
        assertEquals(3, EffectPresets.search(list, "").size)
    }

    @Test
    fun jsonRoundTripForEveryEffect() {
        EffectKind.entries.forEach { k ->
            val p = EffectPresets.save(emptyList(), k, "Nome", custom, ids)[0]
            val o = EffectPresets.toJson(p)
            assertFalse(k.name, o.getJSONObject("settings").has("enabled"))
            val back = EffectPresets.fromJson(JSONObject(o.toString()))!!
            assertEquals(k.name, p.id, back.id)
            assertEquals(k.name, k, back.kind)
            assertEquals(k.name, "Nome", back.name)
            assertEquals(k.name, k.part(p.sound), k.part(back.sound))
        }
    }

    @Test
    fun unknownOrBrokenEntriesAreSkipped() {
        assertNull(EffectPresets.fromJson(JSONObject().put("id", "x").put("name", "A").put("effect", "teleporte")))
        assertNull(EffectPresets.fromJson(JSONObject().put("id", "").put("name", "A").put("effect", "bass")))
        // Valor fora da faixa é corrigido pela leitura normal dos ajustes.
        val wild = EffectPresets.fromJson(
            JSONObject().put("id", "x").put("name", "A").put("effect", "bass").put("settings", JSONObject().put("gainDb", 999)),
        )!!
        assertTrue(wild.sound.bass.gainDb <= dev.aurelio.resonare.audio.BassSettings.MAX_GAIN_DB)
    }

    @Test
    fun savedStateKeepsEffectPresets() {
        var list = EffectPresets.save(emptyList(), EffectKind.COMPRESSOR, "Podcast", custom, ids)
        list = EffectPresets.save(list, EffectKind.SURROUND, "Filme", custom, ids)
        val json = SavedState(effectPresets = list).toJson()
        // Um pronto de um efeito que esta versão não conhece e um repetido somem na leitura.
        json.getJSONArray("effectPresets")
            .put(JSONObject().put("id", "z").put("name", "X").put("effect", "teleporte").put("settings", JSONObject()))
            .put(EffectPresets.toJson(list[0]).put("id", "outro"))
        val back = SavedState.fromJson(JSONObject(json.toString())).effectPresets
        assertEquals(list.map { it.id to it.name }, back.map { it.id to it.name })
        list.zip(back).forEach { (a, b) -> assertEquals(a.kind.part(a.sound), b.kind.part(b.sound)) }

        // Arquivo antigo, sem a lista: fica vazia.
        val old = SavedState().toJson().apply { remove("effectPresets") }
        assertTrue(SavedState.fromJson(old).effectPresets.isEmpty())
    }
}
