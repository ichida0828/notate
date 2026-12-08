package app.lecturetranscriber

/**
 * ブロックのセグメントを文単位に分ける。Android に依存しない（JVM のユニットテスト対象）。
 * 時刻はすべてミリ秒（呼び出し側が決めた基準。ブロック内でもファイル全体でもよい）。
 *
 * 単語（サブワード）がある場合は、文末記号・単語間の無音・長さの上限で切る。
 * 単語が無い場合は、セグメントの本文を文末記号で分け、時刻を文字数に比例して割り振る。
 */
object SentenceSplitter {
    /** 1 文の最大文字数 */
    const val MAX_CHARS = 80

    /** 1 文の最大の長さ（ミリ秒） */
    const val MAX_MS = 20_000L

    /** この長さ以上の無音（前の単語の終わり〜次の単語の始まり）で文を切る */
    const val GAP_MS = 700L

    private const val WORD_BOUNDARY = '▁'
    private const val SENTENCE_END = "。．！？!?"
    private const val CLOSERS = "」』）)】］\"'”’"
    private const val COMMAS = "、，,"

    fun split(segments: List<Segment>): List<Segment> {
        val out = ArrayList<Segment>()
        for (seg in segments) {
            val fromWords = if (seg.words.isNotEmpty()) splitByWords(seg) else null
            val result = fromWords ?: splitByText(seg)
            for (s in result) if (s.text.isNotBlank()) out.add(s)
        }
        return out
    }

    // ---- 単語がある場合 ----

    /** 補完後の単語（時刻は必ず入っている） */
    private class W(val text: String, val t0: Long, val t1: Long)

    /** 文字の時刻を割り当てるときの、DP を使う長さの上限（これを超えたら位置の割合で対応させる） */
    private const val DP_MAX = 4000

    private const val OPENERS = "「『（(【［“‘"

    /** 時刻の対応では無視する文字（空白・区切り記号・句読点・括弧など） */
    private fun isSkip(c: Char): Boolean {
        if (c.isWhitespace() || c == WORD_BOUNDARY) return true
        return when (Character.getType(c).toByte()) {
            Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION,
            Character.CONNECTOR_PUNCTUATION, Character.OTHER_PUNCTUATION,
            Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION -> true
            else -> false
        }
    }

