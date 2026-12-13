#pragma once

// Nivelador de volume (controle automático de ganho lento).
//
// Mede o volume percebido (média quadrática de ~400 ms com uma ponderação
// parecida com a K do padrão LUFS: corta abaixo de 100 Hz e realça +4 dB acima
// de 1,5 kHz) e leva o ganho devagar até o volume ficar perto do alvo. Música
// baixa sobe, música alta desce; a dinâmica dentro da música é preservada
// porque o ganho anda poucos dB por segundo.
//
// - Sobe no máximo maxGainDb e desce no máximo 12 dB.
// - Desce 4x mais rápido do que sobe (evita susto quando entra algo alto).
// - Silêncio e ruído de fundo (abaixo de alvo - 30 dB) congelam o ganho, para
//   não "puxar" o chiado nas pausas.
//
// Tudo sem alocação. O ganho anda amostra a amostra; liga/desliga é rampa.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct LevelerParams {
    bool enabled = false;
    double targetDb = -16.0;   // -30 a -6 dB (aprox. LUFS)
    double maxGainDb = 12.0;   // 0 a 18 dB
    double speedDbPerS = 3.0;  // 0,5 a 20 dB/s (subida; a descida é 4x)
};

class Leveler {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kMaxCutDb = 12.0;
    static constexpr double kGateBelowTargetDb = 30.0;
    static constexpr double kWindowMs = 400.0;

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const LevelerParams& params, std::size_t rampSamples);
    void reset();

    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Ganho aplicado agora, em dB (já com o liga/desliga).
    double gainDb() const { return gainDb_ * mix_.current; }

private:
    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    Ramp mix_;
    double targetDb_ = -16.0, maxGainDb_ = 12.0;
    double upStep_ = 0.0, downStep_ = 0.0;  // dB por amostra
    double avgCoef_ = 0.0;
    BiquadCoeffs hp_, shelf_;
    std::array<BiquadState, kMaxChannels> hpState_{}, shelfState_{};
    double meanSquare_ = 0.0;
    double gainDb_ = 0.0;
    double gainLin_ = 1.0;
    std::size_t warmup_ = 0;  // amostras até a média ficar confiável
};

}  // namespace resonare
