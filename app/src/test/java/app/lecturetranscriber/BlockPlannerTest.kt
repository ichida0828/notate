package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BlockPlannerTest {
    private val rate = BlockPlanner.RATE

    @Test
    fun quietestCenter_無音の窓の中央を返す() {
        val pcm = ShortArray(10000) { 1000 }
        for (i in 4000 until 4500) pcm[i] = 0 // 500 サンプルの無音
        val c = BlockPlanner.quietestCenter(pcm, window = 200)
        assertTrue("c=$c", c in 4100..4400) // 無音の中に窓が収まる
    }

    @Test
    fun quietestCenter_同点なら中央に近いほう() {
        val pcm = ShortArray(1000) // 全部無音
        val c = BlockPlanner.quietestCenter(pcm, window = 100)
        assertEquals(500, c)
    }

    @Test
    fun quietestCenter_短い配列は中央() {
        assertEquals(5, BlockPlanner.quietestCenter(ShortArray(10), window = 100))
    }

    @Test
    fun nextBlockEnd_残りが短ければ最後まで() {
        val total = 300L * rate + 4L * rate // ブロック長 + 探索幅(5 秒) 以下
        val end = BlockPlanner.nextBlockEnd(0, total) { _, _ -> error("読まないはず") }
        assertEquals(total, end)
    }

    @Test
    fun nextBlockEnd_5分付近の前後5秒の中で静かな所で切る() {
        val total = 900L * rate
        val quietAt = 300L * rate + 2L * rate // 5 分 2 秒に無音
        val read = { from: Long, count: Int ->
            ShortArray(count) { i ->
                val pos = from + i
                if (abs(pos - quietAt) < 1000) 0 else 2000
            }
        }
        val end = BlockPlanner.nextBlockEnd(0, total, read = read)
        assertTrue("end=$end", abs(end - quietAt) <= BlockPlanner.WINDOW)
        assertTrue(end in (295L * rate)..(305L * rate))
    }

    @Test
    fun nextBlockEnd_繰り返すと全体を隙間なく覆う() {
        val total = 1500L * rate + 123 // 25 分ちょっと
        val read = { from: Long, count: Int -> ShortArray(count) { i -> if ((from + i) % 4000 < 300) 0 else 1500 } }
        var start = 0L
        val ends = ArrayList<Long>()
        while (start < total) {
            val end = BlockPlanner.nextBlockEnd(start, total, read = read)
            assertTrue("進まない: $start -> $end", end > start)
            assertTrue(end - start <= BlockPlanner.BLOCK_SAMPLES + BlockPlanner.SEARCH_RADIUS)
            ends.add(end)
            start = end
        }
        assertEquals(total, ends.last())
        assertEquals(5, ends.size) // 5 分ずつで 5 ブロック（25 分 + 端数は最後に吸収）
    }
}
