#pragma once

// Compressor multibanda de 3 bandas (graves, médios, agudos).
//
// Divisão em bandas: cruzamentos Linkwitz-Riley de 4ª ordem (dois Butterworth
// de 2ª ordem em cascata). A banda dos graves passa ainda por um passa-tudo no
// segundo cruzamento, para as três bandas somadas voltarem com resposta plana
// (só a fase muda). Com o compressor sem atuar, a saída tem o mesmo volume em
// todas as frequências.
//
// Cada banda tem seu limiar, razão e ganho de compensação. O detector é de
// pico, ligado entre os canais (mesmo ganho em L e R, a imagem estéreo não
// "anda"), com joelho suave de 6 dB e ataque/soltura no domínio dB.
//
// Tudo sem alocação. Limiar, razão, ganho e liga/desliga mudam com rampa por
// amostra; as frequências de cruzamento andam em escala log com coeficientes
// interpolados amostra a amostra (como o reforço de graves).

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct CompressorBand {
    double thresholdDb = -24.0;  // -60 a 0 dBFS
    double ratio = 2.0;          // 1 a 20 (1 = não comprime)
    double gainDb = 0.0;         // compensação, -12 a +18 dB
};

struct CompressorParams {
    bool enabled = false;
    double lowCrossoverHz = 200.0;    // graves | médios: 60 a 800 Hz
    double highCrossoverHz = 3000.0;  // médios | agudos: 1 a 8 kHz
    double attackMs = 10.0;           // 0,1 a 200 ms
    double releaseMs = 150.0;         // 10 a 2000 ms
    std::array<CompressorBand, 3> bands{};
};

class MultibandCompressor {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr std::size_t kBands = 3;
    static constexpr double kKneeDb = 6.0;

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const CompressorParams& params, std::size_t rampSamples);
    void reset();

    // Chamar a cada bloco de controle: beginBlock(n), n x tick(), endBlock().
    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Maior redução de ganho (dB, <= 0) de cada banda desde a última chamada.
    // Não inclui o ganho de compensação.
    std::array<double, kBands> takeReduction() {
        const auto r = reduction_;
        reduction_.fill(0.0);
        return r;
    }

private:
    struct Coeffs {
        BiquadCoeffs lp1, hp1, lp2, hp2, ap2;
    };
    struct ChannelState {
        BiquadState lp1a, lp1b, hp1a, hp1b, ap2, lp2a, lp2b, hp2a, hp2b;
    };

    Coeffs design(double log2Low, double log2High) const;

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    Ramp mix_;
    Ramp logLow_, logHigh_;
    Coeffs coeffs_, step_, end_;
    bool stepping_ = false;
    std::array<Ramp, kBands> threshold_{}, slope_{}, makeup_{};  // slope = 1/razão - 1
    double attackCoef_ = 1.0, releaseCoef_ = 1.0;
    std::array<double, kBands> env_{};     // nível detectado de cada banda (linear)
    std::array<double, kBands> gainDb_{};  // redução suavizada de cada banda
    std::array<double, kBands> reduction_{};
    std::array<ChannelState, kMaxChannels> state_{};
};

}  // namespace resonare
