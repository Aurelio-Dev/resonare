package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.BassSettings
import dev.aurelio.resonare.audio.CompressorBandSettings
import dev.aurelio.resonare.audio.CompressorSettings
import dev.aurelio.resonare.audio.CrossfeedSettings
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.LevelerSettings
import dev.aurelio.resonare.audio.LimiterSettings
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
    const val FORMAT_VERSION = 1

    fun toJson(s: EqSettings): JSONObject = JSONObject().apply {
        put("version", FORMAT_VERSION)
        put("preampDb", s.preampDb.toDouble())
        put("eq", JSONArray().apply {
            EqSettings.BANDS.forEachIndexed { i, def ->
                put(JSONObject().apply {
                    put("frequencyHz", def.frequencyHz)
                    put("gainDb", s.gainsDb.getOrElse(i) { 0f }.toDouble())
                })
            }
        })
        put("bass", JSONObject().apply {
            put("enabled", s.bass.enabled)
            put("gainDb", s.bass.gainDb.toDouble())
            put("frequencyHz", s.bass.frequencyHz.toDouble())
            put("dynamic", s.bass.dynamic)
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
    }

    /** Lê ajustes salvos. [enabled] vem de fora (chave geral). */
    fun fromJson(o: JSONObject?, enabled: Boolean = true): EqSettings {
        val d = EqSettings()
        if (o == null) return d.copy(enabled = enabled)

        val gains = MutableList(EqSettings.BANDS.size) { 0f }
        o.optJSONArray("eq")?.let { arr ->
            for (i in 0 until minOf(arr.length(), gains.size)) {
                gains[i] = arr.optJSONObject(i).float("gainDb", 0f)
                    .clamp(-EqSettings.MAX_GAIN_DB, EqSettings.MAX_GAIN_DB)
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
            gainsDb = gains,
            bass = bass,
            crossfeed = crossfeed,
            leveler = leveler,
            compressor = compressor,
            limiter = limiter,
        )
    }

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
