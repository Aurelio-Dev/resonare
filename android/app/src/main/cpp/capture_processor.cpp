// Processador do modo captura: recebe blocos de áudio capturado (em ByteBuffers
// diretos, sem cópia pelo JNI), aplica o núcleo e devolve no mesmo buffer.
//
// Regras do thread de áudio (nativeProcess*):
//  - nada de alocação, nada de lock bloqueante, nada de log;
//  - os parâmetros novos chegam por uma "caixa de correio" protegida por um
//    mutex que o thread de áudio só tenta pegar (try_lock). Se o thread da
//    interface estiver escrevendo, a troca fica para o próximo bloco.
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <new>

#include "resonare/engine.hpp"

namespace {

using resonare::BiquadParams;
using resonare::Engine;
using resonare::FilterType;

struct Params {
    bool enabled = true;
    double preampDb = 0.0;
    std::size_t bandCount = 0;
    BiquadParams bands[Engine::kMaxBands];
};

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

    std::mutex mailboxMutex;
    Params mailbox;                    // escrito pelo thread da interface
    std::atomic<bool> dirty{false};    // há parâmetros novos na caixa de correio
    Params active;                     // só o thread de áudio mexe

    // Chamado no thread de áudio, no início de cada bloco.
    void applyPendingParams() {
        if (!dirty.load(std::memory_order_acquire)) return;
        std::unique_lock<std::mutex> lock(mailboxMutex, std::try_to_lock);
        if (!lock.owns_lock()) return;  // tenta de novo no próximo bloco
        active = mailbox;
        dirty.store(false, std::memory_order_release);
        lock.unlock();
        engine.setEnabled(active.enabled);
        engine.setPreampDb(active.preampDb);
        engine.setBands(active.bands, active.bandCount);
    }

    // Processa float intercalado no lugar e devolve o pico da entrada (0..1+).
    float processFloat(float* data, std::size_t frames) {
        applyPendingParams();
        float peak = 0.0f;
        const std::size_t n = frames * channels;
        for (std::size_t i = 0; i < n; ++i) peak = std::max(peak, std::fabs(data[i]));
        engine.process(data, frames);
        // Proteção simples contra estouro até existir o limitador do núcleo.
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
Java_dev_aurelio_resonare_audio_CaptureProcessor_nativeSetParams(JNIEnv* env, jobject, jlong handle,
                                                                  jboolean enabled, jdouble preampDb,
                                                                  jdoubleArray bands) {
    CaptureProcessor* p = fromHandle(handle);
    if (!p) return;
    const jsize len = bands ? env->GetArrayLength(bands) : 0;
    jdouble* raw = len > 0 ? env->GetDoubleArrayElements(bands, nullptr) : nullptr;
    {
        std::lock_guard<std::mutex> lock(p->mailboxMutex);
        Params& m = p->mailbox;
        m.enabled = enabled == JNI_TRUE;
        m.preampDb = preampDb;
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
        p->dirty.store(true, std::memory_order_release);
    }
    if (raw) env->ReleaseDoubleArrayElements(bands, raw, JNI_ABORT);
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
