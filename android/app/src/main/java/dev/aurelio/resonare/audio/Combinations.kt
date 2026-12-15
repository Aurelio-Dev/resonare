package dev.aurelio.resonare.audio

import dev.aurelio.resonare.settings.SettingsJson
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// Verificador de combinações: confere os efeitos ligados, na ordem em que o som
// passa por eles no núcleo (pré-amp → EQ → saturação da curva → EQ dinâmico →
// graves → clarity → extensão → válvula → fita → diálogo → jogo → imagem
// estéreo → EQ espacial → convolver → surround → reverb → crossfeed → volume
// uniforme → FET → multibanda → alto-falante → volume → limitador), e avisa
// quando dois deles brigam. Nada muda sozinho: cada aviso traz sugestões
// ([ComboFix]) que só valem quando a pessoa toca em Aplicar.

/** Partes do som que um aviso cita (os efeitos, mais o EQ e a saturação na curva). */
enum class ComboPart(val title: String) {
    EQ("EQ"),
    EQ_SATURATION("Saturação na curva"),
    BASS("Reforço de graves"),
    PSYCHO_BASS("Grave psicoacústico"),
    CLARITY("Clarity"),
    SPECTRUM_EXTENSION("Extensão de espectro"),
    TUBE("Simulador de válvula"),
    TAPE("Gravador de fita"),
    DIALOGUE("Realce de diálogo"),
    GAME("Modo jogo"),
    DYNAMIC_EQ("EQ dinâmico"),
    COMPRESSOR("Compressor multibanda"),
    FET_COMPRESSOR("Compressor FET"),
    LEVELER("Volume uniforme"),
    LIMITER("Limitador"),
    CONVOLVER("Convolver"),
    SURROUND("Surround virtual"),
    REVERB("Reverberação"),
    CROSSFEED("Crossfeed"),
    STEREO_IMAGE("Imagem estéreo"),
    SPATIAL_EQ("EQ espacial"),
    SPEAKER("Otimização de alto-falante"),
    ;

    /** Só toca no modo captura (no modo sessão fica parado). */
    val captureOnly: Boolean
        get() = this in CAPTURE_ONLY

    /** Ligado nos ajustes (sem olhar o modo). */
    fun isOn(e: EqSettings): Boolean = when (this) {
        EQ -> true
        EQ_SATURATION -> e.saturatedBands().isNotEmpty() && e.eqSaturation.dose > 0f
        BASS -> e.bass.enabled && e.bass.gainDb > 0f
        PSYCHO_BASS -> e.psychoBass.enabled
        CLARITY -> e.clarity.enabled
        SPECTRUM_EXTENSION -> e.spectrumExtension.enabled && e.spectrumExtension.intensity > 0f
        TUBE -> e.tube.enabled
        TAPE -> e.tape.enabled
        DIALOGUE -> e.dialogue.enabled
        GAME -> e.gameMode.enabled
        DYNAMIC_EQ -> e.dynamicEq.enabled && e.dynamicEq.bands.any { it.enabled }
        COMPRESSOR -> e.compressor.enabled
        FET_COMPRESSOR -> e.fetCompressor.enabled
        LEVELER -> e.leveler.enabled
        LIMITER -> e.limiter.enabled
        CONVOLVER -> e.convolver.enabled
        SURROUND -> e.surround.enabled
        REVERB -> e.reverb.enabled && e.reverb.amount > 0f
        CROSSFEED -> e.crossfeed.enabled
        STEREO_IMAGE -> e.stereoImage.enabled
        SPATIAL_EQ -> e.spatialEq.enabled && e.spatialEq.bands.any { it.enabled }
        SPEAKER -> e.speaker.enabled
    }

    companion object {
        private val CAPTURE_ONLY = setOf(
            EQ_SATURATION, PSYCHO_BASS, SPECTRUM_EXTENSION, TUBE, TAPE, DYNAMIC_EQ, FET_COMPRESSOR,
            LEVELER, CONVOLVER, SURROUND, REVERB, CROSSFEED, STEREO_IMAGE, SPATIAL_EQ,
        )
    }
}

enum class ComboSeverity(val label: String) {
    /** O problema se ouve (um efeito desfaz o outro, distorção, limitador segurando). */
    ATTENTION("Atenção"),
    /** Pode sobrar ou cansar; vale saber. */
    TIP("Dica"),
}

/** Uma linha de "o que muda" de uma sugestão: [what] passa de [before] para [after]. */
data class ComboChange(val what: String, val before: String, val after: String)

/** Uma sugestão do "Resolver". [apply] recebe os ajustes atuais e devolve os novos. */
data class ComboFix(
    val title: String,
    val about: String,
    val changes: List<ComboChange>,
    val recommended: Boolean = false,
    val apply: (EqSettings) -> EqSettings,
)

/**
 * Um aviso. [id] identifica a regra (para "Ignorar"); [signature] muda quando um
 * dos efeitos citados muda (aí o aviso ignorado volta). [hints] é a frase curta
 * da linha "Combina mal com..." dentro da janela de cada efeito citado.
 * [liveReductionDb] (> 0) = o limitador está segurando isso agora.
 */
data class Combination(
    val id: String,
    val severity: ComboSeverity,
    val title: String,
    val parts: List<ComboPart>,
    val body: String,
    val fixes: List<ComboFix>,
    val signature: String,
    val hints: Map<ComboPart, String> = emptyMap(),
    val liveReductionDb: Float = 0f,
) {
    fun hint(part: ComboPart): String = hints[part] ?: title

    /** Os outros efeitos citados, vistos da janela de [part]. */
    fun others(part: ComboPart): List<ComboPart> = parts.filter { it != part }
}

/**
 * O que o verificador precisa saber além dos ajustes. [capture] = o modo captura
 * está tocando (todos os efeitos valem); sem ele só valem os do modo sessão.
 * [onSpeaker] = saindo pelo alto-falante do celular (null = ainda não sei).
 * [limiterHeldDb] = quanto o limitador está segurando de forma contínua agora
 * (dB, >= 0; ver [LimiterWatch]).
 */
data class ComboContext(
    val capture: Boolean,
    val onSpeaker: Boolean? = null,
    val sessionMode: Boolean = true,
    val sessionCompressorWorks: Boolean = true,
    val limiterHeldDb: Float = 0f,
)

