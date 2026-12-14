// Processador do modo captura: recebe blocos de áudio capturado (em ByteBuffers
// diretos, sem cópia pelo JNI), aplica o núcleo e devolve no mesmo buffer.
//
// Regras do thread de áudio (nativeProcess*): nada de alocação, nada de lock,
// nada de log. Os parâmetros vão direto para o núcleo (Engine::setParams), que
// os entrega ao thread de áudio por um buffer triplo sem lock e aplica cada
// mudança com rampa/crossfade, sem estalos.
#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <new>
#include <vector>

#include "resonare/engine.hpp"
#include "resonare/sofa.hpp"
#include "resonare/spectrum.hpp"

namespace {

using resonare::BiquadParams;
using resonare::Engine;
using resonare::EngineParams;
using resonare::FilterType;

// Tempo da transição ao mexer num slider. Curto o bastante para a resposta
// parecer imediata, longo o bastante para não estalar.
constexpr double kSmoothingMs = 20.0;

// Faixas do analisador de espectro: 1/24 de oitava de 20 Hz a 20 kHz.
// Mudar junto com SpectrumFeed.POINTS no Kotlin.
constexpr std::size_t kSpectrumPoints = 240;

struct CaptureProcessor {
    CaptureProcessor(double sampleRate, std::size_t channels, std::size_t maxFrames)
        : engine(sampleRate, channels),
          channels(channels),
          maxFrames(maxFrames),
          scratch(new (std::nothrow) float[maxFrames * channels]),
          analyzer(sampleRate, kSpectrumPoints),
          preTap(analyzer.tapCapacity()),
          postTap(analyzer.tapCapacity()),
          preBallistics(kSpectrumPoints),
          postBallistics(kSpectrumPoints),
          raw(kSpectrumPoints) {}

    Engine engine;
    const std::size_t channels;
    const std::size_t maxFrames;
    // Buffer float para o caminho PCM 16 bits, alocado uma vez na criação.
    std::unique_ptr<float[]> scratch;

    // Analisador de espectro. Os taps são gravados no thread de áudio (só
    // quando ativos, ou seja, com a tela do espectro aberta); o resto só no
    // thread do analisador (nativeSpectrumRead).
    resonare::SpectrumAnalyzer analyzer;
    resonare::SpectrumTap preTap, postTap;
    resonare::SpectrumBallistics preBallistics, postBallistics;
    std::vector<float> raw;

    // Processa float intercalado no lugar e devolve o pico da entrada (0..1+).
    float processFloat(float* data, std::size_t frames) {
        float peak = 0.0f;
        const std::size_t n = frames * channels;
        for (std::size_t i = 0; i < n; ++i) peak = std::max(peak, std::fabs(data[i]));
        preTap.push(data, frames, channels);
        engine.process(data, frames);
        // Última proteção (limitador desligado): o núcleo pode passar de 1,0.
        for (std::size_t i = 0; i < n; ++i) data[i] = std::clamp(data[i], -1.0f, 1.0f);
        postTap.push(data, frames, channels);
        return peak;
    }

    float processPcm16(int16_t* data, std::size_t frames) {
        if (!scratch) return 0.0f;
        frames = std::min(frames, maxFrames);
        const std::size_t n = frames * channels;
        float* f = scratch.get();
        for (std::size_t i = 0; i < n; ++i) f[i] = static_cast<float>(data[i]) * (1.0f / 32768.0f);
        const float peak = processFloat(f, frames);
        for (std::size_t i = 0; i < n; ++i) {
            data[i] = static_cast<int16_t>(std::lrintf(f[i] * 32767.0f));
        }
        return peak;
    }
};

CaptureProcessor* fromHandle(jlong handle) { return reinterpret_cast<CaptureProcessor*>(handle); }

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeCreate(JNIEnv*, jobject, jint sampleRate, jint channels,
                                                               jint maxFrames) {
    if (sampleRate <= 0 || channels <= 0 || static_cast<std::size_t>(channels) > Engine::kMaxChannels ||
        maxFrames <= 0) {
        return 0;
    }
    auto* p = new (std::nothrow) CaptureProcessor(sampleRate, static_cast<std::size_t>(channels),
                                                  static_cast<std::size_t>(maxFrames));
    if (p && !p->scratch) {
        delete p;
        p = nullptr;
    }
    return reinterpret_cast<jlong>(p);
}

JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    delete fromHandle(handle);
}

