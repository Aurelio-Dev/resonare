#pragma once

// Reverberação algorítmica: uma sala ajustável, sem precisar de arquivo .irs
// (para isso existe o convolver).
//
// Rede de Schroeder/Moorer no arranjo clássico do Freeverb (domínio público,
// de Jezar at Dreampoint): 8 filtros pente com amortecimento (passa-baixa no
// laço de realimentação, o "abafamento": os agudos morrem antes, como numa
// sala de verdade) em paralelo e 4 passa-tudos em série, por canal. O canal
// direito usa atrasos um pouco maiores (23 amostras), o que descorrelaciona
// os lados e dá a sensação de espaço. Os atrasos são escalados pela taxa de
// amostragem.
//
// Extras: pré-atraso (até 100 ms, separa a voz da cauda), largura (mistura
// dos dois lados da cauda), som original, e cortes de grave e de agudo só na
// reverb (grave embolado na cauda é o que mais "suja" o som).
//
// A memória das linhas de atraso é reservada em prepare(). Tudo com rampa por
// amostra (os cortes andam por coeficientes).

#include <array>
#include <cstddef>
#include <vector>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct ReverbParams {
    bool enabled = false;
    double roomSize = 0.55;    // 0 a 1 ("Tamanho da sala")
    double amount = 0.18;      // 0 a 1 ("Quantidade" de reverb)
    double damping = 0.4;      // 0 a 1 ("Abafamento")
    double width = 1.0;        // 0 a 1
    double preDelayMs = 12.0;  // 0 a 100
    double dry = 1.0;          // 0 a 1 ("Som original")
    double lowCutHz = 80.0;    // 20 a 500 (corte de grave da reverb)
    double highCutHz = 12000.0;  // 2000 a 20000 (corte de agudo da reverb)
};

class Reverb {
public:
    static constexpr std::size_t kCombs = 8;
    static constexpr std::size_t kAllpasses = 4;
    static constexpr double kMaxPreDelayMs = 100.0;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const ReverbParams& params, std::size_t rampSamples);
    void reset();
    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }

    // Realimentação dos pentes para um tamanho de sala (0 a 1).
    static double feedbackFor(double roomSize);
    // Tempo de reverberação (queda de 60 dB) aproximado, em segundos, para os
    // médios (sem o abafamento). Para o gráfico da janela.
    static double decaySeconds(double roomSize);

private:
    struct Comb {
        std::vector<float> buf;
        std::size_t pos = 0;
        float store = 0.0f;
    };
    struct Allpass {
        std::vector<float> buf;
        std::size_t pos = 0;
    };
    struct Side {
        std::array<Comb, kCombs> combs;
        std::array<Allpass, kAllpasses> allpasses;
        BiquadState low, high;
    };

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;
    Ramp feedback_, damp_, wet1_, wet2_, dry_;
    std::array<Side, 2> sides_{};
    std::vector<float> pre_;
    std::size_t prePos_ = 0, preDelay_ = 0;
    BiquadCoeffRamp lowCut_, highCut_;
    std::size_t cutLeft_ = 0;
    double lowCutHz_ = 0.0, highCutHz_ = 0.0;
};

}  // namespace resonare
