package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tudo o que o usuário ajusta, junto: o som atual, a chave geral, modo sessão,
 * silenciar original, presets, prontos dos efeitos e perfis por saída, além da aparência (tema e Início). Fica no armazenamento
 * interno do app, que sobrevive a fechar o app e a instalar um APK por cima.
 */
data class SavedState(
    val master: Boolean = true,
    val current: EqSettings = EqSettings(),
    val sessionMode: Boolean = true,
    val muteOriginal: Boolean = true,
    val profilesEnabled: Boolean = true,
    val presets: List<UserPreset> = emptyList(),
    val effectPresets: List<EffectPreset> = emptyList(),
    val outputs: Map<String, OutputProfile> = emptyMap(),
    val contentMode: ContentMode = ContentMode.DEFAULT,
    val contentSounds: Map<ContentMode, EqSettings> = emptyMap(),
    val contentAuto: Boolean = false,
    val appRules: Map<String, ContentMode?> = emptyMap(),
    val analyzer: AnalyzerPrefs = AnalyzerPrefs(),
    /** Tema da interface ("padrao" ou "retro"). Só aparência. */
    val theme: String = "padrao",
    /** Ordem, tamanhos e o que os cartões do Início mostram. Só aparência. */
    val home: HomeLayout = HomeLayout(),
    /** Quais apps o modo captura processa. */
    val captureApps: CaptureApps = CaptureApps(),
    /** Avisar quando dois efeitos ligados brigam (verificador de combinações). */
    val comboWarnings: Boolean = true,
    /** Avisos ignorados ou resolvidos: id da regra → assinatura (ver Combinations.visible). */
    val ignoredCombos: Map<String, String> = emptyMap(),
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
        put("effectPresets", JSONArray().apply { effectPresets.forEach { put(EffectPresets.toJson(it)) } })
        put("outputs", JSONArray().apply {
            outputs.values.forEach { o ->
                put(JSONObject().apply {
                    put("key", o.device.key)
                    put("name", o.device.name)
                    put("kind", o.device.kind.name)
                    put("sounds", soundsToJson(o.sounds))
                })
            }
        })
        put("contentMode", contentMode.id)
        put("contentSounds", soundsToJson(contentSounds))
        put("contentAuto", contentAuto)
        put("theme", theme)
        put("appRules", JSONObject().apply {
            appRules.forEach { (pkg, mode) -> put(pkg, mode?.id ?: KEEP) }
        })
        put("analyzer", analyzer.toJson())
        put("home", home.toJson())
        put("captureApps", captureApps.toJson())
        put("comboWarnings", comboWarnings)
        put("ignoredCombos", JSONObject().apply { ignoredCombos.forEach { (k, v) -> put(k, v) } })
    }

    companion object {
        const val FORMAT = "resonare-settings"

        /** Valor da regra "não trocar" no arquivo. */
        private const val KEEP = "manter"

        private fun soundsToJson(sounds: Map<ContentMode, EqSettings>) = JSONObject().apply {
            sounds.forEach { (mode, s) -> put(mode.id, SettingsJson.toJson(s)) }
        }

        private fun soundsFromJson(o: JSONObject?): Map<ContentMode, EqSettings> = buildMap {
            if (o == null) return@buildMap
            for (k in o.keys()) {
                val mode = ContentMode.byId(k) ?: continue
                put(mode, SettingsJson.fromJson(o.optJSONObject(k)))
            }
        }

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
            val effectPresets = buildList<EffectPreset> {
                val arr = o.optJSONArray("effectPresets") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val p = EffectPresets.fromJson(arr.optJSONObject(i)) ?: continue
                    // Id repetido ou nome repetido no mesmo efeito (arquivo mexido à mão): fica o primeiro.
                    if (any { it.id == p.id || (it.kind == p.kind && it.name.equals(p.name, ignoreCase = true)) }) continue
                    add(p)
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
                    // Até o app 0.10 cada saída tinha um som só: vira o Personalizado.
                    val sounds = soundsFromJson(p.optJSONObject("sounds")).ifEmpty {
                        mapOf(ContentMode.CUSTOM to SettingsJson.fromJson(p.optJSONObject("settings")))
                    }
                    put(key, OutputProfile(device, sounds))
                }
            }
            return SavedState(
                master = master,
                current = SettingsJson.fromJson(o.optJSONObject("current"), enabled = master),
                sessionMode = o.optBoolean("sessionMode", d.sessionMode),
                muteOriginal = o.optBoolean("muteOriginal", d.muteOriginal),
                profilesEnabled = o.optBoolean("profilesEnabled", d.profilesEnabled),
                presets = presets,
                effectPresets = effectPresets,
                outputs = outputs,
                contentMode = ContentMode.byId(o.optString("contentMode")) ?: d.contentMode,
                contentSounds = soundsFromJson(o.optJSONObject("contentSounds")),
                contentAuto = o.optBoolean("contentAuto", d.contentAuto),
                appRules = buildMap {
                    val r = o.optJSONObject("appRules") ?: return@buildMap
                    for (pkg in r.keys()) {
                        val v = r.optString(pkg)
                        if (v == KEEP) put(pkg, null) else ContentMode.byId(v)?.let { put(pkg, it) }
                    }
                },
                analyzer = AnalyzerPrefs.fromJson(o.optJSONObject("analyzer")),
                theme = o.optString("theme", d.theme),
                home = HomeLayout.fromJson(o.optJSONObject("home")),
                captureApps = CaptureApps.fromJson(o.optJSONObject("captureApps")),
                comboWarnings = o.optBoolean("comboWarnings", d.comboWarnings),
                ignoredCombos = buildMap {
                    val m = o.optJSONObject("ignoredCombos") ?: return@buildMap
                    for (k in m.keys()) m.optString(k).takeIf { it.isNotEmpty() }?.let { put(k, it) }
                },
            )
        }
    }
}
