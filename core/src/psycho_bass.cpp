#include "resonare/psycho_bass.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;
// Butterworth de 4ª ordem = dois biquads com estes Q.
constexpr double kQ1 = 0.5411961001461970;
constexpr double kQ2 = 1.3065629648763766;

double clampFreq(double hz) { return std::log2(std::clamp(hz, 40.0, 250.0)); }

// Pesos dos harmônicos 2..order: 1/(k-1), normalizados para a soma das
// potências dar 1 (o grave virtual tem a energia do grave que o gerou).
std::array<double, PsychoBass::kMaxOrder + 1> weights(int order) {
    order = std::clamp(order, PsychoBass::kMinOrder, PsychoBass::kMaxOrder);
    std::array<double, PsychoBass::kMaxOrder + 1> w{};
    double sum = 0.0;
    for (int k = 2; k <= order; ++k) {
        w[k] = 1.0 / (k - 1);
        sum += w[k] * w[k];
    }
    const double norm = 1.0 / std::sqrt(sum);
    for (int k = 2; k <= order; ++k) w[k] *= norm;
    return w;
}

}  // namespace

void PsychoBass::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    mix_.snap(0.0);
    intensity_.snap(0.5);
    original_.snap(1.0);
    const auto w = weights(3);
    for (std::size_t k = 0; k < weight_.size(); ++k) weight_[k].snap(w[k]);
    logFreq_.snap(clampFreq(100.0));
    const auto d = design(logFreq_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    reset();
}

void PsychoBass::reset() {
    for (auto& ch : state_) {
        for (auto& s : ch) s.reset();
    }
    env_.fill(0.0);
}

std::array<BiquadCoeffs, PsychoBass::kFilters> PsychoBass::design(double log2Freq) const {
    const double f = std::exp2(log2Freq);
    auto bq = [&](FilterType t, double hz, double q) {
        return BiquadCoeffs::design({t, std::min(hz, sampleRate_ * 0.45), 0.0, q}, sampleRate_);
    };
    std::array<BiquadCoeffs, kFilters> c;
    c[kLp1] = c[kLp2] = bq(FilterType::LowPass, f, kButterworthQ);
    c[kHp1] = c[kHp2] = bq(FilterType::HighPass, f, kButterworthQ);
    c[kSub] = bq(FilterType::HighPass, std::max(f / 4.0, 15.0), kButterworthQ);
    c[kHarmHp1] = bq(FilterType::HighPass, f, kQ1);
    c[kHarmHp2] = bq(FilterType::HighPass, f, kQ2);
    // Até um pouco acima do maior harmônico de uma nota no corte.
    c[kHarmLp] = bq(FilterType::LowPass, f * (kMaxOrder + 1), kButterworthQ);
    return c;
}

void PsychoBass::setTarget(const PsychoBassParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    intensity_.moveTo(std::clamp(p.intensity, 0.0, 1.0) * kMaxGain, rampSamples);
    original_.moveTo(std::clamp(p.originalLevel, 0.0, 1.0), rampSamples);
    const auto w = weights(p.harmonics);
    for (std::size_t k = 0; k < weight_.size(); ++k) weight_[k].moveTo(w[k], rampSamples);
    const double lf = clampFreq(p.cutoffHz);
    // Envelope: soltura de ~1,5 período da nota mais grave que entra no
    // gerador (1/4 do corte). Mais curta, ele seguiria a onda; mais longa,
    // um grave forte "abafaria" o seguinte.
    const double lowest = std::max(std::exp2(lf) / 4.0, 15.0);
    release_ = 1.0 - std::exp(-1.0 / (1.5 / lowest * sampleRate_));
    if (rampSamples == 0 || !wasActive) {
        logFreq_.snap(lf);
        const auto d = design(lf);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    } else {
        logFreq_.moveTo(lf, rampSamples);
    }
}

void PsychoBass::beginBlock(std::size_t samples) {
    if (!logFreq_.moving() || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) logFreq_.next();
    const auto d = design(logFreq_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].start(d[i], samples);
}

void PsychoBass::endBlock() {
    for (auto& c : c_) c.finish();
}

void PsychoBass::tick(double* frame) {
    const double w = mix_.next();
    const double gain = intensity_.next();
    const double orig = original_.next();
    std::array<double, kMaxOrder + 1> wk{};
    for (std::size_t k = 2; k < weight_.size(); ++k) wk[k] = weight_[k].next();
    for (auto& c : c_) c.next();
    if (w == 0.0 && !mix_.moving()) return;

    for (std::size_t ch = 0; ch < channels_; ++ch) {
        auto& s = state_[ch];
        auto run = [&](Filter f, double x) { return s[f].tick(c_[f].c, x); };
        const double x = frame[ch];
        const double low = run(kLp2, run(kLp1, x));
        const double high = run(kHp2, run(kHp1, x));

        // Envelope de pico (ataque imediato) do grave que vai virar harmônico.
        const double b = run(kSub, low);
        const double a = std::fabs(b);
        double& env = env_[ch];
        env = a > env ? a : env + (a - env) * release_;

        double h = 0.0;
        if (env > 1e-9) {
            // T_k(u) pela recorrência T_{k+1} = 2u T_k - T_{k-1}.
            const double u = std::clamp(b / env, -1.0, 1.0);
            double tPrev = 1.0, t = u;
            for (int k = 2; k <= kMaxOrder; ++k) {
                const double next = 2.0 * u * t - tPrev;
                tPrev = t;
                t = next;
                h += wk[k] * t;
            }
            h *= env;
        }
        h = run(kHarmLp, run(kHarmHp2, run(kHarmHp1, h)));

        const double y = high + orig * low + gain * h;
        frame[ch] = x + (y - x) * w;
    }
}

}  // namespace resonare
