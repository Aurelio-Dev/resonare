#include "resonare/spatial_eq.hpp"

#include <algorithm>
#include <cmath>
#include <new>
#include <vector>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;

double clampDepth(double d) { return std::isfinite(d) ? std::clamp(d, -1.0, 1.0) : 0.0; }
double clampGain(double g) { return std::isfinite(g) ? std::clamp(g, -12.0, 12.0) : 0.0; }

}  // namespace

SpatialEq::SpatialEq() = default;

BiquadCoeffs SpatialEq::bandPass(double frequencyHz, double q, double sampleRate) {
    const double f = std::clamp(frequencyHz, 10.0, sampleRate * 0.45);
    const double w0 = 2.0 * kPi * f / sampleRate;
    const double alpha = std::sin(w0) / (2.0 * std::max(q, 0.05));
    const double a0 = 1.0 + alpha;
    BiquadCoeffs c;
    c.b0 = alpha / a0;
    c.b1 = 0.0;
    c.b2 = -alpha / a0;
    c.a1 = -2.0 * std::cos(w0) / a0;
    c.a2 = (1.0 - alpha) / a0;
    return c;
}

SurroundDesign SpatialEq::roomDesign(SpatialRoom room) {
    SurroundDesign d;
    d.source = SurroundSource::HeadModel;
    switch (room) {
        case SpatialRoom::Small:
            d.angleDeg = 30.0;
            d.distanceM = 1.2;
            d.roomSize = 0.15;
            d.reverb = 0.45;
            break;
        case SpatialRoom::Large:
            d.angleDeg = 35.0;
            d.distanceM = 4.5;
            d.roomSize = 0.85;
            d.reverb = 0.75;
            break;
        case SpatialRoom::Medium:
        default:
            d.angleDeg = 30.0;
            d.distanceM = 2.5;
            d.roomSize = 0.45;
            d.reverb = 0.6;
            break;
    }
    return d;
}

void SpatialEq::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    stereo_ = channels == 2;
    mix_.snap(0.0);
    for (auto& b : bands_) {
        b.logFreq.snap(std::log2(1000.0));
        b.logQ.snap(0.0);
        b.gainDb.snap(0.0);
        b.depth.snap(0.0);
        design(b, 0);
    }
    // Atrasos dos difusores (ms), primos entre si e diferentes em cada lado.
    const double delaysMs[2][kDiffusers] = {{4.1, 6.7, 9.3}, {4.7, 5.9, 10.1}};
    for (std::size_t side = 0; side < 2; ++side) {
        for (std::size_t k = 0; k < kDiffusers; ++k) {
            const auto n = static_cast<std::size_t>(std::max(1.0, delaysMs[side][k] * sampleRate_ / 1000.0));
            diffusers_[side][k].buf.assign(n, 0.0);
            diffusers_[side][k].pos = 0;
        }
    }
    room_.prepare(sampleRate_, 2);
    ConvolverParams rp;
    rp.enabled = true;
    rp.mix = 1.0;
    room_.setTarget(rp, 0);
    reset();
}

ImpulseStatus SpatialEq::setRoom(SpatialRoom room) {
    if (!stereo_) return ImpulseStatus::Ok;
    std::vector<float> ir;
    std::size_t frames = 0;
    double makeup = 1.0;
    try {
        const ImpulseStatus st = surround::buildImpulse(roomDesign(room), nullptr, sampleRate_, ir, frames, &makeup);
        if (st != ImpulseStatus::Ok) return st;
    } catch (const std::bad_alloc&) {
        return ImpulseStatus::NoMemory;
    }
    return room_.setImpulse(ir.data(), frames, 4, sampleRate_, makeup);
}

void SpatialEq::reset() {
    for (auto& b : bands_) {
        for (auto& s : b.peakState) s.reset();
        for (auto& s : b.regionState) s.reset();
    }
    for (auto& side : diffusers_) {
        for (auto& d : side) d.reset();
    }
    roomHold_ = 0;
    roomStale_ = true;
}

void SpatialEq::design(Band& b, std::size_t samples) {
    const double f = std::min(std::exp2(b.logFreq.current), sampleRate_ * 0.45);
    const double q = std::exp2(b.logQ.current);
    const BiquadCoeffs peak = BiquadCoeffs::design({FilterType::Peaking, f, b.gainDb.current, q}, sampleRate_);
    const BiquadCoeffs region = bandPass(f, q, sampleRate_);
    if (samples == 0) {
        b.peak.snap(peak);
        b.region.snap(region);
    } else {
        b.peak.start(peak, samples);
        b.region.start(region, samples);
    }
}

