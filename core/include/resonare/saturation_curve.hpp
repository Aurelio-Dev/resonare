#pragma once

// Peças comuns das saturações (válvula, saturação por banda do EQ, fita):
// curva tanh com viés e sua antiderivada (para o anti-aliasing por
// antiderivada, ADAA) e o filtro de sobreamostragem.

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>

#include "resonare/biquad.hpp"

namespace resonare {
namespace sat {

// log(cosh(v)) sem estourar para v grande.
inline double logCosh(double v) {
    const double a = std::fabs(v);
    return a + std::log1p(std::exp(-2.0 * a)) - 0.6931471805599453;
}

// Curva tanh com viés b, normalizada para inclinação 1 em zero:
//   f(u) = (tanh(u + b) - tanh(b)) / (1 - tanh(b)^2)
// O viés deixa a curva assimétrica (harmônicos pares); sem viés só ímpares.
struct BiasedTanh {
    double b = 0.0, tb = 0.0, inv = 1.0;

    void set(double bias) {
        b = bias;
        tb = std::tanh(bias);
        inv = 1.0 / (1.0 - tb * tb);
    }
    double f(double u) const { return (std::tanh(u + b) - tb) * inv; }
    // Antiderivada de f.
    double F(double u) const { return (logCosh(u + b) - tb * u) * inv; }
};

// Um passo de ADAA de 1ª ordem: a média de f entre a amostra anterior e esta.
inline double adaa(const BiasedTanh& c, double u, double& last) {
    const double u0 = last;
    last = u;
    const double du = u - u0;
    return std::fabs(du) > 1e-5 ? (c.F(u) - c.F(u0)) / du : c.f(0.5 * (u + u0));
}

// Passa-baixa Butterworth de 6ª ordem (três biquads) para subir e descer a taxa
// na sobreamostragem: corta em 20 kHz (ou 0,45 da taxa original).
struct OversampleFilter {
    std::array<BiquadCoeffs, 3> c{};

    void design(double sampleRate, int factor) {
        static constexpr std::array<double, 3> kQ = {0.5176380902050415, 0.7071067811865476, 1.9318516525781366};
        const double os = sampleRate * factor;
        const double cutoff = std::min(20000.0, 0.45 * sampleRate);
        for (std::size_t i = 0; i < c.size(); ++i) c[i] = BiquadCoeffs::design({FilterType::LowPass, cutoff, 0.0, kQ[i]}, os);
    }
};

struct OversampleState {
    std::array<BiquadState, 3> s{};

    void reset() {
        for (auto& b : s) b.reset();
    }
    double tick(const OversampleFilter& f, double x) {
        for (std::size_t i = 0; i < s.size(); ++i) x = s[i].tick(f.c[i], x);
        return x;
    }
};

}  // namespace sat
}  // namespace resonare
