#include "resonare/spectrum_extension.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;
constexpr double kQ1 = 0.5411961001461970;
constexpr double kQ2 = 1.3065629648763766;
// Acima do corte: mais de 50 dB abaixo da referência (média de 4 a 6 kHz).
constexpr double kDeadDb = -50.0;
// Referência abaixo disto (potência por bin): quase silêncio, não dá para medir.
constexpr double kMinReferencePow = 1e-7;
// Só procura cortes entre 8 kHz e o topo; um corte a menos de 1 kHz do topo
// é o fim natural da banda (não é codec).
constexpr double kLowestCutoffHz = 8000.0;
// Intensidade 100% = agudos recriados com a amplitude da oitava de origem.
constexpr double kMaxGain = 1.0;
// Quando o corte detectado muda, o início anda até o novo valor neste tempo.
constexpr double kAutoGlideSec = 0.4;

std::array<double, SpectrumExtension::kMaxOrder + 1> weights(int order) {
    order = std::clamp(order, SpectrumExtension::kMinOrder, SpectrumExtension::kMaxOrder);
    std::array<double, SpectrumExtension::kMaxOrder + 1> w{};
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

void SpectrumExtension::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    params_ = SpectrumExtensionParams{};
    mix_.snap(0.0);
    intensity_.snap(params_.intensity * kMaxGain);
    const auto w = weights(params_.harmonics);
    for (std::size_t k = 0; k < weight_.size(); ++k) weight_[k].snap(w[k]);
    smooth_ = params_.smooth;
    logStart_.snap(std::log2(wantedStart()));
    const auto d = design(logStart_.current, smooth_);
    for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    release_ = 1.0 - std::exp(-1.0 / (0.005 * sampleRate_));

    fft_ = std::make_unique<RealFft>(kFftSize);
    window_.resize(kFftSize);
    for (std::size_t i = 0; i < kFftSize; ++i) {
        // Blackman-Harris de 4 termos (lóbulos laterais em -92 dB).
        const double x = 2.0 * 3.14159265358979323846 * static_cast<double>(i) / static_cast<double>(kFftSize);
        window_[i] = static_cast<float>(0.35875 - 0.48829 * std::cos(x) + 0.14128 * std::cos(2 * x) -
                                        0.01168 * std::cos(3 * x));
    }
    frame_.assign(kFftSize, 0.0f);
    re_.assign(kFftSize / 2 + 1, 0.0f);
    im_.assign(kFftSize / 2 + 1, 0.0f);
    avg_.assign(kFftSize / 2 + 1, 0.0);
    // Uma decisão a cada ~250 ms.
    detectEvery_ = std::max<std::size_t>(1, static_cast<std::size_t>(0.25 * sampleRate_ / 32.0));
    detected_ = 0.0;
    reset();
}

void SpectrumExtension::reset() {
    for (auto& ch : state_) {
        for (auto& s : ch) s.reset();
    }
    env_.fill(0.0);
    std::fill(avg_.begin(), avg_.end(), 0.0);
    fill_ = 0;
    frameReady_ = false;
    frames_ = 0;
    blockCount_ = 0;
    candidate_ = -1.0;
    candidateHits_ = 0;
}

double SpectrumExtension::wantedStart() const {
    const double top = std::min(16000.0, 0.4 * sampleRate_);
    double f = params_.startHz;
    if (params_.autoStart && detected_ > 0.0) f = detected_ / 2.0;
    return std::clamp(f, 2000.0, top);
}

std::array<BiquadCoeffs, SpectrumExtension::kFilters> SpectrumExtension::design(double log2Start,
                                                                              double smooth) const {
    const double f = std::exp2(log2Start);
    const double top = std::min(20000.0, 0.45 * sampleRate_);
    auto bq = [&](FilterType t, double hz, double q) {
        return BiquadCoeffs::design({t, std::min(hz, top), 0.0, q}, sampleRate_);
    };
    std::array<BiquadCoeffs, kFilters> c;
    c[kSrcHp1] = c[kSrcHp2] = bq(FilterType::HighPass, f / 2.0, kButterworthQ);
    c[kSrcLp] = bq(FilterType::LowPass, f, kButterworthQ);
    c[kOutHp1] = bq(FilterType::HighPass, f, kQ1);
    c[kOutHp2] = bq(FilterType::HighPass, f, kQ2);
    // Suavizar: de "nada" (passa-baixa no topo) até 1,5x o início.
    const double lowest = std::min(top, std::max(1.5 * f, 6000.0));
    const double s = std::clamp(smooth, 0.0, 1.0);
    c[kOutLp] = bq(FilterType::LowPass, std::exp2(std::log2(top) + (std::log2(lowest) - std::log2(top)) * s),
                   kButterworthQ);
    return c;
}

void SpectrumExtension::retarget(std::size_t rampSamples) {
    const double ls = std::log2(wantedStart());
    if (rampSamples == 0) {
        logStart_.snap(ls);
        const auto d = design(ls, smooth_);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    } else {
        logStart_.moveTo(ls, rampSamples);
    }
}

void SpectrumExtension::setTarget(const SpectrumExtensionParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    const bool smoothChanged = p.smooth != smooth_;
    params_ = p;
    smooth_ = std::clamp(p.smooth, 0.0, 1.0);
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    intensity_.moveTo(std::clamp(p.intensity, 0.0, 1.0) * kMaxGain, rampSamples);
    const auto w = weights(p.harmonics);
    for (std::size_t k = 0; k < weight_.size(); ++k) weight_[k].moveTo(w[k], rampSamples);
    retarget(wasActive ? rampSamples : 0);
    if (smoothChanged && (rampSamples == 0 || !wasActive)) {
        const auto d = design(logStart_.current, smooth_);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].snap(d[i]);
    } else if (smoothChanged) {
        redesign_ = true;
    }
}

