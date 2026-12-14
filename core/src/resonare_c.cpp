#include "resonare/resonare.h"

#include <algorithm>
#include <array>
#include <new>

#include "resonare/engine.hpp"

static_assert(RESONARE_COMPRESSOR_BANDS == resonare::MultibandCompressor::kBands, "bandas do compressor");
static_assert(RESONARE_DYNAMIC_EQ_MAX_BANDS == resonare::DynamicEq::kMaxBands, "bandas do EQ dinâmico");
static_assert(RESONARE_SPATIAL_EQ_MAX_BANDS == resonare::SpatialEq::kMaxBands, "bandas do EQ espacial");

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
        p.channelMask = bands[i].channel_mask;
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

void resonare_set_clarity(resonare_engine* e, int enabled, int mode, double gain_db, double frequency_hz) {
    if (!e) return;
    resonare::ClarityParams p;
    p.enabled = enabled != 0;
    p.mode = (mode >= 0 && mode <= 2) ? static_cast<resonare::ClarityMode>(mode) : resonare::ClarityMode::Natural;
    p.gainDb = gain_db;
    p.frequencyHz = frequency_hz;
    e->engine.setClarity(p);
}

void resonare_set_speaker(resonare_engine* e, int enabled, double cutoff_hz, double virtual_bass, int protect) {
    if (!e) return;
    resonare::SpeakerParams p;
    p.enabled = enabled != 0;
    p.cutoffHz = cutoff_hz;
    p.virtualBass = virtual_bass;
    p.protect = protect != 0;
    e->engine.setSpeaker(p);
}

void resonare_set_output(resonare_engine* e, double gain_db, double balance) {
    if (!e) return;
    resonare::OutputParams p;
    p.gainDb = gain_db;
    p.balance = balance;
    e->engine.setOutput(p);
}

float resonare_speaker_protection_db(const resonare_engine* e) { return e ? e->engine.speakerProtectionDb() : 0.0f; }

void resonare_set_limiter(resonare_engine* e, int enabled, double drive_db, double ceiling_db, double release_ms) {
    if (!e) return;
    resonare::LimiterParams p;
    p.enabled = enabled != 0;
    p.driveDb = drive_db;
    p.ceilingDb = ceiling_db;
    p.releaseMs = release_ms;
    e->engine.setLimiter(p);
}

void resonare_set_crossfeed(resonare_engine* e, int enabled, double cutoff_hz, double feed_db) {
    if (!e) return;
    resonare::CrossfeedParams p;
    p.enabled = enabled != 0;
    p.cutoffHz = cutoff_hz;
    p.feedDb = feed_db;
    e->engine.setCrossfeed(p);
}

void resonare_set_leveler(resonare_engine* e, int enabled, double target_db, double max_gain_db,
                          double speed_db_per_s, int window) {
    if (!e) return;
    resonare::LevelerParams p;
    p.enabled = enabled != 0;
    p.targetDb = target_db;
    p.maxGainDb = max_gain_db;
    p.speedDbPerS = speed_db_per_s;
    p.window = window == 0 ? resonare::LevelerWindow::Momentary : resonare::LevelerWindow::ShortTerm;
    e->engine.setLeveler(p);
}

float resonare_leveler_loudness_lufs(const resonare_engine* e) {
    return e ? e->engine.levelerLoudnessLufs() : -70.0f;
}

void resonare_set_dialogue(resonare_engine* e, int enabled, double amount, double background, int adaptive) {
    if (!e) return;
    resonare::DialogueParams p;
    p.enabled = enabled != 0;
    p.amount = amount;
    p.background = background;
    p.adaptive = adaptive != 0;
    e->engine.setDialogue(p);
}

float resonare_dialogue_activity(const resonare_engine* e) { return e ? e->engine.dialogueActivity() : 0.0f; }

void resonare_set_game_mode(resonare_engine* e, int enabled, double footsteps, double boom, double quiet,
                            double spatial) {
    if (!e) return;
    resonare::GameModeParams p;
    p.enabled = enabled != 0;
    p.footsteps = footsteps;
    p.boom = boom;
    p.quiet = quiet;
    p.spatial = spatial;
    e->engine.setGameMode(p);
}

float resonare_game_mode_db(const resonare_engine* e, int which) {
    if (!e) return 0.0f;
    switch (which) {
        case 0: return e->engine.gameFootstepDb();
        case 1: return e->engine.gameBoomDb();
        case 2: return e->engine.gameQuietDb();
        default: return 0.0f;
    }
}

