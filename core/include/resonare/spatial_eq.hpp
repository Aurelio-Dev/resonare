#pragma once

// EQ espacial: cada banda tem ganho e profundidade (perto <-> longe).
//
// Cada banda cobre uma região do som (frequência central e largura, como o
// sino de um EQ paramétrico) e tem dois controles:
//  - ganho (-12 a +12 dB): um sino comum, como num EQ;
//  - profundidade (-1 = perto, 0 = normal, +1 = longe).
//
// Longe: a região é mandada para uma "sala virtual" (resposta ao impulso de 4
// caminhos montada pelo mesmo código do surround: duas caixas virtuais a
// alguns metros, cabeça, reflexões e cauda de sala) e o som direto dela
// diminui. É o que o ouvido usa para julgar distância: menos som direto, mais
// sala, e o som "sai de dentro da cabeça". As regiões de todas as bandas
// somam num único envio, então há uma convolução só (sem latência), seja qual
// for o número de bandas.
//
// A sala do surround é simétrica de propósito (um som mono continua
// centrado). Aqui o envio passa antes por difusores (passa-tudos de Schroeder
// diferentes em cada lado), para a parte "longe" virar um campo difuso, sem
// relação entre os ouvidos, como a reverberação de uma sala de verdade. O som
// direto que sobra continua no lugar, então a região ainda é localizada, só
// que mais ao fundo.
//
// Perto: a região fica mais seca e mais no centro. No estéreo, o que está nos
// lados (S = (E - D) / 2) é onde mora a reverberação e o espalhamento da
// gravação; a banda tira parte dos lados só na região dela. O meio não muda.
//
// A região de cada banda é medida por um passa-faixa com pico de 0 dB (Audio
// EQ Cookbook). Direto = x - corte * passa-faixa(x): na frequência central
// isso é exatamente (1 - corte), e longe dela o som fica como está. Bandas
// que se sobrepõem somam os efeitos.
//
// Só faz a parte espacial em estéreo (2 canais); com outro número de canais
// só aplica o ganho. Sem alocação no thread de áudio. Profundidade e ganho
// andam com rampa; frequência e largura em escala log, com coeficientes
// recalculados a cada bloco de controle.

#include <algorithm>
#include <array>
#include <cstddef>
#include <vector>

#include "resonare/biquad.hpp"
#include "resonare/convolver.hpp"
#include "resonare/ramp.hpp"
#include "resonare/surround.hpp"

namespace resonare {

struct SpatialBand {
    bool enabled = true;
    double frequencyHz = 1000.0;  // 20 a 20000 Hz
    double q = 1.0;               // 0,3 a 6 (largura da região)
    double gainDb = 0.0;          // -12 a +12 dB
    double depth = 0.0;           // -1 (perto) a +1 (longe)
};

struct SpatialEqParams {
    static constexpr std::size_t kMaxBands = 6;
    bool enabled = false;
    std::size_t bandCount = 0;
    std::array<SpatialBand, kMaxBands> bands{};
};

// Tamanho da sala virtual do "longe" (muda a IR; montada no thread de controle).
enum class SpatialRoom : int { Small = 0, Medium = 1, Large = 2 };

class SpatialEq {
public:
    static constexpr std::size_t kMaxBands = SpatialEqParams::kMaxBands;
    static constexpr std::size_t kMaxChannels = 8;
    // No "longe" máximo, o som direto da região cai para 1 - kFarCut (-8 dB).
    static constexpr double kFarCut = 0.6;
    // No "perto" máximo, os lados da região caem para 1 - kNearCut (-16 dB).
    static constexpr double kNearCut = 0.85;

    SpatialEq();
    SpatialEq(const SpatialEq&) = delete;
    SpatialEq& operator=(const SpatialEq&) = delete;

    void prepare(double sampleRate, std::size_t channels);

    // --- Thread de controle ---
    // Monta a sala virtual (aloca; alguns ms) e entrega ao áudio com crossfade.
    ImpulseStatus setRoom(SpatialRoom room);
    void collectGarbage() { room_.collectGarbage(); }
    std::size_t roomLength() const { return room_.impulseLength(); }
    // Geometria usada para cada tamanho de sala (exposta para os testes).
    static SurroundDesign roomDesign(SpatialRoom room);

    // --- Thread de áudio ---
    void setTarget(const SpatialEqParams& params, std::size_t rampSamples);
    void reset();
    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }

    // Resposta do passa-faixa (pico 0 dB) de uma região: usada no
    // processamento e nos testes.
    static BiquadCoeffs bandPass(double frequencyHz, double q, double sampleRate);

private:
    struct Band {
        Ramp logFreq, logQ, gainDb;
        Ramp depth;               // por amostra
        BiquadCoeffRamp peak;     // sino do ganho
        BiquadCoeffRamp region;   // passa-faixa da região
        bool peakIdentity = true;
        std::array<BiquadState, kMaxChannels> peakState{};
        std::array<BiquadState, 2> regionState{};
        bool idle() const {
            return gainDb.current == 0.0 && !gainDb.moving() && depth.current == 0.0 && !depth.moving();
        }
    };

    // Passa-tudo de Schroeder (difusor), com a linha de atraso alocada no prepare().
    struct Diffuser {
        std::vector<double> buf;
        std::size_t pos = 0;
        double g = 0.6;
        double tick(double x) {
            const double d = buf[pos];
            const double w = x + g * d;
            buf[pos] = w;
            if (++pos == buf.size()) pos = 0;
            return d - g * w;
        }
        void reset() {
            std::fill(buf.begin(), buf.end(), 0.0);
            pos = 0;
        }
    };
    static constexpr std::size_t kDiffusers = 3;

    void design(Band& b, std::size_t samples);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    bool stereo_ = true;
    SCurve mix_;  // 0 = som original, 1 = processado
    std::array<Band, kMaxBands> bands_{};
    // A convolução só roda enquanto há envio e até a cauda acabar.
    ConvolverStage room_;
    std::array<std::array<Diffuser, kDiffusers>, 2> diffusers_{};
    std::size_t roomHold_ = 0;
    bool roomStale_ = true;
};

}  // namespace resonare
