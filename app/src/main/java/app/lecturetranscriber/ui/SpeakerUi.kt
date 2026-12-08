package app.lecturetranscriber.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.DiarModels
import app.lecturetranscriber.DiarizeState
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.SpeakerData

private val SPEAKER_COLORS = listOf(
    Color(0xFF1565C0), Color(0xFFC62828), Color(0xFF2E7D32), Color(0xFFEF6C00),
    Color(0xFF6A1B9A), Color(0xFF00838F), Color(0xFF9E9D24), Color(0xFF4E342E),
)

/** 話者ごとの色（見出しの文字色）。番号が 8 を超えたら繰り返す。 */
fun speakerColor(speaker: Int): Color = SPEAKER_COLORS[speaker.mod(SPEAKER_COLORS.size)]

/** 話者名の付け替え。 */
@Composable
fun RenameSpeakerDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("話者の名前") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名前") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}

/** 人数（2〜8）を選んでやり直す。 */
@Composable
fun SpeakerCountDialog(initial: Int, onDismiss: () -> Unit, onStart: (Int) -> Unit) {
    var n by remember { mutableIntStateOf(initial.coerceIn(2, 8)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("人数を指定してやり直す") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("会議に出ていた人数を選びます。声をまとめ直すので、話者の名前は初期の名前に戻ります。")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in 2..8) FilterChip(selected = n == k, onClick = { n = k }, label = { Text("${k}人") })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onStart(n) }) { Text("やり直す") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}

/**
 * 詳しい画面の「話者」の区画（会議の録音だけ）。状態・操作・話者の一覧（タップで名前を付け替える）を出す。
 * 区別そのものは [DiarizeJobs] が動かす。
 */
@Composable
fun DiarizeSection(
    info: SessionInfo,
    state: DiarizeState,
    data: SpeakerData?,
    hasTranscript: Boolean,
    busy: Boolean,
    modelMissing: String?,
    onStart: () -> Unit,
    onStartWithCount: () -> Unit,
    onCancel: () -> Unit,
    onRename: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("話者", style = MaterialTheme.typography.titleMedium)
        val ready = hasTranscript && info.transcribed
        if (!ready) {
            Text("文字起こしが最後まで終わると、自動で話者を区別します", style = MaterialTheme.typography.bodySmall)
        }
        modelMissing?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onStart, enabled = ready && !state.running && !busy && modelMissing == null) {
                Text(if (data != null) "もう一度区別する" else "話者を区別する")
            }
            if (state.running) OutlinedButton(onClick = onCancel) { Text("中止") }
        }
        OutlinedButton(onClick = onStartWithCount, enabled = ready && !state.running && !busy && modelMissing == null) {
            Text("人数を指定してやり直す")
        }
        if (state.running) {
            Text(state.status, style = MaterialTheme.typography.bodySmall)
            state.percent?.let { LinearProgressIndicator(progress = { it / 100f }, modifier = Modifier.fillMaxWidth()) }
                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!state.running) state.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (data != null) {
            Text("名前をタップすると付け替えられます", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0 until data.count) {
                    val c = speakerColor(i)
                    FilterChip(
                        selected = false,
                        onClick = { onRename(i) },
                        label = { Text(data.nameOf(i), color = c) },
                    )
                }
            }
            if (data.requestedSpeakers >= 2) Text("人数の指定: ${data.requestedSpeakers} 人", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 設定画面の「話者の区別モデル」用の状態文。 */
fun diarModelStatusText(context: android.content.Context): String {
    val parts = DiarModels.ALL.map { m ->
        val f = DiarModels.file(context, m)
        "${m.label}: " + if (f.isFile) "あり（%.1f MB）".format(f.length() / 1048576.0) else "なし"
    }
    return parts.joinToString("\n") + "\n置き場所: ${DiarModels.dir(context).absolutePath}"
}

