package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.ComboContext
import dev.aurelio.resonare.audio.ComboPart
import dev.aurelio.resonare.audio.ComboSeverity
import dev.aurelio.resonare.audio.Combinations
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.DialogueSettings
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GameModeSettings
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LimiterWatch
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.StereoImageSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.TapeSettings
import dev.aurelio.resonare.audio.TubeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verificador de combinações: cada regra avisa quando deve, e o "Resolver" resolve. */
class CombinationsTest {

    private val capture = ComboContext(capture = true, onSpeaker = false)
    private val session = ComboContext(capture = false, onSpeaker = false)

    private fun ids(e: EqSettings, ctx: ComboContext = capture) = Combinations.check(e, ctx).map { it.id }.toSet()

    private fun find(e: EqSettings, id: String, ctx: ComboContext = capture) = Combinations.check(e, ctx).firstOrNull { it.id == id }

    /** Cada sugestão, aplicada, faz o aviso sumir. */
    private fun assertFixesSolve(e: EqSettings, id: String, ctx: ComboContext = capture) {
        val c = find(e, id, ctx) ?: error("sem o aviso $id")
        assertTrue("$id sem sugestão", c.fixes.isNotEmpty())
        assertEquals("$id: só uma recomendada", 1, c.fixes.count { it.recommended })
        c.fixes.forEach { f ->
            // Resolver: some de vez, ou fica marcado como resolvido (sugestão que só suaviza).
            val r = Combinations.resolve(e, ctx, c, f, emptyMap())
            val left = Combinations.visible(Combinations.check(r.settings, ctx), r.ignored)
            assertNull("$id continua depois de \"${f.title}\"", left.firstOrNull { it.id == id })
            assertTrue("${f.title} sem \"o que muda\"", f.changes.isNotEmpty())
            assertTrue("${f.title}: \"o que muda\" sem mudança", f.changes.all { it.before != it.after })
            // Resolvido não aparece em "Ignoradas".
            assertTrue(Combinations.ignoredOnes(Combinations.check(r.settings, ctx), r.ignored).isEmpty())
        }
    }

    private val satHigh = EqSettings(
        eqMode = EqMode.PARAMETRIC,
        parametric = ParametricEq(
            listOf(
                ParametricBand(type = FilterType.LOW_SHELF, frequencyHz = 100f, saturation = 0.4f),
                ParametricBand(frequencyHz = 4000f, saturation = 0.45f),
                ParametricBand(frequencyHz = 8000f, saturation = 0.4f),
            ),
        ),
    )
    private val tiring = DynamicEqSettings(enabled = true, bands = DynamicEqSettings.PRESETS.first { it.label == "Fone cansativo" }.bands)

    @Test
    fun `padrão de fábrica não avisa nada`() {
        assertEquals(emptySet<String>(), ids(EqSettings()))
        assertEquals(emptySet<String>(), ids(EqSettings(), session))
    }

    @Test
    fun `saturação nos agudos com EQ dinâmico cortando agudos`() {
        val e = satHigh.copy(dynamicEq = tiring)
        val c = find(e, "agudos-criados-e-cortados")!!
        assertEquals(ComboSeverity.ATTENTION, c.severity)
        assertEquals(listOf(ComboPart.EQ_SATURATION, ComboPart.DYNAMIC_EQ), c.parts)
        assertTrue(c.body, c.body.contains("4 kHz e 8 kHz"))
        assertFixesSolve(e, "agudos-criados-e-cortados")
        // A sugestão recomendada tira só a saturação dos agudos: o grave continua saturado.
        val fixed = c.fixes.first { it.recommended }.apply(e)
        assertEquals(listOf(0.4f, 0f, 0f), fixed.parametric.bands.map { it.saturation })
    }

    @Test
    fun `saturação só no grave com EQ dinâmico nos agudos combina bem`() {
        val e = satHigh.copy(
            parametric = ParametricEq(listOf(ParametricBand(type = FilterType.LOW_SHELF, frequencyHz = 100f, saturation = 0.6f))),
            dynamicEq = tiring,
        )
        assertFalse(ids(e).contains("agudos-criados-e-cortados"))
    }

