package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.SurroundSource
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.DynamicBandSettings
import dev.aurelio.resonare.audio.DynamicBandType
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.StereoImageSettings
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LevelerWindow
import dev.aurelio.resonare.audio.LimiterSettings
import dev.aurelio.resonare.audio.OutputSettings
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.TubeSettings
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Importa presets do ViPER4Android e traduz para o Resonare o que tem
 * equivalente. Formatos aceitos:
 *
 * - XML do ViPER4Android 2.3 a 2.5 (chaves "viper4android.headphonefx.*",
 *   é o arquivo de SharedPreferences que o app copia para a pasta de perfis);
 * - XML do ViPER4Android FX 2.7.x (chaves numéricas, ex. "65552"), inclusive
 *   os de builds mais antigas com ids e escalas velhas;
 * - JSON das versões novas (RE): agrupado ("schemaVersion") e plano;
 * - .prf (perfil versão 1 do 2.x: linhas "chave=tipo=valor").
 *
 * Os ids, escalas e tabelas vêm do código do ViPER4Android
 * (github.com/vipersaudio/viper4android_fx) e da tabela de conversão do
 * repositório público de presets (github.com/syntaxticsugr/ViPER4Android-Presets).
 *
 * Tudo que estava ligado no Viper e não tem equivalente aqui vira uma nota
 * "ignorado"; o que tem equivalente aproximado vira nota "aproximado".
 */
object ViperImport {

    /** O que interessa de um preset do Viper, já em unidades reais. Null = não estava no arquivo. */
    data class Values(
        val source: String,
        val masterOn: Boolean? = null,
        val speaker: Boolean = false,
        val eqOn: Boolean = false,
        val eqBands: List<Double>? = null,
        val bassOn: Boolean = false,
        val bassMode: Int = 0,
        val bassHz: Double? = null,
        /** Escala do Viper: 50 = 3,5 dB ... 600 = 17 dB. */
        val bassGainRaw: Double? = null,
        val clarityOn: Boolean = false,
        /** 0 Natural, 1 OZone+, 2 XHiFi. */
        val clarityMode: Int = 0,
        /** Mesma escala dos graves: 50 = 3,5 dB ... 450 = 14,8 dB. */
        val clarityGainRaw: Double? = null,
        /** Otimização de alto-falante do Viper (só liga/desliga). */
        val speakerOptOn: Boolean = false,
        val cureOn: Boolean = false,
        val curePreset: Int = 0,
        val agcOn: Boolean = false,
        /** 50, 100 ou 300 (leve, moderado, forte). */
        val agcStrength: Double? = null,
        /** 100 = 1x ... 1000 = 10x, 3000 = infinito. */
        val agcMaxGain: Double? = null,
        val lufsOn: Boolean = false,
        val lufsTarget: Double? = null,
        val lufsMaxGain: Double? = null,
        /** Porcentagem: 100 = 0 dB, 30 = -10,5 dB. */
        val limiterPercent: Double? = null,
        /** Porcentagem: 100 = 0 dB, 200 = +6 dB. */
        val outputPercent: Double? = null,
        /** -100 (só esquerda) a 100 (só direita). */
        val pan: Double? = null,
        val convolverOn: Boolean = false,
        /** Arquivo .irs citado pelo preset (caminho completo, como estava no aparelho). */
        val convolverKernel: String? = null,
        /** Cross-channel do convolver, 0 a 100. */
        val convolverCross: Double? = null,
        /** Headphone Surround+ (VHE). */
        val surroundOn: Boolean = false,
        /** Nível do Headphone Surround+, 0 a 4 (o Viper mostra 1 a 5). */
        val surroundLevel: Int? = null,
        /** Stereo Imager (versões novas): larguras em % (100 = original) e cruzamentos em Hz. */
        val stereoOn: Boolean = false,
        val stereoLow: Double? = null,
        val stereoMid: Double? = null,
        val stereoHigh: Double? = null,
        val stereoLowX: Double? = null,
        val stereoHighX: Double? = null,
        /** Field Surround: alargamento, nível 0 a 8. */
        val fieldSurroundOn: Boolean = false,
        val fieldWidening: Double? = null,
        /** Grave psicoacústico (versões novas): corte em Hz, intensidade e nível original em %, ordem 2 a 5. */
        val psychoOn: Boolean = false,
        val psychoCutoff: Double? = null,
        val psychoIntensity: Double? = null,
        val psychoHarmonics: Int? = null,
        val psychoOriginal: Double? = null,
        /** EQ dinâmico (versões novas). */
        val dynEqOn: Boolean = false,
        val dynBands: List<DynBand>? = null,
        /** Tube Simulator (só liga/desliga no Viper). */
        val tubeOn: Boolean = false,
        /** Spectrum Extension: frequência de referência em Hz e força (0 a 100). */
        val vseOn: Boolean = false,
        val vseRefHz: Double? = null,
        val vseStrength: Double? = null,
        /** Reverberação (Freeverb no Viper): tudo em % (0 a 100). Som original 50 = sinal sem mudança. */
        val reverbOn: Boolean = false,
        val reverbRoom: Double? = null,
        val reverbWidth: Double? = null,
        val reverbDamp: Double? = null,
        val reverbWet: Double? = null,
        val reverbDry: Double? = null,
        /** Compressor FET. Em % (0 a 100) ou, com [fetRealUnits], em dB, razão e ms. */
        val fetOn: Boolean = false,
        val fetRealUnits: Boolean = false,
        val fetThreshold: Double? = null,
        val fetRatio: Double? = null,
        val fetKnee: Double? = null,
        val fetAutoKnee: Boolean? = null,
        val fetGain: Double? = null,
        val fetAutoGain: Boolean? = null,
        val fetAttack: Double? = null,
        val fetAutoAttack: Boolean? = null,
        val fetRelease: Double? = null,
        val fetAutoRelease: Boolean? = null,
        val fetNoClip: Boolean? = null,
        /** Efeitos ligados que não existem no Resonare (nome para mostrar). */
        val ignoredOn: List<String> = emptyList(),
    )

    /** Uma banda do EQ dinâmico do Viper, já em unidades reais. type: 0 sino, 1 prateleira grave, 2 aguda. */
    data class DynBand(
        val frequencyHz: Double,
        val q: Double,
        val gainDb: Double,
        val thresholdDb: Double,
        val attackMs: Double,
        val releaseMs: Double,
        val type: Int,
    )

    // ---------------------------------------------------------------- leitura

    /** XML (2.x ou 2.7). Null se não parecer preset do Viper. */
    fun parseXml(bytes: ByteArray): Values? {
        val entries = readSharedPrefsXml(bytes) ?: return null
        return when {
            entries.keys.any { it.startsWith(LEGACY_PREFIX) } -> fromLegacy(entries, "ViPER4Android 2.x (XML)")
            entries.containsKey("36868") || entries.keys.count { it.firstOrNull()?.isDigit() == true } >= 5 ->
                fromNumeric(entries)
            else -> null
        }
    }

