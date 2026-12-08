package app.lecturetranscriber

/** 文字起こしの 1 区間。時刻はミリ秒。 */
data class Segment(val text: String, val t0Ms: Long, val t1Ms: Long)

/** CrispASR（JNI）の薄いラッパー。 */
class NativeTranscriber {
    private var handle: Long = 0L

    val isOpen: Boolean get() = handle != 0L

    /** モデルを開く。失敗時は RuntimeException。 */
    fun open(modelPath: String, threads: Int) {
        check(handle == 0L) { "すでに開いています" }
        handle = nativeOpen(modelPath, threads)
    }

    fun backendName(): String = if (handle == 0L) "" else nativeBackendName(handle)

    /** [language] が null なら自動判定。pcm は 16kHz モノラル float。 */
    fun transcribe(pcm: FloatArray, language: String?): List<Segment> {
        check(handle != 0L) { "モデルが開かれていません" }
        val raw = nativeTranscribe(handle, pcm, language) ?: return emptyList()
        return List(raw.size / 3) { i ->
            Segment(raw[i * 3], raw[i * 3 + 1].toLongOrNull() ?: 0L, raw[i * 3 + 2].toLongOrNull() ?: 0L)
        }
    }

    fun close() {
        if (handle != 0L) {
            nativeClose(handle)
            handle = 0L
        }
    }

    private external fun nativeOpen(modelPath: String, threads: Int): Long
    private external fun nativeBackendName(handle: Long): String
    private external fun nativeTranscribe(handle: Long, pcm: FloatArray, language: String?): Array<String>?
    private external fun nativeClose(handle: Long)

    companion object {
        init {
            System.loadLibrary("transcriber_jni")
        }
    }
}
