package app.lecturetranscriber.ui

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight

import androidx.compose.foundation.layout.widthIn

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lecturetranscriber.AppSettings
import app.lecturetranscriber.AutoSummary
import app.lecturetranscriber.BuildConfig
import app.lecturetranscriber.CompatCheck
import app.lecturetranscriber.CpuInfo
import app.lecturetranscriber.DiarModels
import app.lecturetranscriber.GlossaryStore
import app.lecturetranscriber.Glossary
import app.lecturetranscriber.LlmJobs
import app.lecturetranscriber.LlmModel
import app.lecturetranscriber.LlmModels
import app.lecturetranscriber.LlmStore
import app.lecturetranscriber.ModelStore
import app.lecturetranscriber.SpeedKind
import app.lecturetranscriber.SpeedLevel

/** 設定から開く小画面。MainActivity は変えず、ここで切り替える。 */
private enum class SettingsPage { MAIN, MODELS, ABOUT, GLOSSARY }

/** 設定。一覧から、モデルの管理・このアプリについて・用語集の小画面を開く。 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    // 小画面から戻るキーで、設定の一覧へ戻る（用語集は自分の BackHandler で保存してから戻る）
    BackHandler(enabled = page == SettingsPage.MODELS || page == SettingsPage.ABOUT) { page = SettingsPage.MAIN }
    when (page) {
        SettingsPage.MAIN -> SettingsMain(
            onBack = onBack,
            onOpenModels = { page = SettingsPage.MODELS },
            onOpenAbout = { page = SettingsPage.ABOUT },
            onOpenGlossary = { page = SettingsPage.GLOSSARY },
        )
        SettingsPage.MODELS -> ModelsScreen(onBack = { page = SettingsPage.MAIN })
        SettingsPage.ABOUT -> AboutScreen(onBack = { page = SettingsPage.MAIN })
        SettingsPage.GLOSSARY -> GlossaryScreen(initialCourse = "", onBack = { page = SettingsPage.MAIN })
    }
}

/** 「←」と画面名の上部バー。 */
@Composable
internal fun SubScreenHeader(title: String, onBack: () -> Unit, backEnabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
    }
}

/** 見出し（小さめ・青）。 */
@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp),
    )
}

/** 小さな説明文。 */
@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 20.dp),
    )
}

