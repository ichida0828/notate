package app.lecturetranscriber

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 録音サービスの状態。Activity から見られるよう、プロセス内で共有する。 */
data class RecState(
    val recording: Boolean = false,
    /** 録音中のフォルダ名（中断された録音の復元で、これは触らない）。 */
    val activeId: String? = null,
    val elapsedSec: Long = 0,
    val bookmarks: Int = 0,
    /** 警告やエラー（空き容量・自動停止など）。次の録音開始まで残る。 */
    val notice: String? = null,
    /** 録音が 1 回終わるたびに増える（一覧の更新用）。 */
    val finishedSeq: Int = 0,
    val lastFinishedId: String? = null,
    /** 録音中の文字起こしが動いているか（録音を止めたあと、最後のブロックが終わるまで true）。 */
    val liveRunning: Boolean = false,
    /** 録音中に文字起こしできた本文の最後の数文（ホームの録音中カード用）。 */
    val liveTail: List<String> = emptyList(),
    /** 録音中の文字起こしでブロックが終わるたびに増える（詳しい画面が本文を読み直す合図）。 */
    val liveSeq: Int = 0,
)

object RecordingState {
    val state = MutableStateFlow(RecState())

    /** 録音中の入力の大きさ（0〜1）。波形用に細かく変わるので、RecState とは別にしている。 */
    val level = MutableStateFlow(0f)

    fun update(f: (RecState) -> RecState) = state.update(f)
}
