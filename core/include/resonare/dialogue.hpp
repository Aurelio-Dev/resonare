#pragma once

// Realce de diálogo: deixa a fala mais clara em filmes, séries e vídeos.
//
// Em filmes e séries a voz fica no centro (igual nos dois canais), e música,
// efeitos e ambiência ficam espalhados. Então o som é separado em meio
// (M = (E + D) / 2) e lados (S = (E - D) / 2), e:
//
//  - o meio ganha um realce de presença (passa-faixa em volta de 2,5 kHz, a
//    região que faz consoantes e palavras ficarem inteligíveis), somado em
//    paralelo: y = M + k * faixa(M), até +9 dB no centro da faixa;
//  - os lados podem descer até ~-8 dB ("abaixar o fundo"): a trilha e a
//    ambiência recuam e a voz fica à frente.
//
// Detecção de voz (modo adaptativo, padrão): compara a energia da faixa da
// fala (250 Hz a 4 kHz) no meio com a energia total. Quando há fala no centro
// a razão fica alta e o realce entra (ataque ~30 ms, soltura ~400 ms); em
// música com grave forte, som largo ou silêncio ele recua sozinho, para não
// mexer no que não é diálogo. Com o adaptativo desligado, age sempre.
//
// Com outro número de canais que não 2, cada canal é tratado como "meio" (só
// o realce; abaixar o fundo não faz nada). Sem alocação; liga/desliga e
// quantidades com rampa por amostra.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct DialogueParams {
    bool enabled = false;
    double amount = 0.5;      // 0 a 1: realce da voz (0 a +9 dB)
    double background = 0.3;  // 0 a 1: abaixa os lados (0 a ~-8 dB) quando há voz
    bool adaptive = true;     // só age quando detecta fala no centro
};

class DialogueEnhancer {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kMaxBoostDb = 9.0;
    static constexpr double kMaxDuck = 0.6;  // lados x (1 - 0,6) = -8 dB
    static constexpr double kPresenceHz = 2500.0;
    static constexpr double kPresenceQ = 0.8;

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const DialogueParams& params, std::size_t rampSamples);
    void reset();

    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Quanto o realce está agindo agora: 0 (nada) a 1 (voz detectada com
    // certeza, ou adaptativo desligado). Já com o liga/desliga.
    double activity() const { return conf_ * mix_.current; }

    // Passa-faixa (ganho 1 no centro) usado no realce. Público para os testes.
    static BiquadCoeffs bandPass(double frequencyHz, double q, double sampleRate);

private:
    void detect(double m, double s);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;
    Ramp amount_, background_;
    bool adaptive_ = true;
    BiquadCoeffs presence_, speechHp_, speechLp_;
    std::array<BiquadState, kMaxChannels> presenceState_{};
    BiquadState speechHpState_, speechLpState_;
    double eSpeech_ = 0.0, eAll_ = 0.0;  // energias médias (~50 ms)
    double energyCoef_ = 0.0, attackCoef_ = 0.0, releaseCoef_ = 0.0;
    double conf_ = 0.0;  // 0 a 1, suavizado
    double boostFor_ = -1.0, boost_ = 0.0;  // cache de 10^(dB/20) - 1
};

}  // namespace resonare
