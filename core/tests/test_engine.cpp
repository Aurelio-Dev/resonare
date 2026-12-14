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
#include <tuple>
#include <utility>
#include <vector>

#include "resonare/engine.hpp"
#include "resonare/resonare.h"
#include "resonare/spectrum.hpp"
#include "resonare/triple_buffer.hpp"

// Os motores dos testes ficam no heap (std::make_unique): cada um tem ~160 KB
// e, com os sanitizers (que não reaproveitam a pilha entre blocos), as funções
// com muitos motores estouravam a pilha padrão.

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

// Pico de cada canal (esquerda, direita) depois de 1 s de seno igual nos dois.
std::pair<double, double> peakLR(resonare::Engine& engine, double freq) {
    const std::size_t frames = 48000;
    std::vector<float> buf(frames * 2);
    for (std::size_t i = 0; i < frames; ++i) {
        const float s = static_cast<float>(0.25 * std::sin(2 * kPi * freq * i / kRate));
        buf[2 * i] = s;
        buf[2 * i + 1] = s;
    }
    engine.process(buf.data(), frames);
    double l = 0, r = 0;
    for (std::size_t i = frames / 2; i < frames; ++i) {
        l = std::fmax(l, std::fabs(buf[2 * i]));
        r = std::fmax(r, std::fabs(buf[2 * i + 1]));
    }
    return {l / 0.25, r / 0.25};
}

double DynamicEq_gain(const resonare::DynamicBand& b, double levelDb) {
    return resonare::DynamicEq::gainForLevel(b, levelDb);
}

// Ganho (dB) de uma cadeia de biquads em f, calculado dos coeficientes.
double cascadeDb(const std::vector<resonare::BiquadParams>& bands, double f) {
    double db = 0;
    const double w = 2 * kPi * f / kRate;
    for (const auto& b : bands) {
        const auto c = resonare::BiquadCoeffs::design(b, kRate);
        const double nr = c.b0 + c.b1 * std::cos(w) + c.b2 * std::cos(2 * w);
        const double ni = -(c.b1 * std::sin(w) + c.b2 * std::sin(2 * w));
        const double dr = 1 + c.a1 * std::cos(w) + c.a2 * std::cos(2 * w);
        const double di = -(c.a1 * std::sin(w) + c.a2 * std::sin(2 * w));
        db += 10 * std::log10((nr * nr + ni * ni) / (dr * dr + di * di));
    }
    return db;
}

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

// Como peakAfter, mas mede o valor RMS (não depende da fase das amostras, que
// muda quando um filtro passa-tudo mexe na fase de agudos).
double rmsAfter(resonare::Engine& engine, double freq) {
    const std::size_t frames = 48000;
    std::vector<float> buf(frames * 2);
    for (std::size_t i = 0; i < frames; ++i) {
        const float s = static_cast<float>(0.25 * std::sin(2 * kPi * freq * i / kRate));
        buf[2 * i] = s;
        buf[2 * i + 1] = s;
    }
    engine.process(buf.data(), frames);
    double sum = 0;
    for (std::size_t i = frames / 2; i < frames; ++i) sum += double(buf[2 * i]) * buf[2 * i];
    return std::sqrt(sum / (frames / 2)) / (0.25 / std::sqrt(2.0));
}

// Seno com amplitudes diferentes em cada canal; devolve a amplitude (linear) de
// L e R na segunda metade (depois do transiente), medida pelo RMS.
std::pair<double, double> stereoPeak(resonare::Engine& e, double freq, double ampL, double ampR,
                                     std::size_t frames = 48000) {
    std::vector<float> buf(frames * 2);
    for (std::size_t i = 0; i < frames; ++i) {
        const double s = std::sin(2 * kPi * freq * static_cast<double>(i) / kRate);
        buf[2 * i] = static_cast<float>(ampL * s);
        buf[2 * i + 1] = static_cast<float>(ampR * s);
    }
    e.process(buf.data(), frames);
    double l = 0, r = 0;
    for (std::size_t i = frames / 2; i < frames; ++i) {
        l += double(buf[2 * i]) * buf[2 * i];
        r += double(buf[2 * i + 1]) * buf[2 * i + 1];
    }
    const double n = static_cast<double>(frames / 2);
    return {std::sqrt(2.0 * l / n), std::sqrt(2.0 * r / n)};
}

}  // namespace

namespace {

// Amplitude da componente em `freq` (Goertzel) no canal `ch` dos quadros [from, to).
double toneAmp(const std::vector<float>& buf, std::size_t channels, std::size_t ch, std::size_t from,
               std::size_t to, double freq) {
    const double w = 2 * kPi * freq / kRate;
    double re = 0, im = 0;
    for (std::size_t i = from; i < to; ++i) {
        const double x = buf[i * channels + ch];
        re += x * std::cos(w * static_cast<double>(i));
        im -= x * std::sin(w * static_cast<double>(i));
    }
    return 2.0 * std::sqrt(re * re + im * im) / static_cast<double>(to - from);
}

// Seno estéreo (amplitudes por canal), processado em blocos de 480; devolve o buffer.
std::vector<float> runSine(resonare::Engine& e, double freq, double ampL, double ampR, std::size_t frames = 48000) {
    std::vector<float> buf(frames * 2);
    for (std::size_t i = 0; i < frames; ++i) {
        const double s = std::sin(2 * kPi * freq * static_cast<double>(i) / kRate);
        buf[2 * i] = static_cast<float>(ampL * s);
        buf[2 * i + 1] = static_cast<float>(ampR * s);
    }
    for (std::size_t done = 0; done < frames; done += 480) e.process(buf.data() + 2 * done, std::min<std::size_t>(480, frames - done));
    return buf;
}

}  // namespace

// Imagem estéreo, grave psicoacústico e EQ dinâmico (v2).
void testStereoPsychoDynamic() {
    using resonare::DynamicBand;
    using resonare::DynamicBandType;
    // ---------------------------------------------------------- imagem estéreo
    auto imaging = [](double lw, double mw, double hw) {
        resonare::StereoImageParams p;
        p.enabled = true;
        p.lowWidth = lw;
        p.midWidth = mw;
        p.highWidth = hw;
        return p;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setStereoImage(imaging(1, 1, 1));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        check(std::fabs(toDb(l / 0.3)) < 0.05 && std::fabs(toDb(r / 0.1)) < 0.05,
              "imagem estéreo em 100%: volume de cada canal igual ao original");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setStereoImage(imaging(0, 0, 0));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        check(std::fabs(l - 0.2) < 0.003 && std::fabs(r - 0.2) < 0.003, "imagem estéreo em 0%: vira mono (média dos canais)");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setStereoImage(imaging(2, 2, 2));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        std::printf("        largura 200%%: L %.3f R %.3f (entrada 0,3 / 0,1)\n", l, r);
        check(std::fabs(l - 0.4) < 0.004 && r < 0.004, "imagem estéreo em 200%: lados com o dobro");
        const auto [ml, mr] = stereoPeak(e, 1000, 0.25, 0.25);
        check(std::fabs(ml - 0.25) < 0.002 && std::fabs(mr - 0.25) < 0.002, "imagem estéreo: som mono (centro) não muda");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setStereoImage(imaging(0, 1, 1.5));
        const auto [l1, r1] = stereoPeak(e, 50, 0.3, 0.1);
        const auto [l2, r2] = stereoPeak(e, 1000, 0.3, 0.1);
        const auto [l3, r3] = stereoPeak(e, 12000, 0.3, 0.1);
        std::printf("        graves 0%% / médios 100%% / agudos 150%%: 50 Hz %.3f|%.3f, 1 kHz %.3f|%.3f, 12 kHz %.3f|%.3f\n",
                    l1, r1, l2, r2, l3, r3);
        check(std::fabs(l1 - r1) < 0.01, "imagem estéreo: graves em 0% ficam no centro");
        check(std::fabs(l2 - 0.3) < 0.01 && std::fabs(r2 - 0.1) < 0.01, "imagem estéreo: médios em 100% intactos");
        check(std::fabs(l3 - 0.35) < 0.01 && std::fabs(r3 - 0.05) < 0.01, "imagem estéreo: agudos em 150%");
    }
    {
        // Ligar e mudar a largura no meio da música, sem estalo (seno mono: só o passa-tudo muda).
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const double on = clickPeak(e, [&](resonare::Engine& en) { en.setStereoImage(imaging(0, 1.8, 2)); });
        std::printf("        ligar a imagem estéreo: estalo %.2e\n", on);
        check(on < 1e-4, "ligar a imagem estéreo sem estalo");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        runSine(e, 500, 0.3, 0.3, 96000);
        const float mono = e.stereoCorrelation();
        runSine(e, 500, 0.3, -0.3, 96000);
        const float inverted = e.stereoCorrelation();
        // Canais sem relação: ruídos independentes.
        std::mt19937 rng(7);
        std::normal_distribution<float> n(0.0f, 0.1f);
        std::vector<float> buf(96000 * 2);
        for (auto& v : buf) v = n(rng);
        e.process(buf.data(), 96000);
        const float wide = e.stereoCorrelation();
        std::printf("        correlação: mono %.2f, invertido %.2f, independentes %.2f\n", mono, inverted, wide);
        check(mono > 0.99f && inverted < -0.99f && std::fabs(wide) < 0.1f, "medidor de correlação estéreo");
    }

    // ------------------------------------------------------- grave psicoacústico
    auto psycho = [](double cutoff, double intensity, int order, double original) {
        resonare::PsychoBassParams p;
        p.enabled = true;
        p.cutoffHz = cutoff;
        p.intensity = intensity;
        p.harmonics = order;
        p.originalLevel = original;
        return p;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setPsychoBass(psycho(100, 1.0, 3, 1.0));
        const auto buf = runSine(e, 50, 0.25, 0.25);
        const double f1 = toneAmp(buf, 2, 0, 24000, 48000, 50);
        const double h2 = toneAmp(buf, 2, 0, 24000, 48000, 100);
        const double h3 = toneAmp(buf, 2, 0, 24000, 48000, 150);
        const double h4 = toneAmp(buf, 2, 0, 24000, 48000, 200);
        std::printf("        grave psicoacústico (50 Hz, ordem 3): fundamental %.3f, 2º %.3f, 3º %.3f, 4º %.4f\n", f1, h2, h3, h4);
        check(std::fabs(f1 - 0.25) < 0.01, "grave psicoacústico: grave original continua (nível 100%)");
        check(h2 > 0.08 && h3 > 0.03, "grave psicoacústico: gera o 2º e o 3º harmônicos");
        check(h4 < h3 * 0.3, "grave psicoacústico: ordem 3 não gera o 4º harmônico");

        auto qPtr = std::make_unique<resonare::Engine>(kRate, 2);

        resonare::Engine& q = *qPtr;
        q.setPsychoBass(psycho(100, 1.0, 3, 1.0));
        const auto quiet = runSine(q, 50, 0.025, 0.025);
        const double h2q = toneAmp(quiet, 2, 0, 24000, 48000, 100);
        std::printf("        10x mais baixo: 2º harmônico %.4f (proporção %.1f)\n", h2q, h2 / h2q);
        check(std::fabs(h2 / h2q - 10.0) < 1.0, "grave psicoacústico: harmônicos acompanham o volume do grave (linear)");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setPsychoBass(psycho(120, 0.6, 2, 0.0));
        const auto buf = runSine(e, 50, 0.25, 0.25);
        const double f1 = toneAmp(buf, 2, 0, 24000, 48000, 50);
        const double h2 = toneAmp(buf, 2, 0, 24000, 48000, 100);
        const double h3 = toneAmp(buf, 2, 0, 24000, 48000, 150);
        std::printf("        nível original 0%%, ordem 2: fundamental %.4f, 2º %.3f, 3º %.4f\n", f1, h2, h3);
        check(f1 < 0.25 * 0.1, "grave psicoacústico: nível original 0% tira o grave de verdade");
        check(h2 > 0.05 && h3 < h2 * 0.1, "grave psicoacústico: ordem 2 gera só a oitava");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setPsychoBass(psycho(100, 1.0, 5, 1.0));
        check(std::fabs(toDb(rmsAfter(e, 2000))) < 0.05, "grave psicoacústico: agudos intactos");
        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        const double on = clickPeak(c, [&](resonare::Engine& en) { en.setPsychoBass(psycho(150, 1.0, 4, 0.5)); });
        std::printf("        ligar o grave psicoacústico: estalo %.2e\n", on);
        check(on < 1e-4, "ligar o grave psicoacústico sem estalo");
    }

    // ------------------------------------------------------------- EQ dinâmico
    {
        DynamicBand b;
        b.thresholdDb = -20;
        b.rangeDb = -6;
        check(DynamicEq_gain(b, -30) == 0.0 && std::fabs(DynamicEq_gain(b, -10) + 6.0) < 1e-9 &&
                  std::fabs(DynamicEq_gain(b, -17) + 2.0) < 1e-9 && std::fabs(DynamicEq_gain(b, -20) + 0.5 * 2.0 / 3.0 * 0.75 * 2.0) < 1e-9,
              "EQ dinâmico: curva de ganho (limiar, joelho, razão 3:1, faixa)");
        b.below = true;
        b.rangeDb = 6;
        check(std::fabs(DynamicEq_gain(b, -40) - 6.0) < 1e-9 && DynamicEq_gain(b, -10) == 0.0,
              "EQ dinâmico: modo abaixo do limiar reforça o som baixo");
    }
    auto dyn = [](std::initializer_list<DynamicBand> bands) {
        resonare::DynamicEqParams p;
        p.enabled = true;
        for (const auto& b : bands) p.bands[p.bandCount++] = b;
        return p;
    };
    auto band = [](DynamicBandType t, double f, double q, double thr, double range, bool below = false) {
        DynamicBand b;
        b.type = t;
        b.frequencyHz = f;
        b.q = q;
        b.thresholdDb = thr;
        b.rangeDb = range;
        b.attackMs = 5;
        b.releaseMs = 100;
        b.below = below;
        return b;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDynamicEq(dyn({band(DynamicBandType::Peak, 1000, 1.0, -30, -6)}));
        const double loud = toDb(rmsAfter(e, 1000));
        const double meter = e.dynamicEqGainDb(0);
        auto qPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& q = *qPtr;
        q.setDynamicEq(dyn({band(DynamicBandType::Peak, 1000, 1.0, -30, -6)}));
        const auto quiet = runSine(q, 1000, 0.01, 0.01);
        const double quietDb = toDb(toneAmp(quiet, 2, 0, 24000, 48000, 1000) / 0.01);
        std::printf("        sino 1 kHz, limiar -30, faixa -6: forte %.2f dB (medidor %.2f), fraco %.2f dB\n", loud, meter, quietDb);
        check(std::fabs(loud + 6.0) < 0.3 && std::fabs(meter + 6.0) < 0.3, "EQ dinâmico: som forte na faixa é cortado até a faixa");
        check(std::fabs(quietDb) < 0.1, "EQ dinâmico: som fraco passa intacto");
    }
    {
        // A banda age só na sua faixa: grave junto de um 1 kHz forte não muda.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDynamicEq(dyn({band(DynamicBandType::Peak, 1000, 2.0, -30, -9)}));
        std::vector<float> buf(48000 * 2);
        for (std::size_t i = 0; i < 48000; ++i) {
            const double t = static_cast<double>(i) / kRate;
            buf[2 * i] = buf[2 * i + 1] = static_cast<float>(0.3 * std::sin(2 * kPi * 1000 * t) + 0.2 * std::sin(2 * kPi * 100 * t));
        }
        for (std::size_t d = 0; d < 48000; d += 480) e.process(buf.data() + 2 * d, 480);
        const double a1k = toneAmp(buf, 2, 0, 24000, 48000, 1000), a100 = toneAmp(buf, 2, 0, 24000, 48000, 100);
        std::printf("        1 kHz forte + 100 Hz: 1 kHz %.2f dB, 100 Hz %.2f dB\n", toDb(a1k / 0.3), toDb(a100 / 0.2));
        check(toDb(a1k / 0.3) < -8.0 && std::fabs(toDb(a100 / 0.2)) < 0.3, "EQ dinâmico: corta só a faixa da banda");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDynamicEq(dyn({band(DynamicBandType::LowShelf, 150, 0.7, -30, 6, true)}));
        const auto quiet = runSine(e, 40, 0.005, 0.005);
        const double quietDb = toDb(toneAmp(quiet, 2, 0, 24000, 48000, 40) / 0.005);
        const double loudDb = toDb(rmsAfter(e, 40));
        auto hPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& h = *hPtr;
        h.setDynamicEq(dyn({band(DynamicBandType::HighShelf, 5000, 0.7, -30, -8)}));
        const double hiDb = toDb(rmsAfter(h, 12000));
        std::printf("        prateleira de graves abaixo de -30: fraco %+.2f dB, forte %+.2f dB; agudos forte %+.2f dB\n",
                    quietDb, loudDb, hiDb);
        check(quietDb > 5.0 && std::fabs(loudDb) < 0.3, "EQ dinâmico: reforça o grave só quando a música está baixa");
        check(hiDb < -7.0, "EQ dinâmico: prateleira de agudos segura agudo forte");
    }
    {
        // Ataque: com 1 ms a banda já age em 20 ms; com 200 ms, quase nada.
        auto after20ms = [&](double attack) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            auto b = band(DynamicBandType::Peak, 1000, 1.0, -30, -12);
            b.attackMs = attack;
            e.setDynamicEq(dyn({b}));
            runSine(e, 1000, 0.3, 0.3, 960);
            return e.dynamicEqGainDb(0);
        };
        const double fast = after20ms(1.0), slow = after20ms(200.0);
        std::printf("        ganho depois de 20 ms: ataque 1 ms %.1f dB, ataque 200 ms %.1f dB\n", fast, slow);
        check(fast < -10.0 && slow > -3.0, "EQ dinâmico: ataque controla quão rápido a banda entra");
    }
    {
        // Trocar o tipo, a frequência e ligar com a banda agindo: sem estalo.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDynamicEq(dyn({band(DynamicBandType::Peak, 500, 1.0, -30, -9)}));
        const double type = clickPeak(e, [&](resonare::Engine& en) {
            en.setDynamicEq(dyn({band(DynamicBandType::LowShelf, 700, 1.0, -30, -9)}));
        });
        auto fPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& f = *fPtr;
        f.setDynamicEq(dyn({band(DynamicBandType::Peak, 500, 1.0, -30, -9)}));
        const double freq = clickPeak(f, [&](resonare::Engine& en) {
            en.setDynamicEq(dyn({band(DynamicBandType::Peak, 900, 3.0, -40, -12), band(DynamicBandType::HighShelf, 6000, 1, -40, -6)}));
        });
        auto gPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& g = *gPtr;
        const double on = clickPeak(g, [&](resonare::Engine& en) { en.setDynamicEq(dyn({band(DynamicBandType::Peak, 500, 1.0, -40, -12)})); });
        std::printf("        EQ dinâmico: estalo trocando tipo %.2e, frequência %.2e, ligando %.2e\n", type, freq, on);
        check(type < 1e-4 && freq < 1e-4 && on < 1e-4, "EQ dinâmico: mudanças sem estalo");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_set_stereo_image(h, 1, 0.0, 1.5, 1.5, 150.0, 5000.0);
        resonare_set_psycho_bass(h, 1, 90.0, 0.7, 4, 1.0);
        resonare_dynamic_band db{1, 0, 1000.0, 1.0, -40.0, -6.0, 5.0, 100.0, 0};
        resonare_set_dynamic_eq(h, 1, &db, 1);
        std::vector<float> buf(4800 * 2);
        for (std::size_t i = 0; i < 4800; ++i) {
            buf[2 * i] = static_cast<float>(0.3 * std::sin(2 * kPi * 1000 * i / kRate));
            buf[2 * i + 1] = static_cast<float>(0.1 * std::sin(2 * kPi * 1000 * i / kRate));
        }
        resonare_process(h, buf.data(), 4800);
        const float corr = resonare_stereo_correlation(h);
        check(resonare_dynamic_eq_gain_db(h, 0) < -3.0f && corr > 0.5f && corr <= 1.0f && std::isfinite(buf[0]),
              "API C: imagem estéreo, grave psicoacústico e EQ dinâmico");
        resonare_destroy(h);
    }
    {
        // Tudo ligado (8 bandas dinâmicas): folga de tempo real e sem alocação.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::DynamicEqParams p;
        p.enabled = true;
        for (std::size_t i = 0; i < resonare::DynamicEq::kMaxBands; ++i) {
            p.bands[p.bandCount++] = band(i % 3 == 0 ? DynamicBandType::Peak : (i % 3 == 1 ? DynamicBandType::LowShelf : DynamicBandType::HighShelf),
                                          60.0 * std::pow(2.0, i), 1.0, -40, i % 2 ? 6.0 : -6.0, i % 4 == 0);
        }
        e.setDynamicEq(p);
        e.setStereoImage(imaging(0.2, 1.3, 1.6));
        e.setPsychoBass(psycho(120, 0.8, 5, 0.7));
        std::vector<float> buf(480 * 2);
        std::mt19937 rng(3);
        std::uniform_real_distribution<float> u(-0.3f, 0.3f);
        for (auto& v : buf) v = u(rng);
        e.process(buf.data(), 480);
        const long before = gAllocations.load();
        const auto t0 = std::chrono::steady_clock::now();
        for (int k = 0; k < 100; ++k) {  // 1 s de áudio
            if (k % 10 == 0) {
                p.bands[k % 8].frequencyHz *= 1.1;
                p.bands[(k + 3) % 8].type = DynamicBandType::Peak;
                e.setDynamicEq(p);
                e.setStereoImage(imaging(0.1 * (k % 10), 1.0 + 0.05 * k / 10, 1.5));
                e.setPsychoBass(psycho(60 + k, 0.5, 2 + k % 4, 0.5));
            }
            for (auto& v : buf) v = u(rng);
            e.process(buf.data(), 480);
        }
        const double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("        3 efeitos novos (8 bandas dinâmicas): 1 s de áudio em %.1f ms\n", secs * 1000);
        check(gAllocations.load() == before, "efeitos novos: process() e set*() não alocam");
#ifdef NDEBUG
        // Build de debug/sanitizers é lento demais para medir tempo (fica só no log).
        check(secs < 0.25, "efeitos novos rodam em tempo real com folga");
#endif
    }
}