object Combinations {

    /** Saturação de bandas a partir daqui cria harmônicos onde o "agudo" mora. */
    const val SAT_HIGH_HZ = 2000f

    /** Banda do EQ dinâmico que corta a partir daqui conta como "corta agudo". */
    const val CUT_HIGH_HZ = 2500f

    /** Reforço somado (EQ + pré-amp + graves + clarity + ganho do limitador) acima disso: pouca folga. */
    const val HEADROOM_DB = 9f

    /** O limitador segurando isso (ou mais) por vários segundos seguidos: pouca folga. */
    const val HELD_DB = 4f

    /** Saturação acima disso (0 a 1) conta como "força alta". */
    const val STRONG_SATURATION = 0.6f

    /** Largura da imagem estéreo que já abre demais junto com surround ou crossfeed. */
    const val WIDE_STEREO = 130f

    /** O que [Combinations.check] faz o pré-amp mirar na sugestão de folga. */
    private const val TARGET_PEAK_DB = 3f

    /** Os avisos para os ajustes [raw], do mais grave para o mais leve. */
    fun check(raw: EqSettings, ctx: ComboContext): List<Combination> {
        val e = raw.forOutput(ctx.onSpeaker)
        if (!e.enabled) return emptyList()
        val c = Ctx(e, ctx)
        val list = listOfNotNull(
            highsFight(c),
            saturationStack(c),
            headroom(c),
            bassVsSpeaker(c),
            highsDouble(c),
            bassDouble(c),
            virtualBassDouble(c),
            compressionDouble(c),
            quietCrushed(c),
            voiceDouble(c),
            space(c),
            sessionIdle(c),
        )
        return list.sortedBy { it.severity.ordinal }
    }

    /**
     * Só os que não foram ignorados nem resolvidos. [ignored]: id → assinatura de
     * quando foi ignorado, ou [SETTLED] + assinatura quando uma sugestão que deixa
     * os dois efeitos ligados (só mais leves) foi aplicada.
     */
    fun visible(all: List<Combination>, ignored: Map<String, String>): List<Combination> =
        all.filter { val v = ignored[it.id]; v != it.signature && v != SETTLED + it.signature }

    /** Os que a pessoa tocou em "Ignorar" (para a lista "Ignoradas"). */
    fun ignoredOnes(all: List<Combination>, ignored: Map<String, String>): List<Combination> =
        all.filter { ignored[it.id] == it.signature }

    /** Prefixo da assinatura de um aviso resolvido com uma sugestão que só suaviza. */
    const val SETTLED = "~"

    /** Resultado de [resolve]: os ajustes novos e o mapa de ignorados atualizado. */
    data class Resolution(val settings: EqSettings, val ignored: Map<String, String>)

    /**
     * Aplica [fix] de [combo]. Se o aviso continua (a sugestão só suavizou, os
     * efeitos seguem ligados), ele fica marcado como resolvido até um dos
     * efeitos citados mudar de novo.
     */
    fun resolve(raw: EqSettings, ctx: ComboContext, combo: Combination, fix: ComboFix, ignored: Map<String, String>): Resolution {
        val after = fix.apply(raw)
        val still = check(after, ctx).firstOrNull { it.id == combo.id }
        val map = if (still != null) ignored + (combo.id to SETTLED + still.signature) else ignored - combo.id
        return Resolution(after, map)
    }

    // ------------------------------------------------------------- regras

    private class Ctx(val e: EqSettings, val ctx: ComboContext) {
        /** Tocando agora, no modo atual. */
        fun on(p: ComboPart): Boolean {
            if (!p.isOn(e)) return false
            if (ctx.capture) return true
            if (p.captureOnly) return false
            if (p == ComboPart.COMPRESSOR) return ctx.sessionCompressorWorks
            return true
        }

        /** O Brilho do Clarity só cria harmônicos no modo captura (no sessão vira Natural). */
        val clarityBright: Boolean
            get() = on(ComboPart.CLARITY) && ctx.capture && e.clarity.mode == ClarityMode.BRIGHT && e.clarity.gainDb > 0f

        fun sig(vararg parts: ComboPart): String =
            parts.joinToString("|") { partState(e, it) }.hashCode().toString(16)
    }

