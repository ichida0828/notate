package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun 基本の形式を読む() {
        val cards = Cards.parse("Q: 微分とは ||| A: 変化率を求める操作\nQ: 積分とは ||| A: 面積を求める操作")
        assertEquals(listOf(Card("微分とは", "変化率を求める操作"), Card("積分とは", "面積を求める操作")), cards)
    }

    @Test
    fun 前置きと壊れた行と空行を読み飛ばす() {
        val text = """
            カードを作りました。

            1. Q: 一つ目 ||| A: 答え1
            - Q: 二つ目 ||| A: 答え2
            Q: 区切りなし A: 答え
            Q: 答えが空 |||
            Q: ||| A: 問いが空
            **Q: 太字 ||| A: 装飾付き**
        """.trimIndent()
        assertEquals(
            listOf(Card("一つ目", "答え1"), Card("二つ目", "答え2"), Card("太字", "装飾付き")),
            Cards.parse(text),
        )
    }

    @Test
    fun QとAが別の行でも読む() {
        // エミュレーターで LFM2.5-1.2B-JP が実際に出した形
        val text = "Q: スラック変数の役割は何ですか？\nA: 制約条件を等式化する。\n\nQ: 二つ目\n\nA: 答え2\nQ: 答えなし\n前置きの文"
        assertEquals(
            listOf(Card("スラック変数の役割は何ですか？", "制約条件を等式化する。"), Card("二つ目", "答え2")),
            Cards.parse(text),
        )
    }

    @Test
    fun 全角のコロンと区切りと重複() {
        val cards = Cards.parse("Ｑ：全角 ｜｜｜ Ａ：ぜんかく\nQ: 同じ ||| A: 一\nQ: 同じ ||| A: 二")
        assertEquals(listOf(Card("全角", "ぜんかく"), Card("同じ", "一")), cards)
    }

    @Test
    fun 答えの中に区切りがあっても二つに分ける() {
        val cards = Cards.parse("Q: 例 ||| A: a ||| b")
        assertEquals(1, cards.size)
        assertEquals("a ||| b", cards[0].a)
    }

    @Test
    fun まだだけの絞り込み() {
        val cards = listOf(Card("a", "1", true), Card("b", "2", false), Card("c", "3", null))
        assertEquals(listOf("b", "c"), Cards.deck(cards, onlyUnknown = true).map { it.q })
        assertEquals(3, Cards.deck(cards, onlyUnknown = false).size)
    }

    @Test
    fun jsonで往復できる() {
        val cards = listOf(Card("a", "1", true), Card("b", "2", false), Card("c", "3", null))
        val back = Cards.fromJson(Cards.toJson(cards))
        assertEquals(cards, back)
        assertNull(back[2].known)
        assertTrue(Cards.fromJson("壊れている").isEmpty())
    }

    @Test
    fun ファイルに保存して読む() {
        val dir = tmp.newFolder("c")
        assertTrue(Cards.read(dir).isEmpty())
        Cards.write(dir, listOf(Card("q", "a")))
        Cards.write(dir, listOf(Card("q2", "a2", true)))
        assertEquals(listOf(Card("q2", "a2", true)), Cards.read(dir))
    }
}