    @Test
    fun `EQ dinâmico que reforça agudos baixos não briga com a extensão`() {
        val abafada = DynamicEqSettings(enabled = true, bands = DynamicEqSettings.PRESETS.first { it.label == "Gravação abafada" }.bands)
        val e = EqSettings(dynamicEq = abafada, spectrumExtension = SpectrumExtensionSettings(enabled = true))
        assertFalse(ids(e).contains("agudos-criados-e-cortados"))
        // Com o Fone cansativo, sim (a extensão cria agudo que ele corta).
        assertTrue(ids(e.copy(dynamicEq = tiring)).contains("agudos-criados-e-cortados"))
    }

    @Test
    fun `no modo sessão os efeitos só de captura não contam`() {
        val e = satHigh.copy(dynamicEq = tiring)
        assertFalse(ids(e, session).contains("agudos-criados-e-cortados"))
        // ...mas a dica dos efeitos parados aparece, citando os dois.
        val idle = find(e, "parados-no-modo-sessao", session)!!
        assertTrue(idle.parts.containsAll(listOf(ComboPart.EQ_SATURATION, ComboPart.DYNAMIC_EQ)))
        assertTrue(idle.fixes.isEmpty())
        // Sem o modo sessão ligado, não há o que avisar.
        assertNull(find(e, "parados-no-modo-sessao", session.copy(sessionMode = false)))
    }

    @Test
    fun `saturação empilhada`() {
        val three = satHigh.copy(tube = TubeSettings(enabled = true), tape = TapeSettings(enabled = true))
        assertTrue(ids(three).contains("saturacao-empilhada"))
        assertFixesSolve(three, "saturacao-empilhada")
        // Duas fracas: ok. Duas fortes: avisa.
        val twoWeak = EqSettings(tube = TubeSettings(enabled = true, drive = 0.4f), tape = TapeSettings(enabled = true, drive = 0.4f))
        assertFalse(ids(twoWeak).contains("saturacao-empilhada"))
        val twoStrong = EqSettings(tube = TubeSettings(enabled = true, drive = 0.7f), tape = TapeSettings(enabled = true, drive = 0.8f))
        assertTrue(ids(twoStrong).contains("saturacao-empilhada"))
        assertFixesSolve(twoStrong, "saturacao-empilhada")
    }

    @Test
    fun `Brilho com extensão de espectro`() {
        val e = EqSettings(clarity = ClaritySettings(enabled = true, mode = ClarityMode.BRIGHT), spectrumExtension = SpectrumExtensionSettings(enabled = true))
        assertTrue(ids(e).contains("agudos-recriados-em-dobro"))
        assertFixesSolve(e, "agudos-recriados-em-dobro")
        assertFalse(ids(e.copy(clarity = e.clarity.copy(mode = ClarityMode.NATURAL))).contains("agudos-recriados-em-dobro"))
    }

    @Test
    fun `pouca folga antes do limitador`() {
        val eq = EqSettings(
            eqMode = EqMode.PARAMETRIC,
            parametric = ParametricEq(listOf(ParametricBand(type = FilterType.LOW_SHELF, frequencyHz = 80f, gainDb = 9f, q = 0.7f))),
            bass = BassSettings(enabled = true, gainDb = 6f, frequencyHz = 80f),
        )
        val c = find(eq, "pouca-folga")!!
        assertTrue(c.parts.containsAll(listOf(ComboPart.EQ, ComboPart.BASS, ComboPart.LIMITER)))
        assertFixesSolve(eq, "pouca-folga")
        // Reforço moderado: ok.
        assertNull(find(EqSettings(bass = BassSettings(enabled = true, gainDb = 6f)), "pouca-folga"))
        // O pré-amp negativo da correção dá a folga.
        assertNull(find(eq.copy(preampDb = -12f), "pouca-folga"))
    }