    /** Perfil .prf do Viper 2.x: "chave=boolean=true" / "chave=string=valor". */
    fun parsePrf(text: String): Values? {
        val entries = mutableMapOf<String, String>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val parts = line.split("=")
            if (parts.size != 3) return@forEach
            entries[parts[0].trim()] = parts[2].trim()
        }
        if (entries.keys.none { it.startsWith(LEGACY_PREFIX) }) return null
        return fromLegacy(entries, "ViPER4Android 2.x (.prf)")
    }

    /** JSON das versões novas (agrupado ou plano). Null se não for do Viper. */
    fun parseJson(o: JSONObject): Values? = when {
        o.has("schemaVersion") || o.has("masterEnable") -> fromGroupedJson(o)
        o.has("masterEnabled") || o.has("spkMasterEnabled") || o.has("eqBands") || o.has("spkEqBands") ->
            fromFlatJson(o)
        else -> null
    }

    private const val LEGACY_PREFIX = "viper4android."

    /** Lê um XML de SharedPreferences (<map><boolean name=".." value=".."/>...</map>). */
    private fun readSharedPrefsXml(bytes: ByteArray): Map<String, String>? = runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        // Arquivo vem de fora: nada de DTD ou entidades externas.
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        factory.isExpandEntityReferences = false
        factory.isNamespaceAware = false
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        val root = doc.documentElement ?: return@runCatching null
        val out = mutableMapOf<String, String>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNullOrEmpty()) continue
            out[name] = if (el.tagName == "string") el.textContent.orEmpty() else el.getAttribute("value").orEmpty()
        }
        out
    }.getOrNull()

    /** ViPER4Android 2.3 a 2.5. */
    private fun fromLegacy(e: Map<String, String>, source: String): Values {
        val hp = "viper4android.headphonefx."
        val spk = "viper4android.speakerfx."
        fun bool(k: String) = e[k]?.trim()?.equals("true", ignoreCase = true) == true
        fun num(k: String) = e[k]?.trim()?.toDoubleOrNull()

        val isSpeaker = e.containsKey(spk + "enable") && !e.containsKey(hp + "enable")
        // O valor de "fireq" é a curva do preset escolhido, ou "custom" (aí vale a curva salva).
        val chosen = e[hp + "fireq"]?.takeIf { !it.trim().equals("custom", ignoreCase = true) }
        val bands = bandList(chosen) ?: bandList(e[hp + "fireq.custom"])

        val ignored = buildList {
            if (bool(hp + "viperddc.enable")) add(ddcName(e[hp + "viperddc.device"]))
            if (bool(hp + "diffsurr.enable")) add("Differential Surround")
            if (bool(hp + "dynamicsystem.enable")) add("Dynamic System")
        }

        return Values(
            source = source,
            masterOn = if (isSpeaker) bool(spk + "enable") else e[hp + "enable"]?.let { bool(hp + "enable") },
            speaker = isSpeaker,
            eqOn = bool(hp + "fireq.enable"),
            eqBands = bands,
            bassOn = bool(hp + "fidelity.bass.enable"),
            bassMode = num(hp + "fidelity.bass.mode")?.toInt() ?: 0,
            bassHz = num(hp + "fidelity.bass.freq"),
            bassGainRaw = num(hp + "fidelity.bass.gain"),
            clarityOn = bool(hp + "fidelity.clarity.enable"),
            clarityMode = num(hp + "fidelity.clarity.mode")?.toInt() ?: 0,
            clarityGainRaw = num(hp + "fidelity.clarity.gain"),
            speakerOptOn = bool(spk + "spkopt.enable"),
            cureOn = bool(hp + "cure.enable"),
            curePreset = num(hp + "cure.crossfeed")?.toInt() ?: 0,
            agcOn = bool(hp + "playbackgain.enable"),
            agcStrength = num(hp + "playbackgain.ratio"),
            agcMaxGain = num(hp + "playbackgain.maxscaler"),
            limiterPercent = num(spk + "limiter")?.takeIf { isSpeaker } ?: num(hp + "limiter"),
            outputPercent = num(hp + "outvol"),
            pan = num(hp + "channelpan"),
            convolverOn = bool(hp + "convolver.enable"),
            convolverKernel = e[hp + "convolver.kernel"],
            convolverCross = num(hp + "convolver.crosschannel"),
            surroundOn = bool(hp + "vhs.enable"),
            surroundLevel = num(hp + "vhs.qual")?.toInt(),
            fieldSurroundOn = bool(hp + "colorfulmusic.enable"),
            tubeOn = bool(hp + "tube.enable"),
            vseOn = bool(hp + "vse.enable"),
            vseRefHz = num(hp + "vse.ref_bark"),
            vseStrength = num(hp + "vse.bark_cons"),
            reverbOn = bool(hp + "reverb.enable"),
            reverbRoom = num(hp + "reverb.roomsize"),
            reverbWidth = num(hp + "reverb.roomwidth"),
            reverbDamp = num(hp + "reverb.damp"),
            reverbWet = num(hp + "reverb.wet"),
            reverbDry = num(hp + "reverb.dry"),
            ignoredOn = ignored,
        )
    }

    private val VOLUME_STEPS = listOf(1, 5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200)
    private val THRESHOLD_STEPS = listOf(30, 50, 70, 80, 90, 100)
    private val AGC_STRENGTH_STEPS = listOf(50, 100, 300)
    private val CLARITY_GAIN_STEPS = listOf(0, 50, 100, 150, 200, 250, 300, 350, 400, 450)
    private val AGC_MAX_GAIN_STEPS = listOf(100, 200, 300, 400, 500, 600, 700, 800, 900, 1000, 3000)

    /** Ids que mudaram entre builds do 2.7 (velho -> novo). */
    private val RENAMES = mapOf(
        "65608" to "65586", "65609" to "65588",
        "65604" to "65565", "65605" to "65566", "65606" to "65567", "65607" to "65568",
        "65627" to "65610",
        "65595" to "65551", "65596" to "65552",
        "65589" to "65538", "65591;65592;65593" to "65540;65541;65542",
        "65597" to "65559",
    )

    /** ViPER4Android FX 2.7.x (ids numéricos). */
    private fun fromNumeric(raw: Map<String, String>): Values {
        val e = mutableMapOf<String, String>()
        raw.forEach { (k, v) -> if (k !in RENAMES) e[k] = v }
        raw.forEach { (k, v) -> RENAMES[k]?.let { if (it !in e) e[it] = v } }

        fun bool(k: String) = e[k]?.trim()?.equals("true", ignoreCase = true) == true
        fun num(k: String) = e[k]?.trim()?.toDoubleOrNull()

        // Builds velhas guardavam o valor cru; as novas, um índice de tabela.
        // Valor acima do maior índice possível = valor cru (mesma regra do conversor público).
        fun stepped(k: String, table: List<Int>): Double? {
            val v = num(k) ?: return null
            val i = v.roundToInt()
            return if (i in table.indices) table[i].toDouble() else v
        }

        val ignored = buildList {
            if (bool("65546")) add(ddcName(e["65547"]))
            if (bool("65557")) add("Differential Surround")
            if (bool("65569")) add("Dynamic System")
            if (bool("65584")) add("AnalogX")
        }

        val bassGain = num("65577")?.let { if (it > 11) it else 50 * it + 50 }
        // 2.7 guarda a frequência dos graves como (Hz - 15); builds velhas, em Hz.
        val bassHz = num("65576")?.let { if (it > 135) it else it + 15 }
        val pan = num("65587")?.let { if (it in 0.0..100.0) 2 * it - 100 else null }

        return Values(
            source = "ViPER4Android FX 2.7 (XML)",
            masterOn = e["36868"]?.let { bool("36868") },
            speaker = e["32775"]?.trim() == "2",
            eqOn = bool("65551"),
            eqBands = bandList(e["65552"]),
            bassOn = bool("65574"),
            bassMode = num("65575")?.toInt() ?: 0,
            bassHz = bassHz,
            bassGainRaw = bassGain,
            clarityOn = bool("65578"),
            clarityMode = num("65579")?.toInt() ?: 0,
            clarityGainRaw = stepped("65580", CLARITY_GAIN_STEPS),
            speakerOptOn = bool("65603"),
            cureOn = bool("65581"),
            curePreset = num("65582")?.toInt() ?: 0,
            agcOn = bool("65565"),
            agcStrength = stepped("65566", AGC_STRENGTH_STEPS),
            agcMaxGain = stepped("65568", AGC_MAX_GAIN_STEPS),
            limiterPercent = stepped("65588", THRESHOLD_STEPS),
            outputPercent = stepped("65586", VOLUME_STEPS),
            pan = pan,
            convolverOn = bool("65538"),
            convolverKernel = e["65540;65541;65542"],
            convolverCross = num("65543"),
            surroundOn = bool("65544"),
            surroundLevel = num("65545")?.toInt(),
            fieldSurroundOn = bool("65553"),
            fieldWidening = num("65554;65556")?.takeIf { it in 0.0..8.0 },
            tubeOn = bool("65583"),
            vseOn = bool("65548"),
            vseRefHz = num("65549"),
            vseStrength = num("65550"),
            reverbOn = bool("65559"),
            reverbRoom = num("65560"),
            reverbWidth = num("65561"),
            reverbDamp = num("65562"),
            reverbWet = num("65563"),
            reverbDry = num("65564"),
            fetOn = bool("65610"),
            fetThreshold = num("65611"),
            fetRatio = num("65612"),
            fetKnee = num("65613"),
            fetAutoKnee = e["65614"]?.let { bool("65614") },
            fetGain = num("65615"),
            fetAutoGain = e["65616"]?.let { bool("65616") },
            fetAttack = num("65617"),
            fetAutoAttack = e["65618"]?.let { bool("65618") },
            fetRelease = num("65619"),
            fetAutoRelease = e["65620"]?.let { bool("65620") },
            fetNoClip = e["65626"]?.let { bool("65626") },
            ignoredOn = ignored,
        )
    }

    private val GROUPED_IGNORED = linkedMapOf(
        "multibandCompressor" to "Compressor multibanda do Viper",
        "diffSurround" to "Differential Surround",
        "dynamicSystem" to "Dynamic System",
        "bassMono" to "Bass Mono",
        "analogX" to "AnalogX",
    )

    /** JSON agrupado das versões novas ("schemaVersion": 2). */
    private fun fromGroupedJson(o: JSONObject): Values {
        val semantic = o.optDouble("schemaVersion", 2.0) >= 2.05
        val pctScale = if (semantic) 100.0 else 1.0
        fun g(name: String): JSONObject? = o.optJSONObject(name)
        fun on(name: String) = g(name)?.optBoolean("enable", false) == true
        fun num(group: String, key: String): Double? = g(group)?.numOrNull(key)
        fun numAny(group: String, vararg keys: String): Double? = keys.firstNotNullOfOrNull { num(group, it) }
        fun flag(group: String, key: String): Boolean? = g(group)?.takeIf { it.has(key) }?.optBoolean(key)
        // A reverb das versões novas guarda 0 a 1 no esquema 2.1 e 0 a 100 no 2.
        fun verb(vararg keys: String) = numAny("reverb", *keys)?.let { it * pctScale }

        val ignored = buildList {
            if (on("ddc")) add(ddcName(g("ddc")?.optString("device")))
            GROUPED_IGNORED.forEach { (k, label) -> if (on(k)) add(label) }
        }
        return Values(
            source = "ViPER4Android (JSON)",
            masterOn = if (o.has("masterEnable")) o.optBoolean("masterEnable", true) else null,
            eqOn = on("equalizer"),
            eqBands = g("equalizer")?.let { bandList(it.opt("bands")) },
            bassOn = on("bass"),
            bassMode = num("bass", "mode")?.toInt() ?: 0,
            bassHz = num("bass", "frequency"),
            bassGainRaw = num("bass", "gain"),
            clarityOn = on("clarity"),
            clarityMode = num("clarity", "mode")?.toInt() ?: 0,
            clarityGainRaw = num("clarity", "gain"),
            speakerOptOn = on("speakerCorrection") || on("speakerOptimization"),
            cureOn = on("cure"),
            curePreset = num("cure", "crossfeedPreset")?.toInt() ?: 0,
            agcOn = on("playbackGainControl"),
            agcStrength = num("playbackGainControl", "strength"),
            agcMaxGain = num("playbackGainControl", "maxGain"),
            lufsOn = on("lufs"),
            lufsTarget = num("lufs", "target"),
            lufsMaxGain = num("lufs", "maxGain"),
            limiterPercent = num("masterLimiter", "threshold"),
            outputPercent = num("masterLimiter", "outputVolume"),
            pan = num("masterLimiter", "channelPan"),
            convolverOn = on("convolver"),
            convolverKernel = g("convolver")?.optString("kernelFile"),
            convolverCross = num("convolver", "crossChannel"),
            surroundOn = on("headphoneSurround"),
            surroundLevel = num("headphoneSurround", "quality")?.toInt(),
            // Esquema 2 guarda os valores crus (100 = 100%, Q x 100, dB x 10);
            // o 2.1, os valores reais (1,0 = 100%, Q e dB como são).
            stereoOn = on("stereoImager"),
            stereoLow = num("stereoImager", "lowWidth")?.let { it * pctScale },
            stereoMid = num("stereoImager", "midWidth")?.let { it * pctScale },
            stereoHigh = num("stereoImager", "highWidth")?.let { it * pctScale },
            stereoLowX = num("stereoImager", "lowCrossover"),
            stereoHighX = num("stereoImager", "highCrossover"),
            fieldSurroundOn = on("fieldSurround"),
            fieldWidening = num("fieldSurround", "widening"),
            psychoOn = on("psychoacousticBass"),
            psychoCutoff = num("psychoacousticBass", "cutoff"),
            psychoIntensity = num("psychoacousticBass", "intensity")?.let { it * pctScale },
            psychoHarmonics = num("psychoacousticBass", "harmonicOrder")?.roundToInt(),
            psychoOriginal = num("psychoacousticBass", "originalLevel")?.let { it * pctScale },
            dynEqOn = on("dynamicEq"),
            dynBands = g("dynamicEq")?.let { de ->
                dynBands(
                    count = de.numOrNull("bandCount")?.roundToInt(),
                    freqs = numList(de.opt("freqs")),
                    qs = numList(de.opt("qs"))?.map { if (semantic) it else it / 100 },
                    gains = numList(de.opt("gains"))?.map { if (semantic) it else it / 10 },
                    thresholds = numList(de.opt("thresholds"))?.map { if (semantic) it else it / 10 },
                    attacks = numList(de.opt("attacks")),
                    releases = numList(de.opt("releases")),
                    types = numList(de.opt("filterTypes")),
                )
            },
            tubeOn = on("tubeSimulator"),
            vseOn = on("spectrumExtension"),
            vseRefHz = numAny("spectrumExtension", "referenceFrequency", "frequency", "barkFrequency"),
            vseStrength = numAny("spectrumExtension", "strength", "exciter", "barkConstant")
                ?.let { if (semantic && it <= 1.0) it * 100 else it },
            reverbOn = on("reverb"),
            reverbRoom = verb("roomSize", "size"),
            reverbWidth = verb("roomWidth", "width"),
            reverbDamp = verb("dampening", "damping", "damp"),
            reverbWet = verb("wet", "wetSignal"),
            reverbDry = verb("dry", "drySignal"),
            fetOn = on("fetCompressor"),
            fetRealUnits = semantic,
            fetThreshold = num("fetCompressor", "threshold"),
            fetRatio = num("fetCompressor", "ratio"),
            fetKnee = num("fetCompressor", "knee"),
            fetAutoKnee = flag("fetCompressor", "autoKnee"),
            fetGain = numAny("fetCompressor", "gain", "outputGain"),
            fetAutoGain = flag("fetCompressor", "autoGain"),
            fetAttack = num("fetCompressor", "attack"),
            fetAutoAttack = flag("fetCompressor", "autoAttack"),
            fetRelease = num("fetCompressor", "release"),
            fetAutoRelease = flag("fetCompressor", "autoRelease"),
            fetNoClip = flag("fetCompressor", "noClip"),
            ignoredOn = ignored,
        )
    }

    /** Lista de números: array JSON ou "1;2;3". */
    private fun numList(v: Any?): List<Double>? = when (v) {
        null -> null
        is JSONArray -> (0 until v.length()).map { v.optDouble(it, Double.NaN) }
        else -> v.toString().split(";").map { it.trim() }.filter { it.isNotEmpty() }.map { it.toDoubleOrNull() ?: Double.NaN }
    }?.takeIf { l -> l.isNotEmpty() && l.none { it.isNaN() || it.isInfinite() } }

    /** Junta as listas do EQ dinâmico do Viper em bandas (o que faltar usa o padrão do Viper). */
    private fun dynBands(
        count: Int?,
        freqs: List<Double>?,
        qs: List<Double>?,
        gains: List<Double>?,
        thresholds: List<Double>?,
        attacks: List<Double>?,
        releases: List<Double>?,
        types: List<Double>?,
    ): List<DynBand>? {
        val f = freqs ?: return null
        val n = (count ?: f.size).coerceIn(0, minOf(f.size, DynamicEqSettings.MAX_BANDS))
        return (0 until n).map { i ->
            DynBand(
                frequencyHz = f[i],
                q = qs?.getOrNull(i) ?: 1.0,
                gainDb = gains?.getOrNull(i) ?: 0.0,
                thresholdDb = thresholds?.getOrNull(i) ?: -20.0,
                attackMs = attacks?.getOrNull(i) ?: 10.0,
                releaseMs = releases?.getOrNull(i) ?: 100.0,
                type = types?.getOrNull(i)?.roundToInt() ?: 0,
            )
        }
    }

    private val FLAT_IGNORED = linkedMapOf(
        "mbcEnabled" to "Compressor multibanda do Viper",
        "diffSurroundEnabled" to "Differential Surround",
        "dynamicSystemEnabled" to "Dynamic System",
        "bassMonoEnabled" to "Bass Mono",
        "analogxEnabled" to "AnalogX",
    )

    /** JSON plano (v1): mesmas chaves para fone; com prefixo "spk" para o alto-falante. */
    private fun fromFlatJson(o: JSONObject): Values {
        val speaker = o.keys().asSequence().any { it.startsWith("spk") && it != "speakerOptEnabled" }
        fun key(base: String) = if (speaker && base != "speakerOptEnabled") "spk" + base[0].uppercaseChar() + base.substring(1) else base
        fun on(base: String) = o.optBoolean(key(base), false)
        fun num(base: String) = o.numOrNull(key(base))
        fun numAny(vararg bases: String): Double? = bases.firstNotNullOfOrNull { num(it) }
        fun flag(base: String): Boolean? = key(base).takeIf { o.has(it) }?.let { o.optBoolean(it) }

        val ignored = buildList {
            if (on("ddcEnabled")) add(ddcName(o.optString(key("ddcDevice"))))
            FLAT_IGNORED.forEach { (k, label) -> if (on(k)) add(label) }
        }
        return Values(
            source = "ViPER4Android (JSON)",
            masterOn = if (o.has(key("masterEnabled"))) on("masterEnabled") else null,
            speaker = speaker,
            eqOn = on("eqEnabled"),
            eqBands = bandList(o.opt(key("eqBands"))),
            bassOn = on("bassEnabled"),
            bassMode = num("bassMode")?.toInt() ?: 0,
            bassHz = num("bassFrequency"),
            bassGainRaw = num("bassGain"),
            clarityOn = on("clarityEnabled"),
            clarityMode = num("clarityMode")?.toInt() ?: 0,
            clarityGainRaw = num("clarityGain"),
            speakerOptOn = on("speakerOptEnabled"),
            cureOn = on("cureEnabled"),
            curePreset = num("cureStrength")?.toInt() ?: 0,
            agcOn = on("agcEnabled"),
            agcStrength = num("agcStrength"),
            agcMaxGain = num("agcMaxGain"),
            lufsOn = on("lufsEnabled"),
            lufsTarget = num("lufsTarget"),
            lufsMaxGain = num("lufsMaxGain"),
            limiterPercent = num("limiter"),
            outputPercent = num("outputVolume"),
            pan = num("channelPan"),
            convolverOn = on("convolverEnabled"),
            convolverKernel = o.optString(key("convolverKernel")),
            convolverCross = num("convolverCrossChannel"),
            surroundOn = on("vheEnabled"),
            surroundLevel = num("vheQuality")?.toInt(),
            stereoOn = on("stereoImgEnabled"),
            stereoLow = num("stereoImgLowWidth"),
            stereoMid = num("stereoImgMidWidth"),
            stereoHigh = num("stereoImgHighWidth"),
            stereoLowX = num("stereoImgLowCrossover"),
            stereoHighX = num("stereoImgHighCrossover"),
            fieldSurroundOn = on("fieldSurroundEnabled"),
            fieldWidening = num("fieldSurroundWidening"),
            psychoOn = on("psychoBassEnabled"),
            psychoCutoff = num("psychoBassCutoff"),
            psychoIntensity = num("psychoBassIntensity"),
            psychoHarmonics = num("psychoBassHarmonicOrder")?.roundToInt(),
            psychoOriginal = num("psychoBassOriginalLevel"),
            dynEqOn = on("dynamicEqEnabled"),
            dynBands = dynBands(
                count = num("dynamicEqBandCount")?.roundToInt(),
                freqs = numList(o.opt(key("dynamicEqFreqs"))),
                qs = numList(o.opt(key("dynamicEqQs")))?.map { it / 100 },
                gains = numList(o.opt(key("dynamicEqGains")))?.map { it / 10 },
                thresholds = numList(o.opt(key("dynamicEqThresholds")))?.map { it / 10 },
                attacks = numList(o.opt(key("dynamicEqAttacks"))),
                releases = numList(o.opt(key("dynamicEqReleases"))),
                types = numList(o.opt(key("dynamicEqFilterTypes"))),
            ),
            tubeOn = on("tubeSimulatorEnabled"),
            vseOn = on("vseEnabled"),
            vseRefHz = numAny("vseReferenceFrequency", "vseRefFrequency", "vseBarkFrequency"),
            vseStrength = numAny("vseStrength", "vseExciter", "vseBarkConstant"),
            reverbOn = on("reverbEnabled"),
            reverbRoom = numAny("reverbRoomSize", "reverbSize"),
            reverbWidth = numAny("reverbRoomWidth", "reverbWidth"),
            reverbDamp = numAny("reverbDampening", "reverbDamping", "reverbDamp"),
            reverbWet = numAny("reverbWet", "reverbWetSignal"),
            reverbDry = numAny("reverbDry", "reverbDrySignal"),
            fetOn = on("fetEnabled"),
            fetThreshold = num("fetThreshold"),
            fetRatio = num("fetRatio"),
            fetKnee = num("fetKnee"),
            fetAutoKnee = flag("fetAutoKnee"),
            fetGain = num("fetGain"),
            fetAutoGain = flag("fetAutoGain"),
            fetAttack = num("fetAttack"),
            fetAutoAttack = flag("fetAutoAttack"),
            fetRelease = num("fetRelease"),
            fetAutoRelease = flag("fetAutoRelease"),
            fetNoClip = flag("fetNoClip"),
            ignoredOn = ignored,
        )
    }

    private fun JSONObject.numOrNull(key: String): Double? {
        if (!has(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN() || v.isInfinite()) null else v
    }

    /** "1.0;2.0;...;" ou um array JSON. Null se vazio ou ilegível. */
    private fun bandList(v: Any?): List<Double>? {
        val list = when (v) {
            null -> return null
            is JSONArray -> (0 until v.length()).map { v.optDouble(it, Double.NaN) }
            else -> v.toString().split(";").map { it.trim() }.filter { it.isNotEmpty() }.map { it.toDoubleOrNull() ?: Double.NaN }
        }
        if (list.isEmpty() || list.any { it.isNaN() || it.isInfinite() }) return null
        return list
    }

    private fun ddcName(device: String?): String {
        val file = device?.substringAfterLast('/')?.trim().orEmpty()
        return if (file.isEmpty()) "ViPER-DDC" else "ViPER-DDC ($file)"
    }

    // ------------------------------------------------------------- tradução

    /** Frequências centrais do EQ do Viper para cada quantidade de bandas. */
    fun viperBandFrequencies(count: Int): List<Double> = when (count) {
        10 -> listOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
        15 -> listOf(25.0, 40.0, 63.0, 100.0, 160.0, 250.0, 400.0, 630.0, 1000.0, 1600.0, 2500.0, 4000.0, 6300.0, 10000.0, 16000.0)
        25 -> listOf(
            20.0, 31.0, 40.0, 50.0, 80.0, 100.0, 125.0, 160.0, 250.0, 315.0, 400.0, 500.0, 800.0,
            1000.0, 1250.0, 1600.0, 2500.0, 3150.0, 4000.0, 5000.0, 8000.0, 10000.0, 12500.0, 16000.0, 20000.0,
        )
        31 -> listOf(
            20.0, 25.0, 31.0, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0, 400.0, 500.0, 630.0,
            800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0,
            12500.0, 16000.0, 20000.0,
        )
        // Quantidade fora do padrão: espalha de 31 Hz a 16 kHz.
        else -> List(count) { i -> if (count == 1) 1000.0 else 31.0 * Math.pow(16000.0 / 31.0, i / (count - 1.0)) }
    }

    private fun pctToDb(p: Double) = 20 * log10(p.coerceAtLeast(0.1) / 100)

    /** Ganho dos graves do Viper em dB (50 = 3,5 dB, 100 = 6 dB, 300 = 12 dB, 600 = 17 dB). */
    fun bassGainDb(raw: Double) = 20 * log10(1 + raw.coerceAtLeast(0.0) / 100)

    /**
     * Traduz para os ajustes do Resonare, com as notas do que mudou.
     * [impulses]: arquivos .irs/.wav que já estão no app (para ligar o convolver).
     */
    fun toResonare(v: Values, impulses: Collection<String> = emptyList()): Pair<EqSettings, List<ImportNote>> {
        val notes = mutableListOf<ImportNote>()
        val d = EqSettings()

        if (v.masterOn == false) {
            notes += ImportNote(ImportNote.Kind.INFO, "No Viper este preset estava com o efeito desligado. Importei os ajustes mesmo assim.")
        }
        if (v.speaker) {
            notes += ImportNote(ImportNote.Kind.INFO, "Preset do modo alto-falante do Viper.")
        }

        // EQ: vai para o EQ gráfico com o mesmo número de bandas do Viper (10,
        // 15, 25 ou 31: as mesmas frequências), ajustando os ganhos para a curva
        // ficar igual (no Viper a curva passa pelos pontos; aqui as bandas se somam).
        var graphic = d.graphic
        var eqOffset = 0f
        val bands = v.eqBands
        if (v.eqOn && bands != null && bands.any { it != 0.0 }) {
            val layout = GraphicLayout.bySize(bands.size)?.takeIf { it != GraphicLayout.CLASSIC_5 }
                ?: GraphicLayout.BANDS_31.takeIf { bands.size > 15 }
                ?: GraphicLayout.DEFAULT
            val fit = EqFit.fit(viperBandFrequencies(bands.size), bands, layout)
            graphic = GraphicEq(layout, fit.gainsDb)
            // Ganho geral pequeno não muda nada que se ouça: fica de fora para a tela ficar limpa.
            eqOffset = if (abs(fit.offsetDb) < 0.5f) 0f else fit.offsetDb
            val txt = if (layout.size == bands.size) {
                "EQ de ${bands.size} bandas foi para o EQ gráfico de ${layout.size} bandas (mesmas frequências)"
            } else {
                "EQ de ${bands.size} bandas convertido para o EQ gráfico de ${layout.size} bandas"
            }
            notes += if (fit.maxErrorDb <= 1f) {
                ImportNote(ImportNote.Kind.OK, "$txt (diferença máxima ${fmt(fit.maxErrorDb)} dB).")
            } else {
                ImportNote(ImportNote.Kind.APPROX, "$txt. A curva fica parecida, mas com até ${fmt(fit.maxErrorDb)} dB de diferença em algum ponto.")
            }
        } else if (bands != null && bands.any { it != 0.0 }) {
            notes += ImportNote(ImportNote.Kind.INFO, "O EQ estava desligado no Viper: ficou plano aqui.")
        }

        // Graves (ViPER Bass)
        var bass = d.bass
        if (v.bassOn) {
            val db = bassGainDb(v.bassGainRaw ?: 50.0).toFloat().coerceIn(0f, BassSettings.MAX_GAIN_DB)
            val hzRaw = (v.bassHz ?: 60.0).toFloat()
            val hz = hzRaw.coerceIn(BassSettings.MIN_FREQ_HZ, BassSettings.MAX_FREQ_HZ)
            bass = BassSettings(enabled = true, gainDb = round1(db), frequencyHz = hz.roundToInt().toFloat(), dynamic = true)
            var txt = "ViPER Bass virou o reforço de graves: +${fmt(bass.gainDb)} dB abaixo de ${bass.frequencyHz.roundToInt()} Hz"
            if (hz != hzRaw) txt += " (no Viper era ${hzRaw.roundToInt()} Hz; o Resonare vai de ${BassSettings.MIN_FREQ_HZ.roundToInt()} a ${BassSettings.MAX_FREQ_HZ.roundToInt()} Hz)"
            notes += if (v.bassMode == 0 && hz == hzRaw) ImportNote(ImportNote.Kind.OK, "$txt.")
            else ImportNote(ImportNote.Kind.APPROX, txt + if (v.bassMode != 0) ". O modo \"${bassModeName(v.bassMode)}\" do Viper não existe aqui; ficou o reforço normal." else ".")
        }

        // Crossfeed (Cure)
        var crossfeed = d.crossfeed
        if (v.cureOn) {
            // Leve = pouca mistura (Jan Meier); forte = mais mistura (padrão).
            val preset = when (v.curePreset) {
                0 -> CrossfeedSettings.PRESETS[2]
                1 -> CrossfeedSettings.PRESETS[1]
                else -> CrossfeedSettings.PRESETS[0]
            }
            crossfeed = CrossfeedSettings(enabled = true, cutoffHz = preset.cutoffHz, feedDb = preset.feedDb)
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Cure (proteção auditiva) virou o crossfeed \"${preset.label}\". No Resonare o crossfeed só funciona no modo captura.",
            )
        }

        // Nivelador (LUFS das versões novas ou Playback Gain Control)
        var leveler = d.leveler
        if (v.lufsOn) {
            val t = v.lufsTarget?.let { if (abs(it) > 30) -abs(it) / 10 else -abs(it) } ?: d.leveler.targetDb.toDouble()
            val g = v.lufsMaxGain?.let { if (it > LevelerSettings.MAX_GAIN_DB) it / 10 else it } ?: d.leveler.maxGainDb.toDouble()
            leveler = LevelerSettings(
                enabled = true,
                targetDb = round1(t.toFloat().coerceIn(LevelerSettings.MIN_TARGET_DB, LevelerSettings.MAX_TARGET_DB)),
                maxGainDb = round1(g.toFloat().coerceIn(0f, LevelerSettings.MAX_GAIN_DB)),
                speedDbPerS = LevelerSettings.NORMAL,
                window = LevelerWindow.SONGS,
            )
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "LUFS do Viper virou o Volume uniforme \"Entre músicas\" (alvo ${fmt(leveler.targetDb)} LUFS). Só no modo captura.",
            )
        } else if (v.agcOn) {
            val speed = when {
                (v.agcStrength ?: 100.0) <= 50 -> LevelerSettings.SLOW
                (v.agcStrength ?: 100.0) <= 100 -> LevelerSettings.NORMAL
                else -> LevelerSettings.FAST
            }
            val maxGain = pctToDb(v.agcMaxGain ?: 400.0).toFloat().coerceIn(0f, LevelerSettings.MAX_GAIN_DB)
            // O Playback Gain Control do Viper reage rápido: vira o "Constante" (0,4 s).
            leveler = LevelerSettings(
                enabled = true, targetDb = d.leveler.targetDb, maxGainDb = round1(maxGain), speedDbPerS = speed,
                window = LevelerWindow.CONSTANT,
            )
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Playback Gain Control virou o Volume uniforme \"Constante\" (ganho máximo ${fmt(leveler.maxGainDb)} dB). Funciona diferente do Viper e só no modo captura.",
            )
        }

        // Limitador e volume de saída
        var limiter = d.limiter
        var preamp = eqOffset
        // 100% (0 dB) fica no teto padrão do Resonare (-1 dB), que evita picos entre amostras.
        v.limiterPercent?.takeIf { it < 100 }?.let { p ->
            val ceiling = round1(pctToDb(p).toFloat().coerceIn(LimiterSettings.MIN_CEILING_DB, 0f))
            limiter = limiter.copy(enabled = true, ceilingDb = ceiling)
            notes += ImportNote(ImportNote.Kind.OK, "Limitador do Viper: teto em ${fmt(ceiling)} dB.")
        }
        var output = d.output
        v.outputPercent?.let { p ->
            val db = pctToDb(p).toFloat()
            if (abs(db) > 0.05f) {
                val vol = round1(db.coerceIn(OutputSettings.MIN_VOLUME_DB, OutputSettings.MAX_VOLUME_DB))
                output = output.copy(volumeDb = vol)
                notes += ImportNote(
                    if (vol == round1(db)) ImportNote.Kind.OK else ImportNote.Kind.APPROX,
                    "Volume de saída do Viper (${p.roundToInt()}%) virou o volume ${signed(vol)} dB.",
                )
            }
        }
        v.pan?.takeIf { abs(it) >= 1 }?.let { pan ->
            val b = (pan / 100).toFloat().coerceIn(-1f, 1f)
            output = output.copy(balance = (b * 100).roundToInt() / 100f)
            val side = if (b < 0) "esquerda" else "direita"
            notes += ImportNote(ImportNote.Kind.OK, "Balanço do Viper (${pan.roundToInt()}) virou o balanço ${abs(pan).roundToInt()}% para a $side.")
        }
        val preampClamped = round1(preamp.coerceIn(SettingsJson.PREAMP_MIN_DB, SettingsJson.PREAMP_MAX_DB))
        if (eqOffset != 0f) {
            notes += ImportNote(
                if (preampClamped == round1(preamp)) ImportNote.Kind.OK else ImportNote.Kind.APPROX,
                "O EQ do Viper tinha ganho geral de ${signed(eqOffset)} dB: foi para a pré-amplificação (${signed(preampClamped)} dB).",
            )
        }

        // Clarity
        var clarity = d.clarity
        if (v.clarityOn) {
            val mode = when (v.clarityMode) {
                1 -> ClarityMode.BRIGHT
                2 -> ClarityMode.PRESENCE
                else -> ClarityMode.NATURAL
            }
            // 0 é o "Default" do Viper, que vale o padrão dele (50 = 3,5 dB).
            val raw = v.clarityGainRaw?.takeIf { it > 0 } ?: 50.0
            val db = round1(bassGainDb(raw).toFloat().coerceIn(0f, ClaritySettings.MAX_GAIN_DB))
            val freq = if (mode == ClarityMode.PRESENCE) 3500f else ClaritySettings().frequencyHz
            clarity = ClaritySettings(enabled = true, mode = mode, gainDb = db, frequencyHz = freq)
            var txt = "ViPER Clarity (${mode.viperName}) virou o Clarity \"${mode.label}\" com +${fmt(db)} dB"
            if (mode == ClarityMode.BRIGHT) txt += ". Os harmônicos do Brilho só existem no modo captura"
            notes += ImportNote(ImportNote.Kind.APPROX, "$txt. O som é parecido, não idêntico ao do Viper.")
        }

        // Otimização de alto-falante
        var speaker = d.speaker
        if (v.speakerOptOn) {
            speaker = SpeakerSettings(enabled = true)
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Otimização de alto-falante do Viper virou a do Resonare (corte em ${speaker.cutoffHz.roundToInt()} Hz, " +
                    "grave virtual e proteção; só age no alto-falante). Ajuste o corte para o seu aparelho.",
            )
        }

        // Convolver: liga com o mesmo arquivo, se ele já estiver no app.
        var convolver = d.convolver
        if (v.convolverOn) {
            val file = v.convolverKernel?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
            val cross = ((v.convolverCross ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)
            val crossTxt = if (cross > 0f) " (cross-channel ${(cross * 100).roundToInt()}%)" else ""
            if (file.isEmpty()) {
                notes += ImportNote(ImportNote.Kind.IGNORED, "Convolver: o preset não diz qual arquivo .irs usar.")
            } else {
                val found = ImpulseNames.match(impulses, file)
                if (found != null) {
                    convolver = ConvolverSettings(enabled = true, irName = found, crossChannel = cross)
                    notes += ImportNote(
                        ImportNote.Kind.OK,
                        "Convolver ligado com \"$found\"$crossTxt. Só funciona no modo captura.",
                    )
                } else {
                    // Guarda o nome: ao importar o arquivo, ele já aparece escolhido.
                    convolver = ConvolverSettings(enabled = false, irName = ImpulseNames.clean(file), crossChannel = cross)
                    notes += ImportNote(
                        ImportNote.Kind.APPROX,
                        "Convolver: o arquivo \"$file\" ainda não está no app. Importe ele em Efeitos > Convolver " +
                            "(ou abra o .irs com o Resonare) e ligue o convolver.",
                    )
                }
            }
        }

        // Headphone Surround+ (VHE): vira o surround virtual no modo simples
        // (sem arquivo), com a intensidade mais perto do nível do Viper.
        var surround = d.surround
        if (v.surroundOn) {
            val level = (v.surroundLevel ?: 2).coerceIn(0, 4)
            val intensity = when (level) {
                0, 1 -> SurroundSettings.Intensity.LIGHT
                2 -> SurroundSettings.Intensity.MEDIUM
                else -> SurroundSettings.Intensity.STRONG
            }
            surround = SurroundSettings(enabled = true, source = SurroundSource.SIMPLE).withIntensity(intensity)
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Headphone Surround+ (nível ${level + 1}) virou o surround virtual \"Simples\", intensidade " +
                    "${intensity.label.lowercase()}. Só funciona no modo captura e fica em pausa no alto-falante.",
            )
        }

        // Imagem estéreo: o Stereo Imager das versões novas vem quase igual
        // (larguras em três faixas); o Field Surround vira uma largura só.
        var stereoImage = d.stereoImage
        if (v.stereoOn) {
            fun w(x: Double?, def: Float) = (x?.toFloat() ?: def).coerceIn(0f, StereoImageSettings.MAX_WIDTH).roundToInt().toFloat()
            stereoImage = StereoImageSettings(
                enabled = true,
                lowWidth = w(v.stereoLow, 100f),
                midWidth = w(v.stereoMid, 100f),
                highWidth = w(v.stereoHigh, 100f),
                lowCrossoverHz = (v.stereoLowX?.toFloat() ?: 200f)
                    .coerceIn(StereoImageSettings.MIN_LOW_CROSSOVER_HZ, StereoImageSettings.MAX_LOW_CROSSOVER_HZ),
                highCrossoverHz = (v.stereoHighX?.toFloat() ?: 4000f)
                    .coerceIn(StereoImageSettings.MIN_HIGH_CROSSOVER_HZ, StereoImageSettings.MAX_HIGH_CROSSOVER_HZ),
            )
            val st = stereoImage
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Stereo Imager virou a imagem estéreo: graves ${st.lowWidth.roundToInt()}%, médios ${st.midWidth.roundToInt()}%, " +
                    "agudos ${st.highWidth.roundToInt()}% (divisão em ${st.lowCrossoverHz.roundToInt()} Hz e ${fmt(st.highCrossoverHz / 1000)} kHz). " +
                    "Só funciona no modo captura.",
            )
            if (v.fieldSurroundOn) {
                notes += ImportNote(ImportNote.Kind.IGNORED, "Field Surround: a imagem estéreo já veio do Stereo Imager do preset.")
            }
        } else if (v.fieldSurroundOn) {
            val level = (v.fieldWidening ?: 4.0).coerceIn(0.0, 8.0)
            val width = (100 + level * 12.5).roundToInt().toFloat()
            stereoImage = StereoImageSettings(enabled = true, lowWidth = 100f, midWidth = width, highWidth = width)
            val from = if (v.fieldWidening != null) "alargamento ${level.roundToInt()}" else "alargamento não informado"
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Field Surround ($from) virou a imagem estéreo com largura de ${width.roundToInt()}%. O som é parecido, " +
                    "não idêntico (o \"mid image\" do Viper fica de fora). Só funciona no modo captura.",
            )
        }

        // Grave psicoacústico (versões novas): mesmos parâmetros.
        var psychoBass = d.psychoBass
        if (v.psychoOn) {
            psychoBass = PsychoBassSettings(
                enabled = true,
                cutoffHz = (v.psychoCutoff?.toFloat() ?: 80f).coerceIn(PsychoBassSettings.MIN_CUTOFF_HZ, PsychoBassSettings.MAX_CUTOFF_HZ),
                intensity = ((v.psychoIntensity ?: 50.0) / 100).toFloat().coerceIn(0f, 1f),
                harmonics = (v.psychoHarmonics ?: 3).coerceIn(PsychoBassSettings.MIN_HARMONICS, PsychoBassSettings.MAX_HARMONICS),
                originalLevel = ((v.psychoOriginal ?: 100.0) / 100).toFloat().coerceIn(0f, 1f),
            )
            val p = psychoBass
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Grave psicoacústico: abaixo de ${p.cutoffHz.roundToInt()} Hz, intensidade ${(p.intensity * 100).roundToInt()}%, " +
                    "até o ${p.harmonics}º harmônico, grave original ${(p.originalLevel * 100).roundToInt()}%. Mesmos ajustes; " +
                    "o gerador de harmônicos é outro, então o timbre muda um pouco. Só funciona no modo captura.",
            )
        }

        // EQ dinâmico (versões novas): ganho do Viper = faixa daqui.
        var dynamicEq = d.dynamicEq
        if (v.dynEqOn) {
            val list = v.dynBands.orEmpty().map { b ->
                DynamicBandSettings(
                    enabled = true,
                    type = DynamicBandType.entries.getOrElse(b.type) { DynamicBandType.PEAK },
                    frequencyHz = b.frequencyHz.toFloat().coerceIn(DynamicBandSettings.MIN_FREQ_HZ, DynamicBandSettings.MAX_FREQ_HZ),
                    q = b.q.toFloat().coerceIn(DynamicBandSettings.MIN_Q, DynamicBandSettings.MAX_Q),
                    thresholdDb = b.thresholdDb.toFloat().coerceIn(DynamicBandSettings.MIN_THRESHOLD_DB, 0f),
                    rangeDb = round1(b.gainDb.toFloat().coerceIn(-DynamicBandSettings.MAX_RANGE_DB, DynamicBandSettings.MAX_RANGE_DB)),
                    attackMs = b.attackMs.toFloat().coerceIn(DynamicBandSettings.MIN_ATTACK_MS, DynamicBandSettings.MAX_ATTACK_MS),
                    releaseMs = b.releaseMs.toFloat().coerceIn(DynamicBandSettings.MIN_RELEASE_MS, DynamicBandSettings.MAX_RELEASE_MS),
                )
            }
            if (list.isEmpty()) {
                notes += ImportNote(ImportNote.Kind.IGNORED, "EQ dinâmico: o preset não traz as bandas.")
            } else {
                dynamicEq = DynamicEqSettings(enabled = true, bands = list)
                val low = v.dynBands.orEmpty().any { it.thresholdDb < DynamicBandSettings.MIN_THRESHOLD_DB }
                notes += ImportNote(
                    ImportNote.Kind.APPROX,
                    "EQ dinâmico com ${list.size} banda${if (list.size == 1) "" else "s"} (tipo, frequência, Q, limiar, ganho, " +
                        "ataque e soltura iguais)" + (if (low) "; limiares abaixo de -60 dB ficaram em -60" else "") +
                        ". O jeito de medir o nível pode ser diferente do Viper: confira o limiar ouvindo. Só funciona no modo captura.",
                )
            }
        }

        // Simulador de válvula: no Viper só liga e desliga; vira o pronto "Clássico do Viper".
        var tube = d.tube
        if (v.tubeOn) {
            tube = TubeSettings.VIPER_CLASSIC.copy(enabled = true)
            notes += ImportNote(
                ImportNote.Kind.OK,
                "Tube Simulator virou o simulador de válvula com o pronto \"Clássico do Viper\". Só funciona no modo captura.",
            )
        }

        // Spectrum Extension: começa na frequência de referência do Viper (modo manual).
        var spectrumExtension = d.spectrumExtension
        if (v.vseOn) {
            val hzRaw = (v.vseRefHz ?: SpectrumExtensionSettings.VIPER_START_HZ.toDouble()).toFloat()
            val hz = hzRaw.coerceIn(SpectrumExtensionSettings.MIN_START_HZ, SpectrumExtensionSettings.MAX_START_HZ)
            val strength = (v.vseStrength ?: 10.0).coerceIn(0.0, 100.0)
            spectrumExtension = SpectrumExtensionSettings(
                enabled = true,
                autoStart = false,
                startHz = ((hz / 100).roundToInt() * 100).toFloat(),
                intensity = ((strength / 100).toFloat() * 100).roundToInt() / 100f,
                smooth = 0f,
            )
            val se = spectrumExtension
            var txt = "Spectrum Extension virou a extensão de espectro: começa em ${fmt(se.startHz / 1000)} kHz, " +
                "intensidade ${(se.intensity * 100).roundToInt()}%"
            if (hz != hzRaw) txt += " (no Viper era ${hzRaw.roundToInt()} Hz)"
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "$txt. O gerador de agudos é outro, então o brilho fica parecido, não idêntico. " +
                    "Experimente \"Começar em: Automático\". Só funciona no modo captura.",
            )
        }

        // Reverberação: as duas são Freeverb, então os ajustes passam quase direto.
        var reverb = d.reverb
        if (v.reverbOn) {
            fun pct(x: Double?, def: Double) = ((x ?: def) / 100).toFloat().coerceIn(0f, 1f).let { (it * 100).roundToInt() / 100f }
            reverb = ReverbSettings(
                enabled = true,
                roomSize = pct(v.reverbRoom, 50.0),
                amount = pct(v.reverbWet, 33.0),
                damping = pct(v.reverbDamp, 50.0),
                width = pct(v.reverbWidth, 100.0),
                preDelayMs = 0f,
                // No Viper o som original vai até o dobro (50 = sem mudança); aqui, até 1.
                dry = ((v.reverbDry ?: 50.0) / 50).toFloat().coerceIn(0f, 1f).let { (it * 100).roundToInt() / 100f },
                lowCutHz = ReverbSettings.MIN_LOW_CUT_HZ,
                highCutHz = ReverbSettings.MAX_HIGH_CUT_HZ,
            )
            val r = reverb
            val loud = (v.reverbDry ?: 50.0) > 50.5
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Reverberação: tamanho ${(r.roomSize * 100).roundToInt()}%, quantidade ${(r.amount * 100).roundToInt()}%, " +
                    "abafamento ${(r.damping * 100).roundToInt()}%, largura ${(r.width * 100).roundToInt()}% " +
                    "(cauda de ${fmt(r.decaySeconds())} s)" +
                    (if (loud) "; o som original acima de 50% no Viper ficou em 100% aqui" else "") +
                    ". Mesmo tipo de reverb, som bem parecido. Só funciona no modo captura.",
            )
        }

        // Compressor FET
        var fetCompressor = d.fetCompressor
        if (v.fetOn) {
            fetCompressor = fetFromViper(v)
            val f = fetCompressor
            val autos = buildList {
                if (f.autoAttack) add("ataque")
                if (f.autoRelease) add("liberação")
                if (f.autoKnee) add("joelho")
                if (f.autoGain) add("ganho")
            }
            notes += ImportNote(
                ImportNote.Kind.APPROX,
                "Compressor FET: limiar ${fmt(f.thresholdDb)} dB, razão ${f.ratio.roundToInt()}:1" +
                    (if (autos.isNotEmpty()) ", automático em " + (if (autos.size == 1) autos[0] else autos.dropLast(1).joinToString(", ") + " e " + autos.last()) else "") +
                    ". As escalas do Viper foram convertidas e podem não bater exatamente: confira ouvindo. Só funciona no modo captura.",
            )
        }

        // O que não tem equivalente
        v.ignoredOn.forEach { name ->
            val why = when {
                name.startsWith("ViPER-DDC") -> "o Resonare não lê arquivos .vdc; use o EQ (o AutoEQ está nos planos)."
                name.contains("Surround") ->
                    "não tem equivalente direto (o surround virtual do Resonare é outro efeito: veja Efeitos > Surround virtual)."
                name.startsWith("Compressor") -> "o compressor do Resonare funciona diferente; ligue o compressor multibanda se quiser."
                else -> "sem equivalente no Resonare por enquanto."
            }
            notes += ImportNote(ImportNote.Kind.IGNORED, "$name: $why")
        }

        val settings = EqSettings(
            enabled = true,
            preampDb = preampClamped,
            eqMode = EqMode.GRAPHIC,
            graphic = graphic,
            dynamicEq = dynamicEq,
            bass = bass,
            psychoBass = psychoBass,
            clarity = clarity,
            stereoImage = stereoImage,
            spectrumExtension = spectrumExtension,
            tube = tube,
            convolver = convolver,
            surround = surround,
            reverb = reverb,
            crossfeed = crossfeed,
            leveler = leveler,
            fetCompressor = fetCompressor,
            compressor = d.compressor,
            speaker = speaker,
            output = output,
            limiter = limiter,
        )
        return settings to notes
    }

    /**
     * Compressor FET do Viper -> do Resonare. Os presets antigos guardam tudo
     * em % (0 a 100): limiar 100 = 0 dB e 0 = -60 dB; razão 0 = 1:1 e perto
     * de 100 = 20:1; joelho e ganho até 24 dB; ataque e liberação em escala
     * logarítmica. Com [Values.fetRealUnits], os números já são dB, razão e ms.
     */
    internal fun fetFromViper(v: Values): FetCompressorSettings {
        val d = FetCompressorSettings()
        val real = v.fetRealUnits
        fun p(x: Double?) = x?.coerceIn(0.0, 100.0)?.div(100)
        fun logMap(x: Double, min: Float, max: Float) = (min * (max / min).toDouble().pow(x)).toFloat()

        val threshold = (if (real) v.fetThreshold?.toFloat() else p(v.fetThreshold)?.let { (-60 * (1 - it)).toFloat() })
            ?: d.thresholdDb
        val ratioRaw = (if (real) v.fetRatio?.toFloat() else p(v.fetRatio)?.let { (1 / (1 - it).coerceAtLeast(0.05)).toFloat() })
            ?: d.ratio
        // A tela só tem 2, 4, 8 e 20:1: fica o mais perto (em escala log).
        val ratio = FetCompressorSettings.RATIOS.minBy { abs(ln(it / ratioRaw.coerceAtLeast(1f))) }
        val knee = (if (real) v.fetKnee?.toFloat() else p(v.fetKnee)?.let { (it * FetCompressorSettings.MAX_KNEE_DB).toFloat() })
            ?: d.kneeDb
        val gain = (if (real) v.fetGain?.toFloat() else p(v.fetGain)?.let { (it * FetCompressorSettings.MAX_MAKEUP_DB).toFloat() })
            ?: d.makeupDb
        val attack = (if (real) v.fetAttack?.toFloat()
        else p(v.fetAttack)?.let { logMap(it, FetCompressorSettings.MIN_ATTACK_MS, FetCompressorSettings.MAX_ATTACK_MS) }) ?: d.attackMs
        val release = (if (real) v.fetRelease?.toFloat()
        else p(v.fetRelease)?.let { logMap(it, FetCompressorSettings.MIN_RELEASE_MS, FetCompressorSettings.MAX_RELEASE_MS) }) ?: d.releaseMs

        fun r2(x: Float) = (x * 100).roundToInt() / 100f
        return FetCompressorSettings(
            enabled = true,
            thresholdDb = round1(threshold.coerceIn(FetCompressorSettings.MIN_THRESHOLD_DB, 0f)),
            ratio = ratio,
            kneeDb = round1(knee.coerceIn(0f, FetCompressorSettings.MAX_KNEE_DB)),
            autoKnee = v.fetAutoKnee ?: true,
            attackMs = r2(attack.coerceIn(FetCompressorSettings.MIN_ATTACK_MS, FetCompressorSettings.MAX_ATTACK_MS)),
            autoAttack = v.fetAutoAttack ?: true,
            releaseMs = release.coerceIn(FetCompressorSettings.MIN_RELEASE_MS, FetCompressorSettings.MAX_RELEASE_MS).roundToInt().toFloat(),
            autoRelease = v.fetAutoRelease ?: true,
            makeupDb = round1(gain.coerceIn(0f, FetCompressorSettings.MAX_MAKEUP_DB)),
            autoGain = v.fetAutoGain ?: true,
            noClip = v.fetNoClip ?: true,
        )
    }

    private fun bassModeName(mode: Int) = when (mode) {
        1 -> "Pure Bass+"
        2 -> "Subwoofer"
        else -> "Natural Bass"
    }

    private fun round1(v: Float) = (v * 10).roundToInt() / 10f
    private fun fmt(v: Float): String {
        val r = round1(v)
        return if (r == r.roundToInt().toFloat()) r.roundToInt().toString() else r.toString().replace('.', ',')
    }
    private fun signed(v: Float) = (if (v > 0) "+" else "") + fmt(v)
}

/** Uma linha do relatório de importação. */
data class ImportNote(val kind: Kind, val text: String) {
    enum class Kind { OK, APPROX, IGNORED, INFO }
}
