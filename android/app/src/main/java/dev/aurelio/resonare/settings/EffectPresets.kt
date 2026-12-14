package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import org.json.JSONObject
import java.util.UUID

/**
 * Efeitos que podem ter prontos do usuário ("Meus prontos" na janela do efeito).
 * [key] é o nome da parte do efeito no JSON dos ajustes (SettingsJson); [nameBase]
 * é o começo do nome sugerido ("Meu compressor 1").
 */
enum class EffectKind(val key: String, val nameBase: String) {
    BASS("bass", "Meu grave"),
    PSYCHO_BASS("psychoBass", "Meu grave virtual"),
    CLARITY("clarity", "Meu clarity"),
    DIALOGUE("dialogue", "Meu diálogo"),
    GAME("gameMode", "Meu modo jogo"),
    DYNAMIC_EQ("dynamicEq", "Meu EQ dinâmico"),
    COMPRESSOR("compressor", "Meu compressor"),
    LEVELER("leveler", "Meu volume uniforme"),
    LIMITER("limiter", "Meu limitador"),
    CONVOLVER("convolver", "Meu convolver"),
    SURROUND("surround", "Meu surround"),
    CROSSFEED("crossfeed", "Meu crossfeed"),
    STEREO_IMAGE("stereoImage", "Minha imagem estéreo"),
    SPATIAL_EQ("spatialEq", "Meu EQ espacial"),
    SPEAKER("speaker", "Meu alto-falante"),
    TUBE("tube", "Minha válvula"),
    TAPE("tape", "Minha fita"),
    SPECTRUM_EXTENSION("spectrumExtension", "Minha extensão"),
    FET_COMPRESSOR("fetCompressor", "Meu FET"),
    REVERB("reverb", "Minha reverb"),
    ;

    /** Os ajustes deste efeito em [s], sem a chave liga/desliga (sempre "ligado"). */
    fun part(s: EqSettings): Any = when (this) {
        BASS -> s.bass.copy(enabled = true)
        PSYCHO_BASS -> s.psychoBass.copy(enabled = true)
        CLARITY -> s.clarity.copy(enabled = true)
        DIALOGUE -> s.dialogue.copy(enabled = true)
        GAME -> s.gameMode.copy(enabled = true)
        DYNAMIC_EQ -> s.dynamicEq.copy(enabled = true)
        COMPRESSOR -> s.compressor.copy(enabled = true)
        LEVELER -> s.leveler.copy(enabled = true)
        LIMITER -> s.limiter.copy(enabled = true)
        CONVOLVER -> s.convolver.copy(enabled = true)
        SURROUND -> s.surround.copy(enabled = true)
        CROSSFEED -> s.crossfeed.copy(enabled = true)
        STEREO_IMAGE -> s.stereoImage.copy(enabled = true)
        SPATIAL_EQ -> s.spatialEq.copy(enabled = true)
        SPEAKER -> s.speaker.copy(enabled = true)
        TUBE -> s.tube.copy(enabled = true)
        TAPE -> s.tape.copy(enabled = true)
        SPECTRUM_EXTENSION -> s.spectrumExtension.copy(enabled = true)
        FET_COMPRESSOR -> s.fetCompressor.copy(enabled = true)
        REVERB -> s.reverb.copy(enabled = true)
    }

