package app.lecturetranscriber.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * アプリの色と形（docs/design-plan.md）。
 * 白・灰・黒が基本。アクセントは赤（録音・★）と青（選択中・リンク・進み具合）の 2 色だけ。
 * ダークモードの背景は真っ黒。録音中の全画面だけは、青みのある濃い灰（RecordingColors）でいつも暗い。
 */

/** Material の色の役割に当てはまらない、このアプリ独自の色。 */
@Immutable
data class AppColors(
    /** 録音ボタン・録音中の印・★。 */
    val record: Color,
    /** 録音ボタンの上の印（丸・四角）。 */
    val onRecord: Color,
    /** 話者の頭文字の丸の背景。 */
    val avatar: Color,
    /** 話者の頭文字の文字。 */
    val onAvatar: Color,
    /** 再生中でない本文（薄く出す）。 */
    val dimText: Color,
    /** 終わった状態（「入っています」など）。 */
    val done: Color,
)

private val LightApp = AppColors(
    record = Color(0xFFD1242F),
    onRecord = Color(0xFFFFFFFF),
    avatar = Color(0xFFEAEEF2),
    onAvatar = Color(0xFF57606A),
    dimText = Color(0xFFA0A7AF),
    done = Color(0xFF1A7F37),
)

private val DarkApp = AppColors(
    record = Color(0xFFFF6B6B),
    onRecord = Color(0xFF000000),
    avatar = Color(0xFF262626),
    onAvatar = Color(0xFFCFCFCF),
    dimText = Color(0xFF666666),
    done = Color(0xFF56D364),
)

/** 録音中の全画面の色。明るい表示でもダークモードでも同じ。 */
object RecordingColors {
    val background = Color(0xFF111418)
    val button = Color(0xFF21262D)
    val text = Color(0xFFE6EAEE)
    val muted = Color(0xFF8B949E)
    val faint = Color(0xFF6E7681)
    val waveOld = Color(0xFF3D444D)
    val record = Color(0xFFFF6B6B)
}

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2F6FDB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE7EFFC),
    onPrimaryContainer = Color(0xFF1D4FB8),
    secondary = Color(0xFF57606A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE7EFFC),
    onSecondaryContainer = Color(0xFF1D4FB8),
    tertiary = Color(0xFF57606A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEAEEF2),
    onTertiaryContainer = Color(0xFF1F2328),
    error = Color(0xFFD1242F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFEBE9),
    onErrorContainer = Color(0xFF82071E),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1F2328),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFF6F8FA),
    onSurfaceVariant = Color(0xFF6E7681),
    surfaceTint = Color(0x00000000),
    inverseSurface = Color(0xFF1F2328),
    inverseOnSurface = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFF6CA0FF),
    outline = Color(0xFFD9DDE2),
    outlineVariant = Color(0xFFEAEEF2),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFEAEEF2),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F8FA),
    surfaceContainer = Color(0xFFF6F8FA),
    surfaceContainerHigh = Color(0xFFEFF2F5),
    surfaceContainerHighest = Color(0xFFEAEEF2),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6CA0FF),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF1A2A45),
    onPrimaryContainer = Color(0xFF8DB6FF),
    secondary = Color(0xFF8F8F8F),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF1A2A45),
    onSecondaryContainer = Color(0xFF8DB6FF),
    tertiary = Color(0xFF8F8F8F),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF262626),
    onTertiaryContainer = Color(0xFFEDEDED),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF000000),
    errorContainer = Color(0xFF3D1214),
    onErrorContainer = Color(0xFFFFB4AB),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF141414),
    onSurfaceVariant = Color(0xFF8F8F8F),
    surfaceTint = Color(0x00000000),
    inverseSurface = Color(0xFFEDEDED),
    inverseOnSurface = Color(0xFF000000),
    inversePrimary = Color(0xFF2F6FDB),
    outline = Color(0xFF333333),
    outlineVariant = Color(0xFF262626),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF262626),
    surfaceDim = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF262626),
)

/** 角は控えめに丸く（Android の初期値より少し小さめ）。 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

/** 書体はスマホ標準。教室でちらっと見ても読めるよう、本文は少し大きめ・行間広め。 */
private val AppTypography = Typography().let { t ->
    t.copy(
        bodyLarge = t.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
        bodySmall = t.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
    )
}

/** 時刻など、桁をそろえたい数字に使う（等幅書体ではなく、数字の幅だけそろえる）。 */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")

val LocalAppColors = staticCompositionLocalOf { LightApp }

/** アプリ全体のテーマ。明るさはスマホの設定に合わせる。 */
@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppColors provides if (dark) DarkApp else LightApp) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = AppShapes,
            typography = AppTypography,
            content = content,
        )
    }
}

/** どの画面からでも `AppTheme.colors.record` のように使う。 */
object AppTheme {
    val colors: AppColors
        @Composable get() = LocalAppColors.current
}
