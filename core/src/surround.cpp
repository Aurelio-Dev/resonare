#include "resonare/surround.hpp"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <map>
#include <memory>
#include <new>
#include <utility>

#include "resonare/fft.hpp"

namespace resonare {
namespace surround {

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kSpeedOfSound = 343.0;  // m/s
constexpr double kEarHeight = 1.2;       // m (ouvinte sentado)
constexpr double kHeadRadius = 0.0875;   // m (cabeça média)
constexpr int kMaxOrder = 3;             // ordem máxima das reflexões
constexpr double kMaxTailSeconds = 1.5;

double rad(double deg) { return deg * kPi / 180.0; }

struct Vec {
    double x = 0.0, y = 0.0, z = 0.0;  // x = frente, y = esquerda, z = cima
};

Vec direction(double azDeg, double elDeg) {
    const double az = rad(azDeg), el = rad(elDeg);
    return {std::cos(el) * std::cos(az), std::cos(el) * std::sin(az), std::sin(el)};
}

double dot(const Vec& a, const Vec& b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
double norm(const Vec& a) { return std::sqrt(dot(a, a)); }

std::size_t nextPow2(std::size_t n) {
    std::size_t p = 4;
    while (p < n) p <<= 1;
    return p;
}

// Gerador de ruído determinístico (a mesma sala sempre soa igual).
struct Noise {
    std::uint32_t s;
    explicit Noise(std::uint32_t seed) : s(seed ? seed : 1u) {}
    double next() {
        s ^= s << 13;
        s ^= s >> 17;
        s ^= s << 5;
        return static_cast<double>(s) / 2147483648.0 - 1.0;  // -1..1
    }
};

// Filtro passa-baixa de 1ª ordem aplicado num vetor (no lugar).
void onePoleLowpass(std::vector<float>& x, double cutoffHz, double fs) {
    const double a = std::exp(-2.0 * kPi * std::min(cutoffHz, 0.45 * fs) / fs);
    double y = 0.0;
    for (float& v : x) {
        y = (1.0 - a) * v + a * y;
        v = static_cast<float>(y);
    }
}

// Convolução de vetores curtos por FFT (uma resposta fixa, várias entradas).
class FixedConvolver {
public:
    FixedConvolver(const std::vector<float>& h, std::size_t maxInput)
        : hLen_(h.size()), fft_(nextPow2(maxInput + h.size())) {
        const std::size_t n = fft_.size();
        hRe_.resize(fft_.bins());
        hIm_.resize(fft_.bins());
        buf_.assign(n, 0.0f);
        std::copy(h.begin(), h.end(), buf_.begin());
        fft_.forward(buf_.data(), hRe_.data(), hIm_.data());
        re_.resize(fft_.bins());
        im_.resize(fft_.bins());
        out_.resize(n);
    }

    std::vector<float> apply(const std::vector<float>& x) {
        const std::size_t n = fft_.size();
        const std::size_t len = std::min(x.size(), n - hLen_ + 1);
        std::fill(buf_.begin(), buf_.end(), 0.0f);
        std::copy(x.begin(), x.begin() + static_cast<std::ptrdiff_t>(len), buf_.begin());
        fft_.forward(buf_.data(), re_.data(), im_.data());
        for (std::size_t k = 0; k < re_.size(); ++k) {
            const float r = re_[k] * hRe_[k] - im_[k] * hIm_[k];
            const float i = re_[k] * hIm_[k] + im_[k] * hRe_[k];
            re_[k] = r;
            im_[k] = i;
        }
        fft_.inverse(re_.data(), im_.data(), out_.data());
        return std::vector<float>(out_.begin(), out_.begin() + static_cast<std::ptrdiff_t>(len + hLen_ - 1));
    }

private:
    std::size_t hLen_;
    RealFft fft_;
    std::vector<float> hRe_, hIm_, re_, im_, buf_, out_;
};

// Uma HRIR (par de ouvidos) já na taxa do motor e com o EQ de timbre.
struct Hrir {
    std::vector<float> left, right;
};

// De onde vêm as HRIRs: o modelo de cabeça ou o conjunto medido (vizinho mais
// próximo, uma distância só, reamostrado e guardado em cache).
class HrirSource {
public:
    HrirSource(const HrtfSet* set, double fs) : set_(set), fs_(fs) {
        if (set_ == nullptr) return;
        // Conjuntos com várias distâncias (ex.: 0,5, 1, 2 e 3 m): usa só a
        // mais perto de 2 m, para todas as direções terem o mesmo nível.
        double best = -1.0;
        for (float d : set_->distance) {
            const double r = d > 0.0f ? d : 1.0;
            if (best < 0.0 || std::fabs(std::log(r / 2.0)) < std::fabs(std::log(best / 2.0))) best = r;
        }
        for (std::size_t i = 0; i < set_->count(); ++i) {
            const double r = set_->distance[i] > 0.0f ? set_->distance[i] : 1.0;
            if (std::fabs(std::log(r / best)) > 0.1) continue;
            index_.push_back(i);
            dirs_.push_back(direction(set_->azimuth[i], set_->elevation[i]));
        }
    }

    bool measured() const { return set_ != nullptr; }

    // HRIR crua (sem o EQ de timbre) para a direção v.
    Hrir raw(const Vec& v) {
        Hrir h;
        double az = std::atan2(v.y, v.x) * 180.0 / kPi;
        const double el = std::asin(std::clamp(v.z / std::max(norm(v), 1e-9), -1.0, 1.0)) * 180.0 / kPi;
        if (!measured()) {
            headModelHrir(az, el, fs_, h.left, h.right);
            return h;
        }
        const Vec u = direction(az, el);
        std::size_t best = 0;
        double bestDot = -2.0;
        for (std::size_t k = 0; k < dirs_.size(); ++k) {
            const double d = dot(u, dirs_[k]);
            if (d > bestDot) {
                bestDot = d;
                best = k;
            }
        }
        const std::size_t idx = index_[best];
        auto it = cache_.find(idx);
        if (it != cache_.end()) return it->second;
        const std::size_t n = set_->length;
        std::vector<float> l(set_->left.begin() + static_cast<std::ptrdiff_t>(idx * n),
                             set_->left.begin() + static_cast<std::ptrdiff_t>((idx + 1) * n));
        std::vector<float> r(set_->right.begin() + static_cast<std::ptrdiff_t>(idx * n),
                             set_->right.begin() + static_cast<std::ptrdiff_t>((idx + 1) * n));
        if (std::fabs(set_->sampleRate - fs_) > 0.5) {
            l = detail::resample(l, set_->sampleRate, fs_);
            r = detail::resample(r, set_->sampleRate, fs_);
        }
        h.left = std::move(l);
        h.right = std::move(r);
        cache_.emplace(idx, h);
        return h;
    }

    std::size_t maxLength() const {
        if (!measured()) return static_cast<std::size_t>(std::ceil(fs_ * 0.003)) + 32;
        return static_cast<std::size_t>(std::ceil(static_cast<double>(set_->length) * fs_ / set_->sampleRate)) + 64;
    }

private:
    const HrtfSet* set_;
    double fs_;
    std::vector<std::size_t> index_;
    std::vector<Vec> dirs_;
    std::map<std::size_t, Hrir> cache_;
};

// EQ de timbre: fase mínima, deixa plana (dentro de limites) a soma de energia
// do som direto das duas caixas nos dois ouvidos.
std::vector<float> timbreCorrection(const Hrir& left, const Hrir& right, double fs) {
    const std::size_t n = fs > 50000.0 ? 16384 : 8192;
    RealFft fft(n);
    const std::size_t bins = fft.bins();
    std::vector<float> buf(n), re(bins), im(bins);
    std::vector<double> power(bins, 0.0);
    // Mistura de dois alvos: o estéreo "aberto" (energia de cada caixa somada)
    // e o som do centro (as duas caixas somadas em fase, como uma voz mono).
    // Só o primeiro deixava a voz colorida pelo pente entre as caixas
    // (graves +3 dB, buraco perto de 1 kHz).
    std::vector<float> re2(bins), im2(bins);
    auto addEar = [&](const std::vector<float>& fromLeft, const std::vector<float>& fromRight) {
        std::fill(buf.begin(), buf.end(), 0.0f);
        std::copy(fromLeft.begin(), fromLeft.begin() + static_cast<std::ptrdiff_t>(std::min(fromLeft.size(), n)), buf.begin());
        fft.forward(buf.data(), re.data(), im.data());
        std::fill(buf.begin(), buf.end(), 0.0f);
        std::copy(fromRight.begin(), fromRight.begin() + static_cast<std::ptrdiff_t>(std::min(fromRight.size(), n)), buf.begin());
        fft.forward(buf.data(), re2.data(), im2.data());
        for (std::size_t k = 0; k < bins; ++k) {
            const double a = re[k] * re[k] + im[k] * im[k];
            const double b = re2[k] * re2[k] + im2[k] * im2[k];
            const double sr = re[k] + re2[k], si = im[k] + im2[k];
            const double mono = sr * sr + si * si;
            power[k] += 0.5 * (0.5 * (a + b) + 0.25 * mono);
        }
    };
    addEar(left.left, right.left);
    addEar(left.right, right.right);

    // Suaviza em 1/3 de oitava (média de energia).
    const double binHz = fs / static_cast<double>(n);
    std::vector<double> smooth(bins, 0.0);
    for (std::size_t k = 1; k < bins; ++k) {
        const double lo = static_cast<double>(k) * std::pow(2.0, -1.0 / 6.0);
        const double hi = static_cast<double>(k) * std::pow(2.0, 1.0 / 6.0);
        const std::size_t a = std::max<std::size_t>(1, static_cast<std::size_t>(std::floor(lo)));
        const std::size_t b = std::min(bins - 1, static_cast<std::size_t>(std::ceil(hi)));
        double acc = 0.0;
        for (std::size_t j = a; j <= b; ++j) acc += power[j];
        smooth[k] = acc / static_cast<double>(b - a + 1);
    }
    smooth[0] = smooth[1];

    // Referência: nível médio dos médios (300 Hz a 3 kHz) fica em 0 dB.
    double refDb = 0.0;
    int refCount = 0;
    for (std::size_t k = 1; k < bins; ++k) {
        const double f = static_cast<double>(k) * binHz;
        if (f >= 300.0 && f <= 3000.0) {
            refDb += 10.0 * std::log10(std::max(smooth[k], 1e-20));
            ++refCount;
        }
    }
    refDb /= std::max(refCount, 1);

    // Correção em dB, limitada; segura abaixo de 40 Hz e volta a 0 dB entre
    // 16 e 20 kHz (onde a medição é menos confiável). Nos graves pode subir
    // mais: a cabeça é "transparente" no grave, e a falta de grave das HRTFs
    // medidas vem da caixa usada na medição e da IR curta, não do ouvido.
    std::vector<float> logMag(bins), zeros(bins, 0.0f);
    const std::size_t k40 = std::max<std::size_t>(1, static_cast<std::size_t>(40.0 / binHz));
    for (std::size_t k = 0; k < bins; ++k) {
        const std::size_t kk = std::max(k, k40);
        const double f = static_cast<double>(k) * binHz;
        double db = refDb - 10.0 * std::log10(std::max(smooth[kk], 1e-20));
        // HRTFs medidas no tímpano (como a do KEMAR) têm a ressonância do
        // canal auditivo (+10 a +15 dB perto de 3 kHz), que o fone já tem.
        const double maxBoost = f < 300.0 ? 30.0 : 12.0;
        db = std::clamp(db, -18.0, maxBoost);
        if (f > 16000.0) db *= std::clamp((20000.0 - f) / 4000.0, 0.0, 1.0);
        logMag[k] = static_cast<float>(db * std::log(10.0) / 20.0);  // ln |C|
    }

    // Fase mínima pelo cepstro: c = IFFT(ln|C|), dobra, FFT, exp, IFFT.
    std::vector<float> cep(n);
    fft.inverse(logMag.data(), zeros.data(), cep.data());
    std::vector<float> folded(n, 0.0f);
    folded[0] = cep[0];
    for (std::size_t i = 1; i < n / 2; ++i) folded[i] = 2.0f * cep[i];
    folded[n / 2] = cep[n / 2];
    fft.forward(folded.data(), re.data(), im.data());
    for (std::size_t k = 0; k < bins; ++k) {
        const double mag = std::exp(static_cast<double>(re[k]));
        const double ph = im[k];
        re[k] = static_cast<float>(mag * std::cos(ph));
        im[k] = static_cast<float>(mag * std::sin(ph));
    }
    std::vector<float> h(n);
    fft.inverse(re.data(), im.data(), h.data());
    const std::size_t len = n / 4;
    h.resize(len);
    const std::size_t fade = len / 8;
    for (std::size_t i = 0; i < fade; ++i) {
        const double w = 0.5 * (1.0 + std::cos(kPi * static_cast<double>(i + 1) / static_cast<double>(fade)));
        h[len - fade + i] *= static_cast<float>(w);
    }
    return h;
}

// Soma h (com ganho) no caminho, a partir da posição fracionária pos.
void place(std::vector<float>& path, const std::vector<float>& h, double pos, double gain) {
    const auto i0 = static_cast<std::size_t>(std::floor(pos));
    const double f = pos - static_cast<double>(i0);
    const double g0 = gain * (1.0 - f), g1 = gain * f;
    for (std::size_t k = 0; k < h.size(); ++k) {
        const std::size_t i = i0 + k;
        if (i + 1 >= path.size()) break;
        path[i] += static_cast<float>(g0 * h[k]);
        path[i + 1] += static_cast<float>(g1 * h[k]);
    }
}

double energy(const std::vector<float>& x) {
    double e = 0.0;
    for (float v : x) e += static_cast<double>(v) * v;
    return e;
}

}  // namespace

bool prepareHrtf(HrtfSet& set) {
    const std::size_t m = set.count();
    if (m == 0 || m > kMaxDirections || set.length == 0) return false;
    if (!(set.sampleRate >= 8000.0 && set.sampleRate <= 384000.0)) return false;
    if (set.elevation.size() != m || set.distance.size() != m) return false;
    if (set.left.size() != m * set.length || set.right.size() != m * set.length) return false;

    float peak = 0.0f;
    for (auto* v : {&set.left, &set.right}) {
        for (float& x : *v) {
            if (!std::isfinite(x)) x = 0.0f;
            peak = std::max(peak, std::fabs(x));
        }
    }
    for (std::size_t i = 0; i < m; ++i) {
        if (!std::isfinite(set.azimuth[i])) set.azimuth[i] = 0.0f;
        if (!std::isfinite(set.elevation[i])) set.elevation[i] = 0.0f;
        if (!std::isfinite(set.distance[i]) || set.distance[i] <= 0.0f) set.distance[i] = 1.0f;
    }
    if (!(peak > 0.0f)) return false;

    // Atraso comum do começo: o menor início (primeira amostra acima de 5% do
    // pico daquela IR) entre todas as direções e ouvidos, menos uma folga.
    const std::size_t n = set.length;
    std::size_t onset = n;
    std::size_t last = 0;
    const float floor = peak * 1e-4f;
    for (auto* v : {&set.left, &set.right}) {
        for (std::size_t d = 0; d < m; ++d) {
            const float* h = v->data() + d * n;
            float p = 0.0f;
            for (std::size_t k = 0; k < n; ++k) p = std::max(p, std::fabs(h[k]));
            if (!(p > 0.0f)) continue;
            for (std::size_t k = 0; k < n; ++k) {
                if (std::fabs(h[k]) >= 0.05f * p) {
                    onset = std::min(onset, k);
                    break;
                }
            }
            for (std::size_t k = n; k > 0; --k) {
                if (std::fabs(h[k - 1]) > floor) {
                    last = std::max(last, k);
                    break;
                }
            }
        }
    }
    const std::size_t trim = onset > 4 && onset < n ? onset - 4 : 0;
    std::size_t len = std::max<std::size_t>(last, trim + 16) - trim;
    len = std::min({len, n - trim, kMaxHrirLength});
    if (trim > 0 || len != n) {
        std::vector<float> l(m * len), r(m * len);
        for (std::size_t d = 0; d < m; ++d) {
            std::copy_n(set.left.begin() + static_cast<std::ptrdiff_t>(d * n + trim), len, l.begin() + static_cast<std::ptrdiff_t>(d * len));
            std::copy_n(set.right.begin() + static_cast<std::ptrdiff_t>(d * n + trim), len, r.begin() + static_cast<std::ptrdiff_t>(d * len));
        }
        set.left = std::move(l);
        set.right = std::move(r);
        set.length = len;
    }
    return true;
}

void headModelHrir(double azimuthDeg, double elevationDeg, double fs, std::vector<float>& left,
                   std::vector<float>& right) {
    const std::size_t len = static_cast<std::size_t>(std::ceil(fs * 0.003)) + 32;
    const Vec src = direction(azimuthDeg, elevationDeg);
    const double headDelay = kHeadRadius / kSpeedOfSound;  // s
    constexpr double kAlphaMin = 0.1;
    const double thetaMin = rad(150.0);
    const double T = kHeadRadius / (2.0 * kSpeedOfSound);
    const double K = 2.0 * fs;
    // Atrás da cabeça a orelha tira agudos: um pouco de passa-baixa.
    const double behind = std::max(0.0, -src.x);
    constexpr int kHalf = 8;  // atraso fracionário: sinc janelado de 2 x 8 pontos

    for (int ear = 0; ear < 2; ++ear) {
        std::vector<float>& out = ear == 0 ? left : right;
        out.assign(len, 0.0f);
        const Vec earDir{0.0, ear == 0 ? 1.0 : -1.0, 0.0};
        const double theta = std::acos(std::clamp(dot(src, earDir), -1.0, 1.0));  // 0 = som no ouvido
        // Atraso (Brown e Duda): chega antes no ouvido do lado da fonte.
        double tau = theta < kPi / 2.0 ? -headDelay * std::cos(theta) : headDelay * (theta - kPi / 2.0);
        tau += headDelay;  // >= 0
        const double pos = tau * fs + kHalf;
        const auto center = static_cast<long>(std::floor(pos));
        for (long k = center - kHalf + 1; k <= center + kHalf; ++k) {
            if (k < 0 || k >= static_cast<long>(len)) continue;
            const double d = static_cast<double>(k) - pos;
            const double x = d / static_cast<double>(kHalf);
            const double w = 0.42 + 0.5 * std::cos(kPi * x) + 0.08 * std::cos(2.0 * kPi * x);
            const double s = d == 0.0 ? 1.0 : std::sin(kPi * d) / (kPi * d);
            out[static_cast<std::size_t>(k)] = static_cast<float>(s * std::max(w, 0.0));
        }
        // Sombra da cabeça: H(s) = (1 + alfa T s) / (1 + T s), transformada bilinear.
        const double alpha = (1.0 + kAlphaMin / 2.0) + (1.0 - kAlphaMin / 2.0) * std::cos(theta / thetaMin * kPi);
        const double a0 = 1.0 + T * K, a1 = 1.0 - T * K;
        const double b0 = (1.0 + alpha * T * K) / a0, b1 = (1.0 - alpha * T * K) / a0, fb = a1 / a0;
        double x1 = 0.0, y1 = 0.0;
        for (float& v : out) {
            const double x = v;
            const double y = b0 * x + b1 * x1 - fb * y1;
            x1 = x;
            y1 = y;
            v = static_cast<float>(y);
        }
        if (behind > 0.0) {
            std::vector<float> lp = out;
            onePoleLowpass(lp, 5000.0, fs);
            const double m = 0.6 * behind;
            for (std::size_t k = 0; k < len; ++k) out[k] = static_cast<float>((1.0 - m) * out[k] + m * lp[k]);
        }
    }
}

ImpulseStatus buildImpulse(const SurroundDesign& design, const HrtfSet* hrtf, double fs,
                           std::vector<float>& interleaved, std::size_t& frames, double* makeupGain) {
    interleaved.clear();
    frames = 0;
    if (makeupGain) *makeupGain = 1.0;
    if (!(fs > 0.0)) return ImpulseStatus::Invalid;
    const bool measured = design.source == SurroundSource::Hrtf;
    if (measured && (hrtf == nullptr || hrtf->count() == 0)) return ImpulseStatus::NoHrtf;
    try {
        HrirSource source(measured ? hrtf : nullptr, fs);

        const double angle = std::clamp(design.angleDeg, 5.0, 90.0);
        const double size = std::clamp(design.roomSize, 0.0, 1.0);
        const double reverb = std::clamp(design.reverb, 0.0, 1.0);

        // Sala retangular: profundidade (x), largura (y), altura (z) e tempo de reverberação.
        const double lx = 4.0 + 8.0 * size, ly = 3.5 + 6.5 * size, lz = 2.5 + 2.0 * size;
        const double rt60 = 0.25 + 0.75 * size;
        const Vec listener{0.45 * lx, 0.5 * ly, kEarHeight};
        // As caixas têm que caber na sala (30 cm das paredes).
        const double ca = std::cos(rad(angle)), sa = std::sin(rad(angle));
        double dist = std::clamp(design.distanceM, 0.5, 5.0);
        if (ca > 1e-3) dist = std::min(dist, (lx - 0.3 - listener.x) / ca);
        if (sa > 1e-3) dist = std::min(dist, (ly / 2.0 - 0.3) / sa);
        dist = std::max(dist, 0.5);

        const double volume = lx * ly * lz;
        const double surface = 2.0 * (lx * ly + lx * lz + ly * lz);
        const double absorption = std::clamp(0.161 * volume / (surface * rt60), 0.03, 0.9);
        const double beta = std::sqrt(1.0 - absorption);

        // HRIRs do som direto e o EQ de timbre que vale para tudo.
        const Vec spk[2] = {
            {listener.x + dist * ca, listener.y + dist * sa, kEarHeight},  // caixa esquerda (azimute +)
            {listener.x + dist * ca, listener.y - dist * sa, kEarHeight},  // caixa direita
        };
        auto rel = [&](const Vec& p) { return Vec{p.x - listener.x, p.y - listener.y, p.z - listener.z}; };
        const Hrir directRaw[2] = {source.raw(rel(spk[0])), source.raw(rel(spk[1]))};
        const std::vector<float> eq = timbreCorrection(directRaw[0], directRaw[1], fs);
        FixedConvolver eqConv(eq, source.maxLength());
        auto corrected = [&](const Hrir& h) {
            return Hrir{eqConv.apply(h.left), eqConv.apply(h.right)};
        };

        const bool room = reverb > 0.0;
        const double tailSeconds = room ? std::min(rt60 * 1.1, kMaxTailSeconds) : 0.0;
        const double maxDelay = room ? (2.0 * (lx + ly + lz)) / kSpeedOfSound : 0.0;
        const std::size_t hrirLen = source.maxLength() + eq.size();
        const std::size_t length =
            static_cast<std::size_t>(std::ceil((std::max(maxDelay, tailSeconds)) * fs)) + hrirLen + 4;
        // Caminhos: 0 = E->E, 1 = E->D, 2 = D->E, 3 = D->D.
        std::vector<std::vector<float>> path(4, std::vector<float>(length, 0.0f));

        double directEnergy = 0.0;
        double firstReflection = -1.0;  // em amostras
        for (int s = 0; s < 2; ++s) {
            const Hrir direct = corrected(directRaw[s]);
            place(path[2 * s], direct.left, 0.0, 1.0);
            place(path[2 * s + 1], direct.right, 0.0, 1.0);
            directEnergy += energy(direct.left) + energy(direct.right);
            if (!room) continue;
            // Fontes-imagem (espelhos da caixa nas paredes), até kMaxOrder reflexões.
            for (int ix = -2; ix <= 2; ++ix) {
                for (int ux = 0; ux <= 1; ++ux) {
                    const int nx = std::abs(2 * ix - ux);
                    for (int iy = -2; iy <= 2; ++iy) {
                        for (int uy = 0; uy <= 1; ++uy) {
                            const int ny = std::abs(2 * iy - uy);
                            for (int iz = -2; iz <= 2; ++iz) {
                                for (int uz = 0; uz <= 1; ++uz) {
                                    const int nz = std::abs(2 * iz - uz);
                                    const int order = nx + ny + nz;
                                    if (order == 0 || order > kMaxOrder) continue;
                                    const Vec img{(ux ? -spk[s].x : spk[s].x) + 2.0 * ix * lx,
                                                  (uy ? -spk[s].y : spk[s].y) + 2.0 * iy * ly,
                                                  (uz ? -spk[s].z : spk[s].z) + 2.0 * iz * lz};
                                    const Vec v = rel(img);
                                    const double r = norm(v);
                                    const double delay = (r - dist) / kSpeedOfSound * fs;
                                    if (delay < 0.0 || delay + 2.0 >= static_cast<double>(length)) continue;
                                    const double gain = reverb * std::pow(beta, order) * dist / r;
                                    Hrir h = corrected(source.raw(v));
                                    // Cada parede tira um pouco dos agudos.
                                    const double cutoff = 16000.0 * std::pow(0.6, order);
                                    onePoleLowpass(h.left, cutoff, fs);
                                    onePoleLowpass(h.right, cutoff, fs);
                                    place(path[2 * s], h.left, delay, gain);
                                    place(path[2 * s + 1], h.right, delay, gain);
                                    if (firstReflection < 0.0 || delay < firstReflection) firstReflection = delay;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (room && tailSeconds > 0.0) {
            // Cauda difusa: ruído com decaimento exponencial (-60 dB em rt60),
            // agudos sumindo mais rápido, graves parecidos nos dois ouvidos e
            // agudos independentes (como num campo difuso de verdade).
            const double meanFree = 4.0 * volume / surface / kSpeedOfSound * fs;  // amostras
            const double start = std::max(firstReflection, 0.0);
            const double fadeLen = std::max(4.0 * meanFree, 0.005 * fs);
            const std::size_t tailEnd = std::min(length, static_cast<std::size_t>(tailSeconds * fs) + static_cast<std::size_t>(start));
            const double decay = 6.91 / (rt60 * fs);
            const double split = std::exp(-2.0 * kPi * 400.0 / fs);
            const double area = surface * absorption;
            const double critical2 = area / (16.0 * kPi);
            const double ratio = std::clamp(dist * dist / critical2, 0.3, 4.0);
            const double tailEnergyWanted = directEnergy / 4.0 * 0.5 * reverb * reverb * ratio;
            // A sala é simétrica: a cauda da caixa direita é o espelho da
            // esquerda (D->D = E->E, D->E = E->D). Assim um som mono continua
            // exatamente no centro (caudas sorteadas à parte puxavam cada
            // frequência para um lado).
            std::vector<std::vector<float>> tail(4, std::vector<float>(length, 0.0f));
            {
                Noise shared(0x9E3779B9u);
                Noise own[2] = {Noise(0x85EBCA6Bu), Noise(0xC2B2AE35u)};
                double lowShared = 0.0, lowOwn[2] = {0.0, 0.0}, lp[2] = {0.0, 0.0};
                for (std::size_t i = static_cast<std::size_t>(start); i < tailEnd; ++i) {
                    const double t = static_cast<double>(i) - start;
                    const double ns = shared.next();
                    lowShared = (1.0 - split) * ns + split * lowShared;
                    const double fade = t < fadeLen ? 0.5 * (1.0 - std::cos(kPi * t / fadeLen)) : 1.0;
                    const double env = std::exp(-decay * t) * fade;
                    const double cutoff = 1500.0 + 9000.0 * std::exp(-t / (0.35 * rt60 * fs));
                    const double a = std::exp(-2.0 * kPi * std::min(cutoff, 0.45 * fs) / fs);
                    for (int e = 0; e < 2; ++e) {
                        const double no = own[e].next();
                        lowOwn[e] = (1.0 - split) * no + split * lowOwn[e];
                        const double x = lowShared + (no - lowOwn[e]);
                        lp[e] = (1.0 - a) * x + a * lp[e];
                        tail[e][i] = static_cast<float>(lp[e] * env);
                    }
                }
                tail[3] = tail[0];
                tail[2] = tail[1];
            }
            for (int p = 0; p < 4; ++p) {
                const double e = energy(tail[p]);
                if (!(e > 0.0)) continue;
                const float scale = static_cast<float>(std::sqrt(tailEnergyWanted / e));
                for (std::size_t i = 0; i < length; ++i) path[p][i] += tail[p][i] * scale;
            }
        }

        if (makeupGain) {
            // Energia de um som mono (as duas caixas somadas) e de um estéreo
            // sem correlação, no ouvido esquerdo, pesando graves e médios
            // (onde está a energia da música e onde as duas caixas somam em
            // fase). O convolver normaliza pelo estéreo sem correlação; o
            // ganho põe o volume no meio do caminho entre os dois casos.
            std::vector<float> a = path[0], b = path[2];
            onePoleLowpass(a, 1000.0, fs);
            onePoleLowpass(b, 1000.0, fs);
            double mono = 0.0;
            for (std::size_t i = 0; i < length; ++i) {
                const double v = static_cast<double>(a[i]) + b[i];
                mono += v * v;
            }
            const double uncorrelated = energy(a) + energy(b);
            if (uncorrelated > 0.0 && mono > 0.0) *makeupGain = std::pow(uncorrelated / mono, 0.25);
        }
        interleaved.assign(length * 4, 0.0f);
        for (std::size_t i = 0; i < length; ++i) {
            for (int p = 0; p < 4; ++p) interleaved[i * 4 + static_cast<std::size_t>(p)] = path[p][i];
        }
        frames = length;
        return ImpulseStatus::Ok;
    } catch (const std::bad_alloc&) {
        interleaved.clear();
        frames = 0;
        return ImpulseStatus::NoMemory;
    }
}

}  // namespace surround
}  // namespace resonare
