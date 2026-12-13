package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class OutputProfilesTest {

    private val speaker = OutputDevice("speaker", "Alto-falante do celular", OutputKind.SPEAKER)
    private val buds = OutputDevice("bt:AA", "QCY AilyBuds Pro", OutputKind.BLUETOOTH)
    private val loud = EqSettings(preampDb = -2f, graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(0f, 3f, 5f, 3f, 0f)))
    private val bassy = EqSettings(graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(8f, 3f, 0f, 0f, 1f)))

    @Test
    fun newOutputStartsWithCurrentSound() {
        val s = OutputProfiles.switch(emptyMap(), null, speaker, loud)
        assertNull(s.apply)
        assertEquals(loud, s.profiles["speaker"]!!.settings)
    }

    @Test
    fun switchingBackAndForthRestoresEachOutput() {
        var map = OutputProfiles.switch(emptyMap(), null, speaker, loud).profiles
        // Conectou o fone: começa com o som do alto-falante; o usuário ajusta.
        map = OutputProfiles.switch(map, speaker, buds, loud).profiles
        map = OutputProfiles.store(map, buds, bassy)
        // Desconectou: volta o som do alto-falante.
        val back = OutputProfiles.switch(map, buds, speaker, bassy)
        assertEquals(loud, back.apply)
        // Conectou de novo: volta o do fone.
        val again = OutputProfiles.switch(back.profiles, speaker, buds, loud)
        assertEquals(bassy, again.apply)
    }

    @Test
    fun switchSavesLastTweakOfOldOutput() {
        var map = OutputProfiles.switch(emptyMap(), null, speaker, loud).profiles
        map = OutputProfiles.switch(map, speaker, buds, bassy).profiles
        assertEquals(bassy, map["speaker"]!!.settings)
    }

    @Test
    fun masterSwitchIsNotPartOfProfile() {
        var map = OutputProfiles.store(emptyMap(), speaker, loud)
        map = OutputProfiles.store(map, buds, bassy)
        val s = OutputProfiles.switch(map, buds, speaker, bassy.copy(enabled = false))
        assertFalse(s.apply!!.enabled)
        assertEqualsIgnoringMaster(loud, s.apply!!)
        assertEquals(true, s.profiles[buds.key]!!.settings.enabled)
    }

    @Test
    fun sameSoundNeedsNoApply() {
        val map = OutputProfiles.store(emptyMap(), speaker, loud)
        assertNull(OutputProfiles.switch(map, null, speaker, loud).apply)
    }

    @Test
    fun storeUnchangedReturnsSameMap() {
        val map = OutputProfiles.store(emptyMap(), speaker, loud)
        assertSame(map, OutputProfiles.store(map, speaker, loud))
    }

    @Test
    fun renamedDeviceUpdatesName() {
        val map = OutputProfiles.store(emptyMap(), buds, bassy)
        val renamed = buds.copy(name = "Fone da academia")
        val s = OutputProfiles.switch(map, speaker, renamed, loud)
        assertEquals("Fone da academia", s.profiles[buds.key]!!.device.name)
        assertEquals(bassy, s.apply)
    }

    @Test
    fun sortedPutsSpeakerFirst() {
        var map = OutputProfiles.store(emptyMap(), buds, bassy)
        map = OutputProfiles.store(map, speaker, loud)
        assertEquals(listOf("speaker", "bt:AA"), OutputProfiles.sorted(map).map { it.device.key })
        assertEquals(listOf("bt:AA"), OutputProfiles.forget(map, "speaker").keys.toList())
    }

    private fun assertEqualsIgnoringMaster(expected: EqSettings, actual: EqSettings) =
        assertEquals(expected, actual.copy(enabled = expected.enabled))
}
