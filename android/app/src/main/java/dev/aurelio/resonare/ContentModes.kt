package dev.aurelio.resonare

import android.util.Log
import dev.aurelio.resonare.settings.ContentDetection
import dev.aurelio.resonare.settings.ContentMode
import dev.aurelio.resonare.settings.ContentProfiles
import dev.aurelio.resonare.settings.OutputProfiles

/**
 * Troca de perfil por conteúdo. Guarda o som atual no perfil que está
 * saindo e carrega o do perfil novo, na saída atual (ou no livro geral, com
 * os perfis por saída desligados). Chamar no thread principal.
 */
object ContentModes {

    /** Estado da troca automática (estabilidade e escolha manual). */
    val switcher = ContentDetection.Switcher()

    /** [manual]: o usuário tocou no perfil (a troca automática respeita até mudar o app). */
    fun select(to: ContentMode, manual: Boolean) {
        if (manual) switcher.onManualPick()
        val from = ResonareState.contentMode.value
        if (from == to) return
        val current = ResonareState.eq.value
        val device = ResonareState.currentOutput.value
        val apply = if (ResonareState.profilesEnabled.value && device != null) {
            val r = OutputProfiles.switchMode(ResonareState.outputProfiles.value, device, from, to, current)
            ResonareState.outputProfiles.value = r.profiles
            r.apply
        } else {
            val r = ContentProfiles.switchMode(ResonareState.contentSounds.value, from, to, current)
            ResonareState.contentSounds.value = r.book
            r.apply
        }
        // Primeiro o perfil, depois o som: quem guarda o som já vê o perfil novo.
        ResonareState.contentMode.value = to
        apply?.let { ResonareState.eq.value = it }
        Log.i("Resonare", "Perfil ${to.label} (${if (manual) "manual" else "automático"})")
    }

    /** Volta o perfil atual ao ajuste pronto (a correção do fone e o volume ficam). */
    fun resetCurrent() {
        ResonareState.eq.value = ContentProfiles.reset(ResonareState.contentMode.value, ResonareState.eq.value)
    }
}
