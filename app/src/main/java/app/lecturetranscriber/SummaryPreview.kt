package app.lecturetranscriber

/** 一覧に出す要約の書き出し。Android に依存しない。 */
object SummaryPreview {
    private val HEADING = Regex("^\\s{0,3}#{1,6}\\s*(.*)$")
    private val BULLET = Regex("^\\s*(?:[-*+•・]|\\d+[.)])\\s+")

    /**
     * 要約（Markdown）から書き出しを作る。「概要」見出しの直後の本文を取り、
     * 無ければ最初の見出し以外の本文。Markdown の記号を除いて 1 つの文字列にする。空なら null。
     */
    fun extract(markdown: String): String? {
        val lines = markdown.lines()
        val idx = lines.indexOfFirst { l -> HEADING.matchEntire(l)?.groupValues?.get(1)?.contains("概要") == true }
        if (idx >= 0) {
            val body = lines.drop(idx + 1).takeWhile { HEADING.matches(it).not() }
            clean(body)?.let { return it }
        }
        // 概要が無い（または空）: 最初の見出し以外の本文から、次の見出しの手前まで
        val rest = lines.filter { !HEADING.matches(it) }
        val firstBody = lines.indexOfFirst { it.isNotBlank() && !HEADING.matches(it) }
        if (firstBody < 0) return null
        val body = lines.drop(firstBody).takeWhile { !HEADING.matches(it) }
        return clean(body) ?: clean(rest)
    }

    private fun clean(body: List<String>): String? {
        val text = body
            .map { l ->
                l.replace(BULLET, "")
                    .trim()
                    .removePrefix(">").trim()
                    .replace("**", "").replace("__", "").replace("`", "")
                    .replace(Regex("^#+\\s*"), "")
                    .replace(Regex("\\*([^*]+)\\*"), "$1")
            }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .trim()
        return text.ifEmpty { null }
    }
}
