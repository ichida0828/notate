package app.lecturetranscriber

/**
 * 話者の区別（CrispASR の diarize / speaker embedder / cluster）の薄い JNI ラッパー。
 * 区切り（pyannote）・声の特徴（TitaNet）・まとめ（クラスタリング）を、Kotlin から順に呼ぶ。
 * 同時に使うのは 1 つだけ（[DiarizeJobs] が保証する）。
 */
class NativeDiarizer : AutoCloseable {
    private var embedder: Long = 0L

    /** 声の特徴モデル（TitaNet）を開く。失敗時は RuntimeException。 */
    fun openEmbedder(modelPath: String, threads: Int) {
        check(embedder == 0L) { "すでに開いています" }
        embedder = nativeEmbedderOpen(modelPath, threads)
    }

    val embeddingDim: Int get() = if (embedder == 0L) 0 else nativeEmbedderDim(embedder)

    /**
     * 16kHz モノラル float の 1 区間を [gridCs] センチ秒のマスに区切り、pyannote が付けた話者番号
     * （その区間の中だけで通じる。無音・判定なしは -1）をマスごとに返す。[sliceT0Cs] は区間の開始（センチ秒）。
     */
    fun grid(pcm: FloatArray, sliceT0Cs: Long, gridCs: Int, segModelPath: String, threads: Int): IntArray =
        nativeGrid(pcm, sliceT0Cs, gridCs, segModelPath, threads) ?: error("話者の区切りに失敗しました")

    /** 1 発話の声の特徴。短すぎるなどで取れなければ null。 */
    fun embed(pcm: FloatArray): FloatArray? {
        check(embedder != 0L) { "声の特徴モデルが開かれていません" }
        return nativeEmbed(embedder, pcm)
    }

    /** [embeddings]（n × dim の行列）をグループ分けして、番号（0 始まり）を返す。 */
    fun cluster(embeddings: FloatArray, n: Int, dim: Int, threshold: Float, maxSpeakers: Int): IntArray =
        nativeCluster(embeddings, n, dim, threshold, maxSpeakers) ?: error("グループ分けに失敗しました")

    override fun close() {
        if (embedder != 0L) {
            nativeEmbedderFree(embedder)
            embedder = 0L
        }
    }

    private external fun nativeGrid(pcm: FloatArray, sliceT0Cs: Long, gridCs: Int, modelPath: String, threads: Int): IntArray?
    private external fun nativeEmbedderOpen(modelPath: String, threads: Int): Long
    private external fun nativeEmbedderDim(handle: Long): Int
    private external fun nativeEmbed(handle: Long, pcm: FloatArray): FloatArray?
    private external fun nativeEmbedderFree(handle: Long)
    private external fun nativeCluster(emb: FloatArray, n: Int, dim: Int, threshold: Float, maxSpeakers: Int): IntArray?

    companion object {
        init {
            System.loadLibrary("transcriber_jni")
        }
    }
}
