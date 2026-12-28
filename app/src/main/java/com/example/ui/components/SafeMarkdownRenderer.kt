package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.dsu.DsuValidator
import com.example.ui.theme.HyperTheme

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class NumberedList(val items: List<Pair<String, String>>) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data class Callout(val text: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

data class MarkdownSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val linkUrl: String? = null
)

/**
 * Pure Kotlin safe Markdown parser & sanitizer for Support Assistant replies.
 *
 * Guarantees:
 * - Strips all HTML / `<script>` / `<style>` markup (zero injection risk).
 * - Parses headings, bold/italic/inline code, bullet lists, numbered lists,
 *   GFM tables, blockquotes/callouts, and horizontal dividers.
 * - Normalizes malformed Markdown (unclosed `**`, stray `*`, orphan `#`)
 *   so users never see raw formatting symbols.
 */
object SafeMarkdownParser {
    private val SCRIPT_STYLE_REGEX = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HEADING_REGEX = Regex("^(#{1,4})\\s+(.+)$")
    private val STRAY_HASH_REGEX = Regex("^#{1,4}(?=\\S)(.+)$")
    private val BULLET_REGEX = Regex("^\\s*[-*•–]\\s+(.+)$")
    private val NUMBERED_REGEX = Regex("^\\s*(\\d+)[.)]\\s+(.+)$")
    private val DIVIDER_REGEX = Regex("^\\s*([-*_])\\1{2,}\\s*$")
    private val TABLE_SEP_CELL_REGEX = Regex("^:?-{2,}:?$")

    fun sanitize(raw: String): String = raw
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace(SCRIPT_STYLE_REGEX, "")
        .replace(HTML_TAG_REGEX, "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")

