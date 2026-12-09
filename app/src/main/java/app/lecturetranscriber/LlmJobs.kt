package app.lecturetranscriber

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class LlmKind { SUMMARY, ASK, CARDS }

/** 1 件の録音に対する言語モデル処理の状態。 */
data class LlmJobState(
    /** 実行中、または直近に終わった処理の種類。 */
    val kind: LlmKind? = null,
    val running: Boolean = false,
    /** 「部分 2 / 5 を処理中」などの状況。 */
    val status: String = "",
    /** 途中経過（思考部分を除いた生成中の全文）。 */
    val stream: String = "",
    /** 質問の答え（終わったとき）。 */
    val result: String? = null,
    val error: String? = null,
    /** 終わるたびに増える（画面が結果を読み直す合図）。 */
    val finishedSeq: Int = 0,
)

/** ユーザーが中止した。 */
private class LlmCancelled : Exception()

/**
 * 言語モデルを使う処理（要約・質問・カード作成）を画面から切り離して動かす。
 * [TranscriptionJobs] と同じ作りで、画面を離れても続く。同時に動かせるのは全体で 1 本だけ。
 */
object LlmJobs {
    const val SUMMARY_FILE = "summary.md"

    private const val ASK_MAX_TOKENS = 1000
    private const val SAFETY_TOKENS = 200

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val _states = MutableStateFlow<Map<String, LlmJobState>>(emptyMap())
    val states: StateFlow<Map<String, LlmJobState>> = _states.asStateFlow()

    @Volatile private var runningId: String? = null
    @Volatile private var cancelRequested = false

    fun isRunning(id: String): Boolean = runningId == id
    fun anyRunning(): Boolean = runningId != null

    private fun update(id: String, f: (LlmJobState) -> LlmJobState) {
        _states.update { it + (id to f(it[id] ?: LlmJobState())) }
    }

    /** 中止を頼む。生成中のものはすぐ止まる。 */
    fun cancel(id: String) {
        if (runningId == id) {
            cancelRequested = true
            LlmEngine.abort()
        }
    }

    private fun begin(id: String, kind: LlmKind): Boolean {
        synchronized(lock) {
            // 文字起こしとは同時に動かさない（メモリの節約）
            if (runningId != null || TranscriptionJobs.anyRunning() || DiarizeJobs.anyRunning()) return false
            runningId = id
            cancelRequested = false
        }
        update(id) { LlmJobState(kind = kind, running = true, status = "モデルを読み込み中…", finishedSeq = it.finishedSeq) }
        return true
    }

    private fun end(id: String, error: String?, result: String? = null) {
        update(id) {
            it.copy(running = false, error = error, result = result, finishedSeq = it.finishedSeq + 1)
        }
        synchronized(lock) { runningId = null }
    }

    private fun launchJob(id: String, label: String, body: () -> String?) {
        scope.launch {
            var error: String? = null
            var result: String? = null
            try {
                result = body()
            } catch (_: LlmCancelled) {
                error = "中止しました"
            } catch (e: Throwable) {
                error = "$label に失敗: ${e.message ?: e.javaClass.simpleName}"
            }
            end(id, error, result)
        }
    }

    private fun checkCancel() {
        if (cancelRequested) throw LlmCancelled()
    }

    /** 生成して、中止されていたら例外にする。 */
    private fun generate(
        app: Context,
        messages: List<ChatMessage>,
        maxTokens: Int,
        temperature: Float,
        onText: (String) -> Unit = {},
    ): String {
        checkCancel()
        val r = LlmEngine.generate(app, messages, maxTokens, temperature, onText)
        if (r.aborted || cancelRequested) throw LlmCancelled()
        return r.text
    }

    private class Source(val dir: File, val info: SessionInfo, val lines: List<TranscriptLine>, val glossary: String)

    private fun loadSource(app: Context, id: String): Source {
        val dir = File(RecordingStore.root(app), id)
        val info = SessionStore.read(dir) ?: error("session.json を読めません")
        val f = File(dir, RecordingStore.TRANSCRIPT)
        val raw = if (f.isFile) TranscriptParser.parse(f.readText()) else emptyList()
        if (raw.isEmpty()) error("文字起こしがありません")
        // 話者を区別してあれば、各行を「名前: 本文」にして渡す
        val lines = Speakers.labelLines(raw, Speakers.read(dir))
        val entries = GlossaryStore.read(app, info.course)
        return Source(dir, info, lines, Glossary.promptSection(entries))
    }

