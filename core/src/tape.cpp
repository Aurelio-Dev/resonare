#include "resonare/tape.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kEmphasisHz = 3000.0;
constexpr double kEmphasisDb = 6.0;
constexpr double kBias = 0.04;  // quase simétrica: ímpares, um pouco de pares

double dbToGain(double db) { return std::pow(10.0, db / 20.0); }

}  // namespace

double TapeMachine::bumpHz(TapeSpeed s) {
    switch (s) {
        case TapeSpeed::Slow: return 40.0;
        case TapeSpeed::Fast: return 90.0;
        case TapeSpeed::Medium:
        default: return 55.0;
    }
}

double TapeMachine::bumpDb(TapeSpeed s) {
    switch (s) {
        case TapeSpeed::Slow: return 2.0;
        case TapeSpeed::Fast: return 1.2;
        case TapeSpeed::Medium:
        default: return 1.6;
    }
}

double TapeMachine::trebleHz(TapeSpeed s) {
    switch (s) {
        case TapeSpeed::Slow: return 11000.0;
        case TapeSpeed::Fast: return 20000.0;
        case TapeSpeed::Medium:
        default: return 16000.0;
    }
}

double TapeMachine::driveGain(const TapeParams& p) { return dbToGain(std::clamp(p.drive, 0.0, 1.0) * kMaxDriveDb); }

void TapeMachine::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    aa_.design(sampleRate_, 2);
    curve_.set(kBias);
    enable_.snap(0.0);
    const TapeParams d;
    const double g = driveGain(d);
    gain_.snap(g);
    out_.snap(1.0 / g);
    wet_.snap(d.mix);
    wow_.snap(0.0);
    hiss_.snap(0.0);
    designed_ = false;
    designFilters(d, 0);
    incWow_ = 2.0 * kPi * 0.55 / sampleRate_;
    incFlutter_ = 2.0 * kPi * 6.5 / sampleRate_;
    envCoefUp_ = 1.0 - std::exp(-1.0 / (0.005 * sampleRate_));
    envCoefDown_ = 1.0 - std::exp(-1.0 / (0.3 * sampleRate_));
    hissLp_ = 1.0 - std::exp(-2.0 * kPi * 9000.0 / sampleRate_);
    hissHp_ = std::exp(-2.0 * kPi * 300.0 / sampleRate_);
    reset();
}

void TapeMachine::reset() {
    for (auto& s : state_) {
        s.up.reset();
        s.down.reset();
        for (auto& b : s.f) b.reset();
        s.lastU = 0.0;
        s.env = 0.0;
        s.pink = s.hp = s.hpX = 0.0;
        s.delay.fill(0.0f);
        s.pos = 0;
    }
    peak_ = 0.0;
}

void TapeMachine::designFilters(const TapeParams& p, std::size_t n) {
    const double nyq = 0.45 * sampleRate_;
    const double bf = bumpHz(p.speed);
    const double bd = bumpDb(p.speed) * std::clamp(p.bump, 0.0, 2.0);
    const double tf = std::min(nyq, trebleHz(p.speed) * std::pow(2.0, std::clamp(p.treble, -1.0, 1.0)));
    const std::array<BiquadParams, 5> want = {{
        {FilterType::HighShelf, kEmphasisHz, kEmphasisDb, 0.7071},
        {FilterType::HighShelf, kEmphasisHz, -kEmphasisDb, 0.7071},
        {FilterType::Peaking, bf, bd, 1.2},
        {FilterType::Peaking, bf * 2.2, -0.35 * bd, 1.4},
        {FilterType::LowPass, tf, 0.0, 0.6},
    }};
    const std::size_t m = designed_ ? n : 0;
    for (std::size_t i = 0; i < want.size(); ++i) f_[i].start(BiquadCoeffs::design(want[i], sampleRate_), m);
    fLeft_ = m;
    designed_ = true;
    last_ = p;
}

void TapeMachine::setTarget(const TapeParams& p, std::size_t rampSamples) {
    std::size_t n = rampSamples;
    if (!active()) {
        reset();
        n = 0;
    }
    enable_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    const double g = driveGain(p);
    gain_.moveTo(g, n);
    out_.moveTo(p.autoGain ? 1.0 / g : 1.0 / std::sqrt(g), n);
    wet_.moveTo(std::clamp(p.mix, 0.0, 1.0), n);
    wow_.moveTo(std::clamp(p.wow, 0.0, 1.0), n);
    // Chiado: de -84 dBFS (quase nada) a -48 dBFS no máximo; 0 = desligado.
    const double h = std::clamp(p.hiss, 0.0, 1.0);
    hiss_.moveTo(h > 0.0 ? dbToGain(-84.0 + 36.0 * h) : 0.0, n);
    if (p.speed != last_.speed || p.bump != last_.bump || p.treble != last_.treble || n == 0) designFilters(p, n);
}

