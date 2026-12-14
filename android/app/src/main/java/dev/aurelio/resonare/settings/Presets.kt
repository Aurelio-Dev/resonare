package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings
import java.util.UUID

/**
 * Preset salvo pelo usuário. [settings] não carrega a chave geral nem a
 * correção do fone (ver [Presets.forPreset]).
 */
data class UserPreset(val id: String, val name: String, val settings: EqSettings)

/** Regras da lista de presets do usuário. Funções puras: quem guarda a lista é o ResonareState. */
object Presets {

    const val MAX_NAME_LENGTH = 40

    sealed interface NameCheck {
        data object Ok : NameCheck
        data object Blank : NameCheck
        data object TooLong : NameCheck
        data class Taken(val id: String, val name: String) : NameCheck
    }

    fun cleanName(name: String) = name.trim().replace(Regex("\\s+"), " ")

    fun checkName(list: List<UserPreset>, name: String, ignoreId: String? = null): NameCheck {
        val clean = cleanName(name)
        if (clean.isEmpty()) return NameCheck.Blank
        if (clean.length > MAX_NAME_LENGTH) return NameCheck.TooLong
        val other = list.firstOrNull { it.id != ignoreId && it.name.equals(clean, ignoreCase = true) }
        return if (other != null) NameCheck.Taken(other.id, other.name) else NameCheck.Ok
    }

    /**
     * Salva [settings] com o nome [name]. Se já existe um preset com esse nome
     * (sem diferenciar maiúsculas), ele é substituído no mesmo lugar da lista;
     * senão o novo entra no fim. Nome inválido: lista igual.
     */
    fun save(
        list: List<UserPreset>,
        name: String,
        settings: EqSettings,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): List<UserPreset> {
        val clean = cleanName(name)
        return when (val check = checkName(list, clean)) {
            NameCheck.Ok -> list + UserPreset(newId(), clean, forPreset(settings))
            is NameCheck.Taken -> list.map {
                if (it.id == check.id) it.copy(name = clean, settings = forPreset(settings)) else it
            }
            else -> list
        }
    }

    /** Renomeia; nome vazio, longo demais ou de outro preset: lista igual. */
    fun rename(list: List<UserPreset>, id: String, name: String): List<UserPreset> {
        if (checkName(list, name, ignoreId = id) != NameCheck.Ok) return list
        return list.map { if (it.id == id) it.copy(name = cleanName(name)) else it }
    }

    fun delete(list: List<UserPreset>, id: String): List<UserPreset> = list.filterNot { it.id == id }

    /** Põe de volta um preset apagado ("Desfazer"), no lugar em que estava. */
    fun restore(list: List<UserPreset>, preset: UserPreset, index: Int): List<UserPreset> {
        if (list.any { it.id == preset.id }) return list
        // Se, nesse meio-tempo, outro preset pegou o nome, o devolvido ganha um número.
        val name = if (checkName(list, preset.name) == NameCheck.Ok) preset.name else suggestName(list, preset.name)
        return list.toMutableList().apply { add(index.coerceIn(0, size), preset.copy(name = name)) }
    }

    /** Troca o que o preset guarda pelo som atual (nome e lugar ficam). */
    fun overwrite(list: List<UserPreset>, id: String, current: EqSettings): List<UserPreset> =
        list.map { if (it.id == id) it.copy(settings = forPreset(current)) else it }

    /**
     * Ajustes para aplicar: os do preset, mantendo a chave geral e a correção
     * do fone que está tocando (preset é gosto; a correção é do fone).
     */
    fun apply(preset: UserPreset, current: EqSettings): EqSettings =
        preset.settings.copy(enabled = current.enabled).withDeviceParts(current)

    /** O preset que bate com o som atual (para marcar na tela), ou null. A correção do fone não conta. */
    fun active(list: List<UserPreset>, current: EqSettings): UserPreset? {
        val now = forPreset(current)
        return list.firstOrNull { forPreset(it.settings) == now }
    }

    /** Mesmo som, ignorando a chave geral. */
    fun sameSound(a: EqSettings, b: EqSettings) = normalize(a) == normalize(b)

    /** Preset e perfil guardam o som sem a chave geral: fica sempre "ligado". */
    fun normalize(s: EqSettings) = s.copy(enabled = true)

    /** O que um preset guarda: o som sem a chave geral e sem a correção do fone. */
    fun forPreset(s: EqSettings) = s.copy(enabled = true).withoutDeviceParts()

    /** Sugestão de nome livre: "Meu preset 1", "Meu preset 2"... */
    fun suggestName(list: List<UserPreset>, base: String = "Meu preset"): String {
        var n = 1
        while (list.any { it.name.equals("$base $n", ignoreCase = true) }) n++
        return "$base $n"
    }
}
