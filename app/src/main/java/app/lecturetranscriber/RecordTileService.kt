package app.lecturetranscriber

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * クイック設定の「録音」タイル。録音中は ACTIVE にして経過時間を出し、押すと録音中なら停止、そうでなければ開始する。
 *
 * Android 14 以降は、背景からマイクのフォアグラウンドサービスを始めると拒否されることがある。
 * そこで開始は、タイルのパネルを閉じながら透明な Activity（[RecordTrampolineActivity]）を開き、そこからサービスを始める。
 * 停止は、すでに動いている録音サービスへ停止を頼むだけなので、そのまま呼べる。
 */
class RecordTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        scope?.cancel()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        // 録音の状態が変わるたび（録音中は 1 秒ごと）に表示を直す
        s.launch { RecordingState.state.collect { render(it) } }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val rec = RecordingState.state.value
        if (rec.recording) {
            RecordingService.stop(this)
            return
        }
        if (rec.liveRunning) return // 前の録音の文字起こしを仕上げている間は始めない（ホームの録音ボタンと同じ）
        if (isLocked) unlockAndRun { launchRecording() } else launchRecording()
    }

    private fun launchRecording() {
        val intent = Intent(this, RecordTrampolineActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun render(rec: RecState) {
        val tile = qsTile ?: return
        tile.label = "録音"
        tile.icon = Icon.createWithResource(this, android.R.drawable.ic_btn_speak_now)
        tile.state = if (rec.recording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                rec.recording -> TranscriptFormat.formatDuration(rec.elapsedSec.toDouble())
                rec.liveRunning -> "仕上げ中"
                else -> "タップで開始"
            }
        }
        tile.updateTile()
    }

    companion object {
        /** 録音の開始・終了をタイルに知らせる（タイルが見えていなくても、次に見たとき正しい状態になる）。 */
        fun requestUpdate(context: Context) {
            try {
                requestListeningState(context, ComponentName(context, RecordTileService::class.java))
            } catch (_: Exception) {
                // タイルが追加されていないなど。無視してよい
            }
        }
    }
}
