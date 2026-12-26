package com.studynexus.core.parser

data class ParsedTopic(
    val title: String,
    val done: Boolean,
) {
    companion object {
        fun fromRaw(raw: String): ParsedTopic {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("[x]") || trimmed.startsWith("[X]") -> ParsedTopic(trimmed.drop(3).trim(), done = true)
                trimmed.startsWith("[ ]") -> ParsedTopic(trimmed.drop(3).trim(), done = false)
                else -> ParsedTopic(trimmed, done = false)
            }
        }
    }
}

data class RawParsedMilestone(
    val dayNumber: Int,
    val title: String,
    val objective: String,
    val topics: List<String>,
    val durationDays: Int,
)

data class ParsedMilestone(
    val dayNumber: Int,
    val title: String,
    val objective: String,
    val topics: List<ParsedTopic>,
    val durationDays: Int,
)

/**
 * Reads and writes roadmap tables.
 *
 * Follows the desktop app (`parser.rs`), so a table pasted or exported on one reads the same on
 * the other.
 */
object MarkdownRoadmapParser {
    fun parseMarkdownTable(markdown: String): List<ParsedMilestone> {
        return parseMarkdownTableRaw(markdown).map { row ->
            ParsedMilestone(
                dayNumber = row.dayNumber,
                title = row.title,
                objective = row.objective,
                topics = row.topics.map { ParsedTopic.fromRaw(it) },
                durationDays = row.durationDays,
            )
        }
    }

    /** Like [parseMarkdownTable], keeping the `[x]` or `[ ]` in front of each checklist topic. */
    fun parseMarkdownTableRaw(markdown: String): List<RawParsedMilestone> {
        val lines = markdown.trim().split('\n')
        fun looksLikeHeader(line: String) =
            '|' in line && (line.contains("day", ignoreCase = true) || line.contains("milestone", ignoreCase = true))

        // Prefer a line with the `| --- |` row under it, so text above the table is not taken for one.
        val headerIdx = lines.indices
            .firstOrNull { looksLikeHeader(lines[it]) && isSeparatorRow(lines.getOrElse(it + 1) { "" }) }
            ?: lines.indexOfFirst { looksLikeHeader(it) }
        require(headerIdx >= 0) { "Could not find a valid Markdown table header." }

        val headers = splitTableCells(lines[headerIdx]).map { it.lowercase() }
        val topicsColumn = headers.indexOfFirst { "topics" in it || "tasks" in it }
        val durationColumn = headers.indexOfFirst { "duration" in it || "allocated days" in it }

        val roadmap = mutableListOf<RawParsedMilestone>()
        for (row in lines.drop(headerIdx + 2)) {
            if ('|' !in row) continue
            val cells = splitTableCells(row)
            if (cells.size < 2 || cells.all { it.isEmpty() }) continue

            roadmap.add(
                RawParsedMilestone(
                    dayNumber = positiveInt(cells[0]) ?: (roadmap.size + 1),
                    title = singleLine(cleanCell(cells[1])).ifEmpty { "Untitled Milestone" },
                    objective = cleanCell(cells.getOrElse(2) { "" }).trim(),
                    topics = extractTopics(cells.getOrElse(topicsColumn) { "" }),
                    durationDays = cells.getOrNull(durationColumn)?.let { positiveInt(it) } ?: 7,
                ),
            )
        }
        return roadmap
    }

    /** Writes a table that [parseMarkdownTable] reads back unchanged. */
    fun formatMarkdownTable(milestones: List<ParsedMilestone>): String = buildString {
        append("| Day | Milestone | Objective | Topics | Duration |\n")
        append("| --- | --- | --- | --- | --- |\n")
        for (ms in milestones) {
            val topics = ms.topics.joinToString("; ") { "${if (it.done) "[x]" else "[ ]"} ${escapeTopicCell(it.title)}" }
            append("| ${ms.dayNumber} | ${escapeTableCell(ms.title)} | ${escapeTableCell(ms.objective)}")
            append(" | $topics | ${ms.durationDays} |\n")
        }
    }

