package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqBand
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import dev.aurelio.resonare.audio.SaturationKind
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor

/**
 * Predefinição de EQ que vem com o app (Rock, Pop, Reforço vocal...).
 *
 * Cada uma é desenhada uma vez só, como poucos filtros suaves ([bands]): uma
 * prateleira nos graves, um ou dois sinos nos médios, uma prateleira nos
 * agudos. No paramétrico esses filtros entram como estão; no gráfico (5 a 31
 * bandas) a curva deles é levada para as bandas fixas pelo [EqFit], a mesma
 * conta de trocar o número de bandas. Assim o Rock soa igual com 5 ou com 31
 * bandas, só fica mais detalhado com mais.
 */
data class FactoryPreset(
    /** Fixo: não muda com o nome (serve para testes e para achar a predefinição). */
    val id: String,
    val name: String,
    /** Uma linha sobre o som, para a lista. */
    val summary: String,
    val group: FactoryPresets.Group,
    val bands: List<EqBand>,
    /**
     * Saturação de cada banda (mesma ordem de [bands]; vazio = sem saturação).
     * Com saturação, a predefinição vale só no EQ paramétrico: aplicar troca
     * para o paramétrico e liga a "Saturação na curva".
     */
    val saturation: List<Pair<Float, SaturationKind>> = emptyList(),
) {
    val saturated: Boolean get() = saturation.any { it.first > 0f }
}

/**
 * As predefinições do app. Mexem só no EQ (bandas e pré-amp): não ligam nem
 * desligam efeitos e não tocam na correção do fone, no perfil auditivo, no
 * volume e no balanço. O modo do EQ (gráfico ou paramétrico) e o número de
 * bandas que o usuário escolheu ficam como estão, menos nas do grupo "Com
 * saturação": a saturação só existe no paramétrico, então elas trocam para
 * ele e ligam a "Saturação na curva".
 */
object FactoryPresets {

    enum class Group(val label: String) { GENRES("Gêneros"), TUNING("Ajustes rápidos"), SATURATION("Com saturação") }

    private fun ls(hz: Double, db: Double, q: Double = 0.7071) = EqBand(FilterType.LOW_SHELF, hz, db, q)
    private fun pk(hz: Double, db: Double, q: Double) = EqBand(FilterType.PEAKING, hz, db, q)
    private fun hs(hz: Double, db: Double, q: Double = 0.7071) = EqBand(FilterType.HIGH_SHELF, hz, db, q)
    private val none = 0f to SaturationKind.TUBE
    private fun tube(amount: Float) = amount to SaturationKind.TUBE
    private fun tape(amount: Float) = amount to SaturationKind.TAPE

