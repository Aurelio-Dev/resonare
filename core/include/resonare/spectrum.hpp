#pragma once

// Analisador de espectro (para a tela; não muda o som).
//
// Duas partes, em threads diferentes:
//  - SpectrumTap: o thread de áudio grava as últimas amostras (estéreo) num
//    anel sem lock e sem alocação. Desligado (setActive(false)), push() só lê
//    um atômico e volta: custo zero enquanto ninguém está olhando o espectro.
//  - SpectrumAnalyzer: um thread de fundo (nunca o de áudio) copia a janela
//    mais recente do anel, faz a FFT e devolve o nível de cada faixa em dB.
//    SpectrumBallistics suaviza no tempo (sobe rápido, desce devagar) e guarda
//    os picos.
//
// Escala: potência de cada faixa de 1/N de oitava (como um RTA). Um seno de
// amplitude 1,0 lê 0 dB; ruído rosa fica plano, e música (que tem um
// espectro parecido com o rosa) também, o que deixa a leitura intuitiva.

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

#include "resonare/fft.hpp"

namespace resonare {

class SpectrumTap {
public:
    // capacityFrames: potência de 2. Precisa caber a janela da FFT com folga
    // (o dobro dela): a cópia pode ser atropelada se o áudio escrever mais
    // que capacity - janela amostras enquanto ela acontece.
    explicit SpectrumTap(std::size_t capacityFrames);

    std::size_t capacity() const { return cap_; }

    // Qualquer thread. Desligar não apaga o anel.
    void setActive(bool on) { active_.store(on, std::memory_order_relaxed); }
    bool active() const { return active_.load(std::memory_order_relaxed); }

    // Thread de áudio. Áudio intercalado; usa os dois primeiros canais (mono
    // vai igual nos dois lados). Não aloca, não trava.
    void push(const float* interleaved, std::size_t frames, std::size_t channels) noexcept;

    // Thread do analisador. Copia as últimas `frames` amostras de cada lado.
    // Devolve o total de amostras já gravadas (para saber se chegou coisa
    // nova), ou 0 se ainda não há o bastante ou se o áudio atropelou a cópia.
    std::uint64_t copyLatest(float* left, float* right, std::size_t frames) const;

    // Total de amostras gravadas desde a criação.
    std::uint64_t written() const { return written_.load(std::memory_order_acquire); }

private:
    std::size_t cap_, mask_;
    std::unique_ptr<std::atomic<float>[]> left_, right_;
    std::atomic<std::uint64_t> written_{0};
    std::atomic<bool> active_{false};
};

// Nível do sinal na janela analisada (dBFS; -120 = silêncio).
struct SpectrumLevels {
    float rmsLeftDb = -120.0f;
    float rmsRightDb = -120.0f;
    float peakLeftDb = -120.0f;
    float peakRightDb = -120.0f;
};

class SpectrumAnalyzer {
public:
    static constexpr float kFloorDb = -120.0f;

    // points: número de faixas, em escala log de minHz a maxHz (240 dá 1/24
    // de oitava). A FFT tem 8192 pontos até 50 kHz de taxa (resolução de
    // ~6 Hz a 48 kHz) e 16384 acima. Aloca tudo aqui (thread de controle).
    SpectrumAnalyzer(double sampleRate, std::size_t points, double minHz = 20.0, double maxHz = 20000.0);

    std::size_t points() const { return points_; }
    std::size_t fftSize() const { return n_; }
    // Frequência central da faixa i.
    double frequencyOf(std::size_t i) const { return centers_[i]; }

    // Tamanho de anel recomendado para os taps (potência de 2).
    std::size_t tapCapacity() const { return 2 * n_; }

    // Lê a janela mais recente do tap e escreve o nível de cada faixa em
    // outDb (points() valores). levels (opcional): nível dos últimos ~50 ms.
    // Devolve false (sem mexer em outDb) se ainda não há amostras bastantes
    // ou a leitura foi atropelada. Não aloca.
    bool analyze(const SpectrumTap& tap, float* outDb, SpectrumLevels* levels = nullptr);

    // A mesma conta sobre um sinal já copiado (n = fftSize() amostras por lado).
    void analyzeBuffers(const float* left, const float* right, float* outDb, SpectrumLevels* levels = nullptr);

private:
    struct Band {
        // Soma da potência dos bins [first, last] (faixa larga) ou, se a
        // faixa é mais estreita que um bin, interpolação entre first e first+1
        // (peso frac) vezes a largura da faixa em bins.
        std::size_t first = 0, last = 0;
        float frac = 0.0f;
        float widthBins = 1.0f;
        bool interpolate = false;
    };

    double rate_;
    std::size_t n_, points_;
    RealFft fft_;
    std::vector<float> window_, left_, right_, frame_, re_, im_, power_;
    std::vector<double> centers_;
    std::vector<Band> bands_;
    std::size_t levelFrames_;
};

// Suavização no tempo, separada do analisador para cada sinal (antes/depois)
// ter a sua. Sobe quase na hora (~15 ms), desce na velocidade escolhida e
// segura os picos por um tempo antes de deixá-los cair.
class SpectrumBallistics {
public:
    explicit SpectrumBallistics(std::size_t points);

    void reset();

    // rawDb: saída do analisador. dt: segundos desde a última chamada.
    // level/peak: points() valores cada (peak pode ser nullptr).
    void apply(const float* rawDb, double dt, double releaseDbPerSecond, float* level, float* peak);

    static constexpr double kPeakHoldSeconds = 1.5;
    static constexpr double kPeakFallDbPerSecond = 18.0;

private:
    std::vector<float> level_, peak_, peakAge_;
};

}  // namespace resonare
