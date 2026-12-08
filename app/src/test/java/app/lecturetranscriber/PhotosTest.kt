package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PhotosTest {
    @Test
    fun `photos_json の書き出しと読み取り`() {
        val list = listOf(PhotoEntry("100.jpg", 12.5), PhotoEntry("200.jpg", null))
        val back = PhotoJson.decode(PhotoJson.encode(list))
        assertEquals(list, back)
        assertNull(back[1].sec)
        assertEquals(12500L, back[0].ms)
    }

    @Test
    fun `壊れた photos_json は空`() {
        assertEquals(emptyList<PhotoEntry>(), PhotoJson.decode("{壊れた"))
        assertEquals(emptyList<PhotoEntry>(), PhotoJson.decode("{}"))
    }

    @Test
    fun `時刻つきは時刻順、時刻なしは末尾で撮影順`() {
        val sorted = PhotoStore.order(
            listOf(
                PhotoEntry("500.jpg", null),
                PhotoEntry("300.jpg", 40.0),
                PhotoEntry("400.jpg", null),
                PhotoEntry("100.jpg", 5.0),
            )
        )
        assertEquals(listOf("100.jpg", "300.jpg", "400.jpg", "500.jpg"), sorted.map { it.name })
    }

    @Test
    fun `追加・一覧・削除`() {
        val rec = Files.createTempDirectory("rec").toFile()
        try {
            val f1 = PhotoStore.newFile(rec, 1000)
            f1.writeBytes(byteArrayOf(1, 2, 3))
            PhotoStore.add(rec, f1.name, 7.0)
            // 同じミリ秒でも別の名前になる
            val f2 = PhotoStore.newFile(rec, 1000)
            assertEquals("1001.jpg", f2.name)
            f2.writeBytes(byteArrayOf(4))
            PhotoStore.add(rec, f2.name, null)
            // photos.json に無いファイルも時刻なしで出る
            File(PhotoStore.dir(rec), "9999.jpg").writeBytes(byteArrayOf(9))

            val list = PhotoStore.list(rec)
            assertEquals(listOf("1000.jpg", "1001.jpg", "9999.jpg"), list.map { it.name })
            assertEquals(7.0, list[0].sec!!, 0.0)
            assertNull(list[2].sec)

            PhotoStore.remove(rec, "1000.jpg")
            assertFalse(File(PhotoStore.dir(rec), "1000.jpg").exists())
            assertEquals(listOf("1001.jpg", "9999.jpg"), PhotoStore.list(rec).map { it.name })
        } finally {
            rec.deleteRecursively()
        }
    }

    @Test
    fun `ファイルが無い写真は一覧から外れる`() {
        val rec = Files.createTempDirectory("rec").toFile()
        try {
            PhotoStore.add(rec, "1.jpg", 1.0)
            assertTrue(PhotoStore.list(rec).isEmpty())
        } finally {
            rec.deleteRecursively()
        }
    }

    @Test
    fun `縮小の倍率は長い辺が上限以上に残る最大の2のべき乗`() {
        assertEquals(1, PhotoStore.sampleSize(800, 600, 1024))
        assertEquals(2, PhotoStore.sampleSize(4000, 3000, 1024))
        assertEquals(8, PhotoStore.sampleSize(4000, 3000, 500))
        assertEquals(1, PhotoStore.sampleSize(1024, 100, 1024))
    }

    @Test
    fun `本文の中にブックマークと写真が時刻順で入る`() {
        val lines = listOf(TranscriptLine(0, "a"), TranscriptLine(10_000, "b"), TranscriptLine(20_000, "c"))
        val items = TranscriptItems.build(lines, listOf(12_000L), listOf(PhotoMark(11_000, "p1.jpg"), PhotoMark(25_000, "p2.jpg")))
        val kinds = items.map {
            when (it) {
                is TranscriptItem.Line -> "L${it.index}"
                is TranscriptItem.Mark -> "M"
                is TranscriptItem.Photo -> "P${it.name}"
            }
        }
        // 印は、その時刻を含む行（開始が時刻以前の最後の行）の前に、時刻順で入る
        assertEquals(listOf("L0", "Pp1.jpg", "M", "L1", "Pp2.jpg", "L2"), kinds)
    }

    @Test
    fun `行が無いときは写真とブックマークを時刻順に並べる`() {
        val items = TranscriptItems.build(emptyList(), listOf(5_000L), listOf(PhotoMark(1_000, "a.jpg")))
        assertTrue(items[0] is TranscriptItem.Photo)
        assertTrue(items[1] is TranscriptItem.Mark)
    }
}