/** タイトルと（あれば）下の説明、右に値を置く行。押せる行は 56dp 以上。 */
@Composable
private fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp).widthIn(max = 180.dp),
            )
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            // 押すと別の画面や選択肢が開く行には、右端に「›」を付ける
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** 「省電力・標準・速い」の 3 つの切り替え。選択中は secondaryContainer。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedSelector(selected: SpeedLevel, enabled: Boolean = true, onSelect: (SpeedLevel) -> Unit) {
    val levels = SpeedLevel.entries
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        levels.forEachIndexed { i, level ->
            SegmentedButton(
                selected = level == selected,
                onClick = { onSelect(level) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(i, levels.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) { Text(level.label) }
        }
    }
}

/** 言語の選択肢（コードと表示名）。null は自動判定。 */
private val LANGUAGES: List<Pair<String?, String>> = listOf("ja" to "日本語", "en" to "英語", null to "自動")

@Composable
private fun SettingsMain(
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenGlossary: () -> Unit,
) {
    val context = LocalContext.current

    var language by remember { mutableStateOf(AppSettings.language(context)) }
    var liveOn by remember { mutableStateOf(AppSettings.liveTranscribe(context)) }
    var liveLevel by remember { mutableStateOf(AppSettings.speedLevel(context, SpeedKind.LIVE)) }
    var transcribeLevel by remember { mutableStateOf(AppSettings.speedLevel(context, SpeedKind.TRANSCRIBE)) }
    var summaryLevel by remember { mutableStateOf(AppSettings.speedLevel(context, SpeedKind.SUMMARY)) }
    var llmModel by remember { mutableStateOf(AppSettings.llmModel(context)) }
    var autoSummary by remember { mutableStateOf(AppSettings.autoSummary(context)) }
    // モデルの管理から戻ったあとも、入っている状態が最新になるよう、一覧を開くたびに数え直す
    val installed = remember { modelInstallCounts(context) }
    val glossaryCount = remember { countGlossaryEntries(context) }

    var showLanguage by remember { mutableStateOf(false) }
    var showLlmPicker by remember { mutableStateOf(false) }
    val cpu = remember { CpuInfo.read() }
    val compatError = remember { CompatCheck.errorMessage(cpu) }
    val llmBusy = LlmJobs.anyRunning()

    if (showLanguage) {
        ChoiceDialog(
            title = "言語",
            options = LANGUAGES.map { it.first to it.second },
            selected = language,
            onSelect = {
                language = it
                AppSettings.setLanguage(context, it)
                showLanguage = false
            },
            onDismiss = { showLanguage = false },
        )
    }
    if (showLlmPicker) {
        ChoiceDialog(
            title = "要約に使うモデル",
            options = LlmModels.ALL.map { m ->
                m.id to (m.label + if (LlmStore.exists(context, m)) "" else "（未導入）")
            },
            selected = llmModel.id,
            onSelect = { id ->
                val m = LlmModels.byId(id)
                llmModel = m
                AppSettings.setLlmModel(context, m)
                showLlmPicker = false
            },
            onDismiss = { showLlmPicker = false },
        )
    }

    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState())) {
        SubScreenHeader("設定", onBack)

        compatError?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        SectionHeader("録音")
        SettingRow(
            title = "録音しながら文字起こし",
            summary = if (liveOn) "オン: 録音中も文字起こしを進めるので、止めたあとの待ち時間が短くなります"
            else "オフ: 録音を止めてから文字起こしします。電池と発熱を抑えられます",
            onClick = {
                liveOn = !liveOn
                AppSettings.setLiveTranscribe(context, liveOn)
            },
            trailing = {
                Switch(
                    checked = liveOn,
                    onCheckedChange = {
                        liveOn = it
                        AppSettings.setLiveTranscribe(context, it)
                    },
                    modifier = Modifier.padding(start = 12.dp),
                )
            },
        )
        SettingRow(title = "録音中の処理", modifier = Modifier.padding(bottom = 0.dp))
        SpeedSelector(liveLevel, enabled = liveOn) {
            liveLevel = it
            AppSettings.setSpeedLevel(context, SpeedKind.LIVE, it)
        }
        Caption("速いほど端末が温まり、電池が減ります。録音を始めた時点の設定を使います", Modifier.padding(top = 4.dp))

        SectionHeader("文字起こし")
        SettingRow(
            title = "言語",
            value = LANGUAGES.firstOrNull { it.first == language }?.second ?: "自動",
            onClick = { showLanguage = true },
        )
        SettingRow(title = "処理の速さ")
        SpeedSelector(transcribeLevel) {
            transcribeLevel = it
            AppSettings.setSpeedLevel(context, SpeedKind.TRANSCRIBE, it)
        }
        Caption("変えると、次の文字起こしでモデルを開き直します（読み込みに少し時間がかかります）", Modifier.padding(top = 4.dp))
        SettingRow(
            title = "用語集",
            value = if (glossaryCount > 0) "${glossaryCount}語" else null,
            onClick = onOpenGlossary,
        )

        SectionHeader("要約")
        SettingRow(
            title = "使うモデル",
            summary = if (llmBusy) "要約の処理中は変えられません" else null,
            value = llmModel.label.substringBefore("（"),
            onClick = if (llmBusy) null else ({ showLlmPicker = true }),
        )
        SettingRow(title = "要約の処理の速さ")
        SpeedSelector(summaryLevel) {
            summaryLevel = it
            AppSettings.setSpeedLevel(context, SpeedKind.SUMMARY, it)
        }
        Caption("変えると、次の要約でモデルを開き直します。端末内で動かすので時間がかかります", Modifier.padding(top = 4.dp))
        val setAutoSummary = { on: Boolean ->
            autoSummary = on
            AppSettings.setAutoSummary(context, on)
            AutoSummary.schedule(context)
        }
        SettingRow(
            title = "充電中に自動で要約する",
            summary = "充電中に、要約のない録音を新しい順に要約し、名前も付けます。自分で付けた名前は変えません",
            onClick = { setAutoSummary(!autoSummary) },
            trailing = {
                Switch(
                    checked = autoSummary,
                    onCheckedChange = { setAutoSummary(it) },
                    modifier = Modifier.padding(start = 12.dp),
                )
            },
        )

        SectionHeader("その他")
        SettingRow(
            title = "モデルの管理",
            summary = "${installed.second}つのうち${installed.first}つ入っています",
            onClick = onOpenModels,
        )
        SettingRow(
            title = "このアプリについて",
            value = "v${BuildConfig.VERSION_NAME}",
            onClick = onOpenAbout,
        )
        Spacer(Modifier.height(32.dp))
    }
}

/** 一覧から 1 つ選ぶダイアログ（ラジオボタン）。 */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (key, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .selectable(selected = key == selected, role = Role.RadioButton, onClick = { onSelect(key) }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(selected = key == selected, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("閉じる") } },
    )
}

/** 入っているモデルの数と全体の数（文字起こし・要約・話者の区別の 3 つ）。要約は 1 つでも入っていれば数える。 */
private fun modelInstallCounts(context: android.content.Context): Pair<Int, Int> {
    val asr = ModelStore.modelFile(context).exists()
    val llm = LlmModels.ALL.any { LlmStore.exists(context, it) }
    val diar = DiarModels.allExist(context)
    return listOf(asr, llm, diar).count { it } to 3
}

/** 全科目の用語集に登録されている語の数。 */
private fun countGlossaryEntries(context: android.content.Context): Int {
    val files = GlossaryStore.dir(context).listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return 0
    return files.sumOf { f ->
        try {
            Glossary.fromJson(f.readText()).size
        } catch (_: Exception) {
            0
        }
    }
}
