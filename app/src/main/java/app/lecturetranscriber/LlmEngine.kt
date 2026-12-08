package app.lecturetranscriber

import android.app.ActivityManager
import android.content.Context
import android.util.Log

/** 生成の結果。[text] は思考部分を除いた表示用の文字列。[aborted] は中止されたとき true（text は途中まで）。 */
class LlmResult(val text: String, val aborted: Boolean)

/**
 * 言語モデルを開いて使い回す。同時に動かすのは 1 本だけの前提。
 * メモリの節約のため、文字起こしのモデル（[Engine]）とは同時に開かない。
 */
object LlmEngine {
    /** 出力の上限（トークン）。 */
    const val MAX_OUTPUT_TOKENS = 1500

    private const val DEFAULT_CTX = 16384
    private const val MIN_CTX = 8192
    private val CTX_CANDIDATES = listOf(16384, 12288, 8192)

    @Volatile private var chat: NativeChat? = null
    private var openedKey: String? = null
    private var openedCtx = 0

    /**
     * 文脈長を決める。候補を大きい順に見て、メモリの見積もり（[estimate]、0 は不明）が
     * 端末の総メモリの 90% に収まる最初のものを選ぶ。どれも収まらなければ 8192。
     * 見積もりがすべて不明なら、総メモリ 6GB 以上で 16384、未満で 8192。
     */
    fun pickCtx(totalMemBytes: Long, estimate: (Int) -> Long): Int {
        val estimates = CTX_CANDIDATES.map { it to estimate(it) }
        if (estimates.all { it.second <= 0L }) {
            return if (totalMemBytes >= 6L * 1024 * 1024 * 1024) DEFAULT_CTX else MIN_CTX
        }
        val limit = (totalMemBytes * 0.9).toLong()
        return estimates.firstOrNull { it.second in 1..limit }?.first ?: MIN_CTX
    }

    /** モデルを開く（同じモデル・スレッド数なら使い回す）。 */
    @Synchronized
    private fun ensureOpen(context: Context): NativeChat {
        val model = AppSettings.llmModel(context)
        val file = LlmStore.file(context, model)
        if (!file.isFile) error("要約モデルがありません。設定から入れてください")
        CompatCheck.errorMessage(CpuInfo.read())?.let { error(it) }
        val threads = AppSettings.llmThreads(context)
        val key = "${model.id}/$threads"
        chat?.let { if (openedKey == key && it.isOpen) return it }
        closeLocked()
        // 文字起こしのモデルを先に閉じる
        Engine.close()

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val ctx = pickCtx(mi.totalMem) { n ->
            try { NativeChat.nativeMemoryEstimate(file.absolutePath, n) } catch (_: Throwable) { 0L }
        }
        Log.i("LlmEngine", "モデルを開く: ${model.id} threads=$threads n_ctx=$ctx")
        val c = NativeChat()
        c.open(file.absolutePath, threads, ctx)
        chat = c
        openedKey = key
        openedCtx = c.nCtx()
        return c
    }

    @Synchronized
    private fun closeLocked() {
        chat?.close()
        chat = null
        openedKey = null
        openedCtx = 0
    }

    /** 開いている言語モデルを閉じる（文字起こしを始めるときなど）。 */
    @Synchronized
    fun close() = closeLocked()

    /** モデルを開いて、文脈長（トークン）を返す。 */
    @Synchronized
    fun nCtx(context: Context): Int {
        ensureOpen(context)
        return openedCtx
    }

    @Synchronized
    fun countTokens(context: Context, messages: List<ChatMessage>): Int = ensureOpen(context).countTokens(messages)

    /** 実行中の生成を止める（別のスレッドから呼べる）。 */
    fun abort() {
        chat?.abort()
    }

    /**
     * 生成する（重い処理。バックグラウンドから呼ぶ）。
     * [onText] には、思考部分を除いた「ここまでの全文」を渡す。
     */
    @Synchronized
    fun generate(
        context: Context,
        messages: List<ChatMessage>,
        maxTokens: Int,
        temperature: Float,
        onText: (String) -> Unit = {},
    ): LlmResult {
        val c = ensureOpen(context)
        val raw = StringBuilder()
        var lastShown = ""
        val completed = c.generateStream(messages, maxTokens, temperature) { chunk ->
            raw.append(chunk)
            val shown = ThinkFilter.strip(raw.toString(), streaming = true)
            if (shown != lastShown) {
                lastShown = shown
                onText(shown)
            }
        }
        return LlmResult(ThinkFilter.strip(raw.toString(), streaming = false).trim(), aborted = !completed)
    }
}