    /** Agudos criados (saturação, Brilho, extensão, Ar da válvula) e cortados pelo EQ dinâmico. */
    private fun highsFight(c: Ctx): Combination? {
        val e = c.e
        if (!c.on(ComboPart.DYNAMIC_EQ)) return null
        val cutters = e.dynamicEq.bands.withIndex().filter { (_, b) ->
            b.enabled && !b.below && b.rangeDb < 0f && b.frequencyHz >= CUT_HIGH_HZ
        }
        if (cutters.isEmpty()) return null
        val satHigh = if (c.on(ComboPart.EQ_SATURATION)) {
            e.parametric.bands.withIndex().filter { (_, b) -> b.enabled && b.saturation > 0f && b.frequencyHz >= SAT_HIGH_HZ }
        } else emptyList()
        val bright = c.clarityBright
        val ext = c.on(ComboPart.SPECTRUM_EXTENSION)
        val air = c.on(ComboPart.TUBE) && e.tube.character == TubeCharacter.DUAL && e.tube.air > 0f
        val subjects = buildList {
            if (satHigh.isNotEmpty()) add("A saturação " + (if (satHigh.size == 1) "da banda de " else "das bandas de ") + andList(satHigh.map { fmtHz(it.value.frequencyHz) }))
            if (bright) add("o Clarity em Brilho")
            if (ext) add("a extensão de espectro")
            if (air) add("o Ar da válvula")
        }
        if (subjects.isEmpty()) return null
        val parts = buildList {
            if (satHigh.isNotEmpty()) add(ComboPart.EQ_SATURATION)
            if (bright) add(ComboPart.CLARITY)
            if (ext) add(ComboPart.SPECTRUM_EXTENSION)
            if (air) add(ComboPart.TUBE)
            add(ComboPart.DYNAMIC_EQ)
        }
        val who = andList(subjects).replaceFirstChar { it.uppercase(Locale.ROOT) }
        val verb = if (subjects.size == 1) "cria" else "criam"
        val preset = e.dynamicEq.preset()?.label?.let { " ($it)" } ?: ""
        val body = "$who $verb harmônicos nos agudos, e o EQ dinâmico$preset corta essa mesma faixa. " +
            "Com os harmônicos ele corta ainda mais, e um efeito desfaz o outro."

        val onlySat = satHigh.isNotEmpty() && !bright && !ext && !air
        val removeChanges = buildList {
            satHigh.forEach { (_, b) -> add(ComboChange("Saturação ${fmtHz(b.frequencyHz)}", pct(b.saturation), "0%")) }
            if (bright) add(ComboChange("Clarity", "Brilho", "Natural"))
            if (ext) add(ComboChange("Extensão de espectro", "ligada", "desligada"))
            if (air) add(ComboChange("Ar da válvula", pct(e.tube.air), "0%"))
        }
        val satIdx = satHigh.map { it.index }.toSet()
        val remove = ComboFix(
            title = if (onlySat) "Tirar a saturação dos agudos" else "Tirar o brilho criado nos agudos",
            about = if (onlySat) "O grave e o médio continuam saturados; só as bandas que caem onde o EQ dinâmico corta param de criar harmônicos."
            else "O resto continua igual; só o que cria agudo onde o EQ dinâmico corta sai do caminho.",
            changes = removeChanges,
            recommended = true,
        ) { s ->
            var n = s
            if (satIdx.isNotEmpty()) {
                n = n.copy(parametric = n.parametric.copy(bands = n.parametric.bands.mapIndexed { i, b -> if (i in satIdx) b.copy(saturation = 0f) else b }))
            }
            if (bright) n = n.copy(clarity = n.clarity.copy(mode = ClarityMode.NATURAL))
            if (ext) n = n.copy(spectrumExtension = n.spectrumExtension.copy(enabled = false))
            if (air) n = n.copy(tube = n.tube.copy(air = 0f))
            n
        }
        val cutIdx = cutters.map { it.index }.toSet()
        val tolerant = ComboFix(
            title = "Deixar o EQ dinâmico mais tolerante",
            about = "Ele só corta quando o agudo passar bem do normal, e deixa passar o brilho que os outros criam.",
            changes = cutters.map { (_, b) ->
                ComboChange("Limiar ${fmtHz(b.frequencyHz)}", fmtDbAbs(b.thresholdDb), fmtDbAbs(raiseThreshold(b.thresholdDb)))
            },
        ) { s ->
            s.copy(dynamicEq = s.dynamicEq.copy(bands = s.dynamicEq.bands.mapIndexed { i, b ->
                if (i in cutIdx) b.copy(thresholdDb = raiseThreshold(b.thresholdDb)) else b
            }))
        }
        val off = ComboFix(
            title = "Desligar o EQ dinâmico",
            about = "Fica só o que cria o brilho. Bom se o seu fone não for estridente.",
            changes = listOf(ComboChange("EQ dinâmico", "ligado", "desligado")),
        ) { s -> s.copy(dynamicEq = s.dynamicEq.copy(enabled = false)) }
        return Combination(
            id = "agudos-criados-e-cortados",
            severity = ComboSeverity.ATTENTION,
            title = "Agudos criados e cortados ao mesmo tempo",
            parts = parts,
            body = body,
            fixes = listOf(remove, tolerant, off),
            signature = c.sig(*parts.toTypedArray()),
            hints = parts.associateWith {
                if (it == ComboPart.DYNAMIC_EQ) "Os harmônicos dos agudos fazem este EQ cortar mais."
                else "O EQ dinâmico corta os agudos que este efeito cria."
            },
        )
    }

    private fun raiseThreshold(t: Float) = (t + 4f).coerceAtMost(0f)

    /** Três saturações ligadas, ou duas fortes. */
    private fun saturationStack(c: Ctx): Combination? {
        val e = c.e
        data class Sat(val part: ComboPart, val amount: Float)
        val sats = buildList {
            if (c.on(ComboPart.EQ_SATURATION)) add(Sat(ComboPart.EQ_SATURATION, e.eqSaturation.dose * e.saturatedBands().maxOf { it.saturation }))
            if (c.on(ComboPart.TUBE)) add(Sat(ComboPart.TUBE, e.tube.drive))
            if (c.on(ComboPart.TAPE)) add(Sat(ComboPart.TAPE, e.tape.drive))
        }
        val strong = sats.size == 2 && sats.all { it.amount > STRONG_SATURATION }
        if (sats.size < 3 && !strong) return null
        val parts = sats.map { it.part }
        val names = andList(parts.map { satName(it) }).replaceFirstChar { it.uppercase(Locale.ROOT) }
        val body = "$names estão ligados ${if (strong) "com força alta " else ""}ao mesmo tempo. A distorção de cada um soma e o som fica áspero."
        val split = ComboFix(
            title = "Dividir a dose",
            about = "Cada um cai para 60% do que está: o caráter fica, sem somar distorção.",
            changes = sats.map { s ->
                when (s.part) {
                    ComboPart.EQ_SATURATION -> ComboChange("Dose da saturação na curva", pct(e.eqSaturation.dose), pct(e.eqSaturation.dose * 0.6f))
                    ComboPart.TUBE -> ComboChange("Calor da válvula", pct(e.tube.drive), pct(e.tube.drive * 0.6f))
                    else -> ComboChange("Saturação da fita", pct(e.tape.drive), pct(e.tape.drive * 0.6f))
                }
            },
            recommended = true,
        ) { s ->
            var n = s
            if (ComboPart.EQ_SATURATION in parts) n = n.copy(eqSaturation = n.eqSaturation.copy(dose = n.eqSaturation.dose * 0.6f))
            if (ComboPart.TUBE in parts) n = n.copy(tube = n.tube.copy(drive = n.tube.drive * 0.6f))
            if (ComboPart.TAPE in parts) n = n.copy(tape = n.tape.copy(drive = n.tape.drive * 0.6f))
            n
        }
        val keep = sats.maxBy { it.amount }.part
        val drop = parts.filter { it != keep }
        val only = ComboFix(
            title = "Deixar só ${satName(keep)}",
            about = "Fica a saturação mais forte; as outras desligam.",
            changes = drop.map { ComboChange(it.title, "ligado", "desligado") },
        ) { s -> drop.fold(s) { n, p -> turnOff(n, p) } }
        return Combination(
            id = "saturacao-empilhada",
            severity = ComboSeverity.ATTENTION,
            title = "Saturação empilhada",
            parts = parts,
            body = body,
            fixes = listOf(split, only),
            signature = c.sig(*parts.toTypedArray()),
            hints = parts.associateWith { "Somada às outras saturações, a distorção fica áspera." },
        )
    }

