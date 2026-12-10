package app.lecturetranscriber

/** 本文の一部分（長い文字起こしを分割したとき）。時刻はミリ秒。 */
data class TextChunk(val startMs: Long, val endMs: Long, val text: String)

/** 文字起こしを言語モデルに渡す形にする処理。Android に依存しない。 */
object TranscriptText {
    /** 行頭の時刻を除いた本文（1 行 1 文）。 */
    fun plain(lines: List<TranscriptLine>): String = lines.joinToString("\n") { it.text }

    /** 行頭に `[hh:mm:ss]` を付けた本文（質問用。根拠の時刻を答えさせるため）。 */
    fun withTimes(lines: List<TranscriptLine>): String =
        lines.joinToString("\n") { "[" + TranscriptFormat.formatHms(it.startMs) + "] " + it.text }

    /** 「00:12:30〜00:20:05」のような時刻の範囲。 */
    fun rangeLabel(startMs: Long, endMs: Long): String =
        TranscriptFormat.formatHms(startMs) + "〜" + TranscriptFormat.formatHms(endMs)

    /**
     * 行を [maxChars] 文字以内の部分に分ける（行の途中では切らない。1 行が長すぎるときだけ文字数で切る）。
     * 各部分の時刻は、含まれる行の開始時刻（終わりは次の部分の開始、最後は [totalEndMs]）。
     */
    fun chunk(lines: List<TranscriptLine>, maxChars: Int, totalEndMs: Long): List<TextChunk> {
        require(maxChars > 0)
        val groups = ArrayList<Pair<Long, String>>() // (開始時刻, 本文)
        val cur = StringBuilder()
        var curStart = 0L
        fun flush() {
            if (cur.isNotEmpty()) groups.add(curStart to cur.toString())
            cur.setLength(0)
        }
        for (line in lines) {
            var text = line.text
            if (text.isEmpty()) continue
            // 長すぎる 1 行は文字数で切る
            while (text.length > maxChars) {
                flush()
                groups.add(line.startMs to text.substring(0, maxChars))
                text = text.substring(maxChars)
            }
            val add = text.length + (if (cur.isEmpty()) 0 else 1)
            if (cur.isNotEmpty() && cur.length + add > maxChars) flush()
            if (cur.isEmpty()) curStart = line.startMs else cur.append('\n')
            cur.append(text)
        }
        flush()
        return groups.mapIndexed { i, (start, text) ->
            val end = if (i + 1 < groups.size) groups[i + 1].first else maxOf(totalEndMs, start)
            TextChunk(start, end, text)
        }
    }

    /**
     * 1 部分に入れてよい文字数。本文全体のトークン数・文字数から文字あたりのトークン数を求め、
     * 余裕（0.85 倍）を見て [tokenBudget] に収まる文字数にする。
     */
    fun charsForBudget(tokenBudget: Int, bodyTokens: Int, bodyChars: Int): Int {
        if (bodyTokens <= 0 || bodyChars <= 0) return maxOf(500, tokenBudget)
        val charsPerToken = bodyChars.toDouble() / bodyTokens
        return maxOf(500, (tokenBudget * charsPerToken * 0.85).toInt())
    }
}

/** 言語モデルへの指示文。 */
object LlmPrompts {
    private const val FACTS = "本文に書かれていない事実は書かない。推測で補わない。分からない項目は「記載なし」と書く。"

    /** 本文に話者名が付いているときの注意（付いていなければ無視される）。 */
    private const val SPEAKERS =
        "本文の各行は「話者名: 発言」の形のことがある。そのときは、ToDo の担当や発言者を書くとき、この話者名をそのまま使う。"

    private fun withGlossary(base: String, glossary: String): String =
        if (glossary.isBlank()) base else base + "\n\n" + glossary.trim()

    /** 最終の要約の指示（system）。[withSpeakers] は本文の各行に話者名が付いているとき。 */
    fun summarySystem(withSpeakers: Boolean, glossary: String): String {
        val body = """
あなたは講義や会議などの録音の文字起こしを要約するアシスタントです。次の見出しで、Markdown・日本語で出力してください。

## 概要
（3〜5 行）
## 要点
（箇条書き）
## 重要な用語と説明
（用語ごとに箇条書きで短く説明）
## 強調されたこと・試験やテストに関わりそうなこと
（箇条書き）
## 決まったこと・ToDo
（担当・期限が分かれば書く。無ければ見出しごと省く）
## 課題・締め切り・連絡事項
（日時は本文のとおりに書く。無ければ見出しごと省く）

""".trimIndent() + "\n\n" + (if (withSpeakers) SPEAKERS + "\n" else "") + FACTS
        return withGlossary(body, glossary)
    }

