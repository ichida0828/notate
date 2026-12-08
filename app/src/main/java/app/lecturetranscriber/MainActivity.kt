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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeOpenRequest(intent)
    }

    private fun takeOpenRequest(intent: Intent?) {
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
                        )
                    }
                }
            }
        }
    }

    companion object {
        /** 通知から録音の詳しい画面を開くときの extra。 */
        const val EXTRA_OPEN_ID = "open_id"
    }
}
