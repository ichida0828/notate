package app.lecturetranscriber

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

/**
 * クイック設定のタイルから録音を始めるための、画面を持たない Activity。
 * 前面に出ている間に録音サービスを始める（Android 14 以降は、背景からマイクのサービスを始めると拒否されるため）。
 * マイクや通知の権限が足りないときは、アプリの画面を開いて、ホームの録音ボタンと同じ権限の流れに乗せる。
 */
class RecordTrampolineActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val needMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        val needNotif = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        val rec = RecordingState.state.value
        when {
            rec.recording || rec.liveRunning -> Unit // すでに録音中（連打）。何もしない
            needMic || needNotif -> startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_START_RECORDING, true),
            )
            else -> RecordingService.start(this)
        }
        finish()
    }
}
