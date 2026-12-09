package app.lecturetranscriber.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.Glossary
import app.lecturetranscriber.GlossaryEntry
import app.lecturetranscriber.GlossaryStore
import app.lecturetranscriber.RecordingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class EditRow(term: String, aliases: String) {
    var term by mutableStateOf(term)
    var aliases by mutableStateOf(aliases)
}

/** 科目ごとの用語集の編集。科目なしの録音用は「共通」。画面を閉じるときに保存する。 */
@Composable
fun GlossaryScreen(initialCourse: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val initial = remember { initialCourse.ifBlank { Glossary.COMMON } }
    var course by remember { mutableStateOf(initial) }
    var courses by remember { mutableStateOf(listOf(Glossary.COMMON)) }
    val rows = remember {
        mutableStateListOf<EditRow>().apply {
            GlossaryStore.read(context, initial).forEach { add(EditRow(it.term, Glossary.formatAliases(it.aliases))) }
        }
    }
    var loadedFor by remember { mutableStateOf<String?>(initial) }
    var savedMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) { RecordingStore.courses(RecordingStore.list(RecordingStore.root(context))) }
        courses = (listOf(Glossary.COMMON) + list + initialCourse.trim()).filter { it.isNotEmpty() }.distinct()
    }

    fun load(name: String) {
        rows.clear()
        GlossaryStore.read(context, name).forEach { rows.add(EditRow(it.term, Glossary.formatAliases(it.aliases))) }
        loadedFor = name
    }
    fun save() {
        val name = loadedFor ?: return
        GlossaryStore.write(context, name, rows.map { GlossaryEntry(it.term, Glossary.parseAliases(it.aliases)) })
    }

    BackHandler { save(); onBack() }

    Column(Modifier.systemBarsPadding().fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { save(); onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
            Text("用語集", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "「正しい表記」と、文字起こしで間違えやすい読み・表記（カンマ区切り）を登録します。要約・質問・カード作成の指示に使われ、「用語集で直す」で本文の置き換えにも使えます。科目が無い録音は「共通」を使います。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            courses.forEach { c ->
                FilterChip(
                    selected = course == c,
                    onClick = {
                        save()
                        course = c
                        load(c)
                        savedMessage = null
                    },
                    label = { Text(c) },
                )
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { i, r ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(value = r.term, onValueChange = { r.term = it }, label = { Text("正しい表記") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = r.aliases, onValueChange = { r.aliases = it }, label = { Text("よくある誤認識（カンマ区切り・任意）") }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { rows.removeAt(i) }) { Text("この項目を削除", color = MaterialTheme.colorScheme.error) }
                }
            }
            OutlinedButton(onClick = { rows.add(EditRow("", "")) }) { Text("項目を追加") }
        }
        savedMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.done) }
        Button(onClick = { save(); savedMessage = "保存しました" }, modifier = Modifier.fillMaxWidth()) { Text("保存") }
    }
}