    /** Formats text for a table cell so that [parseMarkdownTable] reads the same text back. */
    fun escapeTableCell(raw: String): String {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val out = StringBuilder(text.length)
        text.forEachIndexed { i, ch ->
            when {
                ch == '\n' -> {
                    // Keep a closing backslash from escaping the tag.
                    if (out.endsWith('\\')) out.append(' ')
                    out.append("<br>")
                }
                ch == '|' -> out.append("\\|")
                ch == '<' && htmlTagAt(text, i) != null -> out.append("\\<")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    /** Formats one topic for the checklist cell, like [escapeTableCell]. */
    fun escapeTopicCell(raw: String): String {
        val line = raw.replace('\r', ' ').replace('\n', ' ')
        val out = StringBuilder(line.length)
        line.forEachIndexed { i, ch ->
            val isBreak = isEscapedNewlineAt(line, i)
            val isBox = isCheckboxAt(line, i) && (canStartTopicAt(line, i) || line.getOrNull(i - 1) == '\\')
            if (isBreak || isBox) out.append('\\')
            out.append(ch)
        }
        return escapeTableCell(out.toString())
    }

    private fun isSeparatorRow(line: String): Boolean =
        '-' in line && line.all { it == '|' || it == '-' || it == ':' || it.isWhitespace() }

    /** Splits a table row on `|`, except `\|`, keeping empty cells so later columns stay in place. */
    private fun splitTableCells(line: String): List<String> {
        val trimmed = line.trim()
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        for (ch in trimmed) {
            when {
                ch != '|' -> cell.append(ch)
                cell.endsWith('\\') -> cell.setCharAt(cell.lastIndex, '|')
                else -> {
                    cells.add(cell.toString())
                    cell.setLength(0)
                }
            }
        }
        // Text after the last pipe is a cell only when the row has no closing pipe.
        if (cell.isNotBlank()) cells.add(cell.toString())
        if (trimmed.startsWith('|') && cells.isNotEmpty()) cells.removeAt(0)
        return cells.map { it.trim() }
    }

    private val HTML_TAGS = setOf(
        "a", "abbr", "b", "big", "blockquote", "br", "center", "code", "del", "details", "div", "em",
        "font", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "i", "img", "ins", "kbd", "li", "mark",
        "ol", "p", "pre", "s", "small", "span", "strike", "strong", "sub", "summary", "sup", "u", "ul",
    )

    private class HtmlTag(val name: String, val length: Int)

    private fun isAsciiAlphanumeric(ch: Char) = ch in '0'..'9' || ch in 'a'..'z' || ch in 'A'..'Z'

    /**
     * Matches a known HTML tag at [index]. Anything else that starts with `<`, such as `a < b` or
     * `Vec<T>`, is ordinary text.
     */
    private fun htmlTagAt(text: String, index: Int): HtmlTag? {
        if (text.getOrNull(index) != '<') return null
        val close = text.indexOf('>', index)
        if (close < 0) return null
        val body = text.substring(index + 1, close).removePrefix("/")
        val name = body.takeWhile { isAsciiAlphanumeric(it) }
        val rest = body.drop(name.length)
        val isBare = rest.trimEnd('/').isBlank()
        val hasAttributes = rest.firstOrNull()?.isWhitespace() == true && '=' in rest
        if (!isBare && !hasAttributes) return null
        // A single capital is more likely a type parameter, as in `Vec<S>`.
        if (name.length == 1 && name[0] in 'A'..'Z') return null
        val lower = name.lowercase()
        return if (lower in HTML_TAGS) HtmlTag(lower, close - index + 1) else null
    }

    /** Removes known HTML tags, turning `<br>` and list items into line breaks. */
    private fun cleanCell(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val tag = htmlTagAt(input, i)
            if (tag != null) {
                if (tag.name == "br" || tag.name == "li") {
                    while (out.endsWith(' ')) out.setLength(out.length - 1)
                    out.append('\n')
                }
                i += tag.length
                continue
            }
            val escapedTag = if (input[i] == '\\') htmlTagAt(input, i + 1) else null
            if (escapedTag != null) {
                out.append(input, i + 1, i + 1 + escapedTag.length)
                i += 1 + escapedTag.length
                continue
            }
            out.append(input[i++])
        }
        return out.toString()
    }

    private fun singleLine(text: String): String =
        text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** Reads the whole number at the start of [input], such as 3 in "3 days", if it is above 0. */
    private fun positiveInt(input: String): Int? =
        input.trimStart().removePrefix("+").takeWhile { it in '0'..'9' }.toIntOrNull()?.takeIf { it > 0 }

    private fun extractTopics(cell: String): List<String> {
        val clean = expandEscapedNewlines(cleanCell(cell))
        return extractCheckboxTopics(clean).ifEmpty {
            splitTopicList(clean)
                .map { it.trim() }
                .map { (if (it.startsWith("- ") || it.startsWith("* ")) it.drop(2) else it).trim() }
                // Leftover punctuation, or a dash used for "none", is not a topic.
                .filterNot { topic -> topic.all { isAsciiPunctuation(it) || it == '–' || it == '—' } }
        }
    }

    private fun isAsciiPunctuation(ch: Char) = ch in '!'..'~' && !isAsciiAlphanumeric(ch)

    /**
     * Whether a typed-out `\n` is at [index]. One followed by a small letter is kept as text, since
     * it is more likely a word such as LaTeX's `\nabla`.
     */
    private fun isEscapedNewlineAt(text: String, index: Int): Boolean =
        text.startsWith("\\n", index) && text.getOrNull(index + 2)?.let { it in 'a'..'z' } != true

    /** Turns a typed-out `\n` into a line break, and `\\n` into the text `\n`. */
    private fun expandEscapedNewlines(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (isEscapedNewlineAt(input, i)) {
                out.append(if (out.endsWith('\\')) 'n' else '\n')
                i += 2
            } else {
                out.append(input[i++])
            }
        }
        return out.toString()
    }

    private fun isCheckboxAt(text: String, index: Int): Boolean =
        text.startsWith("[ ]", index) || text.startsWith("[x]", index) || text.startsWith("[X]", index)

    /** Whether a new topic can start at [index], so `arr[x]` is not read as a checkbox. */
    private fun canStartTopicAt(text: String, index: Int): Boolean {
        val before = text.getOrNull(index - 1) ?: return true
        return before.isWhitespace() || before in ";,•-*"
    }

    private fun extractCheckboxTopics(input: String): List<String> {
        val topics = mutableListOf<String>()
        for (line in input.split('\n')) {
            val starts = line.indices.filter { isCheckboxAt(line, it) && canStartTopicAt(line, it) }
            starts.forEachIndexed { n, start ->
                val next = starts.getOrNull(n + 1)
                var title = line.substring(start + 3, next ?: line.length).trim()
                // Drop only the separator before the next checkbox.
                if (next != null && title.isNotEmpty() && title.last() in ";,•") title = title.dropLast(1).trimEnd()
                if (title.isEmpty()) return@forEachIndexed
                val mark = if (line.startsWith("[ ]", start)) "[ ]" else "[x]"
                topics.add("$mark ${title.replace("\\[ ]", "[ ]").replace("\\[x]", "[x]").replace("\\[X]", "[X]")}")
            }
        }
        return topics
    }

    /** The length of the bracketed text at [index], or 0 if it does not close on the same line. */
    private fun bracketedLength(text: String, index: Int): Int {
        val open = ArrayDeque<Char>()
        for (i in index until text.length) {
            when (val ch = text[i]) {
                '(' -> open.addLast(')')
                '[' -> open.addLast(']')
                '{' -> open.addLast('}')
                '\n' -> return 0
                else -> if (open.lastOrNull() == ch) open.removeAt(open.lastIndex)
            }
            if (open.isEmpty()) return if (i > index) i - index + 1 else 0
        }
        return 0
    }

    private fun splitTopicList(input: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\n' || ch in ",•;") {
                parts.add(input.substring(start, i))
                start = ++i
                continue
            }
            val bracketed = bracketedLength(input, i)
            if (bracketed > 0) {
                i += bracketed
                continue
            }
            // A list number such as "2." stands on its own, unlike the one in "Python 3.12".
            if (ch in '0'..'9') {
                var end = i
                while (end < input.length && input[end] in '0'..'9') end++
                val startsWord = i == 0 || input[i - 1].isWhitespace()
                val isListNumber = startsWord && input.getOrNull(end) == '.' &&
                    input.getOrNull(end + 1)?.isWhitespace() == true
                if (isListNumber) {
                    parts.add(input.substring(start, i))
                    start = end + 1
                }
                i = if (isListNumber) end + 1 else end
                continue
            }
            i++
        }
        parts.add(input.substring(start))
        return parts
    }
}
