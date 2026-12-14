#pragma once

// Gravador de fita: a "cor" de passar o som por uma fita magnética.
//
// Cadeia (tudo com rampa por amostra, sem alocação):
//  1. Pré-ênfase (+6 dB nos agudos), saturação tanh quase simétrica em 2x
//     (com ADAA) e de-ênfase de volta: como na fita de verdade, os agudos
//     saturam antes e saem mais macios. A tanh também comprime de leve os
//     picos ("cola").
//  2. Inchaço do grave (head bump): sino de +1,2 a +2 dB numa frequência que
//     depende da velocidade, com um vale pequeno uma oitava acima.
//  3. Agudo macio: passa-baixa de 2ª ordem (11, 16 ou 20 kHz conforme a
//     velocidade; "agudo" muda até uma oitava para cada lado).
//  4. Mistura com o original; chiado (ruído rosado bem baixo, que só aparece
//     com música tocando) e oscilação (wow e flutter: atraso modulado; em 0
//     não há atraso nenhum).

#include <array>
#include <cstddef>
#include <cstdint>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"
#include "resonare/saturation_curve.hpp"

namespace resonare {

enum class TapeSpeed {
    Slow = 0,    // 19 cm/s: grave mais gordo, agudo mais macio
    Medium = 1,  // 38 cm/s
    Fast = 2,    // 76 cm/s: mais limpa e aberta
};

struct TapeParams {
    bool enabled = false;
    double drive = 0.4;  // 0 a 1 ("Saturação")
    TapeSpeed speed = TapeSpeed::Medium;
    double mix = 1.0;     // 0 a 1
    double bump = 1.0;    // 0 a 2: multiplica o inchaço do grave da velocidade
    double treble = 0.0;  // -1 a +1: corte dos agudos uma oitava abaixo/acima
    double wow = 0.0;     // 0 a 1: oscilação (wow e flutter)
    double hiss = 0.0;    // 0 a 1: chiado
    bool autoGain = true;
};

class TapeMachine {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kMaxDriveDb = 20.0;
    static constexpr std::size_t kDelaySize = 1024;  // potência de 2

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const TapeParams& params, std::size_t rampSamples);
    void reset();
    void tick(double* frame);

    bool active() const { return enable_.current != 0.0 || enable_.moving(); }
    double takeInputPeak() {
        const double p = peak_;
        peak_ = 0.0;
        return p;
    }

    struct Meter {
        double compressionDb = 0.0;  // <= 0: quanto os picos foram arredondados
        double harmonicsDb = -120.0; // soma da 2ª à 5ª, em relação à fundamental
    };
    // Para um seno de pico `amplitude` com estes ajustes. Conta pura (medidor).
    static Meter meter(const TapeParams& params, double amplitude);

    // Frequência e ganho do inchaço do grave e corte dos agudos de uma velocidade.
    static double bumpHz(TapeSpeed s);
    static double bumpDb(TapeSpeed s);
    static double trebleHz(TapeSpeed s);

private:
    static double driveGain(const TapeParams& p);
    void designFilters(const TapeParams& p, std::size_t n);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve enable_;
    Ramp gain_, out_, wet_, wow_, hiss_;
    sat::BiasedTanh curve_;
    sat::OversampleFilter aa_{};
    // pré-ênfase, de-ênfase, inchaço, vale, agudo (na taxa original)
    std::array<BiquadCoeffRamp, 5> f_{};
    std::size_t fLeft_ = 0;
    TapeParams last_{};
    bool designed_ = false;
    double phaseWow_ = 0.0, phaseFlutter_ = 0.0;
    double incWow_ = 0.0, incFlutter_ = 0.0;
    double envCoefUp_ = 0.0, envCoefDown_ = 0.0;
    double hissLp_ = 0.0, hissHp_ = 0.0;
    std::uint32_t rng_ = 22222u;

    struct ChannelState {
        sat::OversampleState up, down;
        std::array<BiquadState, 5> f{};
        double lastU = 0.0;
        double env = 0.0;
        double pink = 0.0, hp = 0.0, hpX = 0.0;
        std::array<float, kDelaySize> delay{};
        std::size_t pos = 0;
    };
    std::array<ChannelState, kMaxChannels> state_{};
    double peak_ = 0.0;
};

}  // namespace resonare
