package app.lecturetranscriber

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 文字起こしや言語モデルの処理が動き始めたら、[WorkService] を起動する（処理側のコードは触らない）。
 * 充電中の自動要約は WorkManager の前面処理で動くので、ここでは起動しない。
 */
class LectureApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 充電中の自動要約を予約する（設定がオフなら取り消す）
        AutoSummary.schedule(this)
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(TranscriptionJobs.states, LlmJobs.states, DiarizeJobs.states) { t, l, d ->
                t.values.any { it.running } || l.values.any { it.running && !it.auto } || d.values.any { it.running }
            }.collect { anyRunning ->
                if (anyRunning && !WorkService.active) WorkService.start(this@LectureApp)
            }
        }
        // 録音の開始・終了をクイック設定のタイルに知らせる
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            RecordingState.state.map { it.recording to it.liveRunning }.distinctUntilChanged().collect {
                RecordTileService.requestUpdate(this@LectureApp)
            }
        }
    }
}
