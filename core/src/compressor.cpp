#include "resonare/compressor.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;

double clampLow(double hz) { return std::log2(std::clamp(hz, 60.0, 800.0)); }
double clampHigh(double hz) { return std::log2(std::clamp(hz, 1000.0, 8000.0)); }

BiquadCoeffs diff(const BiquadCoeffs& to, const BiquadCoeffs& from, double inv) {
    return {(to.b0 - from.b0) * inv, (to.b1 - from.b1) * inv, (to.b2 - from.b2) * inv, (to.a1 - from.a1) * inv,
            (to.a2 - from.a2) * inv};
}

void add(BiquadCoeffs& c, const BiquadCoeffs& d) {
    c.b0 += d.b0;
    c.b1 += d.b1;
    c.b2 += d.b2;
    c.a1 += d.a1;
    c.a2 += d.a2;
}

// Volta da redução depois do detector: rápida, só para não ter degrau.
constexpr double kFollow = 0.05;

double timeCoef(double ms, double sampleRate) { return 1.0 - std::exp(-1.0 / (ms * 0.001 * sampleRate)); }

}  // namespace

MultibandCompressor::Coeffs MultibandCompressor::design(double log2Low, double log2High) const {
    const double fl = std::exp2(log2Low), fh = std::exp2(log2High);
    Coeffs c;
    c.lp1 = BiquadCoeffs::design({FilterType::LowPass, fl, 0.0, kButterworthQ}, sampleRate_);
    c.hp1 = BiquadCoeffs::design({FilterType::HighPass, fl, 0.0, kButterworthQ}, sampleRate_);
    c.lp2 = BiquadCoeffs::design({FilterType::LowPass, fh, 0.0, kButterworthQ}, sampleRate_);
    c.hp2 = BiquadCoeffs::design({FilterType::HighPass, fh, 0.0, kButterworthQ}, sampleRate_);
    // LP4 + HP4 (Linkwitz-Riley) = passa-tudo de 2ª ordem com Q de Butterworth.
    c.ap2 = BiquadCoeffs::design({FilterType::AllPass, fh, 0.0, kButterworthQ}, sampleRate_);
    return c;
}

void MultibandCompressor::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    mix_.snap(0.0);
    const CompressorParams defaults;
    logLow_.snap(clampLow(defaults.lowCrossoverHz));
    logHigh_.snap(clampHigh(defaults.highCrossoverHz));
    coeffs_ = end_ = design(logLow_.current, logHigh_.current);
    for (std::size_t b = 0; b < kBands; ++b) {
        threshold_[b].snap(defaults.bands[b].thresholdDb);
        slope_[b].snap(1.0 / defaults.bands[b].ratio - 1.0);
        makeup_[b].snap(1.0);
    }
    attackCoef_ = timeCoef(defaults.attackMs, sampleRate_);
    releaseCoef_ = timeCoef(defaults.releaseMs, sampleRate_);
    reset();
}

void MultibandCompressor::reset() {
    for (auto& s : state_) s = ChannelState{};
    gainDb_.fill(0.0);
    env_.fill(0.0);
    reduction_.fill(0.0);
    stepping_ = false;
}

void MultibandCompressor::setTarget(const CompressorParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    // Saindo do zero: o estado dos filtros está velho (não rodou). Começa
    // limpo; a mistura parte de 0, então não há transiente audível.
    if (!wasActive) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    const std::size_t paramRamp = wasActive ? rampSamples : 0;
    for (std::size_t b = 0; b < kBands; ++b) {
        const CompressorBand& band = p.bands[b];
        threshold_[b].moveTo(std::clamp(band.thresholdDb, -60.0, 0.0), paramRamp);
        slope_[b].moveTo(1.0 / std::clamp(band.ratio, 1.0, 20.0) - 1.0, paramRamp);
        makeup_[b].moveTo(std::pow(10.0, std::clamp(band.gainDb, -12.0, 18.0) / 20.0), paramRamp);
    }
    attackCoef_ = timeCoef(std::clamp(p.attackMs, 0.1, 200.0), sampleRate_);
    releaseCoef_ = timeCoef(std::clamp(p.releaseMs, 10.0, 2000.0), sampleRate_);
    const double lo = clampLow(p.lowCrossoverHz), hi = clampHigh(p.highCrossoverHz);
    if (paramRamp == 0) {
        logLow_.snap(lo);
        logHigh_.snap(hi);
        coeffs_ = end_ = design(lo, hi);
        stepping_ = false;
    } else {
        logLow_.moveTo(lo, paramRamp);
        logHigh_.moveTo(hi, paramRamp);
    }
}