    val ALL: List<FactoryPreset> = listOf(
        FactoryPreset(
            "rock", "Rock", "Graves e agudos com punch, guitarras e voz à frente", Group.GENRES,
            listOf(ls(90.0, 4.0), pk(450.0, -2.0, 0.9), pk(3000.0, 2.0, 1.0), hs(9000.0, 3.0)),
        ),
        FactoryPreset(
            "pop", "Pop", "Voz em destaque, grave firme e brilho leve", Group.GENRES,
            listOf(ls(100.0, 2.0), pk(300.0, -1.5, 1.0), pk(2500.0, 3.0, 0.8), hs(12000.0, 1.5)),
        ),
        FactoryPreset(
            "rnb", "R&B", "Grave cheio e quente, agudos suaves", Group.GENRES,
            listOf(ls(70.0, 5.0), pk(400.0, -1.5, 0.9), pk(3000.0, 1.5, 1.0), hs(10000.0, 2.0)),
        ),
        FactoryPreset(
            "hiphop", "Hip-hop", "Subgrave forte e voz clara", Group.GENRES,
            listOf(ls(60.0, 6.0), pk(300.0, -2.0, 1.0), pk(2500.0, 1.5, 1.0), hs(10000.0, 2.5)),
        ),
        FactoryPreset(
            "electronic", "Eletrônica", "Grave profundo e agudos com brilho (em V)", Group.GENRES,
            listOf(ls(60.0, 5.0), pk(700.0, -2.0, 0.7), pk(5000.0, 1.0, 1.0), hs(12000.0, 4.0)),
        ),
        FactoryPreset(
            "jazz", "Jazz", "Quente e natural, metais e pratos com ar", Group.GENRES,
            listOf(ls(120.0, 2.5), pk(800.0, -1.0, 0.7), pk(3000.0, 1.0, 0.9), hs(12000.0, 2.0)),
        ),
        FactoryPreset(
            "classical", "Clássica", "Quase plano: um pouco de calor e de ar", Group.GENRES,
            listOf(ls(70.0, 2.0), pk(2500.0, -1.0, 0.7), hs(12000.0, 2.0)),
        ),
        FactoryPreset(
            "acoustic", "Acústico", "Corpo no violão e presença na voz", Group.GENRES,
            listOf(pk(180.0, 1.5, 0.9), pk(600.0, -1.0, 1.0), pk(3000.0, 2.0, 1.0), hs(12000.0, 2.0)),
        ),
        FactoryPreset(
            "vocal", "Reforço vocal", "Voz na frente, menos grave embolando", Group.TUNING,
            listOf(ls(120.0, -3.0), pk(1000.0, 2.0, 0.8), pk(3000.0, 3.5, 1.2), hs(12000.0, -1.0)),
        ),
        FactoryPreset(
            "bass_boost", "Reforço de graves", "Mais grave, o resto igual", Group.TUNING,
            listOf(ls(100.0, 6.0)),
        ),
        FactoryPreset(
            "bass_cut", "Redução de graves", "Menos grave: alivia fones com grave demais", Group.TUNING,
            listOf(ls(150.0, -6.0)),
        ),
        FactoryPreset(
            "treble_boost", "Reforço de agudos", "Mais detalhe e brilho", Group.TUNING,
            listOf(hs(6000.0, 6.0)),
        ),
        FactoryPreset(
            "podcast", "Podcast", "Voz falada clara, sem ronco nem chiado", Group.TUNING,
            listOf(ls(100.0, -6.0), pk(300.0, -2.5, 1.2), pk(2500.0, 3.0, 0.9), pk(6500.0, -1.5, 2.0), hs(12000.0, -2.0)),
        ),
        FactoryPreset(
            "low_volume", "Volume baixo", "Graves e agudos para ouvir baixinho sem perder corpo", Group.TUNING,
            listOf(ls(80.0, 5.0), pk(2500.0, -0.5, 0.7), hs(10000.0, 3.0)),
        ),
        FactoryPreset(
            "night", "Noturno", "Menos grave que atravessa a parede, voz em destaque", Group.TUNING,
            listOf(ls(120.0, -4.0), pk(2000.0, 2.0, 0.7), hs(8000.0, -2.0)),
        ),
        // Com saturação (só no paramétrico e no modo captura).
        FactoryPreset(
            "sat_tape_bass", "Grave de fita", "Fita só no grave: encorpado e redondo", Group.SATURATION,
            listOf(ls(90.0, 3.0), pk(1000.0, 0.0, 0.7), hs(12000.0, 1.0)),
            listOf(tape(0.55f), none, none),
        ),
        FactoryPreset(
            "sat_warm_voice", "Voz quente", "Válvula em 2 a 4 kHz: voz com corpo e presença", Group.SATURATION,
            listOf(ls(100.0, -2.0), pk(3000.0, 2.0, 0.9), hs(12000.0, 0.5)),
            listOf(none, tube(0.5f), none),
        ),
        FactoryPreset(
            "sat_analog", "Analógico suave", "Um pouco de fita e válvula em três faixas", Group.SATURATION,
            listOf(ls(100.0, 1.5), pk(1000.0, 0.0, 0.7), hs(10000.0, 1.5)),
            listOf(tape(0.3f), tube(0.25f), tube(0.2f)),
        ),
        FactoryPreset(
            "sat_tube_air", "Brilho de válvula", "Válvula nos agudos: brilho sem chiar", Group.SATURATION,
            listOf(ls(100.0, 0.0), pk(1000.0, 0.0, 0.7), hs(8000.0, 2.5)),
            listOf(none, none, tube(0.5f)),
        ),
        FactoryPreset(
            "sat_lofi", "Lo-fi quente", "Grave de fita, médio de válvula e agudo abafado", Group.SATURATION,
            listOf(ls(150.0, 2.0), pk(1500.0, 1.5, 0.7), hs(6000.0, -6.0)),
            listOf(tape(0.7f), tube(0.5f), none),
        ),
    )

    fun byId(id: String): FactoryPreset? = ALL.firstOrNull { it.id == id }

    /** Bandas e pré-amp de uma predefinição numa disposição do gráfico. */
    data class Graphic(val gainsDb: List<Float>, val preampDb: Float)