// Posições no vetor de efeitos (CaptureProcessor.effects no Kotlin). Mudar os dois juntos.
enum Effect : int {
    kBassEnabled, kBassGain, kBassFreq, kBassDynamic,
    kLimEnabled, kLimDrive, kLimCeiling, kLimRelease,
    kXfEnabled, kXfCutoff, kXfFeed,
    kLevEnabled, kLevTarget, kLevMaxGain, kLevSpeed,
    kCompEnabled, kCompLowX, kCompHighX, kCompAttack, kCompRelease,
    kCompBands,  // 3 x (limiar, razão, ganho)
    kClarityEnabled = kCompBands + 3 * 3, kClarityMode, kClarityGain, kClarityFreq,
    kSpkEnabled, kSpkCutoff, kSpkVirtualBass, kSpkProtect,
    kOutVolume, kOutBalance,
    kConvEnabled, kConvMix, kConvGain, kConvCross,
    kSurEnabled, kSurMix, kSurGain,
    kStereoEnabled, kStereoLow, kStereoMid, kStereoHigh, kStereoLowX, kStereoHighX,
    kPsyEnabled, kPsyCutoff, kPsyIntensity, kPsyHarmonics, kPsyOriginal,
    kDynEnabled, kDynCount,
    kDynBands,  // DynamicEq::kMaxBands x (liga, tipo, freq, Q, limiar, faixa, ataque, soltura, abaixo)
    kLevWindow = kDynBands + 9 * static_cast<int>(resonare::DynamicEq::kMaxBands),
    kDlgEnabled, kDlgAmount, kDlgBackground, kDlgAdaptive,
    kGameEnabled, kGameFootsteps, kGameBoom, kGameQuiet, kGameSpatial,
    kSpatialEnabled, kSpatialCount,
    kSpatialBands,  // SpatialEq::kMaxBands x (liga, freq, Q, ganho, profundidade -1..1)
    kTubeEnabled = kSpatialBands + 5 * static_cast<int>(resonare::SpatialEq::kMaxBands),
    kTubeDrive, kTubeCharacter, kTubeMix, kTubeBias, kTubeTone, kTubeAutoGain,
    kExtEnabled, kExtAuto, kExtStart, kExtIntensity, kExtHarmonics, kExtSmooth,
    kFetEnabled, kFetThreshold, kFetRatio, kFetAll, kFetKnee, kFetAutoKnee, kFetAttack, kFetAutoAttack,
    kFetRelease, kFetAutoRelease, kFetMakeup, kFetAutoGain, kFetDetection, kFetNoClip, kFetMix,
    kVerbEnabled, kVerbRoom, kVerbAmount, kVerbDamping, kVerbWidth, kVerbPreDelay, kVerbDry, kVerbLowCut, kVerbHighCut,
    kTubeDensity, kTubeAir,
    kTapeEnabled, kTapeDrive, kTapeSpeed, kTapeMix, kTapeBump, kTapeTreble, kTapeWow, kTapeHiss, kTapeAutoGain,
    kSatEnabled, kSatCount, kSatDose, kSatMix, kSatAutoGain, kSatOversampling, kSatCharacter, kSatBeforeGain,
    kSatBands,  // EqSaturation::kMaxBands x (tipo, freq, Q, ganho, quantidade, válvula 0/fita 1)
    kEffectCount = kSatBands + 6 * static_cast<int>(resonare::EqSaturation::kMaxBands),
};

// Válvula a partir do vetor de efeitos (também usado pelo medidor de harmônicos).
static void fillTube(const double* fx, resonare::TubeParams& t) {
    t.enabled = fx[kTubeEnabled] != 0.0;
    t.drive = fx[kTubeDrive];
    const int c = static_cast<int>(fx[kTubeCharacter]);
    t.character = (c >= 0 && c <= 3) ? static_cast<resonare::TubeCharacter>(c) : resonare::TubeCharacter::Warm;
    t.mix = fx[kTubeMix];
    t.bias = fx[kTubeBias];
    t.toneDb = fx[kTubeTone];
    t.autoGain = fx[kTubeAutoGain] != 0.0;
    t.density = fx[kTubeDensity];
    t.air = fx[kTubeAir];
}

// Gravador de fita a partir do vetor de efeitos (também usado pelo medidor).
static void fillTape(const double* fx, resonare::TapeParams& t) {
    t.enabled = fx[kTapeEnabled] != 0.0;
    t.drive = fx[kTapeDrive];
    const int sp = static_cast<int>(fx[kTapeSpeed]);
    t.speed = (sp >= 0 && sp <= 2) ? static_cast<resonare::TapeSpeed>(sp) : resonare::TapeSpeed::Medium;
    t.mix = fx[kTapeMix];
    t.bump = fx[kTapeBump];
    t.treble = fx[kTapeTreble];
    t.wow = fx[kTapeWow];
    t.hiss = fx[kTapeHiss];
    t.autoGain = fx[kTapeAutoGain] != 0.0;
}

