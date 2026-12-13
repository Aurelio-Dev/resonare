#pragma once

// Grave psicoacústico ("grave virtual"): faz um fone pequeno ou o
// alto-falante do celular parecer ter mais grave do que consegue tocar.
//
// O ouvido escuta a nota de uma série de harmônicos (2f, 3f, 4f...) mesmo
// quando a fundamental f não está lá (a "fundamental ausente"). Então, em vez
// de reforçar um grave que o fone ou o alto-falante não reproduz (só distorce
// e gasta volume), criamos os harmônicos dele, numa região que ele toca bem.
//
// Como funciona:
//  1. Os graves abaixo do corte (passa-baixa Linkwitz-Riley de 4ª ordem; um
//     passa-alta tira o subsônico abaixo de 1/4 do corte) vão para o gerador.
//  2. Gerador de harmônicos com polinômios de Chebyshev: o grave é dividido
//     pelo seu envelope (amplitude ~1) e T_k(x) gera exatamente o k-ésimo
//     harmônico de um seno. Somamos do 2º até a ordem escolhida (pesos
//     1, 1/2, 1/3, 1/4, normalizados) e multiplicamos de volta pelo envelope:
//     o grave virtual sobe e desce junto com o grave original, sem ficar
//     "bombeando" nem distorcer em volume alto.
//  3. Os harmônicos passam por um passa-alta no corte (4ª ordem; tira o que
//     sobrou abaixo dele) e um passa-baixa acima da maior ordem.
//  4. Saída = agudos + nível original x graves + intensidade x harmônicos. Com
//     o nível original em 0%, o grave de verdade sai (para o alto-falante do
//     celular, que só distorceria com ele).
//
// Liga/desliga, intensidade e nível com rampa por amostra; corte em escala log
// com coeficientes por bloco de controle; troca de ordem com rampa nos pesos.
// Sem alocação.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct PsychoBassParams {
    bool enabled = false;
    double cutoffHz = 100.0;     // 40 a 250 Hz: abaixo disso, vira harmônico
    double intensity = 0.5;      // 0 a 1: volume do grave virtual
    int harmonics = 3;           // 2 a 5: até qual harmônico gerar
    double originalLevel = 1.0;  // 0 a 1: quanto do grave original fica
};

class PsychoBass {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr int kMinOrder = 2;
    static constexpr int kMaxOrder = 5;
    // Intensidade 100% = harmônicos com 1,5x a amplitude do grave original.
    static constexpr double kMaxGain = 1.5;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const PsychoBassParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }

private:
    enum Filter {
        kLp1, kLp2,          // graves (LR4 no corte)
        kHp1, kHp2,          // o resto
        kSub,                // tira o subsônico antes do gerador
        kHarmHp1, kHarmHp2,  // harmônicos só acima do corte...
        kHarmLp,             // ...e só até a maior ordem
        kFilters
    };
    std::array<BiquadCoeffs, kFilters> design(double log2Freq) const;

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;                 // 0 = som original, 1 = processado
    Ramp intensity_, original_;  // linear
    // Peso de cada harmônico (índice = ordem), andando com rampa.
    std::array<Ramp, kMaxOrder + 1> weight_{};
    Ramp logFreq_;
    double release_ = 0.0;  // soltura do envelope (depende do corte)
    std::array<BiquadCoeffRamp, kFilters> c_{};
    std::array<std::array<BiquadState, kFilters>, kMaxChannels> state_{};
    std::array<double, kMaxChannels> env_{};
};

}  // namespace resonare
