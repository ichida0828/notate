package app.lecturetranscriber

/**
 * Qwen3.5 などの思考ブロック（`<think>`…`</think>`）を出力から取り除く。Android に依存しない。
 *
 * 主な対策は CrispASR 側（チャットテンプレートに enable_thinking の分岐があるとき、
 * アシスタントの冒頭に空の `<think>\n\n</think>\n\n` を最初から入れる）。これはその保険で、
 * モデルが思考を出してしまった場合でも、結果にもストリーム表示にも出さない。
 */
object ThinkFilter {
    private const val OPEN = "<think>"
    private const val CLOSE = "</think>"
    private val BLOCK = Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)

    /**
     * 生の出力 [raw] から思考部分を除いた表示用の文字列を返す。
     * [streaming] が true のときは、まだ閉じていない思考と、タグの書きかけ（`<thi` など）も隠す。
     */
    fun strip(raw: String, streaming: Boolean): String {
        var s = BLOCK.replace(raw, "")
        // テンプレートが `<think>\n` まで入れていると、出力には閉じタグだけが現れる。閉じタグまでを捨てる
        val stray = s.indexOf(CLOSE)
        if (stray >= 0) s = s.substring(stray + CLOSE.length)
        // 閉じていない思考は、そこから先をすべて隠す
        val open = s.indexOf(OPEN)
        if (open >= 0) s = s.substring(0, open)
        if (streaming) s = dropPartialTag(s)
        return s.trimStart()
    }

    /** 末尾が `<think>` / `</think>` の書きかけなら、その分を落とす。 */
    private fun dropPartialTag(s: String): String {
        val maxLen = minOf(s.length, CLOSE.length - 1)
        for (len in maxLen downTo 1) {
            val tail = s.substring(s.length - len)
            if (OPEN.startsWith(tail) || CLOSE.startsWith(tail)) return s.substring(0, s.length - len)
        }
        return s
    }
}
