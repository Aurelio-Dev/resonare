package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import java.util.Locale
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Lê arquivos de texto do Equalizer APO, que é também o formato das
 * correções do AutoEQ (ParametricEQ.txt) e do que o REW exporta:
 *
 * ```
 * Preamp: -6.5 dB
 * Filter 1: ON LSC Fc 105 Hz Gain 6.7 dB Q 0.70
 * Filter 2: ON PK Fc 828 Hz Gain -3.1 dB Q 0.24
 * GraphicEQ: 20 -3.5; 50 -1.2; 1000 0; ...
 * ```
 *
 * O resultado vira uma correção de fone ([toCorrection]) ou um preset
 * ([toPreset]). Funções puras; nunca lançam exceção.
 */
object EqApoImport {

    const val SOURCE = "Equalizer APO / AutoEQ (.txt)"

    data class Parsed(
        val preampDb: Float,
        /** Filtros na ordem do arquivo; os "OFF" vêm com enabled = false. */
        val filters: List<ParametricBand>,
        /** Pontos de uma linha GraphicEQ (frequência, ganho), em ordem crescente; vazio se não houver. */
        val graphic: List<Pair<Double, Double>>,
        val notes: List<ImportNote>,
    )

    private val COMMAND = Regex("^\\s*([A-Za-z]+)(\\s*\\d+)?\\s*:(.*)$")
    private val LOOKS_LIKE = Regex("(?im)^\\s*(preamp|filter(\\s*\\d+)?|graphiceq)\\s*:")

    /** Comandos do Equalizer APO que o Resonare não tem como fazer (vão para o relatório). */
    private val UNSUPPORTED = mapOf(
        "convolution" to "convolução (resposta ao impulso)",
        "delay" to "atraso (Delay)",
        "copy" to "mistura de canais (Copy)",
        "include" to "inclusão de outro arquivo (Include)",
        "device" to "escolha de dispositivo (Device)",
        "stage" to "estágio (Stage)",
        "eval" to "expressões (Eval)",
        "if" to "condições (If)",
        "elseif" to "condições (If)",
        "else" to "condições (If)",
        "endif" to "condições (If)",
        "loudnesscorrection" to "correção de loudness",
        "vst" to "plugin VST",
    )

    /** Tem cara de arquivo do Equalizer APO / AutoEQ. */
    fun looksLike(text: String): Boolean = LOOKS_LIKE.containsMatchIn(text)