    @Test
    fun `limitador segurando ao vivo`() {
        val ctx = capture.copy(limiterHeldDb = 6f)
        val c = find(EqSettings(), "pouca-folga", ctx)!!
        assertEquals(6f, c.liveReductionDb, 0f)
        assertEquals("Baixar o pré-amp em 6 dB", c.fixes.first().title)
        // No modo sessão não há medida.
        assertNull(find(EqSettings(), "pouca-folga", session.copy(limiterHeldDb = 6f)))
    }

    @Test
    fun `vigia do limitador ignora picos soltos`() {
        val w = LimiterWatch()
        for (i in 0 until 12) w.add(i * 500L, if (i % 4 == 0) -8f else -0.5f)
        assertTrue(w.held() < Combinations.HELD_DB)
        val w2 = LimiterWatch()
        for (i in 0 until 12) w2.add(i * 500L, -6f + (i % 2))
        assertTrue(w2.held() >= Combinations.HELD_DB)
        // Poucas leituras: ainda não sabe.
        val w3 = LimiterWatch()
        w3.add(0, -10f)
        assertEquals(0f, w3.held(), 0f)
    }

    @Test
    fun `grave em dobro`() {
        val e = EqSettings(bass = BassSettings(enabled = true), psychoBass = PsychoBassSettings(enabled = true))
        assertTrue(ids(e).contains("grave-em-dobro"))
        assertFixesSolve(e, "grave-em-dobro")
    }

    @Test
    fun `grave contra o alto-falante só vale no alto-falante`() {
        val e = EqSettings(bass = BassSettings(enabled = true, frequencyHz = 80f), speaker = SpeakerSettings(enabled = true, cutoffHz = 150f))
        val speaker = capture.copy(onSpeaker = true)
        assertTrue(ids(e, speaker).contains("grave-contra-alto-falante"))
        assertFixesSolve(e, "grave-contra-alto-falante", speaker)
        // No fone a otimização ("só no alto-falante") nem age.
        assertFalse(ids(e, capture).contains("grave-contra-alto-falante"))
    }

    @Test
    fun `grave virtual em dobro no alto-falante`() {
        val e = EqSettings(psychoBass = PsychoBassSettings(enabled = true), speaker = SpeakerSettings(enabled = true))
        val speaker = capture.copy(onSpeaker = true)
        assertTrue(ids(e, speaker).contains("grave-virtual-em-dobro"))
        assertFixesSolve(e, "grave-virtual-em-dobro", speaker)
    }

    @Test
    fun `compressão em dobro e em triplo`() {
        val e = EqSettings(fetCompressor = FetCompressorSettings(enabled = true), compressor = CompressorSettings(enabled = true))
        assertEquals("Compressão em dobro", find(e, "compressao-em-dobro")!!.title)
        assertFixesSolve(e, "compressao-em-dobro")
        val t = e.copy(leveler = LevelerSettings(enabled = true))
        assertEquals("Compressão em triplo", find(t, "compressao-em-dobro")!!.title)
    }

    @Test
    fun `sons baixos do modo jogo com compressor`() {
        val e = EqSettings(gameMode = GameModeSettings(enabled = true), compressor = CompressorSettings(enabled = true))
        assertTrue(ids(e).contains("sons-baixos-achatados"))
        assertFixesSolve(e, "sons-baixos-achatados")
        assertFalse(ids(e.copy(gameMode = e.gameMode.copy(quiet = 0f))).contains("sons-baixos-achatados"))
    }

    @Test
    fun `voz realçada em dobro`() {
        val e = EqSettings(dialogue = DialogueSettings(enabled = true), clarity = ClaritySettings(enabled = true, mode = ClarityMode.PRESENCE))
        assertTrue(ids(e).contains("voz-em-dobro"))
        assertTrue(ids(e, session).contains("voz-em-dobro"))
        assertFixesSolve(e, "voz-em-dobro")
    }

