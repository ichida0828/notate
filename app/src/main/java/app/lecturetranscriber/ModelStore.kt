package app.lecturetranscriber

import android.content.Context
import android.net.Uri
import java.io.File

/** モデルファイルの置き場所と取り込み。 */
object ModelStore {
    const val FILE_NAME = "cohere-transcribe-2-nano-q8_0.gguf"

    /**
     * models フォルダはアプリ自身が作っておく。adb shell が先に作るとアプリから読めない
     * フォルダになるため（所有者が shell になる）。
     */
    fun modelFile(context: Context): File {
        val dir = File(context.getExternalFilesDir(null), "models")
        dir.mkdirs()
        return File(dir, FILE_NAME)
    }

    /** SAF で選んだファイルをモデルの置き場所へコピーする。onProgress は 0.0〜1.0（サイズ不明なら -1）。 */
    fun importFrom(context: Context, uri: Uri, onProgress: (Float) -> Unit) =
        importTo(context, uri, modelFile(context), onProgress)

    /** SAF で選んだファイルを [dest] へコピーする（一時ファイル .part 経由）。 */
    fun importTo(context: Context, uri: Uri, dest: File, onProgress: (Float) -> Unit) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, "${dest.name}.part")
        val total = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        val input = context.contentResolver.openInputStream(uri) ?: error("ファイルを開けません")
        input.use { ins ->
            tmp.outputStream().use { outs ->
                val buf = ByteArray(1 shl 20)
                var done = 0L
                var lastReport = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    outs.write(buf, 0, n)
                    done += n
                    if (done - lastReport >= (8 shl 20)) {
                        lastReport = done
                        onProgress(if (total > 0) done.toFloat() / total else -1f)
                    }
                }
            }
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) error("モデルファイルを確定できませんでした")
        onProgress(1f)
    }
}
