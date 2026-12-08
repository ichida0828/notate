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
)

object RecordingState {
    val state = MutableStateFlow(RecState())

    fun update(f: (RecState) -> RecState) = state.update(f)
}
