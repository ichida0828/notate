package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTest {
    @Test
    fun 太字を分ける() {
        assertEquals(
            listOf(MdSpan("これは", false), MdSpan("重要", true), MdSpan("です", false)),
            Markdown.inline("これは**重要**です"),
        )
    }

    @Test
    fun 閉じていない太字はそのまま残す() {
        assertEquals(listOf(MdSpan("a **b", false)), Markdown.inline("a **b"))
    }

    @Test
    fun 見出しと箇条書きと段落を読む() {
        val blocks = Markdown.parse("## 概要\n本文です\n\n- 項目1\n  - 入れ子\n1. 番号付き\n\n")
        assertEquals(
            listOf(
                MdBlock.Heading(2, listOf(MdSpan("概要", false))),
                MdBlock.Paragraph(listOf(MdSpan("本文です", false))),
                MdBlock.Blank,
                MdBlock.Bullet(0, "•", listOf(MdSpan("項目1", false))),
                MdBlock.Bullet(1, "•", listOf(MdSpan("入れ子", false))),
                MdBlock.Bullet(0, "1.", listOf(MdSpan("番号付き", false))),
            ),
            blocks,
        )
    }
}
