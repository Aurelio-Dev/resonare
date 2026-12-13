#pragma once

// EQ dinâmico: bandas de EQ que só agem quando precisam.
//
// Cada banda escuta a própria faixa (sino, prateleira de graves ou de
// agudos) e mede o nível dela. Quando o nível passa do limiar (ou fica abaixo
// dele, no modo "abaixo"), a banda corta ou reforça, até o máximo da faixa
// (range). Exemplos: cortar a sibilância (o "s" ardido) em 7 kHz só quando ela
// aparece; segurar um grave que embola só nas notas fortes; reforçar o grave
// só quando a música está baixa.
//
// Cada banda tem dois filtros: o de detecção (passa-faixa com pico de 0 dB
// para o sino; passa-baixa ou passa-alta Butterworth de 2ª ordem para as
// prateleiras), que mede o nível da faixa, e o de processamento, um sino ou
// prateleira do Audio EQ Cookbook com o ganho dinâmico do momento (com 0 dB
// ele é o filtro identidade). Os coeficientes do processamento são
// recalculados a cada bloco de controle e andam amostra a amostra até os do
// fim do bloco, sem estalo.
//
// Detector: pico da faixa (ligado entre os canais, a imagem não anda), com
// segura de ~2 períodos da frequência da banda (para não seguir a onda). O
// ganho alvo vem do quanto o nível passou do limiar (joelho suave de 6 dB,
// razão 3:1), limitado à faixa; ele anda até o alvo com o ataque (quando a
// banda entra em ação) e a soltura (quando ela solta).
//
// Bandas em série. Sem alocação.

#include <array>
#include <atomic>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

enum class DynamicBandType { Peak = 0, LowShelf = 1, HighShelf = 2 };

struct DynamicBand {
    bool enabled = true;
    DynamicBandType type = DynamicBandType::Peak;
    double frequencyHz = 1000.0;  // 20 a 20000 Hz
    double q = 1.0;               // 0,3 a 10 (só no sino)
    double thresholdDb = -24.0;   // -60 a 0 dBFS (nível da faixa)
    double rangeDb = -6.0;        // -18 a +18 dB: negativo corta, positivo reforça
    double attackMs = 10.0;       // 0,5 a 200 ms
    double releaseMs = 150.0;     // 10 a 2000 ms
    bool below = false;           // false: age acima do limiar; true: abaixo
};

struct DynamicEqParams {
    static constexpr std::size_t kMaxBands = 8;
    bool enabled = false;
    std::size_t bandCount = 0;
    std::array<DynamicBand, kMaxBands> bands{};
};

class DynamicEq {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr std::size_t kMaxBands = DynamicEqParams::kMaxBands;
    static constexpr double kKneeDb = 6.0;
    static constexpr double kRatio = 3.0;

    void prepare(double sampleRate, std::size_t channels);
    void setTarget(const DynamicEqParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Ganho atual de uma banda em dB (0 = parada). Só o thread de áudio.
    double bandGainDb(std::size_t band) const;

    // Curva estática do ganho (dB) para um nível (dBFS) da faixa: usada no
    // processamento e nos testes.
    static double gainForLevel(const DynamicBand& band, double levelDb);

private:
    struct Band {
        DynamicBand p{};       // parâmetros valendo agora
        DynamicBand pending{}; // novos parâmetros esperando a banda sair (troca de tipo)
        bool waiting = false;
        SCurve amount;         // 0 = banda fora, 1 = valendo (avança por bloco)
        Ramp logFreq, logQ;
        BiquadCoeffRamp detect;  // filtro de detecção
        BiquadCoeffRamp proc;    // filtro de processamento (ganho do momento)
        bool procIdentity = true;
        std::array<BiquadState, kMaxChannels> detectState{}, procState{};
        double hold = 0.0;     // nível detectado (pico com segura), linear
        double holdRate = 0.0; // 1 / (tempo de segura em amostras)
        double blockPeak = 0.0;
        double gainDb = 0.0;   // ganho alisado (ataque/soltura), dB
        double effDb = 0.0;    // ganho aplicado no fim do bloco (com liga/desliga), dB
    };

    double bandFrequency(const Band& b) const;
    BiquadCoeffs designDetect(const Band& b) const;
    BiquadCoeffs designProc(const Band& b, double gainDb) const;
    void applyBand(Band& b, const DynamicBand& p, std::size_t rampSamples, bool snap);
    void restart(Band& b);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;  // avança por bloco; entra no ganho de cada banda
    std::size_t count_ = 0;
    std::array<Band, kMaxBands> bands_{};
    std::size_t blockLen_ = 0;
    std::size_t rampSamples_ = 0;
};

}  // namespace resonare
