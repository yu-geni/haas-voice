// JNI bridge to haas-gguf, the official C++ runtime for Haas-ja models.
//
// haas-gguf ships as a command-line tool whose offline path (transcribe_offline, with the
// split at quiet points for audio over 30 s) lives in main.cpp. Including main.cpp here, with
// its main() renamed, lets the app call that exact code path while the model stays loaded.
#include <jni.h>

#include <android/log.h>

#include <memory>
#include <optional>
#include <string>
#include <vector>

// Everything main.cpp includes, before the define below, so that no header sees it.
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <filesystem>
#include <fstream>
#include <limits>
#include <memory>
#include <optional>
#include <set>
#include <stdexcept>
#include <string>
#include <thread>
#include <utility>
#include <vector>
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#endif
#include "boosting.h"
#include "decoder.h"
#include "encoder.h"
#include "live.h"
#include "mel.h"
#include "model.h"
#include "npy.h"
#include "tokenizer.h"
#include "wav.h"

#define main haas_gguf_cli_main
#include "main.cpp"
#undef main

namespace {

constexpr double kChunkSeconds = 30.0;

struct Handle {
    Model model;
};

void android_log(ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) __android_log_write(ANDROID_LOG_WARN, "haas-gguf", text);
}

void throw_java(JNIEnv *env, const char *message) {
    jclass cls = env->FindClass("java/lang/RuntimeException");
    if (cls) env->ThrowNew(cls, message);
}

std::string to_string(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Java's modified UTF-8 cannot carry 4-byte sequences; build the string from UTF-16 instead.
jstring to_jstring(JNIEnv *env, const std::string &s) {
    std::u16string u;
    u.reserve(s.size());
    for (size_t i = 0; i < s.size();) {
        unsigned char c = (unsigned char)s[i];
        uint32_t cp;
        size_t n;
        if (c < 0x80) cp = c, n = 1;
        else if ((c >> 5) == 0x6) cp = c & 0x1f, n = 2;
        else if ((c >> 4) == 0xe) cp = c & 0x0f, n = 3;
        else if ((c >> 3) == 0x1e) cp = c & 0x07, n = 4;
        else { ++i; continue; }
        if (i + n > s.size()) break;
        for (size_t k = 1; k < n; ++k) cp = (cp << 6) | ((unsigned char)s[i + k] & 0x3f);
        i += n;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            u.push_back((char16_t)(0xd800 + (cp >> 10)));
            u.push_back((char16_t)(0xdc00 + (cp & 0x3ff)));
        } else {
            u.push_back((char16_t)cp);
        }
    }
    return env->NewString(reinterpret_cast<const jchar *>(u.data()), (jsize)u.size());
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_haasvoice_HaasNative_nativeLoad(JNIEnv *env, jclass, jstring path, jint threads) {
    try {
        ggml_log_set(android_log, nullptr);
        auto h = std::make_unique<Handle>();
        load_model(h->model, to_string(env, path), "cpu", threads > 0 ? threads : 4);
        return reinterpret_cast<jlong>(h.release());
    } catch (const std::exception &e) {
        throw_java(env, e.what());
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_haasvoice_HaasNative_nativeFree(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Handle *>(handle);
}

// samples: mono float32 at 16 kHz. mode: "verbatim", "intended", or "" for the model default.
// words: custom vocabulary entries ("written=reading1,reading2"), may be empty.
extern "C" JNIEXPORT jstring JNICALL
Java_io_github_haasvoice_HaasNative_nativeTranscribe(JNIEnv *env, jclass, jlong handle, jfloatArray samples,
                                                     jstring mode, jobjectArray words) {
    auto *h = reinterpret_cast<Handle *>(handle);
    if (!h) {
        throw_java(env, "model is not loaded");
        return nullptr;
    }
    try {
        const jsize n = env->GetArrayLength(samples);
        std::vector<float> audio((size_t)n);
        env->GetFloatArrayRegion(samples, 0, n, audio.data());
        if (audio.size() < 2 * (size_t)h->model.hp.hop_length) return to_jstring(env, "");

        const std::vector<float> mode_vec = mode_vector(h->model, to_string(env, mode));
        const std::vector<float> film;  // no focus mode

        std::vector<std::string> specs;
        const jsize count = words ? env->GetArrayLength(words) : 0;
        for (jsize i = 0; i < count; ++i) {
            auto s = static_cast<jstring>(env->GetObjectArrayElement(words, i));
            std::string spec = to_string(env, s);
            env->DeleteLocalRef(s);
            if (!spec.empty()) specs.push_back(spec);
        }
        std::unique_ptr<Vocabulary> vocab;
        std::unique_ptr<TextEncoder> text_enc;
        std::unique_ptr<BoostingTree> boost;
        if (!specs.empty()) {
            vocab = std::make_unique<Vocabulary>(Vocabulary::parse(specs));
            if (!vocab->empty()) {
                text_enc = std::make_unique<TextEncoder>(h->model);
                boost = std::make_unique<BoostingTree>(*vocab, *text_enc);
            } else {
                vocab.reset();
            }
        }

        const Run r = transcribe_offline(h->model, audio, mode_vec, film, vocab.get(), boost.get(), kChunkSeconds, "");
        return to_jstring(env, r.text);
    } catch (const std::exception &e) {
        throw_java(env, e.what());
        return nullptr;
    }
}
