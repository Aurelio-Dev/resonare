package dev.aurelio.resonare.settings

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Início personalizável: ordem, tamanhos e o que os cartões mostram (app 0.24). */
class HomeLayoutTest {

    @Test
    fun defaultIsTodaysHome() {
        val d = HomeLayout()
        assertEquals(HomeCard.entries.toList(), d.order)
        assertEquals(CardSize.STRIP, d.analyzerSize)
        assertEquals(CardSize.MEDIUM, d.presetSize)
        assertEquals(d.order.map { listOf(it) }, d.rows())
    }

    @Test
    fun edgesTellWhichSideGrows() {
        val d = HomeLayout()
        // Faixa: baixo aumenta (vai a Grande); direita só diminui (vai a Meia).
        assertEquals(mapOf(CardEdge.RIGHT to false, CardEdge.BOTTOM to true), d.edges(HomeCard.ANALYZER))
        // Grande é o máximo: as duas bordas só diminuem.
        val big = d.withSize(HomeCard.ANALYZER, CardSize.LARGE)
        assertEquals(mapOf(CardEdge.RIGHT to false, CardEdge.BOTTOM to false), big.edges(HomeCard.ANALYZER))
        // Meia: só a direita, e ela aumenta.
        val half = d.withSize(HomeCard.PRESET, CardSize.HALF)
        assertEquals(mapOf(CardEdge.RIGHT to true), half.edges(HomeCard.PRESET))
        // Cartões de tamanho fixo não têm borda para puxar.
        assertTrue(d.edges(HomeCard.MASTER).isEmpty())
        assertTrue(d.edges(HomeCard.EFFECTS).isEmpty())
    }

    @Test
    fun draggingEdgesWalksThroughTheSizes() {
        var l = HomeLayout()
        l = l.drag(HomeCard.ANALYZER, CardEdge.BOTTOM, grow = true)
        assertEquals(CardSize.LARGE, l.analyzerSize)
        assertSame(l, l.drag(HomeCard.ANALYZER, CardEdge.BOTTOM, grow = true))
        l = l.drag(HomeCard.ANALYZER, CardEdge.BOTTOM, grow = false)
        assertEquals(CardSize.STRIP, l.analyzerSize)
        assertSame(l, l.drag(HomeCard.ANALYZER, CardEdge.BOTTOM, grow = false))
        l = l.drag(HomeCard.ANALYZER, CardEdge.RIGHT, grow = false)
        assertEquals(CardSize.HALF, l.analyzerSize)
        // Meia do Analisador é alta: ao aumentar para a direita vira Grande.
        assertEquals(CardSize.LARGE, l.drag(HomeCard.ANALYZER, CardEdge.RIGHT, grow = true).analyzerSize)

        var p = HomeLayout()
        p = p.drag(HomeCard.PRESET, CardEdge.BOTTOM, grow = true)
        assertEquals(CardSize.TALL, p.presetSize)
        p = p.drag(HomeCard.PRESET, CardEdge.RIGHT, grow = false)
        assertEquals(CardSize.HALF, p.presetSize)
        assertEquals(CardSize.MEDIUM, p.drag(HomeCard.PRESET, CardEdge.RIGHT, grow = true).presetSize)
        // Tamanho de outro cartão não entra.
        assertSame(p, p.withSize(HomeCard.PRESET, CardSize.STRIP))
        assertSame(p, p.drag(HomeCard.MASTER, CardEdge.BOTTOM, grow = true))
    }

    @Test
    fun twoHalvesInARowShareTheLine() {
        val l = HomeLayout()
            .withSize(HomeCard.ANALYZER, CardSize.HALF)
            .withSize(HomeCard.PRESET, CardSize.HALF)
        assertEquals(
            listOf(listOf(HomeCard.MASTER), listOf(HomeCard.ANALYZER, HomeCard.PRESET), listOf(HomeCard.PROFILE), listOf(HomeCard.EFFECTS)),
            l.rows(),
        )
        // Separados por outro cartão, cada um fica na sua linha (meia largura).
        val apart = l.move(HomeCard.PRESET, HomeCard.MASTER)
        assertEquals(apart.order.map { listOf(it) }, apart.rows())
        // Só um de meia largura: linha própria.
        val one = HomeLayout().withSize(HomeCard.ANALYZER, CardSize.HALF)
        assertEquals(one.order.map { listOf(it) }, one.rows())
    }

    @Test
    fun moveTakesTheTargetsPlace() {
        val d = HomeLayout()
        // Para cima: o Preset passa para o lugar do Analisador.
        assertEquals(
            listOf(HomeCard.MASTER, HomeCard.PRESET, HomeCard.ANALYZER, HomeCard.PROFILE, HomeCard.EFFECTS),
            d.move(HomeCard.PRESET, HomeCard.ANALYZER).order,
        )
        // Para baixo: a chave geral vai para depois dos Efeitos.
        assertEquals(
            listOf(HomeCard.ANALYZER, HomeCard.PRESET, HomeCard.PROFILE, HomeCard.EFFECTS, HomeCard.MASTER),
            d.move(HomeCard.MASTER, HomeCard.EFFECTS).order,
        )
        assertSame(d, d.move(HomeCard.PROFILE, HomeCard.PROFILE))
    }

    @Test
    fun jsonRoundTripAndBadFiles() {
        val l = HomeLayout(
            order = listOf(HomeCard.ANALYZER, HomeCard.PRESET, HomeCard.MASTER, HomeCard.EFFECTS, HomeCard.PROFILE),
            analyzerSize = CardSize.HALF,
            presetSize = CardSize.TALL,
            analyzerVisual = HomeVisual.WATERFALL,
            analyzerAfter = false,
            analyzerOpens = AnalyzerOpens.VISUAL,
            presetSpectrum = false,
            presetBackdrop = PresetBackdrop.SPECTROGRAM,
            presetShow = AnalyzerShow.AFTER,
            curveStyle = CurveStyle.BLOCKS,
            liveBadge = LiveBadge.NEVER,
        )
        assertEquals(l, HomeLayout.fromJson(JSONObject(l.toJson().toString())))
        // Arquivo sem "home" (app até 0.23): Início de sempre.
        assertEquals(HomeLayout(), HomeLayout.fromJson(null))
        // Cartão repetido, desconhecido ou faltando; tamanho de outro cartão.
        val bad = JSONObject()
            .put("order", org.json.JSONArray().put("preset").put("preset").put("radio").put("master"))
            .put("analyzerSize", "tall")
            .put("presetSize", "strip")
            .put("analyzerVisual", "laser")
        val r = HomeLayout.fromJson(bad)
        assertEquals(listOf(HomeCard.PRESET, HomeCard.MASTER, HomeCard.ANALYZER, HomeCard.PROFILE, HomeCard.EFFECTS), r.order)
        assertEquals(CardSize.STRIP, r.analyzerSize)
        assertEquals(CardSize.MEDIUM, r.presetSize)
        assertEquals(HomeVisual.WAVE, r.analyzerVisual)
    }

    @Test
    fun savedStateKeepsTheHome() {
        val l = HomeLayout(analyzerSize = CardSize.LARGE, liveBadge = LiveBadge.ALWAYS)
        val s = SavedState(home = l)
        assertEquals(l, SavedState.fromJson(JSONObject(s.toJson().toString())).home)
        assertFalse(HomeCard.MASTER.resizable)
        assertTrue(HomeCard.PRESET.customizable)
    }
}
