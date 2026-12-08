// CrispASR のセッション C API を Kotlin（NativeTranscriber）から呼ぶための JNI。
#include <jni.h>
#include <android/log.h>

#include <string>
#include <vector>

#include "crispasr_session.h"

#define LOG_TAG "transcriber_jni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// 保留中の Java 例外を投げる（既に投げていれば何もしない）
void throw_runtime(JNIEnv* env, const char* msg) {
    if (env->ExceptionCheck()) return;
    jclass cls = env->FindClass("java/lang/RuntimeException");
    if (cls) {
        env->ThrowNew(cls, msg);
        env->DeleteLocalRef(cls);
    }
}

std::string to_std_string(JNIEnv* env, jstring s) {
    if (!s) return std::string();
    const char* c = env->GetStringUTFChars(s, nullptr);
    if (!c) return std::string();
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_app_lecturetranscriber_NativeTranscriber_nativeOpen(
    JNIEnv* env, jobject /*thiz*/, jstring model_path, jint n_threads) {
    std::string path = to_std_string(env, model_path);
    if (path.empty()) {
        throw_runtime(env, "モデルのパスが空です");
        return 0;
    }
    try {
        crispasr_session* s = crispasr_session_open(path.c_str(), n_threads > 0 ? n_threads : 1);
        if (!s) {
            throw_runtime(env, "モデルを開けませんでした（対応していない GGUF か、メモリ不足の可能性）");
            return 0;
        }
        return reinterpret_cast<jlong>(s);
    } catch (const std::exception& e) {
        LOGE("open: %s", e.what());
        throw_runtime(env, e.what());
    } catch (...) {
        throw_runtime(env, "モデルを開く際に不明な例外が発生しました");
    }
    return 0;
}

JNIEXPORT jstring JNICALL Java_app_lecturetranscriber_NativeTranscriber_nativeBackendName(
    JNIEnv* env, jobject /*thiz*/, jlong handle) {
    auto* s = reinterpret_cast<crispasr_session*>(handle);
    if (!s) return env->NewStringUTF("");
    const char* name = crispasr_session_backend(s);
    return env->NewStringUTF(name ? name : "");
}

// 戻り値は文字列配列で、3 要素ずつ（テキスト, 開始ミリ秒, 終了ミリ秒）の並び。
JNIEXPORT jobjectArray JNICALL Java_app_lecturetranscriber_NativeTranscriber_nativeTranscribe(
    JNIEnv* env, jobject /*thiz*/, jlong handle, jfloatArray pcm, jstring language) {
    auto* s = reinterpret_cast<crispasr_session*>(handle);
    if (!s) {
        throw_runtime(env, "セッションが開かれていません");
        return nullptr;
    }
    if (!pcm) {
        throw_runtime(env, "音声データがありません");
        return nullptr;
    }
    const jsize n = env->GetArrayLength(pcm);
    if (n <= 0) {
        throw_runtime(env, "音声データが空です");
        return nullptr;
    }
    std::string lang = to_std_string(env, language);

    std::vector<std::string> texts;
    std::vector<long long> t0s, t1s;
    {
        jfloat* samples = env->GetFloatArrayElements(pcm, nullptr);
        if (!samples) {
            throw_runtime(env, "音声データを読み出せませんでした");
            return nullptr;
        }
        crispasr_session_result* r = nullptr;
        try {
            r = crispasr_session_transcribe_lang(s, samples, static_cast<int>(n),
                                                 lang.empty() ? nullptr : lang.c_str());
        } catch (const std::exception& e) {
            LOGE("transcribe: %s", e.what());
        } catch (...) {
            LOGE("transcribe: unknown exception");
        }
        env->ReleaseFloatArrayElements(pcm, samples, JNI_ABORT);
        if (!r) {
            throw_runtime(env, "文字起こしに失敗しました（結果が NULL）");
            return nullptr;
        }
        const int ns = crispasr_session_result_n_segments(r);
        for (int i = 0; i < ns; ++i) {
            const char* t = crispasr_session_result_segment_text(r, i);
            texts.emplace_back(t ? t : "");
            // CrispASR の時刻は 10ms 単位（センチ秒）
            t0s.push_back(static_cast<long long>(crispasr_session_result_segment_t0(r, i)) * 10);
            t1s.push_back(static_cast<long long>(crispasr_session_result_segment_t1(r, i)) * 10);
        }
        crispasr_session_result_free(r);
    }

    jclass str_cls = env->FindClass("java/lang/String");
    if (!str_cls) return nullptr;
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(texts.size() * 3), str_cls, nullptr);
    env->DeleteLocalRef(str_cls);
    if (!out) return nullptr;
    for (size_t i = 0; i < texts.size(); ++i) {
        jstring a = env->NewStringUTF(texts[i].c_str());
        jstring b = env->NewStringUTF(std::to_string(t0s[i]).c_str());
        jstring c = env->NewStringUTF(std::to_string(t1s[i]).c_str());
        env->SetObjectArrayElement(out, static_cast<jsize>(i * 3), a);
        env->SetObjectArrayElement(out, static_cast<jsize>(i * 3 + 1), b);
        env->SetObjectArrayElement(out, static_cast<jsize>(i * 3 + 2), c);
        if (a) env->DeleteLocalRef(a);
        if (b) env->DeleteLocalRef(b);
        if (c) env->DeleteLocalRef(c);
    }
    return out;
}

JNIEXPORT void JNICALL Java_app_lecturetranscriber_NativeTranscriber_nativeClose(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong handle) {
    auto* s = reinterpret_cast<crispasr_session*>(handle);
    if (s) {
        // crispasr_session_close の宣言があるか確認済みの前提（無ければビルドエラーで気づく）
        crispasr_session_close(s);
    }
}

}  // extern "C"