// EQ espacial (pacote 2 do Spatial EQ): ganho e profundidade por banda.
void testSpatialEq() {
    using resonare::SpatialBand;
    using resonare::SpatialEqParams;
    auto spatial = [](std::vector<SpatialBand> bands) {
        SpatialEqParams p;
        p.enabled = true;
        for (const auto& b : bands) p.bands[p.bandCount++] = b;
        return p;
    };
    auto band = [](double f, double q, double gain, double depth) {
        SpatialBand b;
        b.frequencyHz = f;
        b.q = q;
        b.gainDb = gain;
        b.depth = depth;
        return b;
    };
    // Correlação e RMS (L, R) de um ruído processado, na segunda metade.
    struct NoiseStats {
        double corr, rmsL, rmsR;
    };
    auto noiseStats = [](resonare::Engine& e, bool mono, std::uint32_t seed) {
        const std::size_t frames = 96000;
        std::mt19937 rng(seed);
        std::normal_distribution<float> n(0.0f, 0.1f);
        std::vector<float> buf(frames * 2);
        for (std::size_t i = 0; i < frames; ++i) {
            buf[2 * i] = n(rng);
            buf[2 * i + 1] = mono ? buf[2 * i] : n(rng);
        }
        for (std::size_t done = 0; done < frames; done += 480) e.process(buf.data() + 2 * done, 480);
        double lr = 0, ll = 0, rr = 0;
        for (std::size_t i = frames / 2; i < frames; ++i) {
            const double l = buf[2 * i], r = buf[2 * i + 1];
            lr += l * r;
            ll += l * l;
            rr += r * r;
        }
        const double cnt = static_cast<double>(frames / 2);
        return NoiseStats{lr / std::sqrt(ll * rr), std::sqrt(ll / cnt), std::sqrt(rr / cnt)};
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpatialEq(spatial({band(1000, 1, 0, 0), band(5000, 2, 0, 0)}));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        check(std::fabs(toDb(l / 0.3)) < 0.02 && std::fabs(toDb(r / 0.1)) < 0.02,
              "EQ espacial com ganho 0 e profundidade normal: som original");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpatialEq(spatial({band(1000, 1, 6, 0)}));
        const double at = toDb(peakAfter(e, 1000)), far = toDb(peakAfter(e, 60));
        check(std::fabs(at - 6.0) < 0.2 && std::fabs(far) < 0.3, "EQ espacial: ganho +6 dB na banda, 60 Hz intocado");
    }
    {
        // Perto: os lados da região caem (1 - 0,85), o meio fica.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpatialEq(spatial({band(1000, 1, 0, -1)}));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        std::printf("        perto máximo em 1 kHz: L %.4f R %.4f (entrada 0,3 / 0,1)\n", l, r);
        check(std::fabs(l - 0.215) < 0.002 && std::fabs(r - 0.185) < 0.002, "EQ espacial: perto tira os lados da região");
        const auto [ml, mr] = stereoPeak(e, 1000, 0.25, 0.25);
        check(std::fabs(ml - 0.25) < 0.001 && std::fabs(mr - 0.25) < 0.001, "EQ espacial: perto não mexe no centro");
        const auto [ll, lr] = stereoPeak(e, 60, 0.3, 0.1);
        check(std::fabs(ll - 0.3) < 0.01 && std::fabs(lr - 0.1) < 0.01, "EQ espacial: perto só age na região da banda");
    }
    {
        // Longe sem sala montada: só o som direto da região cai (1 - 0,6 = -8 dB).
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpatialEq(spatial({band(1000, 1, 0, 1)}));
        const double at = toDb(peakAfter(e, 1000));
        std::printf("        longe sem sala: %.2f dB em 1 kHz\n", at);
        check(std::fabs(at - toDb(0.4)) < 0.1, "EQ espacial: longe abaixa o som direto da região");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        check(e.setSpatialRoom(resonare::SpatialRoom::Medium) == resonare::ImpulseStatus::Ok &&
                  e.spatialRoomLength() > 4800,
              "EQ espacial: sala virtual montada");
        const auto base = noiseStats(e, true, 11);
        e.setSpatialEq(spatial({band(2000, 0.7, 0, 1)}));
        const auto far = noiseStats(e, true, 11);
        e.setSpatialEq(spatial({band(2000, 0.7, 0, 0.5)}));
        const auto half = noiseStats(e, true, 11);
        std::printf("        ruído mono, banda 2 kHz: correlação %.3f -> metade %.3f -> longe %.3f; volume %.2f dB\n",
                    base.corr, half.corr, far.corr, toDb(far.rmsL / base.rmsL));
        check(base.corr > 0.999 && half.corr < base.corr && far.corr < half.corr && far.corr < 0.9,
              "EQ espacial: longe abre o som (a correlação cai com a profundidade)");
        check(std::fabs(toDb(far.rmsL / base.rmsL)) < 3.0 && std::fabs(toDb(far.rmsR / base.rmsR)) < 3.0,
              "EQ espacial: longe mantém o volume perto do original (±3 dB)");
        // Trocar a sala com som tocando.
        check(e.setSpatialRoom(resonare::SpatialRoom::Large) == resonare::ImpulseStatus::Ok,
              "EQ espacial: trocar a sala");
        const auto large = noiseStats(e, true, 12);
        check(std::isfinite(large.corr) && large.corr < 0.95, "EQ espacial: sala grande tocando");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpatialRoom(resonare::SpatialRoom::Medium);
        const double on = clickPeak(e, [&](resonare::Engine& en) {
            en.setSpatialEq(spatial({band(500, 1, 4, -0.8), band(3000, 1, -3, 1)}));
        });
        std::printf("        ligar o EQ espacial: estalo %.2e\n", on);
        check(on < 1e-4, "ligar o EQ espacial sem estalo");
        const double move = clickPeak(e, [&](resonare::Engine& en) {
            en.setSpatialEq(spatial({band(700, 2, -2, 1), band(2500, 0.5, 3, -1)}));
        });
        std::printf("        mexer nas bandas do EQ espacial: estalo %.2e\n", move);
        check(move < 1e-4, "mexer nas bandas do EQ espacial sem estalo");
    }
    {
        // Mono: só o ganho vale, a profundidade é ignorada.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 1);
        resonare::Engine& e = *ePtr;
        e.setSpatialRoom(resonare::SpatialRoom::Medium);
        e.setSpatialEq(spatial({band(1000, 1, 6, 1)}));
        std::vector<float> buf(48000);
        for (std::size_t i = 0; i < buf.size(); ++i) buf[i] = static_cast<float>(0.25 * std::sin(2 * kPi * 1000 * i / kRate));
        e.process(buf.data(), buf.size());
        double peak = 0;
        for (std::size_t i = 24000; i < buf.size(); ++i) peak = std::fmax(peak, std::fabs(buf[i]));
        check(std::fabs(toDb(peak / 0.25) - 6.0) < 0.2, "EQ espacial em mono: só o ganho");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_spatial_band b[2] = {{1, 200.0, 1.0, 3.0, -0.5}, {1, 4000.0, 1.0, 0.0, 0.8}};
        const int st = resonare_set_spatial_room(h, 0);
        resonare_set_spatial_eq(h, 1, b, 2);
        std::vector<float> buf(4800 * 2, 0.1f);
        resonare_process(h, buf.data(), 4800);
        check(st == 0 && std::isfinite(buf[0]) && std::isfinite(buf[9599]), "API C: EQ espacial");
        resonare_destroy(h);
    }
    {
        // 6 bandas, sala grande: folga de tempo real e sem alocação.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpatialRoom(resonare::SpatialRoom::Large);
        std::vector<SpatialBand> bands;
        for (int i = 0; i < 6; ++i) bands.push_back(band(80.0 * std::pow(2.5, i), 1.0, i % 2 ? 3.0 : -2.0, i % 2 ? 0.8 : -0.6));
        auto p = spatial(bands);
        e.setSpatialEq(p);
        std::vector<float> buf(480 * 2);
        std::mt19937 rng(5);
        std::uniform_real_distribution<float> u(-0.3f, 0.3f);
        for (auto& v : buf) v = u(rng);
        e.process(buf.data(), 480);
        const long before = gAllocations.load();
        const auto t0 = std::chrono::steady_clock::now();
        for (int k = 0; k < 100; ++k) {
            if (k % 10 == 0) {
                p.bands[k % 6].frequencyHz *= 1.1;
                p.bands[(k + 1) % 6].depth = -p.bands[(k + 1) % 6].depth;
                e.setSpatialEq(p);
            }
            for (auto& v : buf) v = u(rng);
            e.process(buf.data(), 480);
        }
        const double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("        EQ espacial (6 bandas, sala grande): 1 s de áudio em %.1f ms\n", secs * 1000);
        check(gAllocations.load() == before, "EQ espacial: process() e set*() não alocam");
#ifdef NDEBUG
        check(secs < 0.25, "EQ espacial roda em tempo real com folga");
#endif
    }
}

// Testes do surround virtual (função própria, como os do convolver).
void testSurround() {
    using resonare::SurroundDesign;
    using resonare::SurroundParams;
    using resonare::SurroundSource;
    std::mt19937 rng(11);
    std::normal_distribution<float> gauss(0.0f, 0.1f);

    // Processa ruído (L, R independentes, ou só L) e devolve a energia de cada saída.
    auto run = [&](resonare::Engine& e, bool rightToo, std::size_t frames = 96000) {
        std::vector<float> buf(frames * 2);
        double inL = 0, outL = 0, outR = 0;
        for (std::size_t i = 0; i < frames; ++i) {
            buf[2 * i] = gauss(rng);
            buf[2 * i + 1] = rightToo ? gauss(rng) : 0.0f;
        }
        for (std::size_t i = frames / 2; i < frames; ++i) inL += double(buf[2 * i]) * buf[2 * i];
        for (std::size_t off = 0; off < frames; off += 960) e.process(buf.data() + off * 2, std::min<std::size_t>(960, frames - off));
        for (std::size_t i = frames / 2; i < frames; ++i) {
            outL += double(buf[2 * i]) * buf[2 * i];
            outR += double(buf[2 * i + 1]) * buf[2 * i + 1];
        }
        return std::make_tuple(inL, outL, outR);
    };

    // 1) Modo simples (modelo de cabeça), sem sala: só a caixa esquerda tocando
    //    chega mais forte no ouvido esquerdo e mais fraca (e atrasada) no direito.
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        SurroundDesign d;
        d.reverb = 0.0;
        check(e.setSurroundDesign(d) == resonare::ImpulseStatus::Ok && e.surroundLength() > 0,
              "surround: monta a IR do modelo de cabeça");
        SurroundParams sp;
        sp.enabled = true;
        e.setSurround(sp);
        const auto [in, l, r] = run(e, false);
        const double ild = 10 * std::log10(l / r);
        std::printf("        caixa esquerda sozinha: ouvido E %+.1f dB, diferença E/D %.1f dB\n", 10 * std::log10(l / in), ild);
        check(ild > 4.0 && ild < 20.0, "surround: caixa esquerda soa mais forte no ouvido esquerdo, mas chega no direito");

        // Atraso entre os ouvidos (ITD) com um impulso.
        auto e2Ptr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e2 = *e2Ptr;
        e2.setSurroundDesign(d);
        e2.setSurround(sp);
        std::vector<float> warm(4800 * 2, 0.0f);
        e2.process(warm.data(), 4800);  // passa a rampa de entrada
        std::vector<float> imp(4800 * 2, 0.0f);
        imp[0] = 1.0f;
        e2.process(imp.data(), 4800);
        std::size_t pl = 0, pr = 0;
        for (std::size_t i = 0; i < 4800; ++i) {
            if (std::fabs(imp[2 * i]) > std::fabs(imp[2 * pl])) pl = i;
            if (std::fabs(imp[2 * i + 1]) > std::fabs(imp[2 * pr + 1])) pr = i;
        }
        const double itdMs = (double(pr) - double(pl)) / kRate * 1000.0;
        std::printf("        atraso entre os ouvidos: %.2f ms\n", itdMs);
        check(itdMs > 0.15 && itdMs < 0.45, "surround: atraso entre os ouvidos de uma caixa a 30 graus (~0,25 ms)");
    }
    // 2) Estéreo comum (L e R independentes): volume parecido com o original
    //    e lados iguais; mono (L = R) continua no centro.
    {
        for (double reverb : {0.0, 0.35, 1.0}) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            SurroundDesign d;
            d.reverb = reverb;
            d.roomSize = reverb;
            e.setSurroundDesign(d);
            SurroundParams sp;
            sp.enabled = true;
            e.setSurround(sp);
            const auto [in, l, r] = run(e, true);
            const double db = 10 * std::log10(l / in), side = 10 * std::log10(l / r);
            std::printf("        sala %.2f: volume %+.2f dB, E/D %+.2f dB\n", reverb, db, side);
            check(std::fabs(db) < 3.0 && std::fabs(side) < 0.5, "surround: estéreo comum mantém o volume e o equilíbrio");
        }
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        SurroundDesign d;
        e.setSurroundDesign(d);
        SurroundParams sp;
        sp.enabled = true;
        e.setSurround(sp);
        const auto [l, r] = stereoPeak(e, 1000, 0.25, 0.25, 96000);
        std::printf("        mono 1 kHz: E %.3f D %.3f\n", l, r);
        check(std::fabs(toDb(l / r)) < 0.1, "surround: som mono continua no centro");
        // Ruído mono (voz, baixo): volume parecido com o original.
        const std::size_t frames = 96000;
        std::vector<float> buf(frames * 2);
        for (std::size_t i = 0; i < frames; ++i) buf[2 * i] = buf[2 * i + 1] = gauss(rng);
        double in = 0, out = 0;
        for (std::size_t i = frames / 2; i < frames; ++i) in += double(buf[2 * i]) * buf[2 * i];
        for (std::size_t off = 0; off < frames; off += 960) e.process(buf.data() + off * 2, 960);
        for (std::size_t i = frames / 2; i < frames; ++i) out += double(buf[2 * i]) * buf[2 * i];
        std::printf("        ruído mono: %+.2f dB\n", 10 * std::log10(out / in));
        check(std::fabs(10 * std::log10(out / in)) < 2.5, "surround: som mono com volume parecido com o original");
    }
    // 3) Fonte "HRTF" sem nenhuma carregada: avisa e passa o som como está.
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        SurroundDesign d;
        d.source = SurroundSource::Hrtf;
        check(e.setSurroundDesign(d) == resonare::ImpulseStatus::NoHrtf, "surround: HRTF de arquivo sem arquivo avisa");
        SurroundParams sp;
        sp.enabled = true;
        e.setSurround(sp);
        check(std::fabs(toDb(peakAfter(e, 1000))) < 0.05, "surround sem HRTF: som inalterado");
        // Uma "HRTF" sintética (o próprio modelo de cabeça em 72 direções) liga o efeito.
        resonare::HrtfSet set;
        set.sampleRate = 44100.0;
        set.length = 0;
        for (int az = 0; az < 360; az += 5) {
            std::vector<float> l, r;
            resonare::surround::headModelHrir(az, 0.0, 44100.0, l, r);
            set.length = l.size();
            set.azimuth.push_back(float(az));
            set.elevation.push_back(0.0f);
            set.distance.push_back(1.5f);
            set.left.insert(set.left.end(), l.begin(), l.end());
            set.right.insert(set.right.end(), r.begin(), r.end());
        }
        check(e.setSurroundHrtf(&set) == resonare::ImpulseStatus::Ok && e.surroundLength() > 0,
              "surround: HRTF carregada depois monta a IR sozinha");
        const auto [in, l, r] = run(e, false);
        check(l > 2.0 * r && std::isfinite(l), "surround: HRTF de 44,1 kHz reamostrada funciona");
        resonare::HrtfSet broken = set;
        broken.left.resize(10);
        check(e.setSurroundHrtf(&broken) == resonare::ImpulseStatus::Invalid, "surround: recusa HRTF com tamanho errado");
    }
    // 4) Sem estalo: ligar e mudar a geometria tocando.
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        SurroundDesign d;
        e.setSurroundDesign(d);
        const double on = clickPeak(e, [&](resonare::Engine& en) {
            SurroundParams sp;
            sp.enabled = true;
            en.setSurround(sp);
        });
        const double change = clickPeak(e, [&](resonare::Engine& en) {
            SurroundDesign w = d;
            w.angleDeg = 60.0;
            w.reverb = 0.8;
            en.setSurroundDesign(w);
        });
        std::printf("        ligar: estalo %.2e; mudar a sala tocando: %.2e\n", on, change);
        check(on < 1e-4 && change < 1e-4, "surround: liga e muda de sala sem estalo");
    }
    // 5) process() não aloca, e roda em tempo real com a sala grande.
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        SurroundDesign d;
        d.roomSize = 1.0;
        d.reverb = 1.0;
        const auto t0 = std::chrono::steady_clock::now();
        e.setSurroundDesign(d);
        const double prepMs = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        SurroundParams sp;
        sp.enabled = true;
        e.setSurround(sp);
        std::vector<float> buf(960 * 2);
        SineSource src;
        long allocs = 0;
        double total = 0;
