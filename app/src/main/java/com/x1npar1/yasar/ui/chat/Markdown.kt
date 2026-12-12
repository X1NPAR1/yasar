package com.x1npar1.yasar.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Block-level pieces of the small markdown subset assistants actually produce. */
internal sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock

    data class Heading(val text: String) : MdBlock

    data class Bullet(val marker: String, val text: String) : MdBlock

    data class Code(val text: String) : MdBlock
}

internal fun parseMarkdown(src: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val para = StringBuilder()
    fun flush() {
        if (para.isNotBlank()) out += MdBlock.Paragraph(para.toString().trim())
        para.clear()
    }
    var inCode = false
    val code = StringBuilder()
    for (line in src.lines()) {
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                out += MdBlock.Code(code.toString().trimEnd())
                code.clear()
            } else {
                flush()
            }
            inCode = !inCode
            continue
        }
        if (inCode) {
            code.appendLine(line)
            continue
        }
        val t = line.trim()
        when {
            t.isEmpty() -> flush()
            t.startsWith("#") -> {
                flush()
                out += MdBlock.Heading(t.trimStart('#').trim())
            }
            Regex("^[-*•]\\s+").containsMatchIn(t) -> {
                flush()
                out += MdBlock.Bullet("•", t.replaceFirst(Regex("^[-*•]\\s+"), ""))
            }
            Regex("^\\d+[.)]\\s+").containsMatchIn(t) -> {
                flush()
                val n = t.substringBefore('.').substringBefore(')')
                out += MdBlock.Bullet("$n.", t.replaceFirst(Regex("^\\d+[.)]\\s+"), ""))
            }
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(t)
            }
        }
    }
    if (inCode && code.isNotEmpty()) out += MdBlock.Code(code.toString().trimEnd()) // still streaming
    flush()
    return out
}

/** **bold**, *italic*, `code` → styled spans. */
internal fun inline(
    text: String,
    codeBg: Color,
): AnnotatedString =
    buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) && text.indexOf("**", i + 2) > i + 2 -> {
                    val end = text.indexOf("**", i + 2)
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                }
                text[i] == '`' && text.indexOf('`', i + 1) > i + 1 -> {
                    val end = text.indexOf('`', i + 1)
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                }
                text[i] == '*' && i + 1 < text.length && text[i + 1] != ' ' && text.indexOf('*', i + 1) > i + 1 -> {
                    val end = text.indexOf('*', i + 1)
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(text) { parseMarkdown(text) }
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val body = MaterialTheme.typography.bodyLarge
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in blocks) {
            when (b) {
                is MdBlock.Paragraph -> Text(inline(b.text, codeBg), style = body)
                is MdBlock.Heading -> Text(inline(b.text, codeBg), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                is MdBlock.Bullet ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(b.marker, style = body, modifier = Modifier.width(22.dp))
                        Text(inline(b.text, codeBg), style = body, modifier = Modifier.weight(1f))
                    }
                is MdBlock.Code ->
                    Text(
                        b.text,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier =
                            Modifier.fillMaxWidth()
                                .background(codeBg, RoundedCornerShape(12.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                    )
            }
        }
    }
}
