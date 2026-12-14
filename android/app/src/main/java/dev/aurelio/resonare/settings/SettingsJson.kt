package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.ClaritySettings
import dev.aurelio.resonare.audio.CompressorBandSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.DynamicBandSettings
import dev.aurelio.resonare.audio.DynamicBandType
import dev.aurelio.resonare.audio.DynamicEqSettings
import dev.aurelio.resonare.audio.FetCompressorSettings
import dev.aurelio.resonare.audio.FetDetection
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.ReverbSettings
import dev.aurelio.resonare.audio.SpectrumExtensionSettings
import dev.aurelio.resonare.audio.TubeCharacter
import dev.aurelio.resonare.audio.EqSaturationSettings
import dev.aurelio.resonare.audio.SaturationKind
import dev.aurelio.resonare.audio.TapeSettings
import dev.aurelio.resonare.audio.TapeSpeed
import dev.aurelio.resonare.audio.TubeSettings
import dev.aurelio.resonare.audio.SpatialBandSettings
import dev.aurelio.resonare.audio.SpatialEqSettings
import dev.aurelio.resonare.audio.SpatialRoom
import dev.aurelio.resonare.audio.StereoImageSettings
import dev.aurelio.resonare.audio.EqMode
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.FilterType
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.HearingProfile
import dev.aurelio.resonare.audio.ParametricBand
import dev.aurelio.resonare.audio.ParametricEq
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LevelerWindow
import dev.aurelio.resonare.audio.DialogueSettings
import dev.aurelio.resonare.audio.GameModeSettings
import dev.aurelio.resonare.audio.LimiterSettings
import dev.aurelio.resonare.audio.OutputSettings
import dev.aurelio.resonare.audio.SpeakerSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.SurroundSource
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converte os ajustes de som para JSON e de volta. É o formato dos ajustes
 * salvos, dos presets do usuário e dos perfis por saída, e vai ser o formato
 * de exportar/importar presets (os .xml do Viper4Android entram por um
 * importador que gera um [EqSettings]).
 *
 * Leitura tolerante: campo que falta fica no padrão, valor fora da faixa é
 * trazido para dentro dela. Assim um arquivo de uma versão mais velha (ou mais
 * nova) do app nunca quebra a abertura; no pior caso parte volta ao padrão.
 *
 * A chave geral ([EqSettings.enabled]) não entra aqui: ela é global, não faz
 * parte de preset nem de perfil.
 */
object SettingsJson {

    /** Sobe quando o formato mudar de um jeito que a leitura precise saber. */
    const val FORMAT_VERSION = 2

