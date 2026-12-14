#include "resonare/eq_saturation.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;

double dbToGain(double db) { return std::pow(10.0, db / 20.0); }

// Passa-faixa do "cookbook" com ganho 0 dB no centro (BPF "constant 0 dB peak").
BiquadCoeffs bandPass(double f, double q, double rate) {
    const double w0 = 2.0 * kPi * f / rate;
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

// Quantidade efetiva (quantidade x dose), de 0 a 1,5.
double effectiveAmount(const EqSaturationParams& p, const EqSaturationBand& b) {
    return std::clamp(std::clamp(b.amount, 0.0, 1.0) * std::clamp(p.dose, 0.0, 1.5), 0.0, 1.5);
}

// Nível de referência do volume compensado: uma faixa com pico de -20 dBFS
// sai com o mesmo volume (o que passa disso arredonda; o que fica abaixo sobe
// no máximo ~2 dB com a quantidade no máximo).
constexpr double kRefLevel = 0.1;

}  // namespace

double EqSaturation::outputGain(double g, double bias, bool autoGain) {
    sat::BiasedTanh c;
    c.set(bias);
    const double span = c.f(g * kRefLevel) - c.f(-g * kRefLevel);
    const double m = span > 1e-12 ? 2.0 * kRefLevel / span : 1.0 / g;
    // Sem compensação, a faixa saturada fica mais alta (até ~+5 dB no máximo).
    return autoGain ? m : m * std::pow(g, 0.25);
}

EqSaturation::Region EqSaturation::regionOf(FilterType t) {
    switch (t) {
        case FilterType::LowShelf:
        case FilterType::LowPass: return Region::Low;
        case FilterType::HighShelf:
        case FilterType::HighPass: return Region::High;
        default: return Region::Band;
    }
}

double EqSaturation::biasFor(SaturationKind kind, double character) {
    const double c = std::clamp(character, -1.0, 1.0);
    return kind == SaturationKind::Tube ? std::clamp(0.35 + 0.25 * c, 0.0, 0.7) : std::clamp(0.05 + 0.08 * c, 0.0, 0.2);
}

double EqSaturation::driveGain(const EqSaturationParams& p, const EqSaturationBand& b) {
    double db = effectiveAmount(p, b) * kMaxDriveDb;
    // Fita satura um pouco menos para a mesma quantidade (mais "cola" que distorção).
    if (b.kind == SaturationKind::Tape) db *= 0.85;
    if (p.beforeGain && (b.type == FilterType::Peaking || b.type == FilterType::LowShelf ||
                         b.type == FilterType::HighShelf)) {
        db -= std::clamp(b.gainDb, -24.0, 24.0);
    }
    return dbToGain(std::clamp(db, -24.0, 36.0));
}

BiquadCoeffs EqSaturation::regionCoeffs(const EqSaturationBand& b) const {
    const double rate = sampleRate_ * factor_;
    const double f = std::clamp(b.frequencyHz, 10.0, 0.45 * sampleRate_);
    switch (regionOf(b.type)) {
        case Region::Low: return BiquadCoeffs::design({FilterType::LowPass, f, 0.0, 0.7071}, rate);
        case Region::High: return BiquadCoeffs::design({FilterType::HighPass, f, 0.0, 0.7071}, rate);
        case Region::Band:
        default: return bandPass(f, std::clamp(b.q, 0.1, 20.0), rate);
    }
}

void EqSaturation::design(int factor) {
    factor_ = factor == 4 ? 4 : 2;
    aa_.design(sampleRate_, factor_);
    dcCoef_ = std::exp(-2.0 * kPi * 10.0 / (sampleRate_ * factor_));
}

void EqSaturation::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    design(2);
    enable_.snap(0.0);
    mix_.snap(1.0);
    for (auto& b : bands_) {
        b = Band{};
        b.drive.snap(1.0);
        b.weight.snap(0.0);
        b.out.snap(1.0);
        b.bias.snap(0.0);
        b.curve.set(0.0);
    }
    bandCount_ = 0;
    reset();
}

void EqSaturation::reset() {
    for (auto& s : state_) s = ChannelState{};
    level_.fill(0.0);
}

