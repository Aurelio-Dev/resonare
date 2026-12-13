#include "resonare/game_mode.hpp"

#include <algorithm>
#include <cmath>
#include <initializer_list>

namespace resonare {

namespace {

constexpr double kButterworthQ = 0.7071067811865476;
// Os ganhos (com log/pow) são recalculados a cada kDecim amostras e andam em
// linha reta entre um cálculo e outro. Os envelopes rodam a cada amostra.
constexpr std::size_t kDecim = 8;

double coef(double ms, double rate) { return 1.0 - std::exp(-1.0 / (ms * 0.001 * rate)); }
double dbToGain(double db) { return std::pow(10.0, db / 20.0); }

}  // namespace

double GameMode::boomGainDb(double levelDb, double boom) {
    boom = std::clamp(boom, 0.0, 1.0);
    if (boom <= 0.0 || levelDb <= kBoomThresholdDb) return 0.0;
    const double ratio = 1.0 + (kBoomMaxRatio - 1.0) * boom;
    return std::max(-(levelDb - kBoomThresholdDb) * (1.0 - 1.0 / ratio), -kBoomMaxCutDb);
}

double GameMode::quietGainDb(double levelDb, double quiet) {
    quiet = std::clamp(quiet, 0.0, 1.0);
    if (quiet <= 0.0 || levelDb >= kQuietThresholdDb) return 0.0;
    double up = std::min(kQuietMaxDb, (kQuietThresholdDb - levelDb) * 0.5);
    if (levelDb < kQuietFloorDb) up *= std::clamp((levelDb - kQuietGateDb) / (kQuietFloorDb - kQuietGateDb), 0.0, 1.0);
    return quiet * up;
}

double GameMode::footstepGainDb(double transientDb, double footsteps) {
    footsteps = std::clamp(footsteps, 0.0, 1.0);
    const double t = std::clamp(transientDb, 0.0, 60.0);
    return footsteps * (kFootstepStaticDb + std::min(kFootstepTransientDb, t * 0.75));
}

void GameMode::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::max<std::size_t>(1, std::min(channels, kMaxChannels));
    auto bq = [&](FilterType t, double hz) {
        return BiquadCoeffs::design({t, std::min(hz, sampleRate_ * 0.45), 0.0, kButterworthQ}, sampleRate_);
    };
    c_[kLowLp1] = c_[kLowLp2] = bq(FilterType::LowPass, kLowCrossoverHz);
    c_[kRestHp1] = c_[kRestHp2] = bq(FilterType::HighPass, kLowCrossoverHz);
    c_[kMidLp1] = c_[kMidLp2] = bq(FilterType::LowPass, kHighCrossoverHz);
    c_[kHighHp1] = c_[kHighHp2] = bq(FilterType::HighPass, kHighCrossoverHz);
    c_[kLowAp] = bq(FilterType::AllPass, kHighCrossoverHz);

    lowAtt_ = coef(5.0, sampleRate_);
    lowRel_ = coef(150.0, sampleRate_);
    restCoef_ = coef(30.0, sampleRate_);
    fastAtt_ = coef(1.0, sampleRate_);
    fastRel_ = coef(40.0, sampleRate_);
    slowAtt_ = coef(50.0, sampleRate_);
    slowRel_ = coef(300.0, sampleRate_);
    const double decimRate = sampleRate_ / static_cast<double>(kDecim);
    gainFast_ = coef(5.0, decimRate);
    gainSlow_ = coef(250.0, decimRate);
    footAtt_ = coef(2.0, decimRate);
    footRel_ = coef(60.0, decimRate);

    mix_.snap(0.0);
    footsteps_.snap(0.6);
    boom_.snap(0.5);
    quiet_.snap(0.5);
    spatial_.snap(0.3);
    reset();
}

void GameMode::reset() {
    for (auto& ch : state_) {
        for (auto& s : ch) s.reset();
    }
    lowEnv_ = restEnv_ = fastEnv_ = slowEnv_ = 0.0;
    boomDb_ = quietDb_ = footDb_ = 0.0;
    for (auto* g : {&gLow_, &gQuiet_, &gFoot_}) g->snap(1.0);
    counter_ = 0;
}

