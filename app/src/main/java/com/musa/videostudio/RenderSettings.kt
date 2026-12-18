package com.musa.videostudio

import java.io.File

enum class CanvasRatio(val label: String, val ratio: Float?) {
    ORIGINAL("أصلي", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_4_3("4:3", 4f / 3f)
}

enum class CanvasFit { FIT, FILL }

data class RenderSegment(val startMs: Long, val endMs: Long)\n\n/** Non-destructive render options. Defaults preserve the existing standard AV1 presets. */
data class RenderSettings(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long? = null,\n    val timelineSegments: List<RenderSegment> = emptyList(),
    val subtitleFile: File? = null,
    val fontsDirectory: File? = null,
    val subtitleSize: Int = 42,
    val subtitleMarginV: Int = 70,
    val subtitleFontName: String = "Arial",
    val subtitleColor: String = "FFFFFF",
    val subtitleBold: Boolean = false,
    val logoFile: File? = null,
    val logoSizePercent: Int = 18,
    val logoXPercent: Int = 90,
    val logoYPercent: Int = 8,
    val logoOpacity: Float = 1f,
    val audioFile: File? = null,
    val addedAudioVolume: Float = 1f,
    val sourceAudioVolume: Float = 1f,
    val canvasRatio: CanvasRatio = CanvasRatio.ORIGINAL,
    val canvasFit: CanvasFit = CanvasFit.FIT
) {
    fun hasAdvancedEdits(): Boolean =
        trimStartMs > 0L || (trimEndMs != null && trimEndMs > trimStartMs) || timelineSegments.isNotEmpty() ||
            subtitleFile?.isFile == true || logoFile?.isFile == true || audioFile?.isFile == true ||
            canvasRatio != CanvasRatio.ORIGINAL || sourceAudioVolume != 1f
}