    private fun satName(p: ComboPart) =
        if (p == ComboPart.EQ_SATURATION) "a saturação na curva" else "o " + p.title.lowercase(Locale.ROOT)

    /** Agudos recriados pelos dois "inventores" de agudo: Brilho do Clarity e extensão de espectro. */
    private fun highsDouble(c: Ctx): Combination? {
        if (!c.clarityBright || !c.on(ComboPart.SPECTRUM_EXTENSION)) return null
        val e = c.e
        val parts = listOf(ComboPart.CLARITY, ComboPart.SPECTRUM_EXTENSION)
        return Combination(
            id = "agudos-recriados-em-dobro",
            severity = ComboSeverity.TIP,
            title = "Agudos recriados em dobro",
            parts = parts,
            body = "O Clarity em Brilho e a extensão de espectro inventam agudos a partir de harmônicos. Juntos o agudo fica chiado.",
            fixes = listOf(
                ComboFix("Clarity em Natural", "O Natural realça sem criar harmônicos; a extensão continua recriando o que falta.",
                    listOf(ComboChange("Clarity", "Brilho", "Natural")), recommended = true) { s -> s.copy(clarity = s.clarity.copy(mode = ClarityMode.NATURAL)) },
                ComboFix("Extensão pela metade", "Os dois continuam, com menos agudo inventado.",
                    listOf(ComboChange("Intensidade da extensão", pct(e.spectrumExtension.intensity), pct(e.spectrumExtension.intensity * 0.5f)))) { s ->
                    s.copy(spectrumExtension = s.spectrumExtension.copy(intensity = s.spectrumExtension.intensity * 0.5f))
                },
            ),
            signature = c.sig(*parts.toTypedArray()),
            hints = mapOf(
                ComboPart.CLARITY to "A extensão de espectro também cria agudos.",
                ComboPart.SPECTRUM_EXTENSION to "O Brilho do Clarity também cria agudos.",
            ),
        )
    }

    /** Reforço somado alto demais, ou o limitador segurando o tempo todo. */
    private fun headroom(c: Ctx): Combination? {
        val e = c.e
        val peak = peakBoost(e)
        val held = if (c.ctx.capture) c.ctx.limiterHeldDb else 0f
        val static = peak.db > HEADROOM_DB
        if (!static && held < HELD_DB) return null
        val bassOn = c.on(ComboPart.BASS)
        val parts = buildList {
            if (eqMaxDb(e) > 1f || e.preampDb > 0f) add(ComboPart.EQ)
            if (bassOn) add(ComboPart.BASS)
            if (c.on(ComboPart.CLARITY) && e.clarity.gainDb > 3f) add(ComboPart.CLARITY)
            add(ComboPart.LIMITER)
        }
        val limiterOn = c.on(ComboPart.LIMITER)
        val sources = buildList {
            add("EQ e pré-amp")
            if (bassOn) add("reforço de graves")
            if (ComboPart.CLARITY in parts) add("clarity")
            if (limiterOn && e.limiter.driveDb > 0f) add("ganho do limitador")
        }
        val body = if (static) {
            "Somando ${andList(sources)}, o som sobe até ${fmtDb(peak.db)} em ${fmtHz(peak.hz)}. " +
                if (limiterOn) "O limitador fica segurando o volume quase o tempo todo e o grave perde a pancada."
                else "Sem o limitador ligado, os picos estouram e distorcem."
        } else {
            "O limitador está segurando ${fmtDbAbs(-held)} de forma contínua. O som fica achatado e o grave perde a pancada."
        }
        val cut = ceil(if (static) peak.db - TARGET_PEAK_DB else held.toDouble().toFloat()).toInt().coerceAtLeast(2).toFloat()
        val newPre = (e.preampDb - cut).coerceAtLeast(SettingsJson.PREAMP_MIN_DB)
        val fixes = buildList {
            add(ComboFix(
                "Baixar o pré-amp em ${cut.roundToInt()} dB",
                "A curva continua igual, só mais baixa: o limitador volta a agir só nos picos. Suba o volume do celular se precisar.",
                listOf(ComboChange("Pré-amp", fmtDb(e.preampDb), fmtDb(newPre))),
                recommended = true,
            ) { s -> s.copy(preampDb = (s.preampDb - cut).coerceAtLeast(SettingsJson.PREAMP_MIN_DB)) })
            if (bassOn) {
                val g = (e.bass.gainDb - cut).coerceAtLeast(0f)
                add(ComboFix(
                    "Baixar o reforço de graves",
                    "O grave sobe menos e sobra espaço antes do limitador.",
                    listOf(ComboChange("Reforço de graves", fmtDb(e.bass.gainDb), fmtDb(g))),
                ) { s -> s.copy(bass = s.bass.copy(gainDb = (s.bass.gainDb - cut).coerceAtLeast(0f))) })
            }
            if (limiterOn && e.limiter.driveDb > 0f) {
                add(ComboFix(
                    "Tirar o ganho do limitador",
                    "O maximizador empurra o som contra o teto; sem ele sobra folga.",
                    listOf(ComboChange("Ganho do limitador", fmtDb(e.limiter.driveDb), "0 dB")),
                ) { s -> s.copy(limiter = s.limiter.copy(driveDb = 0f)) })
            }
        }
        return Combination(
            id = "pouca-folga",
            severity = ComboSeverity.ATTENTION,
            title = "Pouca folga antes do limitador",
            parts = parts,
            body = body,
            fixes = fixes,
            // A medida ao vivo muda o tempo todo: fica fora da assinatura.
            signature = c.sig(*parts.toTypedArray()) + if (static) "" else "-ao-vivo",
            hints = parts.associateWith {
                if (it == ComboPart.LIMITER) "O reforço somado deixa o limitador segurando o tempo todo."
                else "Somado aos outros reforços, sobra pouca folga antes do limitador."
            },
            liveReductionDb = held,
        )
    }

