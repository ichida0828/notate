package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GlossaryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val fourier = GlossaryEntry("フーリエ変換", listOf("フーリエ返還", "不一利得変換"))

    @Test
    fun 誤認識を正しい表記に置き換えて件数を返す() {
        val (out, n) = Glossary.replace("フーリエ返還と不一利得変換を使う。フーリエ返還。", listOf(fourier))
        assertEquals("フーリエ変換とフーリエ変換を使う。フーリエ変換。", out)
        assertEquals(3, n)
    }

    @Test
    fun 誤認識が無ければ件数0で変わらない() {
        val (out, n) = Glossary.replace("何もない文章", listOf(fourier))
        assertEquals("何もない文章", out)
        assertEquals(0, n)
    }

    @Test
    fun 長い誤認識を先に置き換える() {
        val entries = listOf(GlossaryEntry("ABC", listOf("あ")), GlossaryEntry("XYZ", listOf("ああ")))
        val (out, n) = Glossary.replace("ああ", entries)
        assertEquals("XYZ", out)
        assertEquals(1, n)
    }

    @Test
    fun すでに正しい表記の一部になっている箇所は直さない() {
        val e = GlossaryEntry("フーリエ変換", listOf("フーリエ"))
        val (out, n) = Glossary.replace("フーリエ変換とフーリエ級数", listOf(e))
        assertEquals("フーリエ変換とフーリエ変換級数", out)
        assertEquals(1, n)
    }

    @Test
    fun 置き換えの結果をさらに置き換えない() {
        val entries = listOf(GlossaryEntry("B", listOf("A")), GlossaryEntry("C", listOf("B")))
        val (out, n) = Glossary.replace("A", entries)
        assertEquals("B", out)
        assertEquals(1, n)
    }

    @Test
    fun 本文の時刻には触れない() {
        val e = GlossaryEntry("十", listOf("00"))
        val (out, n) = Glossary.replaceInTranscript("[00:00:05] 00 です\n[00:01:00] あ", listOf(e))
        assertEquals("[00:00:05] 十 です\n[00:01:00] あ", out)
        assertEquals(1, n)
    }

    @Test
    fun 誤認識の区切りと空の項目の扱い() {
        assertEquals(listOf("a", "b", "c", "d"), Glossary.parseAliases("a, b，c、d,, "))
        assertEquals(emptyList<GlossaryEntry>(), Glossary.clean(listOf(GlossaryEntry("  ", listOf("x")))))
    }

    @Test
    fun 指示文に正しい表記と誤認識を入れる() {
        val s = Glossary.promptSection(listOf(fourier, GlossaryEntry("微分")))
        assertTrue(s.contains("フーリエ変換（よくある誤認識: フーリエ返還、不一利得変換）"))
        assertTrue(s.contains("- 微分\n"))
        assertEquals("", Glossary.promptSection(emptyList()))
    }

    @Test
    fun jsonで往復できる() {
        val list = listOf(fourier, GlossaryEntry("微分"))
        assertEquals(list, Glossary.fromJson(Glossary.toJson(list)))
        assertEquals(emptyList<GlossaryEntry>(), Glossary.fromJson("壊れている"))
    }

    @Test
    fun 科目名からファイル名を作る() {
        assertEquals("共通.json", Glossary.fileNameFor(""))
        assertEquals("数学.json", Glossary.fileNameFor(" 数学 "))
        assertEquals("a%2Fb.json", Glossary.fileNameFor("a/b"))
        assertEquals("%2Ehidden.json".lowercase(), Glossary.fileNameFor(".hidden").lowercase())
    }

    @Test
    fun 保存と読み込みと空での削除() {
        val dir = tmp.newFolder("g")
        GlossaryStore.write(dir, "数学", listOf(fourier))
        assertEquals(listOf(fourier), GlossaryStore.read(dir, "数学"))
        assertEquals(emptyList<GlossaryEntry>(), GlossaryStore.read(dir, ""))
        GlossaryStore.write(dir, "数学", emptyList())
        assertTrue(!File(dir, "数学.json").exists())
    }

    @Test
    fun 録音に適用すると元の本文を1回だけ残しtranscriptBytesを更新する() {
        val dir = tmp.newFolder("rec")
        val f = File(dir, "transcript.txt")
        f.writeText("[00:00:01] フーリエ返還です\n")
        SessionStore.write(dir, SessionInfo(startedAtMs = 1L, state = SessionInfo.STATE_FINISHED, transcriptBytes = f.length()))
        assertEquals(1, GlossaryStore.applyToRecording(dir, listOf(fourier)))
        assertEquals("[00:00:01] フーリエ変換です\n", f.readText())
        assertEquals("[00:00:01] フーリエ返還です\n", File(dir, "transcript.orig.txt").readText())
        assertEquals(f.length(), SessionStore.read(dir)!!.transcriptBytes)
        // 2 回目は元のファイルを上書きしない
        f.writeText("[00:00:01] 不一利得変換\n")
        assertEquals(1, GlossaryStore.applyToRecording(dir, listOf(fourier)))
        assertEquals("[00:00:01] フーリエ返還です\n", File(dir, "transcript.orig.txt").readText())
    }
}
