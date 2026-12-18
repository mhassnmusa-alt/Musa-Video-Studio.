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
enum class VideoEffect(val label: String) { NONE("بدون مؤثر"), GRAYSCALE("أبيض وأسود"), SEPIA("سيبيا"), VINTAGE("قديم"), SHARPEN("زيادة الحدة"), BLUR("ضبابي") }
enum class TransitionType(val label: String, val ffmpeg: String) { NONE("بدون انتقال",""), FADE("تلاشي","fade"), DISSOLVE("ذوبان","dissolve"), WIPE_LEFT("مسح لليسار","wipeleft"), SLIDE_LEFT("انزلاق لليسار","slideleft"), CIRCLE_OPEN("فتح دائري","circleopen") }

data class RenderSegment(val startMs: Long, val endMs: Long, val sourcePath: String? = null)

/** Non-destructive render options. Defaults preserve the existing standard AV1 presets. */
data class RenderSettings(
    val trimStartMs: Long = 0L,
    val trimEndMs: Long? = null,
    val timelineSegments: List<RenderSegment> = emptyList(),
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
    val canvasFit: CanvasFit = CanvasFit.FIT,
    val cropXPercent: Int = 50,
    val cropYPercent: Int = 50,
    val videoEffect: VideoEffect = VideoEffect.NONE,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val transitionType: TransitionType = TransitionType.NONE,
    val transitionDurationMs: Long = 500L
) {
    fun hasAdvancedEdits(): Boolean =
        trimStartMs > 0L || (trimEndMs != null && trimEndMs > trimStartMs) || timelineSegments.isNotEmpty() ||
            subtitleFile?.isFile == true || logoFile?.isFile == true || audioFile?.isFile == true ||
            canvasRatio != CanvasRatio.ORIGINAL || sourceAudioVolume != 1f || videoEffect != VideoEffect.NONE || fadeInMs > 0L || fadeOutMs > 0L || transitionType != TransitionType.NONE
}