    /** null se não achar nada de EQ no texto. */
    fun parse(text: String): Parsed? {
        var preamp = 0.0
        val filters = mutableListOf<ParametricBand>()
        val graphic = mutableListOf<Pair<Double, Double>>()
        val notes = linkedSetOf<ImportNote>()
        var found = false
        // Seções "Channel:": vale o que é para todos os canais ou para o esquerdo.
        var channelOk = true
        var sawChannelSplit = false

        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val m = COMMAND.find(line) ?: continue
            val cmd = m.groupValues[1].lowercase(Locale.ROOT)
            val args = m.groupValues[3].trim()
            when (cmd) {
                "channel" -> {
                    val chans = args.uppercase(Locale.ROOT).split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
                    channelOk = chans.isEmpty() || "ALL" in chans || "L" in chans || "1" in chans
                    if (chans.isNotEmpty() && "ALL" !in chans) sawChannelSplit = true
                }
                "preamp" -> {
                    found = true
                    if (channelOk) preamp += number(args.split(Regex("\\s+")).firstOrNull()) ?: 0.0
                }
                "filter" -> {
                    found = true
                    if (!channelOk) continue
                    when (val f = parseFilter(args)) {
                        is FilterResult.Ok -> {
                            filters += f.band
                            f.note?.let { notes += it }
                        }
                        is FilterResult.Skipped -> notes += ImportNote(ImportNote.Kind.IGNORED, f.reason)
                        null -> Unit
                    }
                }
                "graphiceq" -> {
                    found = true
                    if (!channelOk) continue
                    graphic.clear()
                    args.split(';').forEach { p ->
                        val parts = p.trim().split(Regex("\\s+"))
                        val f = number(parts.getOrNull(0))
                        val g = number(parts.getOrNull(1))
                        if (f != null && g != null && f > 0) graphic += f to g
                    }
                    graphic.sortBy { it.first }
                }
                else -> UNSUPPORTED[cmd]?.let { notes += ImportNote(ImportNote.Kind.IGNORED, "$it: não existe no Resonare.") }
            }
        }
        if (!found) return null
        if (sawChannelSplit) {
            notes += ImportNote(
                ImportNote.Kind.INFO,
                "O arquivo tem ajustes separados por canal: usei os do canal esquerdo (ou de todos) nos dois lados.",
            )
        }
        return Parsed(preamp.toFloat(), filters, graphic, notes.toList())
    }

    private sealed interface FilterResult {
        data class Ok(val band: ParametricBand, val note: ImportNote? = null) : FilterResult
        data class Skipped(val reason: String) : FilterResult
    }

    private fun parseFilter(args: String): FilterResult? {
        val t = args.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (t.isEmpty()) return null
        var i = 0
        var enabled = true
        when (t[0].uppercase(Locale.ROOT)) {
            "ON" -> i = 1
            "OFF" -> { enabled = false; i = 1 }
        }
        val typeName = t.getOrNull(i)?.uppercase(Locale.ROOT) ?: return null
        i++
        // "LS 6dB" / "HS 12 dB": inclinação do shelf antes de Fc.
        var slopeDb: Double? = null
        if (t.getOrNull(i)?.uppercase(Locale.ROOT)?.endsWith("DB") == true && t[i].length > 2) {
            slopeDb = number(t[i].dropLast(2))
            i++
        } else if (number(t.getOrNull(i)) != null && t.getOrNull(i + 1)?.equals("dB", ignoreCase = true) == true) {
            slopeDb = number(t[i])
            i += 2
        }
        var fc: Double? = null
        var gain = 0.0
        var q: Double? = null
        while (i < t.size) {
            when (t[i].uppercase(Locale.ROOT)) {
                "FC" -> { fc = number(t.getOrNull(i + 1)); i += 2 }
                "GAIN" -> { gain = number(t.getOrNull(i + 1)) ?: 0.0; i += 2 }
                "Q" -> { q = number(t.getOrNull(i + 1)); i += 2 }
                "BW" -> {
                    // "BW Oct 1.5": largura em oitavas.
                    val n = number(t.getOrNull(i + 2)) ?: number(t.getOrNull(i + 1))
                    if (n != null && n > 0) {
                        val p = 2.0.pow(n)
                        q = sqrt(p) / (p - 1)
                    }
                    i += 3
                }
                else -> i++
            }
        }
        val type = when (typeName) {
            "PK", "PEQ", "MODAL" -> FilterType.PEAKING
            "LS", "LSC", "LSQ" -> FilterType.LOW_SHELF
            "HS", "HSC", "HSQ" -> FilterType.HIGH_SHELF
            "LP", "LPQ" -> FilterType.LOW_PASS
            "HP", "HPQ" -> FilterType.HIGH_PASS
            "NO" -> return FilterResult.Skipped("filtro rejeita-faixa (NO): não existe no Resonare.")
            "BP" -> return FilterResult.Skipped("filtro passa-faixa (BP): não existe no Resonare.")
            "AP" -> return FilterResult.Skipped("filtro passa-tudo (AP): não muda o som, só a fase.")
            "IIR" -> return FilterResult.Skipped("filtro IIR por coeficientes: não existe no Resonare.")
            else -> return FilterResult.Skipped("filtro do tipo \"$typeName\": não reconhecido.")
        }
        val f = fc ?: return FilterResult.Skipped("filtro $typeName sem frequência (Fc).")
        var note: ImportNote? = null
        val qFinal = q ?: when {
            slopeDb != null && slopeDb < 9 -> {
                note = ImportNote(
                    ImportNote.Kind.APPROX,
                    "Shelf de 6 dB/oitava aproximado por um de 12 dB/oitava mais suave (Q 0,5).",
                )
                0.5
            }
            else -> 0.7071
        }
        return FilterResult.Ok(ParametricBand(enabled, type, f.toFloat(), gain.toFloat(), qFinal.toFloat()), note)
    }

    /** Número com ponto ou vírgula decimal. */
    private fun number(s: String?): Double? =
        s?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }

    /** Filtros trazidos para as faixas do Resonare; avisa o que mudou. */
    private fun clampFilters(list: List<ParametricBand>, max: Int, notes: MutableList<ImportNote>): List<ParametricBand> {
        if (list.size > max) {
            notes += ImportNote(ImportNote.Kind.IGNORED, "${list.size - max} filtro(s) além do ${max}º (o máximo é $max).")
        }
        var clamped = false
        val out = list.take(max).map { b ->
            val c = b.copy(
                frequencyHz = b.frequencyHz.coerceIn(ParametricEq.MIN_FREQ_HZ, ParametricEq.MAX_FREQ_HZ),
                gainDb = b.gainDb.coerceIn(-ParametricEq.MAX_GAIN_DB, ParametricEq.MAX_GAIN_DB),
                q = b.q.coerceIn(ParametricEq.MIN_Q, ParametricEq.MAX_Q),
            )
            if (c != b) clamped = true
            c
        }
        if (clamped) {
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Algum filtro passou dos limites (20 Hz a 20 kHz, ±15 dB, Q 0,1 a 12) e foi trazido para dentro.",
            )
        }
        return out
    }

    sealed interface CorrectionResult {
        data class Ok(val correction: HeadphoneCorrection, val notes: List<ImportNote>) : CorrectionResult
        data class Failed(val message: String) : CorrectionResult
    }

    /** Arquivo -> correção do fone. Só filtros paramétricos (até 16). */
    fun toCorrection(text: String, fileName: String): CorrectionResult {
        val p = parse(text)
            ?: return CorrectionResult.Failed(
                "Esse arquivo não parece um ParametricEQ.txt (AutoEQ) nem uma configuração do Equalizer APO.",
            )
        val notes = p.notes.toMutableList()
        val active = p.filters.filter { it.enabled }
        if (active.isEmpty()) {
            return CorrectionResult.Failed(
                if (p.graphic.isNotEmpty()) {
                    "Esse arquivo é um GraphicEQ. Para a correção do fone use o ParametricEQ.txt do mesmo modelo " +
                        "(o GraphicEQ dá para importar como preset, em \"Importar\" nos presets)."
                } else {
                    "O arquivo não tem nenhum filtro ligado."
                },
            )
        }
        if (p.graphic.isNotEmpty()) {
            notes += ImportNote(ImportNote.Kind.IGNORED, "linha GraphicEQ (o arquivo também tem filtros paramétricos, que foram usados).")
        }
        val filters = clampFilters(active, HeadphoneCorrection.MAX_FILTERS, notes)
        val preamp = p.preampDb.coerceIn(HeadphoneCorrection.MIN_PREAMP_DB, HeadphoneCorrection.MAX_PREAMP_DB)
        if (preamp != p.preampDb) {
            notes += ImportNote(ImportNote.Kind.APPROX, "Pré-amp de ${fmt(p.preampDb)} dB ficou em ${fmt(preamp)} dB.")
        }
        val name = modelName(fileName).take(HeadphoneCorrection.MAX_NAME_LENGTH)
        val c = HeadphoneCorrection(name = name, source = "Arquivo importado", preampDb = preamp, filters = filters)
        return CorrectionResult.Ok(c, notes)
    }

    /** Arquivo -> preset (vai para o EQ paramétrico, ou para o gráfico de 31 bandas se for GraphicEQ). */
    fun toPreset(text: String, fileName: String): ImportedPreset? {
        val p = parse(text) ?: return null
        val notes = p.notes.toMutableList()
        val name = PresetFile.baseName(modelName(fileName))
        val base = EqSettings()
        val settings: EqSettings
        if (p.filters.isNotEmpty()) {
            val filters = clampFilters(p.filters, ParametricEq.MAX_BANDS, notes)
            if (p.graphic.isNotEmpty()) {
                notes += ImportNote(ImportNote.Kind.IGNORED, "linha GraphicEQ (usei os filtros paramétricos do arquivo).")
            }
            settings = base.copy(
                eqMode = EqMode.PARAMETRIC,
                parametric = ParametricEq(filters),
                preampDb = preampForPreset(p.preampDb, notes),
            )
            notes += ImportNote(ImportNote.Kind.OK, "${filters.size} filtro(s) no EQ paramétrico.")
        } else if (p.graphic.isNotEmpty()) {
            val fit = EqFit.fit(p.graphic.map { it.first }, p.graphic.map { it.second }, GraphicLayout.BANDS_31)
            settings = base.copy(
                eqMode = EqMode.GRAPHIC,
                graphic = GraphicEq(GraphicLayout.BANDS_31, fit.gainsDb),
                preampDb = preampForPreset(p.preampDb + fit.offsetDb, notes),
            )
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "GraphicEQ (${p.graphic.size} pontos) levado para o EQ gráfico de 31 bandas " +
                    "(diferença máxima ${fmt(fit.maxErrorDb)} dB).",
            )
        } else {
            return null
        }
        notes += ImportNote(
            ImportNote.Kind.INFO,
            "Se for a correção de um fone, use o cartão \"Correção do fone\": ela fica junto do seu EQ em vez de substituí-lo.",
        )
        return ImportedPreset(name, settings, SOURCE, notes)
    }

    private fun preampForPreset(db: Float, notes: MutableList<ImportNote>): Float {
        val v = db.coerceIn(SettingsJson.PREAMP_MIN_DB, SettingsJson.PREAMP_MAX_DB)
        if (v != db) notes += ImportNote(ImportNote.Kind.APPROX, "Pré-amp de ${fmt(db)} dB ficou em ${fmt(v)} dB.")
        return v
    }

    /** "QCY T13 ParametricEQ.txt" -> "QCY T13". */
    fun modelName(fileName: String): String {
        var n = fileName.substringAfterLast('/').substringAfterLast('\\')
        n = n.replace(Regex("(?i)\\.txt$"), "")
        n = n.replace(Regex("(?i)\\s*(ParametricEQ|GraphicEQ|FixedBandEQ|config)$"), "")
        return Presets.cleanName(n.replace('_', ' ')).ifEmpty { "Fone importado" }
    }

    private fun fmt(v: Float) = String.format(Locale.ROOT, "%.1f", v).replace('.', ',')
}
