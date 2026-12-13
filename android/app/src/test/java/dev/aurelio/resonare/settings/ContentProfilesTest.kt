package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.OutputSettings
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.settings.ContentDetection.AppKind
import dev.aurelio.resonare.settings.ContentDetection.Player
import dev.aurelio.resonare.settings.ContentDetection.Reason
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentProfilesTest {

    private val speaker = OutputDevice("speaker", "Alto-falante", OutputKind.SPEAKER)
    private val buds = OutputDevice("bt:AA", "QCY", OutputKind.BLUETOOTH)
    private val mine = EqSettings(graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(6f, 2f, 0f, 1f, 3f)))
    private val correction = HeadphoneCorrection(
        name = "QCY HT10", source = "AutoEq",
        preampDb = -3f, filters = listOf(ParametricBand(frequencyHz = 100f, gainDb = 3f)),
    )

    // ---- Ajustes prontos ----

    @Test
    fun templatesStayGentleAndUseLimiter() {
        for (mode in ContentMode.entries) {
            val t = ContentProfiles.template(mode)
            assertEquals(EqMode.GRAPHIC, t.eqMode)
            assertTrue(mode.name, t.graphic.gainsDb.all { it in -8f..3f })
            assertTrue(mode.name, t.limiter.enabled)
        }
        assertTrue(ContentProfiles.template(ContentMode.CUSTOM).graphic.isFlat)
        assertTrue(ContentProfiles.template(ContentMode.VIDEO).leveler.enabled)
        assertTrue(ContentProfiles.template(ContentMode.VOICE).graphic.gainsDb.first() < -5f) // sem ronco
    }

    @Test
    fun templateKeepsWhatBelongsToTheOutput() {
        val base = mine.copy(
            enabled = false,
            correction = correction,
            speaker = SpeakerSettings(enabled = true, cutoffHz = 200f),
            output = OutputSettings(volumeDb = -3f, balance = 0.2f),
            graphic = GraphicEq(GraphicLayout.BANDS_31),
        )
        val t = ContentProfiles.template(ContentMode.MUSIC, base)
        assertFalse(t.enabled)
        assertEquals(correction, t.correction)
        assertEquals(base.speaker, t.speaker)
        assertEquals(base.output, t.output)
        assertEquals(GraphicLayout.BANDS_31, t.graphic.layout) // disposição que o usuário escolheu
    }

    @Test
    fun curveInterpolatesInLogScale() {
        assertEquals(2.5f, ContentProfiles.curveAt(ContentMode.MUSIC, 20.0), 1e-6f)
        assertEquals(0f, ContentProfiles.curveAt(ContentMode.MUSIC, 500.0), 1e-6f)
        assertEquals(1.5f, ContentProfiles.curveAt(ContentMode.MUSIC, Math.sqrt(4000.0 * 8000.0)), 1e-4f)
        assertEquals(0f, ContentProfiles.curveAt(ContentMode.CUSTOM, 1000.0), 0f)
    }

    // ---- Troca de perfil ----

    @Test
    fun switchingModesKeepsEachSound() {
        // Personalizado -> Música: Música começa pronta.
        var r = ContentProfiles.switchMode(emptyMap(), ContentMode.CUSTOM, ContentMode.MUSIC, mine)
        val music = ContentProfiles.template(ContentMode.MUSIC, mine)
        assertEquals(music, r.apply)
        assertEquals(mine, r.book[ContentMode.CUSTOM])
        // Mexe na Música e volta: o Personalizado volta igual.
        val tweaked = music.copy(preampDb = -4f)
        r = ContentProfiles.switchMode(r.book, ContentMode.MUSIC, ContentMode.CUSTOM, tweaked)
        assertEquals(mine, r.apply)
        // E a Música lembra o ajuste.
        r = ContentProfiles.switchMode(r.book, ContentMode.CUSTOM, ContentMode.MUSIC, mine)
        assertEquals(tweaked, r.apply)
    }

    @Test
    fun correctionIsSharedByAllModes() {
        var r = ContentProfiles.switchMode(emptyMap(), ContentMode.CUSTOM, ContentMode.GAME, mine)
        // No Jogo, escolhe a correção do fone; volta para o Personalizado: a correção continua.
        r = ContentProfiles.switchMode(r.book, ContentMode.GAME, ContentMode.CUSTOM, r.apply!!.copy(correction = correction))
        assertEquals(correction, r.apply!!.correction)
        assertTrue(r.book.values.all { it.correction == correction })
    }

    @Test
    fun masterSwitchIsKept() {
        val r = ContentProfiles.switchMode(emptyMap(), ContentMode.CUSTOM, ContentMode.VIDEO, mine.copy(enabled = false))
        assertFalse(r.apply!!.enabled)
        assertTrue(r.book.values.all { it.enabled })
    }

    @Test
    fun outputsHaveTheirOwnModes() {
        // Alto-falante no Personalizado; passa para Música.
        var map = OutputProfiles.store(emptyMap(), speaker, ContentMode.CUSTOM, mine)
        var s = OutputProfiles.switchMode(map, speaker, ContentMode.CUSTOM, ContentMode.MUSIC, mine)
        val speakerMusic = s.apply!!.copy(preampDb = -5f)
        map = OutputProfiles.store(s.profiles, speaker, ContentMode.MUSIC, speakerMusic)
        // Conecta o fone (novo) em Música: começa com o som que estava tocando.
        s = OutputProfiles.switch(map, speaker, buds, ContentMode.MUSIC, speakerMusic)
        assertNull(s.apply)
        val budsMusic = speakerMusic.copy(preampDb = 0f, correction = correction)
        map = OutputProfiles.store(s.profiles, buds, ContentMode.MUSIC, budsMusic)
        // No fone, troca para Filme: começa pronto, com a correção do fone.
        s = OutputProfiles.switchMode(map, buds, ContentMode.MUSIC, ContentMode.VIDEO, budsMusic)
        assertEquals(correction, s.apply!!.correction)
        assertTrue(s.apply!!.leveler.enabled)
        map = s.profiles
        // Desconecta o fone em Filme: o alto-falante nunca usou Filme -> pronto, sem a correção do fone.
        s = OutputProfiles.switch(map, buds, speaker, ContentMode.VIDEO, s.apply!!)
        assertNull(s.apply!!.correction)
        assertTrue(s.apply!!.leveler.enabled)
        // Volta para Música no alto-falante: o ajuste dele.
        val back = OutputProfiles.switchMode(s.profiles, speaker, ContentMode.VIDEO, ContentMode.MUSIC, s.apply!!)
        assertEquals(speakerMusic, back.apply)
    }

    @Test
    fun oldSettingsFileBecomesCustom() {
        val v2 = SettingsJson.toJson(mine)
        val saved = JSONObject(
            """{"format": "resonare-settings", "version": 2, "master": true, "current": $v2,
               "outputs": [{"key": "speaker", "name": "Alto-falante", "kind": "SPEAKER", "settings": $v2}]}""",
        )
        val st = SavedState.fromJson(saved)
        assertEquals(ContentMode.CUSTOM, st.contentMode)
        assertEquals(mine, st.outputs.getValue("speaker").sound(ContentMode.CUSTOM))
        assertEquals(1, st.outputs.getValue("speaker").sounds.size)
        assertFalse(st.contentAuto)
    }

    // ---- Detecção ----

    private val kinds = mapOf("com.game" to AppKind.GAME, "com.radio" to AppKind.AUDIO, "com.tube" to AppKind.VIDEO)
    private fun kindOf(pkg: String) = kinds[pkg] ?: AppKind.OTHER
    private fun media(pkg: String?, content: String = "CONTENT_TYPE_UNKNOWN") = Player(pkg, "USAGE_MEDIA", content)

    @Test
    fun knownAppsAndCategories() {
        fun mode(pkg: String) = ContentDetection.decide(listOf(media(pkg)), null, emptyMap(), ::kindOf)?.mode
        assertEquals(ContentMode.MUSIC, mode("com.spotify.music"))
        assertEquals(ContentMode.VIDEO, mode("com.google.android.youtube"))
        assertEquals(ContentMode.VOICE, mode("au.com.shiftyjelly.pocketcasts"))
        assertEquals(ContentMode.GAME, mode("com.game"))
        assertEquals(ContentMode.MUSIC, mode("com.radio"))
        assertEquals(ContentMode.VIDEO, mode("com.tube"))
        assertNull(mode("com.whatsapp"))
    }

    @Test
    fun userRuleWins() {
        val rules = mapOf<String, ContentMode?>("com.google.android.youtube" to ContentMode.MUSIC, "com.game" to null)
        val yt = ContentDetection.decide(listOf(media("com.google.android.youtube")), null, rules, ::kindOf)!!
        assertEquals(ContentMode.MUSIC, yt.mode)
        assertEquals(Reason.RULE, yt.reason)
        val keep = ContentDetection.decide(listOf(Player("com.game", "USAGE_GAME", "")), null, rules, ::kindOf)!!
        assertNull(keep.mode)
        assertEquals(Reason.KEEP, keep.reason)
    }

    @Test
    fun foregroundAppWinsWhenTwoPlay() {
        val players = listOf(media("com.spotify.music"), media("com.google.android.youtube"))
        assertEquals(ContentMode.MUSIC, ContentDetection.decide(players, null, emptyMap(), ::kindOf)?.mode)
        assertEquals(
            ContentMode.VIDEO,
            ContentDetection.decide(players, "com.google.android.youtube", emptyMap(), ::kindOf)?.mode,
        )
    }

    @Test
    fun withoutDumpUsesForegroundThenAudioType() {
        val anon = listOf(media(null, "CONTENT_TYPE_MOVIE"))
        assertEquals(ContentMode.GAME, ContentDetection.decide(anon, "com.game", emptyMap(), ::kindOf)?.mode)
        val byType = ContentDetection.decide(anon, null, emptyMap(), ::kindOf)!!
        assertEquals(ContentMode.VIDEO, byType.mode)
        assertEquals(Reason.AUDIO, byType.reason)
        assertEquals(
            ContentMode.VOICE,
            ContentDetection.decide(listOf(media(null, "CONTENT_TYPE_SPEECH")), null, emptyMap(), ::kindOf)?.mode,
        )
    }

    @Test
    fun ignoresNotificationsAndSilence() {
        val notif = listOf(Player("com.spotify.music", "USAGE_NOTIFICATION", "CONTENT_TYPE_SONIFICATION"))
        assertNull(ContentDetection.decide(notif, null, emptyMap(), ::kindOf))
        assertNull(ContentDetection.decide(emptyList(), "com.game", emptyMap(), ::kindOf))
        assertNull(ContentDetection.decide(listOf(media("dev.aurelio.resonare")), null, emptyMap(), ::kindOf))
    }

    @Test
    fun switcherWaitsForStableDecision() {
        val sw = ContentDetection.Switcher(stablePolls = 2)
        val yt = ContentDetection.Decision(ContentMode.VIDEO, "yt", Reason.KNOWN)
        assertNull(sw.onDecision(yt, ContentMode.CUSTOM))
        assertEquals(ContentMode.VIDEO, sw.onDecision(yt, ContentMode.CUSTOM))
        assertNull(sw.onDecision(yt, ContentMode.VIDEO)) // já está
        // Uma pausa curta não troca nada.
        assertNull(sw.onDecision(null, ContentMode.VIDEO))
    }

    @Test
    fun manualPickHoldsUntilAppChanges() {
        val sw = ContentDetection.Switcher(stablePolls = 1)
        val yt = ContentDetection.Decision(ContentMode.VIDEO, "yt", Reason.KNOWN)
        val sp = ContentDetection.Decision(ContentMode.MUSIC, "spotify", Reason.KNOWN)
        assertEquals(ContentMode.VIDEO, sw.onDecision(yt, ContentMode.CUSTOM))
        sw.onManualPick() // usuário escolheu Jogo com o YouTube tocando
        assertNull(sw.onDecision(yt, ContentMode.GAME))
        assertNull(sw.onDecision(yt, ContentMode.GAME))
        // Mudou o app: volta a trocar sozinho.
        assertEquals(ContentMode.MUSIC, sw.onDecision(sp, ContentMode.GAME))
        // E o YouTube de novo já troca (a escolha manual era daquela vez).
        assertEquals(ContentMode.VIDEO, sw.onDecision(yt, ContentMode.MUSIC))
    }
}
