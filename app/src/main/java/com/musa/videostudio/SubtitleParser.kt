package com.musa.videostudio

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val style: String? = null
)

/** Parsers for common text subtitle formats. Times are retained in milliseconds. */
object SubtitleParser {
    fun toSrt(cues: List<SubtitleCue>): String = cues.mapIndexed { index, cue ->
        fun stamp(ms: Long): String {
            val value = ms.coerceAtLeast(0L)
            val hours = value / 3_600_000L
            val minutes = (value / 60_000L) % 60L
            val seconds = (value / 1_000L) % 60L
            val millis = value % 1_000L
            return "%02d:%02d:%02d,%03d".format(java.util.Locale.US, hours, minutes, seconds, millis)
        }
        (index + 1).toString() + "\n" + stamp(cue.startMs) + " --> " + stamp(cue.endMs) + "\n" + cue.text
    }.joinToString("\n\n")

    fun parse(content: String, formatHint: String = ""): List<SubtitleCue> {
        val hint = formatHint.lowercase()
        return when {
            hint.endsWith(".ass") || hint.endsWith(".ssa") || content.contains("[Events]") -> parseAss(content)
            hint.endsWith(".vtt") || content.trimStart().startsWith("WEBVTT") -> parseSrtLike(content, vtt = true)
            else -> parseSrtLike(content, vtt = false)
        }
    }

    private fun parseSrtLike(content: String, vtt: Boolean): List<SubtitleCue> {
        val normalized = content.replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split(Regex("\n\\s*\n"))
        val out = mutableListOf<SubtitleCue>()
        val time = Regex("((?:\\d{1,2}:)?\\d{2}:\\d{2}[,.]\\d{1,3})\\s*-->\\s*((?:\\d{1,2}:)?\\d{2}:\\d{2}[,.]\\d{1,3})")
        for (block in blocks) {
            val lines = block.lines()
            val idx = lines.indexOfFirst { time.containsMatchIn(it) }
            if (idx < 0) continue
            val m = time.find(lines[idx]) ?: continue
            val start = parseTime(m.groupValues[1]) ?: continue
            val end = parseTime(m.groupValues[2]) ?: continue
            val text = lines.drop(idx + 1).joinToString("\n").trim()
            if (text.isNotEmpty() && end >= start) out += SubtitleCue(start, end, text)
        }
        return out
    }

    private fun parseAss(content: String): List<SubtitleCue> {
        var format = listOf("Layer","Start","End","Style","Name","MarginL","MarginR","MarginV","Effect","Text")
        val out = mutableListOf<SubtitleCue>()
        content.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("Format:", true)) {
                format = trimmed.substringAfter(':').split(',').map { it.trim() }
            } else if (trimmed.startsWith("Dialogue:", true)) {
                val raw = trimmed.substringAfter(':').trim()
                val parts = raw.split(',', limit = format.size)
                if (parts.size < format.size) return@forEach
                val values = format.mapIndexed { i, key -> key.lowercase() to parts[i].trim() }.toMap()
                val start = parseAssTime(values["start"].orEmpty()) ?: return@forEach
                val end = parseAssTime(values["end"].orEmpty()) ?: return@forEach
                val text = values["text"].orEmpty().replace("\\N", "\n").replace("\\n", "\n")
                if (end >= start && text.isNotBlank()) out += SubtitleCue(start, end, text, values["style"])
            }
        }
        return out
    }

    private fun parseTime(raw: String): Long? {
        val normalized = raw.replace(',', '.')
        val p = normalized.split(':')
        if (p.size !in 2..3) return null
        val hour = if (p.size == 3) p[0].toLongOrNull() ?: return null else 0L
        val minuteText = if (p.size == 3) p[1] else p[0]
        val secondText = if (p.size == 3) p[2] else p[1]
        val sec = secondText.split('.')
        val millis = sec.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
        return hour * 3_600_000L +
            (minuteText.toLongOrNull() ?: return null) * 60_000L +
            (sec[0].toLongOrNull() ?: return null) * 1_000L + millis
    }

    private fun parseAssTime(raw: String): Long? {
        val p = raw.split(':')
        if (p.size != 3) return null
        val sec = p[2].split('.')
        val centis = sec.getOrNull(1)?.toLongOrNull() ?: 0L
        return (p[0].toLongOrNull() ?: return null) * 3_600_000L +
            (p[1].toLongOrNull() ?: return null) * 60_000L +
            (sec[0].toLongOrNull() ?: return null) * 1_000L + centis * 10L
    }
}
