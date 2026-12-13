// Testes mínimos do núcleo, sem framework, para rodar em qualquer CI.
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <memory>
#include <new>
#include <random>
#include <thread>
#include <vector>

#include "resonare/engine.hpp"
#include "resonare/resonare.h"
#include "resonare/triple_buffer.hpp"

// Conta alocações para provar que process()/set*() não alocam.
static std::atomic<long> gAllocations{0};
void* operator new(std::size_t n) {
    gAllocations.fetch_add(1, std::memory_order_relaxed);
    if (void* p = std::malloc(n ? n : 1)) return p;
    throw std::bad_alloc();
}
void* operator new[](std::size_t n) { return operator new(n); }
void* operator new(std::size_t n, const std::nothrow_t&) noexcept {
    gAllocations.fetch_add(1, std::memory_order_relaxed);
    return std::malloc(n ? n : 1);
}
void* operator new[](std::size_t n, const std::nothrow_t& t) noexcept { return operator new(n, t); }
void operator delete(void* p) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete(void* p, std::size_t) noexcept { std::free(p); }
void operator delete[](void* p, std::size_t) noexcept { std::free(p); }

namespace {

int failures = 0;

void check(bool ok, const char* what) {
    std::printf("%s %s\n", ok ? "[ok]  " : "[FALHA]", what);
    if (!ok) ++failures;
}

constexpr double kPi = 3.14159265358979323846;
constexpr double kRate = 48000.0;

// Gera um seno estéreo, processa e mede o pico do canal esquerdo depois do transiente.
double peakAfter(resonare::Engine& engine, double freq) {
    const std::size_t frames = 48000;
    std::vector<float> buf(frames * 2);
    for (std::size_t i = 0; i < frames; ++i) {
        const float s = static_cast<float>(0.25 * std::sin(2 * kPi * freq * i / kRate));
        buf[2 * i] = s;
        buf[2 * i + 1] = s;
    }
    engine.process(buf.data(), frames);
    double peak = 0;
    for (std::size_t i = frames / 2; i < frames; ++i) peak = std::fmax(peak, std::fabs(buf[2 * i]));
    return peak / 0.25;
}

double toDb(double g) { return 20.0 * std::log10(g); }

// Sinal de teste: seno de 500 Hz, sem nada nos agudos.
struct SineSource {
    double freq = 500.0, amp = 0.3;
    std::size_t n = 0;
    void fill(float* buf, std::size_t frames, std::size_t channels) {
        for (std::size_t i = 0; i < frames; ++i, ++n) {
            const float s = static_cast<float>(amp * std::sin(2 * kPi * freq * static_cast<double>(n) / kRate));
            for (std::size_t c = 0; c < channels; ++c) buf[i * channels + c] = s;
        }
    }
};

// Detector de estalo: passa-alta Butterworth de 8ª ordem em 10 kHz no canal
// esquerdo. Um seno de 500 Hz limpo some aqui; um estalo é banda larga e aparece.
struct ClickDetector {
    resonare::Biquad hp[4];
    double peak = 0.0;
    std::size_t warmup = 4096;
    ClickDetector() {
        const double qs[4] = {0.5098, 0.6013, 0.9000, 2.5629};
        for (int i = 0; i < 4; ++i) hp[i].configure({resonare::FilterType::HighPass, 10000.0, 0.0, qs[i]}, kRate);
    }
    void feed(const float* buf, std::size_t frames, std::size_t channels) {
        for (std::size_t i = 0; i < frames; ++i) {
            float y = buf[i * channels];
            for (auto& f : hp) y = f.process(y);
            if (warmup > 0) {
                --warmup;
                continue;
            }
            peak = std::fmax(peak, std::fabs(y));
        }
    }
};

// Roda o seno, aplica `change` no meio e devolve o pico do detector de estalo.
template <typename Change>
double clickPeak(resonare::Engine& e, Change change) {
    SineSource src;
    ClickDetector det;
    std::vector<float> buf(240 * 2);  // blocos de 5 ms
    for (int block = 0; block < 200; ++block) {
        if (block == 100) change(e);
        src.fill(buf.data(), 240, 2);
        e.process(buf.data(), 240);
        det.feed(buf.data(), 240, 2);
    }
    return det.peak;
}

}  // namespace

