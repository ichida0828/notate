package app.lecturetranscriber

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
                    var showSettings by rememberSaveable { mutableStateOf(false) }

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
}
