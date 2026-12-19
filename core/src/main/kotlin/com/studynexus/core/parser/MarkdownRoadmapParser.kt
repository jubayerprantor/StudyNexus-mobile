package com.studynexus.core.parser

data class ParsedTopic(
    val title: String,
    val done: Boolean,
) {
    companion object {
        fun fromRaw(raw: String): ParsedTopic {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("[x]") -> ParsedTopic(trimmed.removePrefix("[x]").trim(), done = true)
                trimmed.startsWith("[ ]") -> ParsedTopic(trimmed.removePrefix("[ ]").trim(), done = false)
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

    fun parseMarkdownTableRaw(markdown: String): List<RawParsedMilestone> {
        val lines = markdown.trim().split('\n')
        val headerIdx = lines.indexOfFirst { line ->
            val lower = line.lowercase()
            line.contains('|') && (lower.contains("day") || lower.contains("milestone"))
        }
        require(headerIdx >= 0) { "Could not find a valid Markdown table header." }

        val headers = splitTableCells(lines[headerIdx])
        val taskColIdx = headers.indexOfFirst {
            val lower = it.lowercase()
            lower.contains("topics") || lower.contains("tasks")
        }.takeIf { it >= 0 }

        val durationColIdx = headers.indexOfFirst {
            val lower = it.lowercase()
            lower.contains("duration") || lower.contains("allocated days")
        }.takeIf { it >= 0 }

        val roadmap = mutableListOf<RawParsedMilestone>()
        for (row in lines.drop(headerIdx + 2)) {
            if (!row.contains('|')) continue
            val cells = splitTableCells(row)
            if (cells.size < 2) continue

            val dayNumber = jsParseInt(cells[0])?.takeIf { it > 0 } ?: (roadmap.size + 1)
            val cleanedTitle = stripHtmlTags(cells[1])
            val title = cleanedTitle.ifEmpty { "Untitled Milestone" }
            val objective = cells.getOrNull(2)?.let { stripHtmlTags(it) } ?: ""
            val topics = taskColIdx?.let { idx -> extractTopicStrings(cells.getOrNull(idx) ?: "") } ?: emptyList()
            val durationDays = durationColIdx?.let { idx ->
                cells.getOrNull(idx)?.let { jsParseInt(it) }?.takeIf { it > 0 }
            } ?: 7

            roadmap.add(
                RawParsedMilestone(
                    dayNumber = dayNumber,
                    title = title,
                    objective = objective,
                    topics = topics,
                    durationDays = durationDays,
                ),
            )
        }
        return roadmap
    }

    private fun splitTableCells(line: String): List<String> =
        line.split('|').map { it.trim() }.filter { it.isNotEmpty() }

    private fun stripHtmlTags(input: String): String {
        val out = StringBuilder(input.length)
        var inTag = false
        for (ch in input) {
            when {
                ch == '<' -> inTag = true
                ch == '>' && inTag -> inTag = false
                !inTag -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun jsParseInt(input: String): Int? {
        val trimmed = input.trimStart()
        if (trimmed.isEmpty()) return null
        var idx = 0
        var sign = 1
        if (trimmed[0] == '-') {
            sign = -1
            idx = 1
        } else if (trimmed[0] == '+') {
            idx = 1
        }
        val start = idx
        while (idx < trimmed.length && trimmed[idx].isDigit()) {
            idx++
        }
        if (idx == start) return null
        return trimmed.substring(start, idx).toIntOrNull()?.times(sign)
    }

    private fun extractTopicStrings(taskCell: String): List<String> {
        val clean = stripHtmlTags(taskCell).replace("\\n", "\n")
        val checkboxes = extractCheckboxMatches(clean)
        if (checkboxes.isNotEmpty()) return checkboxes

        return splitTopicDelimiters(clean)
            .map { it.trim() }
            .filter { it.length > 2 }
    }

    private fun extractCheckboxMatches(input: String): List<String> {
        val matches = mutableListOf<String>()
        var i = 0
        while (i + 2 < input.length) {
            val isBox = input[i] == '[' && (input[i + 1] == ' ' || input[i + 1] == 'x') && input[i + 2] == ']'
            if (isBox) {
                var end = i + 3
                while (end < input.length && input[end] != '[' && input[end] != '\n') {
                    end++
                }
                if (end > i + 3) {
                    matches.add(input.substring(i, end).trim())
                }
                i = end
            } else {
                i++
            }
        }
        return matches
    }

    private fun splitTopicDelimiters(input: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\n' || ch == ',' || ch == '•' || ch == ';') {
                parts.add(input.substring(start, i))
                i++
                start = i
                continue
            }
            if (ch.isDigit()) {
                var digits = 0
                while (i + digits < input.length && input[i + digits].isDigit()) {
                    digits++
                }
                if (i + digits < input.length && input[i + digits] == '.') {
                    parts.add(input.substring(start, i))
                    i += digits + 1
                    start = i
                    continue
                }
            }
            i++
        }
        parts.add(input.substring(start))
        return parts
    }
}
