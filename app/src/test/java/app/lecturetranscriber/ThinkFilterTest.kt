package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkFilterTest {
    @Test
    fun 思考ブロックを取り除く() {
        assertEquals("答えです", ThinkFilter.strip("<think>\n考え中\n</think>\n\n答えです", streaming = false))
    }

    @Test
    fun 空の思考ブロックも取り除く() {
        assertEquals("本文", ThinkFilter.strip("<think>\n\n</think>\n\n本文", streaming = false))
    }

    @Test
    fun 思考が無ければそのまま() {
        assertEquals("## 概要\n本文", ThinkFilter.strip("## 概要\n本文", streaming = true))
    }

    @Test
    fun 閉じていない思考はストリーム中に隠す() {
        assertEquals("", ThinkFilter.strip("<think>\nまだ考え中", streaming = true))
        assertEquals("前置き", ThinkFilter.strip("前置き<think>考え中", streaming = true))
    }

    @Test
    fun タグの書きかけはストリーム中に隠す() {
        assertEquals("本文", ThinkFilter.strip("本文<thi", streaming = true))
        assertEquals("本文", ThinkFilter.strip("本文</thin", streaming = true))
        assertEquals("本文<thi", ThinkFilter.strip("本文<thi", streaming = false))
    }

    @Test
    fun 開きタグ無しの閉じタグまでを捨てる() {
        assertEquals("答え", ThinkFilter.strip("考えた内容\n</think>\n\n答え", streaming = false))
    }

    @Test
    fun 複数のブロックを取り除く() {
        assertEquals("AB", ThinkFilter.strip("<think>x</think>A<think>y</think>B", streaming = false))
    }
}
