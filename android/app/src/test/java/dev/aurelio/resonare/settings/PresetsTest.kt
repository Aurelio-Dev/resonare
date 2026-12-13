package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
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
}
