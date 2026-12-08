package app.lecturetranscriber

/** 録音一覧の検索。Android に依存しない（JVM のユニットテスト対象）。 */
object RecordingSearch {
    /**
     * title・course・文字起こし本文のどれかに、空白区切りの語がすべて（AND）部分一致すれば true。
     * 大文字・小文字は区別しない。[courseFilter] が null でなければ、その科目の録音だけを通す。
     * [query] が空なら（科目の絞り込みだけで）全件が対象。
     */
    fun matches(
        title: String,
        course: String,
        transcriptText: String,
        query: String,
        courseFilter: String? = null,
    ): Boolean {
        if (courseFilter != null && course.trim() != courseFilter) return false
        val words = query.split(Regex("[\\s\\u3000]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        return words.all { w ->
            title.contains(w, ignoreCase = true) ||
                course.contains(w, ignoreCase = true) ||
                transcriptText.contains(w, ignoreCase = true)
        }
    }
}
