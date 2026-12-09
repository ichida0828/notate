package app.lecturetranscriber.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AskHistory
import app.lecturetranscriber.ChatMessage
import app.lecturetranscriber.LlmJobState
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmKind
import app.lecturetranscriber.RecordingStore
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 「質問」タブの会話の状態。会話は録音ごとに `ask.json` に残り、開いたときに読み戻す。 */
class AskState {
    val messages = mutableStateListOf<ChatMessage>()
    var input by mutableStateOf("")
    var waiting by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

/** 会話の状態を作る。保存済みの会話を読み戻し、答えが出たら保存先から読み直す。詳しい画面の最上位で呼ぶ。 */
@Composable
fun rememberAskState(id: String): AskState {
    val context = LocalContext.current
    val dir = remember(id) { File(RecordingStore.root(context), id) }
    val jobs by LlmJobs.states.collectAsState()
    val llm = jobs[id] ?: LlmJobState()
    val st = remember(id) { AskState() }
    val startSeq = remember(id) { llm.finishedSeq }
    LaunchedEffect(id) {
        val saved = withContext(Dispatchers.IO) { AskHistory.read(dir) }
        if (st.messages.isEmpty()) st.messages.addAll(saved)
    }
    LaunchedEffect(id, llm.finishedSeq) {
        if (llm.finishedSeq == startSeq || llm.running || llm.kind != LlmKind.ASK) return@LaunchedEffect
        val wasWaiting = st.waiting
        st.waiting = false
        if (llm.error == null && !llm.result.isNullOrBlank()) {
            // 答えは処理の側で保存済み。画面を閉じている間に終わった分も、ここで読み直して出す
            val saved = withContext(Dispatchers.IO) { AskHistory.read(dir) }
            st.messages.clear()
            st.messages.addAll(saved)
        } else if (wasWaiting) {
            // 失敗・中止: 質問を入力欄に戻す
            st.error = llm.error ?: "答えを得られませんでした"
            if (st.messages.lastOrNull()?.role == "user") {
                st.input = st.messages.removeAt(st.messages.size - 1).content
            }
        }
    }
    return st
}

/** 「質問」タブの中身。会話は本人の質問が右、答えが左。 */
@Composable
fun AskPanel(id: String, hasTranscript: Boolean, state: AskState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val jobs by LlmJobs.states.collectAsState()
    val llm = jobs[id] ?: LlmJobState()
    val trJobs by TranscriptionJobs.states.collectAsState()
    val otherBusy = jobs.any { (k, v) -> v.running && k != id } || trJobs.values.any { it.running }
    val unavailable = llmUnavailableReason()
    val messages = state.messages
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(messages.size, llm.stream) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size)
    }

    val asking = llm.running && llm.kind == LlmKind.ASK

    Column(modifier.fillMaxSize()) {
        Text(
            "端末内の AI が文字起こしをもとに答えます。間違うことがあります。会話は録音ごとに残ります。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(messages.toList()) { m ->
                if (m.role == "user") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Text(
                            m.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                } else {
                    MarkdownText(m.content, Modifier.fillMaxWidth())
                }
            }
            if (asking) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            llm.status.ifEmpty { "考えています…" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (llm.stream.isNotEmpty()) MarkdownText(llm.stream)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
        val note = Modifier.padding(horizontal = 20.dp)
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = note) }
        if (!hasTranscript) Text("先に文字起こしをしてください", style = MaterialTheme.typography.bodySmall, modifier = note)
        unavailable?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = note) }
        if (otherBusy && !llm.running) {
            Text("ほかの処理が動いているため、今は質問できません", style = MaterialTheme.typography.bodySmall, modifier = note)
        }
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.input,
                onValueChange = { state.input = it },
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
                        state.error = null
                        val q = state.input.trim()
                        messages.add(ChatMessage.user(q))
                        if (LlmJobs.ask(context, id, messages.toList())) {
                            state.waiting = true
                            state.input = ""
                        } else {
                            messages.removeAt(messages.size - 1)
                            state.error = "ほかの処理が動いています"
                        }
                    },
                    enabled = state.input.isNotBlank() && hasTranscript && unavailable == null && !otherBusy,
                ) { Text("送信") }
            }
        }
        if (messages.isNotEmpty() && !asking) {
            TextButton(
                onClick = {
                    messages.clear()
                    state.error = null
                    scope.launch(Dispatchers.IO) { AskHistory.clear(File(RecordingStore.root(context), id)) }
                },
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text("会話を消す") }
        }
    }
}
