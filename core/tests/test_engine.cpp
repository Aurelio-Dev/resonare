// Testes mínimos do núcleo, sem framework, para rodar em qualquer CI.
#include <cmath>
#include <cstdio>
#include <vector>

#include "resonare/engine.hpp"
#include "resonare/resonare.h"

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

    std::printf("%s\n", failures == 0 ? "Todos os testes passaram." : "Há testes falhando.");
    return failures == 0 ? 0 : 1;
}
