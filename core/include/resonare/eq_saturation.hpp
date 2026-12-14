#pragma once

// Saturação por banda do EQ ("Saturação na curva"): cada banda do EQ
// paramétrico pode esquentar só a faixa dela, como passar só aquele pedaço do
// som por uma válvula ou por uma fita.
//
// Como funciona (logo depois do EQ):
//  1. O som é sobreamostrado 2x ou 4x (Butterworth de 6ª ordem na subida e
//     na descida), para os harmônicos acima de Nyquist não voltarem como ruído.
//  2. Para cada banda com saturação, um filtro isola a faixa dela: sino ->
//     passa-faixa (ganho 0 dB no centro, mesma largura do Q); prateleira grave
//     e passa-baixa -> passa-baixa na frequência; prateleira aguda e
//     passa-alta -> passa-alta.
//  3. A faixa passa por uma curva tanh com viés (Válvula: viés alto, mais
//     harmônicos pares; Fita: quase simétrica, ímpares e compressão suave),
//     normalizada para inclinação 1 em zero. O volume compensado acerta o
//     ganho de saída para uma faixa a -20 dBFS sair igual: o que é mais alto
//     arredonda, o que é bem mais baixo passa quase igual.
//  4. Soma-se só a DIFERENÇA (saturado - faixa original): o resto do som não
//     passa por nada além do filtro de sobreamostragem. Tira o DC do viés.
//
// Dose geral multiplica a quantidade de todas as bandas. Sem o volume
// compensado, a faixa saturada fica mais alta (até ~+5 dB no máximo). Rampas por amostra em tudo; sem alocação.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"
#include "resonare/saturation_curve.hpp"

namespace resonare {

enum class SaturationKind {
    Tube = 0,  // Válvula
    Tape = 1,  // Fita
};

struct EqSaturationBand {
    // Tipo, frequência, Q e ganho da banda do EQ (definem a faixa saturada).
    FilterType type = FilterType::Peaking;
    double frequencyHz = 1000.0;
    double q = 1.0;
    double gainDb = 0.0;
    double amount = 0.0;  // 0 a 1
    SaturationKind kind = SaturationKind::Tube;
};

struct EqSaturationParams {
    static constexpr std::size_t kMaxBands = 16;
    bool enabled = false;
    std::size_t bandCount = 0;
    std::array<EqSaturationBand, kMaxBands> bands{};
    double dose = 1.0;       // 0 a 1,5: multiplica a quantidade de todas as bandas
    double mix = 1.0;        // 0 a 1
    bool autoGain = true;    // "Compensar volume"
    int oversampling = 2;    // 2 ou 4
    double character = 0.0;  // -1 (mais ímpares) a +1 (mais pares)
    // true: a quantidade vale para o som antes do ganho da banda (um reforço
    // de +6 dB não satura mais). false (padrão): depois, como num aparelho.
    bool beforeGain = false;
};

class EqSaturation {
public:
    static constexpr std::size_t kMaxBands = EqSaturationParams::kMaxBands;
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kMaxDriveDb = 20.0;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const EqSaturationParams& params, std::size_t rampSamples);
    void reset();
    void tick(double* frame);

    bool active() const { return enable_.current != 0.0 || enable_.moving(); }
    // Pico dos harmônicos criados por banda desde a última chamada (linear).
    std::array<double, kMaxBands> takeLevels();

    // Pré-ganho linear de uma banda para estes ajustes (1 = sem saturação).
    static double driveGain(const EqSaturationParams& p, const EqSaturationBand& b);
    // Viés da curva para o tipo e o caráter.
    static double biasFor(SaturationKind kind, double character);
    // Ganho de saída da curva (volume compensado ou não).
    static double outputGain(double g, double bias, bool autoGain);

private:
    enum class Region { Band, Low, High };
    static Region regionOf(FilterType t);
    BiquadCoeffs regionCoeffs(const EqSaturationBand& b) const;
    void design(int factor);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    int factor_ = 2;
    SCurve enable_;
    Ramp mix_;
    sat::OversampleFilter aa_{};
    double dcCoef_ = 0.999;

    struct Band {
        bool used = false;
        Region region = Region::Band;
        EqSaturationBand params{};
        BiquadCoeffRamp coeffs;
        std::size_t coeffLeft = 0;
        Ramp drive, weight, out, bias;
        sat::BiasedTanh curve;
    };
    std::array<Band, kMaxBands> bands_{};
    std::size_t bandCount_ = 0;

    struct ChannelState {
        sat::OversampleState up, down;
        std::array<BiquadState, kMaxBands> filter{};
        std::array<double, kMaxBands> lastU{};
        double dcX = 0.0, dcY = 0.0;
    };
    std::array<ChannelState, kMaxChannels> state_{};
    std::array<double, kMaxBands> level_{};
};

}  // namespace resonare
