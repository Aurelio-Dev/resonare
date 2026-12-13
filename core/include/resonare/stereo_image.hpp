#pragma once

// Imagem estéreo: alarga ou estreita o palco, em três faixas.
//
// O estéreo vira meio (M = (E + D) / 2, o que está no centro: voz, bumbo,
// baixo) e lados (S = (E - D) / 2, o que está só de um lado ou difere entre
// os dois: ambiência, reverberação, guitarras abertas). A largura é o ganho
// dos lados: 0% = mono, 100% = original, 200% = lados com o dobro (+6 dB).
// O meio não muda, então a voz fica no mesmo lugar e com o mesmo volume.
//
// Os lados são divididos em graves, médios e agudos (cruzamentos
// Linkwitz-Riley de 4ª ordem, como no compressor), cada faixa com a sua
// largura. Uso típico: graves em 0% (grave no centro, mais firme e sem
// "fase" estranha) e médios/agudos acima de 100% (palco mais aberto). O meio
// passa pelos mesmos passa-tudos da divisão: com as três larguras em 100%, a
// saída é o som original só com a fase girada igual nos dois canais (não se
// ouve).
//
// Só para estéreo (2 canais); com outro número de canais não faz nada.
// Sem alocação. Liga/desliga e larguras com rampa por amostra; cruzamentos em
// escala log com coeficientes recalculados a cada bloco de controle.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct StereoImageParams {
    bool enabled = false;
    double lowWidth = 1.0;            // 0 a 2 (1 = original)
    double midWidth = 1.0;            // 0 a 2
    double highWidth = 1.0;           // 0 a 2
    double lowCrossoverHz = 200.0;    // graves | médios: 60 a 500 Hz
    double highCrossoverHz = 4000.0;  // médios | agudos: 1,5 a 10 kHz
};

class StereoImage {
public:
    static constexpr double kMaxWidth = 2.0;

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const StereoImageParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }

private:
    enum Filter {
        kLowLp1, kLowLp2,      // lados: graves (LR4 no 1º cruzamento)
        kLowHp1, kLowHp2,      // lados: o resto
        kMidLp1, kMidLp2,      // lados: médios (LR4 no 2º cruzamento)
        kHighHp1, kHighHp2,    // lados: agudos
        kLowAp,                // graves dos lados: passa-tudo do 2º cruzamento
        kMidAp1, kMidAp2,      // meio: passa-tudos dos dois cruzamentos
        kFilters
    };
    std::array<BiquadCoeffs, kFilters> design(double log2Low, double log2High) const;

    double sampleRate_ = 48000.0;
    bool stereo_ = true;
    SCurve mix_;  // 0 = som original, 1 = processado
    Ramp low_, mid_, high_;
    Ramp logLow_, logHigh_;
    std::array<BiquadCoeffRamp, kFilters> c_{};
    std::array<BiquadState, kFilters> state_{};
};

}  // namespace resonare