    fun parse(raw: String): List<MarkdownBlock> {
        val cleaned = sanitize(raw)
        if (cleaned.isBlank()) return emptyList()

        val lines = cleaned.split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            if (DIVIDER_REGEX.matches(trimmed)) {
                blocks += MarkdownBlock.Divider
                i++
                continue
            }

            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
                ?: STRAY_HASH_REGEX.matchEntire(trimmed)?.let { m ->
                    val prefixLen = trimmed.takeWhile { it == '#' }.length
                    if (prefixLen in 1..4) null else m
                }
            if (headingMatch != null && headingMatch.groupValues.size >= 3) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 3)
                blocks += MarkdownBlock.Heading(level, headingMatch.groupValues[2].trim())
                i++
                continue
            }
            if (trimmed.startsWith("#") && trimmed.length > 1) {
                val hashes = trimmed.takeWhile { it == '#' }.length
                val rest = trimmed.drop(hashes).trim()
                if (hashes in 1..4 && rest.isNotEmpty() && !rest.startsWith("HSP-") && !rest.startsWith("BUG-") && !rest.startsWith("TKT-")) {
                    blocks += MarkdownBlock.Heading(hashes.coerceIn(1, 3), rest)
                    i++
                    continue
                }
            }

            // Table detection: header line with pipes followed by separator line
            if (isTableRow(trimmed) && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim())) {
                val headers = splitTableRow(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && isTableRow(lines[i].trim())) {
                    val row = splitTableRow(lines[i].trim())
                    val padded = if (row.size < headers.size) {
                        row + List(headers.size - row.size) { "" }
                    } else {
                        row.take(headers.size)
                    }
                    rows += padded
                    i++
                }
                if (headers.isNotEmpty()) {
                    blocks += MarkdownBlock.Table(headers, rows)
                }
                continue
            }

            // Blockquote / Callout notice
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines += lines[i].trim().removePrefix(">").trim()
                    i++
                }
                val text = quoteLines.filter { it.isNotEmpty() }.joinToString("\n")
                if (text.isNotEmpty()) blocks += MarkdownBlock.Callout(text)
                continue
            }

            // Bullet list
            if (BULLET_REGEX.matches(line)) {
                val items = mutableListOf<String>()
                while (i < lines.size) {
                    val m = BULLET_REGEX.matchEntire(lines[i]) ?: break
                    items += m.groupValues[1].trim()
                    i++
                }
                if (items.isNotEmpty()) blocks += MarkdownBlock.BulletList(items)
                continue
            }

            // Numbered list
            if (NUMBERED_REGEX.matches(line)) {
                val items = mutableListOf<Pair<String, String>>()
                while (i < lines.size) {
                    val m = NUMBERED_REGEX.matchEntire(lines[i]) ?: break
                    items += m.groupValues[1] to m.groupValues[2].trim()
                    i++
                }
                if (items.isNotEmpty()) blocks += MarkdownBlock.NumberedList(items)
                continue
            }

            // Paragraph (collect consecutive non-structural lines)
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                val curTrim = cur.trim()
                if (curTrim.isEmpty() ||
                    DIVIDER_REGEX.matches(curTrim) ||
                    HEADING_REGEX.matches(curTrim) ||
                    curTrim.startsWith(">") ||
                    BULLET_REGEX.matches(cur) ||
                    NUMBERED_REGEX.matches(cur) ||
                    (isTableRow(curTrim) && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim()))
                ) {
                    break
                }
                paraLines += curTrim
                i++
            }
            if (paraLines.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(paraLines.joinToString("\n"))
            }
        }
        return blocks
    }

    private val MD_LINK_REGEX = Regex("^\\[([^\\]]+)]\\(([^)]+)\\)")
    private val BARE_SAFE_LINK_REGEX = Regex("^(https://[^\\s<>)\"]+)|(mailto:[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,})")

    fun sanitizeLinkUrl(rawUrl: String): String? {
        val url = rawUrl.trim()
        if (url.isEmpty() || url.length > 512) return null
        if (DsuValidator.isSafeExternalUrl(url)) return url
        if (url.startsWith("mailto:", ignoreCase = true)) {
            val email = url.substringAfter(':').trim()
            if (Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$").matches(email)) {
                return "mailto:$email"
            }
        }
        return null
    }

    /**
     * Parses inline `**bold**`, `*italic*`, `` `code` ``, `[label](https://...)`,
     * and safe bare `https://` / `mailto:` links cleanly, stripping unsafe schemes
     * and unmatched/malformed delimiters so raw Markdown syntax never leaks.
     */
    fun parseInline(raw: String): List<MarkdownSpan> {
        val text = raw.replace("__", "**")
        val spans = mutableListOf<MarkdownSpan>()
        val buffer = StringBuilder()

        fun flush() {
            if (buffer.isNotEmpty()) {
                spans += MarkdownSpan(buffer.toString())
                buffer.clear()
            }
        }

        var i = 0
        while (i < text.length) {
            val remaining = text.substring(i)
            val mdLink = if (text[i] == '[') MD_LINK_REGEX.find(remaining) else null
            val bareLink = if (text[i] == 'h' || text[i] == 'm') BARE_SAFE_LINK_REGEX.find(remaining) else null

            when {
                mdLink != null -> {
                    flush()
                    val label = mdLink.groupValues[1].trim()
                    val safeUrl = sanitizeLinkUrl(mdLink.groupValues[2])
                    if (label.isNotEmpty()) {
                        spans += MarkdownSpan(text = label, linkUrl = safeUrl)
                    }
                    i += mdLink.value.length
                }
                bareLink != null -> {
                    flush()
                    val rawMatch = bareLink.value.trimEnd('.', ',', ';', ':')
                    val safeUrl = sanitizeLinkUrl(rawMatch)
                    spans += MarkdownSpan(text = rawMatch, linkUrl = safeUrl)
                    i += rawMatch.length
                }
                text.startsWith("**", i) -> {
                    val close = text.indexOf("**", i + 2)
                    if (close > i + 2) {
                        flush()
                        val inner = text.substring(i + 2, close).replace("`", "")
                        if (inner.isNotEmpty()) {
                            spans += MarkdownSpan(inner, bold = true)
                        }
                        i = close + 2
                    } else {
                        // Drop unclosed ** delimiter
                        i += 2
                    }
                }
                text[i] == '`' -> {
                    val close = text.indexOf('`', i + 1)
                    if (close > i + 1) {
                        flush()
                        val inner = text.substring(i + 1, close)
                        if (inner.isNotEmpty()) {
                            spans += MarkdownSpan(inner, code = true)
                        }
                        i = close + 1
                    } else {
                        i++
                    }
                }
                text[i] == '*' -> {
                    val close = text.indexOf('*', i + 1)
                    val isWordItalic = close > i + 1 && !text[i + 1].isWhitespace()
                    if (isWordItalic) {
                        flush()
                        val inner = text.substring(i + 1, close)
                        if (inner.isNotEmpty()) {
                            spans += MarkdownSpan(inner, italic = true)
                        }
                        i = close + 1
                    } else {
                        // Drop stray unmatched asterisk
                        i++
                    }
                }
                else -> {
                    buffer.append(text[i])
                    i++
                }
            }
        }
        flush()
        return spans
    }

    fun toPlainText(raw: String): String {
        val blocks = parse(raw)
        return buildString {
            blocks.forEachIndexed { idx, block ->
                if (idx > 0) append("\n\n")
                when (block) {
                    is MarkdownBlock.Heading -> append(stripInline(block.text))
                    is MarkdownBlock.Paragraph -> append(stripInline(block.text))
                    is MarkdownBlock.BulletList -> append(block.items.joinToString("\n") { "• ${stripInline(it)}" })
                    is MarkdownBlock.NumberedList -> append(block.items.joinToString("\n") { "${it.first}. ${stripInline(it.second)}" })
                    is MarkdownBlock.Table -> {
                        append(block.headers.joinToString(" | ") { stripInline(it) })
                        block.rows.forEach { r ->
                            append("\n")
                            append(r.joinToString(" | ") { stripInline(it) })
                        }
                    }
                    is MarkdownBlock.Callout -> append(stripInline(block.text))
                    MarkdownBlock.Divider -> append("———")
                }
            }
        }
    }

    private fun stripInline(text: String): String =
        parseInline(text).joinToString("") { it.text }

    private fun isTableRow(line: String): Boolean =
        line.contains('|') && line.split('|').count { it.trim().isNotEmpty() } >= 2

    private fun isTableSeparator(line: String): Boolean {
        if (!line.contains('|') || !line.contains('-')) return false
        val cells = splitTableRow(line)
        return cells.isNotEmpty() && cells.all { TABLE_SEP_CELL_REGEX.matches(it) }
    }

    private fun splitTableRow(line: String): List<String> =
        line.trim()
            .removePrefix("|")
            .removeSuffix("|")
            .split('|')
            .map { it.trim() }
}

