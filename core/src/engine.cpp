#include "resonare/engine.hpp"

#include <algorithm>
#include <cmath>

namespace resonare {

namespace {

double dbToGain(double db) { return std::pow(10.0, db / 20.0); }

// Interpolação dos parâmetros de uma banda: ganho em dB (linear), frequência e Q
// em escala logarítmica, que é como o ouvido percebe. Cada passo intermediário
// é um biquad válido e estável, ao contrário de interpolar os coeficientes.
BiquadParams lerpParams(const BiquadParams& a, const BiquadParams& b, double t) {
    BiquadParams p = b;
    p.gainDb = a.gainDb + (b.gainDb - a.gainDb) * t;
    const double fa = std::max(a.frequencyHz, 1.0), fb = std::max(b.frequencyHz, 1.0);
    p.frequencyHz = fa * std::pow(fb / fa, t);
    const double qa = std::max(a.q, 0.01), qb = std::max(b.q, 0.01);
    p.q = qa * std::pow(qb / qa, t);
    return p;
}

// O surround roda num ConvolverStage: sem cross-channel (a IR de 4 caminhos já
// mistura os lados).
ConvolverParams surroundStage(const SurroundParams& s) {
    ConvolverParams c;
    c.enabled = s.enabled;
    c.mix = s.mix;
    c.gainDb = std::clamp(s.gainDb, -12.0, 12.0);
    c.crossChannel = 0.0;
    return c;
}

bool sameParams(const BiquadParams& a, const BiquadParams& b) {
    return a.type == b.type && a.frequencyHz == b.frequencyHz && a.gainDb == b.gainDb && a.q == b.q;
}

}  // namespace

void Engine::Bank::resetState() {
    for (auto& channel : state) {
        for (auto& s : channel) s.reset();
    }
}

Engine::Engine(double sampleRate, std::size_t channels)
    : sampleRate_(sampleRate), channels_(std::min(channels, kMaxChannels)) {
    preamp_.snap(1.0);
    wet_.snap(1.0);
    crossfade_.snap(1.0);
    dynamicEq_.prepare(sampleRate_, channels_);
    bass_.prepare(sampleRate_, channels_);
    psychoBass_.prepare(sampleRate_, channels_);
    clarity_.prepare(sampleRate_, channels_);
    spectrumExtension_.prepare(sampleRate_, channels_);
    tube_.prepare(sampleRate_, channels_);
    tape_.prepare(sampleRate_, channels_);
    eqSaturation_.prepare(sampleRate_, channels_);
    for (auto& r : eqSaturationDb_) r.store(-100.0f, std::memory_order_relaxed);
    dialogue_.prepare(sampleRate_, channels_);
    gameMode_.prepare(sampleRate_, channels_);
    stereoImage_.prepare(sampleRate_, channels_);
    spatialEq_.prepare(sampleRate_, channels_);
    convolver_.prepare(sampleRate_, channels_);
    surround_.prepare(sampleRate_, channels_);
    speaker_.prepare(sampleRate_, channels_);
    for (auto& g : outGain_) g.snap(1.0);
    reverb_.prepare(sampleRate_, channels_);
    crossfeed_.prepare(sampleRate_, channels_);
    leveler_.prepare(sampleRate_, channels_);
    fet_.prepare(sampleRate_, channels_);
    compressor_.prepare(sampleRate_, channels_);
    for (auto& r : compressorReductionDb_) r.store(0.0f, std::memory_order_relaxed);
    // MSVC (C++17) não zera arrays de std::atomic: zerar à mão.
    for (auto& r : dynamicEqGainDb_) r.store(0.0f, std::memory_order_relaxed);
    corrCoeff_ = 1.0 - std::exp(-1.0 / (0.3 * sampleRate_));
    limiter_.prepare(sampleRate_, channels_);
}

// ---------------------------------------------------------------------------
// Thread de controle

void Engine::publishLocked() {
    exchange_.writeBuffer() = control_;
    exchange_.publish();
}

void Engine::setParams(const EngineParams& params) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_ = params;
    control_.bandCount = std::min(control_.bandCount, kMaxBands);
    control_.dynamicEq.bandCount = std::min(control_.dynamicEq.bandCount, DynamicEq::kMaxBands);
    control_.spatialEq.bandCount = std::min(control_.spatialEq.bandCount, SpatialEq::kMaxBands);
    convolver_.collectGarbage();
    surround_.collectGarbage();
    spatialEq_.collectGarbage();
    publishLocked();
}