void SpatialEq::setTarget(const SpatialEqParams& p, std::size_t rampSamples) {
    const bool wasActive = active();
    if (!wasActive) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    const std::size_t count = std::min(p.bandCount, kMaxBands);
    for (std::size_t k = 0; k < kMaxBands; ++k) {
        Band& b = bands_[k];
        const bool on = k < count && p.bands[k].enabled;
        const SpatialBand& want = p.bands[k];
        const double nyquistSafe = std::min(20000.0, sampleRate_ * 0.45);
        const double lf = std::log2(std::clamp(std::isfinite(want.frequencyHz) ? want.frequencyHz : 1000.0, 20.0,
                                               nyquistSafe));
        const double lq = std::log2(std::clamp(std::isfinite(want.q) ? want.q : 1.0, 0.3, 6.0));
        const double g = on ? clampGain(want.gainDb) : 0.0;
        const double d = on && stereo_ ? clampDepth(want.depth) : 0.0;
        const bool idle = b.idle() || !wasActive;
        if (idle) {
            for (auto& s : b.peakState) s.reset();
            for (auto& s : b.regionState) s.reset();
        }
        if (!on && idle) continue;  // banda parada e continua parada
        if (rampSamples == 0 || idle) {
            // Parada: a região pode pular direto para o lugar novo (ganho e
            // profundidade sobem a partir de zero).
            if (on) {
                b.logFreq.snap(lf);
                b.logQ.snap(lq);
            }
            if (rampSamples == 0) {
                b.gainDb.snap(g);
                b.depth.snap(d);
            } else {
                b.gainDb.moveTo(g, rampSamples);
                b.depth.moveTo(d, rampSamples);
            }
            design(b, 0);
        } else {
            if (on) {
                b.logFreq.moveTo(lf, rampSamples);
                b.logQ.moveTo(lq, rampSamples);
            }
            b.gainDb.moveTo(g, rampSamples);
            b.depth.moveTo(d, rampSamples);
        }
        b.peakIdentity = b.gainDb.current == 0.0 && !b.gainDb.moving();
    }
}

void SpatialEq::beginBlock(std::size_t samples) {
    if (stereo_) room_.beginBlock();
    if (samples == 0) return;
    for (auto& b : bands_) {
        if (!b.logFreq.moving() && !b.logQ.moving() && !b.gainDb.moving()) continue;
        for (std::size_t i = 0; i < samples; ++i) {
            b.logFreq.next();
            b.logQ.next();
            b.gainDb.next();
        }
        b.peakIdentity = false;
        design(b, samples);
    }
}

void SpatialEq::endBlock() {
    for (auto& b : bands_) {
        b.peak.finish();
        b.region.finish();
        // Sino com 0 dB é exatamente a identidade: pode pular sem emenda.
        if (b.gainDb.current == 0.0 && !b.gainDb.moving()) b.peakIdentity = true;
    }
}

void SpatialEq::tick(double* frame) {
    const double w = mix_.next();
    for (auto& b : bands_) {
        b.depth.next();
        b.peak.next();
        b.region.next();
    }
    if (w == 0.0 && !mix_.moving()) return;

    double y[kMaxChannels];
    for (std::size_t ch = 0; ch < channels_; ++ch) y[ch] = frame[ch];

    // Ganho: sinos em série.
    for (auto& b : bands_) {
        if (b.peakIdentity) continue;
        for (std::size_t ch = 0; ch < channels_; ++ch) y[ch] = b.peakState[ch].tick(b.peak.c, y[ch]);
    }

    if (stereo_) {
        // Profundidade: todas as regiões medidas no mesmo sinal (em paralelo).
        const double l = y[0], r = y[1];
        double dl = l, dr = r;
        double send[2] = {0.0, 0.0};
        bool far = false;
        for (auto& b : bands_) {
            const double d = b.depth.current;
            if (d == 0.0 && !b.depth.moving()) continue;
            const double bl = b.regionState[0].tick(b.region.c, l);
            const double br = b.regionState[1].tick(b.region.c, r);
            if (d > 0.0) {
                dl -= kFarCut * d * bl;
                dr -= kFarCut * d * br;
                send[0] += d * bl;
                send[1] += d * br;
                far = true;
            } else if (d < 0.0) {
                const double s = 0.5 * (bl - br) * kNearCut * -d;
                dl -= s;
                dr += s;
            }
        }
        // Sala: roda enquanto houver envio e até a cauda acabar.
        if (room_.ready()) {
            if (far) roomHold_ = room_.impulseLength() + 64;
            if (roomHold_ > 0) {
                if (roomStale_) {
                    room_.reset();
                    for (auto& side : diffusers_) {
                        for (auto& d : side) d.reset();
                    }
                    roomStale_ = false;
                }
                for (std::size_t side = 0; side < 2; ++side) {
                    for (auto& d : diffusers_[side]) send[side] = d.tick(send[side]);
                }
                room_.tick(send);
                dl += send[0];
                dr += send[1];
                --roomHold_;
            } else {
                roomStale_ = true;
            }
        }
        y[0] = dl;
        y[1] = dr;
    }

    for (std::size_t ch = 0; ch < channels_; ++ch) frame[ch] += (y[ch] - frame[ch]) * w;
}

}  // namespace resonare