    private val cache = ConcurrentHashMap<String, Graphic>()

    /**
     * A predefinição levada para as bandas de [layout] (guardado: a conta só é
     * feita uma vez por predefinição e disposição).
     */
    fun graphic(p: FactoryPreset, layout: GraphicLayout): Graphic =
        cache.getOrPut(p.id + "@" + layout.id) {
            val r = EqFit.fitBands(p.bands, layout)
            val gains = layout.bands.mapIndexed { i, d -> EqBand(d.type, d.frequencyHz, r.gainsDb[i].toDouble(), d.q) }
            Graphic(r.gainsDb, headroomPreamp(gains, r.offsetDb.toDouble()))
        }

    /** Já calculada? (para saber se dá para responder na hora, sem conta). */
    fun isReady(p: FactoryPreset, layout: GraphicLayout) = cache.containsKey(p.id + "@" + layout.id)

    /**
     * Aplica [p] ao EQ de [current], no modo e na disposição que estão em uso.
     * Só mudam as bandas do modo atual e o pré-amp; todo o resto fica.
     */
    fun apply(p: FactoryPreset, current: EqSettings): EqSettings = when {
        p.saturated -> {
            val es = current.eqSaturation
            current.copy(
                eqMode = EqMode.PARAMETRIC,
                parametric = parametricOf(p),
                preampDb = headroomPreamp(p.bands, 0.0),
                eqSaturation = es.copy(enabled = true, dose = if (es.dose == 0f) 1f else es.dose),
            )
        }
        current.eqMode == EqMode.PARAMETRIC -> current.copy(
            parametric = parametricOf(p),
            preampDb = headroomPreamp(p.bands, 0.0),
        )
        else -> {
            val layout = current.graphic.layout
            val g = graphic(p, layout)
            current.copy(graphic = GraphicEq(layout, g.gainsDb), preampDb = g.preampDb)
        }
    }

    private fun parametricOf(p: FactoryPreset) = ParametricEq(
        p.bands.mapIndexed { i, b ->
            val (amount, kind) = p.saturation.getOrElse(i) { none }
            ParametricBand(true, b.type, b.frequencyHz.toFloat(), b.gainDb.toFloat(), b.q.toFloat(), saturation = amount, saturationKind = kind)
        },
    )

    /**
     * A predefinição que bate com o EQ atual, ou null. Só olha o EQ (bandas do
     * modo atual e pré-amp): ajustar um efeito por cima continua mostrando o
     * nome. Com [computeMissing] = false não faz conta nova: se faltar alguma
     * disposição no cache, responde null (a tela pede de novo fora da thread
     * principal).
     */
    fun active(current: EqSettings, computeMissing: Boolean = true): FactoryPreset? {
        if (current.eqMode == EqMode.GRAPHIC) {
            val layout = current.graphic.layout
            if (current.graphic.isFlat) return null
            if (!computeMissing && ALL.any { !it.saturated && !isReady(it, layout) }) return null
        }
        return ALL.firstOrNull { sameEq(apply(it, current), current) }
    }

    private fun sameEq(a: EqSettings, b: EqSettings) =
        a.preampDb == b.preampDb && a.eqMode == b.eqMode &&
            if (a.eqMode == EqMode.PARAMETRIC) a.parametric == b.parametric else a.graphic == b.graphic

    /** Calcula de antemão todas as predefinições de uma disposição (fora da thread principal). */
    fun warmUp(layout: GraphicLayout) = ALL.filter { !it.saturated }.forEach { graphic(it, layout) }

    /**
     * Pré-amp que deixa o ponto mais alto da curva em 0 dB (curvas que só
     * reforçam pedem pré-amp negativo, senão o som estoura). [offsetDb] é o
     * ganho geral que veio do ajuste das bandas. Arredondado para baixo de
     * 0,5 em 0,5 dB e nunca positivo: predefinição não aumenta o volume.
     */
    internal fun headroomPreamp(bands: List<EqBand>, offsetDb: Double): Float {
        var peak = Double.NEGATIVE_INFINITY
        for (f in GRID) peak = maxOf(peak, EqCurve.totalDb(bands, f))
        val pre = offsetDb - maxOf(0.0, peak + offsetDb)
        val stepped = floor(pre * 2 + 1e-6) / 2
        return stepped.coerceIn(SettingsJson.PREAMP_MIN_DB.toDouble(), 0.0).toFloat()
    }

    private val GRID: DoubleArray = EqCurve.logGrid(256)
}
