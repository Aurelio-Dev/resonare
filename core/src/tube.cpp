#include "resonare/tube.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;
// Butterworth de 6ª ordem = três biquads com estes Q.
constexpr std::array<double, 3> kAaQ = {0.5176380902050415, 0.7071067811865476, 1.9318516525781366};
// Nível de referência do volume automático: um seno com pico de -12 dBFS sai
// com o mesmo volume com qualquer calor (o que passa disso "arredonda").
constexpr double kRefLevel = 0.25;
// Viés da 2ª válvula do Duplo (menor: mais "corpo" que "quentura").
constexpr double kDualBias = 0.12;
constexpr double kAirHz = 10000.0;

double dbToGain(double db) { return std::pow(10.0, db / 20.0); }

double cubic(double v) {
    if (v >= 1.0) return 2.0 / 3.0;
    if (v <= -1.0) return -2.0 / 3.0;
    return v - v * v * v / 3.0;
}

// Antiderivadas (para o anti-aliasing por antiderivada, ADAA).
double logCosh(double v) {
    const double a = std::fabs(v);
    return a + std::log1p(std::exp(-2.0 * a)) - 0.6931471805599453;
}

double cubicIntegral(double v) {
    const double a = std::fabs(v);
    if (a >= 1.0) return 2.0 / 3.0 * a - 0.25;
    const double v2 = v * v;
    return v2 / 2.0 - v2 * v2 / 12.0;
}

}  // namespace

TubeSimulator::Shape TubeSimulator::shapeOf(TubeCharacter c) {
    switch (c) {
        case TubeCharacter::Soft: return {0.6, 0.15, 0.0};
        case TubeCharacter::Gritty: return {1.25, 0.08, 1.0};
        case TubeCharacter::Dual: return {1.0, 0.3, 0.0};
        case TubeCharacter::Warm:
        default: return {1.0, 0.35, 0.0};
    }
}

double TubeSimulator::effectiveBias(const TubeParams& p) {
    return std::clamp(shapeOf(p.character).bias + 0.3 * std::clamp(p.bias, -1.0, 1.0), 0.0, 0.7);
}

double TubeSimulator::driveGain(const TubeParams& p) {
    return dbToGain(std::clamp(p.drive, 0.0, 1.0) * kMaxDriveDb * shapeOf(p.character).driveScale);
}

double TubeSimulator::densityGain(const TubeParams& p) {
    return dbToGain(std::clamp(p.density, 0.0, 1.0) * kMaxDensityDb);
}

double TubeSimulator::slopeAtZero(double b, double h) {
    const double t = std::tanh(b);
    return (1.0 - h) * (1.0 - t * t) + h * (1.0 - b * b);
}

double TubeSimulator::shape(double u, double b, double h) {
    double y = 0.0;
    if (h < 1.0) y += (1.0 - h) * (std::tanh(u + b) - std::tanh(b));
    if (h > 0.0) y += h * (cubic(u + b) - cubic(b));
    return y;
}

namespace {

// Ganho de saída da curva: com volume automático, um seno de referência sai
// com o mesmo pico (média dos dois lados, a curva é assimétrica); sem ele, só
// metade do calor é compensada (fica mais alto, como um amplificador de verdade).
double makeupFor(double g, double b, double h, bool autoGain,
                 double (*shapeFn)(double, double, double), double (*slopeFn)(double, double)) {
    if (autoGain) {
        const double span = shapeFn(g * kRefLevel, b, h) - shapeFn(-g * kRefLevel, b, h);
        return span > 1e-12 ? 2.0 * kRefLevel / span : 1.0;
    }
    return 1.0 / (slopeFn(b, h) * std::sqrt(g));
}

}  // namespace

