package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetsTest {

    private var next = 0
    private val ids = { "id-${next++}" }
    private val flat = EqSettings()
    private val vShape = EqSettings(graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(6f, 2f, -2f, 2f, 6f)))

    @Test
    fun saveAddsAndOverwritesBySameName() {
        var list = Presets.save(emptyList(), "  V  ", vShape, ids)
        list = Presets.save(list, "Plano", flat, ids)
        assertEquals(listOf("V", "Plano"), list.map { it.name })
        list = Presets.save(list, "v", flat, ids)
        assertEquals(2, list.size)
        assertEquals("id-0", list[0].id)
        assertEquals("v", list[0].name)
        assertEquals(flat, list[0].settings)
    }

    @Test
    fun savingIgnoresMasterSwitch() {
        val list = Presets.save(emptyList(), "Off", vShape.copy(enabled = false), ids)
        assertTrue(list[0].settings.enabled)
    }

    @Test
    fun invalidNamesAreRejected() {
        val list = Presets.save(emptyList(), "A", flat, ids)
        assertEquals(list, Presets.save(list, "   ", vShape, ids))
        assertEquals(list, Presets.save(list, "x".repeat(41), vShape, ids))
        assertEquals(Presets.NameCheck.Blank, Presets.checkName(list, ""))
        assertTrue(Presets.checkName(list, "a") is Presets.NameCheck.Taken)
        assertEquals(Presets.NameCheck.Ok, Presets.checkName(list, "a", ignoreId = list[0].id))
    }

    @Test
    fun renameAndDelete() {
        var list = Presets.save(emptyList(), "A", flat, ids)
        list = Presets.save(list, "B", vShape, ids)
        assertEquals(list, Presets.rename(list, "id-0", "b"))
        list = Presets.rename(list, "id-0", "Graves")
        assertEquals(listOf("Graves", "B"), list.map { it.name })
        list = Presets.delete(list, "id-1")
        assertEquals(listOf("Graves"), list.map { it.name })
    }

    @Test
    fun applyKeepsMasterSwitchAndActiveMatches() {
        val list = Presets.save(emptyList(), "V", vShape, ids)
        val off = flat.copy(enabled = false)
        val applied = Presets.apply(list[0], off)
        assertFalse(applied.enabled)
        assertEquals(vShape.graphic, applied.graphic)
        assertEquals("V", Presets.active(list, applied)?.name)
        assertNull(Presets.active(list, flat))
    }

    @Test
    fun suggestNameSkipsTaken() {
        var list = Presets.save(emptyList(), "Meu preset 1", flat, ids)
        assertEquals("Meu preset 2", Presets.suggestName(list))
        list = Presets.save(list, "meu preset 2", flat, ids)
        assertEquals("Meu preset 3", Presets.suggestName(list))
    }

    private val correction = HeadphoneCorrection(
        name = "QCY T13", source = "AutoEQ", preampDb = -5f,
        filters = listOf(ParametricBand(type = FilterType.PEAKING, frequencyHz = 100f, gainDb = 2f, q = 1f)),
    )

    @Test
    fun presetsKeepTheHeadphoneCorrectionThatIsPlaying() {
        // Salvar não leva a correção; aplicar mantém a do fone atual; o preset continua marcado.
        val list = Presets.save(emptyList(), "V", vShape.copy(correction = correction), ids)
        assertNull(list[0].settings.correction)
        val applied = Presets.apply(list[0], flat.copy(correction = correction))
        assertEquals(correction, applied.correction)
        assertEquals("V", Presets.active(list, applied)?.name)
        assertEquals(-5f, applied.totalPreampDb())
        assertEquals(0f, applied.copy(correction = correction.copy(enabled = false)).totalPreampDb())
        // Correção vem antes do EQ do usuário nos filtros que vão para o núcleo.
        assertEquals(1 + applied.userBands().size, applied.bands().size)
        assertEquals(100.0, applied.bands().first().frequencyHz, 0.0)
    }

    @Test
    fun outputProfilesRememberCorrection() {
        val bt = OutputDevice("bt:1", "QCY", OutputKind.BLUETOOTH)
        val speaker = OutputDevice("speaker", "Alto-falante", OutputKind.SPEAKER)
        var map = OutputProfiles.switch(emptyMap(), null, speaker, ContentMode.CUSTOM, flat).profiles
        // No fone, escolhe a correção; volta para o alto-falante: sem correção.
        map = OutputProfiles.switch(map, speaker, bt, ContentMode.CUSTOM, flat).profiles
        val back = OutputProfiles.switch(map, bt, speaker, ContentMode.CUSTOM, flat.copy(correction = correction))
        assertEquals(flat, back.apply) // alto-falante volta sem a correção
        val again = OutputProfiles.switch(back.profiles, speaker, bt, ContentMode.CUSTOM, flat)
        assertEquals(correction, again.apply?.correction)
    }

    @Test
    fun deleteThenUndoPutsItBackInPlace() {
        var list = Presets.save(emptyList(), "A", flat, ids)
        list = Presets.save(list, "B", vShape, ids)
        list = Presets.save(list, "C", flat, ids)
        val b = list[1]
        val gone = Presets.delete(list, b.id)
        assertEquals(listOf("A", "C"), gone.map { it.name })
        assertEquals(list, Presets.restore(gone, b, 1))
        // Já está na lista: não duplica.
        assertEquals(list, Presets.restore(list, b, 1))
        // Outro pegou o nome nesse meio-tempo: volta com número.
        val taken = Presets.save(gone, "b", flat, ids)
        assertEquals("B 1", Presets.restore(taken, b, 1)[1].name)
    }

    @Test
    fun overwriteKeepsNameAndPlace() {
        var list = Presets.save(emptyList(), "A", flat, ids)
        list = Presets.save(list, "B", flat, ids)
        val out = Presets.overwrite(list, list[1].id, vShape.copy(enabled = false))
        assertEquals(listOf("A", "B"), out.map { it.name })
        assertEquals(list[1].id, out[1].id)
        assertEquals(vShape, out[1].settings)
        assertEquals(flat, out[0].settings)
    }
}