void GameMode::setTarget(const GameModeParams& p, std::size_t rampSamples) {
    if (!active()) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    footsteps_.moveTo(std::clamp(p.footsteps, 0.0, 1.0), rampSamples);
    boom_.moveTo(std::clamp(p.boom, 0.0, 1.0), rampSamples);
    quiet_.moveTo(std::clamp(p.quiet, 0.0, 1.0), rampSamples);
    spatial_.moveTo(std::clamp(p.spatial, 0.0, 1.0), rampSamples);
}

void GameMode::updateGains() {
    const double lowDb = 20.0 * std::log10(lowEnv_ + 1e-9);
    const double restDb = 10.0 * std::log10(restEnv_ + 1e-12);
    // Transiente: rápido sobre lento. Agudo quase em silêncio não conta.
    // 1 dB de folga: som contínuo (os dois envelopes quase iguais) não conta.
    const double transientDb =
        fastEnv_ > 1e-4 ? 20.0 * std::log10((fastEnv_ + 1e-9) / (slowEnv_ + 1e-9)) - 1.0 : 0.0;

    boomDb_ = boomGainDb(lowDb, boom_.current);
    const double quietTarget = quietGainDb(restDb, quiet_.current);
    quietDb_ += (quietTarget - quietDb_) * (quietTarget < quietDb_ ? gainFast_ : gainSlow_);
    const double footTarget = footstepGainDb(transientDb, footsteps_.current);
    footDb_ += (footTarget - footDb_) * (footTarget > footDb_ ? footAtt_ : footRel_);

    gLow_.moveTo(dbToGain(boomDb_), kDecim);
    gQuiet_.moveTo(dbToGain(quietDb_), kDecim);
    gFoot_.moveTo(dbToGain(footDb_), kDecim);
}

void GameMode::tick(double* frame) {
    const double w = mix_.next();
    footsteps_.next();
    boom_.next();
    quiet_.next();
    const double spatial = spatial_.next();
    if (w == 0.0 && !mix_.moving()) return;

    double low[kMaxChannels], mid[kMaxChannels], high[kMaxChannels];
    double lowPeak = 0.0, restSq = 0.0, highPeak = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        auto& st = state_[ch];
        auto run = [&](Filter f, double x) { return st[f].tick(c_[f], x); };
        const double x = frame[ch];
        low[ch] = run(kLowAp, run(kLowLp2, run(kLowLp1, x)));
        const double rest = run(kRestHp2, run(kRestHp1, x));
        mid[ch] = run(kMidLp2, run(kMidLp1, rest));
        high[ch] = run(kHighHp2, run(kHighHp1, rest));
        lowPeak = std::max(lowPeak, std::fabs(low[ch]));
        restSq += rest * rest;
        highPeak = std::max(highPeak, std::fabs(high[ch]));
    }
    restSq /= static_cast<double>(channels_);

    lowEnv_ += (lowPeak - lowEnv_) * (lowPeak > lowEnv_ ? lowAtt_ : lowRel_);
    restEnv_ += (restSq - restEnv_) * restCoef_;
    fastEnv_ += (highPeak - fastEnv_) * (highPeak > fastEnv_ ? fastAtt_ : fastRel_);
    slowEnv_ += (highPeak - slowEnv_) * (highPeak > slowEnv_ ? slowAtt_ : slowRel_);
    if (counter_++ % kDecim == 0) updateGains();

    const double gl = gLow_.next(), gq = gQuiet_.next(), gf = gFoot_.next();
    double y[kMaxChannels];
    for (std::size_t ch = 0; ch < channels_; ++ch) y[ch] = (mid[ch] + high[ch] * gf) * gq;
    if (channels_ == 2) {
        const double m = 0.5 * (y[0] + y[1]);
        const double s = 0.5 * (y[0] - y[1]) * (1.0 + kSpatialMax * spatial);
        y[0] = m + s;
        y[1] = m - s;
    }
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double out = low[ch] * gl + y[ch];
        frame[ch] += (out - frame[ch]) * w;
    }
}

}  // namespace resonare
