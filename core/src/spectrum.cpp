#include "resonare/spectrum.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;

std::size_t nextPow2(std::size_t n) {
    std::size_t p = 1;
    while (p < n) p <<= 1;
    return p;
}

float toDb(double power) {
    if (!(power > 1e-12)) return SpectrumAnalyzer::kFloorDb;
    return std::max(SpectrumAnalyzer::kFloorDb, static_cast<float>(10.0 * std::log10(power)));
}

}  // namespace

// ------------------------------------------------------------------ tap

SpectrumTap::SpectrumTap(std::size_t capacityFrames)
    : cap_(nextPow2(std::max<std::size_t>(capacityFrames, 64))),
      mask_(cap_ - 1),
      left_(new std::atomic<float>[cap_]),
      right_(new std::atomic<float>[cap_]) {
    for (std::size_t i = 0; i < cap_; ++i) {
        left_[i].store(0.0f, std::memory_order_relaxed);
        right_[i].store(0.0f, std::memory_order_relaxed);
    }
}

void SpectrumTap::push(const float* in, std::size_t frames, std::size_t channels) noexcept {
    if (!active_.load(std::memory_order_relaxed) || !in || channels == 0) return;
    const std::uint64_t w = written_.load(std::memory_order_relaxed);
    const std::size_t second = channels > 1 ? 1 : 0;
    for (std::size_t i = 0; i < frames; ++i) {
        const std::size_t idx = static_cast<std::size_t>(w + i) & mask_;
        left_[idx].store(in[i * channels], std::memory_order_relaxed);
        right_[idx].store(in[i * channels + second], std::memory_order_relaxed);
    }
    written_.store(w + frames, std::memory_order_release);
}

std::uint64_t SpectrumTap::copyLatest(float* left, float* right, std::size_t frames) const {
    if (frames == 0 || frames > cap_) return 0;
    const std::uint64_t w = written_.load(std::memory_order_acquire);
    if (w < frames) return 0;
    const std::uint64_t start = w - frames;
    for (std::size_t i = 0; i < frames; ++i) {
        const std::size_t idx = static_cast<std::size_t>(start + i) & mask_;
        left[i] = left_[idx].load(std::memory_order_relaxed);
        right[i] = right_[idx].load(std::memory_order_relaxed);
    }
    // Se o áudio deu a volta no anel durante a cópia, parte dela é nova
    // demais: descarta (o próximo quadro tenta de novo).
    std::atomic_thread_fence(std::memory_order_acquire);
    const std::uint64_t after = written_.load(std::memory_order_relaxed);
    if (after - start > cap_) return 0;
    return w;
}

// ------------------------------------------------------------- analisador

SpectrumAnalyzer::SpectrumAnalyzer(double sampleRate, std::size_t points, double minHz, double maxHz)
    : rate_(sampleRate > 0 ? sampleRate : 48000.0),
      n_(rate_ > 50000.0 ? 16384 : 8192),
      points_(std::max<std::size_t>(points, 2)),
      fft_(n_),
      window_(n_),
      left_(n_),
      right_(n_),
      frame_(n_),
      re_(n_ / 2 + 1),
      im_(n_ / 2 + 1),
      power_(n_ / 2 + 1),
      centers_(points_),
      bands_(points_),
      levelFrames_(std::min<std::size_t>(n_, static_cast<std::size_t>(rate_ * 0.05))) {
    for (std::size_t i = 0; i < n_; ++i) {
        window_[i] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * static_cast<double>(i) / static_cast<double>(n_)));
    }
    const double nyquist = rate_ / 2.0;
    maxHz = std::min(maxHz, nyquist * 0.999);
    minHz = std::clamp(minHz, 1.0, maxHz / 2.0);
    const double octaves = std::log2(maxHz / minHz);
    const double perOctave = static_cast<double>(points_ - 1) / octaves;
    const double half = std::pow(2.0, 0.5 / perOctave);
    const double df = rate_ / static_cast<double>(n_);
    const std::size_t lastBin = n_ / 2;
    for (std::size_t i = 0; i < points_; ++i) {
        const double fc = minHz * std::pow(2.0, static_cast<double>(i) / perOctave);
        centers_[i] = fc;
        const double lo = fc / half, hi = std::min(fc * half, nyquist);
        const double width = (hi - lo) / df;
        Band& b = bands_[i];
        // Faixa mais estreita que a resolução da FFT (graves): interpola a
        // potência no centro e conta 1,5 bin (a largura da Hann), para um tom
        // (grave de música é quase sempre tom) ler o nível certo.
        b.widthBins = static_cast<float>(std::max(width, 1.5));
        if (width < 1.5) {
            const double k = std::min(fc / df, static_cast<double>(lastBin - 1));
            b.interpolate = true;
            b.first = static_cast<std::size_t>(k);
            b.frac = static_cast<float>(k - static_cast<double>(b.first));
        } else {
            b.first = std::min<std::size_t>(static_cast<std::size_t>(std::ceil(lo / df)), lastBin);
            b.last = std::min<std::size_t>(static_cast<std::size_t>(std::floor(hi / df)), lastBin);
            if (b.last < b.first) b.last = b.first;
        }
    }
}

