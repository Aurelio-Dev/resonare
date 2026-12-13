#include "resonare/convolver.hpp"

#include <algorithm>
#include <cmath>
#include <new>

namespace resonare {

namespace {

constexpr double kPi = 3.14159265358979323846;

double sinc(double x) { return x == 0.0 ? 1.0 : std::sin(kPi * x) / (kPi * x); }

// Janela de Blackman em [-1, 1].
double blackman(double t) {
    if (t <= -1.0 || t >= 1.0) return 0.0;
    const double x = (t + 1.0) * 0.5;  // 0..1
    return 0.42 - 0.5 * std::cos(2.0 * kPi * x) + 0.08 * std::cos(4.0 * kPi * x);
}

// Núcleo da reamostragem: sinc(32 u) x Blackman(u), u em [0, 1], tabelado
// (512 pontos por cruzamento, interpolação linear). Calcular seno e cossenos
// a cada ponto deixava a reamostragem lenta (o surround reamostra centenas de
// HRIRs a cada ajuste).
constexpr double kResampleZeros = 32.0;
constexpr std::size_t kResampleTable = 32 * 512;

const std::vector<double>& resampleKernel() {
    static const std::vector<double> table = [] {
        std::vector<double> t(kResampleTable + 2, 0.0);
        for (std::size_t i = 0; i <= kResampleTable; ++i) {
            const double u = static_cast<double>(i) / static_cast<double>(kResampleTable);
            t[i] = sinc(kResampleZeros * u) * blackman(u);
        }
        return t;
    }();
    return table;
}

}  // namespace

// Reamostragem com sinc janelado (32 cruzamentos de cada lado). Roda só no
// thread de controle, uma vez por IR.
std::vector<float> detail::resample(const std::vector<float>& in, double fromRate, double toRate) {
    const double ratio = toRate / fromRate;
    const std::size_t outLen = static_cast<std::size_t>(std::ceil(static_cast<double>(in.size()) * ratio));
    std::vector<float> out(outLen, 0.0f);
    // Ao descer a taxa, o filtro corta abaixo do novo Nyquist.
    const double cutoff = std::min(1.0, ratio) * 0.97;
    const double halfWidth = kResampleZeros / cutoff;  // em amostras da entrada
    const double step = fromRate / toRate;
    const long n = static_cast<long>(in.size());
    const std::vector<double>& table = resampleKernel();
    const double scale = static_cast<double>(kResampleTable) / halfWidth;
    for (std::size_t t = 0; t < outLen; ++t) {
        const double pos = static_cast<double>(t) * step;
        const long first = std::max(0L, static_cast<long>(std::ceil(pos - halfWidth)));
        const long last = std::min(n - 1, static_cast<long>(std::floor(pos + halfWidth)));
        double acc = 0.0;
        for (long k = first; k <= last; ++k) {
            const double x = std::fabs(pos - static_cast<double>(k)) * scale;
            const auto i = static_cast<std::size_t>(x);
            if (i >= kResampleTable) continue;
            const double f = x - static_cast<double>(i);
            acc += in[static_cast<std::size_t>(k)] * (table[i] + (table[i + 1] - table[i]) * f);
        }
        out[t] = static_cast<float>(acc * cutoff);
    }
    return out;
}

namespace {

// Blocos dos segmentos FFT (cada um começa na posição igual ao próprio bloco).
constexpr std::array<std::size_t, 3> kSegmentBlocks = {64, 1024, 8192};

}  // namespace

// ---------------------------------------------------------------------------
// Segmento FFT de partição uniforme (overlap-save), bloco B, taps [B, fim).

struct PartitionedConvolver::Segment {
    explicit Segment(std::size_t block) : B(block), fft(2 * block) {}