// Saturação por banda do EQ.
static void fillEqSaturation(const double* fx, resonare::EqSaturationParams& s) {
    constexpr std::size_t kMax = resonare::EqSaturation::kMaxBands;
    s.enabled = fx[kSatEnabled] != 0.0;
    s.bandCount = static_cast<std::size_t>(std::clamp(fx[kSatCount], 0.0, static_cast<double>(kMax)));
    s.dose = fx[kSatDose];
    s.mix = fx[kSatMix];
    s.autoGain = fx[kSatAutoGain] != 0.0;
    s.oversampling = fx[kSatOversampling] >= 4.0 ? 4 : 2;
    s.character = fx[kSatCharacter];
    s.beforeGain = fx[kSatBeforeGain] != 0.0;
    for (std::size_t b = 0; b < kMax; ++b) {
        const double* d = fx + kSatBands + 6 * b;
        resonare::EqSaturationBand& band = s.bands[b];
        const int t = static_cast<int>(d[0]);
        band.type = (t >= 0 && t <= static_cast<int>(resonare::FilterType::HighPass)) ? static_cast<resonare::FilterType>(t)
                                                                                    : resonare::FilterType::Peaking;
        band.frequencyHz = d[1];
        band.q = d[2];
        band.gainDb = d[3];
        band.amount = d[4];
        band.kind = d[5] != 0.0 ? resonare::SaturationKind::Tape : resonare::SaturationKind::Tube;
    }
}

