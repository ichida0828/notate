package app.lecturetranscriber

/** 長い録音を約 5 分のブロックに切る計画。Android に依存しない（JVM のユニットテスト対象）。 */
object BlockPlanner {
    const val RATE = AudioUtils.SAMPLE_RATE
    const val BLOCK_SAMPLES = 300L * RATE   // 約 5 分
    const val SEARCH_RADIUS = 5 * RATE      // 5 分付近の前後 5 秒を探す
    const val WINDOW = RATE / 10            // 100ms の窓

    /**
     * pcm の中で、エネルギー（2 乗和）が最小の [window] サンプルの窓を探し、その中央のインデックスを返す。
     * 同点なら配列の中央に近いほうを選ぶ。pcm が窓より短いときは中央。
     */
    fun quietestCenter(pcm: ShortArray, window: Int = WINDOW): Int {
        if (pcm.size <= window) return pcm.size / 2
        var sum = 0L
        for (i in 0 until window) sum += sq(pcm[i])
        var bestSum = sum
        var bestStart = 0
        val mid = (pcm.size - window) / 2
        for (start in 1..pcm.size - window) {
            sum += sq(pcm[start + window - 1]) - sq(pcm[start - 1])
            if (sum < bestSum || (sum == bestSum && kotlin.math.abs(start - mid) < kotlin.math.abs(bestStart - mid))) {
                bestSum = sum
                bestStart = start
            }
        }
        return bestStart + window / 2
    }

    private fun sq(s: Short): Long = s.toLong() * s.toLong()

    /**
     * start から始まるブロックの終端（サンプル位置）を決める。
     * 残りが「ブロック長 + 探索幅」以下なら最後まで（極端に短い端数ブロックを作らない）。
     * それ以外は、start + ブロック長の前後 [radius] の中で最も静かな窓の中央。
     * [read] は (開始サンプル, 個数) で PCM16 を返す関数。
     */
    fun nextBlockEnd(
        start: Long,
        total: Long,
        blockLen: Long = BLOCK_SAMPLES,
        radius: Int = SEARCH_RADIUS,
        window: Int = WINDOW,
        read: (from: Long, count: Int) -> ShortArray,
    ): Long {
        if (total - start <= blockLen + radius) return total
        val from = start + blockLen - radius
        val pcm = read(from, radius * 2)
        return from + quietestCenter(pcm, window)
    }

    const val LIVE_BLOCK_SAMPLES = 30L * RATE  // 録音しながらの文字起こしのブロック長（約 30 秒）
    const val LIVE_RADIUS = 10 * RATE          // 30 秒の前後 10 秒（20〜40 秒）の中で切る

    /**
     * 録音中のブロックの終端。[available]（書き込み済みのサンプル数）が start + ブロック長 + 探索幅
     * （既定で 40 秒）に届くまでは null（まだ切れない）。届いたら、start + 20〜40 秒の中で最も静かな窓の中央。
     * 探索範囲がすべて書き込み済みになってから切るので、まだ書かれていない所は読まない。
     */
    fun liveBlockEnd(
        start: Long,
        available: Long,
        blockLen: Long = LIVE_BLOCK_SAMPLES,
        radius: Int = LIVE_RADIUS,
        window: Int = WINDOW,
        read: (from: Long, count: Int) -> ShortArray,
    ): Long? {
        if (available - start < blockLen + radius) return null
        val from = start + blockLen - radius
        return from + quietestCenter(read(from, radius * 2), window)
    }
}
