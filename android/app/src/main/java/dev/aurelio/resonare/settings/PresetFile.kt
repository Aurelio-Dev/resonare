package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.HeadphoneCorrection
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/** Um preset lido de um arquivo, ainda não salvo na lista. */
data class ImportedPreset(
    val name: String,
    val settings: EqSettings,
    /** De onde veio ("Resonare", "ViPER4Android FX 2.7 (XML)"...). */
    val source: String,
    val notes: List<ImportNote> = emptyList(),
    /** Arquivo do Equalizer APO / AutoEQ: o mesmo conteúdo como correção do fone (se der). */
    val correction: HeadphoneCorrection? = null,
)

/** Resultado de ler um arquivo. */
sealed interface FileImport {
    val fileName: String

    data class Ok(override val fileName: String, val presets: List<ImportedPreset>) : FileImport
    data class Failed(override val fileName: String, val message: String) : FileImport
}

/**
 * Arquivo de presets do Resonare: JSON com uma lista de presets, cada um com
 * os ajustes no mesmo formato do settings.json ([SettingsJson]). Um arquivo
 * pode ter um preset ou todos.
 *
 * ```
 * { "format": "resonare-presets", "version": 1, "app": "0.7.0",
 *   "presets": [ { "name": "Meu fone", "settings": { ... } } ] }
 * ```
 *
 * Também lê presets do ViPER4Android (ver [ViperImport]), arquivos do
 * Equalizer APO / AutoEQ (ver [EqApoImport]) e o próprio
 * settings.json do app (pega os presets dele).
 */
object PresetFile {

    const val FORMAT = "resonare-presets"
    const val VERSION = 1
    const val EXTENSION = ".resonare.json"
    const val MIME = "application/json"

    /** Arquivo maior que isso não é preset (presets têm poucos KB). */
    const val MAX_BYTES = 1 shl 20

