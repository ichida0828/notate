package app.lecturetranscriber.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lecturetranscriber.DiarModels
import app.lecturetranscriber.DiarizeState
import app.lecturetranscriber.SessionInfo
import app.lecturetranscriber.SpeakerData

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
 * 話者が変わる文（その文の前に頭文字の丸と名前を出す）かどうか。
 * [speakers] が無い、または [index] が範囲外なら false。先頭の文は話者があれば true。
 */
fun speakerRunStarts(speakers: IntArray?, index: Int): Boolean {
    if (speakers == null || index !in speakers.indices) return false
    return index == 0 || speakers[index - 1] != speakers[index]
}

/** 丸の中に入れる頭文字（名前の最初の 1 文字。英字は大文字にする）。空なら「?」。 */
fun speakerInitial(name: String): String {
    val t = name.trim()
    if (t.isEmpty()) return "?"
    return t.substring(0, t.offsetByCodePoints(0, 1)).uppercase()
}

/** 話者の頭文字を入れた灰色の丸（色では分けない）。 */
@Composable
fun SpeakerAvatar(name: String, size: Dp = 20.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(AppTheme.colors.avatar),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            speakerInitial(name),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = (size.value * 0.5f).sp, lineHeight = (size.value * 0.6f).sp),
            color = AppTheme.colors.onAvatar,
        )
    }
}

/**
 * 本文タブの上に出す「話者」の区画（会議の録音だけ）。状態・目立たない操作・話者の一覧（タップで名前を付け替える）。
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
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("話者", style = MaterialTheme.typography.titleSmall)
        val ready = hasTranscript && info.transcribed
        if (!ready) {
            Text("文字起こしが最後まで終わると、自動で話者を区別します", style = MaterialTheme.typography.bodySmall, color = dim)
        }
        modelMissing?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onStart, enabled = ready && !state.running && !busy && modelMissing == null) {
                Text(if (data != null) "もう一度区別する" else "話者を区別する")
            }
            TextButton(onClick = onStartWithCount, enabled = ready && !state.running && !busy && modelMissing == null) {
                Text("人数を指定してやり直す")
            }
            if (state.running) TextButton(onClick = onCancel) { Text("中止") }
        }
        if (state.running) {
            Text(state.status, style = MaterialTheme.typography.bodySmall, color = dim)
            state.percent?.let { LinearProgressIndicator(progress = { it / 100f }, modifier = Modifier.fillMaxWidth()) }
                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!state.running) state.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = dim) }
        if (data != null) {
            Text("名前をタップすると付け替えられます", style = MaterialTheme.typography.bodySmall, color = dim)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until data.count) {
                    val name = data.nameOf(i)
                    Row(
                        Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable { onRename(i) }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SpeakerAvatar(name)
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (data.requestedSpeakers >= 2) Text("人数の指定: ${data.requestedSpeakers} 人", style = MaterialTheme.typography.bodySmall, color = dim)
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

