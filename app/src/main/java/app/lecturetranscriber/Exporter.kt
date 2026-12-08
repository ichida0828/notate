package app.lecturetranscriber

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 録音 1 件の書き出し（ファイルの中身を作って書く）。文章の組み立ては [ExportFormat]。 */
object Exporter {
    /** 書き出しのファイル名（拡張子つき）。 */
    fun fileName(info: SessionInfo, kind: ExportKind): String =
        ExportFormat.safeFileName(info.displayTitle()) + "." + kind.ext

    private fun markdown(dir: File, info: SessionInfo, photoLinks: Boolean): String {
        val transcript = File(dir, RecordingStore.TRANSCRIPT).takeIf { it.isFile }?.readText().orEmpty()
        val summary = File(dir, LlmJobs.SUMMARY_FILE).takeIf { it.isFile }?.readText()
        return ExportFormat.markdown(
            title = info.displayTitle(),
            course = info.course,
            startedAtText = SessionInfo.formatDateTime(info.startedAtMs),
            durationText = TranscriptFormat.formatDuration(info.durationSec),
            summary = summary,
            lines = Speakers.labelLines(TranscriptParser.parse(transcript), Speakers.read(dir)),
            bookmarksMs = info.bookmarks.map { (it * 1000).toLong() },
            photos = PhotoStore.list(dir),
            photoLinks = photoLinks,
        )
    }

    /** [kind] の中身を [out] に書く（重い処理。バックグラウンドから呼ぶ）。out は閉じない。 */
    fun write(dir: File, kind: ExportKind, out: OutputStream) {
        val info = SessionStore.read(dir) ?: error("session.json を読めません")
        when (kind) {
            ExportKind.MARKDOWN -> out.write(markdown(dir, info, photoLinks = false).toByteArray(Charsets.UTF_8))
            ExportKind.TEXT -> {
                val transcript = File(dir, RecordingStore.TRANSCRIPT).takeIf { it.isFile }?.readText().orEmpty()
                out.write(ExportFormat.plainText(Speakers.labelLines(TranscriptParser.parse(transcript), Speakers.read(dir))).toByteArray(Charsets.UTF_8))
            }
            ExportKind.WAV -> File(dir, RecordingStore.AUDIO).inputStream().use { it.copyTo(out) }
            ExportKind.ZIP -> {
                val base = ExportFormat.safeFileName(info.displayTitle())
                val zip = ZipOutputStream(out)
                zip.setLevel(Deflater.BEST_SPEED)
                zip.putNextEntry(ZipEntry("$base.md"))
                zip.write(markdown(dir, info, photoLinks = true).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                val wav = File(dir, RecordingStore.AUDIO)
                if (wav.isFile) {
                    zip.putNextEntry(ZipEntry("$base.wav"))
                    wav.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                for (p in PhotoStore.list(dir)) {
                    zip.putNextEntry(ZipEntry("photos/${p.name}"))
                    PhotoStore.file(dir, p.name).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                zip.finish() // out 自体は閉じない
            }
        }
    }

    /** 共有用に、キャッシュの中へ書き出したファイルを返す（前の書き出しは消す）。 */
    fun writeToCache(context: Context, dir: File, kind: ExportKind): File {
        val info = SessionStore.read(dir) ?: error("session.json を読めません")
        val folder = File(context.cacheDir, "export")
        folder.deleteRecursively()
        folder.mkdirs()
        val file = File(folder, fileName(info, kind))
        file.outputStream().use { write(dir, kind, it) }
        return file
    }

    /** ファイルを共有するための Intent（FileProvider 経由）。 */
    fun shareIntent(context: Context, file: File, kind: ExportKind, subject: String): Intent {
        val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(kind.mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "共有").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
