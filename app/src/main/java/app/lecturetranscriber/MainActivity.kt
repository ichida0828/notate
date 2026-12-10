package app.lecturetranscriber

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.lecturetranscriber.RecordingState
import app.lecturetranscriber.ui.AppTheme
import app.lecturetranscriber.ui.ArchiveScreen
import app.lecturetranscriber.ui.DetailScreen
import app.lecturetranscriber.ui.HomeScreen
import app.lecturetranscriber.ui.RecordingScreen
import app.lecturetranscriber.ui.SettingsScreen

/** 画面の切り替えだけを行う（ホーム／録音中の全画面／詳しい画面／設定）。 */
class MainActivity : ComponentActivity() {
    /** 通知から開くよう頼まれた録音 ID（画面が受け取ったら null に戻す）。 */
    private val openRequest = mutableStateOf<String?>(null)

    /** クイック設定のタイルから「録音を始めたいが権限が足りない」と頼まれた（ホームが受け取ったら false に戻す）。 */
    private val startRecordingRequest = mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeOpenRequest(intent)
    }

    private fun takeOpenRequest(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_START_RECORDING, false) == true) {
            intent.removeExtra(EXTRA_START_RECORDING)
            startRecordingRequest.value = true
        }
        val id = intent?.getStringExtra(EXTRA_OPEN_ID) ?: return
        intent.removeExtra(EXTRA_OPEN_ID)
        openRequest.value = id
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 状態バーの文字色を、明るい表示・ダークモードに合わせて自動で切り替える
        enableEdgeToEdge()
        if (savedInstanceState == null) takeOpenRequest(intent)
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
                    // 検索の一致行から開いたときの開始位置（ミリ秒）
                    var detailStartMs by rememberSaveable { mutableStateOf<Long?>(null) }
                    var showSettings by rememberSaveable { mutableStateOf(false) }
                    var showArchive by rememberSaveable { mutableStateOf(false) }
                    var showRecording by rememberSaveable { mutableStateOf(false) }
                    val rec by RecordingState.state.collectAsState()
                    // 録音を始めたら全画面を自動で開き、止まったら自動で閉じる。
                    // 画面の回転などで作り直されたときは、閉じておいた全画面を勝手に開き直さない
                    var lastRecording by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(rec.recording) {
                        if (rec.recording == lastRecording) return@LaunchedEffect
                        lastRecording = rec.recording
                        if (rec.recording) {
                            detailId = null
                            showSettings = false
                            showArchive = false
                        }
                        showRecording = rec.recording
                    }
                    val open by openRequest
                    val startRecording by startRecordingRequest
                    LaunchedEffect(startRecording) {
                        // ホームの録音ボタンと同じ流れに乗せるため、ホームへ戻す
                        if (startRecording) {
                            detailId = null
                            showSettings = false
                            showArchive = false
                        }
                    }
                    LaunchedEffect(open) {
                        open?.let {
                            detailId = it
                            detailStartMs = null
                            showSettings = false
                            showArchive = false
                            openRequest.value = null
                        }
                    }

                    BackHandler(enabled = !showRecording && (detailId != null || showSettings || showArchive)) {
                        if (detailId != null || showSettings) {
                            detailId = null
                            showSettings = false
                        } else {
                            showArchive = false
                        }
                    }
                    when {
                        showRecording && rec.recording -> RecordingScreen(onClose = { showRecording = false })
                        showSettings -> SettingsScreen(onBack = { showSettings = false })
                        detailId != null -> DetailScreen(id = detailId!!, startMs = detailStartMs, onBack = { detailId = null })
                        showArchive -> ArchiveScreen(
                            onOpenDetail = { id, ms -> detailId = id; detailStartMs = ms },
                            onBack = { showArchive = false },
                        )
                        else -> HomeScreen(
                            onOpenDetail = { id, ms -> detailId = id; detailStartMs = ms },
                            onOpenSettings = { showSettings = true },
                            onOpenArchive = { showArchive = true },
                            onOpenRecording = { showRecording = true },
                            startRecordingRequest = startRecording,
                            onStartRecordingHandled = { startRecordingRequest.value = false },
                        )
                    }
                }
            }
        }
    }

    companion object {
        /** 通知から録音の詳しい画面を開くときの extra。 */
        const val EXTRA_OPEN_ID = "open_id"

        /** タイルから、権限の確認つきで録音を始めてほしいときの extra。 */
        const val EXTRA_START_RECORDING = "start_recording"
    }
}