EngineParams Engine::params() const {
    std::lock_guard<std::mutex> lock(controlMutex_);
    return control_;
}

void Engine::setPreampDb(double db) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.preampDb = db;
    publishLocked();
}

void Engine::setBands(const BiquadParams* bands, std::size_t count) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.bandCount = (bands == nullptr) ? 0 : std::min(count, kMaxBands);
    for (std::size_t b = 0; b < control_.bandCount; ++b) control_.bands[b] = bands[b];
    publishLocked();
}

void Engine::setEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.enabled = enabled;
    publishLocked();
}

void Engine::setSmoothingMs(double ms) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.smoothingMs = ms;
    publishLocked();
}

void Engine::setBass(const BassParams& bass) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.bass = bass;
    publishLocked();
}

void Engine::setPsychoBass(const PsychoBassParams& psychoBass) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.psychoBass = psychoBass;
    publishLocked();
}

void Engine::setDynamicEq(const DynamicEqParams& dynamicEq) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.dynamicEq = dynamicEq;
    control_.dynamicEq.bandCount = std::min(control_.dynamicEq.bandCount, DynamicEq::kMaxBands);
    publishLocked();
}

void Engine::setStereoImage(const StereoImageParams& stereoImage) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.stereoImage = stereoImage;
    publishLocked();
}

void Engine::setClarity(const ClarityParams& clarity) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.clarity = clarity;
    publishLocked();
}

void Engine::setSpectrumExtension(const SpectrumExtensionParams& spectrumExtension) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.spectrumExtension = spectrumExtension;
    publishLocked();
}

void Engine::setTube(const TubeParams& tube) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.tube = tube;
    publishLocked();
}

void Engine::setTape(const TapeParams& tape) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.tape = tape;
    publishLocked();
}

void Engine::setEqSaturation(const EqSaturationParams& eqSaturation) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.eqSaturation = eqSaturation;
    publishLocked();
}

void Engine::setReverb(const ReverbParams& reverb) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.reverb = reverb;
    publishLocked();
}

void Engine::setFetCompressor(const FetCompressorParams& fetCompressor) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.fetCompressor = fetCompressor;
    publishLocked();
}

void Engine::setDialogue(const DialogueParams& dialogue) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.dialogue = dialogue;
    publishLocked();
}

void Engine::setGameMode(const GameModeParams& gameMode) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.gameMode = gameMode;
    publishLocked();
}

void Engine::setSpeaker(const SpeakerParams& speaker) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.speaker = speaker;
    publishLocked();
}

void Engine::setOutput(const OutputParams& output) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.output = output;
    publishLocked();
}

void Engine::setCrossfeed(const CrossfeedParams& crossfeed) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.crossfeed = crossfeed;
    publishLocked();
}

void Engine::setLeveler(const LevelerParams& leveler) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.leveler = leveler;
    publishLocked();
}

void Engine::setCompressor(const CompressorParams& compressor) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.compressor = compressor;
    publishLocked();
}

void Engine::setLimiter(const LimiterParams& limiter) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.limiter = limiter;
    publishLocked();
}

void Engine::setConvolver(const ConvolverParams& convolver) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.convolver = convolver;
    convolver_.collectGarbage();
    publishLocked();
}

void Engine::setSpatialEq(const SpatialEqParams& spatialEq) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.spatialEq = spatialEq;
    control_.spatialEq.bandCount = std::min(control_.spatialEq.bandCount, SpatialEq::kMaxBands);
    spatialEq_.collectGarbage();
    publishLocked();
}

