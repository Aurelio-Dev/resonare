#include "resonare/resonare.h"

#include <new>
#include <vector>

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
    std::vector<resonare::BiquadParams> params;
    params.reserve(count);
    for (size_t i = 0; i < count; ++i) {
        resonare::BiquadParams p;
        const int t = bands[i].type;
        p.type = (t >= RESONARE_FILTER_PEAKING && t <= RESONARE_FILTER_HIGH_PASS)
                     ? static_cast<resonare::FilterType>(t)
                     : resonare::FilterType::Peaking;
        p.frequencyHz = bands[i].frequency_hz;
        p.gainDb = bands[i].gain_db;
        p.q = bands[i].q;
        params.push_back(p);
    }
    e->engine.setBands(params);
}

void resonare_process(resonare_engine* e, float* interleaved, size_t frames) {
    if (e) e->engine.process(interleaved, frames);
}

void resonare_reset(resonare_engine* e) {
    if (e) e->engine.reset();
}

const char* resonare_version(void) { return "0.1.0"; }

}  // extern "C"
