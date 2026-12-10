package app.lecturetranscriber.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingSearch
import app.lecturetranscriber.TranscriptFormat
import app.lecturetranscriber.TranscriptLine
import app.lecturetranscriber.TranscriptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 検索のために読んだ、録音 1 件の本文と要約。 */
internal class SearchDoc(val transcript: String, val summary: String, val lines: List<TranscriptLine>)

/** 本文（transcript.txt）と要約（summary.md）を読む。IO スレッドで呼ぶ。 */
internal suspend fun loadSearchDocs(recordings: List<RecordingEntry>): Map<String, SearchDoc> =
    withContext(Dispatchers.IO) {
        recordings.associate { e ->
            val t = if (e.hasTranscript) runCatching { e.transcriptFile.readText() }.getOrDefault("") else ""
            val s = runCatching { File(e.dir, LlmJobs.SUMMARY_FILE).takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
            e.id to SearchDoc(t, s, TranscriptParser.parse(t))
        }
    }

/** 検索語があるときだけ、[recordings] の本文と要約を読む（語が変わるたびには読み直さない）。 */
@Composable
internal fun rememberSearchDocs(recordings: List<RecordingEntry>, query: String): Map<String, SearchDoc> {
    var docs by remember { mutableStateOf<Map<String, SearchDoc>>(emptyMap()) }
    val searching = query.isNotBlank()
    LaunchedEffect(recordings, searching) {
        docs = if (searching) loadSearchDocs(recordings) else emptyMap()
    }
    return docs
}

/** 検索語を含む録音か（名前・科目・本文・要約）。 */
internal fun RecordingEntry.matchesQuery(doc: SearchDoc?, query: String, course: String? = null): Boolean =
    RecordingSearch.matches(
        info.displayTitle(), info.course, doc?.transcript.orEmpty(), query, course,
        summaryText = doc?.summary.orEmpty(),
    )

private const val MAX_HIT_LINES = 3

/** 一覧の行の下に出す、一致した本文の行（最大 3 件）。要約だけで一致したときは「要約」の印。 */
@Composable
internal fun SearchHitLines(
    doc: SearchDoc,
    query: String,
    onHitClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hits = remember(doc, query) { RecordingSearch.findHits(doc.lines, query) }
    val inSummary = remember(doc, query, hits) { RecordingSearch.summaryMatched(doc.summary, query, hits) }
    if (hits.isEmpty() && !inSummary) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (inSummary) {
            Surface(shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    "要約",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        for (h in hits.take(MAX_HIT_LINES)) {
            Row(
                Modifier.fillMaxWidth().clickable { onHitClick(h.startMs) }.padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    TranscriptFormat.formatClock(h.startMs),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(44.dp),
                )
                Text(
                    highlighted(RecordingSearch.excerpt(h.text, query), query, MaterialTheme.colorScheme.primary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (hits.size > MAX_HIT_LINES) {
            Text(
                "ほか ${hits.size - MAX_HIT_LINES} 件",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 52.dp),
            )
        }
    }
}

/** [text] の中の検索語を、太字・主色にする。 */
private fun highlighted(text: String, query: String, color: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        for (w in RecordingSearch.words(query)) {
            var from = 0
            while (true) {
                val i = text.indexOf(w, from, ignoreCase = true)
                if (i < 0) break
                addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color), i, i + w.length)
                from = i + w.length
            }
        }
    }
