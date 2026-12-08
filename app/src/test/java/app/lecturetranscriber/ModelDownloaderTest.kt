package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelDownloaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // "abc" の SHA-256（既知の値）
    private val abcSha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun sha256を計算できる() {
        val f = tmp.newFile().apply { writeText("abc") }
        assertEquals(abcSha, ModelDownloader.sha256Hex(f))
    }

    @Test
    fun サイズとハッシュが一致すればnull() {
        val f = tmp.newFile().apply { writeText("abc") }
        assertNull(ModelDownloader.verify(f, 3, abcSha))
        assertNull(ModelDownloader.verify(f, 3, abcSha.uppercase()))
    }

    @Test
    fun サイズ違いとハッシュ違いはエラー() {
        val f = tmp.newFile().apply { writeText("abc") }
        assertNotNull(ModelDownloader.verify(f, 4, abcSha))
        assertNotNull(ModelDownloader.verify(f, 3, "0".repeat(64)))
    }

    @Test
    fun 期待値が定義どおり() {
        assertEquals(504498240L, ModelDownloader.EXPECTED_SIZE)
        assertEquals(64, ModelDownloader.EXPECTED_SHA256.length)
    }

    @Test
    fun 再開できるのは206で開始位置が合うときだけ() {
        assertTrue(ModelDownloader.isResumable(206, "bytes 100-999/1000", 100))
        assertFalse(ModelDownloader.isResumable(206, "bytes 0-999/1000", 100))
        assertFalse(ModelDownloader.isResumable(200, null, 100))
        assertFalse(ModelDownloader.isResumable(206, null, 100))
    }
}
