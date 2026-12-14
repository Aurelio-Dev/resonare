#include "resonare/reverb.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

// Afinação do Freeverb (em amostras a 44,1 kHz).
constexpr std::array<int, Reverb::kCombs> kCombTuning = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
constexpr std::array<int, Reverb::kAllpasses> kAllpassTuning = {556, 441, 341, 225};
constexpr int kStereoSpread = 23;
constexpr double kFixedGain = 0.015;
constexpr double kScaleWet = 3.0;
constexpr double kScaleDamp = 0.4;
constexpr double kScaleRoom = 0.28;
constexpr double kOffsetRoom = 0.7;
constexpr float kAllpassFeedback = 0.5f;

// Zera valores minúsculos (evita números desnormalizados, que deixam a CPU
// muito lenta quando a cauda some).
inline float flush(float v) { return std::fabs(v) < 1e-20f ? 0.0f : v; }

}  // namespace

double Reverb::feedbackFor(double roomSize) { return std::clamp(roomSize, 0.0, 1.0) * kScaleRoom + kOffsetRoom; }

double Reverb::decaySeconds(double roomSize) {
    double sum = 0.0;
    for (int t : kCombTuning) sum += t;
    const double delay = sum / kCombs / 44100.0;
    return -3.0 * delay / std::log10(feedbackFor(roomSize));
}

void Reverb::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = channels;
    const double scale = sampleRate_ / 44100.0;
    for (std::size_t s = 0; s < sides_.size(); ++s) {
        const int spread = s == 0 ? 0 : kStereoSpread;
        for (std::size_t i = 0; i < kCombs; ++i) {
            const auto len = static_cast<std::size_t>(std::max(1.0, std::round((kCombTuning[i] + spread) * scale)));
            sides_[s].combs[i].buf.assign(len, 0.0f);
        }
        for (std::size_t i = 0; i < kAllpasses; ++i) {
            const auto len =
                static_cast<std::size_t>(std::max(1.0, std::round((kAllpassTuning[i] + spread) * scale)));
            sides_[s].allpasses[i].buf.assign(len, 0.0f);
        }
    }
    pre_.assign(static_cast<std::size_t>(kMaxPreDelayMs * 0.001 * sampleRate_) + 2, 0.0f);
    mix_.snap(0.0);
    lowCutHz_ = highCutHz_ = 0.0;
    setTarget(ReverbParams{}, 0);
    reset();
}

void Reverb::reset() {
    for (auto& side : sides_) {
        for (auto& c : side.combs) {
            std::fill(c.buf.begin(), c.buf.end(), 0.0f);
            c.pos = 0;
            c.store = 0.0f;
        }
        for (auto& a : side.allpasses) {
            std::fill(a.buf.begin(), a.buf.end(), 0.0f);
            a.pos = 0;
        }
        side.low.reset();
        side.high.reset();
    }
    std::fill(pre_.begin(), pre_.end(), 0.0f);
    prePos_ = 0;
}

void Reverb::setTarget(const ReverbParams& p, std::size_t rampSamples) {
    std::size_t n = rampSamples;
    if (!active()) {
        // Parada: as linhas de atraso só são limpas quando vai ligar (limpar
        // é um memset de ~130 KB, à toa a cada ajuste de outro efeito).
        if (p.enabled) reset();
        n = 0;
    }
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    feedback_.moveTo(feedbackFor(p.roomSize), n);
    damp_.moveTo(std::clamp(p.damping, 0.0, 1.0) * kScaleDamp, n);
    const double wet = std::clamp(p.amount, 0.0, 1.0) * kScaleWet;
    const double width = std::clamp(p.width, 0.0, 1.0);
    wet1_.moveTo(wet * (width / 2.0 + 0.5), n);
    wet2_.moveTo(wet * ((1.0 - width) / 2.0), n);
    dry_.moveTo(std::clamp(p.dry, 0.0, 1.0), n);
    preDelay_ = std::min(static_cast<std::size_t>(std::clamp(p.preDelayMs, 0.0, kMaxPreDelayMs) * 0.001 * sampleRate_),
                         pre_.empty() ? 0 : pre_.size() - 1);
    const double top = 0.45 * sampleRate_;
    const double low = std::clamp(p.lowCutHz, 20.0, 500.0);
    const double high = std::min(std::clamp(p.highCutHz, 2000.0, 20000.0), top);
    if (low != lowCutHz_ || high != highCutHz_) {
        lowCutHz_ = low;
        highCutHz_ = high;
        lowCut_.start(BiquadCoeffs::design({FilterType::HighPass, low, 0.0, 0.7071}, sampleRate_), n);
        highCut_.start(BiquadCoeffs::design({FilterType::LowPass, high, 0.0, 0.7071}, sampleRate_), n);
        cutLeft_ = n;
    }
}

void Reverb::tick(double* frame) {
    const double w = mix_.next();
    const float fb = static_cast<float>(feedback_.next());
    const float damp = static_cast<float>(damp_.next());
    const double wet1 = wet1_.next();
    const double wet2 = wet2_.next();
    const double dry = dry_.next();
    if (cutLeft_ > 0) {
        lowCut_.next();
        highCut_.next();
        if (--cutLeft_ == 0) {
            lowCut_.finish();
            highCut_.finish();
        }
    }
    if (w == 0.0 && !mix_.moving()) return;
    if (channels_ == 0) return;

    const bool stereo = channels_ >= 2;
    const double in = stereo ? frame[0] + frame[1] : 2.0 * frame[0];
    // Pré-atraso (mono).
    const std::size_t size = pre_.size();
    pre_[prePos_] = static_cast<float>(in * kFixedGain);
    const std::size_t readPos = (prePos_ + size - preDelay_) % size;
    const float input = pre_[readPos];
    prePos_ = (prePos_ + 1) % size;

    std::array<double, 2> out{};
    const float damp1 = 1.0f - damp;
    for (std::size_t s = 0; s < (stereo ? 2u : 1u); ++s) {
        Side& side = sides_[s];
        float acc = 0.0f;
        for (auto& c : side.combs) {
            const float o = c.buf[c.pos];
            c.store = flush(o * damp1 + c.store * damp);
            c.buf[c.pos] = flush(input + c.store * fb);
            if (++c.pos >= c.buf.size()) c.pos = 0;
            acc += o;
        }
        for (auto& a : side.allpasses) {
            const float b = a.buf[a.pos];
            a.buf[a.pos] = flush(acc + b * kAllpassFeedback);
            if (++a.pos >= a.buf.size()) a.pos = 0;
            acc = b - acc;
        }
        double v = side.low.tick(lowCut_.c, acc);
        out[s] = side.high.tick(highCut_.c, v);
    }

    if (stereo) {
        const double l = frame[0], r = frame[1];
        const double yl = out[0] * wet1 + out[1] * wet2 + l * dry;
        const double yr = out[1] * wet1 + out[0] * wet2 + r * dry;
        frame[0] = l + (yl - l) * w;
        frame[1] = r + (yr - r) * w;
        // Canais além de L e R (raro): só o som original.
        for (std::size_t ch = 2; ch < channels_; ++ch) frame[ch] = frame[ch] + (frame[ch] * dry - frame[ch]) * w;
    } else {
        const double x = frame[0];
        const double y = out[0] * (wet1 + wet2) + x * dry;
        frame[0] = x + (y - x) * w;
    }
}

}  // namespace resonare