#ifdef NDEBUG
        const int blocks = 500;
#else
        const int blocks = 25;
#endif
        for (int b = 0; b < blocks; ++b) {
            src.fill(buf.data(), 960, 2);
            const long before = gAllocations.load();
            const auto s = std::chrono::steady_clock::now();
            e.process(buf.data(), 960);
            total += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - s).count();
            allocs += gAllocations.load() - before;
        }
        std::printf("        sala grande: IR de %.2f s, preparo %.0f ms; %.1f s de áudio em %.0f ms\n",
                    e.surroundLength() / kRate, prepMs, blocks * 0.02, total);
        check(allocs == 0, "surround: process() não aloca");
#ifdef NDEBUG
        check(total < 1500.0, "surround: sala grande roda em tempo real com folga");
#endif
    }
    // 6) API C.
    {
        resonare_engine* h = resonare_create(kRate, 2);
        const int ok = resonare_set_surround_design(h, 0, 30.0, 2.0, 0.4, 0.35);
        const int noHrtf = resonare_set_surround_design(h, 1, 30.0, 2.0, 0.4, 0.35);
        resonare_set_surround(h, 1, 1.0, 0.0);
        float frame[2] = {0.1f, 0.1f};
        for (int i = 0; i < 100; ++i) resonare_process(h, frame, 1);
        check(ok == 0 && noHrtf == -4 && std::isfinite(frame[0]), "API C: surround");
        resonare_destroy(h);
    }
}

// Testes do convolver (função própria: os Engine dela não ficam na pilha do main).
void testConvolver() {
    // --- Convolver ---
    {
        // Convolução direta para comparar.
        auto naive = [](const std::vector<float>& x, const std::vector<float>& h, std::size_t n) {
            std::vector<double> y(n, 0.0);
            for (std::size_t i = 0; i < n; ++i) {
                double acc = 0.0;
                const std::size_t kmax = std::min(h.size(), i + 1);
                for (std::size_t k = 0; k < kmax; ++k) acc += double(h[k]) * x[i - k];
                y[i] = acc;
            }
            return y;
        };
        std::mt19937 rng(7);
        std::uniform_real_distribution<float> uni(-1.0f, 1.0f);
        auto noise = [&](std::size_t n, double decay) {
            std::vector<float> v(n);
            for (std::size_t i = 0; i < n; ++i) v[i] = static_cast<float>(uni(rng) * std::exp(-decay * double(i) / double(n)));
            return v;
        };
        auto energy = [](const std::vector<float>& v) {
            double e = 0;
            for (float s : v) e += double(s) * s;
            return e;
        };

        // 1) IR mono de 20000 amostras (passa pelo FIR direto e pelos 3 segmentos), entrada estéreo.
        {
            const std::size_t len = 20000, n = 40000;
            const auto h = noise(len, 3.0);
            const auto xl = noise(n, 0.0), xr = noise(n, 0.0);
            std::unique_ptr<resonare::PartitionedConvolver> conv;
            const auto st = resonare::PartitionedConvolver::create(h.data(), len, 1, kRate, kRate, 2, conv);
            const double scale = 1.0 / std::sqrt(energy(h));
            const auto yl = naive(xl, h, n), yr = naive(xr, h, n);
            double err = 0, ref = 0;
            for (std::size_t i = 0; i < n; ++i) {
                const double in[2] = {xl[i], xr[i]};
                double out[2];
                conv->tick(in, out);
                err = std::fmax(err, std::fmax(std::fabs(out[0] - yl[i] * scale), std::fabs(out[1] - yr[i] * scale)));
                ref = std::fmax(ref, std::fabs(yl[i] * scale));
            }
            std::printf("        convolver mono 20000 amostras: erro máx. %.2e (pico %.2f), %zu amostras\n", err, ref,
                        conv ? conv->length() : 0);
            check(st == resonare::ImpulseStatus::Ok && conv->length() == len && err < 1e-4 * ref,
                  "convolver: igual à convolução direta, sem latência (IR mono)");
        }
        // 2) IR "true stereo" de 4 canais (E->E, E->D, D->E, D->D) e estéreo de 2 canais.
        {
            const std::size_t len = 3000, n = 9000;
            std::vector<std::vector<float>> p(4);
            for (auto& v : p) v = noise(len, 4.0);
            std::vector<float> inter(len * 4);
            for (std::size_t i = 0; i < len; ++i)
                for (std::size_t c = 0; c < 4; ++c) inter[i * 4 + c] = p[c][i];
            const auto xl = noise(n, 0.0), xr = noise(n, 0.0);
            std::unique_ptr<resonare::PartitionedConvolver> conv;
            resonare::PartitionedConvolver::create(inter.data(), len, 4, kRate, kRate, 2, conv);
            const double scale = 1.0 / std::sqrt(std::fmax(energy(p[0]) + energy(p[2]), energy(p[1]) + energy(p[3])));
            const auto ll = naive(xl, p[0], n), lr = naive(xl, p[1], n), rl = naive(xr, p[2], n), rr = naive(xr, p[3], n);
            double err = 0;
            for (std::size_t i = 0; i < n; ++i) {
                const double in[2] = {xl[i], xr[i]};
                double out[2];
                conv->tick(in, out);
                err = std::fmax(err, std::fabs(out[0] - (ll[i] + rl[i]) * scale));
                err = std::fmax(err, std::fabs(out[1] - (lr[i] + rr[i]) * scale));
            }
            check(err < 1e-4, "convolver: IR de 4 canais (true stereo) na ordem E->E, E->D, D->E, D->D");

            std::vector<float> st2(len * 2);
            for (std::size_t i = 0; i < len; ++i) {
                st2[i * 2] = p[0][i];
                st2[i * 2 + 1] = p[3][i];
            }
            resonare::PartitionedConvolver::create(st2.data(), len, 2, kRate, kRate, 2, conv);
            const double s2 = 1.0 / std::sqrt(std::fmax(energy(p[0]), energy(p[3])));
            double err2 = 0;
            for (std::size_t i = 0; i < n; ++i) {
                const double in[2] = {xl[i], xr[i]};
                double out[2];
                conv->tick(in, out);
                err2 = std::fmax(err2, std::fmax(std::fabs(out[0] - ll[i] * s2), std::fabs(out[1] - rr[i] * s2)));
            }
            check(err2 < 1e-4, "convolver: IR estéreo (2 canais), cada lado com a sua");
            std::vector<float> three(30, 0.1f);
            check(resonare::PartitionedConvolver::create(three.data(), 10, 3, kRate, kRate, 2, conv) ==
                          resonare::ImpulseStatus::UnsupportedChannels &&
                      resonare::PartitionedConvolver::create(three.data(), 0, 1, kRate, kRate, 2, conv) ==
                          resonare::ImpulseStatus::Invalid,
                  "convolver: recusa 3 canais e IR vazia");
            std::vector<float> silence(1000, 0.0f);
            check(resonare::PartitionedConvolver::create(silence.data(), 1000, 1, kRate, kRate, 2, conv) ==
                      resonare::ImpulseStatus::Invalid,
                  "convolver: recusa IR em silêncio");
        }
        // 3) Silêncio no fim é cortado; IR de 44,1 kHz é reamostrada.
        {
            std::vector<float> h(44100, 0.0f);
            h[0] = 1.0f;
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            check(e.setConvolverImpulse(h.data(), h.size(), 1, 44100.0) == resonare::ImpulseStatus::Ok,
                  "convolver: aceita IR de 44,1 kHz");
            std::printf("        dirac de 1 s a 44,1 kHz virou %zu amostras a 48 kHz\n", e.convolverLength());
            check(e.convolverLength() < 200, "convolver: silêncio do fim da IR é cortado");
            resonare::ConvolverParams cp;
            cp.enabled = true;
            e.setConvolver(cp);
            const double db = toDb(rmsAfter(e, 1000));
            std::printf("        dirac reamostrado, 1 kHz: %+.2f dB\n", db);
            check(std::fabs(db) < 0.7, "convolver: IR reamostrada mantém o volume (dirac ~0 dB)");
        }
        // 4) No motor: ligado sem IR não muda nada; mix 0 = original.
        {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            resonare::ConvolverParams cp;
            cp.enabled = true;
            e.setConvolver(cp);
            check(std::fabs(toDb(peakAfter(e, 1000))) < 0.05, "convolver ligado sem IR: som inalterado");
            const auto h = noise(4800, 5.0);
            e.setConvolverImpulse(h.data(), h.size(), 1, kRate);
            cp.mix = 0.0;
            e.setConvolver(cp);
            check(std::fabs(toDb(peakAfter(e, 1000))) < 0.05, "convolver com mix 0: só o original");
            cp.mix = 1.0;
            cp.gainDb = -6.0;
            e.setConvolver(cp);
            std::vector<float> dirac(1, 1.0f);
            e.setConvolverImpulse(dirac.data(), 1, 1, kRate);
            const double db = toDb(rmsAfter(e, 1000));
            check(std::fabs(db + 6.0) < 0.1, "convolver: ganho -6 dB no som convolvido");
            cp.gainDb = 0.0;
            cp.crossChannel = 1.0;
            e.setConvolver(cp);
            const auto [l, r] = stereoPeak(e, 1000, 0.25, 0.0);
            std::printf("        cross-channel 100%%: L %.3f R %.3f\n", l, r);
            check(std::fabs(l - 0.125) < 0.005 && std::fabs(r - 0.125) < 0.005, "convolver: cross-channel 100% = mono");
        }
        // 5) Sem estalo: ligar, trocar de IR tocando, desligar.
        {
            const auto room = noise(14400, 6.0);  // "sala" de 0,3 s
            const auto other = noise(24000, 4.0);
            double worst = 0;
            {
                auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
                resonare::Engine& e = *ePtr;
                e.setConvolverImpulse(room.data(), room.size(), 1, kRate);
                worst = std::fmax(worst, clickPeak(e, [&](resonare::Engine& en) {
                    resonare::ConvolverParams cp;
                    cp.enabled = true;
                    en.setConvolver(cp);
                }));
            }
            std::printf("        ligar o convolver: estalo %.2e\n", worst);
            check(worst < 1e-4, "ligar o convolver sem estalo");
            {
                auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
                resonare::Engine& e = *ePtr;
                e.setConvolverImpulse(room.data(), room.size(), 1, kRate);
                resonare::ConvolverParams cp;
                cp.enabled = true;
                e.setConvolver(cp);
                const double c = clickPeak(e, [&](resonare::Engine& en) {
                    en.setConvolverImpulse(other.data(), other.size(), 1, kRate);
                });
                std::printf("        trocar de IR tocando: estalo %.2e\n", c);
                check(c < 1e-4, "trocar de IR com o som tocando sem estalo");
                const double off = clickPeak(e, [&](resonare::Engine& en) {
                    cp.enabled = false;
                    en.setConvolver(cp);
                });
                std::printf("        desligar o convolver: estalo %.2e\n", off);
                check(off < 1e-4, "desligar o convolver sem estalo");
            }
        }
        // 6) process() não aloca nem libera nada, mesmo trocando de IR.
        {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            std::vector<float> buf(960 * 2, 0.1f);
            const auto a = noise(30000, 4.0), b = noise(9000, 4.0);
            resonare::ConvolverParams cp;
            cp.enabled = true;
            e.setConvolver(cp);
            e.setConvolverImpulse(a.data(), a.size(), 1, kRate);
            e.process(buf.data(), 960);
            long during = 0;
            for (int k = 0; k < 40; ++k) {
                if (k % 10 == 5) e.setConvolverImpulse((k % 20 == 5 ? b : a).data(), (k % 20 == 5 ? b : a).size(), 1, kRate);
                cp.mix = 0.5 + 0.01 * k;
                cp.crossChannel = 0.02 * k;
                cp.enabled = k % 13 != 0;
                e.setConvolver(cp);
                const long before = gAllocations.load();
                e.process(buf.data(), 960);
                during += gAllocations.load() - before;
            }
            check(during == 0, "convolver: process() não aloca, nem trocando de IR");
        }
        // 7) Threads: interface trocando de IR sem parar enquanto o áudio roda.
        {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            resonare::ConvolverParams cp;
            cp.enabled = true;
            e.setConvolver(cp);
            std::atomic<bool> stop{false};
            std::thread audio([&] {
                std::vector<float> buf(256 * 2, 0.05f);
                while (!stop.load()) e.process(buf.data(), 256);
            });
            for (int k = 0; k < 60; ++k) {
                const auto h = noise(1000 + 997 * (k % 13), 3.0);
                e.setConvolverImpulse(h.data(), h.size() / (1 + k % 2), 1 + (k % 2), kRate);
                if (k % 7 == 0) e.setConvolverImpulse(nullptr, 0, 1, kRate);
                std::this_thread::sleep_for(std::chrono::milliseconds(2));
            }
            stop.store(true);
            audio.join();
            check(true, "convolver: troca de IR com o áudio rodando em outro thread");
        }
        // 8) Desempenho: IR true stereo de 5 s, blocos de 20 ms (como no Android).
        {
            const std::size_t len = 5 * 48000;
            std::vector<float> h(len * 4);
            for (std::size_t i = 0; i < len; ++i)
                for (std::size_t c = 0; c < 4; ++c) h[i * 4 + c] = static_cast<float>(uni(rng) * std::exp(-5.0 * double(i) / len));
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            const auto t0 = std::chrono::steady_clock::now();
            e.setConvolverImpulse(h.data(), len, 4, kRate);
            const double prepMs = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
            resonare::ConvolverParams cp;
            cp.enabled = true;
            e.setConvolver(cp);
            std::vector<float> buf(960 * 2);
            SineSource src;
            double total = 0, worstBlock = 0;
#ifdef NDEBUG
            const int blocks = 500;  // 10 s de áudio
#else
            const int blocks = 25;  // build de debug/sanitizers: só confere que roda
#endif
            for (int b = 0; b < blocks; ++b) {
                src.fill(buf.data(), 960, 2);
                const auto s = std::chrono::steady_clock::now();
                e.process(buf.data(), 960);
                const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - s).count();
                total += ms;
                worstBlock = std::fmax(worstBlock, ms);
            }
            std::printf("        IR 4 canais de 5 s: preparo %.0f ms; %.1f s de áudio em %.0f ms (%.1f%% do tempo real), "
                        "pior bloco de 20 ms: %.2f ms\n", prepMs, blocks * 0.02, total, total / (blocks * 0.2), worstBlock);
#ifdef NDEBUG
            // Só o total: o pior bloco depende do agendador da máquina do CI (fica no log).
            check(total < 2500.0, "convolver: IR longa roda em tempo real com folga");
#endif
        }
        // 9) API C.
        {
            resonare_engine* h = resonare_create(kRate, 2);
            std::vector<float> ir(480, 0.0f);
            ir[0] = 1.0f;
            const int ok = resonare_set_convolver_impulse(h, ir.data(), 480, 1, kRate);
            const int bad = resonare_set_convolver_impulse(h, ir.data(), 160, 3, kRate);
            resonare_set_convolver(h, 1, 1.0, 0.0, 0.0);
            float frame[2] = {0.1f, 0.1f};
            for (int i = 0; i < 100; ++i) resonare_process(h, frame, 1);
            check(ok == 0 && bad == -2 && resonare_convolver_length(h) == 1 && std::isfinite(frame[0]),
                  "API C: convolver");
            resonare_destroy(h);
        }
    }

}


