#include "resonare/limiter.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {
double dbToGain(double db) { return std::pow(10.0, db / 20.0); }
constexpr std::size_t kMask = Limiter::kMaxWindow - 1;
}  // namespace

void Limiter::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    const auto look = static_cast<std::size_t>(std::lround(kLookaheadMs * sampleRate_ / 1000.0));
    window_ = std::clamp<std::size_t>(look + 1, 1, kMaxWindow);
    enabled_.snap(0.0);
    drive_.snap(1.0);
    ceiling_.snap(dbToGain(-1.0));
    releaseCoef_ = 1.0 - std::exp(-1.0 / (0.060 * sampleRate_));
    reset();
}

void Limiter::reset() {
    delay_.fill(0.0f);
    delayPos_ = 0;
    minHead_ = minTail_ = 0;
    n_ = 0;
    box_.fill(1.0);
    boxPos_ = 0;
    boxSum_ = static_cast<double>(window_);
    release_ = 1.0;
    minGain_ = 1.0;
}

void Limiter::setTarget(const LimiterParams& p, std::size_t rampSamples) {
    enabled_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    drive_.moveTo(dbToGain(std::clamp(p.driveDb, 0.0, 24.0)), rampSamples);
    ceiling_.moveTo(dbToGain(std::clamp(p.ceilingDb, -24.0, 0.0)), rampSamples);
    const double ms = std::clamp(p.releaseMs, 1.0, 2000.0);
    releaseCoef_ = 1.0 - std::exp(-1.0 / (ms * 0.001 * sampleRate_));
}

// Mínimo de g nas últimas window_ amostras (fila monotônica, O(1) amortizado).
double Limiter::held(double g) {
    const auto gf = static_cast<float>(g);
    while (minTail_ != minHead_ && minVal_[(minTail_ - 1) & kMask] >= gf) --minTail_;
    minVal_[minTail_ & kMask] = gf;
    minIdx_[minTail_ & kMask] = n_;
    ++minTail_;
    while (minIdx_[minHead_ & kMask] + window_ <= n_) ++minHead_;
    ++n_;
    return minVal_[minHead_ & kMask];
}

void Limiter::tick(double* frame, double mix) {
    const double lw = enabled_.next() * mix;
    const double drive = 1.0 + (drive_.next() - 1.0) * lw;
    const double ceiling = ceiling_.next();

    // Sinal com ganho entra no atraso; o mais antigo sai.
    float* slot = delay_.data() + delayPos_ * kMaxChannels;
    const std::size_t outPos = (delayPos_ + 1 == window_) ? 0 : delayPos_ + 1;
    const float* out = delay_.data() + outPos * kMaxChannels;
    double peak = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double z = frame[ch] * drive;
        slot[ch] = static_cast<float>(z);
        peak = std::max(peak, std::fabs(z));
    }
    delayPos_ = outPos;

    // Ganho necessário agora -> mínimo da janela -> soltura -> média móvel.
    const double need = peak > ceiling ? ceiling / peak : 1.0;
    const double h = held(need);
    release_ = h < release_ ? h : release_ + (h - release_) * releaseCoef_;
    boxSum_ += release_ - box_[boxPos_];
    box_[boxPos_] = release_;
    if (++boxPos_ == window_) {
        // Recalcula a soma uma vez por janela para não acumular arredondamento.
        boxPos_ = 0;
        boxSum_ = 0.0;
        for (std::size_t i = 0; i < window_; ++i) boxSum_ += box_[i];
    }
    const double smooth = std::min(1.0, boxSum_ / static_cast<double>(window_));

    const double gain = 1.0 + (smooth - 1.0) * lw;
    minGain_ = std::min(minGain_, gain);
    for (std::size_t ch = 0; ch < channels_; ++ch) frame[ch] = out[ch] * gain;
}

}  // namespace resonare
