package app.lecturetranscriber.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.Card as StudyCard
import app.lecturetranscriber.Cards
import app.lecturetranscriber.LlmJobState
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmKind
import app.lecturetranscriber.TranscriptionJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 単語カード。作る・めくる・「覚えた／まだ」を付ける・「まだ」だけ繰り返す。 */
@Composable
fun CardsScreen(id: String, dir: File, hasTranscript: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val jobs by LlmJobs.states.collectAsState()
    val llm = jobs[id] ?: LlmJobState()
    val trJobs by TranscriptionJobs.states.collectAsState()
    val otherBusy = jobs.any { (k, v) -> v.running && k != id } || trJobs.values.any { it.running }
    val unavailable = llmUnavailableReason()

    var cards by remember { mutableStateOf<List<StudyCard>>(emptyList()) }
    var queue by remember { mutableStateOf<List<Int>>(emptyList()) }
    var pos by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(id, llm.finishedSeq) {
        cards = withContext(Dispatchers.IO) { Cards.read(dir) }
    }

    fun save(next: List<StudyCard>) {
        cards = next
        Cards.write(dir, next)
    }

    fun startReview(onlyUnknown: Boolean) {
        queue = cards.indices.filter { !onlyUnknown || cards[it].known != true }
        pos = 0
        revealed = false
        reviewing = queue.isNotEmpty()
        message = if (queue.isEmpty()) "復習するカードがありません" else null
    }

    BackHandler { if (reviewing) reviewing = false else onBack() }

    val making = llm.running && llm.kind == LlmKind.CARDS
    val known = cards.count { it.known == true }
    val notYet = cards.count { it.known == false }

    Column(Modifier.systemBarsPadding().fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (reviewing) reviewing = false else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
            Text("単語カード", style = MaterialTheme.typography.titleLarge)
        }

        if (reviewing) {
            if (pos < queue.size) {
                val idx = queue[pos]
                val c = cards[idx]
                Text("${pos + 1} / ${queue.size}", style = MaterialTheme.typography.labelMedium.tabularNumbers(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    Modifier.fillMaxWidth().heightIn(min = 220.dp).clickable { revealed = true },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("問い", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(c.q, style = MaterialTheme.typography.titleMedium)
                        if (revealed) {
                            Text("答え", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(c.a, style = MaterialTheme.typography.bodyLarge)
                        } else {
                            Text("タップして答えを見る", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (revealed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            save(cards.mapIndexed { i, x -> if (i == idx) x.copy(known = true) else x })
                            pos++; revealed = false
                        }) { Text("覚えた") }
                        OutlinedButton(onClick = {
                            save(cards.mapIndexed { i, x -> if (i == idx) x.copy(known = false) else x })
                            pos++; revealed = false
                        }) { Text("まだ") }
                    }
                }
            } else {
                Text("ひととおり終わりました", style = MaterialTheme.typography.titleMedium)
                Text("覚えた $known 枚 / まだ $notYet 枚 / 未判定 ${cards.size - known - notYet} 枚")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { startReview(onlyUnknown = true) }, enabled = known < cards.size) { Text("「まだ」だけ繰り返す") }
                    OutlinedButton(onClick = { startReview(onlyUnknown = false) }) { Text("最初から") }
                }
                OutlinedButton(onClick = { reviewing = false }) { Text("一覧に戻る") }
            }
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    message = null
                    if (!LlmJobs.makeCards(context, id)) message = "ほかの処理が動いています"
                },
                enabled = hasTranscript && !llm.running && !otherBusy && unavailable == null,
            ) { Text(if (cards.isEmpty()) "カードを作る" else "作り直す") }
            if (making) OutlinedButton(onClick = { LlmJobs.cancel(id) }) { Text("中止") }
        }
        if (!hasTranscript) Text("先に文字起こしをしてください", style = MaterialTheme.typography.bodySmall)
        unavailable?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (making) {
            Text(llm.status, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (llm.stream.isNotEmpty()) Text(llm.stream, style = MaterialTheme.typography.bodySmall)
        }
        if (llm.kind == LlmKind.CARDS) llm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (cards.isNotEmpty() && !making) {
            Text("${cards.size} 枚（覚えた $known / まだ $notYet）", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { startReview(onlyUnknown = false) }) { Text("復習する") }
                OutlinedButton(onClick = { startReview(onlyUnknown = true) }, enabled = known < cards.size) { Text("覚えていないものだけ") }
            }
            TextButton(onClick = { save(cards.map { it.copy(known = null) }) }) { Text("判定をリセット") }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (c in cards) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val mark = when (c.known) { true -> "覚えた"; false -> "まだ"; null -> "" }
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Q. ${c.q}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            if (mark.isNotEmpty()) Text(
                                mark, style = MaterialTheme.typography.labelSmall,
                                color = if (c.known == true) AppTheme.colors.done else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("A. ${c.a}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