// Volume uniforme (LUFS), realce de diálogo e modo jogo.
void testLoudnessDialogueGame() {
    // ------------------------------------------------------------- LUFS
    auto meterSine = [](double rate, double freq, double ampL, double ampR, double seconds) {
        resonare::LoudnessMeter m;
        m.prepare(rate, 2);
        const std::size_t n = static_cast<std::size_t>(seconds * rate);
        for (std::size_t i = 0; i < n; ++i) {
            const double s = std::sin(2 * kPi * freq * static_cast<double>(i) / rate);
            const double f[2] = {ampL * s, ampR * s};
            m.tick(f);
        }
        return std::make_pair(m.momentaryLufs(), m.shortTermLufs());
    };
    {
        const auto [m48, s48] = meterSine(48000.0, 997.0, 1.0, 0.0, 3.5);
        const auto [m44, s44] = meterSine(44100.0, 997.0, 1.0, 0.0, 3.5);
        std::printf("        seno 997 Hz 0 dBFS num canal: %.2f LUFS (48 kHz), %.2f (44,1 kHz)\n", s48, s44);
        check(std::fabs(s48 + 3.01) < 0.05 && std::fabs(m48 + 3.01) < 0.05, "LUFS: calibração da norma (-3,01 LUFS) em 48 kHz");
        check(std::fabs(s44 + 3.01) < 0.05, "LUFS: mesma medida em 44,1 kHz");
        const auto [m2, s2] = meterSine(48000.0, 997.0, 0.1, 0.1, 3.5);
        (void)m2;
        check(std::fabs(s2 + 20.0) < 0.1, "LUFS: seno de 0,1 nos dois canais = -20 LUFS");
        const auto [mb, sb] = meterSine(48000.0, 20.0, 0.5, 0.5, 3.5);
        (void)mb;
        std::printf("        seno de 20 Hz a -6 dBFS: %.1f LUFS\n", sb);
        check(sb < -12.0, "LUFS: ponderação K corta o subgrave (20 Hz)");
    }

    // Toca `seconds` de um seno em `amp` (os dois canais) e mede a saída num medidor à parte.
    struct LufsRun {
        resonare::LoudnessMeter out;
        std::size_t n = 0;
        LufsRun() { out.prepare(kRate, 2); }
        void run(resonare::Engine& e, double freq, double amp, double seconds) {
            std::vector<float> buf(480 * 2);
            const int blocks = static_cast<int>(seconds * 100);
            for (int b = 0; b < blocks; ++b) {
                for (std::size_t i = 0; i < 480; ++i, ++n) {
                    const float s = static_cast<float>(amp * std::sin(2 * kPi * freq * static_cast<double>(n) / kRate));
                    buf[2 * i] = buf[2 * i + 1] = s;
                }
                e.process(buf.data(), 480);
                for (std::size_t i = 0; i < 480; ++i) {
                    const double f[2] = {buf[2 * i], buf[2 * i + 1]};
                    out.tick(f);
                }
            }
        }
    };
    {
        // Entre músicas: uma baixa (-30 LUFS) e uma alta (-8 LUFS) terminam no alvo.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LevelerParams p;
        p.enabled = true;
        p.targetDb = -16.0;
        p.maxGainDb = 18.0;
        p.speedDbPerS = 3.0;
        e.setLeveler(p);
        LufsRun r;
        r.run(e, 440.0, std::pow(10.0, -30.0 / 20.0), 10.0);
        const double quiet = r.out.shortTermLufs();
        const float measured = e.levelerLoudnessLufs();
        r.run(e, 440.0, std::pow(10.0, -8.0 / 20.0), 6.0);
        const double loud = r.out.shortTermLufs();
        std::printf("        entre músicas: baixa -> %.1f LUFS (medida na entrada %.1f), alta -> %.1f LUFS (alvo -16)\n",
                    quiet, measured, loud);
        check(std::fabs(quiet + 16.0) < 1.0 && std::fabs(loud + 16.0) < 1.0, "volume uniforme: músicas diferentes no mesmo volume");
        // 440 Hz: a ponderação K quase não mexe; o -0,691 da norma fica.
        check(std::fabs(measured + 30.69) < 0.3, "volume uniforme: medidor mostra o volume da entrada em LUFS");
    }
    {
        // Susto: depois de música baixa (ganho alto), entra algo muito alto.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LevelerParams p;
        p.enabled = true;
        p.speedDbPerS = 3.0;
        e.setLeveler(p);
        LufsRun r;
        r.run(e, 440.0, 0.02, 8.0);  // ~-34 LUFS: ganho sobe até +12
        const double before = e.levelerGainDb();
        r.run(e, 440.0, 0.5, 1.0);   // ~-6 LUFS
        const double after = e.levelerGainDb();
        r.run(e, 440.0, 0.5, 1.0);
        const double after2 = e.levelerGainDb();
        r.run(e, 440.0, 0.5, 2.0);
        const double after4 = e.levelerGainDb();
        std::printf("        susto: ganho %+.1f dB -> %+.1f dB em 1 s, %+.1f dB em 2 s, %+.1f dB em 4 s\n", before, after, after2,
                    after4);
        // -6,7 LUFS na entrada, alvo -16: o certo é -9,3 dB.
        check(before > 11.0 && before - after > 15.0 && after2 < -6.5 && std::fabs(after4 + 9.3) < 0.5,
              "volume uniforme: som alto de repente desce rápido");
    }
    {
        // Dinâmica dentro da música: trechos de 400 ms alternando 12 dB.
        auto spread = [&](resonare::LevelerWindow w) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            resonare::LevelerParams p;
            p.enabled = true;
            p.speedDbPerS = 3.0;
            p.window = w;
            e.setLeveler(p);
            SineSource src;
            src.freq = 440.0;
            std::vector<float> buf(480 * 2);
            double hi = 0, lo = 0;
            for (int b = 0; b < 3000; ++b) {  // 30 s, trechos de 1,5 s
                const bool loud = (b / 150) % 2 == 0;
                src.amp = loud ? 0.2 : 0.05;
                src.fill(buf.data(), 480, 2);
                e.process(buf.data(), 480);
                if (b >= 2400 && b % 150 >= 140) {
                    double pk = 0;
                    for (std::size_t i = 0; i < 480; ++i) pk = std::fmax(pk, std::fabs(buf[2 * i]));
                    (loud ? hi : lo) = std::fmax(loud ? hi : lo, pk / src.amp * (loud ? 0.2 : 0.05));
                }
            }
            return toDb(hi / lo);
        };
        const double st = spread(resonare::LevelerWindow::ShortTerm);
        const double mo = spread(resonare::LevelerWindow::Momentary);
        std::printf("        dinâmica de 12 dB dentro da música (trechos de 1,5 s): fica %.1f dB (entre músicas), %.1f dB (rápido)\n", st, mo);
        check(st > 9.0 && st > mo + 3.0, "volume uniforme: modo entre músicas preserva a dinâmica da faixa");
    }

    // ---------------------------------------------------------- diálogo
    auto dialogue = [](double amount, double background, bool adaptive) {
        resonare::DialogueParams p;
        p.enabled = true;
        p.amount = amount;
        p.background = background;
        p.adaptive = adaptive;
        return p;
    };
    // Mistura de senos (freq, amp E, amp D), 2 s; devolve a amplitude de `probe` em cada canal (último 0,5 s).
    auto runMix = [](resonare::Engine& e, std::vector<std::tuple<double, double, double>> tones, double probe) {
        const std::size_t frames = 96000;
        std::vector<float> buf(frames * 2);
        for (std::size_t i = 0; i < frames; ++i) {
            double l = 0, r = 0;
            for (const auto& [f, al, ar] : tones) {
                const double s = std::sin(2 * kPi * f * static_cast<double>(i) / kRate);
                l += al * s;
                r += ar * s;
            }
            buf[2 * i] = static_cast<float>(l);
            buf[2 * i + 1] = static_cast<float>(r);
        }
        for (std::size_t off = 0; off < frames; off += 480) e.process(buf.data() + 2 * off, 480);
        return std::make_pair(toneAmp(buf, 2, 0, 72000, 96000, probe), toneAmp(buf, 2, 1, 72000, 96000, probe));
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDialogue(dialogue(1.0, 0.0, false));
        const auto [l, r] = runMix(e, {{2500.0, 0.05, 0.05}}, 2500.0);
        std::printf("        diálogo (sempre): 2,5 kHz no centro %+.1f dB\n", toDb(l / 0.05));
        check(std::fabs(toDb(l / 0.05) - 9.0) < 0.3 && std::fabs(l - r) < 1e-3, "diálogo: realce de +9 dB na presença, no centro");
    }
    {
        // Voz no centro (500 Hz + 2,5 kHz): o adaptativo detecta e realça.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDialogue(dialogue(1.0, 0.0, true));
        const auto [l, r] = runMix(e, {{500.0, 0.1, 0.1}, {2500.0, 0.03, 0.03}}, 2500.0);
        (void)r;
        const float act = e.dialogueActivity();
        // Grave forte no centro (música): quase nada.
        auto fPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& f = *fPtr;
        f.setDialogue(dialogue(1.0, 0.0, true));
        const auto [l2, r2] = runMix(f, {{60.0, 0.3, 0.3}, {2500.0, 0.02, 0.02}}, 2500.0);
        (void)r2;
        // Som largo (só nos lados): também não é diálogo.
        auto gPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& g = *gPtr;
        g.setDialogue(dialogue(1.0, 0.0, true));
        const auto [l3, r3] = runMix(g, {{500.0, 0.1, -0.1}, {2500.0, 0.03, -0.03}}, 2500.0);
        (void)r3;
        std::printf("        diálogo adaptativo: voz %+.1f dB (atividade %.2f), grave forte %+.1f dB, som largo %+.1f dB\n",
                    toDb(l / 0.03), act, toDb(l2 / 0.02), toDb(l3 / 0.03));
        check(toDb(l / 0.03) > 8.0 && act > 0.9f, "diálogo adaptativo: realça a voz no centro");
        check(std::fabs(toDb(l2 / 0.02)) < 1.0 && std::fabs(toDb(l3 / 0.03)) < 1.0,
              "diálogo adaptativo: não mexe em música com grave forte nem em som largo");
    }
    {
        // Abaixar o fundo: lados (700 Hz) descem ~8 dB com voz no centro.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setDialogue(dialogue(0.0, 1.0, true));
        const auto [l, r] = runMix(e, {{500.0, 0.1, 0.1}, {2500.0, 0.03, 0.03}, {700.0, 0.01, -0.01}}, 700.0);
        std::printf("        diálogo: fundo (lados) %+.1f dB\n", toDb(l / 0.01));
        check(std::fabs(toDb(l / 0.01) + 7.96) < 0.6 && std::fabs(l - r) < 1e-3, "diálogo: abaixa o fundo (lados) com voz no centro");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const double on = clickPeak(e, [&](resonare::Engine& en) { en.setDialogue(dialogue(1.0, 1.0, true)); });
        auto fPtr = std::make_unique<resonare::Engine>(kRate, 1);
        resonare::Engine& f = *fPtr;
        f.setDialogue(dialogue(1.0, 0.0, false));
        float mono[4800];
        for (int i = 0; i < 4800; ++i) mono[i] = static_cast<float>(0.05 * std::sin(2 * kPi * 2500 * i / kRate));
        f.process(mono, 4800);
        double pk = 0;
        for (int i = 2400; i < 4800; ++i) pk = std::fmax(pk, std::fabs(mono[i]));
        std::printf("        ligar o diálogo: estalo %.2e; mono 2,5 kHz %+.1f dB\n", on, toDb(pk / 0.05));
        check(on < 1e-4, "ligar o realce de diálogo sem estalo");
        check(std::fabs(toDb(pk / 0.05) - 9.0) < 0.5, "diálogo: funciona em mono");
    }

    // ------------------------------------------------------------- jogo
    using resonare::GameMode;
    check(std::fabs(GameMode::boomGainDb(-12.0, 1.0) + 9.0) < 1e-9 && GameMode::boomGainDb(-30.0, 1.0) == 0.0 &&
              GameMode::boomGainDb(0.0, 1.0) == -12.0,
          "modo jogo: curva do segurar explosões");
    check(std::fabs(GameMode::quietGainDb(-55.0, 1.0) - 10.0) < 1e-9 && GameMode::quietGainDb(-80.0, 1.0) == 0.0 &&
              GameMode::quietGainDb(-20.0, 1.0) == 0.0 && std::fabs(GameMode::quietGainDb(-55.0, 0.5) - 5.0) < 1e-9,
          "modo jogo: curva dos sons baixos (sem subir o silêncio)");
    auto game = [](double footsteps, double boom, double quiet, double spatial) {
        resonare::GameModeParams p;
        p.enabled = true;
        p.footsteps = footsteps;
        p.boom = boom;
        p.quiet = quiet;
        p.spatial = spatial;
        return p;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setGameMode(game(0, 0, 0, 0));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        const auto [l2, r2] = stereoPeak(e, 150, 0.3, 0.1);
        check(std::fabs(toDb(l / 0.3)) < 0.05 && std::fabs(toDb(r / 0.1)) < 0.05 && std::fabs(toDb(l2 / 0.3)) < 0.05 &&
                  std::fabs(toDb(r2 / 0.1)) < 0.05,
              "modo jogo zerado: volume igual ao original (só fase)");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setGameMode(game(0, 1, 0, 0));
        const auto [l, r] = stereoPeak(e, 50, 0.5, 0.5);
        (void)r;
        const float meter = e.gameBoomDb();
        const auto [m, mr] = stereoPeak(e, 1000, 0.5, 0.5);
        (void)mr;
        std::printf("        explosão (50 Hz, -6 dBFS): %+.1f dB (medidor %+.1f); 1 kHz %+.1f dB\n", toDb(l / 0.5), meter, toDb(m / 0.5));
        check(toDb(l / 0.5) < -9.0 && toDb(l / 0.5) > -12.5 && meter < -9.0, "modo jogo: segura as explosões (graves)");
        check(std::fabs(toDb(m / 0.5)) < 0.5, "modo jogo: segurar explosões não mexe nos médios");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setGameMode(game(0, 0, 1, 0));
        const auto [l, r] = stereoPeak(e, 800, 0.005, 0.005, 96000);
        (void)r;
        auto fPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& f = *fPtr;
        f.setGameMode(game(0, 0, 1, 0));
        const auto [l2, r2] = stereoPeak(f, 800, 0.3, 0.3, 96000);
        (void)r2;
        auto gPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& g = *gPtr;
        g.setGameMode(game(0, 0, 1, 0));
        const auto [l3, r3] = stereoPeak(g, 800, 0.0001, 0.0001, 96000);
        (void)r3;
        std::printf("        sons baixos: -49 dBFS %+.1f dB, alto %+.1f dB, quase silêncio %+.1f dB\n", toDb(l / 0.005),
                    toDb(l2 / 0.3), toDb(l3 / 0.0001));
        check(toDb(l / 0.005) > 6.0 && std::fabs(toDb(l2 / 0.3)) < 0.3 && toDb(l3 / 0.0001) < 1.0,
              "modo jogo: sons baixos sobem, alto e silêncio não");
    }
    {
        // Passos: presença fixa num som contínuo; realce maior no "toc".
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setGameMode(game(1, 0, 0, 0));
        const auto [l, r] = stereoPeak(e, 5000, 0.1, 0.1);
        (void)r;
        auto fPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& f = *fPtr;
        f.setGameMode(game(1, 0, 0, 0));
        std::vector<float> buf(480 * 2);
        float maxMeter = 0.0f;
        std::size_t n = 0;
        for (int b = 0; b < 300; ++b) {
            for (std::size_t i = 0; i < 480; ++i, ++n) {
                const std::size_t ph = n % 24000;  // um "passo" de 5 ms a cada 0,5 s
                const double env = ph < 240 ? 0.3 : 0.002;
                const float s = static_cast<float>(env * std::sin(2 * kPi * 4000 * static_cast<double>(n) / kRate));
                buf[2 * i] = buf[2 * i + 1] = s;
            }
            f.process(buf.data(), 480);
            maxMeter = std::max(maxMeter, f.gameFootstepDb());
        }
        std::printf("        passos: som contínuo de 5 kHz %+.1f dB; reforço no toc até %+.1f dB\n", toDb(l / 0.1), maxMeter);
        check(std::fabs(toDb(l / 0.1) - 3.0) < 1.0, "modo jogo: presença dos passos em som contínuo (+3 dB)");
        check(maxMeter > 6.0, "modo jogo: realce maior nos transientes (passos)");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setGameMode(game(0, 0, 0, 1));
        const auto [l, r] = stereoPeak(e, 1000, 0.3, 0.1);
        const auto [l2, r2] = stereoPeak(e, 60, 0.3, 0.1);
        std::printf("        posição: 1 kHz %.3f|%.3f, 60 Hz %.3f|%.3f (entrada 0,3|0,1)\n", l, r, l2, r2);
        check(std::fabs(l - 0.37) < 0.01 && std::fabs(r - 0.03) < 0.01, "modo jogo: posição abre os lados de médios e agudos");
        check(std::fabs(l2 - 0.3) < 0.01 && std::fabs(r2 - 0.1) < 0.01, "modo jogo: posição não mexe nos graves");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const double on = clickPeak(e, [&](resonare::Engine& en) { en.setGameMode(game(1, 1, 1, 1)); });
        std::printf("        ligar o modo jogo: estalo %.2e\n", on);
        check(on < 1e-4, "ligar o modo jogo sem estalo");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_set_leveler(h, 1, -16.0, 12.0, 20.0, 0);
        resonare_set_dialogue(h, 1, 1.0, 0.5, 1);
        resonare_set_game_mode(h, 1, 1.0, 1.0, 1.0, 0.5);
        std::vector<float> buf(48000 * 2);
        for (std::size_t i = 0; i < 48000; ++i) {
            buf[2 * i] = buf[2 * i + 1] = static_cast<float>(0.1 * std::sin(2 * kPi * 500 * i / kRate));
        }
        resonare_process(h, buf.data(), 48000);
        const float lufs = resonare_leveler_loudness_lufs(h);
        check(lufs > -30.0f && lufs < -5.0f && resonare_dialogue_activity(h) > 0.5f && resonare_game_mode_db(h, 0) > 0.0f &&
                  std::isfinite(buf[0]),
              "API C: volume uniforme, diálogo e modo jogo");
        resonare_destroy(h);
    }
    {
        // Os três ligados (com o nivelador): folga de tempo real e sem alocação.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LevelerParams lv;
        lv.enabled = true;
        e.setLeveler(lv);
        e.setDialogue(dialogue(0.7, 0.5, true));
        e.setGameMode(game(0.8, 0.6, 0.6, 0.4));
        std::vector<float> buf(480 * 2);
        std::mt19937 rng(5);
        std::uniform_real_distribution<float> u(-0.3f, 0.3f);
        for (auto& v : buf) v = u(rng);
        e.process(buf.data(), 480);
        const long before = gAllocations.load();
        const auto t0 = std::chrono::steady_clock::now();
        for (int k = 0; k < 100; ++k) {
            if (k % 10 == 0) {
                lv.window = k % 20 == 0 ? resonare::LevelerWindow::Momentary : resonare::LevelerWindow::ShortTerm;
                e.setLeveler(lv);
                e.setDialogue(dialogue(0.1 * (k % 10), 0.5, k % 20 == 0));
                e.setGameMode(game(0.5, 0.1 * (k % 10), 0.5, 0.5));
            }
            for (auto& v : buf) v = u(rng);
            e.process(buf.data(), 480);
        }
        const double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("        volume uniforme + diálogo + jogo: 1 s de áudio em %.1f ms\n", secs * 1000);
        check(gAllocations.load() == before, "volume uniforme, diálogo e jogo: process() e set*() não alocam");
#ifdef NDEBUG
        check(secs < 0.1, "volume uniforme, diálogo e jogo rodam em tempo real com folga");
#endif
    }
}

