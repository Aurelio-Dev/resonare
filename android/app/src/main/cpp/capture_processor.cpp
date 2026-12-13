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

#include "resonare/engine.hpp"

namespace {

using resonare::BiquadParams;
using resonare::Engine;
using resonare::EngineParams;
using resonare::FilterType;

// Tempo da transição ao mexer num slider. Curto o bastante para a resposta
// parecer imediata, longo o bastante para não estalar.
constexpr double kSmoothingMs = 20.0;

struct CaptureProcessor {
    CaptureProcessor(double sampleRate, std::size_t channels, std::size_t maxFrames)
        : engine(sampleRate, channels),
          channels(channels),
          maxFrames(maxFrames),
          scratch(new (std::nothrow) float[maxFrames * channels]) {}

    Engine engine;
    const std::size_t channels;
    const std::size_t maxFrames;
    // Buffer float para o caminho PCM 16 bits, alocado uma vez na criação.
    std::unique_ptr<float[]> scratch;

    // Processa float intercalado no lugar e devolve o pico da entrada (0..1+).
    float processFloat(float* data, std::size_t frames) {
        float peak = 0.0f;
        const std::size_t n = frames * channels;
        for (std::size_t i = 0; i < n; ++i) peak = std::max(peak, std::fabs(data[i]));
        engine.process(data, frames);
        // Última proteção (limitador desligado): o núcleo pode passar de 1,0.
        for (std::size_t i = 0; i < n; ++i) data[i] = std::clamp(data[i], -1.0f, 1.0f);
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

// Thread da interface. bands: [tipo, freq, ganho, q] * n
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetParams(
    JNIEnv* env, jobject, jlong handle, jboolean enabled, jdouble preampDb, jdoubleArray bands,
    jboolean bassEnabled, jdouble bassGainDb, jdouble bassFreqHz, jboolean bassDynamic, jboolean limiterEnabled,
    jdouble limiterDriveDb, jdouble limiterCeilingDb, jdouble limiterReleaseMs) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return;
    const jsize len = bands ? env->GetArrayLength(bands) : 0;
    jdouble* raw = len > 0 ? env->GetDoubleArrayElements(bands, nullptr) : nullptr;
    EngineParams m;
    m.enabled = enabled == JNI_TRUE;
    m.preampDb = preampDb;
    m.smoothingMs = kSmoothingMs;
    m.bandCount = 0;
    for (jsize i = 0; raw && i + 3 < len && m.bandCount < Engine::kMaxBands; i += 4) {
        const int t = static_cast<int>(raw[i]);
        BiquadParams b;
        b.type = (t >= 0 && t <= static_cast<int>(FilterType::HighPass)) ? static_cast<FilterType>(t)
                                                                         : FilterType::Peaking;
        b.frequencyHz = raw[i + 1];
        b.gainDb = raw[i + 2];
        b.q = raw[i + 3];
        m.bands[m.bandCount++] = b;
    }
    if (raw) env->ReleaseDoubleArrayElements(bands, raw, JNI_ABORT);
    m.bass.enabled = bassEnabled == JNI_TRUE;
    m.bass.gainDb = bassGainDb;
    m.bass.frequencyHz = bassFreqHz;
    m.bass.dynamic = bassDynamic == JNI_TRUE;
    m.limiter.enabled = limiterEnabled == JNI_TRUE;
    m.limiter.driveDb = limiterDriveDb;
    m.limiter.ceilingDb = limiterCeilingDb;
    m.limiter.releaseMs = limiterReleaseMs;
    // Seguro com o thread de áudio rodando: o núcleo não trava o process().
    p->engine.setParams(m);
}

// Thread de áudio (logo depois do process). Só lê um atômico.
JNIEXPORT jfloat JNICALL
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeLimiterReduction(JNIEnv*, jobject, jlong handle) {
    CaptureProcessor* p = fromHandle(handle);
    return p ? p->engine.limiterGainReductionDb() : 0.0f;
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