bool SpectrumAnalyzer::analyze(const SpectrumTap& tap, float* outDb, SpectrumLevels* levels) {
    if (tap.copyLatest(left_.data(), right_.data(), n_) == 0) return false;
    analyzeBuffers(left_.data(), right_.data(), outDb, levels);
    return true;
}

void SpectrumAnalyzer::analyzeBuffers(const float* left, const float* right, float* outDb, SpectrumLevels* levels) {
    if (levels) {
        double sl = 0, sr = 0;
        float pl = 0, pr = 0;
        for (std::size_t i = n_ - levelFrames_; i < n_; ++i) {
            sl += static_cast<double>(left[i]) * left[i];
            sr += static_cast<double>(right[i]) * right[i];
            pl = std::max(pl, std::fabs(left[i]));
            pr = std::max(pr, std::fabs(right[i]));
        }
        const double m = levelFrames_ > 0 ? 1.0 / static_cast<double>(levelFrames_) : 0.0;
        levels->rmsLeftDb = toDb(sl * m);
        levels->rmsRightDb = toDb(sr * m);
        levels->peakLeftDb = toDb(static_cast<double>(pl) * pl);
        levels->peakRightDb = toDb(static_cast<double>(pr) * pr);
    }

    // Potência por bin, média dos dois lados. Escala: com a janela de Hann um
    // seno de amplitude A dá |X| = A n / 4 no bin do centro e espalha 1,5 vez
    // essa potência pelo lóbulo (largura de banda equivalente da Hann). Assim a
    // soma de uma faixa que contém o seno vale A² (0 dB para A = 1).
    const std::size_t bins = n_ / 2 + 1;
    std::fill(power_.begin(), power_.end(), 0.0f);
    const float scale = 0.5f * 16.0f / (static_cast<float>(n_) * static_cast<float>(n_)) / 1.5f;
    for (const float* x : {left, right}) {
        for (std::size_t i = 0; i < n_; ++i) frame_[i] = x[i] * window_[i];
        fft_.forward(frame_.data(), re_.data(), im_.data());
        for (std::size_t k = 0; k < bins; ++k) power_[k] += (re_[k] * re_[k] + im_[k] * im_[k]) * scale;
    }

    for (std::size_t i = 0; i < points_; ++i) {
        const Band& b = bands_[i];
        double p = 0;
        if (b.interpolate) {
            p = (power_[b.first] * (1.0f - b.frac) + power_[b.first + 1] * b.frac) * static_cast<double>(b.widthBins);
        } else {
            for (std::size_t k = b.first; k <= b.last; ++k) p += power_[k];
        }
        outDb[i] = toDb(p);
    }
}

// ------------------------------------------------------------- balística

SpectrumBallistics::SpectrumBallistics(std::size_t points) : level_(points), peak_(points), peakAge_(points) {
    reset();
}

void SpectrumBallistics::reset() {
    std::fill(level_.begin(), level_.end(), SpectrumAnalyzer::kFloorDb);
    std::fill(peak_.begin(), peak_.end(), SpectrumAnalyzer::kFloorDb);
    std::fill(peakAge_.begin(), peakAge_.end(), 0.0f);
}

void SpectrumBallistics::apply(const float* rawDb, double dt, double releaseDbPerSecond, float* level, float* peak) {
    dt = std::clamp(dt, 0.0, 0.5);
    const float rise = static_cast<float>(1.0 - std::exp(-dt / 0.015));
    const float fall = static_cast<float>(std::max(releaseDbPerSecond, 0.0) * dt);
    const float peakFall = static_cast<float>(kPeakFallDbPerSecond * dt);
    for (std::size_t i = 0; i < level_.size(); ++i) {
        float l = level_[i];
        const float raw = rawDb[i];
        if (raw > l) l += (raw - l) * rise;
        else l = std::max(raw, l - fall);
        level_[i] = l;
        level[i] = l;

        if (l >= peak_[i]) {
            peak_[i] = l;
            peakAge_[i] = 0.0f;
        } else {
            peakAge_[i] += static_cast<float>(dt);
            if (peakAge_[i] > kPeakHoldSeconds) peak_[i] = std::max(l, peak_[i] - peakFall);
        }
        if (peak) peak[i] = peak_[i];
    }
}

}  // namespace resonare