    fun toJson(s: EqSettings): JSONObject = JSONObject().apply {
        put("version", FORMAT_VERSION)
        put("preampDb", s.preampDb.toDouble())
        put("eq", JSONObject().apply {
            put("mode", if (s.eqMode == EqMode.PARAMETRIC) "parametric" else "graphic")
            put("graphic", JSONObject().apply {
                put("layout", s.graphic.layout.id)
                put("bands", JSONArray().apply {
                    s.graphic.layout.bands.forEachIndexed { i, def ->
                        put(JSONObject().apply {
                            put("frequencyHz", def.frequencyHz)
                            put("gainDb", s.graphic.gainsDb.getOrElse(i) { 0f }.toDouble())
                        })
                    }
                })
            })
            put("parametric", bandsToJson(s.parametric.bands))
            put("saturation", JSONObject().apply {
                val es = s.eqSaturation
                put("enabled", es.enabled)
                put("dose", es.dose.toDouble())
                put("mix", es.mix.toDouble())
                put("autoGain", es.autoGain)
                put("oversampling", es.oversampling)
                put("character", es.character.toDouble())
                put("beforeGain", es.beforeGain)
            })
        })
        put("bass", JSONObject().apply {
            put("enabled", s.bass.enabled)
            put("gainDb", s.bass.gainDb.toDouble())
            put("frequencyHz", s.bass.frequencyHz.toDouble())
            put("dynamic", s.bass.dynamic)
        })
        put("dynamicEq", JSONObject().apply {
            put("enabled", s.dynamicEq.enabled)
            put("bands", JSONArray().apply {
                s.dynamicEq.bands.forEach { b ->
                    put(JSONObject().apply {
                        put("enabled", b.enabled)
                        put("type", b.type.id)
                        put("frequencyHz", b.frequencyHz.toDouble())
                        put("q", b.q.toDouble())
                        put("thresholdDb", b.thresholdDb.toDouble())
                        put("rangeDb", b.rangeDb.toDouble())
                        put("attackMs", b.attackMs.toDouble())
                        put("releaseMs", b.releaseMs.toDouble())
                        put("below", b.below)
                    })
                }
            })
        })
        put("psychoBass", JSONObject().apply {
            put("enabled", s.psychoBass.enabled)
            put("cutoffHz", s.psychoBass.cutoffHz.toDouble())
            put("intensity", s.psychoBass.intensity.toDouble())
            put("harmonics", s.psychoBass.harmonics)
            put("originalLevel", s.psychoBass.originalLevel.toDouble())
        })
        put("tube", JSONObject().apply {
            val t = s.tube
            put("enabled", t.enabled)
            put("drive", t.drive.toDouble())
            put("character", t.character.name.lowercase())
            put("mix", t.mix.toDouble())
            put("bias", t.bias.toDouble())
            put("toneDb", t.toneDb.toDouble())
            put("autoGain", t.autoGain)
            put("density", t.density.toDouble())
            put("air", t.air.toDouble())
        })
        put("tape", JSONObject().apply {
            val t = s.tape
            put("enabled", t.enabled)
            put("drive", t.drive.toDouble())
            put("speed", t.speed.name.lowercase())
            put("mix", t.mix.toDouble())
            put("bump", t.bump.toDouble())
            put("treble", t.treble.toDouble())
            put("wow", t.wow.toDouble())
            put("hiss", t.hiss.toDouble())
            put("autoGain", t.autoGain)
        })
        put("spectrumExtension", JSONObject().apply {
            val e = s.spectrumExtension
            put("enabled", e.enabled)
            put("autoStart", e.autoStart)
            put("startHz", e.startHz.toDouble())
            put("intensity", e.intensity.toDouble())
            put("harmonics", e.harmonics)
            put("smooth", e.smooth.toDouble())
        })
        put("fetCompressor", JSONObject().apply {
            val f = s.fetCompressor
            put("enabled", f.enabled)
            put("thresholdDb", f.thresholdDb.toDouble())
            put("ratio", f.ratio.toDouble())
            put("allButtons", f.allButtons)
            put("kneeDb", f.kneeDb.toDouble())
            put("autoKnee", f.autoKnee)
            put("attackMs", f.attackMs.toDouble())
            put("autoAttack", f.autoAttack)
            put("releaseMs", f.releaseMs.toDouble())
            put("autoRelease", f.autoRelease)
            put("makeupDb", f.makeupDb.toDouble())
            put("autoGain", f.autoGain)
            put("detection", f.detection.name.lowercase())
            put("noClip", f.noClip)
            put("mix", f.mix.toDouble())
        })
        put("reverb", JSONObject().apply {
            val r = s.reverb
            put("enabled", r.enabled)
            put("roomSize", r.roomSize.toDouble())
            put("amount", r.amount.toDouble())
            put("damping", r.damping.toDouble())
            put("width", r.width.toDouble())
            put("preDelayMs", r.preDelayMs.toDouble())
            put("dry", r.dry.toDouble())
            put("lowCutHz", r.lowCutHz.toDouble())
            put("highCutHz", r.highCutHz.toDouble())
        })
        put("stereoImage", JSONObject().apply {
            val st = s.stereoImage
            put("enabled", st.enabled)
            put("lowWidth", st.lowWidth.toDouble())
            put("midWidth", st.midWidth.toDouble())
            put("highWidth", st.highWidth.toDouble())
            put("lowCrossoverHz", st.lowCrossoverHz.toDouble())
            put("highCrossoverHz", st.highCrossoverHz.toDouble())
        })
        put("spatialEq", JSONObject().apply {
            put("enabled", s.spatialEq.enabled)
            put("room", s.spatialEq.room.id)
            put("bands", JSONArray().apply {
                s.spatialEq.bands.forEach { b ->
                    put(JSONObject().apply {
                        put("enabled", b.enabled)
                        put("frequencyHz", b.frequencyHz.toDouble())
                        put("q", b.q.toDouble())
                        put("gainDb", b.gainDb.toDouble())
                        put("depth", b.depth.toDouble())
                    })
                }
            })
        })
        put("clarity", JSONObject().apply {
            put("enabled", s.clarity.enabled)
            put("mode", s.clarity.mode.id)
            put("gainDb", s.clarity.gainDb.toDouble())
            put("frequencyHz", s.clarity.frequencyHz.toDouble())
        })
        put("speaker", JSONObject().apply {
            put("enabled", s.speaker.enabled)
            put("cutoffHz", s.speaker.cutoffHz.toDouble())
            put("virtualBass", s.speaker.virtualBass.toDouble())
            put("protect", s.speaker.protect)
            put("onlySpeaker", s.speaker.onlySpeaker)
        })
        put("output", JSONObject().apply {
            put("volumeDb", s.output.volumeDb.toDouble())
            put("balance", s.output.balance.toDouble())
        })
        put("convolver", JSONObject().apply {
            put("enabled", s.convolver.enabled)
            s.convolver.irName?.let { put("irName", it) }
            put("mix", s.convolver.mix.toDouble())
            put("gainDb", s.convolver.gainDb.toDouble())
            put("crossChannel", s.convolver.crossChannel.toDouble())
        })
        put("surround", JSONObject().apply {
            put("enabled", s.surround.enabled)
            put("source", s.surround.source.id)
            s.surround.sofaName?.let { put("sofaName", it) }
            put("angleDeg", s.surround.angleDeg.toDouble())
            put("distanceM", s.surround.distanceM.toDouble())
            put("roomSize", s.surround.roomSize.toDouble())
            put("reverb", s.surround.reverb.toDouble())
            put("mix", s.surround.mix.toDouble())
            put("gainDb", s.surround.gainDb.toDouble())
            put("onlyHeadphones", s.surround.onlyHeadphones)
        })
        put("crossfeed", JSONObject().apply {
            put("enabled", s.crossfeed.enabled)
            put("cutoffHz", s.crossfeed.cutoffHz.toDouble())
            put("feedDb", s.crossfeed.feedDb.toDouble())
        })
        put("leveler", JSONObject().apply {
            put("enabled", s.leveler.enabled)
            put("targetDb", s.leveler.targetDb.toDouble())
            put("maxGainDb", s.leveler.maxGainDb.toDouble())
            put("speedDbPerS", s.leveler.speedDbPerS.toDouble())
            put("window", s.leveler.window.id)
        })
        put("dialogue", JSONObject().apply {
            put("enabled", s.dialogue.enabled)
            put("amount", s.dialogue.amount.toDouble())
            put("background", s.dialogue.background.toDouble())
            put("adaptive", s.dialogue.adaptive)
        })
        put("gameMode", JSONObject().apply {
            put("enabled", s.gameMode.enabled)
            put("footsteps", s.gameMode.footsteps.toDouble())
            put("boom", s.gameMode.boom.toDouble())
            put("quiet", s.gameMode.quiet.toDouble())
            put("spatial", s.gameMode.spatial.toDouble())
            put("lowLatency", s.gameMode.lowLatency)
        })
        put("compressor", JSONObject().apply {
            val c = s.compressor
            put("enabled", c.enabled)
            put("lowCrossoverHz", c.lowCrossoverHz.toDouble())
            put("highCrossoverHz", c.highCrossoverHz.toDouble())
            put("attackMs", c.attackMs.toDouble())
            put("releaseMs", c.releaseMs.toDouble())
            put("bands", JSONArray().apply {
                c.bands.forEach { b ->
                    put(JSONObject().apply {
                        put("thresholdDb", b.thresholdDb.toDouble())
                        put("ratio", b.ratio.toDouble())
                        put("gainDb", b.gainDb.toDouble())
                    })
                }
            })
        })
        put("limiter", JSONObject().apply {
            put("enabled", s.limiter.enabled)
            put("driveDb", s.limiter.driveDb.toDouble())
            put("ceilingDb", s.limiter.ceilingDb.toDouble())
            put("releaseMs", s.limiter.releaseMs.toDouble())
        })
        s.correction?.let { c ->
            put("correction", JSONObject().apply {
                put("enabled", c.enabled)
                put("name", c.name)
                put("source", c.source)
                put("preampDb", c.preampDb.toDouble())
                put("filters", bandsToJson(c.filters))
            })
        }
        s.hearing?.let { h ->
            put("hearing", JSONObject().apply {
                put("enabled", h.enabled)
                put("intensity", h.intensity.toDouble())
                put("measuredAt", h.measuredAt)
                put("device", h.deviceName)
                put("withCorrection", h.withCorrection)
                // Limiares em dBFS por frequência (null = não medido).
                put("freqs", JSONArray().apply { HearingProfile.FREQS.forEach { put(it) } })
                put("left", thresholdsToJson(h.left))
                put("right", thresholdsToJson(h.right))
                put("falseAlarms", h.falseAlarms)
                put("catchTrials", h.catchTrials)
            })
        }
    }

