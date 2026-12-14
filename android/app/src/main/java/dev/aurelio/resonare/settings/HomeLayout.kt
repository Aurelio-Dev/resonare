package dev.aurelio.resonare.settings

import org.json.JSONArray
import org.json.JSONObject

/** Cartões do Início, na ordem de fábrica. */
enum class HomeCard(val id: String, val label: String) {
    MASTER("master", "Chave geral"),
    ANALYZER("analyzer", "Analisador"),
    PRESET("preset", "Preset e curva"),
    PROFILE("profile", "Perfil"),
    EFFECTS("effects", "Efeitos");

    /** Tamanhos que o cartão aceita, do menor para o maior (vazio = tamanho fixo). */
    val sizes: List<CardSize>
        get() = when (this) {
            ANALYZER -> listOf(CardSize.HALF, CardSize.STRIP, CardSize.LARGE)
            PRESET -> listOf(CardSize.HALF, CardSize.MEDIUM, CardSize.TALL)
            else -> emptyList()
        }

    val resizable: Boolean get() = sizes.isNotEmpty()

    /** Tem janela para escolher o que mostra (tocar no cartão no modo de edição). */
    val customizable: Boolean get() = this == ANALYZER || this == PRESET

    companion object {
        fun byId(id: String?): HomeCard? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Tamanho de um cartão. [half] = meia largura (dois ficam lado a lado);
 * os outros ocupam a largura toda, com alturas diferentes.
 */
enum class CardSize(val id: String, val label: String, val half: Boolean = false) {
    HALF("half", "Meia", half = true),
    STRIP("strip", "Faixa"),
    MEDIUM("medium", "Médio"),
    LARGE("large", "Grande"),
    TALL("tall", "Alto");

    companion object {
        fun byId(id: String?): CardSize? = entries.firstOrNull { it.id == id }
    }
}

/** Borda de um cartão que dá para puxar no modo de edição. */
enum class CardEdge { RIGHT, BOTTOM }

/** O que o cartão Analisador desenha no Início. */
enum class HomeVisual(val id: String, val label: String, val history: Boolean = false) {
    WAVE("wave", "Onda"),
    BARS("bars", "Barras"),
    SPECTRUM("spectrum", "Espectro"),
    WATERFALL("waterfall", "Cascata 3D", history = true),
    SPECTROGRAM("spectrogram", "Espectrograma", history = true),
    NEEDLES("needles", "Ponteiros"),
    LEVEL("level", "Nível"),
    NAME("name", "Só o nome");

    companion object {
        fun byId(id: String?): HomeVisual? = entries.firstOrNull { it.id == id }
    }
}

/** O que abre ao tocar no cartão Analisador. */
enum class AnalyzerOpens(val id: String, val label: String) {
    LAST("last", "Onde parei"),
    MEASURE("measure", "Medir"),
    VISUAL("visual", "Visualizar");

    companion object {
        fun byId(id: String?): AnalyzerOpens? = entries.firstOrNull { it.id == id }
    }
}

/** Desenho da curva no cartão do preset. */
/** O que fica atrás da curva do cartão do preset (com "Espectro ao vivo" ligado). */
enum class PresetBackdrop(val id: String, val label: String, val visual: HomeVisual) {
    SPECTRUM("spectrum", "Espectro", HomeVisual.SPECTRUM),
    WATERFALL("waterfall", "Cascata 3D", HomeVisual.WATERFALL),
    SPECTROGRAM("spectrogram", "Espectrograma", HomeVisual.SPECTROGRAM);

    companion object {
        fun byId(id: String?): PresetBackdrop? = entries.firstOrNull { it.id == id }
    }
}

enum class CurveStyle(val id: String, val label: String) {
    LINE("line", "Linha"),
    BLOCKS("blocks", "Blocos de LED");

    companion object {
        fun byId(id: String?): CurveStyle? = entries.firstOrNull { it.id == id }
    }
}

/** Aviso "● espectro ao vivo" do cartão do preset. */
enum class LiveBadge(val id: String, val label: String) {
    PULSE("pulse", "Pisca e some"),
    ALWAYS("always", "Sempre"),
    NEVER("never", "Nunca");

    companion object {
        fun byId(id: String?): LiveBadge? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Como o Início está montado: ordem dos cartões, tamanho dos que mudam de
 * tamanho e o que o Analisador e o cartão do preset mostram. Só aparência.
 */
data class HomeLayout(
    val order: List<HomeCard> = HomeCard.entries.toList(),
    val analyzerSize: CardSize = CardSize.STRIP,
    val presetSize: CardSize = CardSize.MEDIUM,
    val analyzerVisual: HomeVisual = HomeVisual.WAVE,
    /** Som desenhado no cartão: o que sai do Resonare (true) ou o que chega dos apps. */
    val analyzerAfter: Boolean = true,
    val analyzerOpens: AnalyzerOpens = AnalyzerOpens.LAST,
    /** Espectro ao vivo atrás da curva do preset. */
    val presetSpectrum: Boolean = true,
    /** Desenho atrás da curva quando [presetSpectrum] está ligado. */
    val presetBackdrop: PresetBackdrop = PresetBackdrop.SPECTRUM,
    val presetShow: AnalyzerShow = AnalyzerShow.BOTH,
    val curveStyle: CurveStyle = CurveStyle.LINE,
    val liveBadge: LiveBadge = LiveBadge.PULSE,
) {
    fun sizeOf(card: HomeCard): CardSize? = when (card) {
        HomeCard.ANALYZER -> analyzerSize
        HomeCard.PRESET -> presetSize
        else -> null
    }

    /** Muda o tamanho (ignora tamanho que o cartão não aceita). */
    fun withSize(card: HomeCard, size: CardSize): HomeLayout = when {
        size !in card.sizes -> this
        card == HomeCard.ANALYZER -> copy(analyzerSize = size)
        card == HomeCard.PRESET -> copy(presetSize = size)
        else -> this
    }

    /** Ocupa meia largura (fica ao lado de outro cartão de meia largura). */
    fun isHalf(card: HomeCard): Boolean = sizeOf(card)?.half == true

    /**
     * Bordas que dá para puxar e para que lado: true = aumenta (borda acesa),
     * false = só diminui (borda apagada).
     */
    fun edges(card: HomeCard): Map<CardEdge, Boolean> {
        val size = sizeOf(card) ?: return emptyMap()
        val full = card.sizes.filter { !it.half }
        return if (size.half) {
            mapOf(CardEdge.RIGHT to true)
        } else buildMap {
            put(CardEdge.RIGHT, false)
            put(CardEdge.BOTTOM, size != full.last())
        }
    }

    /**
     * Puxou a borda [edge] para fora ([grow] = true) ou para dentro. Devolve o
     * mesmo layout se não der para mudar para esse lado.
     *  - Direita: meia largura ↔ largura toda (volta na altura de cada um).
     *  - Baixo: troca entre as alturas da largura toda.
     */
    fun drag(card: HomeCard, edge: CardEdge, grow: Boolean): HomeLayout {
        val size = sizeOf(card) ?: return this
        val full = card.sizes.filter { !it.half }
        val next = when (edge) {
            CardEdge.RIGHT -> when {
                grow && size.half -> if (card == HomeCard.ANALYZER) CardSize.LARGE else full.first()
                !grow && !size.half -> CardSize.HALF
                else -> null
            }
            CardEdge.BOTTOM -> {
                val i = full.indexOf(size)
                when {
                    i < 0 -> null
                    grow -> full.getOrNull(i + 1)
                    else -> full.getOrNull(i - 1)
                }
            }
        } ?: return this
        return withSize(card, next)
    }

    /**
     * Linhas do Início: cada cartão numa linha, menos dois de meia largura
     * seguidos, que dividem a linha.
     */
    fun rows(): List<List<HomeCard>> {
        val out = mutableListOf<List<HomeCard>>()
        var i = 0
        while (i < order.size) {
            val c = order[i]
            val n = order.getOrNull(i + 1)
            if (isHalf(c) && n != null && isHalf(n)) {
                out += listOf(c, n)
                i += 2
            } else {
                out += listOf(c)
                i++
            }
        }
        return out
    }

    /** Leva [card] para o lugar de [target] (os outros andam uma casa). */
    fun move(card: HomeCard, target: HomeCard): HomeLayout {
        if (card == target) return this
        val from = order.indexOf(card)
        val to = order.indexOf(target)
        if (from < 0 || to < 0) return this
        val list = order.toMutableList()
        list.removeAt(from)
        list.add(to, card)
        return copy(order = list)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("order", JSONArray().apply { order.forEach { put(it.id) } })
        put("analyzerSize", analyzerSize.id)
        put("presetSize", presetSize.id)
        put("analyzerVisual", analyzerVisual.id)
        put("analyzerAfter", analyzerAfter)
        put("analyzerOpens", analyzerOpens.id)
        put("presetSpectrum", presetSpectrum)
        put("presetBackdrop", presetBackdrop.id)
        put("presetShow", presetShow.id)
        put("curveStyle", curveStyle.id)
        put("liveBadge", liveBadge.id)
    }

    companion object {
        /** Lê o que foi salvo; o que faltar ou não der para ler fica no padrão. */
        fun fromJson(o: JSONObject?): HomeLayout {
            val d = HomeLayout()
            o ?: return d
            val order = buildList {
                val arr = o.optJSONArray("order") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val c = HomeCard.byId(arr.optString(i)) ?: continue
                    if (c !in this) add(c)
                }
                // Cartão novo (de uma versão mais nova do app) ou faltando: entra no fim.
                HomeCard.entries.forEach { if (it !in this) add(it) }
            }
            return HomeLayout(
                order = order,
                analyzerSize = CardSize.byId(o.optString("analyzerSize"))?.takeIf { it in HomeCard.ANALYZER.sizes } ?: d.analyzerSize,
                presetSize = CardSize.byId(o.optString("presetSize"))?.takeIf { it in HomeCard.PRESET.sizes } ?: d.presetSize,
                analyzerVisual = HomeVisual.byId(o.optString("analyzerVisual")) ?: d.analyzerVisual,
                analyzerAfter = o.optBoolean("analyzerAfter", d.analyzerAfter),
                analyzerOpens = AnalyzerOpens.byId(o.optString("analyzerOpens")) ?: d.analyzerOpens,
                presetSpectrum = o.optBoolean("presetSpectrum", d.presetSpectrum),
                presetBackdrop = PresetBackdrop.byId(o.optString("presetBackdrop")) ?: d.presetBackdrop,
                presetShow = AnalyzerShow.byId(o.optString("presetShow")) ?: d.presetShow,
                curveStyle = CurveStyle.byId(o.optString("curveStyle")) ?: d.curveStyle,
                liveBadge = LiveBadge.byId(o.optString("liveBadge")) ?: d.liveBadge,
            )
        }
    }
}