@Composable
fun SafeMarkdownText(
    markdown: String,
    isStreaming: Boolean = false,
    modifier: Modifier = Modifier
) {
    val displayInput = if (isStreaming) "$markdown" else markdown
    val blocks = remember(displayInput) { SafeMarkdownParser.parse(displayInput) }

    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val supportingTextColor = HyperTheme.colors.supportingText
    val mutedTextColor = HyperTheme.colors.mutedText
    val codeBgColor = HyperTheme.colors.elevatedSurface
    val cardSurface = HyperTheme.colors.cardSurface
    val dividerColor = HyperTheme.colors.subtleDivider

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        blocks.forEachIndexed { index, block ->
            val appendCursor = isStreaming && index == blocks.lastIndex
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                        2 -> MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.5.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.Bold
                        )
                        else -> MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    val topPad = if (index > 0) 4.dp else 0.dp
                    Text(
                        text = buildInlineAnnotated(
                            raw = block.text,
                            codeBg = codeBgColor,
                            codeFg = primaryTextColor,
                            appendCursor = appendCursor
                        ),
                        style = style,
                        color = primaryTextColor,
                        modifier = Modifier.padding(top = topPad)
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = buildInlineAnnotated(
                            raw = block.text,
                            codeBg = codeBgColor,
                            codeFg = primaryTextColor,
                            appendCursor = appendCursor
                        ),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            lineHeight = 23.sp
                        ),
                        color = primaryTextColor
                    )
                }

                is MarkdownBlock.BulletList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        block.items.forEachIndexed { itemIdx, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = supportingTextColor,
                                    modifier = Modifier.padding(start = 2.dp)
                                )
                                Text(
                                    text = buildInlineAnnotated(
                                        raw = item,
                                        codeBg = codeBgColor,
                                        codeFg = primaryTextColor,
                                        appendCursor = appendCursor && itemIdx == block.items.lastIndex
                                    ),
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 14.5.sp,
                                        lineHeight = 22.sp
                                    ),
                                    color = primaryTextColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.NumberedList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        block.items.forEachIndexed { itemIdx, (num, item) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "$num.",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        lineHeight = 22.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = supportingTextColor,
                                    modifier = Modifier.widthIn(min = 20.dp)
                                )
                                Text(
                                    text = buildInlineAnnotated(
                                        raw = item,
                                        codeBg = codeBgColor,
                                        codeFg = primaryTextColor,
                                        appendCursor = appendCursor && itemIdx == block.items.lastIndex
                                    ),
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 14.5.sp,
                                        lineHeight = 22.sp
                                    ),
                                    color = primaryTextColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.Table -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cardSurface,
                        border = BorderStroke(1.dp, dividerColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            // Header row
                            Row(
                                modifier = Modifier
                                    .background(codeBgColor)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                block.headers.forEach { header ->
                                    Text(
                                        text = buildInlineAnnotated(
                                            raw = header,
                                            codeBg = cardSurface,
                                            codeFg = primaryTextColor,
                                            appendCursor = false
                                        ),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        ),
                                        color = primaryTextColor,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(min = 96.dp, max = 180.dp)
                                    )
                                }
                            }
                            block.rows.forEach { row ->
                                HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    row.forEach { cell ->
                                        Text(
                                            text = buildInlineAnnotated(
                                                raw = cell,
                                                codeBg = codeBgColor,
                                                codeFg = primaryTextColor,
                                                appendCursor = false
                                            ),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 12.5.sp,
                                                lineHeight = 18.sp
                                            ),
                                            color = supportingTextColor,
                                            modifier = Modifier.widthIn(min = 96.dp, max = 180.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is MarkdownBlock.Callout -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cardSurface,
                        border = BorderStroke(1.dp, dividerColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp))
                                    .background(primaryTextColor.copy(alpha = 0.72f))
                            )
                            Text(
                                text = buildInlineAnnotated(
                                    raw = block.text,
                                    codeBg = codeBgColor,
                                    codeFg = primaryTextColor,
                                    appendCursor = appendCursor
                                ),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp
                                ),
                                color = supportingTextColor,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = dividerColor.copy(alpha = 0.85f),
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }

        if (blocks.isEmpty() && isStreaming) {
            Text(
                text = "▍",
                style = MaterialTheme.typography.bodyLarge,
                color = mutedTextColor
            )
        }
    }
}

private fun buildInlineAnnotated(
    raw: String,
    codeBg: androidx.compose.ui.graphics.Color,
    codeFg: androidx.compose.ui.graphics.Color,
    appendCursor: Boolean
): AnnotatedString = buildAnnotatedString {
    val spans = SafeMarkdownParser.parseInline(raw)
    spans.forEach { span ->
        if (span.linkUrl != null) {
            val safeUrl = span.linkUrl
            pushLink(
                LinkAnnotation.Url(
                    url = safeUrl,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = codeFg,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                )
            )
            append(span.text)
            pop()
        } else {
            val style = when {
                span.code -> SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    background = codeBg,
                    color = codeFg
                )
                span.bold -> SpanStyle(fontWeight = FontWeight.Bold)
                span.italic -> SpanStyle(fontStyle = FontStyle.Italic)
                else -> null
            }
            if (style != null) {
                pushStyle(style)
                append(span.text)
                pop()
            } else {
                append(span.text)
            }
        }
    }
    if (appendCursor) {
        append("▍")
    }
}
