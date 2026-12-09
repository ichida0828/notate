package app.lecturetranscriber.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 名前と科目の編集。科目は自由入力で、既存の科目をチップから選べる。 */
@Composable
fun EditMetaDialog(
    initialTitle: String,
    initialCourse: String,
    titleHint: String,
    courses: List<String>,
    onDismiss: () -> Unit,
    onSave: (title: String, course: String) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var course by remember { mutableStateOf(initialCourse) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("名前と科目を編集") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("名前") },
                    placeholder = { Text(titleHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = course,
                    onValueChange = { course = it },
                    label = { Text("科目") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (courses.isNotEmpty()) {
                    Text("既存の科目から選ぶ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in courses) {
                            FilterChip(selected = course == c, onClick = { course = c }, label = { Text(c) })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, course) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}

/** 削除の確認。 */
@Composable
fun ConfirmDeleteDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("削除しますか") },
        text = { Text("録音と文字起こしを削除します。元に戻せません") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("削除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}
