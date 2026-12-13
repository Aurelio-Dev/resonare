#include "resonare/clarity.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;
// Quanto dos harmônicos entra. O 2º harmônico de um seno retificado tem 0,42
// da amplitude dele; com 0,3 aqui, os harmônicos ficam uns 12 a 18 dB abaixo
// dos agudos: dão brilho sem soar como distorção.
constexpr double kHarmonicGain = 0.3;

double clampFreq(double hz) { return std::log2(std::clamp(hz, 1500.0, 10000.0)); }

}  // namespace

void Clarity::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    for (auto& a : amount_) a.snap(0.0);
    logFreq_.snap(clampFreq(4000.0));
    const auto d = design(logFreq_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    reset();
}

void Clarity::reset() {
    for (auto& ch : state_) {
        for (auto& s : ch) s.reset();
    }
}

bool Clarity::active() const {
    for (const auto& a : amount_) {
        if (a.current != 0.0 || a.moving()) return true;
    }
    return false;
}

std::array<BiquadCoeffs, Clarity::kFilters> Clarity::design(double log2Freq) const {
    const double f = std::exp2(log2Freq);
    auto bq = [&](FilterType t, double hz) { return BiquadCoeffs::design({t, hz, 0.0, kButterworthQ}, sampleRate_); };
    std::array<BiquadCoeffs, kFilters> c;
    c[kHigh] = bq(FilterType::HighPass, f);
    c[kHarmonics] = bq(FilterType::HighPass, f * 1.5);
    // Uma oitava e meia em volta de f: de f/1,7 a f*1,7.
    c[kBandHp] = bq(FilterType::HighPass, f / 1.7);
    c[kBandLp] = bq(FilterType::LowPass, std::min(f * 1.7, sampleRate_ * 0.45));
    return c;
}

void Clarity::setTarget(const ClarityParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    const double gainDb = std::clamp(p.gainDb, 0.0, 15.0);
    const double k = p.enabled ? std::pow(10.0, gainDb / 20.0) - 1.0 : 0.0;
    const auto mode = static_cast<std::size_t>(p.mode);
    for (std::size_t m = 0; m < kModes; ++m) amount_[m].moveTo(m == mode ? k : 0.0, rampSamples);
    const double lf = clampFreq(p.frequencyHz);
    if (rampSamples == 0 || !wasActive) {
        logFreq_.snap(lf);
        const auto d = design(lf);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    } else {
        logFreq_.moveTo(lf, rampSamples);
    }
}

void Clarity::beginBlock(std::size_t samples) {
    if (!logFreq_.moving() || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) logFreq_.next();
    const auto d = design(logFreq_.current);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].start(d[i], samples);
}

void Clarity::endBlock() {
    for (auto& c : c_) c.finish();
}

void Clarity::tick(double* frame) {
    const double kNatural = amount_[0].next();
    const double kBright = amount_[1].next();
    const double kPresence = amount_[2].next();
    for (auto& c : c_) c.next();
    if (kNatural == 0.0 && kBright == 0.0 && kPresence == 0.0 && !active()) return;
    const double kHighGain = kNatural + kBright;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        auto& s = state_[ch];
        const double x = frame[ch];
        // Os filtros rodam sempre que o efeito está ativo: trocar de modo não
        // pega estado velho.
        const double high = s[kHigh].tick(c_[kHigh].c, x);
        const double harmonics = s[kHarmonics].tick(c_[kHarmonics].c, std::fabs(high));
        const double band = s[kBandLp].tick(c_[kBandLp].c, s[kBandHp].tick(c_[kBandHp].c, x));
        frame[ch] = x + kHighGain * high + kBright * kHarmonicGain * harmonics + kPresence * band;
    }
}

}  // namespace resonare
