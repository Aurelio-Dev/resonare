#pragma once

// Modo jogo: deixa passos, recargas e sons baixos fáceis de ouvir e segura
// explosões, sem latência extra (nada de antecipação).
//
// O som é dividido em três faixas (cruzamentos Linkwitz-Riley de 4ª ordem em
// 200 Hz e 1,5 kHz, com passa-tudo para as faixas somarem certinho):
//
//  - graves (< 200 Hz): "Segurar explosões". Compressor rápido (ataque 5 ms,
//    soltura 150 ms, limiar -24 dBFS, razão até 4:1, no máximo -12 dB):
//    explosão e tiro grave não abafam o resto nem estouram o fone.
//  - médios e agudos (> 200 Hz): "Sons baixos mais altos". Compressão para
//    cima: abaixo de -35 dBFS o ganho sobe (metade da distância, até +12 dB).
//    Passos ao longe e vozes baixas sobem; som alto não muda. Abaixo de
//    -65 dBFS ele vai parando (não sobe o chiado do silêncio). Desce rápido
//    (5 ms) quando entra som alto, sobe devagar (250 ms).
//  - agudos (> 1,5 kHz): "Passos". Presença fixa (+3 dB) e realce de
//    transientes: um envelope de pico rápido (1 ms / 40 ms) comparado a um
//    lento (50 ms / 300 ms) acha o "toc" de cada passo e dá até +6 dB a mais
//    nele. Som contínuo não é transiente (os dois envelopes se igualam).
//  - "Posição" (só estéreo): os lados (E - D) de médios e agudos sobem até
//    +4,6 dB. Esquerda e direita ficam mais marcadas e fica mais fácil saber
//    de onde vem o passo. Graves ficam como estão.
//
// Os detectores são ligados entre os canais (o mesmo ganho nos dois), para a
// imagem não "andar". Sem alocação; liga/desliga e quantidades com rampa.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct GameModeParams {
    bool enabled = false;
    double footsteps = 0.6;  // 0 a 1: presença e realce de transientes nos agudos
    double boom = 0.5;       // 0 a 1: compressão dos graves (explosões)
    double quiet = 0.5;      // 0 a 1: compressão para cima (sons baixos)
    double spatial = 0.3;    // 0 a 1: lados de médios e agudos (posição)
};

class GameMode {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kLowCrossoverHz = 200.0;
    static constexpr double kHighCrossoverHz = 1500.0;
    static constexpr double kFootstepStaticDb = 3.0;
    static constexpr double kFootstepTransientDb = 6.0;
    static constexpr double kBoomThresholdDb = -24.0;
    static constexpr double kBoomMaxRatio = 4.0;
    static constexpr double kBoomMaxCutDb = 12.0;
    static constexpr double kQuietThresholdDb = -35.0;
    static constexpr double kQuietMaxDb = 12.0;
    static constexpr double kQuietFloorDb = -65.0;  // daqui para baixo vai parando
    static constexpr double kQuietGateDb = -75.0;   // aqui já não sobe nada
    static constexpr double kSpatialMax = 0.7;      // lados x 1,7 = +4,6 dB

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const GameModeParams& params, std::size_t rampSamples);
    void reset();

    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Medidores (dB, já com o liga/desliga): reforço dos passos (>= 0),
    // redução dos graves (<= 0) e reforço dos sons baixos (>= 0).
    double footstepDb() const { return footDb_ * mix_.current; }
    double boomDb() const { return boomDb_ * mix_.current; }
    double quietDb() const { return quietDb_ * mix_.current; }

    // Ganho alvo (dB) de cada parte, em função dos níveis (para os testes).
    static double boomGainDb(double levelDb, double boom);
    static double quietGainDb(double levelDb, double quiet);
    static double footstepGainDb(double transientDb, double footsteps);

private:
    enum Filter {
        kLowLp1, kLowLp2, kLowAp,  // graves + passa-tudo do 2º cruzamento
        kRestHp1, kRestHp2,        // o resto (> 200 Hz)
        kMidLp1, kMidLp2,          // médios
        kHighHp1, kHighHp2,        // agudos
        kFilters
    };

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    SCurve mix_;
    Ramp footsteps_, boom_, quiet_, spatial_;
    std::array<BiquadCoeffs, kFilters> c_{};
    std::array<std::array<BiquadState, kFilters>, kMaxChannels> state_{};

    // Detectores (ligados entre canais).
    double lowEnv_ = 0.0, restEnv_ = 0.0, fastEnv_ = 0.0, slowEnv_ = 0.0;
    double lowAtt_ = 0.0, lowRel_ = 0.0, restCoef_ = 0.0;
    double fastAtt_ = 0.0, fastRel_ = 0.0, slowAtt_ = 0.0, slowRel_ = 0.0;
    // Ganhos suavizados (dB) e seus coeficientes.
    double boomDb_ = 0.0, quietDb_ = 0.0, footDb_ = 0.0;
    double gainFast_ = 0.0, gainSlow_ = 0.0, footAtt_ = 0.0, footRel_ = 0.0;
    // Ganhos lineares aplicados (andam em linha reta entre os recálculos).
    Ramp gLow_, gQuiet_, gFoot_;
    std::size_t counter_ = 0;
    void updateGains();
};

}  // namespace resonare
