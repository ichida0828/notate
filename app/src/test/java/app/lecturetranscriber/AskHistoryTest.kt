package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AskHistoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun 保存した会話を読み戻せる() {
        val dir = tmp.newFolder()
        val msgs = listOf(ChatMessage.user("試験範囲は？"), ChatMessage.assistant("第3章まで\n「改行」と\"引用符\"も"))
        AskHistory.write(dir, msgs)
        assertEquals(msgs, AskHistory.read(dir))
        assertFalse(File(dir, "${AskHistory.FILE}.tmp").exists())
    }

    @Test
    fun ファイルが無い_壊れているときは空() {
        val dir = tmp.newFolder()
        assertTrue(AskHistory.read(dir).isEmpty())
        File(dir, AskHistory.FILE).writeText("{壊れた")
        assertTrue(AskHistory.read(dir).isEmpty())
    }

    @Test
    fun 本人の質問と答え以外は読まない() {
        val json = """[{"role":"system","content":"x"},{"role":"user","content":"q"},{"role":"assistant","content":"a"}]"""
        assertEquals(listOf(ChatMessage.user("q"), ChatMessage.assistant("a")), AskHistory.fromJson(json))
    }

    @Test
    fun 空で書くか消すとファイルが無くなる() {
        val dir = tmp.newFolder()
        AskHistory.write(dir, listOf(ChatMessage.user("q")))
        AskHistory.write(dir, emptyList())
        assertFalse(File(dir, AskHistory.FILE).exists())
        AskHistory.write(dir, listOf(ChatMessage.user("q")))
        AskHistory.clear(dir)
        assertFalse(File(dir, AskHistory.FILE).exists())
    }
}