void resonare_set_compressor(resonare_engine* e, int enabled, double low_crossover_hz, double high_crossover_hz,
                             double attack_ms, double release_ms, const resonare_compressor_band* bands) {
    if (!e) return;
    resonare::CompressorParams p;
    p.enabled = enabled != 0 && bands != nullptr;
    p.lowCrossoverHz = low_crossover_hz;
    p.highCrossoverHz = high_crossover_hz;
    p.attackMs = attack_ms;
    p.releaseMs = release_ms;
    for (size_t b = 0; bands && b < RESONARE_COMPRESSOR_BANDS; ++b) {
        p.bands[b].thresholdDb = bands[b].threshold_db;
        p.bands[b].ratio = bands[b].ratio;
        p.bands[b].gainDb = bands[b].gain_db;
    }
    e->engine.setCompressor(p);
}

void resonare_set_convolver(resonare_engine* e, int enabled, double mix, double gain_db, double cross_channel) {
    if (!e) return;
    resonare::ConvolverParams p;
    p.enabled = enabled != 0;
    p.mix = mix;
    p.gainDb = gain_db;
    p.crossChannel = cross_channel;
    e->engine.setConvolver(p);
}

int resonare_set_convolver_impulse(resonare_engine* e, const float* interleaved, size_t frames, size_t channels,
                                   double sample_rate) {
    if (!e) return static_cast<int>(resonare::ImpulseStatus::Invalid);
    return static_cast<int>(e->engine.setConvolverImpulse(interleaved, frames, channels, sample_rate));
}

size_t resonare_convolver_length(const resonare_engine* e) { return e ? e->engine.convolverLength() : 0; }

void resonare_set_surround(resonare_engine* e, int enabled, double mix, double gain_db) {
    if (!e) return;
    resonare::SurroundParams p;
    p.enabled = enabled != 0;
    p.mix = mix;
    p.gainDb = gain_db;
    e->engine.setSurround(p);
}

int resonare_set_surround_design(resonare_engine* e, int source, double angle_deg, double distance_m,
                                 double room_size, double reverb) {
    if (!e) return static_cast<int>(resonare::ImpulseStatus::Invalid);
    resonare::SurroundDesign d;
    d.source = source == 1 ? resonare::SurroundSource::Hrtf : resonare::SurroundSource::HeadModel;
    d.angleDeg = angle_deg;
    d.distanceM = distance_m;
    d.roomSize = room_size;
    d.reverb = reverb;
    return static_cast<int>(e->engine.setSurroundDesign(d));
}

int resonare_set_surround_hrtf(resonare_engine* e, const float* positions, const float* left, const float* right,
                               size_t count, size_t length, double sample_rate) {
    if (!e) return static_cast<int>(resonare::ImpulseStatus::Invalid);
    if (count == 0 || positions == nullptr || left == nullptr || right == nullptr) {
        return static_cast<int>(e->engine.setSurroundHrtf(nullptr));
    }
    try {
        resonare::HrtfSet set;
        set.sampleRate = sample_rate;
        set.length = length;
        set.azimuth.resize(count);
        set.elevation.resize(count);
        set.distance.resize(count);
        for (size_t i = 0; i < count; ++i) {
            set.azimuth[i] = positions[3 * i];
            set.elevation[i] = positions[3 * i + 1];
            set.distance[i] = positions[3 * i + 2];
        }
        set.left.assign(left, left + count * length);
        set.right.assign(right, right + count * length);
        return static_cast<int>(e->engine.setSurroundHrtf(&set));
    } catch (const std::bad_alloc&) {
        return static_cast<int>(resonare::ImpulseStatus::NoMemory);
    }
}

size_t resonare_surround_length(const resonare_engine* e) { return e ? e->engine.surroundLength() : 0; }

void resonare_set_stereo_image(resonare_engine* e, int enabled, double low_width, double mid_width,
                               double high_width, double low_crossover_hz, double high_crossover_hz) {
    if (!e) return;
    resonare::StereoImageParams p;
    p.enabled = enabled != 0;
    p.lowWidth = low_width;
    p.midWidth = mid_width;
    p.highWidth = high_width;
    p.lowCrossoverHz = low_crossover_hz;
    p.highCrossoverHz = high_crossover_hz;
    e->engine.setStereoImage(p);
}

float resonare_stereo_correlation(const resonare_engine* e) { return e ? e->engine.stereoCorrelation() : 1.0f; }

void resonare_set_psycho_bass(resonare_engine* e, int enabled, double cutoff_hz, double intensity, int harmonics,
                              double original_level) {
    if (!e) return;
    resonare::PsychoBassParams p;
    p.enabled = enabled != 0;
    p.cutoffHz = cutoff_hz;
    p.intensity = intensity;
    p.harmonics = harmonics;
    p.originalLevel = original_level;
    e->engine.setPsychoBass(p);
}

