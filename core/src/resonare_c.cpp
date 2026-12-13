#include "resonare/resonare.h"

#include <array>
#include <new>

#include "resonare/engine.hpp"

struct resonare_engine {
    resonare::Engine engine;
};

extern "C" {

resonare_engine* resonare_create(double sample_rate, size_t channels) {
    if (sample_rate <= 0.0 || channels == 0 || channels > resonare::Engine::kMaxChannels) {
        return nullptr;
    }
    return new (std::nothrow) resonare_engine{resonare::Engine(sample_rate, channels)};
}

void resonare_destroy(resonare_engine* e) { delete e; }

void resonare_set_enabled(resonare_engine* e, int enabled) {
    if (e) e->engine.setEnabled(enabled != 0);
}

void resonare_set_preamp_db(resonare_engine* e, double db) {
    if (e) e->engine.setPreampDb(db);
}

void resonare_set_bands(resonare_engine* e, const resonare_band* bands, size_t count) {
    if (!e || (count > 0 && !bands)) return;
    // Sem alocação: no máximo kMaxBands, numa array na pilha.
    std::array<resonare::BiquadParams, resonare::Engine::kMaxBands> params{};
    if (count > params.size()) count = params.size();
    for (size_t i = 0; i < count; ++i) {
        resonare::BiquadParams p;
        const int t = bands[i].type;
        p.type = (t >= RESONARE_FILTER_PEAKING && t <= RESONARE_FILTER_HIGH_PASS)
                     ? static_cast<resonare::FilterType>(t)
                     : resonare::FilterType::Peaking;
        p.frequencyHz = bands[i].frequency_hz;
        p.gainDb = bands[i].gain_db;
        p.q = bands[i].q;
        params[i] = p;
    }
    e->engine.setBands(params.data(), count);
}

void resonare_set_smoothing_ms(resonare_engine* e, double ms) {
    if (e) e->engine.setSmoothingMs(ms);
}

void resonare_set_bass(resonare_engine* e, int enabled, double gain_db, double frequency_hz, int dynamic) {
    if (!e) return;
    resonare::BassParams p;
    p.enabled = enabled != 0;
    p.gainDb = gain_db;
    p.frequencyHz = frequency_hz;
    p.dynamic = dynamic != 0;
    e->engine.setBass(p);
}

void resonare_set_limiter(resonare_engine* e, int enabled, double drive_db, double ceiling_db, double release_ms) {
    if (!e) return;
    resonare::LimiterParams p;
    p.enabled = enabled != 0;
    p.driveDb = drive_db;
    p.ceilingDb = ceiling_db;
    p.releaseMs = release_ms;
    e->engine.setLimiter(p);
}

float resonare_limiter_reduction_db(const resonare_engine* e) { return e ? e->engine.limiterGainReductionDb() : 0.0f; }

size_t resonare_latency_frames(const resonare_engine* e) { return e ? e->engine.latencyFrames() : 0; }

void resonare_process(resonare_engine* e, float* interleaved, size_t frames) {
    if (e) e->engine.process(interleaved, frames);
}

void resonare_reset(resonare_engine* e) {
    if (e) e->engine.reset();
}

const char* resonare_version(void) { return "0.3.0"; }

}  // extern "C"