// Thread da interface. bands: [tipo, freq, ganho, q] * n; effects: veja Effect.
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetParams(JNIEnv* env, jobject, jlong handle,
                                                                  jboolean enabled, jdouble preampDb,
                                                                  jdoubleArray bands, jdoubleArray effects) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p || !effects || env->GetArrayLength(effects) < kEffectCount) return;
    double fx[kEffectCount];
    env->GetDoubleArrayRegion(effects, 0, kEffectCount, fx);
    const jsize len = bands ? env->GetArrayLength(bands) : 0;
    jdouble* raw = len > 0 ? env->GetDoubleArrayElements(bands, nullptr) : nullptr;
    EngineParams m;
    m.enabled = enabled == JNI_TRUE;
    m.preampDb = preampDb;
    m.smoothingMs = kSmoothingMs;
    m.bandCount = 0;
    // [tipo, freq, ganho, q, máscara de canais] por banda (EqBand.flatten).
    for (jsize i = 0; raw && i + 4 < len && m.bandCount < Engine::kMaxBands; i += 5) {
        const int t = static_cast<int>(raw[i]);
        BiquadParams b;
        b.type = (t >= 0 && t <= static_cast<int>(FilterType::HighPass)) ? static_cast<FilterType>(t)
                                                                         : FilterType::Peaking;
        b.frequencyHz = raw[i + 1];
        b.gainDb = raw[i + 2];
        b.q = raw[i + 3];
        b.channelMask = static_cast<unsigned>(raw[i + 4]);
        m.bands[m.bandCount++] = b;
    }
    if (raw) env->ReleaseDoubleArrayElements(bands, raw, JNI_ABORT);
    m.bass.enabled = fx[kBassEnabled] != 0.0;
    m.bass.gainDb = fx[kBassGain];
    m.bass.frequencyHz = fx[kBassFreq];
    m.bass.dynamic = fx[kBassDynamic] != 0.0;
    m.limiter.enabled = fx[kLimEnabled] != 0.0;
    m.limiter.driveDb = fx[kLimDrive];
    m.limiter.ceilingDb = fx[kLimCeiling];
    m.limiter.releaseMs = fx[kLimRelease];
    m.crossfeed.enabled = fx[kXfEnabled] != 0.0;
    m.crossfeed.cutoffHz = fx[kXfCutoff];
    m.crossfeed.feedDb = fx[kXfFeed];
    m.leveler.enabled = fx[kLevEnabled] != 0.0;
    m.leveler.targetDb = fx[kLevTarget];
    m.leveler.maxGainDb = fx[kLevMaxGain];
    m.leveler.speedDbPerS = fx[kLevSpeed];
    m.leveler.window = fx[kLevWindow] == 0.0 ? resonare::LevelerWindow::Momentary : resonare::LevelerWindow::ShortTerm;
    m.dialogue.enabled = fx[kDlgEnabled] != 0.0;
    m.dialogue.amount = fx[kDlgAmount];
    m.dialogue.background = fx[kDlgBackground];
    m.dialogue.adaptive = fx[kDlgAdaptive] != 0.0;
    m.gameMode.enabled = fx[kGameEnabled] != 0.0;
    m.gameMode.footsteps = fx[kGameFootsteps];
    m.gameMode.boom = fx[kGameBoom];
    m.gameMode.quiet = fx[kGameQuiet];
    m.gameMode.spatial = fx[kGameSpatial];
    m.compressor.enabled = fx[kCompEnabled] != 0.0;
    m.compressor.lowCrossoverHz = fx[kCompLowX];
    m.compressor.highCrossoverHz = fx[kCompHighX];
    m.compressor.attackMs = fx[kCompAttack];
    m.compressor.releaseMs = fx[kCompRelease];
    for (std::size_t b = 0; b < m.compressor.bands.size(); ++b) {
        const double* band = fx + kCompBands + 3 * b;
        m.compressor.bands[b].thresholdDb = band[0];
        m.compressor.bands[b].ratio = band[1];
        m.compressor.bands[b].gainDb = band[2];
    }
    m.clarity.enabled = fx[kClarityEnabled] != 0.0;
    const int mode = static_cast<int>(fx[kClarityMode]);
    m.clarity.mode = (mode >= 0 && mode <= 2) ? static_cast<resonare::ClarityMode>(mode) : resonare::ClarityMode::Natural;
    m.clarity.gainDb = fx[kClarityGain];
    m.clarity.frequencyHz = fx[kClarityFreq];
    m.speaker.enabled = fx[kSpkEnabled] != 0.0;
    m.speaker.cutoffHz = fx[kSpkCutoff];
    m.speaker.virtualBass = fx[kSpkVirtualBass];
    m.speaker.protect = fx[kSpkProtect] != 0.0;
    m.output.gainDb = fx[kOutVolume];
    m.output.balance = fx[kOutBalance];
    m.convolver.enabled = fx[kConvEnabled] != 0.0;
    m.convolver.mix = fx[kConvMix];
    m.convolver.gainDb = fx[kConvGain];
    m.convolver.crossChannel = fx[kConvCross];
    m.surround.enabled = fx[kSurEnabled] != 0.0;
    m.surround.mix = fx[kSurMix];
    m.surround.gainDb = fx[kSurGain];
    m.stereoImage.enabled = fx[kStereoEnabled] != 0.0;
    m.stereoImage.lowWidth = fx[kStereoLow];
    m.stereoImage.midWidth = fx[kStereoMid];
    m.stereoImage.highWidth = fx[kStereoHigh];
    m.stereoImage.lowCrossoverHz = fx[kStereoLowX];
    m.stereoImage.highCrossoverHz = fx[kStereoHighX];
    m.psychoBass.enabled = fx[kPsyEnabled] != 0.0;
    m.psychoBass.cutoffHz = fx[kPsyCutoff];
    m.psychoBass.intensity = fx[kPsyIntensity];
    m.psychoBass.harmonics = static_cast<int>(std::lround(fx[kPsyHarmonics]));
    m.psychoBass.originalLevel = fx[kPsyOriginal];
    m.dynamicEq.enabled = fx[kDynEnabled] != 0.0;
    m.dynamicEq.bandCount = static_cast<std::size_t>(
        std::clamp(fx[kDynCount], 0.0, static_cast<double>(resonare::DynamicEq::kMaxBands)));
    for (std::size_t b = 0; b < resonare::DynamicEq::kMaxBands; ++b) {
        const double* d = fx + kDynBands + 9 * b;
        resonare::DynamicBand& band = m.dynamicEq.bands[b];
        band.enabled = d[0] != 0.0;
        const int t = static_cast<int>(d[1]);
        band.type = (t >= 0 && t <= 2) ? static_cast<resonare::DynamicBandType>(t) : resonare::DynamicBandType::Peak;
        band.frequencyHz = d[2];
        band.q = d[3];
        band.thresholdDb = d[4];
        band.rangeDb = d[5];
        band.attackMs = d[6];
        band.releaseMs = d[7];
        band.below = d[8] != 0.0;
    }
    m.spatialEq.enabled = fx[kSpatialEnabled] != 0.0;
    m.spatialEq.bandCount = static_cast<std::size_t>(
        std::clamp(fx[kSpatialCount], 0.0, static_cast<double>(resonare::SpatialEq::kMaxBands)));
    for (std::size_t b = 0; b < resonare::SpatialEq::kMaxBands; ++b) {
        const double* d = fx + kSpatialBands + 5 * b;
        resonare::SpatialBand& band = m.spatialEq.bands[b];
        band.enabled = d[0] != 0.0;
        band.frequencyHz = d[1];
        band.q = d[2];
        band.gainDb = d[3];
        band.depth = d[4];
    }
    fillTube(fx, m.tube);
    fillTape(fx, m.tape);
    fillEqSaturation(fx, m.eqSaturation);
    m.spectrumExtension.enabled = fx[kExtEnabled] != 0.0;
    m.spectrumExtension.autoStart = fx[kExtAuto] != 0.0;
    m.spectrumExtension.startHz = fx[kExtStart];
    m.spectrumExtension.intensity = fx[kExtIntensity];
    m.spectrumExtension.harmonics = static_cast<int>(std::lround(fx[kExtHarmonics]));
    m.spectrumExtension.smooth = fx[kExtSmooth];
    resonare::FetCompressorParams& f = m.fetCompressor;
    f.enabled = fx[kFetEnabled] != 0.0;
    f.thresholdDb = fx[kFetThreshold];
    f.ratio = fx[kFetRatio];
    f.allButtons = fx[kFetAll] != 0.0;
    f.kneeDb = fx[kFetKnee];
    f.autoKnee = fx[kFetAutoKnee] != 0.0;
    f.attackMs = fx[kFetAttack];
    f.autoAttack = fx[kFetAutoAttack] != 0.0;
    f.releaseMs = fx[kFetRelease];
    f.autoRelease = fx[kFetAutoRelease] != 0.0;
    f.makeupDb = fx[kFetMakeup];
    f.autoGain = fx[kFetAutoGain] != 0.0;
    const int det = static_cast<int>(fx[kFetDetection]);
    f.detection = (det >= 0 && det <= 2) ? static_cast<resonare::FetDetection>(det) : resonare::FetDetection::Balanced;
    f.noClip = fx[kFetNoClip] != 0.0;
    f.mix = fx[kFetMix];
    m.reverb.enabled = fx[kVerbEnabled] != 0.0;
    m.reverb.roomSize = fx[kVerbRoom];
    m.reverb.amount = fx[kVerbAmount];
    m.reverb.damping = fx[kVerbDamping];
    m.reverb.width = fx[kVerbWidth];
    m.reverb.preDelayMs = fx[kVerbPreDelay];
    m.reverb.dry = fx[kVerbDry];
    m.reverb.lowCutHz = fx[kVerbLowCut];
    m.reverb.highCutHz = fx[kVerbHighCut];
    // Seguro com o thread de áudio rodando: o núcleo não trava o process().
    p->engine.setParams(m);
}

