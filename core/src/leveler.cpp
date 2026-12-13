#include "resonare/leveler.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

void Leveler::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    hp_ = BiquadCoeffs::design({FilterType::HighPass, 100.0, 0.0, 0.5}, sampleRate_);
    shelf_ = BiquadCoeffs::design({FilterType::HighShelf, 1500.0, 4.0, 0.7071}, sampleRate_);
    avgCoef_ = 1.0 - std::exp(-1.0 / (kWindowMs * 0.001 * sampleRate_));
    mix_.snap(0.0);
    setTarget(LevelerParams{}, 0);
    reset();
}

void Leveler::reset() {
    for (auto& s : hpState_) s.reset();
    for (auto& s : shelfState_) s.reset();
    meanSquare_ = 0.0;
    gainDb_ = 0.0;
    gainLin_ = 1.0;
    warmup_ = static_cast<std::size_t>(kWindowMs * 0.001 * sampleRate_);
}

void Leveler::setTarget(const LevelerParams& p, std::size_t rampSamples) {
    // Saindo do zero: começa do ganho 0 dB e de uma medição nova.
    if (!active()) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    targetDb_ = std::clamp(p.targetDb, -30.0, -6.0);
    maxGainDb_ = std::clamp(p.maxGainDb, 0.0, 18.0);
    const double speed = std::clamp(p.speedDbPerS, 0.5, 20.0);
    upStep_ = speed / sampleRate_;
    downStep_ = 4.0 * speed / sampleRate_;
}

void Leveler::tick(double* frame) {
    const double mix = mix_.next();
    if (mix == 0.0 && !mix_.moving()) return;

    // Medição (antes do ganho): média quadrática ponderada, média dos canais.
    double sum = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double w = shelfState_[ch].tick(shelf_, hpState_[ch].tick(hp_, frame[ch]));
        sum += w * w;
    }
    meanSquare_ += (sum / static_cast<double>(channels_) - meanSquare_) * avgCoef_;
    if (warmup_ > 0) --warmup_;

    const double levelDb = 10.0 * std::log10(meanSquare_ + 1e-12);
    if (warmup_ == 0 && levelDb > targetDb_ - kGateBelowTargetDb) {
        const double want = std::clamp(targetDb_ - levelDb, -kMaxCutDb, maxGainDb_);
        const double delta = want - gainDb_;
        gainDb_ += std::clamp(delta, -downStep_, upStep_);
        gainLin_ = std::pow(10.0, gainDb_ / 20.0);
    } else if (gainDb_ > maxGainDb_) {
        // Ganho máximo reduzido durante uma pausa: obedece mesmo assim.
        gainDb_ = std::max(maxGainDb_, gainDb_ - downStep_);
        gainLin_ = std::pow(10.0, gainDb_ / 20.0);
    }

    const double g = 1.0 + (gainLin_ - 1.0) * mix;
    for (std::size_t ch = 0; ch < channels_; ++ch) frame[ch] *= g;
}

}  // namespace resonare
