#pragma once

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