// --- Analisador de espectro ---
void testSpectrum() {
    using resonare::SpectrumAnalyzer;
    using resonare::SpectrumBallistics;
    using resonare::SpectrumTap;
    SpectrumAnalyzer an(kRate, 240);
    const std::size_t n = an.fftSize();
    check(n == 8192 && an.points() == 240, "analisador: FFT de 8192 a 48 kHz, 240 faixas (1/24 de oitava)");
    auto nearest = [&](double hz) {
        std::size_t best = 0;
        for (std::size_t i = 1; i < an.points(); ++i) {
            if (std::fabs(std::log(an.frequencyOf(i) / hz)) < std::fabs(std::log(an.frequencyOf(best) / hz))) best = i;
        }
        return best;
    };
    auto sine = [&](double hz, double amp, std::vector<float>& l, std::vector<float>& r) {
        l.resize(n);
        r.resize(n);
        for (std::size_t i = 0; i < n; ++i) l[i] = r[i] = static_cast<float>(amp * std::sin(2 * kPi * hz * i / kRate));
    };
    std::vector<float> l, r, out(an.points());
    for (double hz : {50.0, 1000.0, 10000.0}) {
        sine(hz, 0.5, l, r);
        resonare::SpectrumLevels lv;
        an.analyzeBuffers(l.data(), r.data(), out.data(), &lv);
        float top = -200;
        for (float v : out) top = std::max(top, v);
        const float at = out[nearest(hz)];
        std::printf("        seno %.0f Hz a -6 dB: faixa %.1f dB, maior %.1f dB, RMS %.1f dB\n", hz, at, top, lv.rmsLeftDb);
        // Entre dois bins a janela de Hann perde até 1,4 dB (scalloping).
        check(std::fabs(top + 6.02f) < 1.5f && at > -8.0f, "analisador: seno de amplitude 0,5 lê ~-6 dB na faixa dele");
        const std::size_t far = nearest(hz < 300 ? 5000.0 : 100.0);
        check(out[far] < -70.0f, "analisador: longe do seno fica perto do silêncio");
        check(std::fabs(lv.rmsLeftDb + 9.03f) < 0.3f && std::fabs(lv.peakLeftDb + 6.02f) < 0.1f,
              "analisador: nível RMS e pico do seno");
    }
    {
        // Ruído branco: +3 dB por oitava em faixas de largura proporcional.
        std::mt19937 rng(7);
        std::normal_distribution<float> g(0.0f, 0.1f);
        std::vector<double> acc(an.points(), 0.0);
        l.resize(n);
        r.resize(n);
        const int reps = 24;
        for (int k = 0; k < reps; ++k) {
            for (std::size_t i = 0; i < n; ++i) {
                l[i] = g(rng);
                r[i] = g(rng);
            }
            an.analyzeBuffers(l.data(), r.data(), out.data());
            for (std::size_t i = 0; i < out.size(); ++i) acc[i] += std::pow(10.0, out[i] / 10.0) / reps;
        }
        const double lo = 10 * std::log10(acc[nearest(250.0)]), hi = 10 * std::log10(acc[nearest(8000.0)]);
        std::printf("        ruído branco: 250 Hz %.1f dB, 8 kHz %.1f dB (esperado +15 dB)\n", lo, hi);
        check(std::fabs((hi - lo) - 15.05) < 2.0, "analisador: ruído branco sobe 3 dB por oitava (escala de RTA)");
    }
    {
        SpectrumTap tap(an.tapCapacity());
        std::vector<float> block(960 * 2, 0.25f);
        tap.push(block.data(), 960, 2);
        check(tap.written() == 0, "tap desligado não grava nada");
        tap.setActive(true);
        sine(1000.0, 0.5, l, r);
        std::vector<float> inter(2 * n);
        for (std::size_t i = 0; i < n; ++i) {
            inter[2 * i] = l[i];
            inter[2 * i + 1] = r[i];
        }
        check(!an.analyze(tap, out.data()), "tap com poucas amostras: analisador espera");
        const long before = gAllocations.load();
        for (std::size_t off = 0; off < n; off += 960) tap.push(inter.data() + 2 * off, std::min<std::size_t>(960, n - off), 2);
        check(gAllocations.load() == before, "tap: push() não aloca");
        std::vector<float> direct(an.points());
        an.analyzeBuffers(l.data(), r.data(), direct.data());
        const bool ok = an.analyze(tap, out.data());
        float diff = 0;
        for (std::size_t i = 0; i < out.size(); ++i) diff = std::max(diff, std::fabs(out[i] - direct[i]));
        check(ok && diff < 1e-3f, "analisador lê a janela mais recente do tap");
        const long before2 = gAllocations.load();
        an.analyze(tap, out.data());
        check(gAllocations.load() == before2, "analisador não aloca a cada quadro");

        // Áudio gravando enquanto o analisador lê (o ThreadSanitizer confere).
        std::atomic<bool> stop{false};
        std::thread audio([&] {
            std::vector<float> b(256 * 2, 0.1f);
            // No ritmo do áudio de verdade (256 quadros a cada ~5 ms), só que 5x
            // mais rápido. Sem pausa nenhuma, com o ThreadSanitizer deixando a
            // cópia lenta, o áudio dava a volta no anel durante toda leitura e
            // todas eram descartadas (o comportamento certo do tap).
            while (!stop.load()) {
                tap.push(b.data(), 256, 2);
                std::this_thread::sleep_for(std::chrono::microseconds(1000));
            }
        });
        int reads = 0;
        for (int k = 0; k < 200; ++k) reads += an.analyze(tap, out.data()) ? 1 : 0;
        stop = true;
        audio.join();
        std::printf("        leituras com o áudio gravando ao mesmo tempo: %d de 200\n", reads);
        check(reads > 0, "analisador lê com o áudio gravando ao mesmo tempo");
    }
    {
        SpectrumBallistics b(2);
        float raw[2] = {-20.0f, -40.0f}, lv[2], pk[2];
        for (int k = 0; k < 4; ++k) b.apply(raw, 1.0 / 30, 24.0, lv, pk);
        check(lv[0] > -20.1f && lv[1] > -41.0f, "balística: sobe quase na hora");
        float quiet[2] = {-120.0f, -120.0f};
        b.apply(quiet, 0.5, 24.0, lv, pk);
        check(std::fabs(lv[0] - (-20.0f - 12.0f)) < 0.2f, "balística: desce na velocidade escolhida (24 dB/s)");
        check(pk[0] > -20.5f, "balística: pico fica parado um tempo");
        for (int k = 0; k < 10; ++k) b.apply(quiet, 0.5, 24.0, lv, pk);
        check(pk[0] < -60.0f, "balística: depois o pico cai");
    }
}

// Pacote Viper: simulador de válvula, extensão de espectro, compressor FET e
// reverberação.
void testViperPack() {
    // ----------------------------------------------------- simulador de válvula
    auto tube = [](double drive, resonare::TubeCharacter c, double mix = 1.0) {
        resonare::TubeParams p;
        p.enabled = true;
        p.drive = drive;
        p.character = c;
        p.mix = mix;
        return p;
    };
    using TC = resonare::TubeCharacter;
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setTube(tube(0.8, TC::Warm, 0.0));
        check(std::fabs(toDb(rmsAfter(e, 1000))) < 0.1, "válvula com mistura 0%: volume igual ao original");
        auto wPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& w = *wPtr;
        w.setTube(tube(0.6, TC::Warm));
        const auto buf = runSine(w, 1000, 0.25, 0.25);
        const double f1 = toneAmp(buf, 2, 0, 24000, 48000, 1000);
        const double h2 = toneAmp(buf, 2, 0, 24000, 48000, 2000);
        const double h3 = toneAmp(buf, 2, 0, 24000, 48000, 3000);
        std::printf("        válvula quente 60%% (1 kHz a -12 dBFS): fundamental %.3f, 2ª %.4f, 3ª %.4f\n", f1, h2, h3);
        check(std::fabs(toDb(f1 / 0.25)) < 1.5, "válvula: volume automático mantém o nível de referência");
        check(h2 / f1 > 0.01, "válvula quente: gera a 2ª harmônica (pares)");
        auto gPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& g = *gPtr;
        g.setTube(tube(0.6, TC::Gritty));
        const auto bg = runSine(g, 1000, 0.25, 0.25);
        const double g1 = toneAmp(bg, 2, 0, 24000, 48000, 1000);
        const double g2 = toneAmp(bg, 2, 0, 24000, 48000, 2000);
        const double g3 = toneAmp(bg, 2, 0, 24000, 48000, 3000);
        std::printf("        válvula rasgada 60%%: fundamental %.3f, 2ª %.4f, 3ª %.4f\n", g1, g2, g3);
        check(g3 / g1 > h3 / f1 && g2 / g1 < h2 / f1, "válvula: rasgado tem mais ímpares e menos pares que quente");
        // Aliasing: 9 kHz forte; a 3ª (27 kHz) voltaria em 21 kHz e a 5ª (45 kHz) em 3 kHz.
        auto aPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& a = *aPtr;
        a.setTube(tube(1.0, TC::Gritty));
        const auto ba = runSine(a, 9000, 0.5, 0.5);
        const double a1 = toneAmp(ba, 2, 0, 24000, 48000, 9000);
        // A 3ª (27 kHz) volta em 21 kHz, a 5ª (45 kHz) em 3 kHz, a 7ª (63 kHz) em 15 kHz.
        const double al3 = toDb(toneAmp(ba, 2, 0, 24000, 48000, 3000) / a1);
        const double al15 = toDb(toneAmp(ba, 2, 0, 24000, 48000, 15000) / a1);
        const double al21 = toDb(toneAmp(ba, 2, 0, 24000, 48000, 21000) / a1);
        std::printf("        válvula no máximo, 9 kHz: aliasing em 3 kHz %.1f dB, 15 kHz %.1f dB, 21 kHz %.1f dB\n", al3,
                    al15, al21);
        // Caso extremo (agudo forte com o rasgado no máximo, curva quase quadrada).
        check(al3 < -40.0 && al15 < -30.0, "válvula: sobreamostragem + ADAA seguram o aliasing");
        const auto hd = resonare::TubeSimulator::harmonicsDb(tube(0.6, TC::Warm), 0.25);
        std::printf("        medidor de harmônicos (quente 60%%): 2ª %.1f, 3ª %.1f, 4ª %.1f, 5ª %.1f dB\n", hd[0], hd[1],
                    hd[2], hd[3]);
        check(std::fabs(hd[0] - toDb(h2 / f1)) < 3.0, "válvula: medidor de harmônicos bate com o som");
        const auto silent = resonare::TubeSimulator::harmonicsDb(tube(0.6, TC::Warm), 0.0);
        check(silent[0] <= -119.0, "válvula: medidor sem som mostra nada");
        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        const double on = clickPeak(c, [&](resonare::Engine& en) { en.setTube(tube(0.3, TC::Soft)); });
        std::printf("        ligar a válvula: estalo %.2e\n", on);
        check(on < 2e-3, "ligar a válvula sem estalo");
    }

    // ---------------------------------------------------- extensão de espectro
    auto ext = [](bool autoStart, double start, double intensity) {
        resonare::SpectrumExtensionParams p;
        p.enabled = true;
        p.autoStart = autoStart;
        p.startHz = start;
        p.intensity = intensity;
        p.harmonics = 2;
        p.smooth = 0.0;
        return p;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpectrumExtension(ext(false, 8000, 1.0));
        const auto buf = runSine(e, 6000, 0.25, 0.25);
        const double f1 = toneAmp(buf, 2, 0, 24000, 48000, 6000);
        const double h2 = toneAmp(buf, 2, 0, 24000, 48000, 12000);
        std::printf("        extensão (início 8 kHz): 6 kHz %.3f gera 12 kHz %.4f\n", f1, h2);
        check(std::fabs(f1 - 0.25) < 0.01 && h2 > 0.02, "extensão de espectro: recria agudo acima do início");
        check(std::fabs(toDb(rmsAfter(e, 1000))) < 0.05, "extensão de espectro: médios intactos");
        auto zPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& z = *zPtr;
        z.setSpectrumExtension(ext(false, 8000, 0.0));
        const auto bz = runSine(z, 6000, 0.25, 0.25);
        check(toneAmp(bz, 2, 0, 24000, 48000, 12000) < 1e-4, "extensão de espectro: intensidade 0 não muda nada");
    }
    {
        // "Música" de ruído (300 senos de fase aleatória) que acaba em 15,5 kHz,
        // como um MP3 (acima do corte não sobra nada), e outra até 21 kHz.
        auto noiseRun = [](resonare::Engine& e, bool cut) {
            std::mt19937 rng(11);
            const double top = cut ? 15500.0 : 21000.0;
            std::uniform_real_distribution<double> fr(50.0, top), ph(0.0, 2 * kPi);
            constexpr int kSines = 300;
            std::vector<double> c(kSines), s(kSines), re(kSines * 2), im(kSines * 2);
            for (int k = 0; k < kSines; ++k) {
                const double w = 2 * kPi * fr(rng) / kRate;
                c[k] = std::cos(w);
                s[k] = std::sin(w);
                for (int ch = 0; ch < 2; ++ch) {
                    const double p0 = ph(rng);
                    re[2 * k + ch] = std::cos(p0);
                    im[2 * k + ch] = std::sin(p0);
                }
            }
            std::vector<float> buf(480 * 2);
            for (int b = 0; b < 600; ++b) {  // 6 s
                for (std::size_t i = 0; i < 480; ++i) {
                    double out[2] = {0.0, 0.0};
                    for (int k = 0; k < kSines; ++k) {
                        for (int ch = 0; ch < 2; ++ch) {
                            double& r = re[2 * k + ch];
                            double& m = im[2 * k + ch];
                            const double nr = r * c[k] - m * s[k];
                            m = r * s[k] + m * c[k];
                            r = nr;
                            out[ch] += m;
                        }
                    }
                    buf[2 * i] = static_cast<float>(out[0] * 0.01);
                    buf[2 * i + 1] = static_cast<float>(out[1] * 0.01);
                }
                e.process(buf.data(), 480);
            }
        };
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setSpectrumExtension(ext(true, 7600, 0.3));
        noiseRun(e, true);
        const float cutoff = e.spectrumCutoffHz();
        const float start = e.spectrumStartHz();
        std::printf("        extensão automática, ruído cortado em 15,5 kHz: corte %.0f Hz, início %.0f Hz\n", cutoff, start);
        check(cutoff > 14500.0f && cutoff < 17500.0f, "extensão de espectro: detecta o corte do codec");
        check(std::fabs(start - cutoff / 2.0f) < 300.0f, "extensão de espectro: automático começa em corte/2");
        auto fPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& f = *fPtr;
        f.setSpectrumExtension(ext(true, 7600, 0.3));
        noiseRun(f, false);
        std::printf("        ruído completo: corte %.0f Hz, início %.0f Hz\n", f.spectrumCutoffHz(), f.spectrumStartHz());
        check(f.spectrumCutoffHz() == 0.0f && std::fabs(f.spectrumStartHz() - 7600.0f) < 1.0f,
              "extensão de espectro: sem corte, começa no manual");
        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        const double on = clickPeak(c, [&](resonare::Engine& en) { en.setSpectrumExtension(ext(false, 8000, 0.5)); });
        std::printf("        ligar a extensão de espectro: estalo %.2e\n", on);
        check(on < 1e-4, "ligar a extensão de espectro sem estalo");
    }

    // ----------------------------------------------------------- compressor FET
    auto fet = [](double thr, double ratio) {
        resonare::FetCompressorParams p;
        p.enabled = true;
        p.thresholdDb = thr;
        p.ratio = ratio;
        p.autoKnee = false;
        p.kneeDb = 0.0;
        p.attackMs = 0.1;
        p.autoAttack = false;
        p.releaseMs = 100.0;
        p.autoRelease = false;
        p.autoGain = false;
        p.makeupDb = 0.0;
        p.detection = resonare::FetDetection::Peak;
        p.noClip = false;
        p.mix = 1.0;
        return p;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setFetCompressor(fet(-20.0, 4.0));
        // Seno de pico -6 dBFS: 14 dB acima do limiar, 4:1 -> -10,5 dB.
        const auto [l, r] = stereoPeak(e, 100, 0.5, 0.5);
        std::printf("        FET -20 dB 4:1, seno -6 dBFS: saída %.4f (%.2f dB), medidor %.2f dB\n", l,
                    toDb(l / 0.5), e.fetReductionDb());
        check(std::fabs(toDb(l / 0.5) + 10.5) < 0.6, "FET: redução de ganho segue limiar e razão");
        check(std::fabs(e.fetReductionDb() + 10.5f) < 0.6f, "FET: medidor de redução");
        check(std::fabs(e.fetInputDb() + 6.0f) < 0.2f, "FET: medidor de entrada");
        const auto [ql, qr] = stereoPeak(e, 100, 0.05, 0.05);
        check(std::fabs(toDb(ql / 0.05)) < 0.1, "FET: abaixo do limiar não mexe");
        auto par = fet(-20.0, 4.0);
        par.mix = 0.5;
        e.setFetCompressor(par);
        const auto [pl, pr] = stereoPeak(e, 100, 0.5, 0.5);
        const double expect = 0.5 * (0.5 + 0.5 * std::pow(10.0, -10.5 / 20.0));
        std::printf("        mistura 50%%: %.4f (esperado %.4f)\n", pl, expect);
        check(std::fabs(pl - expect) < 0.01, "FET: compressão paralela (mistura)");
        check(std::fabs(resonare::FetCompressor::autoMakeupDb(-20.0, 4.0, 4.5) - 7.5) < 1e-9,
              "FET: ganho automático devolve metade da redução em 0 dBFS");
        auto all = fet(-20.0, 4.0);
        all.allButtons = true;
        e.setFetCompressor(all);
        const auto [al, ar] = stereoPeak(e, 100, 0.5, 0.5);
        std::printf("        \"Tudo\": %.4f (%.2f dB)\n", al, toDb(al / 0.5));
        check(toDb(al / 0.5) < -12.0, "FET: \"Tudo\" comprime mais que 4:1");
        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        auto soft = fet(-20.0, 2.0);
        soft.attackMs = 5.0;
        const double on = clickPeak(c, [&](resonare::Engine& en) { en.setFetCompressor(soft); });
        std::printf("        ligar o compressor FET: estalo %.2e\n", on);
        check(on < 1e-3, "ligar o compressor FET sem estalo");
    }

    // ----------------------------------------------------------- reverberação
    auto verb = [](double room, double amount, double dry, double width, double pre) {
        resonare::ReverbParams p;
        p.enabled = true;
        p.roomSize = room;
        p.amount = amount;
        p.dry = dry;
        p.width = width;
        p.preDelayMs = pre;
        return p;
    };
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setReverb(verb(0.55, 0.0, 1.0, 1.0, 12));
        check(std::fabs(toDb(rmsAfter(e, 1000))) < 0.05, "reverb com quantidade 0: só o som original");

        // Resposta ao impulso (só a cauda: som original em 0).
        auto rPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& r = *rPtr;
        r.setReverb(verb(0.55, 0.5, 0.0, 1.0, 20));
        std::vector<float> silence(480 * 2, 0.0f);
        r.process(silence.data(), 480);
        const std::size_t len = 48000 * 2;
        std::vector<float> ir(len * 2, 0.0f);
        ir[0] = 1.0f;
        ir[1] = 1.0f;
        for (std::size_t done = 0; done < len; done += 480) r.process(ir.data() + 2 * done, 480);
        std::size_t first = 0;
        while (first < len && std::fabs(ir[2 * first]) < 1e-7f) ++first;
        const std::size_t latency = r.latencyFrames();
        std::printf("        reverb: primeira amostra da cauda em %zu (pré-atraso 20 ms = 960 + latência %zu)\n", first,
                    latency);
        check(first >= 960 + latency, "reverb: pré-atraso");
        auto energy = [&](double t0, double t1) {
            double s = 0.0;
            for (std::size_t i = static_cast<std::size_t>(t0 * kRate); i < static_cast<std::size_t>(t1 * kRate); ++i)
                s += double(ir[2 * i]) * ir[2 * i];
            return s;
        };
        const double early = energy(0.1, 0.2), late = energy(0.6, 0.7);
        const double dropDb = 10.0 * std::log10(early / std::max(late, 1e-30));
        const double rt = 0.5 * 60.0 / dropDb;  // queda em 0,5 s, extrapolada para 60 dB
        std::printf("        reverb tamanho 55%%: queda %.1f dB em 0,5 s -> RT60 ~%.2f s (fórmula %.2f s)\n", dropDb, rt,
                    resonare::Reverb::decaySeconds(0.55));
        check(early > 1e-6 && dropDb > 3.0, "reverb: cauda existe e decai");
        check(rt > 0.5 * resonare::Reverb::decaySeconds(0.55) && rt < 1.6 * resonare::Reverb::decaySeconds(0.55),
              "reverb: tempo de reverberação perto da fórmula do gráfico");
        bool finite = true;
        for (float v : ir) finite = finite && std::isfinite(v) && std::fabs(v) < 4.0f;
        check(finite, "reverb: cauda estável");

        // Largura 0: a cauda sai igual nos dois lados, mesmo com impulso só na esquerda.
        auto mPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& m = *mPtr;
        m.setReverb(verb(0.5, 0.5, 0.0, 0.0, 0));
        std::vector<float> imp(48000 * 2, 0.0f);
        imp[0] = 1.0f;
        for (std::size_t done = 0; done < 48000; done += 480) m.process(imp.data() + 2 * done, 480);
        double diff = 0.0, sum = 0.0;
        for (std::size_t i = 0; i < 48000; ++i) {
            diff += std::fabs(imp[2 * i] - imp[2 * i + 1]);
            sum += std::fabs(imp[2 * i]);
        }
        check(sum > 1e-3 && diff < 1e-3 * sum, "reverb: largura 0 deixa a cauda no centro");

        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        auto subtle = verb(0.3, 0.05, 1.0, 1.0, 0);
        subtle.highCutHz = 3000.0;
        const double on = clickPeak(c, [&](resonare::Engine& en) { en.setReverb(subtle); });
        std::printf("        ligar a reverb: estalo %.2e\n", on);
        check(on < 2e-3, "ligar a reverb sem estalo");
    }

    // --------------------------------------------- os quatro juntos, API C
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setTube(tube(0.5, TC::Warm));
        e.setSpectrumExtension(ext(true, 7600, 0.4));
        e.setFetCompressor(fet(-24.0, 8.0));
        e.setReverb(verb(0.7, 0.3, 1.0, 1.0, 30));
        std::vector<float> buf(480 * 2);
        std::mt19937 rng(5);
        std::uniform_real_distribution<float> u(-0.3f, 0.3f);
        for (auto& v : buf) v = u(rng);
        e.process(buf.data(), 480);
        const long before = gAllocations.load();
        const auto t0 = std::chrono::steady_clock::now();
        for (int k = 0; k < 100; ++k) {  // 1 s de áudio
            if (k % 10 == 0) {
                e.setTube(tube(0.1 * (k / 10), k % 20 == 0 ? TC::Gritty : TC::Soft, 0.8));
                e.setSpectrumExtension(ext(k % 20 == 0, 6000 + 100 * k, 0.5));
                auto f = fet(-30.0 + k * 0.1, 2.0 + k * 0.1);
                f.autoAttack = f.autoRelease = f.autoGain = f.autoKnee = (k % 20 == 0);
                f.detection = static_cast<resonare::FetDetection>(k % 3);
                e.setFetCompressor(f);
                e.setReverb(verb(0.01 * k, 0.3, 0.9, 0.5, k));
            }
            for (auto& v : buf) v = u(rng);
            e.process(buf.data(), 480);
        }
        const double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("        pacote Viper (4 efeitos): 1 s de áudio em %.1f ms\n", secs * 1000);
        check(gAllocations.load() == before, "pacote Viper: process() e set*() não alocam");
