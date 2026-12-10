package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SummaryPreviewTest {
    @Test
    fun 概要の直後の本文を取る() {
        val md = "## 概要\n今日は**極限**の定義を学んだ。\n次に連続性を扱った。\n## 要点\n- 別の話\n"
        assertEquals("今日は極限の定義を学んだ。 次に連続性を扱った。", SummaryPreview.extract(md))
    }

    @Test
    fun 概要が箇条書きでも記号を除く() {
        val md = "# 概要\n- 一つ目\n* 二つ目\n1. 三つ目\n\n## 要点\n- x"
        assertEquals("一つ目 二つ目 三つ目", SummaryPreview.extract(md))
    }

    @Test
    fun 概要が無ければ最初の見出し以外の本文() {
        val md = "## 要点\n- 最初の要点\n- 次の要点\n## 用語\n- 用語A"
        assertEquals("最初の要点 次の要点", SummaryPreview.extract(md))
        assertEquals("見出しの無い本文", SummaryPreview.extract("見出しの無い本文\n"))
    }

    @Test
    fun 空ならnull() {
        assertNull(SummaryPreview.extract(""))
        assertNull(SummaryPreview.extract("  \n\n"))
        assertNull(SummaryPreview.extract("## 概要\n## 要点\n"))
    }
}