    /**
     * [target] com os ajustes deste efeito trazidos de [from]. A chave liga/desliga
     * do efeito fica a de [target]; o resto do som de [target] não muda.
     */
    fun copyPart(target: EqSettings, from: EqSettings): EqSettings = when (this) {
        BASS -> target.copy(bass = from.bass.copy(enabled = target.bass.enabled))
        PSYCHO_BASS -> target.copy(psychoBass = from.psychoBass.copy(enabled = target.psychoBass.enabled))
        CLARITY -> target.copy(clarity = from.clarity.copy(enabled = target.clarity.enabled))
        DIALOGUE -> target.copy(dialogue = from.dialogue.copy(enabled = target.dialogue.enabled))
        GAME -> target.copy(gameMode = from.gameMode.copy(enabled = target.gameMode.enabled))
        DYNAMIC_EQ -> target.copy(dynamicEq = from.dynamicEq.copy(enabled = target.dynamicEq.enabled))
        COMPRESSOR -> target.copy(compressor = from.compressor.copy(enabled = target.compressor.enabled))
        LEVELER -> target.copy(leveler = from.leveler.copy(enabled = target.leveler.enabled))
        LIMITER -> target.copy(limiter = from.limiter.copy(enabled = target.limiter.enabled))
        CONVOLVER -> target.copy(convolver = from.convolver.copy(enabled = target.convolver.enabled))
        SURROUND -> target.copy(surround = from.surround.copy(enabled = target.surround.enabled))
        CROSSFEED -> target.copy(crossfeed = from.crossfeed.copy(enabled = target.crossfeed.enabled))
        STEREO_IMAGE -> target.copy(stereoImage = from.stereoImage.copy(enabled = target.stereoImage.enabled))
        SPATIAL_EQ -> target.copy(spatialEq = from.spatialEq.copy(enabled = target.spatialEq.enabled))
        SPEAKER -> target.copy(speaker = from.speaker.copy(enabled = target.speaker.enabled))
        TUBE -> target.copy(tube = from.tube.copy(enabled = target.tube.enabled))
        TAPE -> target.copy(tape = from.tape.copy(enabled = target.tape.enabled))
        SPECTRUM_EXTENSION -> target.copy(spectrumExtension = from.spectrumExtension.copy(enabled = target.spectrumExtension.enabled))
        FET_COMPRESSOR -> target.copy(fetCompressor = from.fetCompressor.copy(enabled = target.fetCompressor.enabled))
        REVERB -> target.copy(reverb = from.reverb.copy(enabled = target.reverb.enabled))
    }

