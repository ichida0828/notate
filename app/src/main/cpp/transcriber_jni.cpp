// CrispASR のセッション C API を Kotlin（NativeTranscriber）から呼ぶための JNI。
#include <jni.h>
#include <android/log.h>

#include <string>
#include <vector>

#include "crispasr_chat.h"
#include "crispasr_session.h"

#include <atomic>
#include <cstdio>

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

// ============================================================================
// 会話（要約などに使う言語モデル）。Kotlin の NativeChat から呼ぶ。
// ============================================================================
namespace {

struct ChatHandle {
    crispasr_chat_session_t session = nullptr;
    std::atomic<bool> abort{false};
};

bool chat_abort_cb(void* user) {
    // true なら続行、false なら中止
    return !static_cast<ChatHandle*>(user)->abort.load();
}

// 文字列配列 [role, content, role, content, ...] を取り出す
struct ChatMessages {
    std::vector<std::string> store;
    std::vector<crispasr_chat_message> msgs;
};

bool read_messages(JNIEnv* env, jobjectArray arr, ChatMessages& out) {
    if (!arr) return false;
    const jsize n = env->GetArrayLength(arr);
    if (n % 2 != 0) return false;
    out.store.reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) {
        auto s = reinterpret_cast<jstring>(env->GetObjectArrayElement(arr, i));
        out.store.push_back(to_std_string(env, s));
        if (s) env->DeleteLocalRef(s);
    }
    for (jsize i = 0; i < n; i += 2) {
        out.msgs.push_back({out.store[static_cast<size_t>(i)].c_str(), out.store[static_cast<size_t>(i) + 1].c_str()});
    }
    return true;
}

// 末尾の「途中で切れた UTF-8」を除いた、送ってよい長さ
size_t complete_utf8_prefix(const std::string& s) {
    size_t n = s.size();
    // 末尾から最大 3 バイトさかのぼって、先頭バイトを探す
    for (size_t back = 1; back <= 3 && back <= n; ++back) {
        const unsigned char c = static_cast<unsigned char>(s[n - back]);
        if ((c & 0xC0) == 0x80) continue;  // 継続バイト
        size_t need = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 1;
        return back >= need ? n : n - back;
    }
    return n;
}

struct TokenCtx {
    JNIEnv* env;
    jobject cb;
    jmethodID mid;
    ChatHandle* h;
    std::string pending;
};

void emit(TokenCtx* c, const std::string& text) {
    if (text.empty()) return;
    jstring js = c->env->NewStringUTF(sanitize_utf8(text).c_str());
    if (!js) return;
    c->env->CallVoidMethod(c->cb, c->mid, js);
    c->env->DeleteLocalRef(js);
    if (c->env->ExceptionCheck()) c->h->abort.store(true);  // Kotlin 側の例外で止める（例外は残して戻る）
}

