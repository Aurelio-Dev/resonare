#pragma once

#include <cstddef>

// Filtro biquad (fórmulas do "Audio EQ Cookbook", de Robert Bristow-Johnson),
// em forma transposta direta II. É o bloco básico do EQ paramétrico.
//
// Coeficientes e estado ficam separados: o motor calcula os coeficientes uma vez
// por banda e usa o mesmo conjunto em todos os canais.

namespace resonare {

enum class FilterType {
    Peaking,
    LowShelf,
    HighShelf,
    LowPass,
    HighPass,
    AllPass,  // só fase (usado nos cruzamentos do compressor multibanda)
};

struct BiquadParams {
    FilterType type = FilterType::Peaking;
    double frequencyHz = 1000.0;
    double gainDb = 0.0;  // ignorado em LowPass/HighPass/AllPass
    double q = 0.7071;
    // Canais em que o filtro age (bit 0 = esquerda, bit 1 = direita, ...).
    // 0 = todos. Usado no EQ do motor (perfil auditivo: uma curva por ouvido);
    // os outros efeitos ignoram.
    unsigned channelMask = 0;

    bool appliesTo(std::size_t channel) const { return channelMask == 0 || ((channelMask >> channel) & 1u) != 0; }
};

// Coeficientes já normalizados por a0. O padrão é o filtro identidade.
struct BiquadCoeffs {
    double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;

    static BiquadCoeffs design(const BiquadParams& params, double sampleRate);
};

struct BiquadState {
    double z1 = 0.0, z2 = 0.0;

    void reset() { z1 = z2 = 0.0; }

    double tick(const BiquadCoeffs& c, double x) {
        const double y = c.b0 * x + z1;
        z1 = c.b1 * x - c.a1 * y + z2;
        z2 = c.b2 * x - c.a2 * y;
        return y;
    }
};

// Coeficientes que andam amostra a amostra até um alvo (para mudar a
// frequência de um filtro sem "degraus" a cada bloco de controle). A cada
// bloco: start(alvo, n); a cada amostra: next(); no fim: finish().
struct BiquadCoeffRamp {
    BiquadCoeffs c, step, end;
    bool stepping = false;

    void snap(const BiquadCoeffs& v) {
        c = end = v;
        stepping = false;
    }
    void start(const BiquadCoeffs& target, std::size_t samples) {
        end = target;
        if (samples == 0) {
            snap(target);
            return;
        }
        const double inv = 1.0 / static_cast<double>(samples);
        step = {(end.b0 - c.b0) * inv, (end.b1 - c.b1) * inv, (end.b2 - c.b2) * inv, (end.a1 - c.a1) * inv,
                (end.a2 - c.a2) * inv};
        stepping = true;
    }
    void next() {
        if (!stepping) return;
        c.b0 += step.b0;
        c.b1 += step.b1;
        c.b2 += step.b2;
        c.a1 += step.a1;
        c.a2 += step.a2;
    }
    void finish() {
        if (stepping) c = end;  // termina no valor exato
        stepping = false;
    }
};

// Um filtro completo (coeficientes + estado), para uso avulso.
class Biquad {
public:
    void configure(const BiquadParams& params, double sampleRate) {
        coeffs_ = BiquadCoeffs::design(params, sampleRate);
    }
    void reset() { state_.reset(); }
    float process(float x) { return static_cast<float>(state_.tick(coeffs_, x)); }

private:
    BiquadCoeffs coeffs_;
    BiquadState state_;
};

}  // namespace resonare