void EqSaturation::setTarget(const EqSaturationParams& p, std::size_t rampSamples) {
    std::size_t n = rampSamples;
    if (!active()) {
        reset();
        n = 0;
    }
    const int factor = p.oversampling == 4 ? 4 : 2;
    if (factor != factor_) {
        // Troca de qualidade: refaz os filtros (o estado velho não serve mais).
        design(factor);
        reset();
        for (std::size_t i = 0; i < bandCount_; ++i) bands_[i].coeffs.snap(regionCoeffs(bands_[i].params));
    }
    enable_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    mix_.moveTo(std::clamp(p.mix, 0.0, 1.0), n);
    const std::size_t count = std::min(p.bandCount, kMaxBands);
    for (std::size_t i = 0; i < kMaxBands; ++i) {
        Band& b = bands_[i];
        if (i >= count) {
            // Banda que saiu: some com a rampa (o estado fica até ser reusada).
            b.weight.moveTo(0.0, n);
            continue;
        }
        const EqSaturationBand& want = p.bands[i];
        const Region region = regionOf(want.type);
        const bool fresh = !b.used || region != b.region || b.weight.current == 0.0;
        if (fresh) {
            for (auto& s : state_) {
                s.filter[i].reset();
                s.lastU[i] = 0.0;
            }
        }
        b.region = region;
        b.params = want;
        b.used = true;
        const BiquadCoeffs c = regionCoeffs(want);
        const std::size_t nc = fresh ? 0 : n;
        b.coeffs.start(c, nc);
        b.coeffLeft = nc;
        const double e = effectiveAmount(p, want);
        const std::size_t nb = fresh ? 0 : n;
        const double g = driveGain(p, want);
        b.drive.moveTo(g, nb);
        // Peso da banda: liga até 20% de quantidade (abaixo disso some devagar).
        b.weight.moveTo(std::min(1.0, e * 5.0), n);
        const double bias = biasFor(want.kind, p.character);
        b.out.moveTo(outputGain(g, bias, p.autoGain), nb);
        b.bias.moveTo(bias, nb);
    }
    bandCount_ = std::max(bandCount_, count);
}

std::array<double, EqSaturation::kMaxBands> EqSaturation::takeLevels() {
    auto out = level_;
    level_.fill(0.0);
    return out;
}

void EqSaturation::tick(double* frame) {
    const double en = enable_.next();
    const double mix = mix_.next();
    // Rampas das bandas (por amostra da taxa original).
    std::array<double, kMaxBands> g{}, w{}, o{};
    std::size_t live = 0;
    std::array<std::size_t, kMaxBands> idx{};
    for (std::size_t i = 0; i < bandCount_; ++i) {
        Band& b = bands_[i];
        g[i] = b.drive.next();
        w[i] = b.weight.next();
        o[i] = b.out.next();
        const double bias = b.bias.next();
        if (b.bias.moving() || bias != b.curve.b) b.curve.set(bias);
        if (b.coeffLeft > 0) {
            b.coeffs.next();
            if (--b.coeffLeft == 0) b.coeffs.finish();
        }
        if (w[i] > 0.0 || b.weight.moving()) idx[live++] = i;
    }
    if (en == 0.0 && !enable_.moving()) return;
    if (live == 0) return;

    const int F = factor_;
    const double up = static_cast<double>(F);
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        ChannelState& s = state_[ch];
        const double x = frame[ch];
        double y = 0.0;
        for (int k = 0; k < F; ++k) {
            const double v = s.up.tick(aa_, k == 0 ? up * x : 0.0);
            double acc = 0.0;
            for (std::size_t j = 0; j < live; ++j) {
                const std::size_t i = idx[j];
                Band& b = bands_[i];
                const double band = s.filter[i].tick(b.coeffs.c, v);
                const double shaped = sat::adaa(b.curve, g[i] * band, s.lastU[i]) * o[i];
                const double diff = (shaped - band) * w[i];
                acc += diff;
                level_[i] = std::max(level_[i], std::fabs(diff) * mix * en);
            }
            // Tira o DC que o viés cria (passa-alta de 1 polo em 10 Hz).
            const double dc = acc - s.dcX + dcCoef_ * s.dcY;
            s.dcX = acc;
            s.dcY = dc;
            y = s.down.tick(aa_, v + dc * mix);
        }
        frame[ch] = x + (y - x) * en;
    }
}

}  // namespace resonare
