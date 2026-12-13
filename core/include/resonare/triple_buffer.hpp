#pragma once

// Buffer triplo sem lock (um produtor, um consumidor).
//
// Usado para passar parâmetros do thread de controle (interface) para o thread
// de áudio. Nenhum dos dois lados espera pelo outro nem aloca memória:
//  - o produtor escreve em writeBuffer() e chama publish();
//  - o consumidor chama consume() no início de cada bloco; se houver uma versão
//    nova, ela passa a ficar em readBuffer().
// Versões intermediárias podem ser puladas (o consumidor sempre vê a mais nova),
// o que é o comportamento desejado para parâmetros.

#include <array>
#include <atomic>
#include <cstdint>

namespace resonare {

template <typename T>
class TripleBuffer {
public:
    static_assert(std::atomic<std::uint32_t>::is_always_lock_free, "precisa de atômico sem lock");

    // --- Lado do produtor (um thread por vez) ---

    // Buffer livre para escrever. O conteúdo é antigo: escreva o valor inteiro.
    T& writeBuffer() { return buffers_[back_]; }

    // Torna o buffer escrito visível ao consumidor.
    void publish() {
        back_ = state_.exchange(back_ | kDirty, std::memory_order_acq_rel) & kIndexMask;
    }

    // --- Lado do consumidor (thread de áudio) ---

    // Pega a versão mais nova, se houver. Devolve true se readBuffer() mudou.
    bool consume() {
        if ((state_.load(std::memory_order_relaxed) & kDirty) == 0) return false;
        front_ = state_.exchange(front_, std::memory_order_acq_rel) & kIndexMask;
        return true;
    }

    const T& readBuffer() const { return buffers_[front_]; }

private:
    static constexpr std::uint32_t kIndexMask = 0x3;
    static constexpr std::uint32_t kDirty = 0x4;

    std::array<T, 3> buffers_{};
    // Índice do buffer do meio (+ bit "há versão nova").
    std::atomic<std::uint32_t> state_{1};
    std::uint32_t front_ = 0;  // só o consumidor mexe
    std::uint32_t back_ = 2;   // só o produtor mexe
};

}  // namespace resonare