    /** 最終の要約を作る入力。[body] は本文、または部分ごとの要点メモをつないだもの。 */
    fun summaryMessages(withSpeakers: Boolean, body: String, glossary: String, fromNotes: Boolean): List<ChatMessage> {
        val intro = if (fromNotes) {
            "次は、長い文字起こしを部分ごとにまとめた要点メモです。これをもとに、全体の要約を作ってください。"
        } else {
            "次は文字起こしの本文です。要約してください。"
        }
        return listOf(ChatMessage.system(summarySystem(withSpeakers, glossary)), ChatMessage.user("$intro\n\n$body"))
    }

    /** 本文の 1 部分を要点メモにする入力。 */
    fun noteMessages(withSpeakers: Boolean, body: String, range: String, index: Int, total: Int, glossary: String): List<ChatMessage> {
        val system = withGlossary(
            "あなたは録音の文字起こしから要点メモを作るアシスタントです。日本語の箇条書きで、" +
                "要点・重要な用語とその説明・強調されたこと・課題や締め切りや連絡事項（日時はそのまま）・" +
                "決まったことや ToDo を、漏らさず簡潔に書いてください。" +
                (if (withSpeakers) SPEAKERS else "") + FACTS,
            glossary,
        )
        return listOf(
            ChatMessage.system(system),
            ChatMessage.user("これは全体を $total 分割した $index 番目（時刻 $range）です。要点メモを作ってください。\n\n$body"),
        )
    }

    /** メモどうしをさらに短くまとめる入力（メモが長すぎて 1 回に入らないとき）。 */
    fun mergeNotesMessages(notes: String, glossary: String): List<ChatMessage> {
        val system = withGlossary(
            "あなたは要点メモを整理するアシスタントです。次のメモを、情報を落とさないよう日本語の箇条書きにまとめ直してください。" +
                "各メモの先頭の時刻の範囲は残してください。$FACTS",
            glossary,
        )
        return listOf(ChatMessage.system(system), ChatMessage.user(notes))
    }

    /** 要約から録音の短い名前を作る入力。 */
    fun titleMessages(summary: String): List<ChatMessage> = listOf(
        ChatMessage.system(
            "録音の要約から、内容を表す短い題名を日本語で1つ作る。20字前後。" +
                "記号や『』・括弧、「講義」「録音」などの語は付けない。題名だけを1行で出力する。",
        ),
        ChatMessage.user(summary),
    )

    private const val TITLE_MAX = 30
    private val TITLE_PREFIX = Regex("^(題名|タイトル|題目|件名)\\s*[:：]\\s*")
    private const val TITLE_QUOTES = "「」『』\"'“”‘’`*#（）()[]【】<>＜＞ 　"

    /** モデルの出力から題名を取り出す。1行目だけ使い、前後の記号・引用符・「題名：」を除いて 30 字で切る。空なら空文字。 */
    fun cleanTitle(raw: String): String {
        val first = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
        var t = first.trim { it in TITLE_QUOTES }
        t = TITLE_PREFIX.replace(t, "")
        t = t.trim { it in TITLE_QUOTES }
        return t.take(TITLE_MAX).trim()
    }

    /** 質問用の system。[body] は時刻付きの本文、または要約。 */
    fun askSystem(body: String, glossary: String, isSummary: Boolean): String {
        val kind = if (isSummary) "要約（本文が長いため、本文の代わりに要約を渡します）" else "文字起こしの本文（行頭は `[hh:mm:ss]` の時刻）"
        val base = "あなたは録音された講義や会議について質問に答えるアシスタントです。" +
            "次の${kind}だけを根拠に、日本語で簡潔に答えてください。" +
            (if (isSummary) "" else "答えの根拠になった箇所の時刻を `[hh:mm:ss]` の形で添えてください。") +
            "本文に書かれていないことは「本文からは分かりません」と答えてください。" +
            "本文の各行が「話者名: 発言」の形のときは、誰の発言かも答えに含めてください。"
        return withGlossary(base, glossary) + "\n\n---\n" + body
    }
}