    /** Maior reforço somado e onde. */
    data class Peak(val db: Float, val hz: Float)

    private val GRID = EqCurve.logGrid(64)

    fun peakBoost(e: EqSettings): Peak {
        val bands = e.bands()
        val pre = e.totalPreampDb().toDouble()
        val drive = if (e.limiter.enabled) e.limiter.driveDb.toDouble() else 0.0
        var best = Peak(-100f, 1000f)
        for (f in GRID) {
            var v = pre + drive + EqCurve.totalDb(bands, f)
            if (e.bass.enabled && e.bass.gainDb > 0f) v += bassDb(e.bass, f)
            if (e.clarity.enabled) v += EffectCurves.clarityDb(e.clarity, f)
            if (v > best.db) best = Peak(v.toFloat(), f.toFloat())
        }
        return best
    }

    /** O reforço de graves visto como uma prateleira grave (aproximação do núcleo, para a folga). */
    private fun bassDb(b: BassSettings, f: Double): Double =
        EqCurve.biquadDb(FilterType.LOW_SHELF, b.frequencyHz.toDouble(), b.gainDb.toDouble(), 0.707, f)

    private fun eqMaxDb(e: EqSettings): Float {
        val bands = e.userBands()
        return GRID.maxOf { EqCurve.totalDb(bands, it) }.toFloat()
    }

    /** Reforço de graves e grave psicoacústico juntos. */
    private fun bassDouble(c: Ctx): Combination? {
        if (!c.on(ComboPart.BASS) || !c.on(ComboPart.PSYCHO_BASS)) return null
        val e = c.e
        val parts = listOf(ComboPart.BASS, ComboPart.PSYCHO_BASS)
        return Combination(
            id = "grave-em-dobro",
            severity = ComboSeverity.TIP,
            title = "Grave em dobro",
            parts = parts,
            body = "O reforço de graves sobe o grave de verdade e o grave psicoacústico cria harmônicos dele. Juntos o grave pode embolar.",
            fixes = listOf(
                ComboFix("Reforço de graves pela metade", "Os dois continuam, com menos grave somado.",
                    listOf(ComboChange("Reforço de graves", fmtDb(e.bass.gainDb), fmtDb(e.bass.gainDb / 2f))), recommended = true) { s ->
                    s.copy(bass = s.bass.copy(gainDb = s.bass.gainDb / 2f))
                },
                ComboFix("Ficar só com o psicoacústico", "Grave mais limpo, sem subir o volume do grave.",
                    listOf(ComboChange("Reforço de graves", "ligado", "desligado"))) { s -> s.copy(bass = s.bass.copy(enabled = false)) },
            ),
            signature = c.sig(*parts.toTypedArray()),
            hints = mapOf(
                ComboPart.BASS to "O grave psicoacústico também mexe no grave. Se embolar, abaixe um dos dois.",
                ComboPart.PSYCHO_BASS to "O reforço de graves também está ligado. Se embolar, abaixe um dos dois.",
            ),
        )
    }

    /** No alto-falante: reforço de graves abaixo do corte da otimização. */
    private fun bassVsSpeaker(c: Ctx): Combination? {
        val e = c.e
        if (c.ctx.onSpeaker != true || !c.on(ComboPart.SPEAKER) || !c.on(ComboPart.BASS)) return null
        if (e.bass.frequencyHz >= e.speaker.cutoffHz) return null
        val parts = listOf(ComboPart.BASS, ComboPart.SPEAKER)
        val newFreq = maxOf(BassSettings.SPEAKER_FREQ_HZ, e.speaker.cutoffHz + 10f).coerceAtMost(BassSettings.MAX_FREQ_HZ)
        val vb = maxOf(e.speaker.virtualBass, 0.6f)
        return Combination(
            id = "grave-contra-alto-falante",
            severity = ComboSeverity.ATTENTION,
            title = "Grave contra o alto-falante",
            parts = parts,
            body = "O reforço de graves sobe ${fmtHz(e.bass.frequencyHz)} para baixo, e a otimização corta tudo abaixo de ${fmtHz(e.speaker.cutoffHz)}: " +
                "o reforço vai para onde o alto-falante não toca e a proteção fica segurando.",
            fixes = listOf(
                ComboFix(
                    "Trocar pelo grave virtual da otimização",
                    "No lugar do grave que o alto-falante não toca, entram os harmônicos dele." +
                        if (c.ctx.capture) "" else " No Spotify (modo sessão) o grave virtual não toca; fica só o corte.",
                    listOf(ComboChange("Reforço de graves", "ligado", "desligado"), ComboChange("Grave virtual", pct(e.speaker.virtualBass), pct(vb))),
                    recommended = true,
                ) { s -> s.copy(bass = s.bass.copy(enabled = false), speaker = s.speaker.copy(virtualBass = maxOf(s.speaker.virtualBass, 0.6f))) },
                ComboFix(
                    "Subir o reforço para ${fmtHz(newFreq)}",
                    "O reforço passa a agir no grave que o alto-falante ainda consegue tocar.",
                    listOf(ComboChange("Reforço de graves até", fmtHz(e.bass.frequencyHz), fmtHz(newFreq))),
                ) { s -> s.copy(bass = s.bass.copy(frequencyHz = newFreq)) },
            ),
            signature = c.sig(*parts.toTypedArray()),
            hints = mapOf(
                ComboPart.BASS to "A otimização corta o grave abaixo de ${fmtHz(e.speaker.cutoffHz)}, onde este reforço age.",
                ComboPart.SPEAKER to "O reforço de graves sobe o grave que esta otimização corta.",
            ),
        )
    }