    /**
     * 本文はセグメントの text を使い、単語は時刻を合わせるためだけに使う。
     * 単語の文字列とセグメントの text（空白・句読点を除く）を文字単位で並べ合わせて、各文字に時刻を割り当てる。
     */
    private fun splitByWords(seg: Segment): List<Segment>? {
        val text = seg.text
        val filled = fillTimes(seg)

        // セグメントの text の、時刻を割り当てる文字（位置と文字）
        val posT = ArrayList<Int>()
        for (i in text.indices) if (!isSkip(text[i])) posT.add(i)
        // 単語の文字と、その文字の時刻（単語の t0〜t1 を文字数で等分）
        val wch = StringBuilder()
        val wt0 = ArrayList<Long>()
        val wt1 = ArrayList<Long>()
        for (w in filled) {
            val cs = w.text.filter { !isSkip(it) }
            val n = cs.length
            for ((j, c) in cs.withIndex()) {
                wch.append(c)
                wt0.add(w.t0 + (w.t1 - w.t0) * j / n)
                wt1.add(w.t0 + (w.t1 - w.t0) * (j + 1) / n)
            }
        }
        val a = posT.size
        val b = wch.length
        if (a == 0 || b == 0) return null

        // 対応する単語の文字の番号（無ければ -1）
        val match = IntArray(a) { -1 }
        if (a > DP_MAX || b > DP_MAX) {
            for (k in 0 until a) match[k] = (k.toLong() * b / a).toInt().coerceAtMost(b - 1)
        } else {
            align(text, posT, wch, match)
        }

        // 文字ごとの時刻。対応が無い文字は前後の対応した文字の間を等分する
        val ct0 = LongArray(a)
        val ct1 = LongArray(a)
        var k = 0
        while (k < a) {
            if (match[k] >= 0) {
                ct0[k] = wt0[match[k]]
                ct1[k] = wt1[match[k]]
                k++
                continue
            }
            var e = k
            while (e < a && match[e] < 0) e++
            val left = if (k > 0) ct1[k - 1] else seg.t0Ms
            val right = maxOf(left, if (e < a) wt0[match[e]] else maxOf(seg.t1Ms, left))
            val cnt = e - k
            for (m in 0 until cnt) {
                ct0[k + m] = left + (right - left) * m / cnt
                ct1[k + m] = left + (right - left) * (m + 1) / cnt
            }
            k = e
        }

        // pos より前にある対象文字の数（= pos 以降で最初の対象文字の番号）
        val kBefore = IntArray(text.length + 1)
        run {
            var c = 0
            for (p in 0..text.length) {
                kBefore[p] = c
                if (p < text.length && !isSkip(text[p])) c++
            }
        }

        // 切る位置（text 内の位置）を集める
        val cuts = java.util.TreeSet<Int>()
        for (r in sentenceRanges(text)) cuts.add(r.last + 1)
        for (m in 0 until a - 1) {
            if (ct0[m + 1] - ct1[m] >= GAP_MS) {
                var cut = posT[m + 1]
                while (cut > posT[m] + 1 && text[cut - 1] in OPENERS) cut--
                cuts.add(cut)
            }
        }
        cuts.add(text.length)

        // 対象文字を含まない区間は前の文に含める
        val bases = ArrayList<IntArray>()
        var last = 0
        for (c in cuts) {
            if (c <= last) continue
            if (kBefore[c] > kBefore[last]) {
                bases.add(intArrayOf(last, c))
                last = c
            }
        }
        if (last < text.length && bases.isNotEmpty()) bases[bases.size - 1][1] = text.length

        val result = ArrayList<Segment>()
        for ((bs, be) in bases) {
            var s0 = bs
            while (s0 < be) {
                val kFirst = kBefore[s0]
                // 80 文字・20 秒の上限を超える最初の位置
                var limit = be
                for (p in s0 until be) {
                    val kk = kBefore[p]
                    if (p - s0 >= MAX_CHARS) { limit = p; break }
                    if (kk > kFirst && ct1[kk - 1] - ct0[kFirst] > MAX_MS) { limit = p; break }
                }
                var end = be
                if (limit < be) {
                    end = limit
                    var comma = -1
                    for (p in limit - 1 downTo s0 + 1) {
                        if (text[p - 1] in COMMAS) { comma = p; break }
                    }
                    if (comma > s0) {
                        end = comma
                    } else {
                        var bestGap = Long.MIN_VALUE
                        for (m in kFirst until kBefore[limit] - 1) {
                            val g = ct0[m + 1] - ct1[m]
                            if (g >= bestGap) {
                                bestGap = g
                                end = posT[m + 1]
                            }
                        }
                        if (end <= s0 || end > limit) end = limit
                    }
                }
                val kLast = kBefore[end] - 1
                if (kLast >= kFirst) {
                    result.add(Segment(tidy(text.substring(s0, end)), ct0[kFirst], maxOf(ct0[kFirst], ct1[kLast])))
                }
                s0 = end
            }
        }
        return result
    }

    /** text の対象文字（posT）と単語の文字列 wch を編集距離で並べ合わせ、match に対応する単語文字の番号を入れる。 */
    private fun align(text: String, posT: List<Int>, wch: CharSequence, match: IntArray) {
        val a = posT.size
        val b = wch.length
        val w = b + 1
        val d = ShortArray((a + 1) * w)
        for (j in 0..b) d[j] = j.toShort()
        for (i in 1..a) {
            d[i * w] = i.toShort()
            val ca = text[posT[i - 1]].lowercaseChar()
            for (j in 1..b) {
                val cost = if (ca == wch[j - 1].lowercaseChar()) 0 else 1
                val v = minOf(d[(i - 1) * w + j - 1] + cost, d[(i - 1) * w + j] + 1, d[i * w + j - 1] + 1)
                d[i * w + j] = v.toShort()
            }
        }
        var i = a
        var j = b
        while (i > 0 && j > 0) {
            val cost = if (text[posT[i - 1]].lowercaseChar() == wch[j - 1].lowercaseChar()) 0 else 1
            when {
                d[i * w + j].toInt() == d[(i - 1) * w + j - 1] + cost -> {
                    match[i - 1] = j - 1
                    i--
                    j--
                }
                d[i * w + j].toInt() == d[(i - 1) * w + j] + 1 -> i--
                else -> j--
            }
        }
    }