#ifdef NDEBUG
        check(secs < 0.25, "pacote Viper roda em tempo real com folga");
#endif
        bool finite = true;
        for (float v : buf) finite = finite && std::isfinite(v);
        check(finite, "pacote Viper: saída finita");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_set_tube(h, 1, 0.5, 1, 1.0, 0.0, 0.0, 1);
        resonare_set_spectrum_extension(h, 1, 1, 7600.0, 0.3, 3, 0.3);
        resonare_fet_compressor f{1, -30.0, 4.0, 0, 6.0, 1, 0.8, 0, 120.0, 1, 0.0, 1, 1, 1, 1.0};
        resonare_set_fet_compressor(h, &f);
        resonare_set_reverb(h, 1, 0.5, 0.2, 0.4, 1.0, 10.0, 1.0, 80.0, 12000.0);
        std::vector<float> buf(4800 * 2);
        for (std::size_t i = 0; i < 4800; ++i) buf[2 * i] = buf[2 * i + 1] = static_cast<float>(0.5 * std::sin(2 * kPi * 440 * i / kRate));
        resonare_process(h, buf.data(), 4800);
        float hd[4] = {};
        resonare_tube_harmonics(h, resonare_tube_input_peak(h), hd);
        std::printf("        API C: pico na válvula %.2f, 2ª %.1f dB, FET %.1f dB, início %.0f Hz\n",
                    resonare_tube_input_peak(h), hd[0], resonare_fet_reduction_db(h), resonare_spectrum_start_hz(h));
        check(resonare_tube_input_peak(h) > 0.4f && hd[0] > -60.0f && resonare_fet_reduction_db(h) < -1.0f &&
                  resonare_spectrum_start_hz(h) > 0.0f && std::isfinite(buf[0]),
              "API C: válvula, extensão, FET e reverb");
        resonare_destroy(h);
    }
}

// Saturação por banda do EQ, gravador de fita e válvula Duplo (núcleo 0.15.0).
void testSaturation() {
    auto satBand = [](double f, double amount, resonare::SaturationKind kind,
                      resonare::FilterType type = resonare::FilterType::Peaking, double q = 0.9) {
        resonare::EqSaturationBand b;
        b.type = type;
        b.frequencyHz = f;
        b.q = q;
        b.amount = amount;
        b.kind = kind;
        return b;
    };
    auto satParams = [](std::initializer_list<resonare::EqSaturationBand> bands, double dose = 1.0) {
        resonare::EqSaturationParams p;
        p.enabled = true;
        p.dose = dose;
        for (const auto& b : bands) p.bands[p.bandCount++] = b;
        return p;
    };
    using SK = resonare::SaturationKind;
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setEqSaturation(satParams({satBand(120, 0.6, SK::Tube)}));
        const auto buf = runSine(e, 100, 0.5, 0.5);
        const double f1 = toneAmp(buf, 2, 0, 24000, 48000, 100);
        const double h2 = toneAmp(buf, 2, 0, 24000, 48000, 200);
        const double h3 = toneAmp(buf, 2, 0, 24000, 48000, 300);
        std::printf("        saturação válvula 60%% em 120 Hz (100 Hz a -6 dBFS): fundamental %.3f, 2ª %.4f, 3ª %.4f\n",
                    f1, h2, h3);
        check(std::fabs(toDb(f1 / 0.5)) < 3.0, "saturação na curva: grave forte (-6 dBFS) só arredonda um pouco");
        check(h2 / f1 > 0.01, "saturação na curva (válvula): gera a 2ª harmônica");
        const float meter = e.eqSaturationDb(0);
        std::printf("        medidor da banda: %.1f dBFS\n", meter);
        check(meter > -40.0f && e.eqSaturationDb(1) <= -99.0f, "saturação na curva: medidor por banda");

        auto fPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& f = *fPtr;
        f.setEqSaturation(satParams({satBand(120, 0.6, SK::Tape)}));
        const auto bt = runSine(f, 100, 0.5, 0.5);
        const double t1 = toneAmp(bt, 2, 0, 24000, 48000, 100);
        const double t2 = toneAmp(bt, 2, 0, 24000, 48000, 200);
        const double t3 = toneAmp(bt, 2, 0, 24000, 48000, 300);
        std::printf("        saturação fita 60%%: fundamental %.3f, 2ª %.4f, 3ª %.4f\n", t1, t2, t3);
        check(t3 / t1 > t2 / t1 && t2 / t1 < h2 / f1, "saturação na curva (fita): mais ímpares, menos pares");

        // Longe da banda: um agudo forte passa limpo.
        auto gPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& g = *gPtr;
        g.setEqSaturation(satParams({satBand(120, 1.0, SK::Tube)}));
        const auto bf = runSine(g, 3000, 0.5, 0.5);
        const double a1 = toneAmp(bf, 2, 0, 24000, 48000, 3000);
        const double a2 = toDb(toneAmp(bf, 2, 0, 24000, 48000, 6000) / a1);
        std::printf("        3 kHz com a banda de 120 Hz no máximo: 2ª em %.1f dB\n", a2);
        check(a2 < -50.0 && std::fabs(toDb(a1 / 0.5)) < 0.3, "saturação na curva: só a faixa da banda é saturada");

        // Sinal baixo: praticamente transparente.
        auto lPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& l = *lPtr;
        l.setEqSaturation(satParams({satBand(120, 0.5, SK::Tube)}));
        const auto bl = runSine(l, 100, 0.01, 0.01);
        const double l1 = toneAmp(bl, 2, 0, 24000, 48000, 100);
        const double l2 = toDb(toneAmp(bl, 2, 0, 24000, 48000, 200) / l1);
        std::printf("        som baixo (100 Hz a -40 dBFS): nível %+.2f dB, 2ª %.1f dB\n", toDb(l1 / 0.01), l2);
        // Viés gera um pouco de 2ª proporcional ao nível: a -40 dBFS fica abaixo de -80 dBFS.
        check(l2 < -40.0 && std::fabs(toDb(l1 / 0.01)) < 1.0, "saturação na curva: som baixo passa limpo");

        // Dose 0: nada.
        auto dPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& d = *dPtr;
        d.setEqSaturation(satParams({satBand(120, 0.8, SK::Tube)}, 0.0));
        const auto bd = runSine(d, 100, 0.5, 0.5);
        check(toDb(toneAmp(bd, 2, 0, 24000, 48000, 200) / toneAmp(bd, 2, 0, 24000, 48000, 100)) < -80.0,
              "saturação na curva: dose geral 0% desliga");

        // Dose maior = mais harmônicos.
        auto mPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& m = *mPtr;
        m.setEqSaturation(satParams({satBand(120, 0.6, SK::Tube)}, 1.5));
        const auto bm = runSine(m, 100, 0.5, 0.5);
        const double m1 = toneAmp(bm, 2, 0, 24000, 48000, 100);
        std::printf("        dose 150%%: harmônicos %.4f (dose 100%%: %.4f)\n",
                    std::hypot(toneAmp(bm, 2, 0, 24000, 48000, 200), toneAmp(bm, 2, 0, 24000, 48000, 300)) / m1,
                    std::hypot(h2, h3) / f1);
        check(std::hypot(toneAmp(bm, 2, 0, 24000, 48000, 200), toneAmp(bm, 2, 0, 24000, 48000, 300)) / m1 >
                  1.1 * std::hypot(h2, h3) / f1,
              "saturação na curva: dose 150% satura mais");

        // Aliasing: prateleira aguda saturada no máximo com 9 kHz forte, em 4x.
        auto aPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& a = *aPtr;
        auto pa = satParams({satBand(6000, 1.0, SK::Tape, resonare::FilterType::HighShelf)}, 1.5);
        pa.oversampling = 4;
        a.setEqSaturation(pa);
        const auto ba = runSine(a, 9000, 0.5, 0.5);
        const double b1 = toneAmp(ba, 2, 0, 24000, 48000, 9000);
        const double al3 = toDb(toneAmp(ba, 2, 0, 24000, 48000, 3000) / b1);
        const double al21 = toDb(toneAmp(ba, 2, 0, 24000, 48000, 21000) / b1);
        std::printf("        saturação no agudo (4x), 9 kHz: aliasing em 3 kHz %.1f dB, 21 kHz %.1f dB\n", al3, al21);
        check(al3 < -45.0, "saturação na curva: sobreamostragem segura o aliasing");

        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        const double on = clickPeak(c, [&](resonare::Engine& en) {
            en.setEqSaturation(satParams({satBand(500, 0.5, SK::Tube)}));
        });
        std::printf("        ligar a saturação na curva: estalo %.2e\n", on);
        check(on < 2e-3, "ligar a saturação na curva sem estalo");
    }

    // ---------------------------------------------------------- gravador de fita
    auto tape = [](double drive, resonare::TapeSpeed speed, double mix = 1.0) {
        resonare::TapeParams p;
        p.enabled = true;
        p.drive = drive;
        p.speed = speed;
        p.mix = mix;
        return p;
    };
    using TS = resonare::TapeSpeed;
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setTape(tape(0.6, TS::Medium));
        const auto buf = runSine(e, 1000, 0.25, 0.25);
        const double f1 = toneAmp(buf, 2, 0, 24000, 48000, 1000);
        const double h2 = toneAmp(buf, 2, 0, 24000, 48000, 2000);
        const double h3 = toneAmp(buf, 2, 0, 24000, 48000, 3000);
        std::printf("        fita 60%% (1 kHz a -12 dBFS): fundamental %.3f, 2ª %.5f, 3ª %.4f\n", f1, h2, h3);
        check(std::fabs(toDb(f1 / 0.25)) < 2.0, "fita: volume automático mantém o nível");
        check(h3 / f1 > 0.003 && h3 > h2, "fita: gera harmônicos, mais ímpares que pares");
        const auto m = resonare::TapeMachine::meter(tape(0.6, TS::Medium), 0.25);
        std::printf("        medidor da fita: compressão %.2f dB, harmônicos %.1f dB (som: %.1f dB)\n", m.compressionDb,
                    m.harmonicsDb, toDb(h3 / f1));
        check(m.compressionDb < -0.1 && std::fabs(m.harmonicsDb - toDb(std::hypot(h2, h3) / f1)) < 6.0,
              "fita: medidor de compressão e harmônicos");
        check(resonare::TapeMachine::meter(tape(0.6, TS::Medium), 0.0).harmonicsDb <= -119.0,
              "fita: medidor sem som mostra nada");

        auto bPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& b = *bPtr;
        b.setTape(tape(0.0, TS::Slow));
        const auto bb = runSine(b, 40, 0.02, 0.02);
        const double bump = toDb(toneAmp(bb, 2, 0, 24000, 48000, 40) / 0.02);
        auto hPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& hi = *hPtr;
        hi.setTape(tape(0.0, TS::Slow));
        const auto bh = runSine(hi, 15000, 0.02, 0.02);
        const double soft = toDb(toneAmp(bh, 2, 0, 24000, 48000, 15000) / 0.02);
        std::printf("        fita 19 cm/s: grave em 40 Hz %+.2f dB, agudo em 15 kHz %+.2f dB\n", bump, soft);
        check(std::fabs(bump - resonare::TapeMachine::bumpDb(TS::Slow)) < 0.6, "fita: inchaço do grave na velocidade");
        check(soft < -3.0, "fita lenta: agudo mais macio");

        // Chiado só com música; oscilação mantém o volume.
        auto sPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& sil = *sPtr;
        auto ph = tape(0.4, TS::Medium);
        ph.hiss = 1.0;
        ph.wow = 1.0;
        sil.setTape(ph);
        std::vector<float> zero(48000 * 2, 0.0f);
        for (std::size_t d = 0; d < 48000; d += 480) sil.process(zero.data() + 2 * d, 480);
        double zmax = 0;
        for (float v : zero) zmax = std::max(zmax, double(std::fabs(v)));
        const auto bw = runSine(sil, 1000, 0.25, 0.25);
        double rms = 0;
        for (std::size_t i = 24000; i < 48000; ++i) rms += double(bw[2 * i]) * bw[2 * i];
        rms = std::sqrt(rms / 24000) * std::sqrt(2.0);
        std::printf("        fita com chiado e oscilação: silêncio %.2e, nível com música %+.2f dB\n", zmax, toDb(rms / 0.25));
        check(zmax < 1e-6, "fita: chiado não aparece no silêncio");
        check(std::fabs(toDb(rms / 0.25)) < 2.0, "fita: oscilação mantém o volume");

        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& c = *cPtr;
        const double on = clickPeak(c, [&](resonare::Engine& en) { en.setTape(tape(0.3, TS::Medium)); });
        std::printf("        ligar a fita: estalo %.2e\n", on);
        check(on < 2e-3, "ligar a fita sem estalo");
    }

    // ------------------------------------------------------------ válvula Duplo
    {
        auto tube = [](resonare::TubeCharacter c, double density, double air) {
            resonare::TubeParams p;
            p.enabled = true;
            p.drive = 0.45;
            p.character = c;
            p.density = density;
            p.air = air;
            return p;
        };
        using TC = resonare::TubeCharacter;
        auto wPtr = std::make_unique<resonare::Engine>(kRate, 2);
        auto dPtr = std::make_unique<resonare::Engine>(kRate, 2);
        wPtr->setTube(tube(TC::Warm, 0.6, 0.0));
        dPtr->setTube(tube(TC::Dual, 0.6, 0.0));
        const auto bw = runSine(*wPtr, 1000, 0.25, 0.25);
        const auto bd = runSine(*dPtr, 1000, 0.25, 0.25);
        const double w1 = toneAmp(bw, 2, 0, 24000, 48000, 1000), w2 = toneAmp(bw, 2, 0, 24000, 48000, 2000);
        const double d1 = toneAmp(bd, 2, 0, 24000, 48000, 1000), d2 = toneAmp(bd, 2, 0, 24000, 48000, 2000);
        const double d3 = toneAmp(bd, 2, 0, 24000, 48000, 3000), w3 = toneAmp(bw, 2, 0, 24000, 48000, 3000);
        std::printf("        válvula Duplo (densidade 60%%): 2ª %.4f, 3ª %.4f (quente: %.4f, %.4f)\n", d2 / d1, d3 / d1,
                    w2 / w1, w3 / w1);
        check(std::fabs(toDb(d1 / 0.25)) < 2.0, "válvula Duplo: volume automático");
        check(std::hypot(d2, d3) / d1 > std::hypot(w2, w3) / w1, "válvula Duplo: a 2ª válvula soma harmônicos");
        const auto hd = resonare::TubeSimulator::harmonicsDb(tube(TC::Dual, 0.6, 0.0), 0.25);
        check(std::fabs(hd[0] - toDb(d2 / d1)) < 3.0, "válvula Duplo: medidor bate com o som");
        auto aPtr = std::make_unique<resonare::Engine>(kRate, 2);
        aPtr->setTube(tube(TC::Dual, 0.0, 1.0));
        auto t = tube(TC::Dual, 0.0, 1.0);
        t.drive = 0.0;
        aPtr->setTube(t);
        const auto ba = runSine(*aPtr, 16000, 0.01, 0.01);
        const double air = toDb(toneAmp(ba, 2, 0, 24000, 48000, 16000) / 0.01);
        std::printf("        válvula Duplo, Ar 100%%: 16 kHz %+.2f dB\n", air);
        check(air > 2.0 && air < 7.0, "válvula Duplo: Ar abre os agudos");
        auto cPtr = std::make_unique<resonare::Engine>(kRate, 2);
        cPtr->setTube(tube(TC::Warm, 0.4, 0.3));
        const double sw = clickPeak(*cPtr, [&](resonare::Engine& en) { en.setTube(tube(TC::Dual, 0.4, 0.3)); });
        std::printf("        trocar Quente -> Duplo: estalo %.2e\n", sw);
        check(sw < 5e-3, "válvula: trocar para Duplo sem estalo");
    }

    // ----------------------------------------------- tudo junto, sem alocar
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        auto many = satParams({satBand(80, 0.4, SK::Tape, resonare::FilterType::LowShelf),
                               satBand(120, 0.55, SK::Tape), satBand(3000, 0.3, SK::Tube, resonare::FilterType::Peaking, 1.4),
                               satBand(10000, 0.2, SK::Tube, resonare::FilterType::HighShelf)});
        e.setEqSaturation(many);
        e.setTape(tape(0.4, TS::Slow));
        std::vector<float> buf(480 * 2);
        std::mt19937 rng(9);
        std::uniform_real_distribution<float> u(-0.4f, 0.4f);
        for (auto& v : buf) v = u(rng);
        e.process(buf.data(), 480);
        const long before = gAllocations.load();
        const auto t0 = std::chrono::steady_clock::now();
        for (int k = 0; k < 100; ++k) {
            if (k % 10 == 0) {
                many.dose = 0.1 * (k / 10);
                many.bands[1].frequencyHz = 100 + 5 * k;
                many.bands[0].kind = k % 20 == 0 ? SK::Tube : SK::Tape;
                many.oversampling = k == 50 ? 4 : many.oversampling;
                e.setEqSaturation(many);
                auto tp = tape(0.05 * (k / 10), static_cast<TS>(k / 10 % 3));
                tp.wow = 0.3;
                tp.hiss = 0.5;
                e.setTape(tp);
                resonare::TubeParams tb;
                tb.enabled = true;
                tb.character = resonare::TubeCharacter::Dual;
                tb.density = 0.05 * k;
                e.setTube(tb);
            }
            for (auto& v : buf) v = u(rng);
            e.process(buf.data(), 480);
        }
        const double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("        saturação (4 bandas, até 4x) + fita + válvula Duplo: 1 s de áudio em %.1f ms\n", secs * 1000);
        check(gAllocations.load() == before, "saturação e fita: process() e set*() não alocam");