    /** No alto-falante: grave psicoacústico e grave virtual da otimização. */
    private fun virtualBassDouble(c: Ctx): Combination? {
        val e = c.e
        if (c.ctx.onSpeaker != true || !c.ctx.capture || !c.on(ComboPart.SPEAKER) || e.speaker.virtualBass <= 0f) return null
        if (!c.on(ComboPart.PSYCHO_BASS)) return null
        val parts = listOf(ComboPart.PSYCHO_BASS, ComboPart.SPEAKER)
        return Combination(
            id = "grave-virtual-em-dobro",
            severity = ComboSeverity.TIP,
            title = "Grave virtual em dobro",
            parts = parts,
            body = "O grave psicoacústico e o grave virtual da otimização de alto-falante fazem a mesma coisa: criam harmônicos do grave. Juntos o médio-grave fica carregado.",
            fixes = listOf(
                ComboFix("Desligar o grave psicoacústico", "Fica o grave virtual da otimização, que já é afinado para o alto-falante.",
                    listOf(ComboChange("Grave psicoacústico", "ligado", "desligado")), recommended = true) { s -> s.copy(psychoBass = s.psychoBass.copy(enabled = false)) },
                ComboFix("Zerar o grave virtual da otimização", "Fica só o grave psicoacústico; o corte e a proteção continuam.",
                    listOf(ComboChange("Grave virtual", pct(e.speaker.virtualBass), "0%"))) { s -> s.copy(speaker = s.speaker.copy(virtualBass = 0f)) },
            ),
            signature = c.sig(*parts.toTypedArray()),
            hints = mapOf(
                ComboPart.PSYCHO_BASS to "A otimização de alto-falante já cria grave virtual.",
                ComboPart.SPEAKER to "O grave psicoacústico também cria grave virtual.",
            ),
        )
    }

    /** Compressor FET e multibanda (e o volume uniforme) juntos. */
    private fun compressionDouble(c: Ctx): Combination? {
        if (!c.on(ComboPart.FET_COMPRESSOR) || !c.on(ComboPart.COMPRESSOR)) return null
        val e = c.e
        val triple = c.on(ComboPart.LEVELER)
        val parts = listOfNotNull(ComboPart.FET_COMPRESSOR, ComboPart.COMPRESSOR, ComboPart.LEVELER.takeIf { triple })
        val fixes = buildList {
            if (e.fetCompressor.mix > 0.5f) {
                add(ComboFix("Deixar o FET em paralelo", "Metade do som passa sem o FET: a pegada fica, sem achatar.",
                    listOf(ComboChange("Mistura do FET", pct(e.fetCompressor.mix), "50%")), recommended = true) { s ->
                    s.copy(fetCompressor = s.fetCompressor.copy(mix = 0.5f))
                })
            }
            add(ComboFix("Desligar o compressor multibanda", "Fica só o FET.",
                listOf(ComboChange("Compressor multibanda", "ligado", "desligado")), recommended = isEmpty()) { s -> s.copy(compressor = s.compressor.copy(enabled = false)) })
            add(ComboFix("Desligar o compressor FET", "Fica só o multibanda.",
                listOf(ComboChange("Compressor FET", "ligado", "desligado"))) { s -> s.copy(fetCompressor = s.fetCompressor.copy(enabled = false)) })
        }
        return Combination(
            id = "compressao-em-dobro",
            severity = ComboSeverity.TIP,
            title = if (triple) "Compressão em triplo" else "Compressão em dobro",
            parts = parts,
            body = if (triple) "O volume uniforme, o FET e o multibanda mexem no volume, um depois do outro. Juntos o som fica achatado e cansa."
            else "Os dois comprimem a música inteira, um depois do outro. Juntos o som pode ficar achatado e cansar.",
            fixes = fixes,
            signature = c.sig(*parts.toTypedArray()),
            hints = parts.associateWith { "Outro compressor também está ligado: os dois juntos comprimem em dobro." },
        )
    }

    /** Modo jogo com "Sons baixos" e compressor. */
    private fun quietCrushed(c: Ctx): Combination? {
        val e = c.e
        if (!c.on(ComboPart.GAME) || e.gameMode.quiet <= 0f) return null
        val comps = listOf(ComboPart.COMPRESSOR, ComboPart.FET_COMPRESSOR).filter { c.on(it) }
        if (comps.isEmpty()) return null
        val parts = listOf(ComboPart.GAME) + comps
        return Combination(
            id = "sons-baixos-achatados",
            severity = ComboSeverity.TIP,
            title = "Sons baixos achatados",
            parts = parts,
            body = "O \"Sons baixos\" do modo jogo sobe o que é baixo, e o compressor abaixa o que é alto. Juntos o som fica achatado e cansa.",
            fixes = listOf(
                ComboFix("\"Sons baixos\" pela metade", "O modo jogo continua, com menos reforço nos sons baixos.",
                    listOf(ComboChange("Sons baixos", pct(e.gameMode.quiet), pct(e.gameMode.quiet / 2f))), recommended = true) { s ->
                    s.copy(gameMode = s.gameMode.copy(quiet = s.gameMode.quiet / 2f))
                },
                ComboFix(if (comps.size == 1) "Desligar o ${comps[0].title.lowercase(Locale.ROOT)}" else "Desligar os compressores",
                    "O modo jogo cuida do volume sozinho.",
                    comps.map { ComboChange(it.title, "ligado", "desligado") }) { s -> comps.fold(s) { n, p -> turnOff(n, p) } },
            ),
            signature = c.sig(*parts.toTypedArray()),
            hints = mapOf(ComboPart.GAME to "Um compressor também está ligado: com \"Sons baixos\" o som fica achatado.") +
                comps.associateWith { "O \"Sons baixos\" do modo jogo junto com este compressor achata o som." },
        )
    }

