#include "resonare/bass.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;

BiquadCoeffs lowPassAt(double log2Freq, double sampleRate) {
    return BiquadCoeffs::design({FilterType::LowPass, std::exp2(log2Freq), 0.0, kButterworthQ}, sampleRate);
}

double clampFreq(double hz) { return std::log2(std::clamp(hz, 20.0, 500.0)); }

}  // namespace

void BassBoost::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    detect_ = 1.0 - std::exp(-1.0 / (0.001 * sampleRate_));   // 1 ms
    attack_ = 1.0 - std::exp(-1.0 / (0.005 * sampleRate_));   // 5 ms
    release_ = 1.0 - std::exp(-1.0 / (0.150 * sampleRate_));  // 150 ms
    amount_.snap(0.0);
    dynamic_.snap(1.0);
    logFreq_.snap(clampFreq(80.0));
    coeffs_ = coeffEnd_ = lowPassAt(logFreq_.current, sampleRate_);
    reset();
}

void BassBoost::reset() {
    for (auto& s : state_) s.reset();
    env_ = 0.0;
    allow_ = 1.0;
    stepping_ = false;
}

void BassBoost::setTarget(const BassParams& p, std::size_t rampSamples) {
    const double gainDb = std::clamp(p.gainDb, 0.0, 18.0);
    const double k = p.enabled ? std::pow(10.0, gainDb / 20.0) - 1.0 : 0.0;
    // Saindo do zero: o estado do filtro está velho (não rodou). Começa limpo;
    // a rampa do ganho parte de 0, então não há transiente audível.
    const bool wasActive = active();
    if (!wasActive) reset();
    amount_.moveTo(k, rampSamples);
    dynamic_.moveTo(p.dynamic ? 1.0 : 0.0, rampSamples);
    const double lf = clampFreq(p.frequencyHz);
    if (rampSamples == 0 || !wasActive) {
        logFreq_.snap(lf);
        coeffs_ = coeffEnd_ = lowPassAt(lf, sampleRate_);
        stepping_ = false;
    } else {
        logFreq_.moveTo(lf, rampSamples);
    }
}

void BassBoost::beginBlock(std::size_t samples) {
    stepping_ = false;
    if (!logFreq_.moving() || samples == 0) return;
    for (std::size_t i = 0; i < samples; ++i) logFreq_.next();
    coeffEnd_ = lowPassAt(logFreq_.current, sampleRate_);
    const double inv = 1.0 / static_cast<double>(samples);
    coeffStep_ = {(coeffEnd_.b0 - coeffs_.b0) * inv, (coeffEnd_.b1 - coeffs_.b1) * inv,
                  (coeffEnd_.b2 - coeffs_.b2) * inv, (coeffEnd_.a1 - coeffs_.a1) * inv,
                  (coeffEnd_.a2 - coeffs_.a2) * inv};
    stepping_ = true;
}

void BassBoost::endBlock() {
    if (stepping_) coeffs_ = coeffEnd_;  // termina no valor exato
    stepping_ = false;
}

void BassBoost::tick(double* frame) {
    const double k = amount_.next();
    const double dyn = dynamic_.next();
    if (stepping_) {
        coeffs_.b0 += coeffStep_.b0;
        coeffs_.b1 += coeffStep_.b1;
        coeffs_.b2 += coeffStep_.b2;
        coeffs_.a1 += coeffStep_.a1;
        coeffs_.a2 += coeffStep_.a2;
    }
    if (k == 0.0 && !amount_.moving()) return;

    std::array<double, kMaxChannels> low{};
    double peak = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        low[ch] = state_[ch].tick(coeffs_, frame[ch]);
        peak = std::max(peak, std::fabs(low[ch]));
    }
    // Detector de nível dos graves (canais ligados: mesmo ganho em todos).
    env_ += (peak - env_) * (peak > env_ ? detect_ : release_);

    // Fator do modo dinâmico (0..1): quanto de k pode entrar sem o grave
    // reforçado passar de kDynamicCeiling. Suavizado para a variação do
    // detector dentro de cada ciclo do grave não virar distorção.
    double allow = 1.0;
    if (k > 0.0 && env_ > 1e-9) allow = std::clamp((kDynamicCeiling / env_ - 1.0) / k, 0.0, 1.0);
    allow_ += (allow - allow_) * (allow < allow_ ? attack_ : release_);
    const double kEff = k * (1.0 - dyn * (1.0 - allow_));
    for (std::size_t ch = 0; ch < channels_; ++ch) frame[ch] += kEff * low[ch];
}

}  // namespace resonare
