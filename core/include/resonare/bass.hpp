#pragma once

// Reforço de graves.
//
// Soma ao sinal uma cópia dos graves (passa-baixa Butterworth de 2ª ordem na
// frequência escolhida): y = x + k * graves(x). Abaixo da frequência o ganho
// tende a (1 + k); acima, o sinal passa intacto. Soa como um shelf, mas sem
// mexer na fase dos médios e agudos.
//
// Modo dinâmico: um detector acompanha o nível dos graves e reduz k quando o
// grave reforçado passaria de -6 dBFS. Música baixa ganha o reforço inteiro;
// um grave que já vem forte não é empurrado até a distorção. Isso importa
// principalmente no alto-falante do celular.
//
// Tudo sem alocação. Ganho e liga/desliga mudam com rampa por amostra; a
// frequência anda em escala logarítmica com os coeficientes interpolados.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct BassParams {
    bool enabled = false;
    double gainDb = 6.0;        // 0 a 18 dB
    double frequencyHz = 80.0;  // 20 a 500 Hz
    bool dynamic = true;
};

class BassBoost {
public:
    static constexpr std::size_t kMaxChannels = 8;
    // Nível (linear) que o grave reforçado não deve passar no modo dinâmico.
    static constexpr double kDynamicCeiling = 0.5;  // -6 dBFS

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const BassParams& params, std::size_t rampSamples);
    void reset();

    // Chamar a cada bloco de controle: beginBlock(n), n x tick(), endBlock().
    void beginBlock(std::size_t samples);
    // Processa um quadro (um valor por canal) no lugar.
    void tick(double* frame);
    void endBlock();

    bool active() const { return amount_.current != 0.0 || amount_.moving(); }

private:
    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve amount_;  // k (linear): 0 = sem reforço
    Ramp dynamic_;   // 0 = estático, 1 = dinâmico
    Ramp logFreq_;   // log2 da frequência, avança por bloco de controle
    BiquadCoeffs coeffs_, coeffStep_, coeffEnd_;
    bool stepping_ = false;
    std::array<BiquadState, kMaxChannels> state_{};
    double env_ = 0.0, allow_ = 1.0;
    double detect_ = 0.0, attack_ = 0.0, release_ = 0.0;
};

}  // namespace resonare