    private fun thresholdsToJson(list: List<Float?>) = JSONArray().apply {
        list.forEach { v -> put(v?.toDouble() ?: JSONObject.NULL) }
    }

    /** Limiares guardados, nas frequências atuais (lidos pela frequência, se a lista mudar). */
    private fun thresholdsFromJson(arr: JSONArray?, freqs: JSONArray?): List<Float?> {
        arr ?: return List(HearingProfile.FREQS.size) { null }
        return HearingProfile.FREQS.map { f ->
            val i = if (freqs == null) HearingProfile.FREQS.indexOf(f)
            else (0 until freqs.length()).firstOrNull { freqs.optDouble(it) == f } ?: -1
            if (i < 0 || i >= arr.length() || arr.isNull(i)) null
            else arr.optDouble(i).takeIf { !it.isNaN() }?.toFloat()?.clamp(-120f, 0f)
        }
    }

    private fun hearingFromJson(h: JSONObject?): HearingProfile? {
        h ?: return null
        val p = HearingProfile(
            enabled = h.bool("enabled", true),
            intensity = h.float("intensity", HearingProfile.DEFAULT_INTENSITY).clamp(0f, 1f),
            measuredAt = h.optLong("measuredAt", 0L),
            deviceName = h.optString("device").trim().take(HearingProfile.MAX_NAME_LENGTH),
            withCorrection = h.bool("withCorrection", false),
            left = thresholdsFromJson(h.optJSONArray("left"), h.optJSONArray("freqs")),
            right = thresholdsFromJson(h.optJSONArray("right"), h.optJSONArray("freqs")),
            falseAlarms = h.optInt("falseAlarms", 0).coerceAtLeast(0),
            catchTrials = h.optInt("catchTrials", 0).coerceAtLeast(0),
        )
        return p.takeIf { (it.left + it.right).any { v -> v != null } }
    }

    private fun bandsToJson(bands: List<ParametricBand>) = JSONArray().apply {
        bands.forEach { b ->
            put(JSONObject().apply {
                put("enabled", b.enabled)
                put("type", typeName(b.type))
                put("frequencyHz", b.frequencyHz.toDouble())
                put("gainDb", b.gainDb.toDouble())
                put("q", b.q.toDouble())
                if (b.slopeDbPerOct != 12) put("slope", b.slopeDbPerOct)
                if (b.saturation > 0f) {
                    put("saturation", b.saturation.toDouble())
                    put("saturationKind", b.saturationKind.name.lowercase())
                }
            })
        }
    }

