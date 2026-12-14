// Ponte JNI entre o Kotlin (NativeEngine.kt) e a API C do núcleo.
#include <jni.h>

#include <vector>

#include "resonare/resonare.h"

namespace {
resonare_engine* fromHandle(jlong handle) {
    return reinterpret_cast<resonare_engine*>(handle);
}
}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_aurelio_resonare_audio_NativeEngine_nativeCreate(JNIEnv*, jobject, jint sampleRate, jint channels) {
    return reinterpret_cast<jlong>(resonare_create(sampleRate, static_cast<size_t>(channels)));
}

JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_NativeEngine_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    resonare_destroy(fromHandle(handle));
}

JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_NativeEngine_nativeSetPreamp(JNIEnv*, jobject, jlong handle, jdouble db) {
    resonare_set_preamp_db(fromHandle(handle), db);
}

// bands: [tipo, freq, ganho, q, máscara de canais] * n
JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_NativeEngine_nativeSetBands(JNIEnv* env, jobject, jlong handle, jdoubleArray bands) {
    const jsize len = env->GetArrayLength(bands);
    std::vector<jdouble> raw(static_cast<size_t>(len));
    env->GetDoubleArrayRegion(bands, 0, len, raw.data());
    std::vector<resonare_band> out;
    for (jsize i = 0; i + 4 < len; i += 5) {
        out.push_back({static_cast<int>(raw[i]), raw[i + 1], raw[i + 2], raw[i + 3], static_cast<unsigned>(raw[i + 4])});
    }
    resonare_set_bands(fromHandle(handle), out.data(), out.size());
}

JNIEXPORT void JNICALL
Java_dev_aurelio_resonare_audio_NativeEngine_nativeProcess(JNIEnv* env, jobject, jlong handle, jfloatArray buffer, jint frames) {
    jfloat* data = env->GetFloatArrayElements(buffer, nullptr);
    resonare_process(fromHandle(handle), data, static_cast<size_t>(frames));
    env->ReleaseFloatArrayElements(buffer, data, 0);
}

JNIEXPORT jstring JNICALL
Java_dev_aurelio_resonare_audio_NativeEngine_nativeVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF(resonare_version());
}

}  // extern "C"
