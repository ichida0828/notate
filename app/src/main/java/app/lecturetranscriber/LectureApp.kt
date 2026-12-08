package app.lecturetranscriber

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** 文字起こしや言語モデルの処理が動き始めたら、[WorkService] を起動する（処理側のコードは触らない）。 */
class LectureApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(TranscriptionJobs.states, LlmJobs.states) { t, l ->
                t.values.any { it.running } || l.values.any { it.running }
            }.collect { anyRunning ->
                if (anyRunning && !WorkService.active) WorkService.start(this@LectureApp)
            }
        }
    }
}
