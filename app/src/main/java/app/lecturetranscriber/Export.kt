package app.lecturetranscriber

/** 書き出しの形式。 */
enum class ExportKind(val label: String, val ext: String, val mime: String) {
    MARKDOWN("Markdown（.md）", "md", "text/markdown"),
    TEXT("テキスト（.txt）", "txt", "text/plain"),
    WAV("音声（.wav）", "wav", "audio/wav"),
    ZIP("まとめて ZIP", "zip", "application/zip"),
}

/** 書き出す文章の組み立て。Android に依存しない（JVM のユニットテスト対象）。 */
object ExportFormat {
    /**
     * Markdown を作る。タイトル・科目・日時・長さ、要約（[summary] があれば）、
     * 本文（時刻つき。★ブックマークと写真の位置の行を含む）、ブックマークの一覧の順。
     * [photoLinks] が true のとき、写真は `photos/<ファイル名>` への画像リンクにする（ZIP 用）。
     */
    fun markdown(
        title: String,
        course: String,
        startedAtText: String,
        durationText: String,
        summary: String?,
        lines: List<TranscriptLine>,
        bookmarksMs: List<Long>,
        photos: List<PhotoEntry>,
        photoLinks: Boolean,
    ): String = buildString {
        append("# ").append(title.ifBlank { "録音" }).append("\n\n")
        if (course.isNotBlank()) append("- 科目: ").append(course.trim()).append('\n')
        append("- 日時: ").append(startedAtText).append('\n')
        append("- 長さ: ").append(durationText).append("\n\n")

        if (!summary.isNullOrBlank()) {
            append("## 要約\n\n").append(summary.trim()).append("\n\n")
        }

        append("## 文字起こし\n\n")
        val marks = photos.mapNotNull { p -> p.ms?.let { PhotoMark(it, p.name) } }
        val items = TranscriptItems.build(lines, bookmarksMs, marks)
        if (items.isEmpty()) {
            append("（文字起こしはまだありません）\n\n")
        }
        for (item in items) {
            when (item) {
                is TranscriptItem.Line ->
                    append("**").append(TranscriptFormat.formatHms(item.line.startMs)).append("** ")
                        .append(item.line.text.replace('\n', ' ')).append("\n\n")
                is TranscriptItem.Mark ->
                    append("> ★ ").append(TranscriptFormat.formatHms(item.ms)).append("\n\n")
                is TranscriptItem.Photo -> {
                    val label = "📷 " + TranscriptFormat.formatHms(item.ms)
                    if (photoLinks) append("![").append(label).append("](photos/").append(item.name).append(")\n\n")
                    else append(label).append("\n\n")
                }
            }
        }

        // 時刻のない写真（録音のあとで足したもの）はリンクがあるときだけ末尾に並べる
        val untimed = photos.filter { it.sec == null }
        if (photoLinks && untimed.isNotEmpty()) {
            append("## 写真\n\n")
            for (p in untimed) append("![📷](photos/").append(p.name).append(")\n\n")
        }

        if (bookmarksMs.isNotEmpty()) {
            append("## ブックマーク\n\n")
            for (b in bookmarksMs.sorted()) append("- ★ ").append(TranscriptFormat.formatHms(b)).append('\n')
        }
    }.trimEnd() + "\n"

    /** 本文だけ。時刻は付けず、1 文 1 行。 */
    fun plainText(lines: List<TranscriptLine>): String =
        lines.joinToString("\n") { it.text.replace('\n', ' ') }.let { if (it.isEmpty()) "" else it + "\n" }

    /** ファイル名に使えない文字を `_` にして、長すぎたら切る。空なら「recording」。 */
    fun safeFileName(title: String): String {
        val cleaned = title.map { c -> if (c in "\\/:*?\"<>|" || c.isISOControl()) '_' else c }
            .joinToString("").trim().trim('.').take(60).trim()
        return cleaned.ifEmpty { "recording" }
    }
}