int main() {
    {
        resonare::Engine e(kRate, 2);
        check(std::fabs(toDb(peakAfter(e, 1000))) < 0.05, "sem bandas: sinal inalterado");
    }
    {
        resonare::Engine e(kRate, 2);
        e.setBands({{resonare::FilterType::Peaking, 1000, 6.0, 1.0}});
        const double db = toDb(peakAfter(e, 1000));
        check(std::fabs(db - 6.0) < 0.2, "peaking +6 dB em 1 kHz: ganho ~6 dB na frequência central");
    }
    {
        resonare::Engine e(kRate, 2);
        e.setBands({{resonare::FilterType::Peaking, 1000, 6.0, 1.0}});
        check(std::fabs(toDb(peakAfter(e, 50))) < 0.5, "peaking em 1 kHz: 50 Hz quase intocado");
    }
    {
        resonare::Engine e(kRate, 2);
        e.setPreampDb(-6.0);
        check(std::fabs(toDb(peakAfter(e, 1000)) + 6.0) < 0.05, "pré-amplificação -6 dB");
    }
    {
        resonare::Engine e(kRate, 2);
        e.setBands({{resonare::FilterType::LowShelf, 100, 8.0, 0.7071}});
        check(std::fabs(toDb(peakAfter(e, 30)) - 8.0) < 0.5, "low shelf +8 dB: graves reforçados");
    }
    {
        check(resonare_create(0.0, 2) == nullptr, "API C rejeita taxa de amostragem inválida");
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_band band{RESONARE_FILTER_HIGH_PASS, 200.0, 0.0, 0.7071};
        resonare_set_bands(h, &band, 1);
        float frame[2] = {0.5f, 0.5f};
        resonare_process(h, frame, 1);
        check(h != nullptr && frame[0] < 0.5f, "API C cria, configura e processa");
        resonare_destroy(h);
    }

    // --- Troca de parâmetros sem estalos ---
    const resonare::BiquadParams flat200{resonare::FilterType::Peaking, 500, 0.0, 1.0};
    const resonare::BiquadParams boost200{resonare::FilterType::Peaking, 500, 12.0, 1.0};
    {
        auto run = [&](double smoothingMs) {
            resonare::Engine e(kRate, 2);
            e.setSmoothingMs(smoothingMs);
            e.setBands(&flat200, 1);
            return clickPeak(e, [&](resonare::Engine& en) { en.setBands(&boost200, 1); });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        banda 0 -> +12 dB: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(hard > 5e-5, "detector enxerga o estalo da troca instantânea de ganho");
        check(soft < hard / 50.0 && soft < 1e-5, "troca de ganho da banda sem estalo");
    }
    {
        auto run = [&](double smoothingMs) {
            resonare::Engine e(kRate, 2);
            e.setSmoothingMs(smoothingMs);
            return clickPeak(e, [&](resonare::Engine& en) { en.setPreampDb(-12.0); });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        pré-amp 0 -> -12 dB: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 100.0 && soft < 1e-4, "troca de pré-amplificação sem estalo");
    }
    {
        auto run = [&](double smoothingMs) {
            resonare::Engine e(kRate, 2);
            e.setSmoothingMs(smoothingMs);
            e.setBands(&boost200, 1);
            return clickPeak(e, [&](resonare::Engine& en) { en.setEnabled(false); });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        desligar efeito: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 100.0 && soft < 1e-4, "liga/desliga sem estalo");
    }
    {
        auto run = [&](double smoothingMs) {
            resonare::Engine e(kRate, 2);
            e.setSmoothingMs(smoothingMs);
            e.setBands(&boost200, 1);
            const resonare::BiquadParams lp{resonare::FilterType::LowPass, 800, 0.0, 0.7071};
            return clickPeak(e, [&](resonare::Engine& en) { en.setBands(&lp, 1); });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        troca de tipo (peaking -> passa-baixa): estalo %.2e sem rampa, %.2e com rampa\n", hard,
                    soft);
        check(soft < hard / 20.0 && soft < 2e-4, "troca de tipo de filtro (crossfade) sem estalo");
    }
    {
        resonare::Engine e(kRate, 2);
        const resonare::BiquadParams many[3] = {
            {resonare::FilterType::LowShelf, 80, 6.0, 0.7071},
            {resonare::FilterType::Peaking, 1000, -3.0, 1.0},
            {resonare::FilterType::HighShelf, 10000, 4.0, 0.7071}};
        const double soft = clickPeak(e, [&](resonare::Engine& en) { en.setBands(many, 3); });
        check(soft < 2e-4, "mudar o número de bandas (crossfade) sem estalo");
    }
    {
        // Depois da rampa, o ganho chega exatamente ao valor pedido.
        resonare::Engine e(kRate, 2);
        e.setBands({{resonare::FilterType::Peaking, 1000, 0.0, 1.0}});
        peakAfter(e, 1000);
        e.setBands({{resonare::FilterType::Peaking, 1000, 6.0, 1.0}});
        check(std::fabs(toDb(peakAfter(e, 1000)) - 6.0) < 0.2, "rampa chega ao ganho final");
        e.setEnabled(false);
        check(std::fabs(toDb(peakAfter(e, 1000))) < 0.01, "desligado: som original");
        e.setEnabled(true);
        check(std::fabs(toDb(peakAfter(e, 1000)) - 6.0) < 0.2, "religado: EQ volta");
    }
    {
        // Mexer o slider sem parar (como o dedo na tela) não pode gerar estalo.
        resonare::Engine e(kRate, 2);
        e.setBands(&flat200, 1);
        SineSource src;
        ClickDetector det;
        std::vector<float> buf(240 * 2);
        for (int block = 0; block < 400; ++block) {
            if (block >= 50 && block < 350) {
                resonare::BiquadParams p = flat200;
                p.gainDb = 12.0 * std::sin(block * 0.05);
                e.setBands(&p, 1);
            }
            src.fill(buf.data(), 240, 2);
            e.process(buf.data(), 240);
            det.feed(buf.data(), 240, 2);
        }
        std::printf("        slider em movimento contínuo: estalo %.2e\n", det.peak);
        check(det.peak < 1e-5, "slider em movimento contínuo sem estalo");
    }

    // --- Sem alocação ---
    {
        resonare::Engine e(kRate, 2);
        std::vector<float> buf(480 * 2, 0.1f);
        resonare::BiquadParams bands[resonare::kMaxBands];
        for (std::size_t i = 0; i < resonare::kMaxBands; ++i) {
            bands[i] = {resonare::FilterType::Peaking, 50.0 * (i + 1), 3.0, 1.0};
        }
        e.process(buf.data(), 480);
        const long before = gAllocations.load();
        for (int k = 0; k < 50; ++k) {
            bands[k % resonare::kMaxBands].gainDb = (k % 7) - 3.0;
            if (k == 20) bands[3].type = resonare::FilterType::LowPass;
            e.setBands(bands, 10 + (k % 5));
            e.setPreampDb(-0.1 * k);
            e.setEnabled(k % 9 != 0);
            e.process(buf.data(), 480);
        }
        e.reset();
        check(gAllocations.load() == before, "process() e set*() não alocam memória");
    }

    // --- Buffer triplo e threads ---
    {
        struct Snapshot {
            std::uint64_t values[16];
        };
        auto tb = std::make_unique<resonare::TripleBuffer<Snapshot>>();
        std::atomic<bool> stop{false};
        std::thread producer([&] {
            for (std::uint64_t v = 1; v < 200000; ++v) {
                Snapshot& s = tb->writeBuffer();
                for (auto& x : s.values) x = v;
                tb->publish();
            }
            stop = true;
        });
        bool torn = false, backwards = false;
        std::uint64_t last = 0, reads = 0;
        while (!stop.load() || tb->consume()) {
            if (!tb->consume()) continue;
            const Snapshot& s = tb->readBuffer();
            for (auto x : s.values) torn = torn || x != s.values[0];
            backwards = backwards || s.values[0] < last;
            last = s.values[0];
            ++reads;
        }
        producer.join();
        tb->consume();
        last = std::max<std::uint64_t>(last, tb->readBuffer().values[0]);
        check(!torn && !backwards && reads > 0, "buffer triplo: leituras inteiras e em ordem");
        check(last == 199999, "buffer triplo: consumidor recebe a última versão");
    }
    {
        // Interface mexendo nos parâmetros enquanto o áudio processa.
        resonare::Engine e(kRate, 2);
        std::atomic<bool> stop{false};
        std::thread ui([&] {
            std::mt19937 rng(42);
            std::uniform_real_distribution<double> gain(-12.0, 12.0);
            resonare::BiquadParams bands[5];
            const double freqs[5] = {60, 230, 910, 3600, 14000};
            while (!stop.load()) {
                for (int i = 0; i < 5; ++i) bands[i] = {resonare::FilterType::Peaking, freqs[i], gain(rng), 1.0};
                e.setBands(bands, 5);
                e.setPreampDb(gain(rng) / 2);
                e.setEnabled(rng() % 10 != 0);
            }
        });
        SineSource src;
        std::vector<float> buf(960 * 2);
        bool finite = true;
        for (int block = 0; block < 1000; ++block) {
            src.fill(buf.data(), 960, 2);
            e.process(buf.data(), 960);
            for (float x : buf) finite = finite && std::isfinite(x) && std::fabs(x) < 10.0f;
        }
        stop = true;
        ui.join();
        check(finite, "parâmetros trocados de outro thread durante process(): saída sempre válida");
    }

    std::printf("%s\n", failures == 0 ? "Todos os testes passaram." : "Há testes falhando.");
    return failures == 0 ? 0 : 1;
}
