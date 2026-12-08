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

// 不正な UTF-8 のバイトを '?' に置き換える（NewStringUTF に不正な列を渡さないため）
std::string sanitize_utf8(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    size_t i = 0;
    while (i < in.size()) {
        const unsigned char c = static_cast<unsigned char>(in[i]);
        size_t len = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 0;
        bool ok = len > 0 && i + len <= in.size();
        for (size_t k = 1; ok && k < len; ++k) {
            if ((static_cast<unsigned char>(in[i + k]) & 0xC0) != 0x80) ok = false;
        }
        if (ok) {
            out.append(in, i, len);
            i += len;
        } else {
            out.push_back('?');
            ++i;
        }
    }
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

// 戻り値は文字列配列で、セグメントごとに次の並びを続ける。
//   テキスト, 開始ミリ秒, 終了ミリ秒, 単語数 n, （単語のテキスト, 開始ミリ秒, 終了ミリ秒）× n
// 単語の時刻が負（時刻なし）のときは -1 のまま返す。単語のテキストは前後の空白や区切り記号も含めてそのまま。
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

    std::vector<std::string> flat;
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
            flat.emplace_back(t ? t : "");
            // CrispASR の時刻は 10ms 単位（センチ秒）
            flat.push_back(std::to_string(static_cast<long long>(crispasr_session_result_segment_t0(r, i)) * 10));
            flat.push_back(std::to_string(static_cast<long long>(crispasr_session_result_segment_t1(r, i)) * 10));
            int nw = crispasr_session_result_n_words(r, i);
            if (nw < 0) nw = 0;
            flat.push_back(std::to_string(nw));
            for (int j = 0; j < nw; ++j) {
                const char* wt = crispasr_session_result_word_text(r, i, j);
                flat.emplace_back(wt ? wt : "");
                const long long w0 = static_cast<long long>(crispasr_session_result_word_t0(r, i, j));
                const long long w1 = static_cast<long long>(crispasr_session_result_word_t1(r, i, j));
                flat.push_back(std::to_string(w0 < 0 ? -1LL : w0 * 10));
                flat.push_back(std::to_string(w1 < 0 ? -1LL : w1 * 10));
            }
        }
        crispasr_session_result_free(r);
    }

    jclass str_cls = env->FindClass("java/lang/String");
    if (!str_cls) return nullptr;
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(flat.size()), str_cls, nullptr);
    env->DeleteLocalRef(str_cls);
    if (!out) return nullptr;
    for (size_t i = 0; i < flat.size(); ++i) {
        jstring a = env->NewStringUTF(sanitize_utf8(flat[i]).c_str());
        env->SetObjectArrayElement(out, static_cast<jsize>(i), a);
        if (a) env->DeleteLocalRef(a);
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
