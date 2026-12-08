package app.lecturetranscriber

/** 生成されたトークン（UTF-8 として完結した文字列）を受け取る。生成スレッドから呼ばれる。 */
fun interface ChatTokenCallback {
    fun onToken(chunk: String)
}

/** 会話の 1 メッセージ。role は system / user / assistant。 */
data class ChatMessage(val role: String, val content: String) {
    companion object {
        fun system(s: String) = ChatMessage("system", s)
        fun user(s: String) = ChatMessage("user", s)
        fun assistant(s: String) = ChatMessage("assistant", s)
    }
}

/** CrispASR の会話 API（JNI）の薄いラッパー。 */
class NativeChat {
    private var handle: Long = 0L

    val isOpen: Boolean get() = handle != 0L

    /** モデルを開く。失敗時は RuntimeException。 */
    fun open(modelPath: String, threads: Int, nCtx: Int) {
        check(handle == 0L) { "すでに開いています" }
        handle = nativeOpen(modelPath, threads, nCtx)
    }

    /** 実際の文脈長（トークン）。 */
    fun nCtx(): Int = if (handle == 0L) 0 else nativeNCtx(handle)

    /** 生成する。戻り値は true = 最後まで、false = [abort] で中止。失敗時は RuntimeException。 */
    fun generateStream(messages: List<ChatMessage>, maxTokens: Int, temperature: Float, onToken: ChatTokenCallback): Boolean {
        check(handle != 0L) { "言語モデルが開かれていません" }
        val rc = nativeGenerate(handle, flatten(messages), maxTokens, temperature, onToken)
        return rc != ABORTED
    }

    /** 実行中の生成を止める（別のスレッドから呼べる）。 */
    fun abort() {
        val h = handle
        if (h != 0L) nativeAbort(h)
    }

    /** チャットテンプレートを適用したあとのトークン数。 */
    fun countTokens(messages: List<ChatMessage>): Int {
        check(handle != 0L) { "言語モデルが開かれていません" }
        return nativeCountTokens(handle, flatten(messages))
    }

    fun reset() {
        if (handle != 0L) nativeReset(handle)
    }

    fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            nativeClose(h)
        }
    }

    private fun flatten(messages: List<ChatMessage>): Array<String> =
        Array(messages.size * 2) { i -> messages[i / 2].let { if (i % 2 == 0) it.role else it.content } }

    private external fun nativeOpen(modelPath: String, threads: Int, nCtx: Int): Long
    private external fun nativeNCtx(handle: Long): Int
    private external fun nativeGenerate(
        handle: Long, messages: Array<String>, maxTokens: Int, temperature: Float, callback: ChatTokenCallback,
    ): Int
    private external fun nativeAbort(handle: Long)
    private external fun nativeCountTokens(handle: Long, messages: Array<String>): Int
    private external fun nativeReset(handle: Long)
    private external fun nativeClose(handle: Long)

    companion object {
        /** crispasr_chat.h の CRISPASR_CHAT_ERR_ABORTED */
        private const val ABORTED = 40

        init {
            System.loadLibrary("transcriber_jni")
        }

        /** モデルを読み込まずにメモリ使用量を見積もる（バイト）。見積もれなければ 0。 */
        @JvmStatic
        external fun nativeMemoryEstimate(modelPath: String, nCtx: Int): Long
    }
}
