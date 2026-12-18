package com.musa.videostudio

/** Complete, app-owned edit decision list. URI strings are persisted by the project repository. */
data class StudioProject(
    val id: String,
    val name: String,
    val sourceUri: String? = null,
    val trimInMs: Long = 0L,
    val trimOutMs: Long? = null,
    val output: OutputSettings = OutputSettings(),
    val subtitles: SubtitleSettings = SubtitleSettings(),
    val watermark: WatermarkSettings = WatermarkSettings(),
    val audio: AudioSettings = AudioSettings(),
    val splitMarkersMs: List<Long> = emptyList()
)

data class OutputSettings(
    val width: Int? = null,
    val height: Int = 1080,
    val aspect: AspectMode = AspectMode.SOURCE,
    val crf: Int = 36,
    val preset: Int = 6,
    val audioBitrate: String = "48k"
)

enum class AspectMode { SOURCE, RATIO_16_9, RATIO_9_16, SQUARE, RATIO_4_3, RATIO_21_9 }
enum class WatermarkPosition { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER }

data class SubtitleSettings(
    val enabled: Boolean = false,
    val content: String = "",
    val fontFileUri: String? = null,
    val fontName: String = "Noto Sans",
    val fontSize: Int = 44,
    val primaryColor: String = "&H00FFFFFF",
    val outlineColor: String = "&H00000000",
    val outline: Int = 2,
    val bottomMargin: Int = 48
)

data class WatermarkSettings(
    val enabled: Boolean = false,
    val imageUri: String? = null,
    val scalePercent: Int = 16,
    val position: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val margin: Int = 24,
    val opacity: Float = 1f
)

data class AudioSettings(
    val replacementAudioUri: String? = null,
    val originalVolume: Float = 1f,
    val replacementVolume: Float = 1f,
    val muteOriginal: Boolean = false
)

/**
 * Builds an in-process FFmpeg render graph. Every input must first be copied into
 * this app's cache; no Termux, shell app, or other editor is invoked.
 */
object StudioRenderCommandBuilder {
    data class Inputs(
        val videoPath: String,
        val watermarkPath: String? = null,
        val replacementAudioPath: String? = null,
        val subtitleAssPath: String? = null
    )

    fun build(project: StudioProject, inputs: Inputs, outputPath: String): String {
        require(project.output.height in 144..4320)
        require(project.output.crf in 0..63)
        require(project.output.preset in 0..13)
        require(project.trimInMs >= 0L)
        project.trimOutMs?.let { require(it > project.trimInMs) }

        val args = mutableListOf("-y")
        if (project.trimInMs > 0) args += listOf("-ss", seconds(project.trimInMs))
        args += listOf("-i", quote(inputs.videoPath))

        val logo = project.watermark.enabled && !inputs.watermarkPath.isNullOrBlank()
        val replacementAudio = !inputs.replacementAudioPath.isNullOrBlank()
        if (logo) args += listOf("-i", quote(inputs.watermarkPath!!))
        if (replacementAudio) args += listOf("-i", quote(inputs.replacementAudioPath!!))
        project.trimOutMs?.let { args += listOf("-t", seconds(it - project.trimInMs)) }

        val (width, height) = dimensions(project.output)
        val filters = mutableListOf<String>()
        filters += "scale=$width:$height:force_original_aspect_ratio=decrease:flags=lanczos"
        if (project.output.aspect != AspectMode.SOURCE) {
            filters += "pad=$width:$height:(ow-iw)/2:(oh-ih)/2:black"
        }
        if (project.subtitles.enabled && !inputs.subtitleAssPath.isNullOrBlank()) {
            filters += "subtitles=filename='${filterPath(inputs.subtitleAssPath)}'"
        }

        if (logo) {
            val graph = mutableListOf<String>()
            graph += "[0:v]${filters.joinToString(",")}[base]"
            graph += "[1:v]scale=iw*${project.watermark.scalePercent.coerceIn(1,100)}/100:-1,format=rgba,colorchannelmixer=aa=${project.watermark.opacity.coerceIn(0f,1f)}[wm]"
            val m = project.watermark.margin.coerceAtLeast(0)
            val (x, y) = when (project.watermark.position) {
                WatermarkPosition.TOP_LEFT -> Pair(m.toString(), m.toString())
                WatermarkPosition.TOP_RIGHT -> Pair("W-w-$m", m.toString())
                WatermarkPosition.BOTTOM_LEFT -> Pair(m.toString(), "H-h-$m")
                WatermarkPosition.BOTTOM_RIGHT -> Pair("W-w-$m", "H-h-$m")
                WatermarkPosition.CENTER -> Pair("(W-w)/2", "(H-h)/2")
            }
            graph += "[base][wm]overlay=$x:$y:format=auto[vout]"
            args += listOf("-filter_complex", quote(graph.joinToString(";")), "-map", "[vout]")
        } else {
            args += listOf("-vf", quote(filters.joinToString(",")), "-map", "0:v:0")
        }

        if (replacementAudio) {
            val audioIndex = if (logo) 2 else 1
            args += listOf("-map", "$audioIndex:a:0?", "-af", "volume=${project.audio.replacementVolume.coerceIn(0f,4f)}")
        } else if (project.audio.muteOriginal) {
            args += "-an"
        } else {
            args += listOf("-map", "0:a?", "-af", "volume=${project.audio.originalVolume.coerceIn(0f,4f)}")
        }

        args += listOf(
            "-c:v", "libsvtav1", "-preset", project.output.preset.toString(),
            "-crf", project.output.crf.toString(), "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", project.output.audioBitrate,
            "-movflags", "+faststart", quote(outputPath)
        )
        return args.joinToString(" ")
    }

    private fun dimensions(s: OutputSettings): Pair<String, String> {
        val h = s.height
        val w = s.width?.takeIf { it in 144..7680 } ?: when (s.aspect) {
            AspectMode.RATIO_9_16 -> h * 9 / 16
            AspectMode.SQUARE -> h
            AspectMode.RATIO_4_3 -> h * 4 / 3
            AspectMode.RATIO_21_9 -> h * 21 / 9
            else -> h * 16 / 9
        }
        return Pair("max(2,$w/2*2)", "max(2,$h/2*2)")
    }

    private fun seconds(ms: Long) = "%.3f".format(java.util.Locale.US, ms / 1000.0)
    private fun quote(path: String) = "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    private fun filterPath(path: String) = path.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
}
