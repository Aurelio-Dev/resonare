#include "resonare/leveler.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {
constexpr double kPi = 3.14159265358979323846;
}  // namespace

// ---------------------------------------------------------------------------
// Medidor BS.1770

// Coeficientes da ponderação K em qualquer taxa, com as fórmulas que reproduzem
// exatamente os da norma em 48 kHz (prateleira e passa-alta "RLB").
void LoudnessMeter::kWeighting(double sampleRate, BiquadCoeffs& shelf, BiquadCoeffs& highPass) {
    {
        const double f0 = 1681.974450955533, gainDb = 3.999843853973347, q = 0.7071752369554196;
        const double k = std::tan(kPi * f0 / sampleRate);
        const double vh = std::pow(10.0, gainDb / 20.0);
        const double vb = std::pow(vh, 0.4996667741545416);
        const double a0 = 1.0 + k / q + k * k;
        shelf.b0 = (vh + vb * k / q + k * k) / a0;
        shelf.b1 = 2.0 * (k * k - vh) / a0;
        shelf.b2 = (vh - vb * k / q + k * k) / a0;
        shelf.a1 = 2.0 * (k * k - 1.0) / a0;
        shelf.a2 = (1.0 - k / q + k * k) / a0;
    }
    {
        const double f0 = 38.13547087602444, q = 0.5003270373238773;
        const double k = std::tan(kPi * f0 / sampleRate);
        const double a0 = 1.0 + k / q + k * k;
        highPass.b0 = 1.0;
        highPass.b1 = -2.0;
        highPass.b2 = 1.0;
        highPass.a1 = 2.0 * (k * k - 1.0) / a0;
        highPass.a2 = (1.0 - k / q + k * k) / a0;
    }
}

void LoudnessMeter::prepare(double sampleRate, std::size_t channels) {
    channels_ = std::max<std::size_t>(1, std::min(channels, kMaxChannels));
    kWeighting(sampleRate, shelf_, hp_);
    blockLen_ = std::max<std::size_t>(1, static_cast<std::size_t>(std::lround(sampleRate * 0.1)));
    reset();
}

void LoudnessMeter::reset() {
    for (auto& s : shelfState_) s.reset();
    for (auto& s : hpState_) s.reset();
    blockPos_ = 0;
    blockSum_ = 0.0;
    blocks_.fill(0.0);
    head_ = filled_ = 0;
    momentary_ = shortTerm_ = kSilenceLufs;
}

bool LoudnessMeter::tick(const double* frame) {
    double sum = 0.0;
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        const double w = hpState_[ch].tick(hp_, shelfState_[ch].tick(shelf_, frame[ch]));
        sum += w * w;
    }
    blockSum_ += sum;
    if (++blockPos_ < blockLen_) return false;

    blocks_[head_] = blockSum_ / static_cast<double>(blockLen_);
    head_ = (head_ + 1) % kShortBlocks;
    filled_ = std::min(filled_ + 1, kShortBlocks);
    blockPos_ = 0;
    blockSum_ = 0.0;

    auto lufs = [](double ms) {
        return ms > 0.0 ? std::max(kSilenceLufs, -0.691 + 10.0 * std::log10(ms)) : kSilenceLufs;
    };
    double m = 0.0, s = 0.0;
    for (std::size_t i = 0; i < filled_; ++i) {
        const double v = blocks_[(head_ + kShortBlocks - 1 - i) % kShortBlocks];
        if (i < kMomentaryBlocks) m += v;
        s += v;
    }
    momentary_ = lufs(m / static_cast<double>(std::min(filled_, kMomentaryBlocks)));
    // Começando: a curta usa o que já tem (pelo menos 400 ms, como a momentânea).
    shortTerm_ = lufs(s / static_cast<double>(filled_));
    return true;
}

// ---------------------------------------------------------------------------
// Nivelador

void Leveler::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min(channels, kMaxChannels);
    meter_.prepare(sampleRate_, channels_);
    mix_.snap(0.0);
    setTarget(LevelerParams{}, 0);
    reset();
}

void Leveler::reset() {
    meter_.reset();
    loudness_ = LoudnessMeter::kSilenceLufs;
    gainDb_ = 0.0;
    gainLin_ = 1.0;
}

void Leveler::setTarget(const LevelerParams& p, std::size_t rampSamples) {
    // Saindo do zero: começa do ganho 0 dB e de uma medição nova.
    if (!active()) reset();
    mix_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    targetDb_ = std::clamp(p.targetDb, -30.0, -6.0);
    maxGainDb_ = std::clamp(p.maxGainDb, 0.0, 18.0);
    window_ = p.window == LevelerWindow::Momentary ? LevelerWindow::Momentary : LevelerWindow::ShortTerm;
    const double speed = std::clamp(p.speedDbPerS, 0.5, 20.0);
    upStep_ = speed / sampleRate_;
    downStep_ = 4.0 * speed / sampleRate_;
}

void Leveler::tick(double* frame) {
    const double mix = mix_.next();
    if (mix == 0.0 && !mix_.moving()) return;

    // Medição antes do ganho. A medida muda a cada bloco de 100 ms.
    if (meter_.tick(frame) && meter_.ready()) {
        const double m = meter_.momentaryLufs(), s = meter_.shortTermLufs();
        loudness_ = window_ == LevelerWindow::Momentary ? m : std::max(s, m - kJumpLu);
    }

    const bool audible = meter_.ready() && loudness_ > LoudnessMeter::kSilenceLufs &&
                         loudness_ > targetDb_ - kGateBelowTargetDb;
    if (audible) {
        const double want = std::clamp(targetDb_ - loudness_, -kMaxCutDb, maxGainDb_);
        const double delta = want - gainDb_;
        if (delta != 0.0) {
            // Susto (a saída passaria o alvo em mais de kScareLu): desce 3x mais rápido.
            const double down = loudness_ + gainDb_ > targetDb_ + kScareLu ? 3.0 * downStep_ : downStep_;
            gainDb_ += std::clamp(delta, -down, upStep_);
            gainLin_ = std::pow(10.0, gainDb_ / 20.0);
        }
    } else if (gainDb_ > maxGainDb_) {
        // Ganho máximo reduzido durante uma pausa: obedece mesmo assim.
        gainDb_ = std::max(maxGainDb_, gainDb_ - downStep_);
        gainLin_ = std::pow(10.0, gainDb_ / 20.0);
    }

    const double g = 1.0 + (gainLin_ - 1.0) * mix;
    for (std::size_t ch = 0; ch < channels_; ++ch) frame[ch] *= g;
}

}  // namespace resonare
