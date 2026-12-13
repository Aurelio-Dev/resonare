#include "resonare/stereo_image.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;

double clampLow(double hz) { return std::log2(std::clamp(hz, 60.0, 500.0)); }
double clampHigh(double hz) { return std::log2(std::clamp(hz, 1500.0, 10000.0)); }
double clampWidth(double w) { return std::clamp(w, 0.0, StereoImage::kMaxWidth); }

}  // namespace

void StereoImage::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    stereo_ = channels == 2;
    mix_.snap(0.0);
    low_.snap(1.0);
    mid_.snap(1.0);
    high_.snap(1.0);
    logLow_.snap(clampLow(200.0));
    logHigh_.snap(clampHigh(4000.0));
    const auto d = design(logLow_.current, logHigh_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    reset();
}

void StereoImage::reset() {
    for (auto& s : state_) s.reset();
}

std::array<BiquadCoeffs, StereoImage::kFilters> StereoImage::design(double log2Low, double log2High) const {
    const double fl = std::exp2(log2Low);
    // O 2º cruzamento fica sempre pelo menos 2 oitavas acima do 1º.
    const double fh = std::max(std::exp2(log2High), fl * 4.0);
    auto bq = [&](FilterType t, double hz) {
        return BiquadCoeffs::design({t, std::min(hz, sampleRate_ * 0.45), 0.0, kButterworthQ}, sampleRate_);
    };
    std::array<BiquadCoeffs, kFilters> c;
    c[kLowLp1] = c[kLowLp2] = bq(FilterType::LowPass, fl);
    c[kLowHp1] = c[kLowHp2] = bq(FilterType::HighPass, fl);
    c[kMidLp1] = c[kMidLp2] = bq(FilterType::LowPass, fh);
    c[kHighHp1] = c[kHighHp2] = bq(FilterType::HighPass, fh);
    // LR4 passa-baixa + passa-alta = passa-tudo de 2ª ordem (mesmo Q).
    c[kLowAp] = bq(FilterType::AllPass, fh);
    c[kMidAp1] = bq(FilterType::AllPass, fl);
    c[kMidAp2] = bq(FilterType::AllPass, fh);
    return c;
}

void StereoImage::setTarget(const StereoImageParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    mix_.moveTo(p.enabled && stereo_ ? 1.0 : 0.0, rampSamples);
    low_.moveTo(clampWidth(p.lowWidth), rampSamples);
    mid_.moveTo(clampWidth(p.midWidth), rampSamples);
    high_.moveTo(clampWidth(p.highWidth), rampSamples);
    const double lo = clampLow(p.lowCrossoverHz), hi = clampHigh(p.highCrossoverHz);
    if (rampSamples == 0 || !wasActive) {
        logLow_.snap(lo);
        logHigh_.snap(hi);
        const auto d = design(lo, hi);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    } else {
        logLow_.moveTo(lo, rampSamples);
        logHigh_.moveTo(hi, rampSamples);
    }
}

void StereoImage::beginBlock(std::size_t samples) {
    if ((!logLow_.moving() && !logHigh_.moving()) || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) {
        logLow_.next();
        logHigh_.next();
    }
    const auto d = design(logLow_.current, logHigh_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].start(d[i], samples);
}

void StereoImage::endBlock() {
    for (auto& c : c_) c.finish();
}

void StereoImage::tick(double* frame) {
    const double w = mix_.next();
    const double wl = low_.next(), wm = mid_.next(), wh = high_.next();
    for (auto& c : c_) c.next();
    if (!stereo_ || (w == 0.0 && !mix_.moving())) return;

    auto run = [&](Filter f, double x) { return state_[f].tick(c_[f].c, x); };
    const double l = frame[0], r = frame[1];
    const double m = 0.5 * (l + r), s = 0.5 * (l - r);

    // Lados em três faixas (somadas com largura 1 dão o passa-tudo dos dois cruzamentos).
    const double sLow = run(kLowAp, run(kLowLp2, run(kLowLp1, s)));
    const double rest = run(kLowHp2, run(kLowHp1, s));
    const double sMid = run(kMidLp2, run(kMidLp1, rest));
    const double sHigh = run(kHighHp2, run(kHighHp1, rest));
    const double sOut = wl * sLow + wm * sMid + wh * sHigh;
    // Meio: mesma fase dos lados.
    const double mOut = run(kMidAp2, run(kMidAp1, m));

    frame[0] = l + (mOut + sOut - l) * w;
    frame[1] = r + (mOut - sOut - r) * w;
}

}  // namespace resonare