    @Test
    fun `espaço em excesso junta os avisos de espaço`() {
        val two = EqSettings(reverb = ReverbSettings(enabled = true), surround = SurroundSettings(enabled = true))
        assertEquals(ComboSeverity.TIP, find(two, "espaco-em-excesso")!!.severity)
        assertFixesSolve(two, "espaco-em-excesso")
        val three = two.copy(convolver = ConvolverSettings(enabled = true), crossfeed = CrossfeedSettings(enabled = true))
        assertEquals(ComboSeverity.ATTENTION, find(three, "espaco-em-excesso")!!.severity)
        val wide = EqSettings(stereoImage = StereoImageSettings(enabled = true, midWidth = 150f), crossfeed = CrossfeedSettings(enabled = true))
        assertFixesSolve(wide, "espaco-em-excesso")
        // Largura normal com crossfeed: ok.
        assertNull(find(wide.copy(stereoImage = wide.stereoImage.copy(midWidth = 110f)), "espaco-em-excesso"))
        // Surround "só em fones" no alto-falante não conta.
        assertNull(find(two.copy(reverb = ReverbSettings()), "espaco-em-excesso", capture.copy(onSpeaker = true)))
    }

    @Test
    fun `ignorar esconde até um dos efeitos mudar`() {
        val e = EqSettings(bass = BassSettings(enabled = true), psychoBass = PsychoBassSettings(enabled = true))
        val c = find(e, "grave-em-dobro")!!
        val ignored = mapOf(c.id to c.signature)
        assertTrue(Combinations.visible(Combinations.check(e, capture), ignored).none { it.id == c.id })
        // Mudar outro efeito não traz de volta.
        val other = e.copy(reverb = ReverbSettings(roomSize = 0.9f))
        assertTrue(Combinations.visible(Combinations.check(other, capture), ignored).none { it.id == c.id })
        // Mudar um dos dois, sim.
        val changed = e.copy(bass = e.bass.copy(gainDb = 9f))
        assertNotEquals(c.signature, find(changed, "grave-em-dobro")!!.signature)
        assertTrue(Combinations.visible(Combinations.check(changed, capture), ignored).any { it.id == c.id })
    }

    @Test
    fun `chave geral desligada não avisa`() {
        val e = EqSettings(enabled = false, bass = BassSettings(enabled = true), psychoBass = PsychoBassSettings(enabled = true))
        assertTrue(Combinations.check(e, capture).isEmpty())
    }

    @Test
    fun `atenção vem antes de dica`() {
        val e = satHigh.copy(dynamicEq = tiring, bass = BassSettings(enabled = true), psychoBass = PsychoBassSettings(enabled = true))
        val list = Combinations.check(e, capture)
        assertEquals(ComboSeverity.ATTENTION, list.first().severity)
        assertEquals(ComboSeverity.TIP, list.last().severity)
    }

    @Test
    fun `cada aviso tem frase curta para a janela de cada efeito citado`() {
        val e = satHigh.copy(
            dynamicEq = tiring, tube = TubeSettings(enabled = true), tape = TapeSettings(enabled = true),
            bass = BassSettings(enabled = true), psychoBass = PsychoBassSettings(enabled = true),
            reverb = ReverbSettings(enabled = true), surround = SurroundSettings(enabled = true),
        )
        for (c in Combinations.check(e, capture)) {
            for (p in c.parts) assertTrue("${c.id}/$p", c.hint(p).isNotBlank())
        }
    }

    @Test
    fun `aviso ligado e ignorados ficam salvos`() {
        val saved = SavedState(comboWarnings = false, ignoredCombos = mapOf("grave-em-dobro" to "abc", "voz-em-dobro" to "~12"))
        val back = SavedState.fromJson(org.json.JSONObject(saved.toJson().toString()))
        assertFalse(back.comboWarnings)
        assertEquals(saved.ignoredCombos, back.ignoredCombos)
        // Arquivo de versão antiga: aviso ligado, nada ignorado.
        val old = SavedState.fromJson(SavedState().toJson().apply { remove("comboWarnings"); remove("ignoredCombos") })
        assertTrue(old.comboWarnings)
        assertTrue(old.ignoredCombos.isEmpty())
    }
}
