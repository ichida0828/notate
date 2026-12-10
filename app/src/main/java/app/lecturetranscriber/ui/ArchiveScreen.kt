package app.lecturetranscriber.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.RecordingEntry
import app.lecturetranscriber.RecordingSearch
import app.lecturetranscriber.RecordingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** しまった科目の画面。科目の一覧 → 科目の録音一覧。検索はしまった録音だけが対象。 */
@Composable
fun ArchiveScreen(onOpenDetail: (String, Long?) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var recordings by remember { mutableStateOf<List<RecordingEntry>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf(AppSettings.archivedCourses(context)) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }

    var refreshTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(refreshTick) {
        recordings = withContext(Dispatchers.IO) { RecordingStore.list(RecordingStore.root(context)) }
        loaded = true
    }

    val inArchive = remember(recordings, archived) {
        RecordingSearch.filterArchived(recordings, archived, archivedOnly = true) { it.info.course }
    }
    val docs = rememberSearchDocs(inArchive, query)
    val courses = remember(inArchive) { RecordingStore.courses(inArchive) }
    // 名前と科目の編集で選べる科目（しまっていない科目も含む）
    val allCourses = remember(recordings) { RecordingStore.courses(recordings) }
    val searching = query.isNotBlank()
    val selectedCourse = selected?.takeIf { it in courses }
    val shown = remember(inArchive, query, selectedCourse, docs) {
        inArchive.filter { it.matchesQuery(docs[it.id], query, if (searching) null else selectedCourse) }
    }

    // 科目の中にいるときの戻るは、科目の一覧へ（科目の一覧からはホームへ）
    BackHandler(enabled = selectedCourse != null && !searching) { selected = null }

    LazyColumn(
        Modifier.fillMaxSize().systemBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (selectedCourse != null && !searching) selected = null else onBack()
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                Text(
                    if (selectedCourse != null && !searching) selectedCourse else "しまった科目",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    if (searchOpen) query = ""
                    searchOpen = !searchOpen
                }) {
                    Icon(
                        if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (searchOpen) "検索を閉じる" else "検索",
                    )
                }
            }
        }
        if (searchOpen) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("検索（しまった録音の名前・科目・本文・要約）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }
        }

        if (loaded && inArchive.isEmpty()) {
            item {
                Text(
                    "しまった科目はありません",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }

        if (!searching && selectedCourse == null) {
            // 科目の一覧
            items(courses, key = { "course-$it" }) { c ->
                val count = inArchive.count { it.info.course.trim() == c }
                Row(
                    Modifier.fillMaxWidth().clickable { selected = c }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("録音 $count 件", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        AppSettings.setCourseArchived(context, c, false)
                        archived = AppSettings.archivedCourses(context)
                    }) { Text("元に戻す") }
                }
            }
        } else {
            if (!searching && selectedCourse != null) {
                item(key = "restore") {
                    TextButton(onClick = {
                        AppSettings.setCourseArchived(context, selectedCourse, false)
                        archived = AppSettings.archivedCourses(context)
                        selected = null
                    }) { Text("この科目を元に戻す") }
                }
            }
            if (searching && loaded && shown.isEmpty()) {
                item {
                    Text(
                        "条件に合う録音がありません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(shown, key = { it.id }) { entry ->
                RecordingRow(
                    entry,
                    recordingNow = false,
                    onClick = { onOpenDetail(entry.id, null) },
                    query = query,
                    doc = docs[entry.id],
                    onHitClick = { ms -> onOpenDetail(entry.id, ms) },
                    courses = allCourses,
                    onChanged = { refreshTick++ },
                )
            }
        }
    }
}
