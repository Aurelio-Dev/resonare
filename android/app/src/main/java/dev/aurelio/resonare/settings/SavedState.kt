package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tudo o que o usuário ajusta, junto: o som atual, a chave geral, modo sessão,
 * silenciar original, presets e perfis por saída. Fica no armazenamento
 * interno do app, que sobrevive a fechar o app e a instalar um APK por cima.
 */
data class SavedState(
    val master: Boolean = true,
    val current: EqSettings = EqSettings(),
    val sessionMode: Boolean = true,
    val muteOriginal: Boolean = true,
    val profilesEnabled: Boolean = true,
    val presets: List<UserPreset> = emptyList(),
    val outputs: Map<String, OutputProfile> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("format", FORMAT)
        put("version", SettingsJson.FORMAT_VERSION)
        put("master", master)
        put("sessionMode", sessionMode)
        put("muteOriginal", muteOriginal)
        put("profilesEnabled", profilesEnabled)
        put("current", SettingsJson.toJson(current))
        put("presets", JSONArray().apply {
            presets.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("settings", SettingsJson.toJson(p.settings))
                })
            }
        })
        put("outputs", JSONArray().apply {
            outputs.values.forEach { o ->
                put(JSONObject().apply {
                    put("key", o.device.key)
                    put("name", o.device.name)
                    put("kind", o.device.kind.name)
                    put("settings", SettingsJson.toJson(o.settings))
                })
            }
        })
    }

    companion object {
        const val FORMAT = "resonare-settings"

        /** Lê o arquivo salvo; o que não der para ler fica no padrão. */
        fun fromJson(o: JSONObject): SavedState {
            val d = SavedState()
            val master = o.optBoolean("master", d.master)
            val presets = buildList<UserPreset> {
                val arr = o.optJSONArray("presets") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val id = p.optString("id")
                    val name = Presets.cleanName(p.optString("name"))
                    if (id.isEmpty() || name.isEmpty() || any { it.id == id }) continue
                    add(UserPreset(id, name, SettingsJson.fromJson(p.optJSONObject("settings"))))
                }
            }
            val outputs = buildMap<String, OutputProfile> {
                val arr = o.optJSONArray("outputs") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val key = p.optString("key")
                    if (key.isEmpty()) continue
                    val kind = runCatching { OutputKind.valueOf(p.optString("kind")) }.getOrDefault(OutputKind.OTHER)
                    val device = OutputDevice(key, p.optString("name").ifEmpty { kind.label }, kind)
                    put(key, OutputProfile(device, SettingsJson.fromJson(p.optJSONObject("settings"))))
                }
            }
            return SavedState(
                master = master,
                current = SettingsJson.fromJson(o.optJSONObject("current"), enabled = master),
                sessionMode = o.optBoolean("sessionMode", d.sessionMode),
                muteOriginal = o.optBoolean("muteOriginal", d.muteOriginal),
                profilesEnabled = o.optBoolean("profilesEnabled", d.profilesEnabled),
                presets = presets,
                outputs = outputs,
            )
        }
    }
}