void SpectrumExtension::beginBlock(std::size_t samples) {
    if (samples == 0) return;
    if (logStart_.moving() || redesign_) {
        for (std::size_t i = 0; i < samples; ++i) logStart_.next();
        const auto d = design(logStart_.current, smooth_);
        for (std::size_t i = 0; i < kFilters; ++i) c_[i].start(d[i], samples);
        redesign_ = false;
    }
}

void SpectrumExtension::endBlock() {
    for (auto& c : c_) c.finish();
    if (!params_.autoStart || !active()) return;
    if (frameReady_) {
        frameReady_ = false;
        analyzeFrame();
    }
    if (++blockCount_ < detectEvery_) return;
    blockCount_ = 0;
    detect();
}

void SpectrumExtension::analyzeFrame() {
    for (std::size_t i = 0; i < kFftSize; ++i) frame_[i] *= window_[i];
    fft_->forward(frame_.data(), re_.data(), im_.data());
    // Média exponencial de ~20 quadros (~1 s a 48 kHz); os primeiros entram
    // com peso maior para a média "pegar" logo.
    ++frames_;
    const double k = std::max(1.0 / static_cast<double>(frames_), 0.05);
    for (std::size_t b = 0; b < avg_.size(); ++b) {
        const double p = static_cast<double>(re_[b]) * re_[b] + static_cast<double>(im_[b]) * im_[b];
        avg_[b] += (p - avg_[b]) * k;
    }
    fill_ = 0;
}

void SpectrumExtension::detect() {
    if (frames_ < 8) return;
    const double binHz = sampleRate_ / static_cast<double>(kFftSize);
    auto bin = [&](double hz) { return std::min(avg_.size() - 1, static_cast<std::size_t>(hz / binHz)); };
    double ref = 0.0;
    const std::size_t r0 = bin(4000.0), r1 = bin(6000.0);
    for (std::size_t b = r0; b <= r1; ++b) ref += avg_[b];
    ref /= static_cast<double>(r1 - r0 + 1);
    if (ref < kMinReferencePow) return;
    const double dead = ref * std::pow(10.0, kDeadDb / 10.0);
    const double topHz = std::min(21000.0, 0.45 * sampleRate_);
    const std::size_t lo = bin(kLowestCutoffHz), hi = bin(topHz);
    // Bin vivo mais alto (média de 3 vizinhos, para um bin isolado não decidir).
    std::size_t alive = lo;
    for (std::size_t b = hi; b > lo; --b) {
        const double p = (avg_[b - 1] + avg_[b] + avg_[std::min(b + 1, avg_.size() - 1)]) / 3.0;
        if (p > dead) {
            alive = b;
            break;
        }
    }
    const double aliveHz = static_cast<double>(alive) * binHz;
    // Arredonda para 250 Hz (o número não fica "dançando").
    const double cutoff = aliveHz > topHz - 1000.0 ? 0.0 : std::round(aliveHz / 250.0) * 250.0;
    // Só troca depois de ~1 s concordando (4 decisões seguidas).
    if (std::fabs(cutoff - candidate_) < 1.0) {
        ++candidateHits_;
    } else {
        candidate_ = cutoff;
        candidateHits_ = 1;
    }
    if (candidateHits_ >= 4 && cutoff != detected_) {
        detected_ = cutoff;
        retarget(static_cast<std::size_t>(kAutoGlideSec * sampleRate_));
    }
}

void SpectrumExtension::tick(double* frame) {
    const double w = mix_.next();
    const double gain = intensity_.next();
    std::array<double, kMaxOrder + 1> wk{};
    for (std::size_t k = 2; k < weight_.size(); ++k) wk[k] = weight_[k].next();
    for (auto& c : c_) c.next();
    if (w == 0.0 && !mix_.moving()) return;

    if (params_.autoStart && !frameReady_) {
        double m = 0.0;
        for (std::size_t ch = 0; ch < channels_; ++ch) m += frame[ch];
        frame_[fill_] = static_cast<float>(m / static_cast<double>(std::max<std::size_t>(channels_, 1)));
        if (++fill_ >= kFftSize) frameReady_ = true;
    }

    for (std::size_t ch = 0; ch < channels_; ++ch) {
        auto& s = state_[ch];
        auto run = [&](Filter f, double x) { return s[f].tick(c_[f].c, x); };
        const double x = frame[ch];
        const double src = run(kSrcLp, run(kSrcHp2, run(kSrcHp1, x)));
        const double a = std::fabs(src);
        double& env = env_[ch];
        env = a > env ? a : env + (a - env) * release_;
        double h = 0.0;
        if (env > 1e-9) {
            const double u = std::clamp(src / env, -1.0, 1.0);
            double tPrev = 1.0, t = u;
            for (int k = 2; k <= kMaxOrder; ++k) {
                const double next = 2.0 * u * t - tPrev;
                tPrev = t;
                t = next;
                h += wk[k] * t;
            }
            h *= env;
        }
        h = run(kOutLp, run(kOutHp2, run(kOutHp1, h)));
        const double y = x + gain * h;
        frame[ch] = x + (y - x) * w;
    }
}

}  // namespace resonare
