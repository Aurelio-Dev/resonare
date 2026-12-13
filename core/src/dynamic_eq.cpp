#include "resonare/dynamic_eq.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kButterworthQ = 0.7071067811865476;

// Passa-faixa com pico de 0 dB e fase zero no centro (Audio EQ Cookbook).
BiquadCoeffs bandPass(double f, double q, double fs) {
    const double w0 = 2.0 * kPi * f / fs;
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

}  // namespace

void DynamicEq::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    mix_.snap(0.0);
    count_ = 0;
    for (auto& b : bands_) {
        b = Band{};
        b.amount.snap(0.0);
        applyBand(b, DynamicBand{}, 0, true);
    }
    reset();
}

void DynamicEq::restart(Band& b) {
    for (auto& s : b.detectState) s.reset();
    for (auto& s : b.procState) s.reset();
    b.hold = b.blockPeak = b.gainDb = b.effDb = 0.0;
    b.proc.snap(BiquadCoeffs{});
    b.procIdentity = true;
}

void DynamicEq::reset() {
    for (auto& b : bands_) restart(b);
}

double DynamicEq::bandFrequency(const Band& b) const {
    return std::min(std::exp2(b.logFreq.current), sampleRate_ * 0.45);
}

BiquadCoeffs DynamicEq::designDetect(const Band& b) const {
    const double f = bandFrequency(b);
    switch (b.p.type) {
        case DynamicBandType::LowShelf:
            return BiquadCoeffs::design({FilterType::LowPass, f, 0.0, kButterworthQ}, sampleRate_);
        case DynamicBandType::HighShelf:
            return BiquadCoeffs::design({FilterType::HighPass, f, 0.0, kButterworthQ}, sampleRate_);
        case DynamicBandType::Peak:
        default:
            return bandPass(f, std::exp2(b.logQ.current), sampleRate_);
    }
}

BiquadCoeffs DynamicEq::designProc(const Band& b, double gainDb) const {
    const double f = bandFrequency(b);
    switch (b.p.type) {
        case DynamicBandType::LowShelf:
            return BiquadCoeffs::design({FilterType::LowShelf, f, gainDb, kButterworthQ}, sampleRate_);
        case DynamicBandType::HighShelf:
            return BiquadCoeffs::design({FilterType::HighShelf, f, gainDb, kButterworthQ}, sampleRate_);
        case DynamicBandType::Peak:
        default:
            return BiquadCoeffs::design({FilterType::Peaking, f, gainDb, std::exp2(b.logQ.current)}, sampleRate_);
    }
}

// Aplica os parâmetros na banda. snap: troca na hora (banda fora do ar ou
// troca de tipo); senão frequência e Q andam com rampa.
void DynamicEq::applyBand(Band& b, const DynamicBand& p, std::size_t rampSamples, bool snap) {
    b.p = p;
    b.p.frequencyHz = std::clamp(p.frequencyHz, 20.0, 20000.0);
    b.p.q = std::clamp(p.q, 0.3, 10.0);
    b.p.thresholdDb = std::clamp(p.thresholdDb, -60.0, 0.0);
    b.p.rangeDb = std::clamp(p.rangeDb, -18.0, 18.0);
    b.p.attackMs = std::clamp(p.attackMs, 0.5, 200.0);
    b.p.releaseMs = std::clamp(p.releaseMs, 10.0, 2000.0);
    const double lf = std::log2(b.p.frequencyHz), lq = std::log2(b.p.q);
    // Segura do detector: ~2 períodos da frequência (mínimo 5 ms).
    b.holdRate = 1.0 / (std::max(0.005, 2.0 / b.p.frequencyHz) * sampleRate_);
    if (snap || rampSamples == 0) {
        b.logFreq.snap(lf);
        b.logQ.snap(lq);
        b.detect.snap(designDetect(b));
    } else {
        b.logFreq.moveTo(lf, rampSamples);
        b.logQ.moveTo(lq, rampSamples);
    }
}

void DynamicEq::setTarget(const DynamicEqParams& params, std::size_t rampSamples) {
    rampSamples_ = rampSamples;
    const bool wasActive = active();
    if (!wasActive) reset();
    mix_.moveTo(params.enabled && params.bandCount > 0 ? 1.0 : 0.0, rampSamples);
    const std::size_t n = std::min(params.bandCount, kMaxBands);
    for (std::size_t i = 0; i < kMaxBands; ++i) {
        Band& b = bands_[i];
        const bool idle = b.amount.current == 0.0 && !b.amount.moving();
        if (i >= n) {
            b.waiting = false;
            b.amount.moveTo(0.0, rampSamples);
            continue;
        }
        const DynamicBand& p = params.bands[i];
        const double on = p.enabled ? 1.0 : 0.0;
        if (idle || rampSamples == 0 || !wasActive) {
            // Fora do ar: troca tudo na hora e entra com rampa.
            b.waiting = false;
            applyBand(b, p, 0, true);
            restart(b);
            b.amount.moveTo(on, rampSamples);
        } else if (b.p.type != p.type) {
            // Outro tipo de filtro: a banda sai (ganho vai a 0 dB), troca e volta.
            b.pending = p;
            b.waiting = true;
            b.amount.moveTo(0.0, rampSamples);
        } else {
            b.waiting = false;
            applyBand(b, p, rampSamples, false);
            b.amount.moveTo(on, rampSamples);
        }
    }
    count_ = kMaxBands;
    while (count_ > 0) {
        const Band& b = bands_[count_ - 1];
        if (b.amount.current != 0.0 || b.amount.moving() || b.waiting || !b.procIdentity) break;
        --count_;
    }
}

