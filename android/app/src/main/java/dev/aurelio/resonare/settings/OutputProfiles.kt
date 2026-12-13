package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqSettings

/** Tipo de saída de áudio, como o usuário entende. */
enum class OutputKind(val label: String) {
    SPEAKER("Alto-falante"),
    WIRED("Fone com fio"),
    USB("USB"),
    BLUETOOTH("Bluetooth"),
    HDMI("HDMI"),
    OTHER("Outra saída"),
}

/** Uma saída de áudio. [key] é estável: o mesmo fone Bluetooth tem sempre a mesma chave. */
data class OutputDevice(val key: String, val name: String, val kind: OutputKind)

/**
 * Ajustes lembrados para uma saída: um som para cada perfil por conteúdo
 * ([ContentProfiles]). A correção do fone é a mesma em todos.
 */
data class OutputProfile(val device: OutputDevice, val sounds: Map<ContentMode, EqSettings>) {
    fun sound(mode: ContentMode): EqSettings? = sounds[mode]

    /** Algum som da saída (para copiar a correção e o que é da saída). */
    val anySound: EqSettings get() = sounds[ContentMode.CUSTOM] ?: sounds.values.first()
}

/**
 * Perfis automáticos por saída: cada saída (alto-falante, fone com fio, cada
 * aparelho Bluetooth) lembra os próprios ajustes, um para cada perfil por
 * conteúdo. O que o usuário mexe vai para (saída atual, perfil atual); ao
 * trocar de saída, entra o som da nova saída no mesmo perfil. Uma saída nova
 * começa com o som que estava tocando.
 *
 * Funções puras; quem guarda o mapa é o ResonareState.
 */
object OutputProfiles {

    /** Guarda [settings] no perfil [mode] de [device]. */
    fun store(
        profiles: Map<String, OutputProfile>,
        device: OutputDevice,
        mode: ContentMode,
        settings: EqSettings,
    ): Map<String, OutputProfile> {
        val old = profiles[device.key]
        val book = ContentProfiles.store(old?.sounds.orEmpty(), mode, settings)
        if (old != null && old.sounds === book && old.device == device) return profiles
        return profiles + (device.key to OutputProfile(device, book))
    }

    data class Switch(val profiles: Map<String, OutputProfile>, val apply: EqSettings?)

    /**
     * Troca de [from] (pode ser null: app acabou de abrir) para [to], no
     * perfil por conteúdo [mode]. Guarda [current] em [from] e devolve o som
     * de [to] para aplicar (null: nada muda). Saída nova fica com [current];
     * saída conhecida que ainda não usou [mode] começa com o ajuste pronto
     * (com a correção dela). A chave geral de [current] é mantida.
     */
    fun switch(
        profiles: Map<String, OutputProfile>,
        from: OutputDevice?,
        to: OutputDevice,
        mode: ContentMode,
        current: EqSettings,
    ): Switch {
        var map = if (from != null && from.key != to.key) store(profiles, from, mode, current) else profiles
        val saved = map[to.key]
        if (saved == null) return Switch(store(map, to, mode, current), apply = null)
        // Atualiza o nome (ex.: o fone foi renomeado no Bluetooth).
        if (saved.device != to) map = map + (to.key to saved.copy(device = to))
        val base = saved.anySound.copy(enabled = current.enabled)
        val apply = (saved.sound(mode) ?: ContentProfiles.template(mode, base)).copy(enabled = current.enabled)
        map = store(map, to, mode, apply)
        return Switch(map, apply = if (Presets.sameSound(apply, current)) null else apply)
    }

    /** Troca o perfil por conteúdo na saída [device]. */
    fun switchMode(
        profiles: Map<String, OutputProfile>,
        device: OutputDevice,
        from: ContentMode,
        to: ContentMode,
        current: EqSettings,
    ): Switch {
        val r = ContentProfiles.switchMode(profiles[device.key]?.sounds.orEmpty(), from, to, current)
        return Switch(profiles + (device.key to OutputProfile(device, r.book)), r.apply)
    }

    fun forget(profiles: Map<String, OutputProfile>, key: String) = profiles - key

    /** Ordem da tela: alto-falante, fio, USB, Bluetooth..., e por nome. */
    fun sorted(profiles: Map<String, OutputProfile>): List<OutputProfile> =
        profiles.values.sortedWith(compareBy({ it.device.kind.ordinal }, { it.device.name.lowercase() }))
}