    // ---------------------------------------------------------------- 要約

    /** 要約を始める。ほかの処理が動いているときは false。結果は録音フォルダの summary.md。 */
    fun summarize(context: Context, id: String, kind: SummaryKind): Boolean {
        val app = context.applicationContext
        if (!begin(id, LlmKind.SUMMARY)) return false
        launchJob(id, "要約") {
            val src = loadSource(app, id)
            val text = runSummary(app, id, src, kind)
            val out = File(src.dir, SUMMARY_FILE)
            out.writeText(text + "\n")
            null
        }
        return true
    }

    private fun runSummary(app: Context, id: String, src: Source, kind: SummaryKind): String {
        val nCtx = LlmEngine.nCtx(app)
        val maxOut = LlmEngine.MAX_OUTPUT_TOKENS
        val plain = TranscriptText.plain(src.lines)
        val totalEndMs = (src.info.durationSec * 1000).toLong()

        fun tokens(m: List<ChatMessage>) = LlmEngine.countTokens(app, m)
        fun limit() = nCtx - maxOut - SAFETY_TOKENS

        val full = tokens(LlmPrompts.summaryMessages(kind, plain, src.glossary, fromNotes = false))
        update(id) { it.copy(status = "要約しています…") }
        if (full <= limit()) {
            return generate(app, LlmPrompts.summaryMessages(kind, plain, src.glossary, false), maxOut, 0.3f) { t ->
                update(id) { it.copy(stream = t) }
            }
        }

        // 長い文字起こし: 部分ごとに要点メモ → メモをつないで最終の要約（map-reduce）
        val emptyNote = tokens(LlmPrompts.noteMessages(kind, "", "00:00:00〜00:00:00", 1, 1, src.glossary))
        val bodyTokens = (full - tokens(LlmPrompts.summaryMessages(kind, "", src.glossary, false))).coerceAtLeast(1)
        var chars = TranscriptText.charsForBudget(limit() - emptyNote, bodyTokens, plain.length)
        var chunks = TranscriptText.chunk(src.lines, chars, totalEndMs)
        // 見積もりが外れて 1 部分が入りきらないときは、小さく切り直す
        repeat(4) {
            val tooBig = chunks.any { c ->
                tokens(LlmPrompts.noteMessages(kind, c.text, TranscriptText.rangeLabel(c.startMs, c.endMs), 1, chunks.size, src.glossary)) > limit()
            }
            if (tooBig) {
                chars = (chars * 0.7).toInt().coerceAtLeast(300)
                chunks = TranscriptText.chunk(src.lines, chars, totalEndMs)
            }
        }

        val notes = ArrayList<String>()
        for ((i, c) in chunks.withIndex()) {
            val range = TranscriptText.rangeLabel(c.startMs, c.endMs)
            update(id) { it.copy(status = "部分 ${i + 1} / ${chunks.size}（$range）を要点メモにしています…") }
            val note = generate(app, LlmPrompts.noteMessages(kind, c.text, range, i + 1, chunks.size, src.glossary), maxOut, 0.3f) { t ->
                update(id) { s -> s.copy(stream = (notes + "### $range\n$t").joinToString("\n\n")) }
            }
            notes.add("### $range\n$note")
            update(id) { it.copy(stream = notes.joinToString("\n\n")) }
        }

        // メモが 1 回に入らないときは、メモどうしをさらにまとめる（最大 3 回）
        var current: List<String> = notes
        var round = 0
        while (round < 3 && tokens(LlmPrompts.summaryMessages(kind, current.joinToString("\n\n"), src.glossary, true)) > limit()) {
            round++
            val joined = current.joinToString("\n\n")
            val perToken = joined.length.toDouble() / tokens(LlmPrompts.mergeNotesMessages(joined, src.glossary)).coerceAtLeast(1)
            val groupChars = (limit() * perToken * 0.7).toInt().coerceAtLeast(500)
            val groups = ArrayList<String>()
            val cur = StringBuilder()
            for (n in current) {
                if (cur.isNotEmpty() && cur.length + n.length > groupChars) { groups.add(cur.toString()); cur.setLength(0) }
                if (cur.isNotEmpty()) cur.append("\n\n")
                cur.append(n)
            }
            if (cur.isNotEmpty()) groups.add(cur.toString())
            if (groups.size >= current.size) break // これ以上まとまらない
            current = groups.mapIndexed { gi, g ->
                update(id) { it.copy(status = "メモを整理しています（$round 回目 ${gi + 1} / ${groups.size}）…") }
                generate(app, LlmPrompts.mergeNotesMessages(g, src.glossary), maxOut, 0.3f)
            }
        }

        update(id) { it.copy(status = "メモをつないで最終の要約を作っています…", stream = "") }
        return generate(app, LlmPrompts.summaryMessages(kind, current.joinToString("\n\n"), src.glossary, true), maxOut, 0.3f) { t ->
            update(id) { it.copy(stream = t) }
        }
    }

