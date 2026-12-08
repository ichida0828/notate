package app.lecturetranscriber

/** 単語（サブワード）1 つ。text は前後の空白や区切り記号（U+2581 など）もそのまま。時刻が無いときは負（-1）。 */
data class Word(val text: String, val t0Ms: Long, val t1Ms: Long)

/** 文字起こしの 1 区間。時刻はミリ秒。単語が取れなかったときは words が空。 */
data class Segment(val text: String, val t0Ms: Long, val t1Ms: Long, val words: List<Word> = emptyList())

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
        return SegmentParser.parse(raw)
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

/** JNI の戻り値（文字列配列）を [Segment] に直す。ネイティブライブラリを読み込まないのでテストできる。 */
object SegmentParser {
    /**
     * セグメントごとに
     * テキスト, 開始, 終了, 単語数 n, （単語のテキスト, 開始, 終了）× n が続く。
     */
    fun parse(raw: Array<String>): List<Segment> {
        val out = ArrayList<Segment>()
        var i = 0
        while (i + 3 < raw.size) {
            val text = raw[i]
            val t0 = raw[i + 1].toLongOrNull() ?: 0L
            val t1 = raw[i + 2].toLongOrNull() ?: 0L
            val n = (raw[i + 3].toIntOrNull() ?: 0).coerceAtLeast(0)
            i += 4
            val words = ArrayList<Word>(n)
            for (k in 0 until n) {
                if (i + 2 >= raw.size) break
                words.add(Word(raw[i], raw[i + 1].toLongOrNull() ?: -1L, raw[i + 2].toLongOrNull() ?: -1L))
                i += 3
            }
            out.add(Segment(text, t0, t1, words))
        }
        return out
    }
}