void TubeSimulator::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    const double os = 2.0 * sampleRate_;
    const double cutoff = std::min(20000.0, 0.45 * sampleRate_);
    for (std::size_t i = 0; i < aa_.size(); ++i) {
        aa_[i] = BiquadCoeffs::design({FilterType::LowPass, cutoff, 0.0, kAaQ[i]}, os);
    }
    dcCoef_ = std::exp(-2.0 * kPi * 10.0 / os);
    mix_.snap(0.0);
    const TubeParams d;
    const double g = driveGain(d), b = effectiveBias(d), h = shapeOf(d.character).hardness;
    gain_.snap(g);
    bias_.snap(b);
    hardness_.snap(h);
    wet_.snap(d.mix);
    makeup_.snap(makeupFor(g, b, h, d.autoGain, &shape, &slopeAtZero));
    toneDb_ = 0.0;
    tone_.snap(BiquadCoeffs::design({FilterType::HighShelf, 3000.0, 0.0, 0.7071}, os));
    dual_.snap(0.0);
    gain2_.snap(1.0);
    makeup2_.snap(makeupFor(1.0, kDualBias, 0.0, true, &shape, &slopeAtZero));
    airDb_ = 0.0;
    air_.snap(BiquadCoeffs::design({FilterType::HighShelf, kAirHz, 0.0, 0.7071}, os));
    reset();
}

void TubeSimulator::reset() {
    for (auto& s : state_) s = ChannelState{};
    peak_ = 0.0;
}

void TubeSimulator::setTarget(const TubeParams& p, std::size_t rampSamples) {
    std::size_t n = rampSamples;
    if (!active()) {
        reset();
        n = 0;  // desligado: pula direto para os ajustes novos (a rampa do liga esconde)
    }
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    const double g = driveGain(p), b = effectiveBias(p), h = shapeOf(p.character).hardness;
    gain_.moveTo(g, n);
    bias_.moveTo(b, n);
    hardness_.moveTo(h, n);
    wet_.moveTo(std::clamp(p.mix, 0.0, 1.0), n);
    makeup_.moveTo(makeupFor(g, b, h, p.autoGain, &shape, &slopeAtZero), n);
    const double tone = std::clamp(p.toneDb, -6.0, 6.0);
    if (tone != toneDb_ || n == 0) {
        toneDb_ = tone;
        // O tom muda devagar o suficiente para interpolar os coeficientes direto.
        tone_.start(BiquadCoeffs::design({FilterType::HighShelf, 3000.0, tone, 0.7071}, 2.0 * sampleRate_), n);
        toneLeft_ = n;
    }
    const bool dual = p.character == TubeCharacter::Dual;
    const double g2 = densityGain(p);
    dual_.moveTo(dual ? 1.0 : 0.0, n);
    gain2_.moveTo(g2, n);
    makeup2_.moveTo(makeupFor(g2, kDualBias, 0.0, p.autoGain, &shape, &slopeAtZero), n);
    const double air = dual ? std::clamp(p.air, 0.0, 1.0) * kMaxAirDb : 0.0;
    if (air != airDb_ || n == 0) {
        airDb_ = air;
        air_.start(BiquadCoeffs::design({FilterType::HighShelf, kAirHz, air, 0.7071}, 2.0 * sampleRate_), n);
        airLeft_ = n;
    }
}

// Antiderivada da curva com viés (em u).
double TubeSimulator::shapeIntegral(double u, double b, double h) {
    double y = 0.0;
    if (h < 1.0) y += (1.0 - h) * (logCosh(u + b) - std::tanh(b) * u);
    if (h > 0.0) y += h * (cubicIntegral(u + b) - cubic(b) * u);
    return y;
}

double TubeSimulator::processOversampled(std::size_t ch, double x, double g, double makeup, double b, double h,
                                         double mix, double g2, double makeup2, double dual) {
    ChannelState& s = state_[ch];
    // ADAA de 1ª ordem: em vez de f(u), a média de f entre a amostra anterior
    // e esta, (F(u) - F(u0)) / (u - u0). Corta muito o aliasing dos harmônicos
    // altos que a sobreamostragem 2x sozinha não segura (curva quase quadrada).
    const double u = g * x;
    const double u0 = s.lastU;
    s.lastU = u;
    const double du = u - u0;
    const double shaped = std::fabs(du) > 1e-5 ? (shapeIntegral(u, b, h) - shapeIntegral(u0, b, h)) / du
                                               : shape(0.5 * (u + u0), b, h);
    double wet = shaped * makeup;
    if (dual > 0.0) {
        // 2ª válvula (Duplo), também com ADAA.
        const double v = g2 * wet;
        const double v0 = s.lastU2;
        s.lastU2 = v;
        const double dv = v - v0;
        const double second = (std::fabs(dv) > 1e-5 ? (shapeIntegral(v, kDualBias, 0.0) -
                                                         shapeIntegral(v0, kDualBias, 0.0)) / dv
                                                      : shape(0.5 * (v + v0), kDualBias, 0.0)) * makeup2;
        wet += (second - wet) * dual;
    } else {
        s.lastU2 = 0.0;
    }
    wet = s.tone.tick(tone_.c, wet);
    wet = s.air.tick(air_.c, wet);
    // Tira o DC (passa-alta de 1 polo em 10 Hz) que o viés cria.
    const double dc = wet - s.dcX + dcCoef_ * s.dcY;
    s.dcX = wet;
    s.dcY = dc;
    return x + (dc - x) * mix;
}