    // ---------------------------------------------------------------- 質問

    /**
     * 質問する。[history] は今までの会話すべて（最後が今回のユーザーの質問）。毎回すべて渡すので、
     * KV キャッシュの再利用が効く。答えは [LlmJobState.result]（終わったとき）。
     */
    fun ask(context: Context, id: String, history: List<ChatMessage>): Boolean {
        val app = context.applicationContext
        if (!begin(id, LlmKind.ASK)) return false
        launchJob(id, "質問") {
            val src = loadSource(app, id)
            update(id) { it.copy(status = "考えています…") }
            val answer = runAsk(app, id, src, history)
            // 画面を閉じていても会話が残るよう、答えが出たらここで保存する
            if (answer.isNotBlank()) AskHistory.write(src.dir, history + ChatMessage.assistant(answer))
            answer
        }
        return true
    }

    private fun runAsk(app: Context, id: String, src: Source, history: List<ChatMessage>): String {
        val nCtx = LlmEngine.nCtx(app)
        fun fits(m: List<ChatMessage>) = LlmEngine.countTokens(app, m) + ASK_MAX_TOKENS + SAFETY_TOKENS <= nCtx

        fun build(body: String, isSummary: Boolean, hist: List<ChatMessage>) =
            listOf(ChatMessage.system(LlmPrompts.askSystem(body, src.glossary, isSummary))) + hist

        var messages = build(TranscriptText.withTimes(src.lines), false, history)
        if (!fits(messages)) {
            // 本文が長すぎる。要約があれば、本文の代わりに渡す
            val summary = File(src.dir, SUMMARY_FILE).takeIf { it.isFile }?.readText()?.trim().orEmpty()
            if (summary.isEmpty()) error("本文が長すぎて、このモデルでは一度に読めません。先に「要約する」で要約を作ってください")
            messages = build(summary, true, history)
        }
        // 会話が長くなって入りきらないときは、古いやり取りから落とす（最後の質問は残す）
        var hist = history
        while (!fits(messages) && hist.size > 1) {
            hist = hist.drop(if (hist.size >= 2 && hist[0].role == "user" && hist[1].role == "assistant") 2 else 1)
            messages = messages.take(1) + hist
        }
        if (!fits(messages)) error("質問が長すぎて入りきりません")
        return generate(app, messages, ASK_MAX_TOKENS, 0.3f) { t -> update(id) { it.copy(stream = t) } }
    }

    // ---------------------------------------------------------------- 単語カード

    fun makeCards(context: Context, id: String): Boolean {
        val app = context.applicationContext
        if (!begin(id, LlmKind.CARDS)) return false
        launchJob(id, "カード作成") {
            val src = loadSource(app, id)
            val nCtx = LlmEngine.nCtx(app)
            val maxOut = LlmEngine.MAX_OUTPUT_TOKENS
            fun fits(m: List<ChatMessage>) = LlmEngine.countTokens(app, m) + maxOut + SAFETY_TOKENS <= nCtx

            var messages = LlmPrompts.cardsMessages(TranscriptText.plain(src.lines), src.glossary, false)
            if (!fits(messages)) {
                val summary = File(src.dir, SUMMARY_FILE).takeIf { it.isFile }?.readText()?.trim().orEmpty()
                if (summary.isEmpty()) error("本文が長すぎて、このモデルでは一度に読めません。先に「要約する」で要約を作ってください")
                messages = LlmPrompts.cardsMessages(summary, src.glossary, true)
                if (!fits(messages)) error("要約でも長すぎて入りきりません")
            }
            update(id) { it.copy(status = "カードを作っています…") }
            val text = generate(app, messages, maxOut, 0.4f) { t -> update(id) { it.copy(stream = t) } }
            val cards = Cards.parse(text)
            if (cards.isEmpty()) error("カードを読み取れませんでした。もう一度試してください")
            Cards.write(src.dir, cards)
            null
        }
        return true
    }
}
