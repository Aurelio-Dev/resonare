#pragma once

// Crossfeed para fone de ouvido (estilo Bauer / bs2b).
//
// No fone, cada ouvido escuta só o seu canal; em caixas de som, cada ouvido
// também escuta o canal do outro lado, um pouco mais baixo, atrasado e sem
// agudos (a cabeça faz sombra). Músicas com instrumentos totalmente de um lado
// cansam no fone por isso. O crossfeed mistura em cada canal uma cópia
// passa-baixa (1ª ordem, frequência de corte) do canal oposto, e realça um
// pouco os agudos do canal direto para o timbre continuar equilibrado.
//
// Parâmetros: frequência de corte (300 a 1000 Hz) e quanto do outro canal
// entra (1 a 15 dB de separação: menos dB = mais mistura). Os presets
// clássicos: padrão 700 Hz / 4,5 dB, Chu Moy 700 Hz / 6 dB, Jan Meier
// 650 Hz / 9,5 dB.
//
// Só para estéreo (2 canais); com outro número de canais não faz nada.
// Sem alocação. Liga/desliga é rampa; corte e nível andam com rampa e os
// coeficientes são recalculados a cada bloco de controle.

#include <array>
#include <cstddef>

#include "resonare/ramp.hpp"

namespace resonare {

struct CrossfeedParams {
    bool enabled = false;
    double cutoffHz = 700.0;  // 300 a 1000 Hz
    double feedDb = 4.5;      // 1 a 15 dB
};

class Crossfeed {
public:
    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const CrossfeedParams& params, std::size_t rampSamples);
    void reset();

    void beginBlock(std::size_t samples);
    void tick(double* frame);
    void endBlock();

    bool active() const { return mix_.current != 0.0 || mix_.moving(); }

private:
    struct Coeffs {
        double loA0 = 0.0, loB1 = 0.0;
        double hiA0 = 1.0, hiA1 = 0.0, hiB1 = 0.0;
        double gain = 1.0;
    };
    Coeffs design() const;

    double sampleRate_ = 48000.0;
    bool stereo_ = true;
    Ramp mix_, cutoff_, feed_;
    // Filtros de 1ª ordem: passa-baixa do canal cruzado e realce dos agudos do
    // canal direto. Durante uma mudança, os coeficientes andam amostra a
    // amostra até os do fim do bloco de controle.
    Coeffs c_, step_, end_;
    bool stepping_ = false;
    std::array<double, 2> lo_{}, hi_{}, prev_{};
};

}  // namespace resonare
