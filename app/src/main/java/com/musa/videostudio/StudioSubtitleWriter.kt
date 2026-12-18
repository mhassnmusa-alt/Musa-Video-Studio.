package com.musa.videostudio

/** Converts common SRT/VTT cues to ASS for in-video subtitle rendering by FFmpeg/libass. */
object StudioSubtitleWriter {
    private data class Cue(val start: Long, val end: Long, val text: String)

    fun toAss(settings: SubtitleSettings): String {
        val cues = parse(settings.content)
        val style = "[V4+ Styles]\n" +
            "Format: Name,Fontname,Fontsize,PrimaryColour,SecondaryColour,OutlineColour,BackColour,Bold,Italic,Underline,StrikeOut,ScaleX,ScaleY,Spacing,Angle,BorderStyle,Outline,Shadow,Alignment,MarginL,MarginR,MarginV,Encoding\n" +
            "Style: Default,${assText(settings.fontName)},${settings.fontSize.coerceIn(10,160)},${settings.primaryColor},&H000000FF,${settings.outlineColor},&H80000000,0,0,0,0,100,100,0,0,1,${settings.outline.coerceIn(0,8)},1,2,36,36,${settings.bottomMargin.coerceIn(0,500)},1\n"
        val events = StringBuilder()
        events.append("[Events]\n")
        events.append("Format: Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text\n")
        cues.forEach { cue ->
            events.append("Dialogue: 0,${assTime(cue.start)},${assTime(cue.end)},Default,,0,0,0,,${assText(cue.text).replace("\n", "\\N")}\n")
        }
        return "[Script Info]\nScriptType: v4.00+\nWrapStyle: 2\nScaledBorderAndShadow: yes\nPlayResX: 1920\nPlayResY: 1080\n\n$style\n$events"
    }

    private fun parse(raw: String): List<Cue> {
        val normalized = raw.removePrefix("\uFEFF").replace("\r", "").replace(Regex("(?m)^WEBVTT.*\n"), "")
        return normalized.split(Regex("\n\\s*\n")).mapNotNull { block ->
            val lines = block.lines()
            val timing = lines.firstOrNull { it.contains("-->") } ?: return@mapNotNull null
            val pair = timing.split("-->")
            if (pair.size != 2) return@mapNotNull null
            val start = millis(pair[0].trim()) ?: return@mapNotNull null
            val end = millis(pair[1].trim().split(Regex("\\s+"))[0]) ?: return@mapNotNull null
            val index = lines.indexOf(timing)
            val text = lines.drop(index + 1).joinToString("\n").replace(Regex("<[^>]*>"), "").trim()
            if (end <= start || text.isBlank()) null else Cue(start, end, text)
        }.sortedBy { it.start }
    }

    private fun millis(value: String): Long? {
        val parts = value.replace(',', '.').split(':')
        if (parts.size !in 2..3) return null
        val seconds = parts.last().toDoubleOrNull() ?: return null
        val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
        val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0L
        return hours * 3_600_000L + minutes * 60_000L + (seconds * 1000.0).toLong()
    }

    private fun assTime(ms: Long): String {
        val centiseconds = ms.coerceAtLeast(0L) / 10L
        val h = centiseconds / 360000L
        val m = centiseconds / 6000L % 60L
        val s = centiseconds / 100L % 60L
        val cs = centiseconds % 100L
        return "%d:%02d:%02d.%02d".format(java.util.Locale.US, h, m, s, cs)
    }

    private fun assText(value: String) = value
        .replace("\\", "\\\\")
        .replace("{", "\\{")
        .replace("}", "\\}")
}