    private fun bandsFromJson(arr: JSONArray, max: Int): List<ParametricBand> {
        val list = mutableListOf<ParametricBand>()
        for (i in 0 until arr.length()) {
            if (list.size >= max) break
            val b = arr.optJSONObject(i) ?: continue
            val type = parseType(b.optString("type")) ?: continue
            list += ParametricBand(
                enabled = b.bool("enabled", true),
                type = type,
                frequencyHz = b.float("frequencyHz", 1000f)
                    .clamp(ParametricEq.MIN_FREQ_HZ, ParametricEq.MAX_FREQ_HZ),
                gainDb = b.float("gainDb", 0f).clamp(-ParametricEq.MAX_GAIN_DB, ParametricEq.MAX_GAIN_DB),
                q = b.float("q", 1f).clamp(ParametricEq.MIN_Q, ParametricEq.MAX_Q),
                // Até o app 0.16 não existia: tudo era 12 dB/oitava.
                slopeDbPerOct = if (b.optInt("slope", 12) >= 24) 24 else 12,
                // Até o app 0.26 não existia: sem saturação.
                saturation = b.float("saturation", 0f).clamp(0f, 1f),
                saturationKind = SaturationKind.entries.firstOrNull { it.name.lowercase() == b.optString("saturationKind") }
                    ?: SaturationKind.TUBE,
            )
        }
        return list
    }

    private fun correctionFromJson(c: JSONObject?): HeadphoneCorrection? {
        c ?: return null
        val filters = bandsFromJson(c.optJSONArray("filters") ?: JSONArray(), HeadphoneCorrection.MAX_FILTERS)
        val name = c.optString("name").trim().take(HeadphoneCorrection.MAX_NAME_LENGTH)
        if (filters.isEmpty() || name.isEmpty()) return null
        return HeadphoneCorrection(
            enabled = c.bool("enabled", true),
            name = name,
            source = c.optString("source").trim().take(HeadphoneCorrection.MAX_NAME_LENGTH),
            preampDb = c.float("preampDb", 0f).clamp(HeadphoneCorrection.MIN_PREAMP_DB, HeadphoneCorrection.MAX_PREAMP_DB),
            filters = filters,
        )
    }