// Thread de controle (fora do principal: preparar uma IR longa leva alguns ms).
// samples: float intercalado; null ou frames = 0 tira a IR. Devolve o código do
// núcleo (0 ok, -1 inválida, -2 canais não suportados, -3 sem memória).
JNIEXPORT jint JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetImpulse(JNIEnv* env, jobject, jlong handle,
                                                                   jfloatArray samples, jint frames, jint channels,
                                                                   jint sampleRate) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return static_cast<jint>(resonare::ImpulseStatus::Invalid);
    if (!samples || frames <= 0 || channels <= 0) {
        return static_cast<jint>(p->engine.setConvolverImpulse(nullptr, 0, 1, 48000.0));
    }
    const jsize len = env->GetArrayLength(samples);
    if (static_cast<long long>(frames) * channels > len) return static_cast<jint>(resonare::ImpulseStatus::Invalid);
    jfloat* raw = env->GetFloatArrayElements(samples, nullptr);
    if (!raw) return static_cast<jint>(resonare::ImpulseStatus::NoMemory);
    const auto st = p->engine.setConvolverImpulse(raw, static_cast<std::size_t>(frames),
                                                  static_cast<std::size_t>(channels), static_cast<double>(sampleRate));
    env->ReleaseFloatArrayElements(samples, raw, JNI_ABORT);
    return static_cast<jint>(st);
}

