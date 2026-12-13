#pragma once

// Volume uniforme (nivelador de volume / AGC por LUFS).
//
// Mede o volume percebido como o padrão de streaming (ITU-R BS.1770, o mesmo
// "LUFS" do Spotify, YouTube e das TVs): filtro de ponderação K (prateleira de
// +4 dB nos agudos e corte abaixo de ~38 Hz), média quadrática em blocos de
// 100 ms, soma dos canais e -0,691 dB. Daí saem as duas janelas do padrão:
//
//  - momentânea (últimos 400 ms): reage rápido, para TV à noite e vídeos;
//  - curta (últimos 3 s): "volume da música". É a do modo "Entre músicas":
//    música baixa e música alta acabam no mesmo volume, mas a dinâmica dentro
//    da faixa fica intacta, porque 3 s de média não seguem cada batida.
//
// No modo "Entre músicas", um som que fica bem mais alto de repente (a
// momentânea passa a curta em mais de 3 LU, ex.: propaganda, notificação)
// passa a mandar na medida: o ganho desce já, sem esperar os 3 s.
//
// O ganho anda até alvo - volume medido, devagar:
// - sobe no máximo maxGainDb e desce no máximo 12 dB;
// - desce 4x mais rápido do que sobe, e 12x quando a saída passaria o alvo
//   em mais de 10 LU (susto: propaganda, vídeo muito alto);
// - silêncio e ruído de fundo (abaixo de -70 LUFS ou de alvo - 30) congelam o
//   ganho, para não "puxar" o chiado nas pausas.
//
// Tudo sem alocação. O ganho anda amostra a amostra; liga/desliga é rampa.

#include <array>
#include <cstddef>

#include "resonare/biquad.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

enum class LevelerWindow { Momentary = 0, ShortTerm = 1 };

struct LevelerParams {
    bool enabled = false;
    double targetDb = -16.0;   // -30 a -6 LUFS
    double maxGainDb = 12.0;   // 0 a 18 dB
    double speedDbPerS = 3.0;  // 0,5 a 20 dB/s (subida; a descida é 4x)
    LevelerWindow window = LevelerWindow::ShortTerm;
};

// Medidor de volume BS.1770 (LUFS) sem gating, com as janelas momentânea e
// curta. Sem alocação. Público para os testes e para quem quiser um medidor.
class LoudnessMeter {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr std::size_t kShortBlocks = 30;    // 3 s em blocos de 100 ms
    static constexpr std::size_t kMomentaryBlocks = 4;  // 400 ms
    static constexpr double kSilenceLufs = -70.0;

    void prepare(double sampleRate, std::size_t channels);
    void reset();
    // Uma amostra de cada canal. Devolve true quando fechou um bloco de 100 ms.
    bool tick(const double* frame);

    // Sem som medido ainda: kSilenceLufs.
    double momentaryLufs() const { return momentary_; }
    double shortTermLufs() const { return shortTerm_; }
    // Já tem pelo menos 400 ms medidos?
    bool ready() const { return filled_ >= kMomentaryBlocks; }

    // Filtros da ponderação K na taxa dada (para testes).
    static void kWeighting(double sampleRate, BiquadCoeffs& shelf, BiquadCoeffs& highPass);

private:
    std::size_t channels_ = 2;
    BiquadCoeffs shelf_, hp_;
    std::array<BiquadState, kMaxChannels> shelfState_{}, hpState_{};
    std::size_t blockLen_ = 4800, blockPos_ = 0;
    double blockSum_ = 0.0;
    std::array<double, kShortBlocks> blocks_{};  // média quadrática (somada nos canais) de cada bloco
    std::size_t head_ = 0, filled_ = 0;
    double momentary_ = kSilenceLufs, shortTerm_ = kSilenceLufs;
};

class Leveler {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr double kMaxCutDb = 12.0;
    static constexpr double kGateBelowTargetDb = 30.0;
    // No modo "Entre músicas": quanto a momentânea pode passar a curta antes de mandar.
    static constexpr double kJumpLu = 3.0;
    // Se a saída ficaria mais que isto acima do alvo, desce 3x mais rápido.
    static constexpr double kScareLu = 10.0;

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const LevelerParams& params, std::size_t rampSamples);
    void reset();

    void tick(double* frame);

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }
    // Ganho aplicado agora, em dB (já com o liga/desliga).
    double gainDb() const { return gainDb_ * mix_.current; }
    // Volume medido na entrada (na janela escolhida), em LUFS. -70 = silêncio/sem medida.
    double loudnessLufs() const { return loudness_; }

private:
    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    Ramp mix_;
    double targetDb_ = -16.0, maxGainDb_ = 12.0;
    double upStep_ = 0.0, downStep_ = 0.0;  // dB por amostra
    LevelerWindow window_ = LevelerWindow::ShortTerm;
    LoudnessMeter meter_;
    double loudness_ = LoudnessMeter::kSilenceLufs;
    double gainDb_ = 0.0;
    double gainLin_ = 1.0;
};

}  // namespace resonare