ImpulseStatus Engine::setSpatialRoom(SpatialRoom room) {
    std::lock_guard<std::mutex> lock(spatialRoomMutex_);
    if (spatialRoomSet_ && room == spatialRoom_) return ImpulseStatus::Ok;
    const ImpulseStatus st = spatialEq_.setRoom(room);
    if (st == ImpulseStatus::Ok) {
        spatialRoom_ = room;
        spatialRoomSet_ = true;
    }
    return st;
}

void Engine::setSurround(const SurroundParams& surround) {
    std::lock_guard<std::mutex> lock(controlMutex_);
    control_.surround = surround;
    surround_.collectGarbage();
    publishLocked();
}

ImpulseStatus Engine::rebuildSurroundLocked() {
    std::vector<float> ir;
    std::size_t frames = 0;
    double makeup = 1.0;
    const ImpulseStatus st = surround::buildImpulse(design_, hrtf_.get(), sampleRate_, ir, frames, &makeup);
    if (st == ImpulseStatus::NoHrtf) {
        // Sem HRTF: deixa o som passar como está até chegar uma.
        surround_.setImpulse(nullptr, 0, 4, sampleRate_);
        designBuilt_ = false;
        return st;
    }
    if (st != ImpulseStatus::Ok) return st;
    const ImpulseStatus set = surround_.setImpulse(ir.data(), frames, 4, sampleRate_, makeup);
    designBuilt_ = set == ImpulseStatus::Ok;
    return set;
}

ImpulseStatus Engine::setSurroundDesign(const SurroundDesign& design) {
    std::lock_guard<std::mutex> lock(surroundMutex_);
    if (designSet_ && designBuilt_ && design == design_) return ImpulseStatus::Ok;
    design_ = design;
    designSet_ = true;
    return rebuildSurroundLocked();
}

ImpulseStatus Engine::setSurroundHrtf(const HrtfSet* hrtf) {
    std::lock_guard<std::mutex> lock(surroundMutex_);
    if (hrtf == nullptr) {
        hrtf_.reset();
    } else {
        try {
            auto copy = std::make_unique<HrtfSet>(*hrtf);
            if (!surround::prepareHrtf(*copy)) return ImpulseStatus::Invalid;
            hrtf_ = std::move(copy);
        } catch (const std::bad_alloc&) {
            return ImpulseStatus::NoMemory;
        }
    }
    if (designSet_ && design_.source == SurroundSource::Hrtf) return rebuildSurroundLocked();
    return ImpulseStatus::Ok;
}

ImpulseStatus Engine::setConvolverImpulse(const float* interleaved, std::size_t frames, std::size_t irChannels,
                                          double irSampleRate) {
    // Sem o mutex: preparar uma IR longa leva alguns ms e não pode travar a
    // interface (os outros set*). A entrega ao áudio é por ponteiro atômico.
    return convolver_.setImpulse(interleaved, frames, irChannels, irSampleRate);
}

// ---------------------------------------------------------------------------
// Thread de áudio

std::size_t Engine::smoothingSamples() const {
    if (!(target_.smoothingMs > 0.0)) return 0;
    const double ms = std::min(target_.smoothingMs, 1000.0);
    return static_cast<std::size_t>(ms * sampleRate_ / 1000.0);
}

bool Engine::isStructuralChange(const Bank& bank) const {
    if (bank.count != target_.bandCount) return true;
    for (std::size_t b = 0; b < bank.count; ++b) {
        if (bank.to[b].type != target_.bands[b].type) return true;
        if (bank.to[b].channelMask != target_.bands[b].channelMask) return true;
    }
    return false;
}

void Engine::setBankInstant(Bank& bank, const EngineParams& p) {
    bank.count = p.bandCount;
    for (std::size_t b = 0; b < bank.count; ++b) {
        bank.from[b] = bank.to[b] = bank.current[b] = p.bands[b];
        bank.moving[b] = false;
        bank.coeffs[b] = BiquadCoeffs::design(p.bands[b], sampleRate_);
        bank.stepBand[b] = false;
    }
    bank.rampPos = bank.rampLen = 0;
    bank.stepping = false;
}

