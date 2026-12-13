package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import java.text.Normalizer
import java.util.Locale

/** Um fone do banco do AutoEQ. [filters] fica em texto até alguém escolher o fone. */
data class AutoEqEntry(
    val name: String,
    /** Quem mediu: "oratory1990", "crinacle", "Rtings"... */
    val source: String,
    /** "in-ear", "over-ear", "earbud" ou vazio. */
    val form: String,
    val preampDb: Float,
    val filters: String,
) {
    val formLabel: String
        get() = when (form) {
            "in-ear" -> "intra-auricular"
            "over-ear" -> "headphone"
            "earbud" -> "earbud"
            else -> ""
        }
}

/**
 * Banco do AutoEQ (https://github.com/jaakkopasanen/AutoEq, licença MIT)
 * embutido no app: os mais de 6.000 fones da lista recomendada, cada um com a
 * correção paramétrica pronta para a curva Harman. Funciona sem internet.
 *
 * O arquivo é gerado por tools/autoeq/gerar_banco.py: uma linha de cabeçalho
 * ("# AutoEq <commit> <data> <quantidade>") e uma linha por fone, campos
 * separados por TAB: nome, fonte, formato, pré-amp, filtros
 * ("PK:828:-3.1:0.24;LSC:105:6.7:0.7;...").
 */
class AutoEqDb(val entries: List<AutoEqEntry>, val commit: String = "", val date: String = "") {

    data class Hit(val entry: AutoEqEntry, val score: Int)

    /**
     * [exact]: todos os termos da busca estão no nome. Se nenhum fone tem
     * todos, [hits] traz os parecidos (que têm mais termos em comum, ex.: a
     * mesma marca) e [exact] = false.
     */
    data class Search(val query: String, val hits: List<Hit>, val exact: Boolean)

    private class Indexed(val entry: AutoEqEntry, val words: List<String>, val compact: String)

    private val index: List<Indexed> = entries.map {
        val words = words(it.name)
        Indexed(it, words, words.joinToString(""))
    }

    fun search(query: String, limit: Int = 40): Search {
        val terms = words(query).distinct()
        if (terms.isEmpty()) return Search(query, emptyList(), exact = true)
        val joined = terms.joinToString("")
        val exact = mutableListOf<Hit>()
        val partial = mutableListOf<Pair<Int, Hit>>()
        for (ix in index) {
            var matched = 0
            var score = 0
            for (t in terms) {
                when {
                    t in ix.words -> { matched++; score += 30 }
                    ix.words.any { it.startsWith(t) } -> { matched++; score += 20 }
                    ix.compact.contains(t) -> { matched++; score += 10 }
                }
            }
            // "aily buds" acha "AilyBuds" e "ailybuds" acha "Aily Buds".
            val whole = ix.compact.contains(joined)
            if (whole) score += 25
            if (ix.compact.startsWith(joined)) score += 15
            if (ix.compact == joined) score += 100
            // Nomes mais curtos primeiro (o modelo "puro" antes das variações).
            score -= ix.compact.length / 4
            when {
                matched == terms.size || whole -> exact += Hit(ix.entry, score)
                matched > 0 -> partial += matched to Hit(ix.entry, score)
            }
        }
        if (exact.isNotEmpty()) {
            return Search(query, exact.sortedWith(compareBy({ -it.score }, { it.entry.name })).take(limit), exact = true)
        }
        val best = partial.sortedWith(compareBy({ -it.first }, { -it.second.score }, { it.second.entry.name }))
        return Search(query, best.take(limit).map { it.second }, exact = false)
    }

    companion object {
        const val ASSET = "autoeq/autoeq.tsv.gz"
        const val URL = "https://github.com/jaakkopasanen/AutoEq"

        fun parse(lines: Sequence<String>): AutoEqDb {
            var commit = ""
            var date = ""
            val list = ArrayList<AutoEqEntry>(6500)
            for (line in lines) {
                if (line.startsWith("#")) {
                    val parts = line.removePrefix("#").trim().split(' ')
                    if (parts.getOrNull(0) == "AutoEq") {
                        commit = parts.getOrElse(1) { "" }
                        date = parts.getOrElse(2) { "" }
                    }
                    continue
                }
                val f = line.split('\t')
                if (f.size < 5 || f[0].isBlank() || f[4].isBlank()) continue
                list += AutoEqEntry(f[0], f[1], f[2], f[3].toFloatOrNull() ?: 0f, f[4])
            }
            return AutoEqDb(list, commit, date)
        }

        /** Filtros de um fone. Tipos: PK (sino), LSC/HSC (prateleiras). */
        fun filters(entry: AutoEqEntry): List<ParametricBand> = entry.filters.split(';').mapNotNull { s ->
            val p = s.split(':')
            if (p.size != 4) return@mapNotNull null
            val type = when (p[0]) {
                "PK" -> FilterType.PEAKING
                "LSC" -> FilterType.LOW_SHELF
                "HSC" -> FilterType.HIGH_SHELF
                else -> return@mapNotNull null
            }
            val fc = p[1].toFloatOrNull() ?: return@mapNotNull null
            val gain = p[2].toFloatOrNull() ?: return@mapNotNull null
            val q = p[3].toFloatOrNull() ?: return@mapNotNull null
            ParametricBand(
                true, type,
                fc.coerceIn(ParametricEq.MIN_FREQ_HZ, ParametricEq.MAX_FREQ_HZ),
                gain.coerceIn(-ParametricEq.MAX_GAIN_DB, ParametricEq.MAX_GAIN_DB),
                q.coerceIn(ParametricEq.MIN_Q, ParametricEq.MAX_Q),
            )
        }.take(HeadphoneCorrection.MAX_FILTERS)

        fun toCorrection(entry: AutoEqEntry) = HeadphoneCorrection(
            name = entry.name.take(HeadphoneCorrection.MAX_NAME_LENGTH),
            source = "AutoEQ · medição ${entry.source}",
            preampDb = entry.preampDb.coerceIn(HeadphoneCorrection.MIN_PREAMP_DB, HeadphoneCorrection.MAX_PREAMP_DB),
            filters = filters(entry),
        )

        /** Minúsculas, sem acento, só letras e números: "QCY-T13 (ANC)" -> [qcy, t13, anc]. */
        fun words(s: String): List<String> =
            Normalizer.normalize(s, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotEmpty() }
    }
}
