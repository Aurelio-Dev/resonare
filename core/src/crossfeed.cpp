#include "resonare/crossfeed.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {
constexpr double kPi = 3.14159265358979323846;
}

void Crossfeed::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    stereo_ = channels == 2;
    mix_.snap(0.0);
    const CrossfeedParams defaults;
    cutoff_.snap(defaults.cutoffHz);
    feed_.snap(defaults.feedDb);
    c_ = end_ = design();
    reset();
}

void Crossfeed::reset() {
    lo_.fill(0.0);
    hi_.fill(0.0);
    prev_.fill(0.0);
}

// Fórmulas do bs2b (Boris Mikhaylov), a partir do corte e da separação.
Crossfeed::Coeffs Crossfeed::design() const {
    const double fc = cutoff_.current, level = feed_.current;
    const double gbLo = level * -5.0 / 6.0 - 3.0;
    const double gbHi = level / 6.0 - 3.0;
    const double gLo = std::pow(10.0, gbLo / 20.0);
    const double gHi = 1.0 - std::pow(10.0, gbHi / 20.0);
    const double fcHi = fc * std::exp2((gbLo - 20.0 * std::log10(gHi)) / 12.0);

    Coeffs c;
    double x = std::exp(-2.0 * kPi * fc / sampleRate_);
    c.loB1 = x;
    c.loA0 = gLo * (1.0 - x);

    x = std::exp(-2.0 * kPi * std::min(fcHi, sampleRate_ * 0.45) / sampleRate_);
    c.hiB1 = x;
    c.hiA0 = 1.0 - gHi * (1.0 - x);
    c.hiA1 = -x;

    // Normaliza: um som igual nos dois canais (mono) sai com o mesmo volume nos graves.
    c.gain = 1.0 / (1.0 - gHi + gLo);
    return c;
}

void Crossfeed::setTarget(const CrossfeedParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    const std::size_t n = wasActive ? rampSamples : 0;
    cutoff_.moveTo(std::clamp(p.cutoffHz, 300.0, 1000.0), n);
    feed_.moveTo(std::clamp(p.feedDb, 1.0, 15.0), n);
    if (n == 0) {
        c_ = end_ = design();
        stepping_ = false;
    }
}

void Crossfeed::beginBlock(std::size_t samples) {
    stepping_ = false;
    if ((!cutoff_.moving() && !feed_.moving()) || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) {
        cutoff_.next();
        feed_.next();
    }
    end_ = design();
    const double inv = 1.0 / static_cast<double>(samples);
    step_.loA0 = (end_.loA0 - c_.loA0) * inv;
    step_.loB1 = (end_.loB1 - c_.loB1) * inv;
    step_.hiA0 = (end_.hiA0 - c_.hiA0) * inv;
    step_.hiA1 = (end_.hiA1 - c_.hiA1) * inv;
    step_.hiB1 = (end_.hiB1 - c_.hiB1) * inv;
    step_.gain = (end_.gain - c_.gain) * inv;
    stepping_ = true;
}

void Crossfeed::endBlock() {
    if (stepping_) c_ = end_;  // termina no valor exato
    stepping_ = false;
}

void Crossfeed::tick(double* frame) {
    const double mix = mix_.next();
    if (stepping_) {
        c_.loA0 += step_.loA0;
        c_.loB1 += step_.loB1;
        c_.hiA0 += step_.hiA0;
        c_.hiA1 += step_.hiA1;
        c_.hiB1 += step_.hiB1;
        c_.gain += step_.gain;
    }
    if (!stereo_ || (mix == 0.0 && !mix_.moving())) return;
    for (std::size_t ch = 0; ch < 2; ++ch) {
        const double x = frame[ch];
        lo_[ch] = c_.loA0 * x + c_.loB1 * lo_[ch];
        hi_[ch] = c_.hiA0 * x + c_.hiA1 * prev_[ch] + c_.hiB1 * hi_[ch];
        prev_[ch] = x;
    }
    const double l = (hi_[0] + lo_[1]) * c_.gain;
    const double r = (hi_[1] + lo_[0]) * c_.gain;
    frame[0] += (l - frame[0]) * mix;
    frame[1] += (r - frame[1]) * mix;
}

}  // namespace resonare