void MultibandCompressor::beginBlock(std::size_t samples) {
    stepping_ = false;
    if ((!logLow_.moving() && !logHigh_.moving()) || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) {
        logLow_.next();
        logHigh_.next();
    }
    end_ = design(logLow_.current, logHigh_.current);
    const double inv = 1.0 / static_cast<double>(samples);
    step_.lp1 = diff(end_.lp1, coeffs_.lp1, inv);
    step_.hp1 = diff(end_.hp1, coeffs_.hp1, inv);
    step_.lp2 = diff(end_.lp2, coeffs_.lp2, inv);
    step_.hp2 = diff(end_.hp2, coeffs_.hp2, inv);
    step_.ap2 = diff(end_.ap2, coeffs_.ap2, inv);
    stepping_ = true;
}

void MultibandCompressor::endBlock() {
    if (stepping_) coeffs_ = end_;  // termina no valor exato
    stepping_ = false;
}

void MultibandCompressor::tick(double* frame) {
    const double mix = mix_.next();
    if (stepping_) {
        add(coeffs_.lp1, step_.lp1);
        add(coeffs_.hp1, step_.hp1);
        add(coeffs_.lp2, step_.lp2);
        add(coeffs_.hp2, step_.hp2);
        add(coeffs_.ap2, step_.ap2);
    }
    double thr[kBands], slope[kBands], makeup[kBands];
    for (std::size_t b = 0; b < kBands; ++b) {
        thr[b] = threshold_[b].next();
        slope[b] = slope_[b].next();
        makeup[b] = makeup_[b].next();
    }
    if (mix == 0.0 && !mix_.moving()) return;

    // Divide em 3 bandas e mede o pico de cada uma (ligado entre canais).
    double band[kBands][kMaxChannels];
    double peak[kBands] = {0.0, 0.0, 0.0};
    const Coeffs& c = coeffs_;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        ChannelState& s = state_[ch];
        const double x = frame[ch];
        const double low = s.ap2.tick(c.ap2, s.lp1b.tick(c.lp1, s.lp1a.tick(c.lp1, x)));
        const double rest = s.hp1b.tick(c.hp1, s.hp1a.tick(c.hp1, x));
        const double mid = s.lp2b.tick(c.lp2, s.lp2a.tick(c.lp2, rest));
        const double high = s.hp2b.tick(c.hp2, s.hp2a.tick(c.hp2, rest));
        band[0][ch] = low;
        band[1][ch] = mid;
        band[2][ch] = high;
        peak[0] = std::max(peak[0], std::fabs(low));
        peak[1] = std::max(peak[1], std::fabs(mid));
        peak[2] = std::max(peak[2], std::fabs(high));
    }

    double gain[kBands];
    for (std::size_t b = 0; b < kBands; ++b) {
        // Curva estática com joelho suave (redução em dB, <= 0).
        // Detector: segue o pico na hora e cai no tempo de soltura. Assim um
        // seno é medido pelo pico, não pela média do ciclo.
        double& env = env_[b];
        env = peak[b] > env ? peak[b] : env + (peak[b] - env) * releaseCoef_;
        double want = 0.0;
        if (env > 1e-6) {
            const double over = 20.0 * std::log10(env) - thr[b];
            if (2.0 * over >= kKneeDb) {
                want = slope[b] * over;
            } else if (2.0 * over > -kKneeDb) {
                const double k = over + kKneeDb * 0.5;
                want = slope[b] * k * k / (2.0 * kKneeDb);
            }
        }
        double& g = gainDb_[b];
        // Ataque suaviza a entrada da redução; a soltura já está no detector.
        g += (want - g) * (want < g ? attackCoef_ : kFollow);
        reduction_[b] = std::min(reduction_[b], g * mix);
        gain[b] = std::pow(10.0, g / 20.0) * makeup[b];
    }

    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double y = band[0][ch] * gain[0] + band[1][ch] * gain[1] + band[2][ch] * gain[2];
        frame[ch] += (y - frame[ch]) * mix;
    }
}

}  // namespace resonare
