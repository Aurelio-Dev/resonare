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

/** Ajustes lembrados para uma saída. */
data class OutputProfile(val device: OutputDevice, val settings: EqSettings)

/**
 * Perfis automáticos por saída: cada saída (alto-falante, fone com fio, cada
 * aparelho Bluetooth) lembra os próprios ajustes. O que o usuário mexe vai para
 * o perfil da saída atual; ao trocar de saída, entram os ajustes da nova. Uma
 * saída nova começa com os ajustes que estavam tocando.
 *
 * Funções puras; quem guarda o mapa é o ResonareState.
 */
object OutputProfiles {

    /** Guarda [settings] no perfil de [device]. */
    fun store(
        profiles: Map<String, OutputProfile>,
        device: OutputDevice,
        settings: EqSettings,
    ): Map<String, OutputProfile> {
        val normalized = Presets.normalize(settings)
        val old = profiles[device.key]
        if (old != null && old.settings == normalized && old.device == device) return profiles
        return profiles + (device.key to OutputProfile(device, normalized))
    }

    data class Switch(val profiles: Map<String, OutputProfile>, val apply: EqSettings?)

    /**
     * Troca de [from] (pode ser null: app acabou de abrir) para [to].
     * Guarda [current] no perfil de [from] e devolve os ajustes de [to] para
     * aplicar (null: [to] é nova, fica com [current]). A chave geral de
     * [current] é mantida.
     */
    fun switch(
        profiles: Map<String, OutputProfile>,
        from: OutputDevice?,
        to: OutputDevice,
        current: EqSettings,
    ): Switch {
        var map = if (from != null && from.key != to.key) store(profiles, from, current) else profiles
        val saved = map[to.key]
        return if (saved == null) {
            Switch(store(map, to, current), apply = null)
        } else {
            // Atualiza o nome (ex.: o fone foi renomeado no Bluetooth).
            if (saved.device != to) map = map + (to.key to saved.copy(device = to))
            val apply = saved.settings.copy(enabled = current.enabled)
            Switch(map, apply = if (Presets.sameSound(apply, current)) null else apply)
        }
    }

    fun forget(profiles: Map<String, OutputProfile>, key: String) = profiles - key

    /** Ordem da tela: alto-falante, fio, USB, Bluetooth..., e por nome. */
    fun sorted(profiles: Map<String, OutputProfile>): List<OutputProfile> =
        profiles.values.sortedWith(compareBy({ it.device.kind.ordinal }, { it.device.name.lowercase() }))
}