    /** Lê ajustes salvos. [enabled] vem de fora (chave geral). */
    fun fromJson(o: JSONObject?, enabled: Boolean = true): EqSettings {
        val d = EqSettings()
        if (o == null) return d.copy(enabled = enabled)

        var eqMode = d.eqMode
        var graphic = d.graphic
        var parametric = d.parametric
        var eqSaturation = d.eqSaturation
        when (val eq = o.opt("eq")) {
            // Formato 1 (app até 0.7.0): lista com as 5 bandas fixas. Vira a
            // disposição "5 (clássico)", com os mesmos filtros: o som não muda.
            is JSONArray -> graphic = readGraphicBands(GraphicLayout.CLASSIC_5, eq)
            is JSONObject -> {
                eqMode = if (eq.optString("mode") == "parametric") EqMode.PARAMETRIC else EqMode.GRAPHIC
                eq.optJSONObject("graphic")?.let { g ->
                    val arr = g.optJSONArray("bands") ?: JSONArray()
                    // Disposição desconhecida (de uma versão mais nova): usa a de
                    // mesmo tamanho, se houver; senão a padrão.
                    val layout = GraphicLayout.byId(g.optString("layout"))
                        ?: GraphicLayout.bySize(arr.length()) ?: GraphicLayout.DEFAULT
                    graphic = readGraphicBands(layout, arr)
                }
                eq.optJSONArray("parametric")?.let { arr ->
                    parametric = ParametricEq(bandsFromJson(arr, ParametricEq.MAX_BANDS))
                }
                eq.optJSONObject("saturation")?.let { v ->
                    val sd = d.eqSaturation
                    eqSaturation = EqSaturationSettings(
                        enabled = v.bool("enabled", sd.enabled),
                        dose = v.float("dose", sd.dose).clamp(0f, EqSaturationSettings.MAX_DOSE),
                        mix = v.float("mix", sd.mix).clamp(0f, 1f),
                        autoGain = v.bool("autoGain", sd.autoGain),
                        oversampling = if (v.optInt("oversampling", sd.oversampling) >= 4) 4 else 2,
                        character = v.float("character", sd.character).clamp(-1f, 1f),
                        beforeGain = v.bool("beforeGain", sd.beforeGain),
                    )
                }
            }
        }

        val bass = o.optJSONObject("bass").let { b ->
            val bd = d.bass
            BassSettings(
                enabled = b.bool("enabled", bd.enabled),
                gainDb = b.float("gainDb", bd.gainDb).clamp(0f, BassSettings.MAX_GAIN_DB),
                frequencyHz = b.float("frequencyHz", bd.frequencyHz)
                    .clamp(BassSettings.MIN_FREQ_HZ, BassSettings.MAX_FREQ_HZ),
                dynamic = b.bool("dynamic", bd.dynamic),
            )
        }

        val dynamicEq = o.optJSONObject("dynamicEq").let { v ->
            val dd = d.dynamicEq
            val arr = v?.optJSONArray("bands")
            val bands = if (arr == null) dd.bands else buildList {
                for (i in 0 until arr.length()) {
                    if (size >= DynamicEqSettings.MAX_BANDS) break
                    val b = arr.optJSONObject(i) ?: continue
                    val bd = DynamicBandSettings()
                    add(
                        DynamicBandSettings(
                            enabled = b.bool("enabled", true),
                            type = DynamicBandType.byId(b.optString("type")) ?: bd.type,
                            frequencyHz = b.float("frequencyHz", bd.frequencyHz)
                                .clamp(DynamicBandSettings.MIN_FREQ_HZ, DynamicBandSettings.MAX_FREQ_HZ),
                            q = b.float("q", bd.q).clamp(DynamicBandSettings.MIN_Q, DynamicBandSettings.MAX_Q),
                            thresholdDb = b.float("thresholdDb", bd.thresholdDb).clamp(DynamicBandSettings.MIN_THRESHOLD_DB, 0f),
                            rangeDb = b.float("rangeDb", bd.rangeDb)
                                .clamp(-DynamicBandSettings.MAX_RANGE_DB, DynamicBandSettings.MAX_RANGE_DB),
                            attackMs = b.float("attackMs", bd.attackMs)
                                .clamp(DynamicBandSettings.MIN_ATTACK_MS, DynamicBandSettings.MAX_ATTACK_MS),
                            releaseMs = b.float("releaseMs", bd.releaseMs)
                                .clamp(DynamicBandSettings.MIN_RELEASE_MS, DynamicBandSettings.MAX_RELEASE_MS),
                            below = b.bool("below", false),
                        ),
                    )
                }
            }
            DynamicEqSettings(enabled = v.bool("enabled", dd.enabled), bands = bands)
        }

        val spatialEq = o.optJSONObject("spatialEq").let { v ->
            val sd = d.spatialEq
            val arr = v?.optJSONArray("bands")
            val bands = if (arr == null) sd.bands else buildList {
                for (i in 0 until arr.length()) {
                    if (size >= SpatialEqSettings.MAX_BANDS) break
                    val b = arr.optJSONObject(i) ?: continue
                    val bd = SpatialBandSettings()
                    add(
                        SpatialBandSettings(
                            enabled = b.bool("enabled", true),
                            frequencyHz = b.float("frequencyHz", bd.frequencyHz)
                                .clamp(SpatialBandSettings.MIN_FREQ_HZ, SpatialBandSettings.MAX_FREQ_HZ),
                            q = b.float("q", bd.q).clamp(SpatialBandSettings.MIN_Q, SpatialBandSettings.MAX_Q),
                            gainDb = b.float("gainDb", 0f)
                                .clamp(-SpatialBandSettings.MAX_GAIN_DB, SpatialBandSettings.MAX_GAIN_DB),
                            depth = b.float("depth", 0f)
                                .clamp(-SpatialBandSettings.MAX_DEPTH, SpatialBandSettings.MAX_DEPTH),
                        ),
                    )
                }
            }
            SpatialEqSettings(
                enabled = v.bool("enabled", sd.enabled),
                room = SpatialRoom.byId(v?.optString("room")) ?: sd.room,
                bands = bands,
            )
        }

        val psychoBass = o.optJSONObject("psychoBass").let { v ->
            val pd = d.psychoBass
            PsychoBassSettings(
                enabled = v.bool("enabled", pd.enabled),
                cutoffHz = v.float("cutoffHz", pd.cutoffHz).clamp(PsychoBassSettings.MIN_CUTOFF_HZ, PsychoBassSettings.MAX_CUTOFF_HZ),
                intensity = v.float("intensity", pd.intensity).clamp(0f, 1f),
                harmonics = (v?.optInt("harmonics", pd.harmonics) ?: pd.harmonics)
                    .coerceIn(PsychoBassSettings.MIN_HARMONICS, PsychoBassSettings.MAX_HARMONICS),
                originalLevel = v.float("originalLevel", pd.originalLevel).clamp(0f, 1f),
            )
        }

        val tube = o.optJSONObject("tube").let { v ->
            val td = d.tube
            TubeSettings(
                enabled = v.bool("enabled", td.enabled),
                drive = v.float("drive", td.drive).clamp(0f, 1f),
                character = TubeCharacter.entries.firstOrNull { it.name.lowercase() == v?.optString("character") } ?: td.character,
                mix = v.float("mix", td.mix).clamp(0f, 1f),
                bias = v.float("bias", td.bias).clamp(-1f, 1f),
                toneDb = v.float("toneDb", td.toneDb).clamp(TubeSettings.MIN_TONE_DB, TubeSettings.MAX_TONE_DB),
                autoGain = v.bool("autoGain", td.autoGain),
                density = v.float("density", td.density).clamp(0f, 1f),
                air = v.float("air", td.air).clamp(0f, 1f),
            )
        }

        val tape = o.optJSONObject("tape").let { v ->
            val td = d.tape
            TapeSettings(
                enabled = v.bool("enabled", td.enabled),
                drive = v.float("drive", td.drive).clamp(0f, 1f),
                speed = TapeSpeed.entries.firstOrNull { it.name.lowercase() == v?.optString("speed") } ?: td.speed,
                mix = v.float("mix", td.mix).clamp(0f, 1f),
                bump = v.float("bump", td.bump).clamp(0f, TapeSettings.MAX_BUMP),
                treble = v.float("treble", td.treble).clamp(-1f, 1f),
                wow = v.float("wow", td.wow).clamp(0f, 1f),
                hiss = v.float("hiss", td.hiss).clamp(0f, 1f),
                autoGain = v.bool("autoGain", td.autoGain),
            )
        }

        val spectrumExtension = o.optJSONObject("spectrumExtension").let { v ->
            val ed = d.spectrumExtension
            SpectrumExtensionSettings(
                enabled = v.bool("enabled", ed.enabled),
                autoStart = v.bool("autoStart", ed.autoStart),
                startHz = v.float("startHz", ed.startHz).clamp(SpectrumExtensionSettings.MIN_START_HZ, SpectrumExtensionSettings.MAX_START_HZ),
                intensity = v.float("intensity", ed.intensity).clamp(0f, 1f),
                harmonics = (v?.optInt("harmonics", ed.harmonics) ?: ed.harmonics)
                    .coerceIn(SpectrumExtensionSettings.MIN_HARMONICS, SpectrumExtensionSettings.MAX_HARMONICS),
                smooth = v.float("smooth", ed.smooth).clamp(0f, 1f),
            )
        }

        val fetCompressor = o.optJSONObject("fetCompressor").let { v ->
            val fd = d.fetCompressor
            FetCompressorSettings(
                enabled = v.bool("enabled", fd.enabled),
                thresholdDb = v.float("thresholdDb", fd.thresholdDb).clamp(FetCompressorSettings.MIN_THRESHOLD_DB, 0f),
                ratio = v.float("ratio", fd.ratio).clamp(1f, FetCompressorSettings.MAX_RATIO),
                allButtons = v.bool("allButtons", fd.allButtons),
                kneeDb = v.float("kneeDb", fd.kneeDb).clamp(0f, FetCompressorSettings.MAX_KNEE_DB),
                autoKnee = v.bool("autoKnee", fd.autoKnee),
                attackMs = v.float("attackMs", fd.attackMs).clamp(FetCompressorSettings.MIN_ATTACK_MS, FetCompressorSettings.MAX_ATTACK_MS),
                autoAttack = v.bool("autoAttack", fd.autoAttack),
                releaseMs = v.float("releaseMs", fd.releaseMs).clamp(FetCompressorSettings.MIN_RELEASE_MS, FetCompressorSettings.MAX_RELEASE_MS),
                autoRelease = v.bool("autoRelease", fd.autoRelease),
                makeupDb = v.float("makeupDb", fd.makeupDb).clamp(0f, FetCompressorSettings.MAX_MAKEUP_DB),
                autoGain = v.bool("autoGain", fd.autoGain),
                detection = FetDetection.entries.firstOrNull { it.name.lowercase() == v?.optString("detection") } ?: fd.detection,
                noClip = v.bool("noClip", fd.noClip),
                mix = v.float("mix", fd.mix).clamp(0f, 1f),
            )
        }

        val reverb = o.optJSONObject("reverb").let { v ->
            val rd = d.reverb
            ReverbSettings(
                enabled = v.bool("enabled", rd.enabled),
                roomSize = v.float("roomSize", rd.roomSize).clamp(0f, 1f),
                amount = v.float("amount", rd.amount).clamp(0f, 1f),
                damping = v.float("damping", rd.damping).clamp(0f, 1f),
                width = v.float("width", rd.width).clamp(0f, 1f),
                preDelayMs = v.float("preDelayMs", rd.preDelayMs).clamp(0f, ReverbSettings.MAX_PRE_DELAY_MS),
                dry = v.float("dry", rd.dry).clamp(0f, 1f),
                lowCutHz = v.float("lowCutHz", rd.lowCutHz).clamp(ReverbSettings.MIN_LOW_CUT_HZ, ReverbSettings.MAX_LOW_CUT_HZ),
                highCutHz = v.float("highCutHz", rd.highCutHz).clamp(ReverbSettings.MIN_HIGH_CUT_HZ, ReverbSettings.MAX_HIGH_CUT_HZ),
            )
        }

        val stereoImage = o.optJSONObject("stereoImage").let { v ->
            val sd = d.stereoImage
            StereoImageSettings(
                enabled = v.bool("enabled", sd.enabled),
                lowWidth = v.float("lowWidth", sd.lowWidth).clamp(0f, StereoImageSettings.MAX_WIDTH),
                midWidth = v.float("midWidth", sd.midWidth).clamp(0f, StereoImageSettings.MAX_WIDTH),
                highWidth = v.float("highWidth", sd.highWidth).clamp(0f, StereoImageSettings.MAX_WIDTH),
                lowCrossoverHz = v.float("lowCrossoverHz", sd.lowCrossoverHz)
                    .clamp(StereoImageSettings.MIN_LOW_CROSSOVER_HZ, StereoImageSettings.MAX_LOW_CROSSOVER_HZ),
                highCrossoverHz = v.float("highCrossoverHz", sd.highCrossoverHz)
                    .clamp(StereoImageSettings.MIN_HIGH_CROSSOVER_HZ, StereoImageSettings.MAX_HIGH_CROSSOVER_HZ),
            )
        }

        val clarity = o.optJSONObject("clarity").let { c ->
            val cd = d.clarity
            ClaritySettings(
                enabled = c.bool("enabled", cd.enabled),
                mode = ClarityMode.byId(c?.optString("mode")) ?: cd.mode,
                gainDb = c.float("gainDb", cd.gainDb).clamp(0f, ClaritySettings.MAX_GAIN_DB),
                frequencyHz = c.float("frequencyHz", cd.frequencyHz)
                    .clamp(ClaritySettings.MIN_FREQ_HZ, ClaritySettings.MAX_FREQ_HZ),
            )
        }

        val speaker = o.optJSONObject("speaker").let { k ->
            val kd = d.speaker
            SpeakerSettings(
                enabled = k.bool("enabled", kd.enabled),
                cutoffHz = k.float("cutoffHz", kd.cutoffHz)
                    .clamp(SpeakerSettings.MIN_CUTOFF_HZ, SpeakerSettings.MAX_CUTOFF_HZ),
                virtualBass = k.float("virtualBass", kd.virtualBass).clamp(0f, 1f),
                protect = k.bool("protect", kd.protect),
                onlySpeaker = k.bool("onlySpeaker", kd.onlySpeaker),
            )
        }

        val output = o.optJSONObject("output").let { v ->
            OutputSettings(
                volumeDb = v.float("volumeDb", 0f).clamp(OutputSettings.MIN_VOLUME_DB, OutputSettings.MAX_VOLUME_DB),
                balance = v.float("balance", 0f).clamp(-1f, 1f),
            )
        }

        val convolver = o.optJSONObject("convolver").let { c ->
            val cd = d.convolver
            ConvolverSettings(
                enabled = c.bool("enabled", cd.enabled),
                irName = c?.optString("irName")?.takeIf { it.isNotBlank() }?.let { ImpulseNames.clean(it) },
                mix = c.float("mix", cd.mix).clamp(0f, 1f),
                gainDb = c.float("gainDb", cd.gainDb).clamp(ConvolverSettings.MIN_GAIN_DB, ConvolverSettings.MAX_GAIN_DB),
                crossChannel = c.float("crossChannel", cd.crossChannel).clamp(0f, 1f),
            )
        }

        val surround = o.optJSONObject("surround").let { v ->
            val sd = d.surround
            val sofa = v?.optString("sofaName")?.takeIf { it.isNotBlank() }?.let { SofaNames.clean(it) }
            var source = SurroundSource.byId(v?.optString("source")) ?: sd.source
            if (source == SurroundSource.FILE && sofa == null) source = SurroundSource.SIMPLE
            SurroundSettings(
                enabled = v.bool("enabled", sd.enabled),
                source = source,
                sofaName = sofa,
                angleDeg = v.float("angleDeg", sd.angleDeg).clamp(SurroundSettings.MIN_ANGLE, SurroundSettings.MAX_ANGLE),
                distanceM = v.float("distanceM", sd.distanceM).clamp(SurroundSettings.MIN_DISTANCE, SurroundSettings.MAX_DISTANCE),
                roomSize = v.float("roomSize", sd.roomSize).clamp(0f, 1f),
                reverb = v.float("reverb", sd.reverb).clamp(0f, 1f),
                mix = v.float("mix", sd.mix).clamp(0f, 1f),
                gainDb = v.float("gainDb", sd.gainDb).clamp(SurroundSettings.MIN_GAIN_DB, SurroundSettings.MAX_GAIN_DB),
                onlyHeadphones = v.bool("onlyHeadphones", sd.onlyHeadphones),
            )
        }

        val crossfeed = o.optJSONObject("crossfeed").let { x ->
            val xd = d.crossfeed
            CrossfeedSettings(
                enabled = x.bool("enabled", xd.enabled),
                cutoffHz = x.float("cutoffHz", xd.cutoffHz)
                    .clamp(CrossfeedSettings.MIN_CUTOFF_HZ, CrossfeedSettings.MAX_CUTOFF_HZ),
                feedDb = x.float("feedDb", xd.feedDb)
                    .clamp(CrossfeedSettings.MIN_FEED_DB, CrossfeedSettings.MAX_FEED_DB),
            )
        }

        val leveler = o.optJSONObject("leveler").let { l ->
            val ld = d.leveler
            LevelerSettings(
                enabled = l.bool("enabled", ld.enabled),
                targetDb = l.float("targetDb", ld.targetDb)
                    .clamp(LevelerSettings.MIN_TARGET_DB, LevelerSettings.MAX_TARGET_DB),
                maxGainDb = l.float("maxGainDb", ld.maxGainDb).clamp(0f, LevelerSettings.MAX_GAIN_DB),
                speedDbPerS = l.float("speedDbPerS", ld.speedDbPerS)
                    .clamp(LevelerSettings.SLOW, LevelerSettings.FAST),
                // Arquivo do app 0.15 ou antes, com o nivelador ligado: ele media
                // 0,4 s, que hoje é o "Constante". Não muda o som de quem atualiza.
                window = LevelerWindow.byId(l?.optString("window"))
                    ?: if (l != null && l.bool("enabled", false)) LevelerWindow.CONSTANT else ld.window,
            )
        }

        val dialogue = o.optJSONObject("dialogue").let { v ->
            val dd = d.dialogue
            DialogueSettings(
                enabled = v.bool("enabled", dd.enabled),
                amount = v.float("amount", dd.amount).clamp(0f, 1f),
                background = v.float("background", dd.background).clamp(0f, 1f),
                adaptive = v.bool("adaptive", dd.adaptive),
            )
        }

        val gameMode = o.optJSONObject("gameMode").let { v ->
            val gd = d.gameMode
            GameModeSettings(
                enabled = v.bool("enabled", gd.enabled),
                footsteps = v.float("footsteps", gd.footsteps).clamp(0f, 1f),
                boom = v.float("boom", gd.boom).clamp(0f, 1f),
                quiet = v.float("quiet", gd.quiet).clamp(0f, 1f),
                spatial = v.float("spatial", gd.spatial).clamp(0f, 1f),
                lowLatency = v.bool("lowLatency", gd.lowLatency),
            )
        }

        val compressor = o.optJSONObject("compressor").let { c ->
            val cd = d.compressor
            val bands = cd.bands.toMutableList()
            c?.optJSONArray("bands")?.let { arr ->
                for (i in 0 until minOf(arr.length(), bands.size)) {
                    val b = arr.optJSONObject(i)
                    val bd = cd.bands[i]
                    bands[i] = CompressorBandSettings(
                        thresholdDb = b.float("thresholdDb", bd.thresholdDb)
                            .clamp(CompressorSettings.MIN_THRESHOLD_DB, 0f),
                        ratio = b.float("ratio", bd.ratio).clamp(1f, CompressorSettings.MAX_RATIO),
                        gainDb = b.float("gainDb", bd.gainDb)
                            .clamp(CompressorSettings.MIN_GAIN_DB, CompressorSettings.MAX_GAIN_DB),
                    )
                }
            }
            CompressorSettings(
                enabled = c.bool("enabled", cd.enabled),
                lowCrossoverHz = c.float("lowCrossoverHz", cd.lowCrossoverHz)
                    .clamp(CompressorSettings.MIN_LOW_CROSSOVER_HZ, CompressorSettings.MAX_LOW_CROSSOVER_HZ),
                highCrossoverHz = c.float("highCrossoverHz", cd.highCrossoverHz)
                    .clamp(CompressorSettings.MIN_HIGH_CROSSOVER_HZ, CompressorSettings.MAX_HIGH_CROSSOVER_HZ),
                attackMs = c.float("attackMs", cd.attackMs)
                    .clamp(CompressorSettings.MIN_ATTACK_MS, CompressorSettings.MAX_ATTACK_MS),
                releaseMs = c.float("releaseMs", cd.releaseMs)
                    .clamp(CompressorSettings.MIN_RELEASE_MS, CompressorSettings.MAX_RELEASE_MS),
                bands = bands,
            )
        }

        val limiter = o.optJSONObject("limiter").let { l ->
            val ld = d.limiter
            LimiterSettings(
                enabled = l.bool("enabled", ld.enabled),
                driveDb = l.float("driveDb", ld.driveDb).clamp(0f, LimiterSettings.MAX_DRIVE_DB),
                ceilingDb = l.float("ceilingDb", ld.ceilingDb).clamp(LimiterSettings.MIN_CEILING_DB, 0f),
                releaseMs = l.float("releaseMs", ld.releaseMs)
                    .clamp(LimiterSettings.MIN_RELEASE_MS, LimiterSettings.MAX_RELEASE_MS),
            )
        }

        return EqSettings(
            enabled = enabled,
            preampDb = o.float("preampDb", 0f).clamp(PREAMP_MIN_DB, PREAMP_MAX_DB),
            eqMode = eqMode,
            graphic = graphic,
            parametric = parametric,
            eqSaturation = eqSaturation,
            dynamicEq = dynamicEq,
            bass = bass,
            psychoBass = psychoBass,
            clarity = clarity,
            spectrumExtension = spectrumExtension,
            tube = tube,
            tape = tape,
            dialogue = dialogue,
            gameMode = gameMode,
            stereoImage = stereoImage,
            spatialEq = spatialEq,
            convolver = convolver,
            surround = surround,
            reverb = reverb,
            crossfeed = crossfeed,
            leveler = leveler,
            fetCompressor = fetCompressor,
            compressor = compressor,
            speaker = speaker,
            output = output,
            limiter = limiter,
            correction = correctionFromJson(o.optJSONObject("correction")),
            hearing = hearingFromJson(o.optJSONObject("hearing")),
        )
    }

