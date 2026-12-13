#pragma once

// Otimização para o alto-falante do celular.
//
// O alto-falante de um celular quase não toca abaixo de 150 a 250 Hz. Os
// graves que ele não reproduz só gastam potência, fazem o cone bater no
// limite e deixam o som distorcido e mais baixo. Três partes:
//
//  1. Corte de graves: passa-alta Butterworth de 4ª ordem (24 dB/oitava) na
//     frequência do alto-falante. Tira o que ele não toca.
//  2. Grave virtual (psicoacústico, leve): os graves cortados (de f/3 até f)
//     passam por um retificador, que gera harmônicos (2x, 4x). Filtrados
//     acima de f, eles entram no lugar do grave: o ouvido "completa" a nota
//     fundamental que o alto-falante não toca.
//  3. Proteção: um cruzamento Linkwitz-Riley (4ª ordem) em 2,5x o corte
//     separa os graves que sobraram (onde o cone mais se mexe). Um detector
//     abaixa só essa faixa quando ela passaria de -9 dBFS. Música baixa passa
//     intacta; um grave forte não distorce.
//
// Liga/desliga com rampa (mistura entre o som original e o otimizado);
// frequência em escala log, coeficientes por bloco de controle. Sem alocação.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct SpeakerParams {
    bool enabled = false;
    double cutoffHz = 150.0;  // 80 a 300 Hz
    double virtualBass = 0.5; // 0 a 1 (quanto do grave virtual entra)
    bool protect = true;
};

class SpeakerOptimizer {
public:
    static constexpr std::size_t kMaxChannels = 8;
    // Nível (linear) acima do qual a proteção abaixa os graves que sobraram.
    static constexpr double kProtectCeiling = 0.35;  // ~ -9 dBFS

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const SpeakerParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Redução atual da proteção, em dB (<= 0). Só o thread de áudio.
    double protectionDb() const;

private:
    enum Filter {
        kHp1, kHp2,              // corte (4ª ordem)
        kBassHp, kBassLp,        // faixa que vira grave virtual (f/3 a f)
        kHarmHp1, kHarmHp2,      // harmônicos só acima de f...
        kHarmLp,                 // ...e não muito acima (até 4f)
        kProtLp1, kProtLp2,      // cruzamento da proteção (LR4 em 2,5f): graves
        kProtHp1, kProtHp2,      // e o resto
        kFilters
    };
    std::array<BiquadCoeffs, kFilters> design(double log2Freq) const;

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;      // 0 = som original, 1 = otimizado
    Ramp virtual_;    // quantidade do grave virtual
    Ramp protect_;    // 0 = sem proteção, 1 = com
    Ramp logFreq_;
    std::array<BiquadCoeffRamp, kFilters> c_{};
    std::array<std::array<BiquadState, kFilters>, kMaxChannels> state_{};
    double env_ = 0.0, allow_ = 1.0;
    double detect_ = 0.0, attack_ = 0.0, release_ = 0.0;
};

}  // namespace resonare
