package io.github.yingfing.dshgo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 轻量 Markdown 渲染（无第三方库）：
 *  - ``` 代码块 → 等宽深底块
 *  - `行内代码` → 等宽高亮
 *  - **粗体**、# 标题、- 列表
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val codeBg = scheme.surface.copy(alpha = 0.85f)
    Column(modifier) {
        val lines = text.split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.trimStart().startsWith("```") -> {
                    val lang = line.trim().removePrefix("```").trim()
                    val body = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                        body.appendLine(lines[i]); i++
                    }
                    Text(lang, fontSize = 10.sp, color = scheme.onSurfaceVariant,
                        fontFamily = FontFamily.Monospace)
                    Column(
                        Modifier.fillMaxWidth()
                            .background(Color(0xFF16181D), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            body.toString().trimEnd('\n'),
                            color = Color(0xFFD8DEE9),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }
                }
                line.startsWith("#") -> {
                    val level = line.takeWhile { it == '#' }.length
                    Text(
                        inline(line.dropWhile { it == '#' }.trim(), scheme),
                        fontSize = when (level) { 1 -> 20.sp; 2 -> 17.sp; else -> 15.sp },
                        fontWeight = FontWeight.Bold,
                    )
                }
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    Text("• " + inline(line.trimStart().drop(2), scheme))
                }
                else -> Text(inline(line, scheme))
            }
            i++
        }
    }
}

@Composable
private fun inline(text: String, scheme: androidx.compose.material3.ColorScheme): AnnotatedString =
    buildAnnotatedString {
        var rest = text
        val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace,
            background = scheme.surfaceVariant, fontSize = 13.sp)
        val boldStyle = SpanStyle(fontWeight = FontWeight.Bold)
        while (rest.isNotEmpty()) {
            val codeStart = rest.indexOf('`')
            val boldStart = rest.indexOf("**")
            when {
                codeStart >= 0 && (boldStart < 0 || codeStart < boldStart) -> {
                    val end = rest.indexOf('`', codeStart + 1)
                    if (end < 0) { append(rest); break }
                    append(rest.substring(0, codeStart))
                    pushStyle(codeStyle); append(rest.substring(codeStart + 1, end)); pop()
                    rest = rest.substring(end + 1)
                }
                boldStart >= 0 -> {
                    val end = rest.indexOf("**", boldStart + 2)
                    if (end < 0) { append(rest); break }
                    append(rest.substring(0, boldStart))
                    pushStyle(boldStyle); append(rest.substring(boldStart + 2, end)); pop()
                    rest = rest.substring(end + 2)
                }
                else -> { append(rest); break }
            }
        }
    }
