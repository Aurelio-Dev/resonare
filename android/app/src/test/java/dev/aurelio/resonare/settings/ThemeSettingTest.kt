package dev.aurelio.resonare.settings

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** O tema da interface é salvo junto com os ajustes e arquivos antigos abrem no Padrão. */
class ThemeSettingTest {

    @Test
    fun `tema sobrevive a salvar e ler`() {
        val saved = SavedState(theme = "retro")
        assertEquals("retro", SavedState.fromJson(JSONObject(saved.toJson().toString())).theme)
    }

    @Test
    fun `arquivo sem tema abre no padrao`() {
        val old = SavedState().toJson().apply { remove("theme") }
        assertEquals("padrao", SavedState.fromJson(JSONObject(old.toString())).theme)
    }
}
