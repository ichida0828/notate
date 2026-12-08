package app.lecturetranscriber

import android.content.Context
import android.net.Uri
import java.io.File

/** 要約などに使う言語モデル（GGUF）の定義。 */
data class LlmModel(
    val id: String,
    val label: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
) {
    /** 画面用のサイズ表記（例: 2.7GB）。 */
    fun sizeText(): String =
        if (sizeBytes >= 1_000_000_000L) "%.1fGB".format(sizeBytes / 1e9) else "%dMB".format(sizeBytes / 1_000_000L)
}

object LlmModels {
    val QWEN = LlmModel(
        id = "qwen3.5-4b",
        label = "Qwen3.5-4B（標準・2.7GB）",
        fileName = "Qwen3.5-4B-Q4_K_M.gguf",
        url = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_K_M.gguf",
        sizeBytes = 2740937888L,
        sha256 = "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
    )
    val LFM = LlmModel(
        id = "lfm2.5-1.2b-jp",
        label = "LFM2.5-1.2B-JP（軽量・0.7GB）",
        fileName = "LFM2.5-1.2B-JP-202606-Q4_K_M.gguf",
        url = "https://huggingface.co/LiquidAI/LFM2.5-1.2B-JP-202606-GGUF/resolve/main/LFM2.5-1.2B-JP-202606-Q4_K_M.gguf",
        sizeBytes = 730894624L,
        sha256 = "23d4d4060cb06463563f6e8644bbbc7d1cb0bfe4cf21d5edf3ccc6f515fd44bb",
    )

    /** 選べるモデル。先頭が既定。 */
    val ALL = listOf(QWEN, LFM)

    fun byId(id: String?): LlmModel = ALL.firstOrNull { it.id == id } ?: QWEN
}

/** 言語モデルファイルの置き場所（files/llm/）・取り込み・削除・ダウンロード。 */
object LlmStore {
    fun dir(context: Context): File = File(context.getExternalFilesDir(null), "llm").also { it.mkdirs() }

    fun file(context: Context, model: LlmModel): File = File(dir(context), model.fileName)

    fun exists(context: Context, model: LlmModel): Boolean = file(context, model).isFile

    /** 取り込み中・ダウンロード中の一時ファイルも含めて消す。 */
    fun delete(context: Context, model: LlmModel) {
        val f = file(context, model)
        f.delete()
        File(f.parentFile, f.name + ".part").delete()
    }

    /** 端末内の .gguf を、選択中のモデルのファイル名でコピーする（中身は検証しない）。 */
    fun importFrom(context: Context, model: LlmModel, uri: Uri, onProgress: (Float) -> Unit) {
        ModelStore.importTo(context, uri, file(context, model), onProgress)
    }

    /** ダウンロードして、サイズと SHA-256 が一致したときだけ確定する。 */
    fun download(
        context: Context,
        model: LlmModel,
        onProgress: (Long, Long) -> Unit,
        onVerifying: () -> Unit = {},
    ) = ModelDownloader.download(model.url, file(context, model), model.sizeBytes, model.sha256, onProgress, onVerifying)
}