    fun export(presets: List<UserPreset>, appVersion: String): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("app", appVersion)
        put("presets", JSONArray().apply {
            presets.forEach { p ->
                put(JSONObject().apply {
                    put("name", p.name)
                    put("settings", SettingsJson.toJson(p.settings))
                })
            }
        })
    }.toString(2)

    /** Nome de arquivo para exportar: "Meu fone.resonare.json", sem caracteres que dão problema. */
    fun fileName(base: String): String {
        val clean = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').ifEmpty { "presets" }
        return clean.take(60) + EXTENSION
    }

    /**
     * Lê qualquer arquivo de preset que o Resonare entende. Nunca lança exceção.
     * [impulses]: arquivos .irs/.wav do convolver que já estão no app (um
     * preset do Viper que cita um deles liga o convolver com ele).
     */
    fun read(fileName: String, bytes: ByteArray, impulses: Collection<String> = emptyList()): FileImport {
        val lower = fileName.lowercase()
        if (bytes.size > MAX_BYTES) return FileImport.Failed(fileName, "Arquivo grande demais para ser um preset.")
        if (lower.endsWith(".irs") || lower.endsWith(".wav")) {
            return FileImport.Failed(fileName, "Esse é um arquivo de resposta ao impulso: ele vai para o convolver (Efeitos > Convolver), não para os presets.")
        }
        if (lower.endsWith(".vdc")) {
            return FileImport.Failed(fileName, "Arquivos .vdc (ViPER-DDC) ainda não são lidos pelo Resonare.")
        }
        val text = bytes.toString(Charsets.UTF_8).removePrefix("﻿")
        val start = text.trimStart()
        val base = baseName(fileName)
        return runCatching {
            when {
                start.startsWith("<") -> {
                    val v = ViperImport.parseXml(bytes)
                        ?: return FileImport.Failed(fileName, "Esse XML não parece um preset do ViPER4Android.")
                    FileImport.Ok(fileName, listOf(fromViper(base, v, impulses)))
                }
                start.startsWith("{") -> readJson(fileName, base, JSONObject(start), impulses)
                EqApoImport.looksLike(text) -> {
                    val p = EqApoImport.toPreset(text, fileName)
                        ?: return FileImport.Failed(fileName, "O arquivo do Equalizer APO não tem nenhum filtro.")
                    val c = (EqApoImport.toCorrection(text, fileName) as? EqApoImport.CorrectionResult.Ok)?.correction
                    FileImport.Ok(fileName, listOf(p.copy(settings = Presets.forPreset(p.settings), correction = c)))
                }
                else -> {
                    val v = ViperImport.parsePrf(text)
                        ?: return FileImport.Failed(fileName, UNKNOWN)
                    FileImport.Ok(fileName, listOf(fromViper(base, v, impulses)))
                }
            }
        }.getOrElse { e ->
            FileImport.Failed(fileName, if (e is JSONException) "Arquivo JSON com erro: não consegui ler." else UNKNOWN)
        }
    }

    private const val UNKNOWN =
        "Formato não reconhecido. O Resonare lê presets do próprio Resonare (.json), do ViPER4Android " +
            "(.xml, .json ou .prf) e do Equalizer APO / AutoEQ (.txt)."

    private fun readJson(fileName: String, base: String, o: JSONObject, impulses: Collection<String>): FileImport {
        when (o.optString("format")) {
            FORMAT -> {
                val arr = o.optJSONArray("presets") ?: JSONArray()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val p = arr.optJSONObject(i) ?: continue
                        val name = Presets.cleanName(p.optString("name")).take(Presets.MAX_NAME_LENGTH)
                        val settings = Presets.forPreset(SettingsJson.fromJson(p.optJSONObject("settings")))
                        add(ImportedPreset(name.ifEmpty { base }, settings, "Resonare", resonareNotes(o)))
                    }
                }
                return if (list.isEmpty()) FileImport.Failed(fileName, "O arquivo não tem nenhum preset.")
                else FileImport.Ok(fileName, list)
            }
            SavedState.FORMAT -> {
                val list = SavedState.fromJson(o).presets.map { ImportedPreset(it.name, it.settings, "Resonare") }
                return if (list.isEmpty()) FileImport.Failed(fileName, "Esse arquivo de ajustes não tem presets salvos.")
                else FileImport.Ok(fileName, list)
            }
        }
        val v = ViperImport.parseJson(o) ?: return FileImport.Failed(fileName, UNKNOWN)
        return FileImport.Ok(fileName, listOf(fromViper(base, v, impulses)))
    }

    private fun resonareNotes(o: JSONObject): List<ImportNote> {
        val version = o.optInt("version", VERSION)
        return if (version > VERSION) {
            listOf(ImportNote(ImportNote.Kind.INFO, "Arquivo de uma versão mais nova do Resonare: o que esta versão não conhece ficou no padrão."))
        } else emptyList()
    }

    private fun fromViper(base: String, v: ViperImport.Values, impulses: Collection<String>): ImportedPreset {
        val (settings, notes) = ViperImport.toResonare(v, impulses)
        return ImportedPreset(viperName(base), Presets.normalize(settings), v.source, notes)
    }

    /** Nome do arquivo sem pasta e sem extensões conhecidas. */
    fun baseName(fileName: String): String {
        var n = fileName.substringAfterLast('/').substringAfterLast('\\')
        listOf(EXTENSION, ".json", ".xml", ".prf", ".txt").forEach { ext ->
            if (n.endsWith(ext, ignoreCase = true)) n = n.dropLast(ext.length)
        }
        return Presets.cleanName(n.replace('_', ' ')).take(Presets.MAX_NAME_LENGTH).ifEmpty { "Preset importado" }
    }

    /** Arquivos de perfil do Viper 2.x se chamam "com.vipercn.viper4android_v2.headset": vira "Viper (fone)". */
    private fun viperName(base: String): String {
        val m = Regex("(?i)viper4android[^.]*\\.(headset|speaker|bluetooth|usb)").find(base) ?: return base
        val kind = when (m.groupValues[1].lowercase()) {
            "headset" -> "fone"
            "speaker" -> "alto-falante"
            "bluetooth" -> "Bluetooth"
            else -> "USB"
        }
        return "Viper ($kind)"
    }

    /**
     * Junta os importados à lista. Nome repetido não substitui nada: ganha
     * " (2)", " (3)"... Devolve a lista nova e os presets como ficaram.
     */
    fun addAll(
        list: List<UserPreset>,
        imported: List<ImportedPreset>,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): Pair<List<UserPreset>, List<UserPreset>> {
        var out = list
        val added = imported.map { p ->
            val preset = UserPreset(newId(), uniqueName(out, p.name), Presets.forPreset(p.settings))
            out = out + preset
            preset
        }
        return out to added
    }

    fun uniqueName(list: List<UserPreset>, wanted: String): String {
        val clean = Presets.cleanName(wanted).take(Presets.MAX_NAME_LENGTH).ifEmpty { "Preset importado" }
        if (list.none { it.name.equals(clean, ignoreCase = true) }) return clean
        var n = 2
        while (true) {
            val suffix = " ($n)"
            val candidate = clean.take(Presets.MAX_NAME_LENGTH - suffix.length).trimEnd() + suffix
            if (list.none { it.name.equals(candidate, ignoreCase = true) }) return candidate
            n++
        }
    }
}
