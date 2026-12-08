package app.lecturetranscriber

/** 文字起こし結果の整形。Android に依存しない（JVM のユニットテスト対象）。 */
object TranscriptFormat {
    /** ブロックの開始時刻（ミリ秒）を各セグメントの時刻に足す。 */
    fun shift(segments: List<Segment>, offsetMs: Long): List<Segment> =
        segments.map { it.copy(t0Ms = it.t0Ms + offsetMs, t1Ms = it.t1Ms + offsetMs) }

    /** ミリ秒を hh:mm:ss にする。 */
    fun formatHms(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d:%02d".format(total / 3600, total % 3600 / 60, total % 60)
    }

    /** `[hh:mm:ss] 本文` の行を作る。本文が空のセグメントは捨てる。各行の末尾は改行。 */
    fun lines(segments: List<Segment>): String = buildString {
        for (s in segments) {
            val text = s.text.trim()
            if (text.isEmpty()) continue
            append('[').append(formatHms(s.t0Ms)).append("] ").append(text).append('\n')
        }
    }

    /** 秒数を「1:23:45」または「5:07」の形にする（一覧・進捗表示用）。 */
    fun formatDuration(sec: Double): String {
        val t = sec.toLong().coerceAtLeast(0)
        return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60)
        else "%d:%02d".format(t / 60, t % 60)
    }
}