    /** Realce de diálogo e Clarity em Presença. */
    private fun voiceDouble(c: Ctx): Combination? {
        val e = c.e
        if (!c.on(ComboPart.DIALOGUE) || !c.on(ComboPart.CLARITY) || e.clarity.mode != ClarityMode.PRESENCE || e.clarity.gainDb <= 0f) return null
        val parts = listOf(ComboPart.DIALOGUE, ComboPart.CLARITY)
        val light = DialogueSettings.PRESETS.first()
        return Combination(
            id = "voz-em-dobro",
            severity = ComboSeverity.TIP,
            title = "Voz realçada em dobro",
            parts = parts,
            body = "O realce de diálogo e o Clarity em Presença sobem a mesma região da voz. Juntos a voz pode ficar estridente.",
            fixes = listOf(
                ComboFix("Clarity em Natural", "O realce de diálogo cuida da voz; o Clarity fica só no brilho geral.",
                    listOf(ComboChange("Clarity", "Presença", "Natural")), recommended = true) { s -> s.copy(clarity = s.clarity.copy(mode = ClarityMode.NATURAL)) },
            ) + listOfNotNull(
                ComboFix("Realce de diálogo ${light.label}", "Os dois continuam, com menos reforço na voz.",
                    listOf(ComboChange("Realce de diálogo", e.dialogue.preset()?.label ?: pct(e.dialogue.amount), light.label))) { s ->
                    s.copy(dialogue = s.dialogue.copy(amount = light.amount, background = light.background))
                }.takeIf { e.dialogue.amount > light.amount },
            ),
            signature = c.sig(*parts.toTypedArray()),
            hints = mapOf(
                ComboPart.DIALOGUE to "O Clarity em Presença também realça a voz. Se ficar estridente, abaixe um dos dois.",
                ComboPart.CLARITY to "O realce de diálogo também sobe a região da voz.",
            ),
        )
    }

    /** Dois ou mais efeitos de espaço somados. */
    private fun space(c: Ctx): Combination? {
        val e = c.e
        val reverb = c.on(ComboPart.REVERB)
        val conv = c.on(ComboPart.CONVOLVER)
        val sur = c.on(ComboPart.SURROUND)
        val cross = c.on(ComboPart.CROSSFEED)
        val wide = c.on(ComboPart.STEREO_IMAGE) && e.stereoImage.midWidth > WIDE_STEREO
        val spatial = c.on(ComboPart.SPATIAL_EQ)
        val parts = linkedSetOf<ComboPart>()
        if (reverb && (conv || sur)) { parts += ComboPart.REVERB; if (conv) parts += ComboPart.CONVOLVER; if (sur) parts += ComboPart.SURROUND }
        if (conv && sur) { parts += ComboPart.CONVOLVER; parts += ComboPart.SURROUND }
        if (sur && cross) { parts += ComboPart.SURROUND; parts += ComboPart.CROSSFEED }
        if (wide && (sur || cross)) { parts += ComboPart.STEREO_IMAGE; if (sur) parts += ComboPart.SURROUND; if (cross) parts += ComboPart.CROSSFEED }
        if (spatial && sur) { parts += ComboPart.SPATIAL_EQ; parts += ComboPart.SURROUND }
        if (parts.isEmpty()) return null
        val rooms = parts.count { it in setOf(ComboPart.REVERB, ComboPart.CONVOLVER, ComboPart.SURROUND, ComboPart.CROSSFEED) }
        val list = parts.toList()
        val fixes = buildList {
            if (ComboPart.REVERB in parts) {
                add(ComboFix("Reverberação pela metade", "A sala da reverb fica mais leve e não soma tanto com o outro espaço.",
                    listOf(ComboChange("Quantidade da reverb", pct(e.reverb.amount), pct(e.reverb.amount / 2f)))) { s ->
                    s.copy(reverb = s.reverb.copy(amount = s.reverb.amount / 2f))
                })
            }
            if (ComboPart.CROSSFEED in parts && sur) {
                add(ComboFix("Desligar o crossfeed", "O surround já mistura os lados do jeito dele.",
                    listOf(ComboChange("Crossfeed", "ligado", "desligado"))) { s -> s.copy(crossfeed = s.crossfeed.copy(enabled = false)) })
            }
            if (ComboPart.STEREO_IMAGE in parts) {
                add(ComboFix("Largura de volta a 100%", "A imagem estéreo deixa de abrir; o palco fica por conta do outro efeito.",
                    listOf(ComboChange("Largura", pct(e.stereoImage.midWidth / 100f), "100%"))) { s ->
                    s.copy(stereoImage = s.stereoImage.copy(midWidth = 100f, highWidth = 100f))
                })
            }
            if (ComboPart.CONVOLVER in parts && !reverb) {
                add(ComboFix("Desligar o convolver", "Fica a sala do surround.",
                    listOf(ComboChange("Convolver", "ligado", "desligado"))) { s -> s.copy(convolver = s.convolver.copy(enabled = false)) })
            }
            if (ComboPart.SURROUND in parts) {
                add(ComboFix("Desligar o surround", "Os outros efeitos de espaço continuam.",
                    listOf(ComboChange("Surround virtual", "ligado", "desligado"))) { s -> s.copy(surround = s.surround.copy(enabled = false)) })
            }
        }.take(3).mapIndexed { i, f -> if (i == 0) f.copy(recommended = true) else f }
        return Combination(
            id = "espaco-em-excesso",
            severity = if (rooms >= 3) ComboSeverity.ATTENTION else ComboSeverity.TIP,
            title = "Espaço em excesso",
            parts = list,
            body = andList(list.map { it.title }).replaceFirstChar { it.uppercase(Locale.ROOT) } +
                " mexem no espaço do som. Somados, o palco fica exagerado e a voz embola.",
            fixes = fixes,
            signature = c.sig(*list.toTypedArray()),
            hints = list.associateWith { p ->
                "Junto com " + andList(list.filter { it != p }.map { it.title.lowercase(Locale.ROOT) }) + ", o espaço soma demais."
            },
        )
    }

    /** Modo sessão com efeitos que só tocam na captura. */
    private fun sessionIdle(c: Ctx): Combination? {
        if (c.ctx.capture || !c.ctx.sessionMode) return null
        val idle = ComboPart.entries.filter { it.captureOnly && it.isOn(c.e) }
        if (idle.isEmpty()) return null
        val names = andList(idle.map { it.title })
        return Combination(
            id = "parados-no-modo-sessao",
            severity = ComboSeverity.TIP,
            title = "Efeitos parados no Spotify",
            parts = idle,
            body = "$names só ${if (idle.size == 1) "toca" else "tocam"} no modo captura. No Spotify (modo sessão) ${if (idle.size == 1) "ele fica parado" else "eles ficam parados"}; para ouvir, ligue a captura em Ajustes.",
            fixes = emptyList(),
            signature = idle.joinToString(",") { it.name },
            hints = idle.associateWith { "Só toca no modo captura." },
        )
    }

    // ------------------------------------------------------------ ajudas