void TapeMachine::tick(double* frame) {
    const double en = enable_.next();
    const double g = gain_.next();
    const double o = out_.next();
    const double mix = wet_.next();
    const double wow = wow_.next();
    const double hiss = hiss_.next();
    if (fLeft_ > 0) {
        for (auto& f : f_) f.next();
        if (--fLeft_ == 0) {
            for (auto& f : f_) f.finish();
        }
    }
    if (en == 0.0 && !enable_.moving()) return;

    // Oscilação: wow lento (0,55 Hz, até 1,2 ms) + flutter (6,5 Hz, até 0,12 ms).
    double delay = 0.0;
    if (wow > 0.0) {
        phaseWow_ += incWow_;
        phaseFlutter_ += incFlutter_;
        if (phaseWow_ > 2.0 * kPi) phaseWow_ -= 2.0 * kPi;
        if (phaseFlutter_ > 2.0 * kPi) phaseFlutter_ -= 2.0 * kPi;
        delay = wow * sampleRate_ *
                (0.0012 * 0.5 * (1.0 - std::cos(phaseWow_)) + 0.00012 * 0.5 * (1.0 - std::cos(phaseFlutter_)));
        delay = std::min(delay, static_cast<double>(kDelaySize - 2));
    }

    for (std::size_t ch = 0; ch < channels_; ++ch) {
        ChannelState& s = state_[ch];
        const double x = frame[ch];
        peak_ = std::max(peak_, std::fabs(x));
        double v = s.f[0].tick(f_[0].c, x);
        // Saturação em 2x.
        double sat = 0.0;
        for (int k = 0; k < 2; ++k) {
            const double u = s.up.tick(aa_, k == 0 ? 2.0 * v : 0.0);
            const double shaped = sat::adaa(curve_, g * u, s.lastU) * o;
            sat = s.down.tick(aa_, shaped);
        }
        v = s.f[1].tick(f_[1].c, sat);
        v = s.f[2].tick(f_[2].c, v);
        v = s.f[3].tick(f_[3].c, v);
        v = s.f[4].tick(f_[4].c, v);
        double y = x + (v - x) * mix;

        // Chiado: só com música (envelope da entrada), ruído diferente por canal.
        const double ax = std::fabs(x);
        s.env += (ax - s.env) * (ax > s.env ? envCoefUp_ : envCoefDown_);
        if (hiss > 0.0) {
            rng_ = rng_ * 1664525u + 1013904223u;
            const double white = (static_cast<double>(rng_ >> 8) / 8388608.0) - 1.0;
            s.pink += (white - s.pink) * hissLp_;
            const double hp = s.pink - s.hpX + hissHp_ * s.hp;
            s.hpX = s.pink;
            s.hp = hp;
            y += hp * 3.0 * hiss * std::min(1.0, s.env * 30.0);
        }

        // Oscilação (atraso fracionário; em 0 lê a amostra atual).
        s.delay[s.pos] = static_cast<float>(y);
        if (delay > 0.0) {
            const double rp = static_cast<double>(s.pos) - delay + static_cast<double>(kDelaySize);
            const std::size_t i0 = static_cast<std::size_t>(rp) & (kDelaySize - 1);
            const double fr = rp - std::floor(rp);
            const double a = s.delay[i0];
            const double b = s.delay[(i0 + 1) & (kDelaySize - 1)];
            y = a + (b - a) * fr;
        }
        s.pos = (s.pos + 1) & (kDelaySize - 1);

        frame[ch] = x + (y - x) * en;
    }
}

TapeMachine::Meter TapeMachine::meter(const TapeParams& p, double amplitude) {
    Meter m;
    if (!(amplitude > 1e-4)) return m;
    const double g = driveGain(p);
    const double o = p.autoGain ? 1.0 / g : 1.0 / std::sqrt(g);
    sat::BiasedTanh c;
    c.set(kBias);
    constexpr int kN = 64;
    std::array<double, 7> re{}, im{};
    for (int n = 0; n < kN; ++n) {
        const double ph = 2.0 * kPi * n / kN;
        const double x = amplitude * std::sin(ph);
        const double y = c.f(g * x) * o;
        for (std::size_t k = 1; k < re.size(); ++k) {
            re[k] += y * std::cos(ph * static_cast<double>(k));
            im[k] += y * std::sin(ph * static_cast<double>(k));
        }
    }
    const double fund = std::hypot(re[1], im[1]) * 2.0 / kN;
    if (!(fund > 1e-12)) return m;
    double hsum = 0.0;
    for (std::size_t k = 2; k <= 5; ++k) {
        const double a = std::hypot(re[k], im[k]) * 2.0 / kN;
        hsum += a * a;
    }
    const double linear = p.autoGain ? amplitude : amplitude * g * o;
    m.compressionDb = std::min(0.0, 20.0 * std::log10(fund / linear));
    m.harmonicsDb = std::max(-120.0, 10.0 * std::log10(std::max(hsum, 1e-12)) - 20.0 * std::log10(fund));
    return m;
}

}  // namespace resonare