// Calcula os coeficientes do fim deste bloco de controle e o passo por amostra
// para chegar lá. O bloco seguinte parte exatamente de onde este terminou.
void Engine::advanceBankRamp(Bank& bank, std::size_t samples) {
    bank.stepping = false;
    if (!bank.ramping() || samples == 0) return;
    bank.rampPos = std::min(bank.rampPos + samples, bank.rampLen);
    const double t = static_cast<double>(bank.rampPos) / static_cast<double>(bank.rampLen);
    const bool done = bank.rampPos >= bank.rampLen;
    const double inv = 1.0 / static_cast<double>(samples);
    for (std::size_t b = 0; b < bank.count; ++b) {
        if (!bank.moving[b]) continue;
        bank.current[b] = done ? bank.to[b] : lerpParams(bank.from[b], bank.to[b], t);
        const BiquadCoeffs& end = bank.coeffEnd[b] = BiquadCoeffs::design(bank.current[b], sampleRate_);
        const BiquadCoeffs& c = bank.coeffs[b];
        bank.coeffStep[b] = {(end.b0 - c.b0) * inv, (end.b1 - c.b1) * inv, (end.b2 - c.b2) * inv,
                             (end.a1 - c.a1) * inv, (end.a2 - c.a2) * inv};
        bank.stepBand[b] = true;
        bank.stepping = true;
        if (done) bank.moving[b] = false;
    }
}

void Engine::stepCoeffs(Bank& bank) {
    for (std::size_t b = 0; b < bank.count; ++b) {
        if (!bank.stepBand[b]) continue;
        BiquadCoeffs& c = bank.coeffs[b];
        const BiquadCoeffs& d = bank.coeffStep[b];
        c.b0 += d.b0;
        c.b1 += d.b1;
        c.b2 += d.b2;
        c.a1 += d.a1;
        c.a2 += d.a2;
    }
}

// Volume e balanço viram um ganho por canal. Balanço para a direita abaixa a
// esquerda (e vice-versa) sem subir o outro lado: nunca passa do volume pedido.
void Engine::setOutputTarget(std::size_t rampSamples) {
    const double g = dbToGain(std::clamp(target_.output.gainDb, -30.0, 12.0));
    const double b = std::clamp(target_.output.balance, -1.0, 1.0);
    for (std::size_t ch = 0; ch < channels_; ++ch) {
        double side = 1.0;
        if (channels_ == 2) side = ch == 0 ? std::min(1.0, 1.0 - b) : std::min(1.0, 1.0 + b);
        outGain_[ch].moveTo(g * side, rampSamples);
    }
}