    /** Desliga a parte [p] nos ajustes (o que for desligável). */
    fun turnOff(s: EqSettings, p: ComboPart): EqSettings = when (p) {
        ComboPart.EQ -> s
        ComboPart.EQ_SATURATION -> s.copy(eqSaturation = s.eqSaturation.copy(enabled = false))
        ComboPart.BASS -> s.copy(bass = s.bass.copy(enabled = false))
        ComboPart.PSYCHO_BASS -> s.copy(psychoBass = s.psychoBass.copy(enabled = false))
        ComboPart.CLARITY -> s.copy(clarity = s.clarity.copy(enabled = false))
        ComboPart.SPECTRUM_EXTENSION -> s.copy(spectrumExtension = s.spectrumExtension.copy(enabled = false))
        ComboPart.TUBE -> s.copy(tube = s.tube.copy(enabled = false))
        ComboPart.TAPE -> s.copy(tape = s.tape.copy(enabled = false))
        ComboPart.DIALOGUE -> s.copy(dialogue = s.dialogue.copy(enabled = false))
        ComboPart.GAME -> s.copy(gameMode = s.gameMode.copy(enabled = false))
        ComboPart.DYNAMIC_EQ -> s.copy(dynamicEq = s.dynamicEq.copy(enabled = false))
        ComboPart.COMPRESSOR -> s.copy(compressor = s.compressor.copy(enabled = false))
        ComboPart.FET_COMPRESSOR -> s.copy(fetCompressor = s.fetCompressor.copy(enabled = false))
        ComboPart.LEVELER -> s.copy(leveler = s.leveler.copy(enabled = false))
        ComboPart.LIMITER -> s.copy(limiter = s.limiter.copy(enabled = false))
        ComboPart.CONVOLVER -> s.copy(convolver = s.convolver.copy(enabled = false))
        ComboPart.SURROUND -> s.copy(surround = s.surround.copy(enabled = false))
        ComboPart.REVERB -> s.copy(reverb = s.reverb.copy(enabled = false))
        ComboPart.CROSSFEED -> s.copy(crossfeed = s.crossfeed.copy(enabled = false))
        ComboPart.STEREO_IMAGE -> s.copy(stereoImage = s.stereoImage.copy(enabled = false))
        ComboPart.SPATIAL_EQ -> s.copy(spatialEq = s.spatialEq.copy(enabled = false))
        ComboPart.SPEAKER -> s.copy(speaker = s.speaker.copy(enabled = false))
    }

    /** Os ajustes de uma parte, para a assinatura de "Ignorar". */
    private fun partState(e: EqSettings, p: ComboPart): String = when (p) {
        ComboPart.EQ -> "${e.preampDb}/${e.eqMode}/${e.userBands()}"
        ComboPart.EQ_SATURATION -> "${e.eqSaturation}/${e.saturatedBands()}"
        ComboPart.BASS -> e.bass.toString()
        ComboPart.PSYCHO_BASS -> e.psychoBass.toString()
        ComboPart.CLARITY -> e.clarity.toString()
        ComboPart.SPECTRUM_EXTENSION -> e.spectrumExtension.toString()
        ComboPart.TUBE -> e.tube.toString()
        ComboPart.TAPE -> e.tape.toString()
        ComboPart.DIALOGUE -> e.dialogue.toString()
        ComboPart.GAME -> e.gameMode.toString()
        ComboPart.DYNAMIC_EQ -> e.dynamicEq.toString()
        ComboPart.COMPRESSOR -> e.compressor.toString()
        ComboPart.FET_COMPRESSOR -> e.fetCompressor.toString()
        ComboPart.LEVELER -> e.leveler.toString()
        ComboPart.LIMITER -> e.limiter.toString()
        ComboPart.CONVOLVER -> e.convolver.toString()
        ComboPart.SURROUND -> e.surround.toString()
        ComboPart.REVERB -> e.reverb.toString()
        ComboPart.CROSSFEED -> e.crossfeed.toString()
        ComboPart.STEREO_IMAGE -> e.stereoImage.toString()
        ComboPart.SPATIAL_EQ -> e.spatialEq.toString()
        ComboPart.SPEAKER -> e.speaker.toString()
    }

    /** "a", "a e b", "a, b e c". */
    fun andList(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " e " + items.last()
    }

    private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

    /** "+6 dB", "-1,5 dB" (como fmtDb da tela). */
    fun fmtDb(v: Float): String {
        val r = (v * 10).roundToInt() / 10f
        if (r == 0f) return "0 dB"
        val whole = r == r.roundToInt().toFloat()
        val s = if (whole) String.format(Locale.ROOT, "%+d", r.roundToInt()) else String.format(Locale.ROOT, "%+.1f", r).replace('.', ',')
        return "$s dB"
    }

    /** Limiar ou redução: "−24 dB" (sem o "+"). */
    private fun fmtDbAbs(v: Float): String {
        val r = v.roundToInt()
        return if (r < 0) "−${abs(r)} dB" else "$r dB"
    }

    fun fmtHz(f: Float): String =
        if (f >= 1000) String.format(Locale.ROOT, "%.1f kHz", f / 1000).replace('.', ',').replace(",0 kHz", " kHz")
        else "${f.roundToInt()} Hz"
}

/**
 * Vigia do limitador: guarda a redução lida a cada meio segundo (6 s) e diz
 * quanto ele está segurando de forma contínua: o valor que a redução passou em
 * 75% das leituras. Um pico de vez em quando não conta; segurar o tempo todo, sim.
 */
class LimiterWatch(private val windowMs: Long = 6000L, private val minSamples: Int = 8) {
    private val samples = ArrayDeque<Pair<Long, Float>>()

    /** [reductionDb] <= 0 (como o medidor do limitador). */
    fun add(nowMs: Long, reductionDb: Float) {
        samples.addLast(nowMs to abs(reductionDb.coerceAtMost(0f)))
        while (samples.isNotEmpty() && nowMs - samples.first().first > windowMs) samples.removeFirst()
    }

    fun clear() = samples.clear()

    /** dB (>= 0) que o limitador segura em 75% do tempo; 0 com poucas leituras. */
    fun held(): Float {
        if (samples.size < minSamples) return 0f
        val sorted = samples.map { it.second }.sorted()
        return sorted[((sorted.size - 1) * 0.25).toInt()]
    }
}
