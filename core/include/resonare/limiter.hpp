#pragma once

// Limitador final com antecipação (lookahead) de 1,5 ms.
//
// Garante que nenhuma amostra passe do teto (com o limitador ligado e os
// parâmetros parados): o ganho necessário de cada amostra é visto 1,5 ms
// antes dela sair. O ganho é o mínimo numa janela do tamanho da antecipação,
// suavizado por uma média móvel da mesma largura (ataque sem estalo) e com
// soltura exponencial (release).
//
// "Ganho" (drive) empurra o sinal contra o teto: é o maximizador.
//
// A antecipação é uma latência fixa de 1,5 ms que existe sempre, mesmo com o
// limitador desligado, para que ligar/desligar não pule no tempo.
//
// Tudo em arrays fixos: nenhuma alocação.

#include <array>
#include <cstddef>
#include <cstdint>

#include "resonare/ramp.hpp"

namespace resonare {

struct LimiterParams {
    bool enabled = false;
    double driveDb = 0.0;     // 0 a 24 dB
    double ceilingDb = -1.0;  // -24 a 0 dBFS
    double releaseMs = 60.0;  // 1 a 2000 ms
};

class Limiter {
public:
    static constexpr std::size_t kMaxChannels = 8;
    static constexpr std::size_t kMaxWindow = 1024;  // potência de 2
    static constexpr double kLookaheadMs = 1.5;

    void prepare(double sampleRate, std::size_t channels);
    // Thread de áudio. rampSamples = 0 troca na hora.
    void setTarget(const LimiterParams& params, std::size_t rampSamples);
    void reset();

    // Processa um quadro no lugar. mix (0..1) escala o efeito inteiro:
    // 0 = só o atraso fixo, sem ganho nem limitação.
    void tick(double* frame, double mix);

    std::size_t latencyFrames() const { return window_ - 1; }
    // Menor ganho aplicado desde a última chamada (1 = sem redução).
    double takeMinGain() {
        const double g = minGain_;
        minGain_ = 1.0;
        return g;
    }

private:
    double held(double g);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;
    std::size_t window_ = 1;  // antecipação + 1, em amostras
    Ramp enabled_, drive_, ceiling_;
    double releaseCoef_ = 1.0;

    std::array<float, kMaxWindow * kMaxChannels> delay_{};
    std::size_t delayPos_ = 0;

    // Mínimo deslizante (fila monotônica em anel).
    std::array<float, kMaxWindow> minVal_{};
    std::array<std::uint64_t, kMaxWindow> minIdx_{};
    std::size_t minHead_ = 0, minTail_ = 0;
    std::uint64_t n_ = 0;

    // Média móvel.
    std::array<double, kMaxWindow> box_{};
    std::size_t boxPos_ = 0;
    double boxSum_ = 0.0;

    double release_ = 1.0;
    double minGain_ = 1.0;
};

}  // namespace resonare
