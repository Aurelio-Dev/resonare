#pragma once

// Simulador de válvula: saturação suave que "encorpa" o som com harmônicos,
// como um pré-amplificador valvulado.
//
// Como funciona:
//  1. O sinal é sobreamostrado 2x (passa-baixa Butterworth de 6ª ordem na
//     subida e na descida), para os harmônicos que a curva cria acima de
//     Nyquist não voltarem como ruído (aliasing).
//  2. Pré-ganho ("Calor", até 24 dB) e uma curva de transferência com viés:
//       y = f(u + b) - f(b)
//     O viés b deixa a curva assimétrica, o que gera harmônicos PARES (a 2ª,
//     uma oitava acima: soa "quente", como válvula). Sem viés só saem ímpares.
//     f = tanh (joelho redondo) nos caráteres Macio e Quente; no Rasgado, um
//     polinômio cúbico com teto (joelho mais duro: mais ímpares, mais "drive").
//  3. Volume automático: divide pela inclinação da curva em zero, então sinais
//     baixos saem com o mesmo volume e só os picos "arredondam".
//     A curva usa anti-aliasing por antiderivada (ADAA de 1ª ordem), que junto
//     com o 2x segura até os harmônicos altos do Rasgado no máximo.
//  4. Tom (prateleira de agudos em 3 kHz, ±6 dB), tira o DC que a assimetria
//     cria e mistura com o som original (mistura paralela) ainda em 2x; depois
//     volta para a taxa original.
//
// Tudo com rampa por amostra (calor, viés, dureza, mistura). Sem alocação.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

enum class TubeCharacter {
    Soft = 0,    // Macio: pouco calor, pouco viés
    Warm = 1,    // Quente: viés maior, mais 2ª harmônica
    Gritty = 2,  // Rasgado: joelho duro, mais 3ª e 5ª
    // Duplo: duas válvulas em série (como os processadores valvulados de
    // estúdio). A 1ª é a Quente (Calor); a 2ª, com viés menor, dá densidade;
    // e o Ar abre os agudos (prateleira em 10 kHz).
    Dual = 3,
};

struct TubeParams {
    bool enabled = false;
    double drive = 0.45;  // 0 a 1 ("Calor")
    TubeCharacter character = TubeCharacter::Warm;
    double mix = 1.0;     // 0 a 1
    double bias = 0.0;    // -1 a +1: ajuste fino do viés do caráter (+ = mais pares)
    double toneDb = 0.0;  // -6 a +6: prateleira de agudos depois da válvula
    bool autoGain = true; // volume automático
    double density = 0.4; // 0 a 1: calor da 2ª válvula (só no Duplo)
    double air = 0.3;     // 0 a 1: até +6 dB em 10 kHz (só no Duplo)
};

class TubeSimulator {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kMaxDriveDb = 24.0;
    static constexpr double kMaxDensityDb = 18.0;
    static constexpr double kMaxAirDb = 6.0;
    // Harmônicos que o medidor mostra: 2ª a 5ª.
    static constexpr std::size_t kMeterHarmonics = 4;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const TubeParams& params, std::size_t rampSamples);
    void reset();
    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Maior pico de entrada desde a última chamada (linear).
    double takeInputPeak() {
        const double p = peak_;
        peak_ = 0.0;
        return p;
    }

    // Nível de cada harmônico (2ª a 5ª) em relação à fundamental, em dB, para
    // um seno de pico `amplitude` passando pela válvula com estes ajustes.
    // -120 = nada. Conta pura (sem estado), para o medidor da janela.
    static std::array<double, kMeterHarmonics> harmonicsDb(const TubeParams& params, double amplitude);

private:
    // Curva de cada caráter: escala do calor, viés e dureza (0 = tanh, 1 = cúbica).
    struct Shape {
        double driveScale, bias, hardness;
    };
    static Shape shapeOf(TubeCharacter c);
    static double effectiveBias(const TubeParams& p);
    static double driveGain(const TubeParams& p);
    // Curva com viés, já normalizada para inclinação 1 em zero.
    static double shape(double u, double bias, double hardness);
    static double slopeAtZero(double bias, double hardness);
    static double shapeIntegral(double u, double bias, double hardness);

    static double densityGain(const TubeParams& p);
    double processOversampled(std::size_t ch, double x, double g, double makeup, double b, double h, double mix,
                              double g2, double makeup2, double dual);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;  // liga/desliga
    Ramp gain_, bias_, hardness_, wet_, makeup_;
    double toneDb_ = 0.0;
    BiquadCoeffRamp tone_;
    std::size_t toneLeft_ = 0;
    // Duplo: peso da 2ª válvula (0/1 com rampa), pré-ganho e saída dela, Ar.
    Ramp dual_, gain2_, makeup2_;
    double airDb_ = 0.0;
    BiquadCoeffRamp air_;
    std::size_t airLeft_ = 0;
    std::array<BiquadCoeffs, 3> aa_{};  // anti-imagem / anti-aliasing (2x)
    struct ChannelState {
        std::array<BiquadState, 3> up, down;
        BiquadState tone;
        double dcX = 0.0, dcY = 0.0;
        double lastU = 0.0, lastU2 = 0.0;
        BiquadState air;
    };
    std::array<ChannelState, kMaxChannels> state_{};
    double dcCoef_ = 0.999;
    double peak_ = 0.0;
};

}  // namespace resonare
