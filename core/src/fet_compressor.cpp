#include "resonare/fet_compressor.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

double timeCoef(double ms, double sampleRate) {
    return 1.0 - std::exp(-1.0 / (std::max(ms, 0.001) * 0.001 * sampleRate));
}

double effectiveRatio(const FetCompressorParams& p) { return p.allButtons ? 20.0 : std::clamp(p.ratio, 1.0, 20.0); }

double effectiveKnee(const FetCompressorParams& p) {
    const double r = effectiveRatio(p);
    double k = p.autoKnee ? FetCompressor::autoKneeDb(r) : std::clamp(p.kneeDb, 0.0, 24.0);
    if (p.allButtons) k = std::max(k, 8.0);
    return k;
}

// Saturação suave só acima de 0,9 (o resto passa igual).
double softClip(double y) {
    const double a = std::fabs(y);
    if (a <= 0.9) return y;
    const double c = 0.9 + 0.1 * std::tanh((a - 0.9) / 0.1);
    return y < 0.0 ? -c : c;
}

}  // namespace

double FetCompressor::autoKneeDb(double ratio) { return std::clamp(18.0 / std::max(ratio, 1.0), 2.0, 12.0); }

double FetCompressor::staticReductionDb(double levelDb, double thresholdDb, double ratio, double kneeDb) {
    const double slope = 1.0 / std::max(ratio, 1.0) - 1.0;
    const double over = levelDb - thresholdDb;
    if (kneeDb > 0.0 && 2.0 * std::fabs(over) <= kneeDb) {
        const double t = over + kneeDb / 2.0;
        return slope * t * t / (2.0 * kneeDb);
    }
    return over > 0.0 ? slope * over : 0.0;
}

double FetCompressor::autoMakeupDb(double thresholdDb, double ratio, double kneeDb) {
    return std::clamp(-0.5 * staticReductionDb(0.0, thresholdDb, ratio, kneeDb), 0.0, 24.0);
}

void FetCompressor::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    rmsCoef_ = timeCoef(10.0, sampleRate_);
    crestPeakCoef_ = timeCoef(200.0, sampleRate_);
    crestRmsCoef_ = timeCoef(300.0, sampleRate_);
    mix_.snap(0.0);
    setTarget(FetCompressorParams{}, 0);
    reset();
}

void FetCompressor::reset() {
    rms_ = crestPeak_ = crestRms_ = 0.0;
    grDb_ = 0.0;
    meters_ = Meters{};
}

void FetCompressor::setTarget(const FetCompressorParams& p, std::size_t rampSamples) {
    std::size_t n = rampSamples;
    if (!active()) {
        reset();
        n = 0;
    }
    params_ = p;
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    const double t = std::clamp(p.thresholdDb, -60.0, 0.0);
    const double r = effectiveRatio(p);
    const double k = effectiveKnee(p);
    threshold_.moveTo(t, n);
    slope_.moveTo(1.0 / r - 1.0, n);
    knee_.moveTo(k, n);
    makeupDb_.moveTo(p.autoGain ? autoMakeupDb(t, r, k) : std::clamp(p.makeupDb, 0.0, 24.0), n);
    wet_.moveTo(std::clamp(p.mix, 0.0, 1.0), n);
    grit_.moveTo(p.allButtons ? 1.0 : 0.0, n);
    attackCoef_ = timeCoef(std::clamp(p.attackMs, 0.02, 80.0), sampleRate_);
    releaseCoef_ = timeCoef(std::clamp(p.releaseMs, 20.0, 1500.0), sampleRate_);
}

void FetCompressor::tick(double* frame) {
    const double w = mix_.next();
    const double thr = threshold_.next();
    const double slope = slope_.next();
    const double knee = knee_.next();
    const double makeup = makeupDb_.next();
    const double wet = wet_.next();
    const double grit = grit_.next();
    if (w == 0.0 && !mix_.moving()) return;

    // Detector ligado: maior pico entre os canais e média quadrática da soma.
    double peak = 0.0, sq = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double a = std::fabs(frame[ch]);
        peak = std::max(peak, a);
        sq += frame[ch] * frame[ch];
    }
    sq /= static_cast<double>(std::max<std::size_t>(channels_, 1));
    rms_ += (sq - rms_) * rmsCoef_;
    const double rms = std::sqrt(std::max(rms_, 0.0));
    double level = peak;
    switch (params_.detection) {
        case FetDetection::Rms: level = rms; break;
        case FetDetection::Balanced: level = 0.5 * (peak + rms); break;
        case FetDetection::Peak:
        default: break;
    }
    const double levelDb = 20.0 * std::log10(std::max(level, 1e-9));

    // Curva estática (com joelho suave), com os parâmetros em rampa.
    double want = 0.0;
    const double over = levelDb - thr;
    if (knee > 0.0 && 2.0 * std::fabs(over) <= knee) {
        const double tk = over + knee / 2.0;
        want = slope * tk * tk / (2.0 * knee);
    } else if (over > 0.0) {
        want = slope * over;
    }

    double attack = attackCoef_, release = releaseCoef_;
    if (params_.autoAttack || params_.autoRelease) {
        crestPeak_ = std::max(peak, crestPeak_ + (peak - crestPeak_) * crestPeakCoef_);
        crestRms_ += (sq - crestRms_) * crestRmsCoef_;
        const double crestDb = 20.0 * std::log10(std::max(crestPeak_, 1e-9) / std::max(std::sqrt(crestRms_), 1e-9));
        // Crista de 3 dB (som "chapado") a 20 dB (bateria): ataque 0,5 a 15 ms.
        if (params_.autoAttack) attack = timeCoef(std::clamp(0.5 + (crestDb - 3.0) * 0.85, 0.5, 15.0), sampleRate_);
        // Liberação: 60 ms com pouca redução, até ~800 ms com redução grande.
        if (params_.autoRelease) release = timeCoef(std::clamp(60.0 + 45.0 * -grDb_, 60.0, 800.0), sampleRate_);
    }
    grDb_ += (want - grDb_) * (want < grDb_ ? attack : release);

    const double g = std::pow(10.0, (grDb_ + makeup) / 20.0);
    double outPeak = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double x = frame[ch];
        double c = x * g;
        // "Tudo": um pouco de saturação (a distorção típica do FET apertado).
        if (grit > 0.0) c += (std::tanh(1.5 * c) / 1.5 - c) * 0.5 * grit;
        double y = x + (c - x) * wet;
        if (params_.noClip) y = softClip(y);
        y = x + (y - x) * w;
        frame[ch] = y;
        outPeak = std::max(outPeak, std::fabs(y));
    }
    meters_.reductionDb = std::min(meters_.reductionDb, grDb_);
    meters_.inputPeak = std::max(meters_.inputPeak, peak);
    meters_.outputPeak = std::max(meters_.outputPeak, outPeak);
}

}  // namespace resonare
