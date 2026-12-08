package app.lecturetranscriber

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** モデルのダウンロード（Range での再開、サイズと SHA-256 の確認つき）。 */
object ModelDownloader {
    const val URL_STRING =
        "https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF/resolve/main/cohere-transcribe-2-nano-q8_0.gguf"
    const val EXPECTED_SIZE = 504498240L
    const val EXPECTED_SHA256 = "190d17c4cc5eb57cea55d4b8dae41ec1c033c6f7e8a7bd1efcd526d0cc4e9037"

    private const val MAX_REDIRECTS = 8

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** サイズとハッシュが一致すれば null、違えばエラー文を返す。 */
    fun verify(file: File, expectedSize: Long, expectedSha256: String): String? {
        if (file.length() != expectedSize) {
            return "サイズが一致しません（期待 $expectedSize バイト、実際 ${file.length()} バイト）"
        }
        val actual = sha256Hex(file)
        if (!actual.equals(expectedSha256, ignoreCase = true)) return "SHA-256 が一致しません（ファイルが壊れています）"
        return null
    }

    /** Range の続きを受け取れるときだけ true。206 かつ Content-Range が開始位置と合うこと。 */
    fun isResumable(code: Int, contentRange: String?, offset: Long): Boolean =
        code == 206 && contentRange != null && Regex("""bytes\s+$offset-""").containsMatchIn(contentRange)

    private fun open(url: String, offset: Long): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "lecture-transcriber")
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
            val code = conn.responseCode
            if (code in intArrayOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location") ?: throw IOException("リダイレクト先がありません")
                conn.disconnect()
                // 相対 URL にも対応する
                current = URL(URL(current), loc).toString()
                return@repeat
            }
            return conn
        }
        throw IOException("リダイレクトが多すぎます")
    }

    /**
     * ダウンロードして検証し、一致したときだけ [dest] へ確定する。
     * 途中のデータは .part に置き、次回は続きから再開する。重い処理なので IO スレッドで呼ぶこと。
     * onProgress は (取得済みバイト, 全体バイト)。
     */
    fun download(
        url: String,
        dest: File,
        expectedSize: Long,
        expectedSha256: String,
        onProgress: (Long, Long) -> Unit,
        onVerifying: () -> Unit = {},
    ) {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        if (part.exists() && part.length() > expectedSize) part.delete()

        if (part.length() != expectedSize) {
            var offset = part.length()
            var conn = open(url, offset)
            try {
                if (offset > 0 && conn.responseCode == 416) {
                    // 続きの指定が不正。最初からやり直す
                    conn.disconnect()
                    part.delete()
                    offset = 0
                    conn = open(url, 0)
                }
                val code = conn.responseCode
                if (code != 200 && code != 206) throw IOException("ダウンロードに失敗しました（HTTP $code）")
                val append = offset > 0 && isResumable(code, conn.getHeaderField("Content-Range"), offset)
                if (offset > 0 && !append) {
                    // サーバーが続きの送信に応じない。最初から
                    part.delete()
                    offset = 0
                }
                var done = offset
                var lastReport = 0L
                conn.inputStream.use { ins ->
                    java.io.FileOutputStream(part, append).use { outs ->
                        val buf = ByteArray(1 shl 18)
                        onProgress(done, expectedSize)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            outs.write(buf, 0, n)
                            done += n
                            val now = System.nanoTime()
                            if (now - lastReport > 300_000_000L) {
                                lastReport = now
                                onProgress(done, expectedSize)
                            }
                        }
                    }
                }
                onProgress(done, expectedSize)
            } finally {
                conn.disconnect()
            }
        }

        onVerifying()
        val err = verify(part, expectedSize, expectedSha256)
        if (err != null) {
            part.delete()
            throw IOException("$err。ダウンロードをやり直してください")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw IOException("モデルファイルを確定できませんでした")
    }

    fun download(
        context: Context,
        onProgress: (Long, Long) -> Unit,
        onVerifying: () -> Unit = {},
    ) = download(URL_STRING, ModelStore.modelFile(context), EXPECTED_SIZE, EXPECTED_SHA256, onProgress, onVerifying)
}