void TubeSimulator::tick(double* frame) {
    const double w = mix_.next();
    const double g = gain_.next();
    const double b = bias_.next();
    const double h = hardness_.next();
    const double mix = wet_.next();
    const double makeup = makeup_.next();
    const double dual = dual_.next();
    const double g2 = gain2_.next();
    const double makeup2 = makeup2_.next();
    if (toneLeft_ > 0) {
        tone_.next();
        if (--toneLeft_ == 0) tone_.finish();
    }
    if (airLeft_ > 0) {
        air_.next();
        if (--airLeft_ == 0) air_.finish();
    }
    if (w == 0.0 && !mix_.moving()) return;

    for (std::size_t ch = 0; ch < channels_; ++ch) {
        ChannelState& s = state_[ch];
        const double x = frame[ch];
        peak_ = std::max(peak_, std::fabs(x));
        // Sobe para 2x: x e 0 (com ganho 2), cada um pela cadeia inteira do
        // passa-baixa; processa as duas amostras; desce pelo mesmo filtro e
        // fica com a segunda.
        double y = 0.0;
        for (int k = 0; k < 2; ++k) {
            double u = k == 0 ? 2.0 * x : 0.0;
            for (std::size_t i = 0; i < aa_.size(); ++i) u = s.up[i].tick(aa_[i], u);
            double v = processOversampled(ch, u, g, makeup, b, h, mix, g2, makeup2, dual);
            for (std::size_t i = 0; i < aa_.size(); ++i) v = s.down[i].tick(aa_[i], v);
            y = v;
        }
        frame[ch] = x + (y - x) * w;
    }
}

std::array<double, TubeSimulator::kMeterHarmonics> TubeSimulator::harmonicsDb(const TubeParams& p, double amplitude) {
    std::array<double, kMeterHarmonics> out{};
    out.fill(-120.0);
    if (!(amplitude > 1e-4)) return out;
    const double g = driveGain(p), b = effectiveBias(p), h = shapeOf(p.character).hardness;
    const double makeup = makeupFor(g, b, h, p.autoGain, &shape, &slopeAtZero);
    const double mix = std::clamp(p.mix, 0.0, 1.0);
    const bool dual = p.character == TubeCharacter::Dual;
    const double g2 = densityGain(p);
    const double makeup2 = makeupFor(g2, kDualBias, 0.0, p.autoGain, &shape, &slopeAtZero);
    constexpr int kN = 64;
    std::array<double, kMeterHarmonics + 2> re{}, im{};
    for (int n = 0; n < kN; ++n) {
        const double ph = 2.0 * kPi * n / kN;
        const double x = amplitude * std::sin(ph);
        double wet = shape(g * x, b, h) * makeup;
        if (dual) wet = shape(g2 * wet, kDualBias, 0.0) * makeup2;
        const double y = x + (wet - x) * mix;
        for (std::size_t k = 1; k < re.size(); ++k) {
            re[k] += y * std::cos(ph * static_cast<double>(k));
            im[k] += y * std::sin(ph * static_cast<double>(k));
        }
    }
    const double fund = std::hypot(re[1], im[1]);
    if (!(fund > 1e-12)) return out;
    for (std::size_t k = 0; k < kMeterHarmonics; ++k) {
        const double m = std::hypot(re[k + 2], im[k + 2]) / fund;
        out[k] = std::max(-120.0, 20.0 * std::log10(std::max(m, 1e-6)));
    }
    return out;
}

}  // namespace resonare
