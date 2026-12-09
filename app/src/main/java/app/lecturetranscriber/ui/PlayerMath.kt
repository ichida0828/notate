package app.lecturetranscriber.ui

/**
 * 再生バーの横位置（[x]、幅 [width]、左右の余白 [inset]）を 0〜1 の割合にする。
 * 幅が余白だけ以下なら 0。
 */
fun seekFraction(x: Float, width: Float, inset: Float = 0f): Float {
    val span = width - 2 * inset
    if (span <= 0f) return 0f
    return ((x - inset) / span).coerceIn(0f, 1f)
}

/** ★（ブックマーク）の位置を、長さ [durationMs] に対する 0〜1 の割合にする。長さが分からなければ空。 */
fun markFractions(bookmarksMs: List<Long>, durationMs: Long): List<Float> {
    if (durationMs <= 0L) return emptyList()
    return bookmarksMs.filter { it in 0..durationMs }.map { (it.toDouble() / durationMs).toFloat() }
}
