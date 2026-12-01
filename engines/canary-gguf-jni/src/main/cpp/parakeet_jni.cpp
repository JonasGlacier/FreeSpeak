#include <jni.h>
#include <algorithm>
#include <cstring>
#include <exception>
#include <memory>
#include <vector>

#include "parakeet.h"

namespace {
void fail(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    if (const auto type = env->FindClass("java/lang/IllegalStateException")) {
        env->ThrowNew(type, message);
    }
}

class UtfChars {
public:
    UtfChars(JNIEnv* env, jstring value) : env_(env), value_(value),
        data(value ? env->GetStringUTFChars(value, nullptr) : nullptr) {}
    ~UtfChars() { if (data) env_->ReleaseStringUTFChars(value_, data); }
    UtfChars(const UtfChars&) = delete;
    UtfChars& operator=(const UtfChars&) = delete;
private:
    JNIEnv* env_;
    jstring value_;
public:
    const char* const data;
};
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_freespeak_engine_parakeet_ParakeetGgufNative_open(JNIEnv* env, jobject, jstring path, jint threads) {
    try {
        const UtfChars model_path(env, path);
        if (!model_path.data) return 0;
        auto params = parakeet_context_default_params();
        params.n_threads = std::clamp(static_cast<int>(threads), 1, 8);
        params.use_gpu = false;
        params.verbosity = 0;
        return reinterpret_cast<jlong>(parakeet_init_from_file(model_path.data, params));
    } catch (const std::exception&) {
        fail(env, "Could not load Parakeet GGUF model");
        return 0;
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_freespeak_engine_parakeet_ParakeetGgufNative_infer(JNIEnv* env, jobject, jlong handle, jfloatArray audio) {
    try {
        auto* ctx = reinterpret_cast<parakeet_context*>(handle);
        if (!ctx || !audio) {
            fail(env, "Parakeet GGUF model is not loaded");
            return nullptr;
        }
        const auto count = env->GetArrayLength(audio);
        if (count <= 0) {
            return env->NewByteArray(0);
        }
        std::vector<float> pcm(count);
        env->GetFloatArrayRegion(audio, 0, count, pcm.data());
        if (env->ExceptionCheck()) return nullptr;
        std::unique_ptr<parakeet_result, decltype(&parakeet_result_free)> result(
            parakeet_transcribe_streamed(ctx, pcm.data(), count, 0, 0, -1), parakeet_result_free);
        if (!result || !result->text) {
            fail(env, "Parakeet GGUF inference failed");
            return nullptr;
        }
        const auto size = static_cast<jsize>(std::strlen(result->text));
        const auto out = env->NewByteArray(size);
        if (out && size > 0) {
            env->SetByteArrayRegion(out, 0, size, reinterpret_cast<const jbyte*>(result->text));
        }
        return out;
    } catch (const std::exception&) {
        fail(env, "Parakeet GGUF inference failed");
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_freespeak_engine_parakeet_ParakeetGgufNative_close(JNIEnv*, jobject, jlong handle) {
    parakeet_free(reinterpret_cast<parakeet_context*>(handle));
}
