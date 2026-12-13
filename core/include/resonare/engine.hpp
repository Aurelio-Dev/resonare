#pragma once

#include <array>
#include <cstddef>
#include <vector>

#include "resonare/biquad.hpp"

namespace resonare {

// Motor de áudio: por enquanto só pré-amplificação + EQ paramétrico.
// Graves, surround, compressor, convolução etc. entram aqui como novos
// estágios da cadeia (veja docs/ARCHITECTURE.md).
class Engine {
public:
    static constexpr std::size_t kMaxBands = 32;
    static constexpr std::size_t kMaxChannels = 8;

    Engine(double sampleRate, std::size_t channels);

    void setPreampDb(double db);
    // Define as bandas do EQ (no máximo kMaxBands; o excesso é ignorado).
    // A versão com ponteiro não aloca memória. Ela ainda não é segura para
    // chamar de outro thread durante process(): quem chama precisa aplicar a
    // troca no próprio thread de áudio (como faz o JNI do modo captura).
    void setBands(const BiquadParams* bands, std::size_t count);
    void setBands(const std::vector<BiquadParams>& bands) { setBands(bands.data(), bands.size()); }
    void setEnabled(bool enabled) { enabled_ = enabled; }

    // Processa áudio float intercalado (L R L R ...) no próprio buffer.
    void process(float* interleaved, std::size_t frames);

    void reset();

    double sampleRate() const { return sampleRate_; }
    std::size_t channels() const { return channels_; }

private:
    double sampleRate_;
    std::size_t channels_;
    bool enabled_ = true;
    float preampGain_ = 1.0f;
    std::array<BiquadParams, kMaxBands> bands_{};
    std::size_t bandCount_ = 0;
    // filters_[canal][banda]
    std::array<std::array<Biquad, kMaxBands>, kMaxChannels> filters_{};
};

}  // namespace resonare