// Thread de controle (fora do principal: monta a IR do surround, alguns ms).
// source: 0 = modelo de cabeça, 1 = HRTF carregada. Devolve o código do núcleo
// (0 ok, -1 inválido, -3 sem memória, -4 sem HRTF carregada).
JNIEXPORT jint JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetSurroundDesign(JNIEnv*, jobject, jlong handle, jint source,
                                                                          jdouble angle, jdouble distance,
                                                                          jdouble roomSize, jdouble reverb) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return static_cast<jint>(resonare::ImpulseStatus::Invalid);
    resonare::SurroundDesign d;
    d.source = source == 1 ? resonare::SurroundSource::Hrtf : resonare::SurroundSource::HeadModel;
    d.angleDeg = angle;
    d.distanceM = distance;
    d.roomSize = roomSize;
    d.reverb = reverb;
    return static_cast<jint>(p->engine.setSurroundDesign(d));
}

// Thread de controle (fora do principal: monta a sala do EQ espacial, alguns
// ms). room: 0 pequena, 1 média, 2 grande. Devolve o código do núcleo.
JNIEXPORT jint JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetSpatialRoom(JNIEnv*, jobject, jlong handle, jint room) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return static_cast<jint>(resonare::ImpulseStatus::Invalid);
    const int r = std::clamp(static_cast<int>(room), 0, 2);
    return static_cast<jint>(p->engine.setSpatialRoom(static_cast<resonare::SpatialRoom>(r)));
}

namespace {

// Lê um SOFA de um byte[] da JNI.
resonare::sofa::Status loadSofa(JNIEnv* env, jbyteArray data, resonare::HrtfSet& set, resonare::sofa::Info* info) {
    const jsize len = env->GetArrayLength(data);
    jbyte* raw = env->GetByteArrayElements(data, nullptr);
    if (!raw) return resonare::sofa::Status::NoMemory;
    const auto st = resonare::sofa::load(raw, static_cast<std::size_t>(len), set, info);
    env->ReleaseByteArrayElements(data, raw, JNI_ABORT);
    return st;
}

}  // namespace

// Thread de controle. data: arquivo .sofa inteiro (null tira a HRTF).
// Devolve 0 ok; 10 + código do leitor (1 formato inválido, 2 sem HRIR de 2
// ouvidos, 3 sem memória, 4 grande demais); ou o código negativo do núcleo.
JNIEXPORT jint JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetSurroundHrtf(JNIEnv* env, jobject, jlong handle,
                                                                        jbyteArray data) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return static_cast<jint>(resonare::ImpulseStatus::Invalid);
    if (!data) return static_cast<jint>(p->engine.setSurroundHrtf(nullptr));
    resonare::HrtfSet set;
    const auto st = loadSofa(env, data, set, nullptr);
    if (st != resonare::sofa::Status::Ok) return 10 + static_cast<jint>(st);
    return static_cast<jint>(p->engine.setSurroundHrtf(&set));
}

// Confere um .sofa antes de importar: [status, direções, amostras, taxa,
// distância mín., distância máx., convenções ok].
JNIEXPORT jdoubleArray JNICALL
Java_dev_aurelio_resonare_audio_SofaNative_nativeInspect(JNIEnv* env, jclass, jbyteArray data) {
    double v[7] = {1, 0, 0, 0, 0, 0, 0};
    if (data) {
        resonare::HrtfSet set;
        resonare::sofa::Info info;
        const auto st = loadSofa(env, data, set, &info);
        v[0] = static_cast<double>(st);
        if (st == resonare::sofa::Status::Ok) {
            v[1] = static_cast<double>(info.directions);
            v[2] = static_cast<double>(info.length);
            v[3] = info.sampleRate;
            v[4] = info.minDistance;
            v[5] = info.maxDistance;
            v[6] = info.conventionsOk ? 1.0 : 0.0;
        }
    }
    jdoubleArray out = env->NewDoubleArray(7);
    if (out) env->SetDoubleArrayRegion(out, 0, 7, v);
    return out;
}

