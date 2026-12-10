package app.lecturetranscriber

/** 録音一覧の検索。Android に依存しない（JVM のユニットテスト対象）。 */
object RecordingSearch {
    /** 空白（全角も）区切りの語に分ける。 */
    fun words(query: String): List<String> =
        query.split(Regex("[\\s\\u3000]+")).filter { it.isNotEmpty() }

    /**
     * title・course・文字起こし本文・要約のどれかに、空白区切りの語がすべて（AND）部分一致すれば true。
     * 大文字・小文字は区別しない。[courseFilter] が null でなければ、その科目の録音だけを通す。
     * [query] が空なら（科目の絞り込みだけで）全件が対象。
     */
    fun matches(
        title: String,
        course: String,
        transcriptText: String,
        query: String,
        courseFilter: String? = null,
        summaryText: String = "",
    ): Boolean {
        if (courseFilter != null && course.trim() != courseFilter) return false
        val words = words(query)
        if (words.isEmpty()) return true
        return words.all { w ->
            title.contains(w, ignoreCase = true) ||
                course.contains(w, ignoreCase = true) ||
                transcriptText.contains(w, ignoreCase = true) ||
                summaryText.contains(w, ignoreCase = true)
        }
    }

    /**
     * 本文の一致した行。すべての語を含む行があればそれだけ、無ければいずれかの語を含む行。
     * 大文字・小文字は区別しない。語が無ければ空。件数は絞らない（表示側で絞る）。
     */
    fun findHits(lines: List<TranscriptLine>, query: String): List<TranscriptLine> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        val all = lines.filter { l -> words.all { l.text.contains(it, ignoreCase = true) } }
        if (all.isNotEmpty()) return all
        return lines.filter { l -> words.any { l.text.contains(it, ignoreCase = true) } }
    }

    /** 要約で一致したと見せるか。要約にいずれかの語が含まれ、かつ本文の一致行が無いとき true。 */
    fun summaryMatched(summaryText: String, query: String, hits: List<TranscriptLine>): Boolean {
        if (hits.isNotEmpty()) return false
        val words = words(query)
        return words.isNotEmpty() && words.any { summaryText.contains(it, ignoreCase = true) }
    }

    /**
     * 一致語の前後だけを短く切り出す（改行は空白に）。切り詰めた側には「…」を付ける。
     * 一致語が無ければ先頭から切り出す。
     */
    fun excerpt(text: String, query: String, before: Int = 12, after: Int = 36): String {
        val flat = text.replace(Regex("\\s*\\n\\s*"), " ").trim()
        var pos = -1
        var len = 0
        for (w in words(query)) {
            val i = flat.indexOf(w, ignoreCase = true)
            if (i >= 0 && (pos < 0 || i < pos)) {
                pos = i
                len = w.length
            }
        }
        if (pos < 0) {
            pos = 0
            len = 0
        }
        val start = (pos - before).coerceAtLeast(0)
        val end = (pos + len + after).coerceAtMost(flat.length)
        return (if (start > 0) "…" else "") + flat.substring(start, end) + (if (end < flat.length) "…" else "")
    }

    /** 科目がしまわれているか（前後の空白は無視）。 */
    fun isArchived(course: String, archived: Set<String>): Boolean = course.trim() in archived

    /**
     * しまった科目の絞り込み。[archivedOnly] が false なら「しまっていないもの」（ホーム用）、
     * true なら「しまったものだけ」（しまった科目の画面用）。
     */
    fun <T> filterArchived(items: List<T>, archived: Set<String>, archivedOnly: Boolean, courseOf: (T) -> String): List<T> =
        items.filter { isArchived(courseOf(it), archived) == archivedOnly }
}