void Engine::applyTarget() {
    target_.bandCount = std::min(target_.bandCount, kMaxBands);
    const std::size_t n = primed_ ? smoothingSamples() : 0;
    Bank& bank = banks_[active_];

    // Religando depois de ficar totalmente desligado: o estado dos filtros está
    // velho. Começa do zero; a rampa de liga/desliga esconde o transiente.
    if (target_.enabled && wet_.current == 0.0 && !wet_.moving() && !crossfading_) {
        bank.resetState();
        dynamicEq_.reset();
        bass_.reset();
        psychoBass_.reset();
        clarity_.reset();
        spectrumExtension_.reset();
        tube_.reset();
        tape_.reset();
        eqSaturation_.reset();
        dialogue_.reset();
        gameMode_.reset();
        stereoImage_.reset();
        spatialEq_.reset();
        convolver_.reset();
        surround_.reset();
        reverb_.reset();
        crossfeed_.reset();
        leveler_.reset();
        fet_.reset();
        compressor_.reset();
        speaker_.reset();
    }

    preamp_.moveTo(dbToGain(target_.preampDb), n);
    wet_.moveTo(target_.enabled ? 1.0 : 0.0, n);
    dynamicEq_.setTarget(target_.dynamicEq, n);
    bass_.setTarget(target_.bass, n);
    psychoBass_.setTarget(target_.psychoBass, n);
    clarity_.setTarget(target_.clarity, n);
    spectrumExtension_.setTarget(target_.spectrumExtension, n);
    tube_.setTarget(target_.tube, n);
    tape_.setTarget(target_.tape, n);
    eqSaturation_.setTarget(target_.eqSaturation, n);
    dialogue_.setTarget(target_.dialogue, n);
    gameMode_.setTarget(target_.gameMode, n);
    stereoImage_.setTarget(target_.stereoImage, n);
    spatialEq_.setTarget(target_.spatialEq, n);
    convolver_.setTarget(target_.convolver, n);
    surround_.setTarget(surroundStage(target_.surround), n);
    reverb_.setTarget(target_.reverb, n);
    crossfeed_.setTarget(target_.crossfeed, n);
    leveler_.setTarget(target_.leveler, n);
    fet_.setTarget(target_.fetCompressor, n);
    compressor_.setTarget(target_.compressor, n);
    speaker_.setTarget(target_.speaker, n);
    setOutputTarget(n);
    limiter_.setTarget(target_.limiter, n);

    if (n == 0) {
        // Troca instantânea: antes do primeiro bloco ou com suavização desligada.
        crossfading_ = false;
        pendingStructural_ = false;
        crossfade_.snap(1.0);
        setBankInstant(bank, target_);
        return;
    }

    if (isStructuralChange(bank)) {
        if (crossfading_) {
            // Termina o crossfade atual e aplica a nova estrutura em seguida.
            pendingStructural_ = true;
            return;
        }
        // A cadeia nova começa com o estado da antiga (bom ponto de partida
        // quando as bandas mudam pouco) e entra em crossfade.
        const std::size_t next = 1 - active_;
        Bank& incoming = banks_[next];
        incoming.state = bank.state;
        setBankInstant(incoming, target_);
        active_ = next;
        crossfading_ = true;
        crossfade_.snap(0.0);
        crossfade_.moveTo(1.0, n);
        return;
    }

    // Mesma estrutura: cada banda anda dos valores atuais até os novos.
    bool anyMoving = false;
    for (std::size_t b = 0; b < bank.count; ++b) {
        const BiquadParams& want = target_.bands[b];
        bank.moving[b] = !sameParams(bank.current[b], want);
        bank.from[b] = bank.current[b];
        bank.to[b] = want;
        anyMoving = anyMoving || bank.moving[b];
    }
    bank.rampPos = 0;
    bank.rampLen = anyMoving ? n : 0;
}

