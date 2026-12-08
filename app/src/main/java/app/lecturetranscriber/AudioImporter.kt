package app.lecturetranscriber

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.RandomAccessFile

/** 音声ファイルを、録音と同じ形（recordings/<id>/ の audio.wav と session.json）で取り込む。 */
object AudioImporter {
    /** ファイル名から拡張子を除いたもの。空になるときは空文字。 */
    fun titleFromFileName(name: String?): String {
        val n = name?.trim().orEmpty()
        val dot = n.lastIndexOf('.')
        return (if (dot > 0) n.substring(0, dot) else n).trim()
    }

    /**
     * 16kHz モノラルの [pcm] から新しい録音フォルダを作る（Android に依存しない部分）。
     * id は idFor(nowMs)。同じ id があれば -2, -3 … を付ける。戻り値は作ったフォルダ。
     */
    fun writeRecording(root: File, pcm: FloatArray, title: String, nowMs: Long): File {
        val base = RecordingStore.idFor(nowMs)
        var dir = File(root, base)
        var n = 2
        while (dir.exists()) dir = File(root, "$base-${n++}")
        dir.mkdirs()
        try {
            val shorts = AudioUtils.floatToPcm16(pcm)
            val dataLen = shorts.size * 2L
            RandomAccessFile(File(dir, RecordingStore.AUDIO), "rw").use { raf ->
                raf.write(WavFormat.header(dataLen))
                val bytes = ByteArray(1 shl 16)
                var i = 0
                while (i < shorts.size) {
                    val k = minOf(bytes.size / 2, shorts.size - i)
                    for (j in 0 until k) {
                        val v = shorts[i + j].toInt()
                        bytes[j * 2] = v.toByte()
                        bytes[j * 2 + 1] = (v shr 8).toByte()
                    }
                    raf.write(bytes, 0, k * 2)
                    i += k
                }
                raf.fd.sync()
            }
            SessionStore.write(
                dir,
                SessionInfo(
                    startedAtMs = nowMs,
                    state = SessionInfo.STATE_FINISHED,
                    durationSec = shorts.size.toDouble() / AudioUtils.SAMPLE_RATE,
                    title = title.trim(),
                ),
            )
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
        return dir
    }

    /** 重い処理。バックグラウンドから呼ぶこと。戻り値は作った録音の id。 */
    fun importFrom(context: Context, uri: Uri): String {
        val pcm = AudioDecoder.decodeTo16kMono(context, uri)
        val title = titleFromFileName(displayName(context, uri))
        return writeRecording(RecordingStore.root(context), pcm, title, System.currentTimeMillis()).name
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    } ?: uri.lastPathSegment
}
