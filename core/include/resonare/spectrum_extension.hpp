#pragma once

// Extensão de espectro: recria os agudos que a compressão (MP3, AAC, streaming
// em qualidade baixa) cortou, a partir da oitava logo abaixo.
//
// Como funciona:
//  1. A oitava abaixo do início [início/2, início] é separada (passa-alta LR4
//     em início/2 e passa-baixa em início).
//  2. Gerador de harmônicos (polinômios de Chebyshev, como no grave
//     psicoacústico): o sinal é dividido pelo envelope, T_k gera o k-ésimo
//     harmônico, e o resultado volta multiplicado pelo envelope. Assim os
//     agudos novos seguem a dinâmica da música.
//  3. Passa-alta de 4ª ordem no início (só entra o que está acima) e um
//     passa-baixa para "suavizar o chiado".
//  4. Saída = som original + intensidade x agudos recriados.
//
// Início automático: uma FFT de 2048 pontos (janela Blackman-Harris, que
// separa bem um "nada" de um "quase nada") com média de ~1 s mostra onde a
// música "acaba": acima do corte do codec não sobra nada, mais de 50 dB abaixo
// da faixa de 4 a 6 kHz. O início fica em corte/2 (a oitava de baixo vira a
// fonte dos agudos que faltam). Sem corte (música sem perda), o início fica no
// manual. A FFT roda no thread de áudio, mas com tudo reservado em prepare().
//
// Tudo com rampa: o início anda em escala log, devagar quando muda sozinho.
// Sem alocação.

#include <array>
#include <cmath>
#include <cstddef>
#include <memory>
#include <vector>

#include "resonare/biquad.hpp"
#include "resonare/fft.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct SpectrumExtensionParams {
    bool enabled = false;
    bool autoStart = true;
    double startHz = 7600.0;  // início manual (e com Automático sem corte): 2 a 16 kHz
    double intensity = 0.3;   // 0 a 1
    int harmonics = 3;        // 2 a 4: até qual harmônico gerar
    double smooth = 0.3;      // 0 a 1: passa-baixa que suaviza o chiado
};

class SpectrumExtension {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr int kMinOrder = 2;
    static constexpr int kMaxOrder = 4;
    static constexpr std::size_t kFftSize = 2048;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const SpectrumExtensionParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Corte detectado (Hz) ou 0 se a música vem com agudo completo (ou ainda
    // não deu para saber).
    double detectedCutoffHz() const { return detected_; }
    // Onde os agudos recriados começam agora (Hz).
    double startHz() const { return std::exp2(logStart_.target); }

private:
    enum Filter { kSrcHp1, kSrcHp2, kSrcLp, kOutHp1, kOutHp2, kOutLp, kFilters };
    std::array<BiquadCoeffs, kFilters> design(double log2Start, double smooth) const;
    double wantedStart() const;
    void retarget(std::size_t rampSamples);
    void detect();
    void analyzeFrame();

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SpectrumExtensionParams params_{};
    SCurve mix_;
    Ramp intensity_;
    std::array<Ramp, kMaxOrder + 1> weight_{};
    Ramp logStart_;
    double smooth_ = 0.3;
    bool redesign_ = false;
    std::array<BiquadCoeffRamp, kFilters> c_{};
    std::array<std::array<BiquadState, kFilters>, kMaxChannels> state_{};
    std::array<double, kMaxChannels> env_{};
    double release_ = 0.0;

    // Detector do corte (mono: média dos canais).
    std::unique_ptr<RealFft> fft_;
    std::vector<float> window_, frame_, re_, im_;
    std::vector<double> avg_;  // potência média de cada bin
    std::size_t fill_ = 0;
    bool frameReady_ = false;
    std::size_t frames_ = 0;   // quadros de FFT já somados à média
    std::size_t blockCount_ = 0, detectEvery_ = 1;
    double candidate_ = -1.0;
    int candidateHits_ = 0;
    double detected_ = 0.0;
};

}  // namespace resonare