    std::size_t B;
    std::size_t parts = 0, bins = 0;
    std::size_t perSlice = 0;  // partições antigas somadas a cada 64 amostras
    RealFft fft;
    std::vector<float> hRe, hIm;    // [caminho][partição][bin]
    std::vector<float> xRe, xIm;    // [entrada][partição][bin] (anel)
    std::vector<float> window;      // [entrada][2B]: bloco anterior + atual
    std::vector<float> accRe, accIm;  // [saída][bin]
    std::vector<float> outBuf;      // [saída][B]: resultado para o bloco que está tocando
    std::vector<float> scratch;     // 2B
    std::size_t ring = 0;           // posição do espectro mais novo no anel
    std::size_t nextPart = 1;       // próxima partição antiga a somar
    std::size_t fill = 0;           // amostras já escritas no bloco atual

    void clear() {
        std::fill(xRe.begin(), xRe.end(), 0.0f);
        std::fill(xIm.begin(), xIm.end(), 0.0f);
        std::fill(window.begin(), window.end(), 0.0f);
        std::fill(accRe.begin(), accRe.end(), 0.0f);
        std::fill(accIm.begin(), accIm.end(), 0.0f);
        std::fill(outBuf.begin(), outBuf.end(), 0.0f);
        ring = 0;
        nextPart = 1;
        fill = 0;
    }
};

PartitionedConvolver::~PartitionedConvolver() = default;

std::unique_ptr<PartitionedConvolver> PartitionedConvolver::identity() {
    return std::unique_ptr<PartitionedConvolver>(new (std::nothrow) PartitionedConvolver());
}

ImpulseStatus PartitionedConvolver::create(const float* data, std::size_t frames, std::size_t irChannels,
                                           double irRate, double rate, std::size_t channels,
                                           std::unique_ptr<PartitionedConvolver>& out, double gain) {
    out.reset();
    if (data == nullptr || frames == 0 || !(irRate > 0.0) || !(rate > 0.0) || channels == 0) {
        return ImpulseStatus::Invalid;
    }
    if (irChannels != 1 && irChannels != 2 && irChannels != 4) return ImpulseStatus::UnsupportedChannels;
    try {
        // Corta antes de reamostrar, para não gastar tempo com o que vai fora.
        const std::size_t maxIn = static_cast<std::size_t>(kMaxSeconds * irRate) + 1;
        const std::size_t n = std::min(frames, maxIn);
        std::vector<std::vector<float>> paths(irChannels, std::vector<float>(n));
        for (std::size_t i = 0; i < n; ++i) {
            for (std::size_t c = 0; c < irChannels; ++c) {
                const float v = data[i * irChannels + c];
                paths[c][i] = std::isfinite(v) ? v : 0.0f;
            }
        }
        if (std::fabs(irRate - rate) > 0.5) {
            for (auto& p : paths) p = detail::resample(p, irRate, rate);
        }
        // Silêncio do fim (abaixo de -100 dB do pico) só gasta CPU.
        float peak = 0.0f;
        for (const auto& p : paths) {
            for (float v : p) peak = std::max(peak, std::fabs(v));
        }
        if (!(peak > 0.0f)) return ImpulseStatus::Invalid;
        const float floor = peak * 1e-5f;
        std::size_t len = 1;
        for (const auto& p : paths) {
            for (std::size_t i = p.size(); i > len; --i) {
                if (std::fabs(p[i - 1]) > floor) {
                    len = i;
                    break;
                }
            }
        }
        len = std::min(len, static_cast<std::size_t>(kMaxSeconds * rate));
        for (auto& p : paths) p.resize(len);

        // Normaliza pela energia: um ruído branco sai com o mesmo volume no
        // canal de saída mais forte (para IR "true stereo", soma os dois
        // caminhos que chegam em cada saída).
        std::vector<double> energy(irChannels, 0.0);
        for (std::size_t c = 0; c < irChannels; ++c) {
            for (float v : paths[c]) energy[c] += static_cast<double>(v) * v;
        }
        double maxOut = 0.0;
        if (irChannels == 4) {
            maxOut = std::max(energy[0] + energy[2], energy[1] + energy[3]);
        } else {
            for (double e : energy) maxOut = std::max(maxOut, e);
        }
        if (!(maxOut > 0.0)) return ImpulseStatus::Invalid;
        const float scale = static_cast<float>((std::isfinite(gain) && gain > 0.0 ? gain : 1.0) / std::sqrt(maxOut));
        for (auto& p : paths) {
            for (float& v : p) v *= scale;
        }

        std::unique_ptr<PartitionedConvolver> conv(new PartitionedConvolver());
        if (!conv->build(paths, std::min<std::size_t>(channels, 2))) return ImpulseStatus::Invalid;
        out = std::move(conv);
        return ImpulseStatus::Ok;
    } catch (const std::bad_alloc&) {
        return ImpulseStatus::NoMemory;
    }
}

bool PartitionedConvolver::build(const std::vector<std::vector<float>>& paths, std::size_t channels) {
    channels_ = channels;
    paths_ = paths.size();
    length_ = paths.empty() ? 0 : paths[0].size();
    if (length_ == 0) return false;

    // Rotas: que entrada passa por que caminho da IR para chegar em cada saída.
    routeCount_ = {0, 0};
    auto add = [&](std::size_t o, std::size_t in, std::size_t path) {
        routes_[o][routeCount_[o]++] = {in, path};
    };
    if (channels_ == 1) {
        add(0, 0, 0);
    } else if (paths_ == 1) {
        add(0, 0, 0);
        add(1, 1, 0);
    } else if (paths_ == 2) {
        add(0, 0, 0);
        add(1, 1, 1);
    } else {  // 4 canais: E->E, E->D, D->E, D->D
        add(0, 0, 0);
        add(0, 1, 2);
        add(1, 0, 1);
        add(1, 1, 3);
    }

    // FIR direto: taps [0, kHead).
    headTaps_.assign(paths_ * kHead, 0.0f);
    for (std::size_t p = 0; p < paths_; ++p) {
        for (std::size_t k = 0; k < kHead && k < length_; ++k) headTaps_[p * kHead + k] = paths[p][k];
    }
    history_.assign(channels_ * 2 * kHead, 0.0f);
    histPos_ = 0;

    // Segmentos: bloco B cobre [B, próximo bloco) (o último vai até o fim).
    segments_.clear();
    for (std::size_t si = 0; si < kSegmentBlocks.size(); ++si) {
        const std::size_t B = kSegmentBlocks[si];
        if (length_ <= B) break;
        const std::size_t end = si + 1 < kSegmentBlocks.size() ? std::min(length_, kSegmentBlocks[si + 1]) : length_;
        auto seg = std::make_unique<Segment>(B);
        Segment& s = *seg;
        s.parts = (end - B + B - 1) / B;
        s.bins = B + 1;
        const std::size_t slicesPerBlock = B / kHead;  // momentos de 64 amostras dentro do bloco
        s.perSlice = slicesPerBlock > 1 ? (s.parts - 1 + slicesPerBlock - 1) / slicesPerBlock : 0;
        s.hRe.assign(paths_ * s.parts * s.bins, 0.0f);
        s.hIm.assign(paths_ * s.parts * s.bins, 0.0f);
        std::vector<float> buf(2 * B, 0.0f);
        for (std::size_t p = 0; p < paths_; ++p) {
            for (std::size_t part = 0; part < s.parts; ++part) {
                std::fill(buf.begin(), buf.end(), 0.0f);
                const std::size_t start = B + part * B;
                for (std::size_t k = 0; k < B && start + k < end; ++k) buf[k] = paths[p][start + k];
                const std::size_t off = (p * s.parts + part) * s.bins;
                s.fft.forward(buf.data(), s.hRe.data() + off, s.hIm.data() + off);
            }
        }
        s.xRe.assign(channels_ * s.parts * s.bins, 0.0f);
        s.xIm.assign(channels_ * s.parts * s.bins, 0.0f);
        s.window.assign(channels_ * 2 * B, 0.0f);
        s.accRe.assign(channels_ * s.bins, 0.0f);
        s.accIm.assign(channels_ * s.bins, 0.0f);
        s.outBuf.assign(channels_ * B, 0.0f);
        s.scratch.assign(2 * B, 0.0f);
        segments_.push_back(std::move(seg));
    }
    return true;
}

void PartitionedConvolver::reset() {
    std::fill(history_.begin(), history_.end(), 0.0f);
    histPos_ = 0;
    for (auto& s : segments_) s->clear();
}

// Soma em acc a partição `part` usando o espectro de entrada da posição `ring`.
void PartitionedConvolver::accumulate(Segment& s, std::size_t part, std::size_t ring) {
    const std::size_t bins = s.bins;
    for (std::size_t o = 0; o < channels_; ++o) {
        float* aRe = s.accRe.data() + o * bins;
        float* aIm = s.accIm.data() + o * bins;
        for (std::size_t r = 0; r < routeCount_[o]; ++r) {
            const Route& rt = routes_[o][r];
            const float* xr = s.xRe.data() + (rt.in * s.parts + ring) * bins;
            const float* xi = s.xIm.data() + (rt.in * s.parts + ring) * bins;
            const float* hr = s.hRe.data() + (rt.path * s.parts + part) * bins;
            const float* hi = s.hIm.data() + (rt.path * s.parts + part) * bins;
            for (std::size_t k = 0; k < bins; ++k) {
                aRe[k] += xr[k] * hr[k] - xi[k] * hi[k];
                aIm[k] += xr[k] * hi[k] + xi[k] * hr[k];
            }
        }
    }
}

// Soma até `count` partições antigas (que só dependem de blocos já completos).
void PartitionedConvolver::slice(Segment& s, std::size_t count) {
    for (std::size_t n = 0; n < count && s.nextPart < s.parts; ++n, ++s.nextPart) {
        // Partição p do próximo bloco usa o bloco de p blocos atrás; o mais
        // novo guardado (s.ring) é 1 bloco atrás.
        const std::size_t ring = (s.ring + s.parts - (s.nextPart - 1)) % s.parts;
        accumulate(s, s.nextPart, ring);
    }
}

// Fim de um bloco de entrada: termina as partições antigas, soma a nova, volta
// para o tempo e deixa pronto o resultado do próximo bloco.
void PartitionedConvolver::boundary(Segment& s) {
    slice(s, s.parts);
    const std::size_t B = s.B, bins = s.bins;
    s.ring = (s.ring + 1) % s.parts;
    for (std::size_t in = 0; in < channels_; ++in) {
        float* w = s.window.data() + in * 2 * B;
        const std::size_t off = (in * s.parts + s.ring) * bins;
        s.fft.forward(w, s.xRe.data() + off, s.xIm.data() + off);
        std::copy(w + B, w + 2 * B, w);  // o bloco atual vira o anterior
    }
    accumulate(s, 0, s.ring);
    for (std::size_t o = 0; o < channels_; ++o) {
        float* aRe = s.accRe.data() + o * bins;
        float* aIm = s.accIm.data() + o * bins;
        s.fft.inverse(aRe, aIm, s.scratch.data());
        std::copy(s.scratch.begin() + static_cast<std::ptrdiff_t>(B), s.scratch.end(), s.outBuf.begin() + static_cast<std::ptrdiff_t>(o * B));
        std::fill(aRe, aRe + bins, 0.0f);
        std::fill(aIm, aIm + bins, 0.0f);
    }
    s.nextPart = 1;
}

void PartitionedConvolver::tick(const double* in, double* out) {
    if (paths_ == 0) {
        for (std::size_t c = 0; c < channels_; ++c) out[c] = in[c];
        return;
    }
    // FIR direto (amostra atual incluída).
    histPos_ = (histPos_ + kHead - 1) % kHead;
    for (std::size_t c = 0; c < channels_; ++c) {
        float* h = history_.data() + c * 2 * kHead;
        h[histPos_] = h[histPos_ + kHead] = static_cast<float>(in[c]);
    }
    for (std::size_t o = 0; o < channels_; ++o) {
        float acc = 0.0f;
        for (std::size_t r = 0; r < routeCount_[o]; ++r) {
            const Route& rt = routes_[o][r];
            const float* h = history_.data() + rt.in * 2 * kHead + histPos_;
            const float* taps = headTaps_.data() + rt.path * kHead;
            for (std::size_t k = 0; k < kHead; ++k) acc += taps[k] * h[k];
        }
        out[o] = acc;
    }
    // Segmentos: lê o resultado desta posição, escreve a entrada.
    for (auto& sp : segments_) {
        Segment& s = *sp;
        for (std::size_t o = 0; o < channels_; ++o) out[o] += s.outBuf[o * s.B + s.fill];
        for (std::size_t c = 0; c < channels_; ++c) {
            s.window[c * 2 * s.B + s.B + s.fill] = static_cast<float>(in[c]);
        }
        if (++s.fill == s.B) {
            s.fill = 0;
            boundary(s);
        } else if (s.fill % kHead == 0) {
            slice(s, s.perSlice);
        }
    }
}

// ---------------------------------------------------------------------------
// ConvolverStage

ConvolverStage::ConvolverStage() {
    // std::atomic em array não é zerado de forma garantida antes do C++20
    // (no MSVC fica lixo): zera à mão, senão collectGarbage apagaria lixo.
    for (auto& slot : retired_) slot.store(nullptr, std::memory_order_relaxed);
}

ConvolverStage::~ConvolverStage() {
    delete cur_;
    delete prev_;
    delete zombie_;
    delete pending_.exchange(nullptr);
    collectGarbage();
}

void ConvolverStage::prepare(double sampleRate, std::size_t channels) {
    sampleRate_ = sampleRate;
    channels_ = std::min<std::size_t>(std::max<std::size_t>(channels, 1), 2);
    xfadeSamples_ = static_cast<std::size_t>(0.08 * sampleRate);  // troca de IR em 80 ms
    on_.snap(0.0);
    mix_.snap(1.0);
    gain_.snap(1.0);
    cross_.snap(0.0);
    xfade_.snap(1.0);
    curIn_.snap(1.0);
}

void ConvolverStage::collectGarbage() {
    for (auto& slot : retired_) delete slot.exchange(nullptr, std::memory_order_acq_rel);
}

ImpulseStatus ConvolverStage::setImpulse(const float* data, std::size_t frames, std::size_t irChannels,
                                         double irRate, double gain) {
    collectGarbage();
    std::unique_ptr<PartitionedConvolver> conv;
    if (frames == 0) {
        conv = PartitionedConvolver::identity();
        if (!conv) return ImpulseStatus::NoMemory;
    } else {
        const ImpulseStatus st =
            PartitionedConvolver::create(data, frames, irChannels, irRate, sampleRate_, channels_, conv, gain);
        if (st != ImpulseStatus::Ok) return st;
    }
    impulseLength_.store(conv->length(), std::memory_order_relaxed);
    // Se o áudio ainda não pegou a anterior, ela nunca vai tocar: apaga aqui.
    delete pending_.exchange(conv.release(), std::memory_order_acq_rel);
    return ImpulseStatus::Ok;
}

void ConvolverStage::retire(PartitionedConvolver* p) {
    if (p == nullptr) return;
    for (auto& slot : retired_) {
        PartitionedConvolver* expected = nullptr;
        if (slot.compare_exchange_strong(expected, p, std::memory_order_acq_rel)) return;
    }
    zombie_ = p;  // fila cheia: tenta de novo no próximo bloco
}

void ConvolverStage::setTarget(const ConvolverParams& p, std::size_t rampSamples) {
    if (!active()) stale_ = true;
    on_.moveTo(p.enabled ? 1.0 : 0.0, rampSamples);
    mix_.moveTo(std::clamp(p.mix, 0.0, 1.0), rampSamples);
    gain_.moveTo(std::pow(10.0, std::clamp(p.gainDb, -24.0, 24.0) / 20.0), rampSamples);
    cross_.moveTo(std::clamp(p.crossChannel, 0.0, 1.0), rampSamples);
}

void ConvolverStage::beginBlock() {
    if (zombie_ != nullptr) {
        PartitionedConvolver* z = zombie_;
        zombie_ = nullptr;
        retire(z);
        if (zombie_ != nullptr) return;
    }
    if (prev_ != nullptr && !xfade_.moving()) {
        PartitionedConvolver* p = prev_;
        prev_ = nullptr;
        retire(p);
        if (zombie_ != nullptr) return;
    }
    if (prev_ != nullptr) return;  // ainda trocando: a próxima espera
    PartitionedConvolver* next = pending_.exchange(nullptr, std::memory_order_acq_rel);
    if (next == nullptr) return;
    if (!active() || cur_ == nullptr) {
        // Desligado (ou primeira IR): troca direto.
        PartitionedConvolver* old = cur_;
        cur_ = next;
        cur_->reset();
        curIn_.snap(0.0);
        curIn_.moveTo(1.0, xfadeSamples_);
        retire(old);
        return;
    }
    next->reset();
    prev_ = cur_;
    cur_ = next;
    xfade_.snap(0.0);
    xfade_.moveTo(1.0, xfadeSamples_);
    curIn_.snap(0.0);
    curIn_.moveTo(1.0, xfadeSamples_);
}

void ConvolverStage::reset() {
    if (cur_) cur_->reset();
    if (prev_) {
        retire(prev_);
        prev_ = nullptr;
    }
    xfade_.snap(1.0);
    curIn_.snap(0.0);
    curIn_.moveTo(1.0, xfadeSamples_);
    stale_ = false;
}

void ConvolverStage::run(PartitionedConvolver* conv, const double* in, const double* dry, double gain,
                         double* out) {
    if (conv == nullptr || conv->isIdentity()) {
        for (std::size_t c = 0; c < channels_; ++c) out[c] = dry[c];
        return;
    }
    conv->tick(in, out);
    for (std::size_t c = 0; c < channels_; ++c) out[c] *= gain;
}

void ConvolverStage::tick(double* y) {
    if (!active()) {
        if (!stale_) stale_ = true;
        return;
    }
    if (stale_) {
        // Voltando depois de ficar desligado: começa do silêncio (a rampa de
        // liga/desliga esconde o começo).
        if (cur_) cur_->reset();
        if (prev_) prev_->reset();
        curIn_.snap(0.0);
        curIn_.moveTo(1.0, xfadeSamples_);
        stale_ = false;
    }
    const double on = on_.next();
    const double mix = mix_.next() * on;
    const double gain = gain_.next();
    const double k = cross_.next() * 0.5;
    double in[2] = {y[0], channels_ > 1 ? y[1] : 0.0};
    if (channels_ == 2 && k > 0.0) {
        in[0] = y[0] + (y[1] - y[0]) * k;
        in[1] = y[1] + (y[0] - y[1]) * k;
    }
    double wet[2] = {0.0, 0.0};
    const double fadeIn = curIn_.next();
    const double inCur[2] = {in[0] * fadeIn, in[1] * fadeIn};
    run(cur_, inCur, y, gain, wet);
    if (prev_ != nullptr) {
        double old[2] = {0.0, 0.0};
        run(prev_, in, y, gain, old);
        const double xf = xfade_.next();
        for (std::size_t c = 0; c < channels_; ++c) wet[c] = old[c] + (wet[c] - old[c]) * xf;
    }
    for (std::size_t c = 0; c < channels_; ++c) y[c] += (wet[c] - y[c]) * mix;
}

}  // namespace resonare
