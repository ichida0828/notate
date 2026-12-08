package app.lecturetranscriber

import android.content.Context
import java.io.File

/** 話者の区別に使うモデル 1 つ。 */
data class DiarModel(val fileName: String, val url: String, val sizeBytes: Long, val sha256: String, val label: String)

/** 話者の区別モデル（約 50MB）。置き場所は files/diar/。ライセンスと出典は README に書いてある。 */
object DiarModels {
    /** 話者の区切り（pyannote segmentation 3.0。MIT）。 */
    val SEGMENTATION = DiarModel(
        fileName = "pyannote-seg-3.0.gguf",
        url = "https://huggingface.co/cstr/pyannote-v3-segmentation-GGUF/resolve/main/pyannote-seg-3.0.gguf",
        sizeBytes = 5976512L,
        sha256 = "1242d50f6642ae86faae72535a8804279c22e7dc410d412b575c893a49bd77f2",
        label = "話者の区切り",
    )

    /** 声の特徴（NVIDIA TitaNet-Large。CC-BY-4.0）。 */
    val EMBEDDER = DiarModel(
        fileName = "titanet-large.gguf",
        url = "https://huggingface.co/cstr/titanet-large-GGUF/resolve/main/titanet-large.gguf",
        sizeBytes = 44612960L,
        sha256 = "ad1a24f074a1a2cbc7492f7a131043713467fb31abd606cff2804bb649c53ada",
        label = "声の特徴",
    )

    val ALL = listOf(SEGMENTATION, EMBEDDER)

    const val TOTAL_SIZE_TEXT = "約 50MB"

    fun dir(context: Context): File = File(context.getExternalFilesDir(null), "diar").also { it.mkdirs() }

    fun file(context: Context, m: DiarModel): File = File(dir(context), m.fileName)

    /** 2 つとも揃っているか。 */
    fun allExist(context: Context): Boolean = ALL.all { file(context, it).isFile }

    fun delete(context: Context) {
        for (m in ALL) {
            val f = file(context, m)
            f.delete()
            File(f.parentFile, f.name + ".part").delete()
        }
    }

    /**
     * 足りないモデルをダウンロードする（サイズと SHA-256 が一致したときだけ確定。途中からの再開つき）。
     * [onProgress] は (全体で取得済みのバイト, 全体のバイト)。重い処理なので IO スレッドで呼ぶこと。
     */
    fun download(context: Context, onProgress: (Long, Long) -> Unit, onVerifying: () -> Unit = {}) {
        val total = ALL.sumOf { it.sizeBytes }
        var base = 0L
        for (m in ALL) {
            val dest = file(context, m)
            if (!dest.isFile) {
                val b = base
                ModelDownloader.download(m.url, dest, m.sizeBytes, m.sha256, { done, _ -> onProgress(b + done, total) }, onVerifying)
            }
            base += m.sizeBytes
        }
        onProgress(total, total)
    }
}