void resonare_set_tube(resonare_engine* e, int enabled, double drive, int character, double mix, double bias,
                       double tone_db, int auto_gain) {
    if (!e) return;
    resonare::TubeParams p;
    p.enabled = enabled != 0;
    p.drive = drive;
    p.character = (character >= 0 && character <= 3) ? static_cast<resonare::TubeCharacter>(character)
                                                     : resonare::TubeCharacter::Warm;
    p.mix = mix;
    p.bias = bias;
    p.toneDb = tone_db;
    p.autoGain = auto_gain != 0;
    e->engine.setTube(p);
}

float resonare_tube_input_peak(const resonare_engine* e) { return e ? e->engine.tubeInputPeak() : 0.0f; }

void resonare_tube_harmonics(const resonare_engine* e, double amplitude, float* out) {
    if (!out) return;
    resonare::TubeParams p;
    if (e) p = e->engine.params().tube;
    const auto h = resonare::TubeSimulator::harmonicsDb(p, amplitude);
    for (size_t i = 0; i < h.size(); ++i) out[i] = static_cast<float>(h[i]);
}

void resonare_set_tube_dual(resonare_engine* e, double density, double air) {
    if (!e) return;
    resonare::TubeParams p = e->engine.params().tube;
    p.density = density;
    p.air = air;
    e->engine.setTube(p);
}

void resonare_set_tape(resonare_engine* e, int enabled, double drive, int speed, double mix, double bump,
                       double treble, double wow, double hiss, int auto_gain) {
    if (!e) return;
    resonare::TapeParams p;
    p.enabled = enabled != 0;
    p.drive = drive;
    p.speed = (speed >= 0 && speed <= 2) ? static_cast<resonare::TapeSpeed>(speed) : resonare::TapeSpeed::Medium;
    p.mix = mix;
    p.bump = bump;
    p.treble = treble;
    p.wow = wow;
    p.hiss = hiss;
    p.autoGain = auto_gain != 0;
    e->engine.setTape(p);
}

float resonare_tape_input_peak(const resonare_engine* e) { return e ? e->engine.tapeInputPeak() : 0.0f; }

void resonare_tape_meter(const resonare_engine* e, double amplitude, float* out) {
    if (!out) return;
    resonare::TapeParams p;
    if (e) p = e->engine.params().tape;
    const auto m = resonare::TapeMachine::meter(p, amplitude);
    out[0] = static_cast<float>(m.compressionDb);
    out[1] = static_cast<float>(m.harmonicsDb);
}

void resonare_set_eq_saturation(resonare_engine* e, int enabled, const resonare_saturation_band* bands, size_t count,
                                double dose, double mix, int auto_gain, int oversampling, double character,
                                int before_gain) {
    if (!e) return;
    resonare::EqSaturationParams p;
    p.enabled = enabled != 0;
    p.bandCount = bands ? std::min(count, resonare::EqSaturation::kMaxBands) : 0;
    for (size_t i = 0; i < p.bandCount; ++i) {
        const auto& b = bands[i];
        auto& o = p.bands[i];
        o.type = (b.type >= 0 && b.type <= 4) ? static_cast<resonare::FilterType>(b.type) : resonare::FilterType::Peaking;
        o.frequencyHz = b.frequency_hz;
        o.q = b.q;
        o.gainDb = b.gain_db;
        o.amount = b.amount;
        o.kind = b.kind == 1 ? resonare::SaturationKind::Tape : resonare::SaturationKind::Tube;
    }
    p.dose = dose;
    p.mix = mix;
    p.autoGain = auto_gain != 0;
    p.oversampling = oversampling == 4 ? 4 : 2;
    p.character = character;
    p.beforeGain = before_gain != 0;
    e->engine.setEqSaturation(p);
}

float resonare_eq_saturation_db(const resonare_engine* e, size_t band) {
    return e ? e->engine.eqSaturationDb(band) : -100.0f;
}

void resonare_set_spectrum_extension(resonare_engine* e, int enabled, int auto_start, double start_hz,
                                     double intensity, int harmonics, double smooth) {
    if (!e) return;
    resonare::SpectrumExtensionParams p;
    p.enabled = enabled != 0;
    p.autoStart = auto_start != 0;
    p.startHz = start_hz;
    p.intensity = intensity;
    p.harmonics = harmonics;
    p.smooth = smooth;
    e->engine.setSpectrumExtension(p);
}

float resonare_spectrum_cutoff_hz(const resonare_engine* e) { return e ? e->engine.spectrumCutoffHz() : 0.0f; }

float resonare_spectrum_start_hz(const resonare_engine* e) { return e ? e->engine.spectrumStartHz() : 0.0f; }

