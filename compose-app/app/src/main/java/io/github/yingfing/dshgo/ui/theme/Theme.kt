package io.github.yingfing.dshgo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 轻快的 Material3 配色（致敬 LibChecker 的清爽风格）
private val DeepSea = Color(0xFF1652F0)
private val DeepSeaDark = Color(0xFF8AB4F8)

private val LightColors = lightColorScheme(
    primary = DeepSea,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF00174A),
    secondary = Color(0xFF006C4C),
    surface = Color(0xFFFAF9FF),
    background = Color(0xFFFAF9FF),
)

private val DarkColors = darkColorScheme(
    primary = DeepSeaDark,
    onPrimary = Color(0xFF00297A),
    primaryContainer = Color(0xFF003FB0),
    onPrimaryContainer = Color(0xFFDCE6FF),
    surface = Color(0xFF11131A),
    background = Color(0xFF11131A),
)

@Composable
fun DshTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