void Engine::process(float* interleaved, std::size_t frames) {
    if (exchange_.consume()) {
        target_ = exchange_.readBuffer();
        applyTarget();
    }
    primed_ = true;
    if (interleaved == nullptr || frames == 0) return;
    const std::size_t nch = channels_;
    double y[kMaxChannels] = {};

    // Totalmente desligado e parado: passa o som original, só com o atraso
    // fixo do limitador (para ligar/desligar não pular no tempo).
    if (!crossfading_ && !wet_.moving() && wet_.current == 0.0) {
        Bank& bank = banks_[active_];
        if (bank.ramping()) setBankInstant(bank, target_);
        if (preamp_.moving()) preamp_.snap(preamp_.target);
        for (auto& og : outGain_) {
            if (og.moving()) og.snap(og.target);
        }
        for (std::size_t i = 0; i < frames; ++i) {
            float* frame = interleaved + i * nch;
            for (std::size_t ch = 0; ch < nch; ++ch) y[ch] = frame[ch];
            limiter_.tick(y, 0.0);
            for (std::size_t ch = 0; ch < nch; ++ch) frame[ch] = static_cast<float>(y[ch]);
        }
        limiter_.takeMinGain();
        measureCorrelation(interleaved, frames);
        publishMeters(true);
        return;
    }

    std::size_t done = 0;
    while (done < frames) {
        const std::size_t chunk = std::min(kControlBlock, frames - done);
        Bank& cur = banks_[active_];
        Bank& old = banks_[1 - active_];
        advanceBankRamp(cur, chunk);
        dynamicEq_.beginBlock(chunk);
        bass_.beginBlock(chunk);
        psychoBass_.beginBlock(chunk);
        clarity_.beginBlock(chunk);
        spectrumExtension_.beginBlock(chunk);
        stereoImage_.beginBlock(chunk);
        spatialEq_.beginBlock(chunk);
        convolver_.beginBlock();
        surround_.beginBlock();
        crossfeed_.beginBlock(chunk);
        compressor_.beginBlock(chunk);
        speaker_.beginBlock(chunk);
        const std::size_t curBands = cur.count;
        const std::size_t oldBands = old.count;

        for (std::size_t i = 0; i < chunk; ++i) {
            float* frame = interleaved + (done + i) * nch;
            const double g = preamp_.next();
            const double w = wet_.next();
            const double xf = crossfading_ ? crossfade_.next() : 1.0;
            if (cur.stepping) stepCoeffs(cur);
            for (std::size_t ch = 0; ch < nch; ++ch) {
                const double in = frame[ch] * g;
                double v = in;
                auto& st = cur.state[ch];
                for (std::size_t b = 0; b < curBands; ++b) {
                    if (cur.to[b].appliesTo(ch)) v = st[b].tick(cur.coeffs[b], v);
                }
                if (crossfading_) {
                    double vo = in;
                    auto& so = old.state[ch];
                    for (std::size_t b = 0; b < oldBands; ++b) {
                        if (old.to[b].appliesTo(ch)) vo = so[b].tick(old.coeffs[b], vo);
                    }
                    v = vo + (v - vo) * xf;
                }
                y[ch] = v;
            }
            eqSaturation_.tick(y);
            dynamicEq_.tick(y);
            bass_.tick(y);
            psychoBass_.tick(y);
            clarity_.tick(y);
            spectrumExtension_.tick(y);
            tube_.tick(y);
            tape_.tick(y);
            dialogue_.tick(y);
            gameMode_.tick(y);
            stereoImage_.tick(y);
            spatialEq_.tick(y);
            convolver_.tick(y);
            surround_.tick(y);
            reverb_.tick(y);
            crossfeed_.tick(y);
            leveler_.tick(y);
            fet_.tick(y);
            compressor_.tick(y);
            speaker_.tick(y);
            for (std::size_t ch = 0; ch < nch; ++ch) {
                const double x = frame[ch];
                y[ch] = x + (y[ch] * outGain_[ch].next() - x) * w;
            }
            limiter_.tick(y, w);
            for (std::size_t ch = 0; ch < nch; ++ch) frame[ch] = static_cast<float>(y[ch]);
        }
        dynamicEq_.endBlock();
        bass_.endBlock();
        psychoBass_.endBlock();
        clarity_.endBlock();
        spectrumExtension_.endBlock();
        stereoImage_.endBlock();
        spatialEq_.endBlock();
        crossfeed_.endBlock();
        compressor_.endBlock();
        speaker_.endBlock();
        done += chunk;
        if (cur.stepping) {
            // Corrige o arredondamento acumulado: termina no valor exato.
            for (std::size_t b = 0; b < curBands; ++b) {
                if (cur.stepBand[b]) cur.coeffs[b] = cur.coeffEnd[b];
                cur.stepBand[b] = false;
            }
            cur.stepping = false;
        }

        if (crossfading_ && !crossfade_.moving()) {
            crossfading_ = false;
            if (pendingStructural_) {
                pendingStructural_ = false;
                applyTarget();
            }
        }
    }
    measureCorrelation(interleaved, frames);
    publishMeters(false);
}

void Engine::measureCorrelation(const float* interleaved, std::size_t frames) {
    if (channels_ != 2) return;
    const double k = corrCoeff_;
    double lr = corrLR_, ll = corrLL_, rr = corrRR_;
    for (std::size_t i = 0; i < frames; ++i) {
        const double l = interleaved[2 * i], r = interleaved[2 * i + 1];
        lr += (l * r - lr) * k;
        ll += (l * l - ll) * k;
        rr += (r * r - rr) * k;
    }
    corrLR_ = lr;
    corrLL_ = ll;
    corrRR_ = rr;
}

