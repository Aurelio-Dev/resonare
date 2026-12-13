#pragma once

// Filtro biquad (fórmulas do "Audio EQ Cookbook", de Robert Bristow-Johnson),
// em forma transposta direta II. É o bloco básico do EQ paramétrico.

namespace resonare {

enum class FilterType {
    Peaking,
    LowShelf,
    HighShelf,
    LowPass,
    HighPass,
};

struct BiquadParams {
    FilterType type = FilterType::Peaking;
    double frequencyHz = 1000.0;
    double gainDb = 0.0;  // ignorado em LowPass/HighPass
    double q = 0.7071;
};

class Biquad {
public:
    void configure(const BiquadParams& params, double sampleRate);
    void reset();

    float process(float x) {
        const double y = b0_ * x + z1_;
        z1_ = b1_ * x - a1_ * y + z2_;
        z2_ = b2_ * x - a2_ * y;
        return static_cast<float>(y);
    }

private:
    // Coeficientes já normalizados por a0.
    double b0_ = 1.0, b1_ = 0.0, b2_ = 0.0, a1_ = 0.0, a2_ = 0.0;
    double z1_ = 0.0, z2_ = 0.0;
};

}  // namespace resonare
