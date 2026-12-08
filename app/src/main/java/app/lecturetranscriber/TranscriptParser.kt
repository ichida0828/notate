package app.lecturetranscriber

/** transcript.txt の 1 行（開始時刻と本文）。 */
data class TranscriptLine(val startMs: Long, val text: String)

/** transcript.txt（`[hh:mm:ss] 本文`）を行に分ける。Android に依存しない。 */
object TranscriptParser {
    private val LINE = Regex("^\\[(\\d{1,}):(\\d{2}):(\\d{2})]\\s?(.*)$")

    /** 形式に合わない行は直前の行の続き（改行でつなぐ）。先頭に時刻が無いときは 0 とする。 */
    fun parse(text: String): List<TranscriptLine> {
        val out = ArrayList<TranscriptLine>()
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd('\r')
            val m = LINE.matchEntire(line)
            if (m != null) {
                val (h, mi, s, body) = m.destructured
                val ms = ((h.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000
                out.add(TranscriptLine(ms, body.trim()))
            } else if (line.isBlank()) {
                continue
            } else if (out.isEmpty()) {
                out.add(TranscriptLine(0L, line.trim()))
            } else {
                val last = out.removeAt(out.size - 1)
                out.add(last.copy(text = if (last.text.isEmpty()) line.trim() else last.text + "\n" + line.trim()))
            }
        }
        return out
    }
}

/** 詳しい画面の本文リストの 1 項目。 */
sealed interface TranscriptItem {
    /** [index] は元の行の番号。 */
    data class Line(val index: Int, val line: TranscriptLine) : TranscriptItem

    /** ブックマーク（ミリ秒）。 */
    data class Mark(val ms: Long) : TranscriptItem
}

/** 本文リストの組み立てと再生位置の判定。Android に依存しない。 */
object TranscriptItems {
    /** ブックマークを、その時刻を含む行（開始が時刻以前の最後の行）の前に差し込む。行が無ければ末尾に並べる。 */
    fun build(lines: List<TranscriptLine>, bookmarksMs: List<Long>): List<TranscriptItem> {
        val before = HashMap<Int, MutableList<Long>>()
        val tail = ArrayList<Long>()
        for (b in bookmarksMs.sorted()) {
            if (lines.isEmpty()) {
                tail.add(b)
            } else {
                before.getOrPut(currentLine(lines, b).coerceAtLeast(0)) { ArrayList() }.add(b)
            }
        }
        val out = ArrayList<TranscriptItem>()
        for ((i, line) in lines.withIndex()) {
            before[i]?.forEach { out.add(TranscriptItem.Mark(it)) }
            out.add(TranscriptItem.Line(i, line))
        }
        tail.forEach { out.add(TranscriptItem.Mark(it)) }
        return out
    }

    /** 再生位置を含む行の番号（開始が位置以前の最後の行）。無ければ -1。 */
    fun currentLine(lines: List<TranscriptLine>, posMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= posMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
