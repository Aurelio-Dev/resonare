#include "resonare/dialogue.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kButterworthQ = 0.7071067811865476;

// Razão (energia da fala no meio / energia total) que vira 0 e 1 de confiança.
constexpr double kRatioLow = 0.35;
constexpr double kRatioHigh = 0.70;
// Abaixo disso (energia média da faixa da fala, ~-60 dBFS) não é voz.
constexpr double kSpeechFloor = 1e-6;

double onePole(double ms, double sampleRate) { return 1.0 - std::exp(-1.0 / (ms * 0.001 * sampleRate)); }

}  // namespace

BiquadCoeffs DialogueEnhancer::bandPass(double frequencyHz, double q, double sampleRate) {
    // RBJ, passa-faixa com ganho 0 dB no centro (fase 0 ali: somar ao sinal
    // original vira um sino sem cancelamento).
    const double w0 = 2.0 * kPi * std::min(frequencyHz, sampleRate * 0.45) / sampleRate;
    const double alpha = std::sin(w0) / (2.0 * q);
    const double a0 = 1.0 + alpha;
    BiquadCoeffs c;
    c.b0 = alpha / a0;
    c.b1 = 0.0;
    c.b2 = -alpha / a0;
    c.a1 = -2.0 * std::cos(w0) / a0;
    c.a2 = (1.0 - alpha) / a0;
    return c;
}

void DialogueEnhancer::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::max<std::size_t>(1, std::min(channels, kMaxChannels));
    presence_ = bandPass(kPresenceHz, kPresenceQ, sampleRate_);
    speechHp_ = BiquadCoeffs::design({FilterType::HighPass, 250.0, 0.0, kButterworthQ}, sampleRate_);
    speechLp_ = BiquadCoeffs::design({FilterType::LowPass, std::min(4000.0, sampleRate_ * 0.45), 0.0, kButterworthQ},
                                     sampleRate_);
    energyCoef_ = onePole(50.0, sampleRate_);
    attackCoef_ = onePole(30.0, sampleRate_);
    releaseCoef_ = onePole(400.0, sampleRate_);
    mix_.snap(0.0);
    amount_.snap(0.5);
    background_.snap(0.3);
    reset();
}

void DialogueEnhancer::reset() {
    for (auto& s : presenceState_) s.reset();
    speechHpState_.reset();
    speechLpState_.reset();
    eSpeech_ = eAll_ = 0.0;
    conf_ = adaptive_ ? 0.0 : 1.0;
}

void DialogueEnhancer::setTarget(const DialogueParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    adaptive_ = p.adaptive;
    if (!wasActive) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    amount_.moveTo(std::clamp(p.amount, 0.0, 1.0), rampSamples);
    background_.moveTo(std::clamp(p.background, 0.0, 1.0), rampSamples);
}

void DialogueEnhancer::detect(double m, double s) {
    const double sp = speechLpState_.tick(speechLp_, speechHpState_.tick(speechHp_, m));
    eSpeech_ += (sp * sp - eSpeech_) * energyCoef_;
    eAll_ += (m * m + s * s - eAll_) * energyCoef_;
    double want = 1.0;
    if (adaptive_) {
        if (eSpeech_ < kSpeechFloor) {
            want = 0.0;
        } else {
            const double ratio = eSpeech_ / (eAll_ + 1e-12);
            const double t = std::clamp((ratio - kRatioLow) / (kRatioHigh - kRatioLow), 0.0, 1.0);
            want = t * t * (3.0 - 2.0 * t);
        }
    }
    conf_ += (want - conf_) * (want > conf_ ? attackCoef_ : releaseCoef_);
}

void DialogueEnhancer::tick(double* frame) {
    const double w = mix_.next();
    const double amount = amount_.next();
    const double background = background_.next();
    if (w == 0.0 && !mix_.moving()) return;

    if (amount != boostFor_) {
        boostFor_ = amount;
        boost_ = std::pow(10.0, kMaxBoostDb * amount / 20.0) - 1.0;
    }
    const double boost = boost_;
    if (channels_ == 2) {
        const double l = frame[0], r = frame[1];
        const double m = 0.5 * (l + r), s = 0.5 * (l - r);
        detect(m, s);
        const double k = boost * conf_;
        const double mOut = m + k * presenceState_[0].tick(presence_, m);
        const double sOut = s * (1.0 - kMaxDuck * background * conf_);
        frame[0] = l + (mOut + sOut - l) * w;
        frame[1] = r + (mOut - sOut - r) * w;
        return;
    }
    // Mono ou multicanal: cada canal é "meio"; a detecção usa a média.
    double avg = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) avg += frame[ch];
    detect(avg / static_cast<double>(channels_), 0.0);
    const double k = boost * conf_;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double x = frame[ch];
        const double y = x + k * presenceState_[ch].tick(presence_, x);
        frame[ch] = x + (y - x) * w;
    }
}

}  // namespace resonare