    companion object {
        fun byKey(key: String?): EffectKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Pronto salvo pelo usuário para um efeito só. [sound] são ajustes padrão com a
 * parte do efeito [kind] trocada pela que foi salva; só essa parte conta.
 */
data class EffectPreset(val id: String, val kind: EffectKind, val name: String, val sound: EqSettings)

/**
 * Regras dos prontos por efeito. Funções puras: quem guarda a lista é o ResonareState.
 * Nomes são únicos dentro de cada efeito (sem diferenciar maiúsculas); o mesmo nome
 * pode existir em efeitos diferentes.
 */
object EffectPresets {

    fun of(list: List<EffectPreset>, kind: EffectKind) = list.filter { it.kind == kind }

    fun checkName(list: List<EffectPreset>, kind: EffectKind, name: String, ignoreId: String? = null): Presets.NameCheck {
        val clean = Presets.cleanName(name)
        if (clean.isEmpty()) return Presets.NameCheck.Blank
        if (clean.length > Presets.MAX_NAME_LENGTH) return Presets.NameCheck.TooLong
        val other = list.firstOrNull { it.kind == kind && it.id != ignoreId && it.name.equals(clean, ignoreCase = true) }
        return if (other != null) Presets.NameCheck.Taken(other.id, other.name) else Presets.NameCheck.Ok
    }

    /** O que um pronto guarda do som [current]: só a parte do efeito. */
    fun capture(kind: EffectKind, current: EqSettings): EqSettings = kind.copyPart(EqSettings(), current)

    /**
     * Salva os ajustes de [kind] em [current] com o nome [name]. Nome de um pronto
     * que já existe nesse efeito: substitui no mesmo lugar. Senão entra no fim.
     * Nome inválido: lista igual.
     */
    fun save(
        list: List<EffectPreset>,
        kind: EffectKind,
        name: String,
        current: EqSettings,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): List<EffectPreset> {
        val clean = Presets.cleanName(name)
        val sound = capture(kind, current)
        return when (val check = checkName(list, kind, clean)) {
            Presets.NameCheck.Ok -> list + EffectPreset(newId(), kind, clean, sound)
            is Presets.NameCheck.Taken -> list.map { if (it.id == check.id) it.copy(name = clean, sound = sound) else it }
            else -> list
        }
    }

    /** Troca o que o pronto guarda pelos ajustes atuais do efeito dele. */
    fun overwrite(list: List<EffectPreset>, id: String, current: EqSettings): List<EffectPreset> =
        list.map { if (it.id == id) it.copy(sound = capture(it.kind, current)) else it }

    /** Renomeia; nome vazio, longo demais ou de outro pronto do mesmo efeito: lista igual. */
    fun rename(list: List<EffectPreset>, id: String, name: String): List<EffectPreset> {
        val p = list.firstOrNull { it.id == id } ?: return list
        if (checkName(list, p.kind, name, ignoreId = id) != Presets.NameCheck.Ok) return list
        return list.map { if (it.id == id) it.copy(name = Presets.cleanName(name)) else it }
    }

    fun delete(list: List<EffectPreset>, id: String): List<EffectPreset> = list.filterNot { it.id == id }

    /** Põe de volta um pronto apagado, no lugar em que estava ([index] na lista inteira). */
    fun restore(list: List<EffectPreset>, preset: EffectPreset, index: Int): List<EffectPreset> {
        if (list.any { it.id == preset.id }) return list
        // Se, nesse meio-tempo, outro pronto do efeito pegou o nome, o devolvido ganha um sufixo.
        val name = if (checkName(list, preset.kind, preset.name) == Presets.NameCheck.Ok) preset.name
        else suggestName(list, preset.kind, preset.name)
        return list.toMutableList().apply { add(index.coerceIn(0, size), preset.copy(name = name)) }
    }

    /** Aplica: muda só o efeito do pronto; a chave do efeito e o resto do som ficam. */
    fun apply(preset: EffectPreset, current: EqSettings): EqSettings = preset.kind.copyPart(current, preset.sound)

    /** O pronto do efeito [kind] que bate com o som atual (para marcar na tela), ou null. */
    fun active(list: List<EffectPreset>, kind: EffectKind, current: EqSettings): EffectPreset? {
        val now = kind.part(current)
        return list.firstOrNull { it.kind == kind && kind.part(it.sound) == now }
    }

    /** Busca pelo nome, sem diferenciar maiúsculas nem acentos. */
    fun search(list: List<EffectPreset>, query: String): List<EffectPreset> = list.filter { matches(it.name, query) }

    /** [name] tem [query] (sem diferenciar maiúsculas nem acentos)? Busca vazia: sim. */
    fun matches(name: String, query: String): Boolean {
        val q = fold(query.trim())
        return q.isEmpty() || fold(name).contains(q)
    }

    private fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    /** Nome sugerido livre: "Meu compressor 1", "Meu compressor 2"... */
    fun suggestName(list: List<EffectPreset>, kind: EffectKind, base: String = kind.nameBase): String {
        var n = 1
        while (list.any { it.kind == kind && it.name.equals("$base $n", ignoreCase = true) }) n++
        return "$base $n"
    }

    // ---------------------------------------------------------------- arquivo

    /** Só a parte do efeito vai para o arquivo (sem a chave liga/desliga). */
    fun toJson(p: EffectPreset): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("effect", p.kind.key)
        put("name", p.name)
        val part = SettingsJson.toJson(p.sound).optJSONObject(p.kind.key) ?: JSONObject()
        part.remove("enabled")
        put("settings", part)
    }

    /** Lê um pronto; efeito desconhecido (de uma versão mais nova), id ou nome vazio: null. */
    fun fromJson(o: JSONObject?): EffectPreset? {
        if (o == null) return null
        val kind = EffectKind.byKey(o.optString("effect")) ?: return null
        val id = o.optString("id")
        val name = Presets.cleanName(o.optString("name"))
        if (id.isEmpty() || name.isEmpty()) return null
        val part = o.optJSONObject("settings") ?: JSONObject()
        // Passa pela mesma leitura dos ajustes completos: valores fora da faixa são corrigidos.
        val parsed = SettingsJson.fromJson(JSONObject().put(kind.key, part))
        return EffectPreset(id, kind, name.take(Presets.MAX_NAME_LENGTH), capture(kind, parsed))
    }
}
