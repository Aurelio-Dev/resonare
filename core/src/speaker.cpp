#include "resonare/speaker.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

// Butterworth de 4ª ordem = dois biquads com estes Q.
constexpr double kQ1 = 0.5411961001461970;
constexpr double kQ2 = 1.3065629648763766;
constexpr double kButterworthQ = 0.7071067811865476;
// O 2º harmônico de um seno retificado tem 0,42 da amplitude dele: compensa
// para o grave virtual ter mais ou menos o volume do grave que substitui.
constexpr double kHarmonicGain = 2.0;

double clampFreq(double hz) { return std::log2(std::clamp(hz, 80.0, 300.0)); }

}  // namespace

void SpeakerOptimizer::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    detect_ = 1.0 - std::exp(-1.0 / (0.001 * sampleRate_));   // 1 ms
    attack_ = 1.0 - std::exp(-1.0 / (0.005 * sampleRate_));   // 5 ms
    release_ = 1.0 - std::exp(-1.0 / (0.200 * sampleRate_));  // 200 ms
    mix_.snap(0.0);
    virtual_.snap(0.5);
    protect_.snap(1.0);
    logFreq_.snap(clampFreq(150.0));
    const auto d = design(logFreq_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    reset();
}

void SpeakerOptimizer::reset() {
    for (auto& ch : state_) {
        for (auto& s : ch) s.reset();
    }
    env_ = 0.0;
    allow_ = 1.0;
}

std::array<BiquadCoeffs, SpeakerOptimizer::kFilters> SpeakerOptimizer::design(double log2Freq) const {
    const double f = std::exp2(log2Freq);
    auto bq = [&](FilterType t, double hz, double q) { return BiquadCoeffs::design({t, hz, 0.0, q}, sampleRate_); };
    std::array<BiquadCoeffs, kFilters> c;
    c[kHp1] = bq(FilterType::HighPass, f, kQ1);
    c[kHp2] = bq(FilterType::HighPass, f, kQ2);
    c[kBassHp] = bq(FilterType::HighPass, f / 3.0, kButterworthQ);
    c[kBassLp] = bq(FilterType::LowPass, f, kButterworthQ);
    c[kHarmHp1] = bq(FilterType::HighPass, f, kQ1);
    c[kHarmHp2] = bq(FilterType::HighPass, f, kQ2);
    c[kHarmLp] = bq(FilterType::LowPass, f * 4.0, kButterworthQ);
    // Linkwitz-Riley de 4ª ordem = Butterworth de 2ª ordem duas vezes. As duas
    // metades somadas dão um passa-tudo: sem proteção agindo, nada muda além da fase.
    c[kProtLp1] = c[kProtLp2] = bq(FilterType::LowPass, f * 2.5, kButterworthQ);
    c[kProtHp1] = c[kProtHp2] = bq(FilterType::HighPass, f * 2.5, kButterworthQ);
    return c;
}

void SpeakerOptimizer::setTarget(const SpeakerParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    virtual_.moveTo(std::clamp(p.virtualBass, 0.0, 1.0), rampSamples);
    protect_.moveTo(p.protect ? 1.0 : 0.0, rampSamples);
    const double lf = clampFreq(p.cutoffHz);
    if (rampSamples == 0 || !wasActive) {
        logFreq_.snap(lf);
        const auto d = design(lf);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    } else {
        logFreq_.moveTo(lf, rampSamples);
    }
}

void SpeakerOptimizer::beginBlock(std::size_t samples) {
    if (!logFreq_.moving() || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) logFreq_.next();
    const auto d = design(logFreq_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].start(d[i], samples);
}

void SpeakerOptimizer::endBlock() {
    for (auto& c : c_) c.finish();
}

double SpeakerOptimizer::protectionDb() const {
    if (!active()) return 0.0;
    const double kept = 1.0 - protect_.current * (1.0 - allow_);
    return 20.0 * std::log10(std::max(kept, 1e-3));
}

void SpeakerOptimizer::tick(double* frame) {
    const double w = mix_.next();
    const double vb = virtual_.next();
    const double pr = protect_.next();
    for (auto& c : c_) c.next();
    if (w == 0.0 && !mix_.moving()) return;

    auto run = [&](std::array<BiquadState, kFilters>& s, Filter f, double x) { return s[f].tick(c_[f].c, x); };
    std::array<double, kMaxChannels> low{}, high{};
    double peak = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        auto& s = state_[ch];
        const double x = frame[ch];
        double y = run(s, kHp2, run(s, kHp1, x));
        // Grave virtual: harmônicos da faixa cortada.
        const double bass = run(s, kBassLp, run(s, kBassHp, x));
        double h = run(s, kHarmHp1, std::fabs(bass));
        h = run(s, kHarmLp, run(s, kHarmHp2, h));
        y += vb * kHarmonicGain * h;
        low[ch] = run(s, kProtLp2, run(s, kProtLp1, y));
        high[ch] = run(s, kProtHp2, run(s, kProtHp1, y));
        peak = std::max(peak, std::fabs(low[ch]));
    }
    // Proteção: mesmo ganho em todos os canais (a imagem estéreo não anda).
    env_ += (peak - env_) * (peak > env_ ? detect_ : release_);
    const double allow = env_ > kProtectCeiling ? kProtectCeiling / env_ : 1.0;
    allow_ += (allow - allow_) * (allow < allow_ ? attack_ : release_);
    const double keep = 1.0 - pr * (1.0 - allow_);
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double y = keep * low[ch] + high[ch];
        const double x = frame[ch];
        frame[ch] = x + (y - x) * w;
    }
}

}  // namespace resonare
