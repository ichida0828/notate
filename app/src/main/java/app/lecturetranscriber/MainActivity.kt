package app.lecturetranscriber

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.lecturetranscriber.ui.DetailScreen
import app.lecturetranscriber.ui.HomeScreen
import app.lecturetranscriber.ui.SettingsScreen

/** 画面の切り替えだけを行う（ホーム／詳しい画面／設定）。 */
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
        if (savedInstanceState == null) takeOpenRequest(intent)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
                    var showSettings by rememberSaveable { mutableStateOf(false) }
                    val open by openRequest
                    val startRecording by startRecordingRequest
                    LaunchedEffect(startRecording) {
                        // ホームの録音ボタンと同じ流れに乗せるため、ホームへ戻す
                        if (startRecording) {
                            detailId = null
                            showSettings = false
                        }
                    }
                    LaunchedEffect(open) {
                        open?.let {
                            detailId = it
                            showSettings = false
                            openRequest.value = null
                        }
                    }

                    BackHandler(enabled = detailId != null || showSettings) {
                        detailId = null
                        showSettings = false
                    }
                    when {
                        showSettings -> SettingsScreen(onBack = { showSettings = false })
                        detailId != null -> DetailScreen(id = detailId!!, onBack = { detailId = null })
                        else -> HomeScreen(
                            onOpenDetail = { detailId = it },
                            onOpenSettings = { showSettings = true },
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