void on_token(const char* chunk, void* user) {
    auto* c = static_cast<TokenCtx*>(user);
    if (!chunk || c->env->ExceptionCheck()) return;
    c->pending.append(chunk);
    const size_t k = complete_utf8_prefix(c->pending);
    if (k == 0) return;
    std::string out = c->pending.substr(0, k);
    c->pending.erase(0, k);
    emit(c, out);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_app_lecturetranscriber_NativeChat_nativeOpen(
    JNIEnv* env, jobject /*thiz*/, jstring model_path, jint n_threads, jint n_ctx) {
    std::string path = to_std_string(env, model_path);
    if (path.empty()) {
        throw_runtime(env, "モデルのパスが空です");
        return 0;
    }
    try {
        crispasr_chat_open_params p;
        crispasr_chat_open_params_default(&p);
        p.n_threads = n_threads > 0 ? n_threads : 1;
        p.n_threads_batch = p.n_threads;
        p.n_ctx = n_ctx > 0 ? n_ctx : 0;
        p.n_gpu_layers = 0;  // Android では CPU のみ
        crispasr_chat_error err{};
        crispasr_chat_session_t s = crispasr_chat_open(path.c_str(), &p, &err);
        if (!s) {
            std::string m = std::string("言語モデルを開けませんでした: ") + err.message;
            throw_runtime(env, m.c_str());
            return 0;
        }
        auto* h = new ChatHandle();
        h->session = s;
        crispasr_chat_set_abort_callback(s, chat_abort_cb, h);
        return reinterpret_cast<jlong>(h);
    } catch (const std::exception& e) {
        LOGE("chat open: %s", e.what());
        throw_runtime(env, e.what());
    } catch (...) {
        throw_runtime(env, "言語モデルを開く際に不明な例外が発生しました");
    }
    return 0;
}

JNIEXPORT jint JNICALL Java_app_lecturetranscriber_NativeChat_nativeNCtx(JNIEnv*, jobject, jlong handle) {
    auto* h = reinterpret_cast<ChatHandle*>(handle);
    return h ? crispasr_chat_n_ctx(h->session) : 0;
}

// 戻り値: 0 = 完了、40 = 中止。失敗時は RuntimeException。
JNIEXPORT jint JNICALL Java_app_lecturetranscriber_NativeChat_nativeGenerate(
    JNIEnv* env, jobject /*thiz*/, jlong handle, jobjectArray messages, jint max_tokens, jfloat temperature,
    jobject callback) {
    auto* h = reinterpret_cast<ChatHandle*>(handle);
    if (!h) {
        throw_runtime(env, "言語モデルが開かれていません");
        return -1;
    }
    ChatMessages cm;
    if (!read_messages(env, messages, cm)) {
        throw_runtime(env, "メッセージの形式が不正です");
        return -1;
    }
    jclass cls = env->GetObjectClass(callback);
    jmethodID mid = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)V");
    env->DeleteLocalRef(cls);
    if (!mid) {
        throw_runtime(env, "コールバックが不正です");
        return -1;
    }
    crispasr_chat_generate_params gp;
    crispasr_chat_generate_params_default(&gp);
    gp.max_tokens = max_tokens > 0 ? max_tokens : 256;
    gp.temperature = temperature;
    gp.repeat_penalty = 1.05f;
    h->abort.store(false);
    TokenCtx ctx{env, callback, mid, h, std::string()};
    crispasr_chat_error err{};
    int32_t rc = -1;
    try {
        rc = crispasr_chat_generate_stream(h->session, cm.msgs.data(), cm.msgs.size(), &gp, on_token, &ctx, &err);
    } catch (const std::exception& e) {
        LOGE("chat generate: %s", e.what());
        snprintf(err.message, sizeof(err.message), "%s", e.what());
    } catch (...) {
        snprintf(err.message, sizeof(err.message), "不明な例外");
    }
    // 残りのバイトを送る（不正な列は '?' に置き換わる）
    if (!ctx.pending.empty() && !env->ExceptionCheck()) emit(&ctx, ctx.pending);
    if (env->ExceptionCheck()) return -1;  // Kotlin 側の例外をそのまま伝える
    if (rc == 0) return 0;
    if (rc == CRISPASR_CHAT_ERR_ABORTED || err.code == CRISPASR_CHAT_ERR_ABORTED) return CRISPASR_CHAT_ERR_ABORTED;
    std::string m = std::string("生成に失敗しました: ") + err.message;
    throw_runtime(env, m.c_str());
    return -1;
}

// 別スレッドから呼べる（セッションのロックを取らない）
JNIEXPORT void JNICALL Java_app_lecturetranscriber_NativeChat_nativeAbort(JNIEnv*, jobject, jlong handle) {
    auto* h = reinterpret_cast<ChatHandle*>(handle);
    if (h) h->abort.store(true);
}

JNIEXPORT jint JNICALL Java_app_lecturetranscriber_NativeChat_nativeCountTokens(
    JNIEnv* env, jobject, jlong handle, jobjectArray messages) {
    auto* h = reinterpret_cast<ChatHandle*>(handle);
    if (!h) {
        throw_runtime(env, "言語モデルが開かれていません");
        return -1;
    }
    ChatMessages cm;
    if (!read_messages(env, messages, cm)) {
        throw_runtime(env, "メッセージの形式が不正です");
        return -1;
    }
    crispasr_chat_error err{};
    int32_t n = crispasr_chat_count_tokens(h->session, cm.msgs.data(), cm.msgs.size(), &err);
    if (n < 0) {
        std::string m = std::string("トークン数を数えられませんでした: ") + err.message;
        throw_runtime(env, m.c_str());
    }
    return n;
}

JNIEXPORT void JNICALL Java_app_lecturetranscriber_NativeChat_nativeReset(JNIEnv* env, jobject, jlong handle) {
    auto* h = reinterpret_cast<ChatHandle*>(handle);
    if (!h) return;
    crispasr_chat_error err{};
    if (crispasr_chat_reset(h->session, &err) != 0) {
        std::string m = std::string("リセットに失敗しました: ") + err.message;
        throw_runtime(env, m.c_str());
    }
}

JNIEXPORT void JNICALL Java_app_lecturetranscriber_NativeChat_nativeClose(JNIEnv*, jobject, jlong handle) {
    auto* h = reinterpret_cast<ChatHandle*>(handle);
    if (!h) return;
    h->abort.store(true);
    crispasr_chat_close(h->session);
    delete h;
}

// モデルを読み込まずにメモリ使用量を見積もる（使えなければ 0）。上限寄りの見積もり。
JNIEXPORT jlong JNICALL Java_app_lecturetranscriber_NativeChat_nativeMemoryEstimate(
    JNIEnv* env, jclass, jstring model_path, jint n_ctx) {
    std::string path = to_std_string(env, model_path);
    if (path.empty()) return 0;
    try {
        crispasr_chat_open_params p;
        crispasr_chat_open_params_default(&p);
        p.n_ctx = n_ctx;
        crispasr_chat_error err{};
        return static_cast<jlong>(crispasr_chat_memory_estimate(path.c_str(), &p, &err));
    } catch (...) {
        return 0;
    }
}

}  // extern "C"