    private fun readGraphicBands(layout: GraphicLayout, arr: JSONArray): GraphicEq {
        val gains = MutableList(layout.size) { 0f }
        for (i in 0 until minOf(arr.length(), gains.size)) {
            gains[i] = arr.optJSONObject(i).float("gainDb", 0f).clamp(-EqSettings.MAX_GAIN_DB, EqSettings.MAX_GAIN_DB)
        }
        return GraphicEq(layout, gains)
    }

    private val TYPE_NAMES = mapOf(
        FilterType.PEAKING to "peaking",
        FilterType.LOW_SHELF to "lowShelf",
        FilterType.HIGH_SHELF to "highShelf",
        FilterType.LOW_PASS to "lowPass",
        FilterType.HIGH_PASS to "highPass",
    )

    fun typeName(t: FilterType): String = TYPE_NAMES.getValue(t)

    fun parseType(name: String?): FilterType? = TYPE_NAMES.entries.firstOrNull { it.value == name }?.key

    const val PREAMP_MIN_DB = -12f
    const val PREAMP_MAX_DB = 6f

    private fun JSONObject?.float(key: String, default: Float): Float {
        if (this == null || !has(key)) return default
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN() || v.isInfinite()) default else v.toFloat()
    }

    private fun JSONObject?.bool(key: String, default: Boolean): Boolean =
        if (this == null || !has(key)) default else optBoolean(key, default)

    private fun Float.clamp(min: Float, max: Float) = coerceIn(min, max)
}
