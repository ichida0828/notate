package app.lecturetranscriber.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.ChatMessage
import app.lecturetranscriber.LlmJobState
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmKind
import app.lecturetranscriber.TranscriptionJobs

/** 「この録音に質問する」。会話はこの画面にいる間だけ持つ。 */
@Composable
fun AskScreen(id: String, hasTranscript: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val jobs by LlmJobs.states.collectAsState()
    val llm = jobs[id] ?: LlmJobState()
    val trJobs by TranscriptionJobs.states.collectAsState()
    val otherBusy = jobs.any { (k, v) -> v.running && k != id } || trJobs.values.any { it.running }
    val unavailable = llmUnavailableReason()

    val messages = remember { mutableStateListOf<ChatMessage>() }
    var input by remember { mutableStateOf("") }
    var waiting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    BackHandler { onBack() }

    // 答えが返ってきたら会話に足す
    val startSeq = remember { llm.finishedSeq }
    LaunchedEffect(llm.finishedSeq) {
        if (!waiting || llm.finishedSeq == startSeq || llm.running) return@LaunchedEffect
        waiting = false
        val answer = llm.result
        if (llm.error == null && !answer.isNullOrBlank()) {
            messages.add(ChatMessage.assistant(answer))
        } else {
            // 失敗・中止: 質問を入力欄に戻す
            error = llm.error ?: "答えを得られませんでした"
            if (messages.lastOrNull()?.role == "user") {
                input = messages.removeAt(messages.size - 1).content
            }
        }
    }
    LaunchedEffect(messages.size, llm.stream) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size)
    }

    val asking = llm.running && llm.kind == LlmKind.ASK

    Column(Modifier.systemBarsPadding().imePadding().fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
            Text("この録音に質問する", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            "端末内の AI が文字起こしをもとに答えます。間違うことがあります。会話はこの画面を閉じると消えます。",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages.toList()) { m ->
                val isUser = m.role == "user"
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text(if (isUser) "質問" else "答え", style = MaterialTheme.typography.labelSmall)
                        if (isUser) Text(m.content) else MarkdownText(m.content)
                    }
                }
            }
            if (asking) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Text(llm.status.ifEmpty { "考えています…" }, style = MaterialTheme.typography.labelSmall)
                            if (llm.stream.isNotEmpty()) MarkdownText(llm.stream)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
        if (!hasTranscript) Text("先に文字起こしをしてください", modifier = Modifier.padding(horizontal = 16.dp))
        unavailable?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
        if (otherBusy && !llm.running) Text("ほかの処理が動いているため、今は質問できません", modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("質問を入力") },
                enabled = !asking,
                maxLines = 4,
            )
            if (asking) {
                OutlinedButton(onClick = { LlmJobs.cancel(id) }) { Text("中止") }
            } else {
                Button(
                    onClick = {
                        error = null
                        val q = input.trim()
                        messages.add(ChatMessage.user(q))
                        if (LlmJobs.ask(context, id, messages.toList())) {
                            waiting = true
                            input = ""
                        } else {
                            messages.removeAt(messages.size - 1)
                            error = "ほかの処理が動いています"
                        }
                    },
                    enabled = input.isNotBlank() && hasTranscript && unavailable == null && !otherBusy,
                ) { Text("送信") }
            }
        }
        if (messages.isNotEmpty() && !asking) {
            OutlinedButton(onClick = { messages.clear(); error = null }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("会話を消す") }
        }
    }
}
