#include "resonare/sofa.hpp"

#include <algorithm>
#include <cmath>
#include <memory>
#include <new>

#include "mysofa.h"

namespace resonare {
namespace sofa {

namespace {

struct Free {
    void operator()(MYSOFA_HRTF* h) const { mysofa_free(h); }
};

}  // namespace

Status load(const void* data, std::size_t size, HrtfSet& out, Info* info) {
    out = HrtfSet{};
    if (data == nullptr || size < 16) return Status::InvalidFormat;
    int err = 0;
    std::unique_ptr<MYSOFA_HRTF, Free> h(mysofa_load_data(static_cast<const char*>(data), size, &err));
    if (!h) return err == MYSOFA_NO_MEMORY ? Status::NoMemory : Status::InvalidFormat;
    const bool conventionsOk = mysofa_check(h.get()) == MYSOFA_OK;
    // Posições em coordenadas esféricas (azimute, elevação, distância).
    mysofa_tospherical(h.get());

    const std::size_t m = h->M, r = h->R, n = h->N;
    if (m == 0 || n == 0 || r != 2) return Status::Unsupported;
    if (m > surround::kMaxDirections) return Status::TooLarge;
    if (h->DataIR.values == nullptr || h->DataIR.elements != m * r * n) return Status::Unsupported;
    if (h->SourcePosition.values == nullptr || h->SourcePosition.elements != m * 3) return Status::Unsupported;
    if (h->DataSamplingRate.values == nullptr || h->DataSamplingRate.elements < 1) return Status::Unsupported;
    const double rate = h->DataSamplingRate.values[0];
    if (!(rate >= 8000.0 && rate <= 384000.0)) return Status::Unsupported;

    // Data.Delay: atraso (em amostras) guardado à parte da IR, por ouvido
    // (I x R) ou por direção e ouvido (M x R). Vira zeros no começo da IR.
    auto delayOf = [&](std::size_t dir, std::size_t ear) -> std::size_t {
        const MYSOFA_ARRAY& d = h->DataDelay;
        if (d.values == nullptr) return 0;
        double v = 0.0;
        if (d.elements == r) v = d.values[ear];
        else if (d.elements == m * r) v = d.values[dir * r + ear];
        if (!std::isfinite(v) || v <= 0.0) return 0;
        return std::min<std::size_t>(static_cast<std::size_t>(std::lround(v)), surround::kMaxHrirLength);
    };
    std::size_t maxDelay = 0;
    for (std::size_t i = 0; i < m; ++i) {
        for (std::size_t e = 0; e < r; ++e) maxDelay = std::max(maxDelay, delayOf(i, e));
    }
    const std::size_t len = std::min(n + maxDelay, surround::kMaxHrirLength);

    try {
        out.sampleRate = rate;
        out.length = len;
        out.azimuth.resize(m);
        out.elevation.resize(m);
        out.distance.resize(m);
        out.left.assign(m * len, 0.0f);
        out.right.assign(m * len, 0.0f);
        double dMin = 0.0, dMax = 0.0;
        for (std::size_t i = 0; i < m; ++i) {
            const float* p = h->SourcePosition.values + 3 * i;
            out.azimuth[i] = p[0];
            out.elevation[i] = p[1];
            out.distance[i] = p[2];
            dMin = i == 0 ? p[2] : std::min<double>(dMin, p[2]);
            dMax = i == 0 ? p[2] : std::max<double>(dMax, p[2]);
            for (std::size_t e = 0; e < 2; ++e) {
                const float* src = h->DataIR.values + (i * r + e) * n;
                float* dst = (e == 0 ? out.left.data() : out.right.data()) + i * len;
                const std::size_t start = delayOf(i, e);
                for (std::size_t k = 0; k < n && start + k < len; ++k) dst[start + k] = src[k];
            }
        }
        if (info) {
            info->directions = m;
            info->length = len;
            info->sampleRate = rate;
            info->minDistance = dMin;
            info->maxDistance = dMax;
            info->conventionsOk = conventionsOk;
        }
    } catch (const std::bad_alloc&) {
        out = HrtfSet{};
        return Status::NoMemory;
    }
    return Status::Ok;
}

}  // namespace sofa
}  // namespace resonare