#ifdef NDEBUG
        check(secs < 0.25, "saturação e fita rodam em tempo real com folga");
#endif
        bool finite = true;
        for (float v : buf) finite = finite && std::isfinite(v);
        check(finite, "saturação e fita: saída finita");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_saturation_band b{RESONARE_FILTER_PEAKING, 440.0, 1.0, 3.0, 0.7, 0};
        resonare_set_eq_saturation(h, 1, &b, 1, 1.0, 1.0, 1, 2, 0.0, 0);
        resonare_set_tape(h, 1, 0.5, 1, 1.0, 1.0, 0.0, 0.0, 0.0, 1);
        resonare_set_tube(h, 1, 0.4, 3, 1.0, 0.0, 0.0, 1);
        resonare_set_tube_dual(h, 0.5, 0.2);
        std::vector<float> buf(4800 * 2);
        for (std::size_t i = 0; i < 4800; ++i) buf[2 * i] = buf[2 * i + 1] = static_cast<float>(0.5 * std::sin(2 * kPi * 440 * i / kRate));
        resonare_process(h, buf.data(), 4800);
        float tm[2] = {};
        resonare_tape_meter(h, resonare_tape_input_peak(h), tm);
        std::printf("        API C: saturação %.1f dBFS, fita %.2f dB / %.1f dB\n", resonare_eq_saturation_db(h, 0), tm[0], tm[1]);
        check(resonare_eq_saturation_db(h, 0) > -60.0f && tm[1] > -80.0f && std::isfinite(buf[0]),
              "API C: saturação na curva, fita e válvula Duplo");
        resonare_destroy(h);
    }
}

