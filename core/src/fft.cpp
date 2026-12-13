#include "resonare/fft.hpp"

#include <cmath>

namespace resonare {

namespace {
constexpr double kPi = 3.14159265358979323846;
}

RealFft::RealFft(std::size_t n) : n_(n), half_(n / 2) {
    bitrev_.resize(half_);
    std::size_t bits = 0;
    while ((std::size_t{1} << bits) < half_) ++bits;
    for (std::size_t i = 0; i < half_; ++i) {
        std::size_t r = 0;
        for (std::size_t b = 0; b < bits; ++b) {
            if (i & (std::size_t{1} << b)) r |= std::size_t{1} << (bits - 1 - b);
        }
        bitrev_[i] = r;
    }
    twiddle_.resize(half_ / 2 > 0 ? half_ / 2 : 1);
    for (std::size_t k = 0; k < twiddle_.size(); ++k) {
        const double a = -2.0 * kPi * static_cast<double>(k) / static_cast<double>(half_);
        twiddle_[k] = {static_cast<float>(std::cos(a)), static_cast<float>(std::sin(a))};
    }
    split_.resize(half_);
    for (std::size_t k = 0; k < half_; ++k) {
        const double a = -2.0 * kPi * static_cast<double>(k) / static_cast<double>(n_);
        split_[k] = {static_cast<float>(std::cos(a)), static_cast<float>(std::sin(a))};
    }
    work_.resize(half_);
}

// FFT complexa radix-2 iterativa de n/2 pontos, no lugar. Sem escala.
void RealFft::complexFft(std::complex<float>* d, bool inverse) const {
    const std::size_t m = half_;
    for (std::size_t i = 0; i < m; ++i) {
        const std::size_t j = bitrev_[i];
        if (j > i) std::swap(d[i], d[j]);
    }
    for (std::size_t len = 2; len <= m; len <<= 1) {
        const std::size_t halfLen = len >> 1;
        const std::size_t stride = m / len;
        for (std::size_t start = 0; start < m; start += len) {
            for (std::size_t k = 0; k < halfLen; ++k) {
                std::complex<float> w = twiddle_[k * stride];
                if (inverse) w = std::conj(w);
                const std::complex<float> a = d[start + k];
                const std::complex<float> b = d[start + k + halfLen] * w;
                d[start + k] = a + b;
                d[start + k + halfLen] = a - b;
            }
        }
    }
}

// Real de n pontos via complexa de n/2: z[k] = x[2k] + i x[2k+1].
void RealFft::forward(const float* in, float* re, float* im) {
    std::complex<float>* z = work_.data();
    for (std::size_t k = 0; k < half_; ++k) z[k] = {in[2 * k], in[2 * k + 1]};
    complexFft(z, false);
    // X[k] = (Z[k] + conj(Z[m-k]))/2 - i/2 * w^k * (Z[k] - conj(Z[m-k]))
    re[0] = z[0].real() + z[0].imag();
    im[0] = 0.0f;
    re[half_] = z[0].real() - z[0].imag();
    im[half_] = 0.0f;
    for (std::size_t k = 1; k < half_; ++k) {
        const std::complex<float> a = z[k];
        const std::complex<float> b = std::conj(z[half_ - k]);
        const std::complex<float> even = 0.5f * (a + b);
        const std::complex<float> odd = std::complex<float>(0.0f, -0.5f) * (a - b);
        const std::complex<float> x = even + split_[k] * odd;
        re[k] = x.real();
        im[k] = x.imag();
    }
}

void RealFft::inverse(const float* re, const float* im, float* out) {
    std::complex<float>* z = work_.data();
    // Fe[k] = (X[k] + conj(X[m-k]))/2 ; Fo[k] = (X[k] - conj(X[m-k]))/2 * conj(w^k); Z = Fe + i Fo
    for (std::size_t k = 0; k < half_; ++k) {
        const std::complex<float> a(re[k], im[k]);
        const std::complex<float> b(re[half_ - k], -im[half_ - k]);
        const std::complex<float> even = 0.5f * (a + b);
        const std::complex<float> odd = 0.5f * (a - b) * std::conj(split_[k]);
        z[k] = even + std::complex<float>(0.0f, 1.0f) * odd;
    }
    complexFft(z, true);
    const float scale = 1.0f / static_cast<float>(half_);
    for (std::size_t k = 0; k < half_; ++k) {
        out[2 * k] = z[k].real() * scale;
        out[2 * k + 1] = z[k].imag() * scale;
    }
}

}  // namespace resonare