double DynamicEq::gainForLevel(const DynamicBand& band, double levelDb) {
    const double over = band.below ? band.thresholdDb - levelDb : levelDb - band.thresholdDb;
    double e;
    if (over <= -kKneeDb / 2.0) {
        e = 0.0;
    } else if (over < kKneeDb / 2.0) {
        const double t = over + kKneeDb / 2.0;
        e = t * t / (2.0 * kKneeDb);
    } else {
        e = over;
    }
    const double amount = std::min(e * (1.0 - 1.0 / kRatio), std::fabs(band.rangeDb));
    return band.rangeDb < 0.0 ? -amount : amount;
}

double DynamicEq::bandGainDb(std::size_t band) const {
    return band < kMaxBands ? bands_[band].effDb : 0.0;
}

void DynamicEq::beginBlock(std::size_t samples) {
    blockLen_ = samples;
    if (samples == 0) return;
    for (std::size_t k = 0; k < samples; ++k) mix_.next();
    const double mix = mix_.current;
    for (std::size_t i = 0; i < count_; ++i) {
        Band& b = bands_[i];
        // Troca de tipo pendente: a banda já saiu, aplica e volta.
        // Espera também o filtro de processamento esvaziar (procIdentity): zerar o
        // estado dele com o "rabo" da última ação ainda tocando daria estalo.
        if (b.waiting && b.amount.current == 0.0 && !b.amount.moving() && b.procIdentity) {
            b.waiting = false;
            applyBand(b, b.pending, 0, true);
            restart(b);
            b.amount.moveTo(b.pending.enabled ? 1.0 : 0.0, rampSamples_);
        }
        for (std::size_t k = 0; k < samples; ++k) b.amount.next();
        const bool moving = b.logFreq.moving() || b.logQ.moving();
        if (moving) {
            for (std::size_t k = 0; k < samples; ++k) {
                b.logFreq.next();
                b.logQ.next();
            }
            b.detect.start(designDetect(b), samples);
        }
        // Ganho no fim do bloco: o alvo veio do detector no bloco anterior.
        const double eff = b.gainDb * b.amount.current * mix;
        bool identity = std::fabs(eff) < 1e-6 && std::fabs(b.effDb) < 1e-6;
        if (identity && !b.procIdentity) {
            // Já em 0 dB, mas o filtro só sai quando o estado tiver esvaziado.
            for (std::size_t ch = 0; ch < channels_ && identity; ++ch) {
                identity = std::fabs(b.procState[ch].z1) + std::fabs(b.procState[ch].z2) < 1e-9;
            }
        }
        if (identity) {
            // 0 dB = filtro identidade: não precisa rodar (estado zerado).
            if (!b.procIdentity) {
                for (auto& s : b.procState) s.reset();
                b.proc.snap(BiquadCoeffs{});
            }
            b.procIdentity = true;
        } else {
            b.proc.start(designProc(b, eff), samples);
            b.procIdentity = false;
        }
        b.effDb = identity ? 0.0 : eff;
    }
}

void DynamicEq::endBlock() {
    const double len = static_cast<double>(blockLen_);
    for (std::size_t i = 0; i < count_; ++i) {
        Band& b = bands_[i];
        b.detect.finish();
        b.proc.finish();
        if (blockLen_ == 0) continue;
        // Detector: pico do bloco com segura.
        b.hold = std::max(b.blockPeak, b.hold * std::exp(-len * b.holdRate));
        b.blockPeak = 0.0;
        const double levelDb = 20.0 * std::log10(b.hold + 1e-12);
        const double target = gainForLevel(b.p, levelDb);
        // Entrando em ação (|alvo| maior): ataque. Soltando: soltura.
        const double ms = std::fabs(target) > std::fabs(b.gainDb) ? b.p.attackMs : b.p.releaseMs;
        const double k = 1.0 - std::exp(-len / (ms * 0.001 * sampleRate_));
        b.gainDb += (target - b.gainDb) * k;
    }
}

void DynamicEq::tick(double* frame) {
    if (mix_.current == 0.0 && !mix_.moving()) return;
    for (std::size_t i = 0; i < count_; ++i) {
        Band& b = bands_[i];
        if (b.amount.current == 0.0 && !b.amount.moving() && b.procIdentity) continue;
        b.detect.next();
        b.proc.next();
        double peak = b.blockPeak;
        for (std::size_t ch = 0; ch < channels_; ++ch) {
            const double x = frame[ch];
            peak = std::max(peak, std::fabs(b.detectState[ch].tick(b.detect.c, x)));
            if (!b.procIdentity) frame[ch] = b.procState[ch].tick(b.proc.c, x);
        }
        b.blockPeak = peak;
    }
}

}  // namespace resonare