int main() {
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        check(std::fabs(toDb(peakAfter(e, 1000))) < 0.05, "sem bandas: sinal inalterado");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setBands({{resonare::FilterType::Peaking, 1000, 6.0, 1.0}});
        const double db = toDb(peakAfter(e, 1000));
        check(std::fabs(db - 6.0) < 0.2, "peaking +6 dB em 1 kHz: ganho ~6 dB na frequência central");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setBands({{resonare::FilterType::Peaking, 1000, 6.0, 1.0}});
        check(std::fabs(toDb(peakAfter(e, 50))) < 0.5, "peaking em 1 kHz: 50 Hz quase intocado");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setPreampDb(-6.0);
        check(std::fabs(toDb(peakAfter(e, 1000)) + 6.0) < 0.05, "pré-amplificação -6 dB");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setBands({{resonare::FilterType::LowShelf, 100, 8.0, 0.7071}});
        check(std::fabs(toDb(peakAfter(e, 30)) - 8.0) < 0.5, "low shelf +8 dB: graves reforçados");
    }
    {
        check(resonare_create(0.0, 2) == nullptr, "API C rejeita taxa de amostragem inválida");
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_band band{RESONARE_FILTER_HIGH_PASS, 200.0, 0.0, 0.7071, 0};
        resonare_set_bands(h, &band, 1);
        float frame[2] = {0.5f, 0.5f};
        resonare_process(h, frame, 1);
        check(h != nullptr && frame[0] < 0.5f, "API C cria, configura e processa");
        resonare_destroy(h);
    }

    // --- EQ por canal (perfil auditivo: uma curva por ouvido) ---
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::BiquadParams left{resonare::FilterType::Peaking, 4000, 9.0, 1.4};
        left.channelMask = 1;
        resonare::BiquadParams right{resonare::FilterType::Peaking, 4000, 3.0, 1.4};
        right.channelMask = 2;
        e.setBands({left, right});
        const auto [l, r] = peakLR(e, 4000);
        check(std::fabs(toDb(l) - 9.0) < 0.3 && std::fabs(toDb(r) - 3.0) < 0.3,
              "EQ por canal: +9 dB só na esquerda e +3 dB só na direita");
        // Trocar a máscara é mudança de estrutura (crossfade) e chega ao fim certa.
        left.channelMask = 2;
        right.channelMask = 1;
        e.setBands({left, right});
        const auto [l2, r2] = peakLR(e, 4000);
        check(std::fabs(toDb(l2) - 3.0) < 0.3 && std::fabs(toDb(r2) - 9.0) < 0.3,
              "EQ por canal: trocar os lados troca os ganhos");
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_band b{RESONARE_FILTER_PEAKING, 1000.0, 12.0, 1.0, 2};
        resonare_set_bands(h, &b, 1);
        std::vector<float> buf(9600);
        for (std::size_t i = 0; i < 4800; ++i) buf[2 * i] = buf[2 * i + 1] = static_cast<float>(0.1 * std::sin(2 * kPi * 1000 * i / kRate));
        resonare_process(h, buf.data(), 4800);
        double pl = 0, pr = 0;
        for (std::size_t i = 2400; i < 4800; ++i) {
            pl = std::fmax(pl, std::fabs(buf[2 * i]));
            pr = std::fmax(pr, std::fabs(buf[2 * i + 1]));
        }
        check(pl < 0.11 && pr > 0.35, "API C: channel_mask 2 age só na direita");
        resonare_destroy(h);
    }

    // --- Troca de parâmetros sem estalos ---
    const resonare::BiquadParams flat200{resonare::FilterType::Peaking, 500, 0.0, 1.0};
    const resonare::BiquadParams boost200{resonare::FilterType::Peaking, 500, 12.0, 1.0};
    {
        auto run = [&](double smoothingMs) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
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
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            return clickPeak(e, [&](resonare::Engine& en) { en.setPreampDb(-12.0); });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        pré-amp 0 -> -12 dB: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 100.0 && soft < 1e-4, "troca de pré-amplificação sem estalo");
    }
    {
        auto run = [&](double smoothingMs) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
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
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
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
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const resonare::BiquadParams many[3] = {
            {resonare::FilterType::LowShelf, 80, 6.0, 0.7071},
            {resonare::FilterType::Peaking, 1000, -3.0, 1.0},
            {resonare::FilterType::HighShelf, 10000, 4.0, 0.7071}};
        const double soft = clickPeak(e, [&](resonare::Engine& en) { en.setBands(many, 3); });
        check(soft < 2e-4, "mudar o número de bandas (crossfade) sem estalo");
    }
    {
        // Depois da rampa, o ganho chega exatamente ao valor pedido.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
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
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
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

    // --- Reforço de graves ---
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::BassParams b;
        b.enabled = true;
        b.gainDb = 6.0;
        b.frequencyHz = 120.0;
        b.dynamic = false;
        e.setBass(b);
        const double low = toDb(peakAfter(e, 30));
        const double mid = toDb(peakAfter(e, 2000));
        std::printf("        graves +6 dB em 120 Hz: 30 Hz %+.2f dB, 2 kHz %+.2f dB\n", low, mid);
        check(std::fabs(low - 6.0) < 0.6, "graves +6 dB: 30 Hz reforçado ~6 dB");
        check(std::fabs(mid) < 0.2, "graves: 2 kHz intocado");
    }
    {
        // Grave já forte (40 Hz a -6 dBFS) com +12 dB: o modo dinâmico segura.
        auto run = [&](bool dynamic) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            resonare::BassParams b;
            b.enabled = true;
            b.gainDb = 12.0;
            b.frequencyHz = 100.0;
            b.dynamic = dynamic;
            e.setBass(b);
            SineSource src;
            src.freq = 40.0;
            src.amp = 0.5;
            std::vector<float> buf(48000 * 2);
            src.fill(buf.data(), 48000, 2);
            e.process(buf.data(), 48000);
            double peak = 0;
            for (std::size_t i = 24000; i < 48000; ++i) peak = std::fmax(peak, std::fabs(buf[2 * i]));
            return peak;
        };
        const double stat = run(false), dyn = run(true);
        std::printf("        40 Hz a 0,5 com +12 dB: pico %.2f estático, %.2f dinâmico\n", stat, dyn);
        check(stat > 1.5, "graves estáticos: +12 dB aplicados por inteiro");
        check(dyn < 0.75, "graves dinâmicos: grave forte não passa de ~-3 dBFS");
    }
    {
        // Grave baixo com modo dinâmico: recebe o reforço inteiro.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::BassParams b;
        b.enabled = true;
        b.gainDb = 6.0;
        b.frequencyHz = 120.0;
        b.dynamic = true;
        e.setBass(b);
        check(std::fabs(toDb(peakAfter(e, 30)) - 6.0) < 0.6, "graves dinâmicos: sinal baixo ganha o reforço inteiro");
    }
    {
        auto run = [&](double smoothingMs, auto change) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            resonare::BassParams b;
            b.enabled = true;
            b.gainDb = 6.0;
            b.frequencyHz = 60.0;
            e.setBass(b);
            return clickPeak(e, change);
        };
        auto gain = [](resonare::Engine& en) {
            resonare::BassParams b;
            b.enabled = true;
            b.gainDb = 18.0;
            b.frequencyHz = 400.0;
            en.setBass(b);
        };
        const double hard = run(0.0, gain), soft = run(20.0, gain);
        std::printf("        graves 6 dB/60 Hz -> 18 dB/400 Hz: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 20.0 && soft < 3e-5, "mudar ganho e frequência dos graves sem estalo");
        auto off = [](resonare::Engine& en) { en.setBass({}); };
        const double offSoft = run(20.0, off);
        check(offSoft < 2e-5, "desligar os graves sem estalo");
    }

    // --- Limitador ---
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const std::size_t lat = e.latencyFrames();
        check(lat == 72, "latência fixa de 1,5 ms (72 quadros a 48 kHz)");
        std::vector<float> buf(200 * 2, 0.0f);
        buf[0] = buf[1] = 0.5f;
        e.process(buf.data(), 200);
        std::size_t at = 0;
        for (std::size_t i = 0; i < 200; ++i) {
            if (buf[2 * i] != 0.0f) at = i;
        }
        check(at == lat && std::fabs(buf[2 * at] - 0.5f) < 1e-6, "impulso sai intacto, atrasado pela latência");
    }
    {
        // Seno de 0,25 com +12 dB de ganho (vai a 1,0): fica no teto de -1 dBFS.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LimiterParams l;
        l.enabled = true;
        l.driveDb = 12.0;
        l.ceilingDb = -1.0;
        e.setLimiter(l);
        const double peak = peakAfter(e, 1000) * 0.25;
        const double ceiling = std::pow(10.0, -1.0 / 20.0);
        std::printf("        maximizador +12 dB: pico %.4f (teto %.4f), redução %.1f dB\n", peak, ceiling,
                    e.limiterGainReductionDb());
        check(peak <= ceiling + 1e-5 && peak > ceiling - 0.05, "maximizador: sinal empurrado até o teto, sem passar");
        check(std::fabs(e.limiterGainReductionDb() + 1.0) < 0.2, "medidor mostra a redução de ganho (~1 dB)");
    }
    {
        // Sinal abaixo do teto: limitador não mexe.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LimiterParams l;
        l.enabled = true;
        e.setLimiter(l);
        check(std::fabs(toDb(peakAfter(e, 1000))) < 0.01, "limitador: sinal abaixo do teto inalterado");
    }
    {
        // Pior caso: rajadas, transientes e ruído muito acima do teto, com EQ e
        // graves empurrando ainda mais. Nenhuma amostra pode passar do teto.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setBands({{resonare::FilterType::Peaking, 3000, 12.0, 2.0}});
        resonare::BassParams b;
        b.enabled = true;
        b.gainDb = 18.0;
        b.dynamic = false;
        e.setBass(b);
        resonare::LimiterParams l;
        l.enabled = true;
        l.driveDb = 6.0;
        l.ceilingDb = -3.0;
        l.releaseMs = 20.0;
        e.setLimiter(l);
        std::mt19937 rng(7);
        std::uniform_real_distribution<float> noise(-1.0f, 1.0f);
        std::vector<float> buf(256 * 2);
        double worst = 0.0;
        for (int block = 0; block < 2000; ++block) {
            const float amp = (block % 37 < 5) ? 1.0f : (block % 11 == 0 ? 0.0f : 0.2f);
            for (std::size_t i = 0; i < 256; ++i) {
                const bool spike = rng() % 500 == 0;
                buf[2 * i] = spike ? 1.0f : amp * noise(rng);
                buf[2 * i + 1] = amp * noise(rng);
            }
            e.process(buf.data(), 256);
            if (block > 0) {
                for (float x : buf) worst = std::fmax(worst, std::fabs(x));
            }
        }
        const double ceiling = std::pow(10.0, -3.0 / 20.0);
        std::printf("        pior caso: pico %.5f, teto %.5f\n", worst, ceiling);
        check(worst <= ceiling * (1.0 + 1e-5), "limitador: nenhuma amostra passa do teto");
    }
    {
        auto run = [&](double smoothingMs, auto change) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            return clickPeak(e, change);
        };
        auto on = [](resonare::Engine& en) {
            resonare::LimiterParams l;
            l.enabled = true;
            l.driveDb = 6.0;  // 0,3 -> 0,6: ainda abaixo do teto
            en.setLimiter(l);
        };
        const double hard = run(0.0, on), soft = run(20.0, on);
        std::printf("        ligar limitador com +6 dB: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 50.0 && soft < 1e-4, "ligar o limitador e mudar o ganho sem estalo");
    }
    {
        // Seno de 500 Hz forte contra o teto: a limitação em si não pode estalar.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LimiterParams l;
        l.enabled = true;
        l.driveDb = 0.0;
        l.ceilingDb = -12.0;
        e.setLimiter(l);
        const double click = clickPeak(e, [](resonare::Engine& en) {
            resonare::LimiterParams m;
            m.enabled = true;
            m.ceilingDb = -18.0;
            en.setLimiter(m);
        });
        std::printf("        limitando um seno e baixando o teto: estalo %.2e\n", click);
        check(click < 1e-4, "limitação e troca de teto sem estalo");
    }
    {
        auto run = [&](double smoothingMs) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            resonare::LimiterParams l;
            l.enabled = true;
            l.driveDb = 6.0;
            e.setLimiter(l);
            return clickPeak(e, [&](resonare::Engine& en) { en.setEnabled(false); });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        desligar o motor com limitador: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 100.0 && soft < 1e-4, "desligar o motor com limitador sem estalo (latência constante)");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_set_limiter(h, 1, 24.0, -6.0, 50.0);
        resonare_set_bass(h, 1, 6.0, 80.0, 1);
        std::vector<float> buf(4800 * 2, 0.9f);
        resonare_process(h, buf.data(), 4800);
        check(resonare_latency_frames(h) == 72 && buf.back() <= 0.5012f && resonare_limiter_reduction_db(h) < -20.0f,
              "API C: graves e limitador");
        resonare_destroy(h);
    }

    // --- Compressor multibanda ---
    auto flatCompressor = [] {
        resonare::CompressorParams c;
        c.enabled = true;
        for (auto& b : c.bands) {
            b.thresholdDb = 0.0;
            b.ratio = 1.0;
            b.gainDb = 0.0;
        }
        return c;
    };
    {
        // Sem comprimir, as 3 bandas somadas voltam planas (só a fase muda).
        double worst = 0.0;
        for (double f : {40.0, 200.0, 600.0, 3000.0, 12000.0}) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setCompressor(flatCompressor());
            worst = std::fmax(worst, std::fabs(toDb(rmsAfter(e, f))));
        }
        std::printf("        compressor sem atuar: desvio máximo %.3f dB (40 Hz a 12 kHz)\n", worst);
        check(worst < 0.1, "compressor: bandas somadas voltam planas");
    }
    {
        // Médios: limiar -30, razão 4. Seno de 1 kHz a -12 dBFS: 18 dB acima,
        // redução esperada 18 * (1 - 1/4) = 13,5 dB.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        auto c = flatCompressor();
        c.bands[1].thresholdDb = -30.0;
        c.bands[1].ratio = 4.0;
        e.setCompressor(c);
        const double mid = toDb(peakAfter(e, 1000));
        const float meter = e.compressorReductionDb(1);
        const double low = toDb(peakAfter(e, 40));
        std::printf("        médios -30 dB 4:1: 1 kHz %+.2f dB (medidor %.1f dB), 40 Hz %+.2f dB\n", mid, meter, low);
        check(std::fabs(mid + 13.5) < 1.0, "compressor: médios comprimidos na razão pedida");
        check(std::fabs(meter + 13.5) < 1.5, "compressor: medidor da banda mostra a redução");
        check(std::fabs(low) < 0.5, "compressor: graves não são afetados pela banda dos médios");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        auto c = flatCompressor();
        c.bands[2].gainDb = 6.0;
        e.setCompressor(c);
        const double hi = toDb(rmsAfter(e, 12000));
        const double lo = toDb(rmsAfter(e, 60));
        check(std::fabs(hi - 6.0) < 0.3 && std::fabs(lo) < 0.3, "compressor: ganho de compensação só na banda dele");
    }
    {
        auto run = [&](double smoothingMs) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            return clickPeak(e, [&](resonare::Engine& en) {
                resonare::CompressorParams c;
                c.enabled = true;
                c.bands[1].thresholdDb = -30.0;
                c.bands[1].ratio = 4.0;
                en.setCompressor(c);
            });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        ligar o compressor: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < hard / 10.0 && soft < 2e-4, "ligar o compressor sem estalo");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        auto c = flatCompressor();
        e.setCompressor(c);
        const double click = clickPeak(e, [&](resonare::Engine& en) {
            auto m = c;
            m.lowCrossoverHz = 700.0;
            m.highCrossoverHz = 6000.0;
            m.bands[1].thresholdDb = -20.0;
            m.bands[1].ratio = 3.0;
            m.bands[1].gainDb = 4.0;
            en.setCompressor(m);
        });
        std::printf("        mexer em cruzamentos, limiar e ganho: estalo %.2e\n", click);
        check(click < 1e-4, "mudar cruzamentos e parâmetros do compressor sem estalo");
    }

    // --- Nivelador de volume ---
    auto runLeveler = [&](double amp, double seconds, resonare::Engine& e) {
        SineSource src;
        src.freq = 1000.0;
        src.amp = amp;
        std::vector<float> buf(480 * 2);
        const int blocks = static_cast<int>(seconds * 100);
        double peak = 0.0;
        for (int b = 0; b < blocks; ++b) {
            src.fill(buf.data(), 480, 2);
            e.process(buf.data(), 480);
            if (b >= blocks - 20) {
                for (std::size_t i = 0; i < 480; ++i) peak = std::fmax(peak, std::fabs(buf[2 * i]));
            }
        }
        return peak / amp;
    };
    resonare::LevelerParams fastLeveler;
    fastLeveler.enabled = true;
    fastLeveler.speedDbPerS = 20.0;
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setLeveler(fastLeveler);
        const double g = toDb(runLeveler(0.01, 3.0, e));
        std::printf("        música baixa (-40 dBFS): ganho %+.1f dB (medidor %+.1f)\n", g, e.levelerGainDb());
        check(std::fabs(g - 12.0) < 0.3, "nivelador: som baixo sobe até o ganho máximo");
        check(std::fabs(e.levelerGainDb() - 12.0) < 0.3, "nivelador: medidor mostra o ganho");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setLeveler(fastLeveler);
        const double g = toDb(runLeveler(0.5, 2.0, e));
        // Seno de 0,5 nos dois canais = -6,0 LUFS; alvo -16: desce 10 dB.
        std::printf("        música alta (-6 dBFS de pico): ganho %+.1f dB\n", g);
        check(std::fabs(g + 10.0) < 0.5, "nivelador: som alto desce até o alvo (LUFS)");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setLeveler(fastLeveler);
        runLeveler(0.00005, 2.0, e);  // -86 dBFS: ruído de fundo
        check(std::fabs(e.levelerGainDb()) < 0.01, "nivelador: silêncio/ruído não puxa o ganho");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::LevelerParams slow;
        slow.enabled = true;
        slow.speedDbPerS = 3.0;
        e.setLeveler(slow);
        const double g = toDb(runLeveler(0.01, 1.0, e));
        check(g > 1.5 && g < 4.5, "nivelador: velocidade de subida respeitada (~3 dB/s)");
    }
    {
        auto run = [&](double smoothingMs) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            return clickPeak(e, [&](resonare::Engine& en) { en.setLeveler(fastLeveler); });
        };
        const double click = run(20.0);
        std::printf("        ligar o nivelador: estalo %.2e\n", click);
        check(click < 1e-5, "ligar o nivelador sem estalo");
    }

    // --- Crossfeed ---
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::CrossfeedParams x;
        x.enabled = true;
        e.setCrossfeed(x);
        const auto [l100, r100] = stereoPeak(e, 100, 0.25, 0.25);
        const auto [l8k, r8k] = stereoPeak(e, 8000, 0.25, 0.25);
        std::printf("        crossfeed, som mono: 100 Hz %+.2f dB, 8 kHz %+.2f dB\n", toDb(l100 / 0.25),
                    toDb(l8k / 0.25));
        check(std::fabs(toDb(l100 / 0.25)) < 0.3 && std::fabs(toDb(r100 / 0.25)) < 0.3,
              "crossfeed: som mono mantém o volume nos graves");
        check(toDb(l8k / 0.25) > -2.5 && toDb(l8k / 0.25) < 0.5, "crossfeed: som mono quase intacto nos agudos");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::CrossfeedParams x;
        x.enabled = true;
        x.feedDb = 4.5;
        e.setCrossfeed(x);
        const auto [l, r] = stereoPeak(e, 100, 0.25, 0.0);
        const auto [lh, rh] = stereoPeak(e, 8000, 0.25, 0.0);
        const double sepLow = toDb(l / r), sepHigh = toDb(lh / rh);
        std::printf("        só no canal esquerdo: separação %.1f dB em 100 Hz, %.1f dB em 8 kHz\n", sepLow, sepHigh);
        check(std::fabs(sepLow - 4.5) < 0.5, "crossfeed: graves passam para o outro lado com a separação pedida");
        check(sepHigh > 15.0, "crossfeed: agudos quase não passam para o outro lado");
    }
    {
        auto run = [&](double smoothingMs) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            e.setSmoothingMs(smoothingMs);
            return clickPeak(e, [&](resonare::Engine& en) {
                resonare::CrossfeedParams x;
                x.enabled = true;
                x.feedDb = 1.0;
                en.setCrossfeed(x);
            });
        };
        const double hard = run(0.0), soft = run(20.0);
        std::printf("        ligar o crossfeed: estalo %.2e sem rampa, %.2e com rampa\n", hard, soft);
        check(soft < 1e-4, "ligar o crossfeed sem estalo");
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::CrossfeedParams x;
        x.enabled = true;
        e.setCrossfeed(x);
        const double move = clickPeak(e, [&](resonare::Engine& en) {
            auto m = x;
            m.cutoffHz = 300.0;
            m.feedDb = 12.0;
            en.setCrossfeed(m);
        });
        std::printf("        mexer no corte e no nível do crossfeed: estalo %.2e\n", move);
        check(move < 1e-4, "mudar corte e nível do crossfeed sem estalo");
    }
    {
        resonare_engine* h = resonare_create(kRate, 2);
        const resonare_compressor_band bands[RESONARE_COMPRESSOR_BANDS] = {
            {-20.0, 4.0, 0.0}, {-20.0, 4.0, 0.0}, {-20.0, 4.0, 0.0}};
        resonare_set_compressor(h, 1, 150.0, 4000.0, 5.0, 100.0, bands);
        resonare_set_leveler(h, 1, -16.0, 6.0, 3.0, 1);
        resonare_set_crossfeed(h, 1, 700.0, 4.5);
        std::vector<float> buf(4800 * 2);
        for (std::size_t i = 0; i < 4800; ++i) buf[2 * i] = buf[2 * i + 1] = static_cast<float>(0.5 * std::sin(i * 0.1));
        resonare_process(h, buf.data(), 4800);
        check(resonare_compressor_reduction_db(h, 1) < -1.0f && resonare_leveler_gain_db(h) <= 0.0f,
              "API C: compressor, nivelador e crossfeed");
        resonare_destroy(h);
    }

    // --- Sem alocação ---
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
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
            resonare::BassParams bp;
            bp.enabled = k % 4 != 0;
            bp.gainDb = k % 13;
            bp.frequencyHz = 40.0 + 10.0 * k;
            bp.dynamic = k % 3 == 0;
            e.setBass(bp);
            resonare::LimiterParams lp;
            lp.enabled = k % 6 != 0;
            lp.driveDb = k % 10;
            lp.ceilingDb = -(k % 5);
            e.setLimiter(lp);
            resonare::CompressorParams cp;
            cp.enabled = k % 5 != 0;
            cp.lowCrossoverHz = 60.0 + 20.0 * k;
            cp.bands[k % 3].ratio = 1.0 + k % 8;
            e.setCompressor(cp);
            resonare::LevelerParams lv;
            lv.enabled = k % 7 != 0;
            lv.targetDb = -10.0 - k % 15;
            e.setLeveler(lv);
            resonare::CrossfeedParams xf;
            xf.enabled = k % 2 == 0;
            xf.feedDb = 1.0 + k % 14;
            e.setCrossfeed(xf);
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
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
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
                resonare::BassParams bp;
                bp.enabled = rng() % 3 != 0;
                bp.gainDb = gain(rng) + 12.0;
                bp.frequencyHz = 40.0 + rng() % 300;
                bp.dynamic = rng() % 2 == 0;
                e.setBass(bp);
                resonare::LimiterParams lp;
                lp.enabled = rng() % 4 != 0;
                lp.driveDb = gain(rng) + 12.0;
                lp.ceilingDb = -gain(rng) / 2 - 6.0;
                e.setLimiter(lp);
                resonare::CompressorParams cp;
                cp.enabled = rng() % 3 != 0;
                cp.highCrossoverHz = 1000.0 + rng() % 7000;
                for (auto& b : cp.bands) {
                    b.thresholdDb = -gain(rng) * 2 - 24.0;
                    b.ratio = 1.0 + rng() % 10;
                    b.gainDb = gain(rng) / 2;
                }
                e.setCompressor(cp);
                resonare::LevelerParams lv;
                lv.enabled = rng() % 2 == 0;
                lv.maxGainDb = gain(rng) + 12.0;
                e.setLeveler(lv);
                resonare::CrossfeedParams xf;
                xf.enabled = rng() % 2 == 0;
                xf.cutoffHz = 300.0 + rng() % 700;
                e.setCrossfeed(xf);
                (void)e.limiterGainReductionDb();
                (void)e.levelerGainDb();
                (void)e.compressorReductionDb(1);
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

    {
        // EQ gráfico de 31 bandas (1/3 de oitava, Q 1,41, como no app): o ganho
        // medido bate com a soma das bandas.
        const double hz[31] = {20, 25, 31, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630,
                               800, 1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000,
                               12500, 16000, 20000};
        std::vector<resonare::BiquadParams> bands;
        for (int i = 0; i < 31; ++i) {
            bands.push_back({resonare::FilterType::Peaking, hz[i], (i % 5) * 2.0 - 4.0, 1.41});
        }
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setBands(bands);
        bool ok = true;
        for (double f : {100.0, 1000.0, 5000.0}) {
            auto probePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& probe = *probePtr;
            probe.setBands(bands);
            ok = ok && std::fabs(toDb(peakAfter(probe, f)) - cascadeDb(bands, f)) < 0.3;
        }
        check(ok, "EQ gráfico de 31 bandas: ganho medido = soma das bandas");
    }
    {
        // EQ paramétrico com tipos misturados (passa-alta, sino estreito,
        // prateleira) e troca para 31 bandas e de volta: saída sempre válida.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        std::vector<resonare::BiquadParams> para = {
            {resonare::FilterType::HighPass, 30, 0, 0.71},
            {resonare::FilterType::Peaking, 3150, -6, 8.0},
            {resonare::FilterType::HighShelf, 9000, 3, 0.71},
            {resonare::FilterType::LowPass, 18000, 0, 0.71},
        };
        std::vector<resonare::BiquadParams> many(31, {resonare::FilterType::Peaking, 1000, 2, 1.41});
        SineSource src;
        std::vector<float> buf(960 * 2);
        bool finite = true;
        for (int block = 0; block < 300; ++block) {
            if (block % 50 == 0) e.setBands(block % 100 == 0 ? para : many);
            src.fill(buf.data(), 960, 2);
            e.process(buf.data(), 960);
            for (float x : buf) finite = finite && std::isfinite(x) && std::fabs(x) < 10.0f;
        }
        check(finite, "paramétrico <-> 31 bandas: troca de estrutura com saída válida");
        auto probePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& probe = *probePtr;
        probe.setBands(para);
        check(std::fabs(toDb(peakAfter(probe, 3150)) - cascadeDb(para, 3150)) < 0.3,
              "paramétrico: sino estreito de -6 dB em 3150 Hz");
    }

    // --- Clarity ---
    {
        auto gainAt = [&](resonare::ClarityMode mode, double f) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            resonare::ClarityParams c;
            c.enabled = true;
            c.mode = mode;
            c.gainDb = 6.0;
            c.frequencyHz = 4000.0;
            e.setClarity(c);
            return toDb(rmsAfter(e, f));
        };
        const double n100 = gainAt(resonare::ClarityMode::Natural, 100);
        const double n12k = gainAt(resonare::ClarityMode::Natural, 12000);
        std::printf("        clarity natural +6 dB: 100 Hz %+.2f dB, 12 kHz %+.2f dB\n", n100, n12k);
        check(std::fabs(n100) < 0.1, "clarity natural: graves intactos");
        check(n12k > 4.5 && n12k < 6.5, "clarity natural: agudos reforçados ~6 dB");
        const double p4k = gainAt(resonare::ClarityMode::Presence, 4000);
        const double p100 = gainAt(resonare::ClarityMode::Presence, 100);
        const double p16k = gainAt(resonare::ClarityMode::Presence, 16000);
        std::printf("        clarity presença +6 dB: 100 Hz %+.2f, 4 kHz %+.2f, 16 kHz %+.2f dB\n", p100, p4k, p16k);
        check(p4k > 4.0 && p4k < 6.5, "clarity presença: reforço em volta da frequência");
        check(std::fabs(p100) < 0.2 && p16k < p4k - 2.0, "clarity presença: graves intactos, agudo extremo menos");
        const double b12k = gainAt(resonare::ClarityMode::Bright, 12000);
        const double b100 = gainAt(resonare::ClarityMode::Bright, 100);
        std::printf("        clarity brilho +6 dB: 100 Hz %+.2f dB, 12 kHz %+.2f dB\n", b100, b12k);
        check(std::fabs(b100) < 0.2 && b12k > 4.0, "clarity brilho: agudos reforçados, graves intactos");
    }
    {
        // Brilho gera harmônicos: um seno de 3 kHz ganha energia em 6 kHz.
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 1);
        resonare::Engine& e = *ePtr;
        resonare::ClarityParams c;
        c.enabled = true;
        c.mode = resonare::ClarityMode::Bright;
        c.gainDb = 9.0;
        c.frequencyHz = 2000.0;
        e.setClarity(c);
        const std::size_t frames = 48000;
        std::vector<float> buf(frames);
        for (std::size_t i = 0; i < frames; ++i) buf[i] = static_cast<float>(0.25 * std::sin(2 * kPi * 3000.0 * i / kRate));
        e.process(buf.data(), frames);
        // Correlação com 6 kHz na segunda metade.
        double re = 0, im = 0;
        for (std::size_t i = frames / 2; i < frames; ++i) {
            re += buf[i] * std::cos(2 * kPi * 6000.0 * i / kRate);
            im += buf[i] * std::sin(2 * kPi * 6000.0 * i / kRate);
        }
        const double amp6k = 2.0 * std::sqrt(re * re + im * im) / (frames / 2);
        std::printf("        clarity brilho: harmônico de 6 kHz em %.1f dB do seno\n", toDb(amp6k / 0.25));
        check(toDb(amp6k / 0.25) > -24.0 && toDb(amp6k / 0.25) < -8.0, "clarity brilho: gera harmônicos (discretos)");
    }
    {
        auto onClick = [&](resonare::ClarityMode mode) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            return clickPeak(e, [&](resonare::Engine& en) {
                resonare::ClarityParams c;
                c.enabled = true;
                c.mode = mode;
                c.gainDb = 12.0;
                en.setClarity(c);
            });
        };
        const double nat = onClick(resonare::ClarityMode::Natural), pres = onClick(resonare::ClarityMode::Presence);
        std::printf("        ligar o clarity: estalo %.2e (natural), %.2e (presença)\n", nat, pres);
        check(nat < 1e-4 && pres < 1e-4, "ligar o clarity sem estalo");
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        resonare::ClarityParams c;
        c.enabled = true;
        e.setClarity(c);
        const double sw = clickPeak(e, [&](resonare::Engine& en) {
            auto m = c;
            m.mode = resonare::ClarityMode::Presence;
            m.frequencyHz = 2500.0;
            m.gainDb = 10.0;
            en.setClarity(m);
        });
        std::printf("        trocar modo/frequência do clarity: estalo %.2e\n", sw);
        check(sw < 1e-4, "trocar modo e frequência do clarity sem estalo");
    }

    // --- Otimização de alto-falante ---
    {
        auto gainAt = [&](double f, double vb) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
            resonare::Engine& e = *ePtr;
            resonare::SpeakerParams s;
            s.enabled = true;
            s.cutoffHz = 150.0;
            s.virtualBass = vb;
            s.protect = false;
            e.setSpeaker(s);
            return toDb(rmsAfter(e, f));
        };
        const double at50 = gainAt(50, 0.0), at1k = gainAt(1000, 0.0), at300 = gainAt(300, 0.0);
        std::printf("        alto-falante (corte 150 Hz): 50 Hz %+.1f dB, 300 Hz %+.2f dB, 1 kHz %+.2f dB\n", at50,
                    at300, at1k);
        check(at50 < -30.0, "alto-falante: graves abaixo do corte somem");
        check(std::fabs(at1k) < 0.1 && std::fabs(at300) < 0.5, "alto-falante: médios intactos");
        const double vb60 = gainAt(60, 1.0), novb60 = gainAt(60, 0.0);
        std::printf("        grave virtual em 60 Hz: %+.1f dB (sem: %+.1f dB)\n", vb60, novb60);
        check(vb60 > novb60 + 15.0 && vb60 < 3.0, "alto-falante: grave virtual põe harmônicos no lugar do grave");
    }
    {
        // Proteção: grave forte logo acima do corte é segurado; baixo passa.
        auto peakOut = [&](bool protect, double amp) {
            auto ePtr = std::make_unique<resonare::Engine>(kRate, 1);
            resonare::Engine& e = *ePtr;
            resonare::SpeakerParams s;
            s.enabled = true;
            s.cutoffHz = 150.0;
            s.virtualBass = 0.0;
            s.protect = protect;
            e.setSpeaker(s);
            const std::size_t frames = 48000;
            std::vector<float> buf(frames);
            for (std::size_t i = 0; i < frames; ++i) buf[i] = static_cast<float>(amp * std::sin(2 * kPi * 200.0 * i / kRate));
            e.process(buf.data(), frames);
            double p = 0;
            for (std::size_t i = frames / 2; i < frames; ++i) p = std::fmax(p, std::fabs(buf[i]));
            return p;
        };
        const double loud = toDb(peakOut(true, 0.9) / peakOut(false, 0.9));
        const double quiet = toDb(peakOut(true, 0.1) / peakOut(false, 0.1));
        std::printf("        proteção em 200 Hz: forte %+.1f dB, baixo %+.2f dB\n", loud, quiet);
        check(loud < -3.0, "alto-falante: proteção segura grave forte");
        check(std::fabs(quiet) < 0.1, "alto-falante: proteção não mexe em grave baixo");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const double click = clickPeak(e, [&](resonare::Engine& en) {
            resonare::SpeakerParams s;
            s.enabled = true;
            s.cutoffHz = 250.0;
            en.setSpeaker(s);
        });
        std::printf("        ligar a otimização de alto-falante: estalo %.2e\n", click);
        check(click < 1e-4, "ligar a otimização de alto-falante sem estalo");
    }

    // --- Volume e balanço ---
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        e.setOutput({-6.0, 0.0});
        const auto [l, r] = stereoPeak(e, 1000, 0.25, 0.25);
        check(std::fabs(toDb(l / 0.25) + 6.0) < 0.05 && std::fabs(toDb(r / 0.25) + 6.0) < 0.05, "volume de saída -6 dB");
        e.setOutput({0.0, 0.5});
        const auto [l2, r2] = stereoPeak(e, 1000, 0.25, 0.25);
        std::printf("        balanço +50%%: L %+.2f dB, R %+.2f dB\n", toDb(l2 / 0.25), toDb(r2 / 0.25));
        check(std::fabs(toDb(l2 / 0.25) + 6.02) < 0.1 && std::fabs(toDb(r2 / 0.25)) < 0.05,
              "balanço para a direita abaixa só a esquerda");
        e.setEnabled(false);
        const auto [l3, r3] = stereoPeak(e, 1000, 0.25, 0.25);
        check(std::fabs(toDb(l3 / 0.25)) < 0.05 && std::fabs(toDb(r3 / 0.25)) < 0.05,
              "chave geral desligada: volume e balanço não valem");
    }
    {
        auto ePtr = std::make_unique<resonare::Engine>(kRate, 2);
        resonare::Engine& e = *ePtr;
        const double click = clickPeak(e, [&](resonare::Engine& en) { en.setOutput({-12.0, -0.8}); });
        std::printf("        mudar volume e balanço: estalo %.2e\n", click);
        check(click < 1e-4, "mudar volume e balanço sem estalo");
        resonare_engine* h = resonare_create(kRate, 2);
        resonare_set_output(h, -6.0, 0.0);
        resonare_set_clarity(h, 1, 7, 3.0, 4000.0);
        resonare_set_speaker(h, 1, 150.0, 0.5, 1);
        float frame[2] = {0.1f, 0.1f};
        for (int i = 0; i < 100; ++i) resonare_process(h, frame, 1);
        check(std::isfinite(frame[0]) && resonare_speaker_protection_db(h) <= 0.0f, "API C: clarity, alto-falante e saída");
        resonare_destroy(h);
    }


    testConvolver();
    testSurround();
    testStereoPsychoDynamic();
    testLoudnessDialogueGame();
    testSpectrum();
    testSpatialEq();
    testViperPack();
    testSaturation();

    std::printf("%s\n", failures == 0 ? "Todos os testes passaram." : "Há testes falhando.");
    return failures == 0 ? 0 : 1;
}