void resonare_set_fet_compressor(resonare_engine* e, const resonare_fet_compressor* f) {
    if (!e || !f) return;
    resonare::FetCompressorParams p;
    p.enabled = f->enabled != 0;
    p.thresholdDb = f->threshold_db;
    p.ratio = f->ratio;
    p.allButtons = f->all_buttons != 0;
    p.kneeDb = f->knee_db;
    p.autoKnee = f->auto_knee != 0;
    p.attackMs = f->attack_ms;
    p.autoAttack = f->auto_attack != 0;
    p.releaseMs = f->release_ms;
    p.autoRelease = f->auto_release != 0;
    p.makeupDb = f->makeup_db;
    p.autoGain = f->auto_gain != 0;
    p.detection = (f->detection >= 0 && f->detection <= 2) ? static_cast<resonare::FetDetection>(f->detection)
                                                           : resonare::FetDetection::Balanced;
    p.noClip = f->no_clip != 0;
    p.mix = f->mix;
    e->engine.setFetCompressor(p);
}

float resonare_fet_reduction_db(const resonare_engine* e) { return e ? e->engine.fetReductionDb() : 0.0f; }
float resonare_fet_input_db(const resonare_engine* e) { return e ? e->engine.fetInputDb() : -100.0f; }
float resonare_fet_output_db(const resonare_engine* e) { return e ? e->engine.fetOutputDb() : -100.0f; }

void resonare_set_reverb(resonare_engine* e, int enabled, double room_size, double amount, double damping,
                         double width, double pre_delay_ms, double dry, double low_cut_hz, double high_cut_hz) {
    if (!e) return;
    resonare::ReverbParams p;
    p.enabled = enabled != 0;
    p.roomSize = room_size;
    p.amount = amount;
    p.damping = damping;
    p.width = width;
    p.preDelayMs = pre_delay_ms;
    p.dry = dry;
    p.lowCutHz = low_cut_hz;
    p.highCutHz = high_cut_hz;
    e->engine.setReverb(p);
}

void resonare_set_spatial_eq(resonare_engine* e, int enabled, const resonare_spatial_band* bands, size_t count) {
    if (!e || (count > 0 && !bands)) return;
    resonare::SpatialEqParams p;
    p.enabled = enabled != 0;
    p.bandCount = count < p.bands.size() ? count : p.bands.size();
    for (size_t i = 0; i < p.bandCount; ++i) {
        const resonare_spatial_band& b = bands[i];
        resonare::SpatialBand d;
        d.enabled = b.enabled != 0;
        d.frequencyHz = b.frequency_hz;
        d.q = b.q;
        d.gainDb = b.gain_db;
        d.depth = b.depth;
        p.bands[i] = d;
    }
    e->engine.setSpatialEq(p);
}

int resonare_set_spatial_room(resonare_engine* e, int room) {
    if (!e) return static_cast<int>(resonare::ImpulseStatus::Invalid);
    const int r = room < 0 ? 0 : (room > 2 ? 2 : room);
    return static_cast<int>(e->engine.setSpatialRoom(static_cast<resonare::SpatialRoom>(r)));
}

void resonare_set_dynamic_eq(resonare_engine* e, int enabled, const resonare_dynamic_band* bands, size_t count) {
    if (!e || (count > 0 && !bands)) return;
    resonare::DynamicEqParams p;
    p.enabled = enabled != 0;
    p.bandCount = count < p.bands.size() ? count : p.bands.size();
    for (size_t i = 0; i < p.bandCount; ++i) {
        const resonare_dynamic_band& b = bands[i];
        resonare::DynamicBand d;
        d.enabled = b.enabled != 0;
        d.type = (b.type >= 0 && b.type <= 2) ? static_cast<resonare::DynamicBandType>(b.type)
                                              : resonare::DynamicBandType::Peak;
        d.frequencyHz = b.frequency_hz;
        d.q = b.q;
        d.thresholdDb = b.threshold_db;
        d.rangeDb = b.range_db;
        d.attackMs = b.attack_ms;
        d.releaseMs = b.release_ms;
        d.below = b.below != 0;
        p.bands[i] = d;
    }
    e->engine.setDynamicEq(p);
}

float resonare_dynamic_eq_gain_db(const resonare_engine* e, size_t band) {
    return e ? e->engine.dynamicEqGainDb(band) : 0.0f;
}

float resonare_leveler_gain_db(const resonare_engine* e) { return e ? e->engine.levelerGainDb() : 0.0f; }

float resonare_compressor_reduction_db(const resonare_engine* e, size_t band) {
    return e ? e->engine.compressorReductionDb(band) : 0.0f;
}

float resonare_limiter_reduction_db(const resonare_engine* e) { return e ? e->engine.limiterGainReductionDb() : 0.0f; }

size_t resonare_latency_frames(const resonare_engine* e) { return e ? e->engine.latencyFrames() : 0; }

void resonare_process(resonare_engine* e, float* interleaved, size_t frames) {
    if (e) e->engine.process(interleaved, frames);
}

void resonare_reset(resonare_engine* e) {
    if (e) e->engine.reset();
}

const char* resonare_version(void) { return "0.15.0"; }

}  // extern "C"
