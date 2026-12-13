package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.DialogueSettings
import dev.aurelio.resonare.audio.EffectCurves
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GameModeSettings
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LevelerWindow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Volume uniforme (LUFS), realce de diálogo e modo jogo (app 0.16). */
class DialogueGameTest {

    @Test
    fun roundTrip() {
        val s = EqSettings(
            leveler = LevelerSettings(enabled = true, targetDb = -14f, maxGainDb = 9f, speedDbPerS = 1f, window = LevelerWindow.CONSTANT),
            dialogue = DialogueSettings(enabled = true, amount = 0.8f, background = 0.25f, adaptive = false),
            gameMode = GameModeSettings(enabled = true, footsteps = 0.9f, boom = 0.1f, quiet = 0.75f, spatial = 0.4f, lowLatency = false),
        )
        assertEquals(s, SettingsJson.fromJson(SettingsJson.toJson(s)))
    }

    @Test
    fun oldFilesKeepTheirSound() {
        // App 0.15: sem "window", nem diálogo, nem modo jogo.
        val on = SettingsJson.fromJson(JSONObject("""{"leveler": {"enabled": true, "targetDb": -18}}"""))
        assertEquals(LevelerWindow.CONSTANT, on.leveler.window) // o nivelador antigo media 0,4 s
        val off = SettingsJson.fromJson(JSONObject("""{"leveler": {"enabled": false}}"""))
        assertEquals(LevelerWindow.SONGS, off.leveler.window)
        assertEquals(DialogueSettings(), on.dialogue)
        assertEquals(GameModeSettings(), on.gameMode)
        assertFalse(on.dialogue.enabled || on.gameMode.enabled)
    }

    @Test
    fun clampsAndUnknownWindow() {
        val o = JSONObject(
            """{
              "leveler": {"enabled": true, "window": "nada"},
              "dialogue": {"enabled": true, "amount": 7, "background": -2},
              "gameMode": {"enabled": true, "footsteps": 2, "boom": -1, "quiet": 9, "spatial": "x"}
            }""",
        )
        val s = SettingsJson.fromJson(o)
        assertEquals(LevelerWindow.CONSTANT, s.leveler.window)
        assertEquals(1f, s.dialogue.amount)
        assertEquals(0f, s.dialogue.background)
        assertEquals(1f, s.gameMode.footsteps)
        assertEquals(0f, s.gameMode.boom)
        assertEquals(1f, s.gameMode.quiet)
        assertEquals(GameModeSettings().spatial, s.gameMode.spatial)
    }

    @Test
    fun presetsMatchDefaults() {
        assertEquals("Médio", DialogueSettings().preset()?.label)
        assertEquals("Equilibrado", GameModeSettings().preset()?.label)
        assertEquals(null, GameModeSettings(footsteps = 0.42f).preset())
    }

    @Test
    fun sessionCurves() {
        val off = EqSettings()
        assertEquals(0.0, EffectCurves.sessionExtraDb(off, 2500.0), 1e-9)
        // Diálogo: o realce inteiro no centro da faixa, quase nada nos graves.
        val d = DialogueSettings(enabled = true, amount = 1f)
        assertEquals(9.0, EffectCurves.dialogueDb(d, 2500.0), 0.05)
        assertTrue(EffectCurves.dialogueDb(d, 60.0) < 0.5)
        assertEquals(4.5, EffectCurves.dialogueDb(d.copy(amount = 0.5f), 2500.0), 0.05)
        assertEquals(0.0, EffectCurves.dialogueDb(d.copy(enabled = false), 2500.0), 1e-9)
        // Jogo: agudos +3 dB x passos, graves -3 dB x explosões, médios intactos.
        val g = GameModeSettings(enabled = true, footsteps = 1f, boom = 1f)
        assertEquals(3.0, EffectCurves.gameDb(g, 8000.0), 0.1)
        assertEquals(-3.0, EffectCurves.gameDb(g, 40.0), 0.1)
        assertEquals(0.0, EffectCurves.gameDb(g, 550.0), 0.6)
        assertEquals(0.0, EffectCurves.gameDb(g.copy(footsteps = 0f, boom = 0f), 8000.0), 1e-6)
        // Soma na curva do modo sessão.
        val both = EqSettings(dialogue = d, gameMode = g)
        assertEquals(
            EffectCurves.dialogueDb(d, 3000.0) + EffectCurves.gameDb(g, 3000.0),
            EffectCurves.sessionExtraDb(both, 3000.0),
            1e-9,
        )
    }

    @Test
    fun contentTemplates() {
        val game = ContentProfiles.template(ContentMode.GAME)
        assertTrue(game.gameMode.enabled && game.gameMode.lowLatency)
        assertFalse(game.compressor.enabled)
        assertTrue(ContentProfiles.template(ContentMode.VIDEO).dialogue.enabled)
        assertTrue(ContentProfiles.template(ContentMode.VOICE).dialogue.enabled)
        assertFalse(ContentProfiles.template(ContentMode.MUSIC).dialogue.enabled)
        assertFalse(ContentProfiles.template(ContentMode.MUSIC).gameMode.enabled)
    }
}