// Thread de áudio (logo depois do process). Só lê atômicos; não aloca.
// out: [limitador, nivelador, compressor graves, médios, agudos, proteção do
// alto-falante] em dB, [correlação estéreo], [ganho das bandas do EQ dinâmico]
// em dB, [volume medido pelo nivelador (LUFS), atividade do diálogo (0 a 1),
// modo jogo: passos, graves, sons baixos (dB), pico na entrada da válvula
// (linear), corte detectado e início da extensão de espectro (Hz), compressor
// FET: redução (dB), picos de entrada e saída (dBFS), pico na entrada da
// fita (linear), harmônicos criados por banda da saturação do EQ (dBFS, 16)].
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeMeters(JNIEnv* env, jobject, jlong handle, jfloatArray out) {
    constexpr jsize kDyn = 7 + static_cast<jsize>(resonare::DynamicEq::kMaxBands);
    constexpr jsize kSat = static_cast<jsize>(resonare::EqSaturation::kMaxBands);
    constexpr jsize kMeters = kDyn + 12 + kSat;
    CaptureProcessor* p = fromHandle(handle);
    if (!p || !out || env->GetArrayLength(out) < kMeters) return;
    jfloat m[kMeters] = {p->engine.limiterGainReductionDb(), p->engine.levelerGainDb(),
                         p->engine.compressorReductionDb(0), p->engine.compressorReductionDb(1),
                         p->engine.compressorReductionDb(2), p->engine.speakerProtectionDb(),
                         p->engine.stereoCorrelation()};
    for (std::size_t b = 0; b < resonare::DynamicEq::kMaxBands; ++b) m[7 + b] = p->engine.dynamicEqGainDb(b);
    m[kDyn] = p->engine.levelerLoudnessLufs();
    m[kDyn + 1] = p->engine.dialogueActivity();
    m[kDyn + 2] = p->engine.gameFootstepDb();
    m[kDyn + 3] = p->engine.gameBoomDb();
    m[kDyn + 4] = p->engine.gameQuietDb();
    m[kDyn + 5] = p->engine.tubeInputPeak();
    m[kDyn + 6] = p->engine.spectrumCutoffHz();
    m[kDyn + 7] = p->engine.spectrumStartHz();
    m[kDyn + 8] = p->engine.fetReductionDb();
    m[kDyn + 9] = p->engine.fetInputDb();
    m[kDyn + 10] = p->engine.fetOutputDb();
    m[kDyn + 11] = p->engine.tapeInputPeak();
    for (jsize b = 0; b < kSat; ++b) m[kDyn + 12 + b] = p->engine.eqSaturationDb(static_cast<std::size_t>(b));
    env->SetFloatArrayRegion(out, 0, kMeters, m);
}

// Qualquer thread (conta pura). Medidor de harmônicos da válvula: nível da 2ª
// à 5ª harmônica (dB em relação à fundamental) com os ajustes do vetor de
// efeitos (só a parte da válvula é lida) e um seno de pico amplitude.
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_TubeMeter_nativeHarmonics(JNIEnv* env, jobject, jdoubleArray effects,
                                                          jdouble amplitude, jfloatArray out) {
    if (!effects || !out || env->GetArrayLength(effects) < kEffectCount ||
        env->GetArrayLength(out) < static_cast<jsize>(resonare::TubeSimulator::kMeterHarmonics)) {
        return;
    }
    double fx[kEffectCount];
    env->GetDoubleArrayRegion(effects, 0, kEffectCount, fx);
    resonare::TubeParams t;
    fillTube(fx, t);
    const auto h = resonare::TubeSimulator::harmonicsDb(t, amplitude);
    jfloat o[resonare::TubeSimulator::kMeterHarmonics];
    for (std::size_t i = 0; i < h.size(); ++i) o[i] = static_cast<jfloat>(h[i]);
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(h.size()), o);
}

// Qualquer thread (conta pura). Medidor da fita: [compressão (dB, <= 0),
// harmônicos (dB em relação à fundamental)] para um seno de pico amplitude.
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_TubeMeter_nativeTape(JNIEnv* env, jobject, jdoubleArray effects, jdouble amplitude,
                                                     jfloatArray out) {
    if (!effects || !out || env->GetArrayLength(effects) < kEffectCount || env->GetArrayLength(out) < 2) return;
    double fx[kEffectCount];
    env->GetDoubleArrayRegion(effects, 0, kEffectCount, fx);
    resonare::TapeParams t;
    fillTape(fx, t);
    const auto m = resonare::TapeMachine::meter(t, amplitude);
    const jfloat o[2] = {static_cast<jfloat>(m.compressionDb), static_cast<jfloat>(m.harmonicsDb)};
    env->SetFloatArrayRegion(out, 0, 2, o);
}

// Liga/desliga a gravação do analisador de espectro (qualquer thread).
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSpectrumActive(JNIEnv*, jobject, jlong handle, jboolean on) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return;
    p->preTap.setActive(on == JNI_TRUE);
    p->postTap.setActive(on == JNI_TRUE);
}