void Engine::publishMeters(bool bypassed) {
    const double minGain = limiter_.takeMinGain();
    const auto comp = compressor_.takeReduction();
    const double tubePeak = tube_.takeInputPeak();
    const double tapePeak = tape_.takeInputPeak();
    const auto satLevels = eqSaturation_.takeLevels();
    const auto fet = fet_.takeMeters();
    auto toDb = [](double v) { return static_cast<float>(std::max(-100.0, 20.0 * std::log10(std::max(v, 1e-6)))); };
    // Correlação (nos dois casos: com o efeito desligado mede o som original).
    const double energy = std::sqrt(corrLL_ * corrRR_);
    const double corr = energy > 1e-9 ? std::clamp(corrLR_ / energy, -1.0, 1.0) : 1.0;
    correlation_.store(static_cast<float>(corr), std::memory_order_relaxed);
    if (bypassed) {
        for (auto& r : dynamicEqGainDb_) r.store(0.0f, std::memory_order_relaxed);
        gainReductionDb_.store(0.0f, std::memory_order_relaxed);
        levelerGainDb_.store(0.0f, std::memory_order_relaxed);
        levelerLoudness_.store(-70.0f, std::memory_order_relaxed);
        dialogueActivity_.store(0.0f, std::memory_order_relaxed);
        gameFootstepDb_.store(0.0f, std::memory_order_relaxed);
        gameBoomDb_.store(0.0f, std::memory_order_relaxed);
        gameQuietDb_.store(0.0f, std::memory_order_relaxed);
        speakerProtectionDb_.store(0.0f, std::memory_order_relaxed);
        for (auto& r : compressorReductionDb_) r.store(0.0f, std::memory_order_relaxed);
        tubeInputPeak_.store(0.0f, std::memory_order_relaxed);
        tapeInputPeak_.store(0.0f, std::memory_order_relaxed);
        for (auto& r : eqSaturationDb_) r.store(-100.0f, std::memory_order_relaxed);
        spectrumCutoffHz_.store(0.0f, std::memory_order_relaxed);
        spectrumStartHz_.store(0.0f, std::memory_order_relaxed);
        fetReductionDb_.store(0.0f, std::memory_order_relaxed);
        fetInputDb_.store(-100.0f, std::memory_order_relaxed);
        fetOutputDb_.store(-100.0f, std::memory_order_relaxed);
        return;
    }
    gainReductionDb_.store(static_cast<float>(20.0 * std::log10(std::max(minGain, 1e-6))),
                           std::memory_order_relaxed);
    levelerGainDb_.store(static_cast<float>(leveler_.gainDb() * wet_.current), std::memory_order_relaxed);
    levelerLoudness_.store(static_cast<float>(leveler_.active() ? leveler_.loudnessLufs() : -70.0),
                           std::memory_order_relaxed);
    dialogueActivity_.store(static_cast<float>(dialogue_.activity() * wet_.current), std::memory_order_relaxed);
    gameFootstepDb_.store(static_cast<float>(gameMode_.footstepDb() * wet_.current), std::memory_order_relaxed);
    gameBoomDb_.store(static_cast<float>(gameMode_.boomDb() * wet_.current), std::memory_order_relaxed);
    gameQuietDb_.store(static_cast<float>(gameMode_.quietDb() * wet_.current), std::memory_order_relaxed);
    speakerProtectionDb_.store(static_cast<float>(speaker_.protectionDb() * wet_.current), std::memory_order_relaxed);
    const bool tubeOn = tube_.active();
    tubeInputPeak_.store(static_cast<float>(tubeOn ? tubePeak * wet_.current : 0.0), std::memory_order_relaxed);
    const bool tapeOn = tape_.active();
    tapeInputPeak_.store(static_cast<float>(tapeOn ? tapePeak * wet_.current : 0.0), std::memory_order_relaxed);
    const bool satOn = eqSaturation_.active();
    for (std::size_t b = 0; b < satLevels.size(); ++b) {
        eqSaturationDb_[b].store(satOn ? toDb(satLevels[b] * wet_.current) : -100.0f, std::memory_order_relaxed);
    }
    const bool extOn = spectrumExtension_.active();
    spectrumCutoffHz_.store(static_cast<float>(extOn ? spectrumExtension_.detectedCutoffHz() : 0.0),
                            std::memory_order_relaxed);
    spectrumStartHz_.store(static_cast<float>(extOn ? spectrumExtension_.startHz() : 0.0), std::memory_order_relaxed);
    const bool fetOn = fet_.active();
    fetReductionDb_.store(static_cast<float>(fetOn ? fet.reductionDb * wet_.current : 0.0), std::memory_order_relaxed);
    fetInputDb_.store(fetOn ? toDb(fet.inputPeak) : -100.0f, std::memory_order_relaxed);
    fetOutputDb_.store(fetOn ? toDb(fet.outputPeak) : -100.0f, std::memory_order_relaxed);
    for (std::size_t b = 0; b < comp.size(); ++b) {
        compressorReductionDb_[b].store(static_cast<float>(comp[b]), std::memory_order_relaxed);
    }
    for (std::size_t b = 0; b < DynamicEq::kMaxBands; ++b) {
        dynamicEqGainDb_[b].store(static_cast<float>(dynamicEq_.bandGainDb(b) * wet_.current), std::memory_order_relaxed);
    }
}