    /** 時刻の無い単語を、前後の単語の時刻から文字数に比例させて補う。 */
    private fun fillTimes(seg: Segment): List<W> {
        val ws = seg.words
        val n = ws.size
        val known = BooleanArray(n) { ws[it].t0Ms >= 0 && ws[it].t1Ms >= 0 }
        val t0 = LongArray(n) { ws[it].t0Ms }
        val t1 = LongArray(n) { maxOf(ws[it].t0Ms, ws[it].t1Ms) }
        var i = 0
        while (i < n) {
            if (known[i]) {
                i++
                continue
            }
            var j = i
            while (j < n && !known[j]) j++
            // i 以上 j 未満が時刻なし。両隣の時刻（無ければセグメントの時刻）の間を文字数で割る
            val left = if (i > 0) t1[i - 1] else seg.t0Ms
            val right = maxOf(left, if (j < n) t0[j] else maxOf(seg.t1Ms, left))
            val weights = (i until j).map { maxOf(1, ws[it].text.replace(WORD_BOUNDARY, ' ').trim().length) }
            val total = weights.sum()
            var acc = 0
            for (k in i until j) {
                t0[k] = left + (right - left) * acc / total
                acc += weights[k - i]
                t1[k] = left + (right - left) * acc / total
            }
            i = j
        }
        return List(n) { W(ws[it].text, t0[it], t1[it]) }
    }

    // ---- 単語が無い場合 ----

    private fun splitByText(seg: Segment): List<Segment> {
        val text = seg.text
        val n = text.length
        if (n == 0) return emptyList()
        val dur = maxOf(0L, seg.t1Ms - seg.t0Ms)
        // 20 秒を超えないよう、文字数の上限を時間からも決める
        val maxChars = if (dur > MAX_MS) maxOf(10, minOf(MAX_CHARS, (MAX_MS * n / dur).toInt())) else MAX_CHARS

        val pieces = ArrayList<IntRange>()
        for (r in sentenceRanges(text)) pieces.addAll(limitRange(text, r, maxChars))

        return pieces.map { r ->
            val a = seg.t0Ms + dur * r.first / n
            val b = seg.t0Ms + dur * (r.last + 1) / n
            Segment(tidy(text.substring(r.first, r.last + 1)), a, maxOf(a, b))
        }
    }

    /** 長い範囲を maxChars 以内に切る。直近の読点の後、無ければ maxChars の位置で切る。 */
    private fun limitRange(text: String, range: IntRange, maxChars: Int): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = range.first
        val end = range.last + 1
        while (end - start > maxChars) {
            val limit = start + maxChars
            var cut = -1
            for (p in limit - 1 downTo start) {
                if (text[p] in COMMAS) {
                    cut = p + 1
                    break
                }
            }
            if (cut <= start) cut = limit
            out.add(start until cut)
            start = cut
        }
        if (start < end) out.add(start until end)
        return out
    }

    // ---- 共通 ----

    /** 文末記号で本文を範囲に分ける（記号の後ろの閉じ括弧・続く記号は同じ文に含める）。 */
    internal fun sentenceRanges(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = 0
        var i = 0
        while (i < text.length) {
            if (isSentenceEnd(text, i)) {
                var j = i + 1
                while (j < text.length && (text[j] in CLOSERS || isSentenceEnd(text, j))) j++
                out.add(start until j)
                start = j
                i = j
            } else {
                i++
            }
        }
        if (start < text.length) out.add(start until text.length)
        return out
    }

    /** 英語の `.` は、数字の間や直後に英数字が続くとき（3.5、example.com）は文末にしない。 */
    private fun isSentenceEnd(text: String, i: Int): Boolean {
        val c = text[i]
        if (c in SENTENCE_END) return true
        if (c != '.') return false
        val next = if (i + 1 < text.length) text[i + 1] else return true
        return !(next.code < 128 && next.isLetterOrDigit())
    }

    /** 前後の空白を除き、日本語の文字どうしの間の空白を詰める。 */
    internal fun tidy(s: String): String {
        val t = s.trim().replace(Regex("\\s+"), " ")
        val sb = StringBuilder()
        for (i in t.indices) {
            val c = t[i]
            if (c == ' ' && i > 0 && i + 1 < t.length && t[i - 1].code >= 128 && t[i + 1].code >= 128) continue
            sb.append(c)
        }
        return sb.toString()
    }
}
