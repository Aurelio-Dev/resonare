#pragma once

// Compressor FET: compressor de uma banda só, rápido e "com pegada", no
// espírito dos compressores de estúdio com transistor de efeito de campo.
//
//  - Detector ligado entre os canais (mesmo ganho em L e R): Pico (pega cada
//    transiente), Média (RMS de 10 ms, mais suave) ou Equilibrado (os dois).
//  - Curva com joelho suave em dB; razão de 1:1 a 20:1. "Tudo" é o truque
//    dos compressores FET de apertar todos os botões de razão juntos: 20:1,
//    joelho largo e um pouco de saturação, para um som agressivo.
//  - Ataque e liberação no domínio dB. Automáticos: o ataque fica mais lento
//    quanto mais "pontudo" é o som (fator de crista alto, deixa o transiente
//    passar) e a liberação fica mais longa quanto maior a redução.
//  - Joelho automático (mais largo nas razões baixas) e ganho automático
//    (devolve metade do que o compressor tira num sinal em 0 dBFS).
//  - Mistura (compressão paralela) e "evitar estouro" (saturação suave só
//    perto do 0 dBFS).
//
// Tudo com rampa por amostra. Sem alocação.

#include <cstddef>

#include "resonare/ramp.hpp"

namespace resonare {

enum class FetDetection {
    Peak = 0,
    Balanced = 1,
    Rms = 2,
};

struct FetCompressorParams {
    bool enabled = false;
    double thresholdDb = -18.0;  // -60 a 0 dBFS
    double ratio = 4.0;          // 1 a 20
    bool allButtons = false;     // "Tudo"
    double kneeDb = 6.0;         // 0 a 24
    bool autoKnee = true;
    double attackMs = 0.8;       // 0,02 a 80 ms
    bool autoAttack = false;
    double releaseMs = 120.0;    // 20 a 1500 ms
    bool autoRelease = true;
    double makeupDb = 0.0;       // 0 a 24 dB
    bool autoGain = true;
    FetDetection detection = FetDetection::Balanced;
    bool noClip = true;
    double mix = 1.0;            // 0 a 1
};

class FetCompressor {
public:
    static constexpr std::size_t kMaxChannels = 8;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const FetCompressorParams& params, std::size_t rampSamples);
    void reset();
    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }

    // Ajustes "de verdade" que o modo automático escolheu (para a janela).
    static double autoKneeDb(double ratio);
    static double autoMakeupDb(double thresholdDb, double ratio, double kneeDb);
    // Redução da curva estática, em dB (<= 0), para um nível de entrada.
    static double staticReductionDb(double levelDb, double thresholdDb, double ratio, double kneeDb);

    // Medidores desde a última chamada: maior redução (dB, <= 0), maiores
    // picos de entrada e de saída (lineares).
    struct Meters {
        double reductionDb = 0.0, inputPeak = 0.0, outputPeak = 0.0;
    };
    Meters takeMeters() {
        const Meters m = meters_;
        meters_ = Meters{};
        return m;
    }

private:
    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    FetCompressorParams params_{};
    SCurve mix_;  // liga/desliga
    Ramp threshold_, slope_, knee_, makeupDb_, wet_, grit_;
    double attackCoef_ = 1.0, releaseCoef_ = 1.0;
    double rmsCoef_ = 0.0, crestPeakCoef_ = 0.0, crestRmsCoef_ = 0.0;
    double rms_ = 0.0;           // média quadrática (10 ms)
    double crestPeak_ = 0.0, crestRms_ = 0.0;
    double grDb_ = 0.0;          // redução suavizada (<= 0)
    Meters meters_{};
};

}  // namespace resonare
