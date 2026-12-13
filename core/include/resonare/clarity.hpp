#pragma once

// Clarity: realce de agudos e presença (no espírito do ViPER Clarity).
//
// Soma ao sinal uma parte dos agudos, como o reforço de graves faz com os
// graves: y = x + k * realce(x). Três modos, com os nomes do Viper entre
// parênteses (o importador de presets usa a mesma ordem):
//
//  - Natural (Natural): passa-alta de 2ª ordem na frequência escolhida.
//    Soa como uma prateleira de agudos suave, sem mexer em graves e médios.
//  - Brilho (OZone+): o Natural mais um "excitador": um retificador sobre os
//    agudos gera harmônicos pares (2x, 4x a frequência), filtrados de novo
//    acima da frequência. Dá ar e brilho até em gravação abafada, que não tem
//    agudo para reforçar.
//  - Presença (XHiFi): passa-faixa (uma oitava e meia em volta da
//    frequência): realça a região da voz e do ataque dos instrumentos sem
//    deixar o chiado mais alto.
//
// Ganho e liga/desliga com rampa por amostra; troca de modo com crossfade
// (a rampa do ganho do modo velho desce enquanto a do novo sobe). A
// frequência anda em escala log e os coeficientes são recalculados a cada
// bloco de controle. Sem alocação.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

enum class ClarityMode { Natural = 0, Bright = 1, Presence = 2 };

struct ClarityParams {
    bool enabled = false;
    ClarityMode mode = ClarityMode::Natural;
    double gainDb = 4.0;          // 0 a 15 dB
    double frequencyHz = 4000.0;  // 1500 a 10000 Hz
};

class Clarity {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr std::size_t kModes = 3;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const ClarityParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const;

private:
    // Filtros: agudos (Natural/Brilho), passa-alta dos harmônicos (tira o DC e
    // a fundamental do retificador) e o passa-faixa da Presença.
    enum Filter { kHigh, kHarmonics, kBandHp, kBandLp, kFilters };
    std::array<BiquadCoeffs, kFilters> design(double log2Freq) const;

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    std::array<SCurve, kModes> amount_{};  // k (linear) de cada modo
    Ramp logFreq_;
    std::array<BiquadCoeffRamp, kFilters> c_{};
    std::array<std::array<BiquadState, kFilters>, kMaxChannels> state_{};
};

}  // namespace resonare