void Engine::reset() {
    if (exchange_.consume()) target_ = exchange_.readBuffer();
    target_.bandCount = std::min(target_.bandCount, kMaxBands);
    for (auto& bank : banks_) bank.resetState();
    crossfading_ = false;
    pendingStructural_ = false;
    crossfade_.snap(1.0);
    preamp_.snap(dbToGain(target_.preampDb));
    wet_.snap(target_.enabled ? 1.0 : 0.0);
    setBankInstant(banks_[active_], target_);
    dynamicEq_.reset();
    dynamicEq_.setTarget(target_.dynamicEq, 0);
    bass_.reset();
    bass_.setTarget(target_.bass, 0);
    psychoBass_.reset();
    psychoBass_.setTarget(target_.psychoBass, 0);
    clarity_.reset();
    clarity_.setTarget(target_.clarity, 0);
    spectrumExtension_.reset();
    spectrumExtension_.setTarget(target_.spectrumExtension, 0);
    tube_.reset();
    tube_.setTarget(target_.tube, 0);
    tape_.reset();
    tape_.setTarget(target_.tape, 0);
    eqSaturation_.reset();
    eqSaturation_.setTarget(target_.eqSaturation, 0);
    dialogue_.reset();
    dialogue_.setTarget(target_.dialogue, 0);
    gameMode_.reset();
    gameMode_.setTarget(target_.gameMode, 0);
    stereoImage_.reset();
    stereoImage_.setTarget(target_.stereoImage, 0);
    spatialEq_.beginBlock(0);
    spatialEq_.reset();
    spatialEq_.setTarget(target_.spatialEq, 0);
    convolver_.beginBlock();
    convolver_.reset();
    convolver_.setTarget(target_.convolver, 0);
    surround_.beginBlock();
    surround_.reset();
    surround_.setTarget(surroundStage(target_.surround), 0);
    speaker_.reset();
    speaker_.setTarget(target_.speaker, 0);
    setOutputTarget(0);
    reverb_.reset();
    reverb_.setTarget(target_.reverb, 0);
    crossfeed_.reset();
    crossfeed_.setTarget(target_.crossfeed, 0);
    leveler_.reset();
    leveler_.setTarget(target_.leveler, 0);
    fet_.reset();
    fet_.setTarget(target_.fetCompressor, 0);
    compressor_.reset();
    compressor_.setTarget(target_.compressor, 0);
    limiter_.reset();
    limiter_.setTarget(target_.limiter, 0);
    corrLR_ = corrLL_ = corrRR_ = 0.0;
    publishMeters(true);
}

}  // namespace resonare