// Thread do analisador (nunca o de áudio; um só thread por vez). Calcula o
// espectro de antes e de depois do processamento. out (4 * pontos + 8):
// [nível antes][nível depois][pico antes][pico depois] em dB por faixa, e
// [RMS esq., RMS dir., pico esq., pico dir.] de antes e de depois (dBFS).
// dt: segundos desde a última leitura. reset: zera a suavização (tela que
// acabou de abrir). Devolve 1 (antes ok) + 2 (depois ok); 0 = sem dados novos.
JNIEXPORT jint JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSpectrumRead(JNIEnv* env, jobject, jlong handle, jfloatArray out,
                                                                     jfloat dt, jfloat releaseDbPerS, jboolean reset) {
    constexpr jsize P = static_cast<jsize>(kSpectrumPoints);
    constexpr jsize kSize = 4 * P + 8;
    CaptureProcessor* p = fromHandle(handle);
    if (!p || !out || env->GetArrayLength(out) < kSize) return 0;
    if (reset == JNI_TRUE) {
        p->preBallistics.reset();
        p->postBallistics.reset();
    }
    jfloat* o = env->GetFloatArrayElements(out, nullptr);
    if (!o) return 0;
    int ok = 0;
    resonare::SpectrumLevels lv;
    if (p->analyzer.analyze(p->preTap, p->raw.data(), &lv)) {
        p->preBallistics.apply(p->raw.data(), dt, releaseDbPerS, o, o + 2 * P);
        o[4 * P] = lv.rmsLeftDb;
        o[4 * P + 1] = lv.rmsRightDb;
        o[4 * P + 2] = lv.peakLeftDb;
        o[4 * P + 3] = lv.peakRightDb;
        ok |= 1;
    }
    if (p->analyzer.analyze(p->postTap, p->raw.data(), &lv)) {
        p->postBallistics.apply(p->raw.data(), dt, releaseDbPerS, o + P, o + 3 * P);
        o[4 * P + 4] = lv.rmsLeftDb;
        o[4 * P + 5] = lv.rmsRightDb;
        o[4 * P + 6] = lv.peakLeftDb;
        o[4 * P + 7] = lv.peakRightDb;
        ok |= 2;
    }
    env->ReleaseFloatArrayElements(out, o, ok ? 0 : JNI_ABORT);
    return ok;
}

// Thread do analisador. Forma de onda para o visualizador: copia as últimas
// `frames` amostras de cada lado do tap de antes (after = false) ou de depois
// (after = true) do processamento. out (2 * frames): [esquerdo][direito].
// Devolve 1 se copiou, 0 se ainda não há amostras ou a cópia foi atropelada.
JNIEXPORT jint JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeWaveRead(JNIEnv* env, jobject, jlong handle, jfloatArray out,
                                                                 jint frames, jboolean after) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p || !out || frames <= 0) return 0;
    const resonare::SpectrumTap& tap = after == JNI_TRUE ? p->postTap : p->preTap;
    const auto n = static_cast<std::size_t>(frames);
    // Metade do anel no máximo: a outra metade é a folga contra o áudio
    // atropelar a cópia.
    if (n > tap.capacity() / 2 || env->GetArrayLength(out) < 2 * frames) return 0;
    jfloat* o = env->GetFloatArrayElements(out, nullptr);
    if (!o) return 0;
    const bool ok = tap.copyLatest(o, o + n, n) != 0;
    env->ReleaseFloatArrayElements(out, o, ok ? 0 : JNI_ABORT);
    return ok ? 1 : 0;
}

// Thread de áudio. buffer: ByteBuffer direto em ordem nativa com floats intercalados.
JNIEXPORT jfloat JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeProcessFloat(JNIEnv* env, jobject, jlong handle,
                                                                     jobject buffer, jint frames) {
    CaptureProcessor* p = fromHandle(handle);
    auto* data = static_cast<float*>(env->GetDirectBufferAddress(buffer));
    if (!p || !data || frames <= 0) return 0.0f;
    const auto capacity = static_cast<std::size_t>(env->GetDirectBufferCapacity(buffer));
    const std::size_t maxFit = capacity / (sizeof(float) * p->channels);
    return p->processFloat(data, std::min(static_cast<std::size_t>(frames), maxFit));
}

// Thread de áudio. buffer: ByteBuffer direto em ordem nativa com PCM 16 bits intercalado.
JNIEXPORT jfloat JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeProcessPcm16(JNIEnv* env, jobject, jlong handle,
                                                                     jobject buffer, jint frames) {
    CaptureProcessor* p = fromHandle(handle);
    auto* data = static_cast<int16_t*>(env->GetDirectBufferAddress(buffer));
    if (!p || !data || frames <= 0) return 0.0f;
    const auto capacity = static_cast<std::size_t>(env->GetDirectBufferCapacity(buffer));
    const std::size_t maxFit = capacity / (sizeof(int16_t) * p->channels);
    return p->processPcm16(data, std::min(static_cast<std::size_t>(frames), maxFit));
}

}  // extern "C"
