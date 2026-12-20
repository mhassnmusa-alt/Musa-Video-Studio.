package com.musa.videostudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.provider.MediaStore
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.Statistics
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class FfmpegExportEngine(private val context: Context) {
    data class Profile(val label: String, val height: Int?, val crf: Int?, val parallelParts: Int = 1)
    data class Result(val success: Boolean, val output: File?, val message: String)
    data class RenderOptions(
        val trimStartMs: Long = 0L, val trimEndMs: Long = 0L,
        val removeStartMs: Long = 0L, val removeEndMs: Long = 0L,
        val aspect: String = "أصلي", val zoom: Float = 1f,
        val offsetX: Float = 0f, val offsetY: Float = 0f,
        val cropLeft: Float = 0f, val cropTop: Float = 0f, val cropWidth: Float = 1f, val cropHeight: Float = 1f,
        val subtitleUri: Uri? = null, val subtitleText: String = "",
        val subtitleSize: Int = 22, val subtitleColor: String = "أبيض",
        val subtitleAlignment: Int = 2, val subtitleMarginV: Int = 36,
        val subtitleOffsetX: Float = 0f, val subtitleOffsetY: Float = 0f, val subtitlePreviewWidthDp: Float = 360f,
        val subtitleBackground: Boolean = false, val subtitleBackgroundOpacity: Float = 0.65f,
        val subtitleOutline: Float = 2f, val subtitleBold: Boolean = false, val subtitleItalic: Boolean = false,
        val fontUri: Uri? = null, val fontFamily: String = "", val applyFontToAll: Boolean = false, val logoUri: Uri? = null,
        val logoScale: Float = 1f, val logoOffsetX: Float = 0f, val logoOffsetY: Float = 0f, val logoOpacity: Float = 1f,
        val audioVolume: Float = 1f,
        val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f,
        val blur: Float = 0f, val sharpen: Float = 0f, val sepia: Boolean = false,
        val logoRemoveBackground: Boolean = false, val logoBackgroundColor: String = "FFFFFF",
        val logoSimilarity: Float = 0.18f, val logoBlend: Float = 0.08f,
        val playbackSpeed: Float = 1f, val fadeInMs: Long = 0L, val fadeOutMs: Long = 0L,
        val musicUri: Uri? = null, val musicVolume: Float = 0.7f,
        val overlayVideoUri: Uri? = null, val overlayScale: Float = 0.35f,
        val overlayOpacity: Float = 0.85f, val overlayOffsetX: Float = 0f, val overlayOffsetY: Float = 0f
    ) {
        fun hasComposition(): Boolean = trimStartMs > 0L || trimEndMs > 0L || removeEndMs > removeStartMs ||
            aspect != "أصلي" || zoom != 1f || offsetX != 0f || offsetY != 0f || cropLeft != 0f || cropTop != 0f || cropWidth != 1f || cropHeight != 1f ||
            subtitleUri != null || subtitleText.isNotBlank() || logoUri != null || audioVolume != 1f ||
            brightness != 0f || contrast != 1f || saturation != 1f || blur > 0f || sharpen > 0f || sepia || logoRemoveBackground ||
            playbackSpeed != 1f || fadeInMs > 0L || fadeOutMs > 0L || musicUri != null || overlayVideoUri != null
    }
    private val running = AtomicBoolean(false)

    private fun detectAv1Encoder(): String {
        val session = FFmpegKit.execute("-hide_banner -encoders")
        val output = session.getOutput().orEmpty()
        if (!ReturnCode.isSuccess(session.getReturnCode())) {
            throw IllegalStateException("تعذر قراءة قائمة مشفرات FFmpeg: " + session.getFailStackTrace().orEmpty())
        }
        if (!output.contains("libsvtav1", ignoreCase = true)) {
            throw IllegalStateException("مشفّر SVT-AV1 (libsvtav1) غير موجود في مكتبة التطبيق. أوقف التصدير بدلاً من استخدام مشفّر مختلف.")
        }
        val probe = FFmpegKit.execute("-hide_banner -h encoder=libsvtav1")
        if (!ReturnCode.isSuccess(probe.getReturnCode()) || !probe.getOutput().orEmpty().contains("preset", true)) {
            throw IllegalStateException("مشفّر SVT-AV1 موجود لكن تعذر تهيئة خياراته.")
        }
        return "libsvtav1"
    }

    private fun av1CodecArgs(encoder: String, crf: Int): String {
        if (encoder != "libsvtav1") throw IllegalArgumentException("المطلوب SVT-AV1 فقط.")
        return "-c:v libsvtav1 -preset 6 -crf $crf -pix_fmt yuv420p"
    }

    fun inspectEncoders(callback: (Boolean, String) -> Unit) {
        Thread {
            val result = runCatching { detectAv1Encoder() }
            callback(result.isSuccess, result.getOrNull()?.let { "مشفّر AV1 متوفر: $it" } ?: (result.exceptionOrNull()?.message ?: "مشفّر AV1 غير متوفر."))
        }.start()
    }

    fun exportAv1(source: Uri, profile: Profile, customHeight: Int, customCrf: Int,
                  options: RenderOptions = RenderOptions(), progress: (Float) -> Unit, complete: (Result) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            complete(Result(false, null, "هناك عملية تصدير قيد التنفيذ.")); return
        }
        Thread {
            val input = File(context.cacheDir, "musa_input_${System.nanoTime()}.mp4")
            val outputDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val output = File(outputDir, "video_M_${System.currentTimeMillis()}.mp4")
            try {
                context.contentResolver.openInputStream(source)?.use { src -> input.outputStream().use { dst -> src.copyTo(dst) } }
                    ?: throw IllegalStateException("تعذر فتح الفيديو.")
                if (!outputDir.exists() && !outputDir.mkdirs()) throw IllegalStateException("تعذر إنشاء مجلد حفظ الفيديو.")
                if (!outputDir.canWrite()) throw IllegalStateException("لا يملك التطبيق صلاحية الكتابة إلى مجلد الفيديو.")
                val videoEncoder = detectAv1Encoder()
                val filterProbe = FFmpegKit.execute("-hide_banner -filters")
                val filterList = filterProbe.getOutput().orEmpty()
                if (!ReturnCode.isSuccess(filterProbe.getReturnCode())) throw IllegalStateException("تعذر فحص فلاتر FFmpeg.")
                fun requireFilter(name: String, requested: Boolean) {
                    if (requested && !filterList.contains(name, true)) throw IllegalStateException("فلتر FFmpeg المطلوب غير متوفر: " + name)
                }
                requireFilter("subtitles", options.subtitleUri != null || options.subtitleText.isNotBlank())
                requireFilter("overlay", options.logoUri != null || options.overlayVideoUri != null)
                                requireFilter("amix", options.musicUri != null)
                requireFilter("gblur", options.blur > 0f)
                requireFilter("unsharp", options.sharpen > 0f)
                val probe = FFprobeKit.execute("-v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 ${quote(input.path)}")
                val duration = probe.getOutput().orEmpty().trim().toDoubleOrNull()
                if (!ReturnCode.isSuccess(probe.getReturnCode()) || duration == null || duration <= 0.0) throw IllegalStateException("تعذرت قراءة مدة الفيديو.")
                val audioProbe = FFprobeKit.execute("-v error -select_streams a -show_entries stream=index -of csv=p=0 ${quote(input.path)}")
                val hasOriginalAudio = ReturnCode.isSuccess(audioProbe.getReturnCode()) && audioProbe.getOutput().orEmpty().isNotBlank()
                val dimensionsProbe = FFprobeKit.execute("-v error -select_streams v:0 -show_entries stream=width,height -of csv=s=x:p=0 ${quote(input.path)}")
                val dimensions = dimensionsProbe.getOutput().orEmpty().trim().split("x")
                val sourceRatio = if (dimensions.size == 2) {
                    val sourceWidth = dimensions[0].toDoubleOrNull() ?: 16.0
                    val sourceHeight = dimensions[1].toDoubleOrNull() ?: 9.0
                    if (sourceHeight > 0) sourceWidth / sourceHeight else 16.0 / 9.0
                } else 16.0 / 9.0
                val height = profile.height ?: customHeight
                val crf = profile.crf ?: customCrf
                if (height !in 144..4320 || crf !in 0..63) throw IllegalArgumentException("الدقة يجب أن تكون 144–4320 وCRF بين 0 و63.")
                val videoCodecArgs = av1CodecArgs(videoEncoder, crf)
                val startMs = options.trimStartMs.coerceAtLeast(0L)
                val endMs = if (options.trimEndMs <= 0L) (duration * 1000).toLong() else options.trimEndMs
                val speedFactor = options.playbackSpeed.coerceIn(0.5f, 2f)
                if (startMs >= endMs || endMs > duration * 1000 + 1000) throw IllegalArgumentException("نطاق القص غير صالح.")
                if (profile.parallelParts > 1 && options.hasComposition()) {
                    throw IllegalArgumentException("الضغط المتوازي لا يدعم التعديلات المركبة حالياً. اختر تصديراً عادياً لتطبيقها.")
                }
                if (profile.parallelParts > 1) {
                    runParallel(input, output, height, crf, duration, profile.parallelParts, videoEncoder, progress, complete)
                } else {
                    val filters = mutableListOf<String>()
                    val ratio = when (options.aspect) {
                        "16:9" -> 16.0 / 9.0
                        "9:16" -> 9.0 / 16.0
                        "1:1" -> 1.0
                        "4:3" -> 4.0 / 3.0
                        "21:9" -> 21.0 / 9.0
                        else -> sourceRatio
                    }
                    val width = ((height * ratio).toInt() / 2 * 2)
                    val outHeight = height / 2 * 2
                    val zoom = options.zoom.coerceIn(1f, 4f)
                    if (zoom > 1.001f || options.offsetX != 0f || options.offsetY != 0f) {
                        filters.add("crop=iw/$zoom:ih/$zoom:(iw-iw/$zoom)/2-" + options.offsetX + ":(ih-ih/$zoom)/2-" + options.offsetY)
                    }
                    val cropW = options.cropWidth.coerceIn(0.1f, 1f)
                    val cropH = options.cropHeight.coerceIn(0.1f, 1f)
                    val cropX = options.cropLeft.coerceIn(0f, 1f - cropW)
                    val cropY = options.cropTop.coerceIn(0f, 1f - cropH)
                    if (cropW < 0.999f || cropH < 0.999f || cropX > 0f || cropY > 0f) {
                        filters.add("crop=w=iw*$cropW:h=ih*$cropH:x=iw*$cropX:y=ih*$cropY")
                    }
                    if (options.aspect == "أصلي") {
                        filters.add("scale=-2:$outHeight:flags=lanczos")
                    } else {
                        filters.add("scale=$width:$outHeight:force_original_aspect_ratio=increase:flags=lanczos")
                        filters.add("crop=$width:$outHeight")
                    }
                    filters.add("setsar=1")
                    if (options.removeEndMs > options.removeStartMs) {
                        val cutStart = ((options.removeStartMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                        val cutEnd = ((options.removeEndMs - startMs).coerceAtMost(endMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                        if (cutEnd > cutStart) {
                            filters.add("select='not(between(t,$cutStart,$cutEnd))'")
                            filters.add("setpts=N/FRAME_RATE/TB")
                        }
                    }
                    if (options.playbackSpeed != 1f) filters.add("setpts=PTS/" + speedFactor)
                    if (options.fadeInMs > 0L) filters.add("fade=t=in:st=0:d=" + seconds((options.fadeInMs / speedFactor).toLong()))
                    if (options.fadeOutMs > 0L) {
                        val clipDuration = ((endMs - startMs) / speedFactor).toLong().coerceAtLeast(1L)
                        val fadeDuration = (options.fadeOutMs / speedFactor).toLong().coerceAtMost(clipDuration)
                        filters.add("fade=t=out:st=" + seconds(clipDuration - fadeDuration) + ":d=" + seconds(fadeDuration))
                    }
                    if (options.brightness != 0f || options.contrast != 1f || options.saturation != 1f) {
                        filters.add("eq=brightness=" + options.brightness.coerceIn(-1f,1f) + ":contrast=" + options.contrast.coerceIn(0.1f,3f) + ":saturation=" + options.saturation.coerceIn(0f,3f))
                    }
                    if (options.sepia) filters.add("colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131")
                    if (options.blur > 0f) filters.add("gblur=sigma=" + options.blur.coerceIn(0f,20f))
                    if (options.sharpen > 0f) filters.add("unsharp=5:5:" + options.sharpen.coerceIn(0f,2f) + ":5:5:0")
                    var fontDir: File? = null
                    if (options.fontUri != null) {
                        fontDir = File(context.cacheDir, "musa_fonts_" + System.nanoTime()).apply { mkdirs() }
                        val fontExt = if (context.contentResolver.getType(options.fontUri)?.contains("otf", true) == true) "otf" else "ttf"
                        val fontFile = File(fontDir, "custom_font." + fontExt)
                        context.contentResolver.openInputStream(options.fontUri)?.use { src -> fontFile.outputStream().use { dst -> src.copyTo(dst) } }
                            ?: throw IllegalStateException("تعذر قراءة ملف الخط.")
                    }
                    var logoFile: File? = null
                    var overlayFile: File? = null
                    var musicFile: File? = null
                    options.musicUri?.let { uri ->
                        musicFile = File(context.cacheDir, "musa_music_" + System.nanoTime() + "." + extensionFor(uri, "mp3"))
                        context.contentResolver.openInputStream(uri)?.use { src -> musicFile!!.outputStream().use { dst -> src.copyTo(dst) } }
                            ?: throw IllegalStateException("تعذر قراءة ملف الموسيقى.")
                    }
                    options.logoUri?.let { uri ->
                        logoFile = File(context.cacheDir, "musa_logo_" + System.nanoTime() + "." + extensionFor(uri, "png"))
                        context.contentResolver.openInputStream(uri)?.use { src -> logoFile!!.outputStream().use { dst -> src.copyTo(dst) } }
                            ?: throw IllegalStateException("تعذر قراءة ملف الشعار.")
                        if (options.logoRemoveBackground) {
                            val keyed = makeKeyedLogoPng(logoFile!!, options.logoBackgroundColor, options.logoSimilarity, options.logoBlend)
                            logoFile!!.delete()
                            logoFile = keyed
                        }
                    }
                    options.overlayVideoUri?.let { uri ->
                        overlayFile = File(context.cacheDir, "musa_overlay_" + System.nanoTime() + "." + extensionFor(uri, "mp4"))
                        context.contentResolver.openInputStream(uri)?.use { src -> overlayFile!!.outputStream().use { dst -> src.copyTo(dst) } }
                            ?: throw IllegalStateException("تعذر قراءة طبقة الفيديو الإضافية.")
                    }
                    var subtitleFile: File? = null
                    if (options.subtitleUri != null || options.subtitleText.isNotBlank()) {
                        val subtitleRaw = if (options.subtitleText.isNotBlank()) options.subtitleText else {
                            context.contentResolver.openInputStream(options.subtitleUri!!)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                ?: throw IllegalStateException("تعذر قراءة ملف الترجمة.")
                        }
                        val shiftedSubtitleRaw = shiftSubtitleTimes(subtitleRaw, startMs, speedFactor)
                        val removeFromSubtitle = if (options.removeEndMs > options.removeStartMs) {
                            ((options.removeStartMs - startMs).coerceAtLeast(0L) / speedFactor).toLong()
                        } else 0L
                        val removeToSubtitle = if (options.removeEndMs > options.removeStartMs) {
                            ((options.removeEndMs - startMs).coerceAtLeast(0L) / speedFactor).toLong()
                        } else 0L
                        val adjustedSubtitleRaw = if (removeToSubtitle > removeFromSubtitle)
                            removeSubtitleRange(shiftedSubtitleRaw, removeFromSubtitle, removeToSubtitle)
                        else shiftedSubtitleRaw
                        val subtitleExtension = when {
                            adjustedSubtitleRaw.trimStart().startsWith("WEBVTT", true) -> "vtt"
                            adjustedSubtitleRaw.contains("[Script Info]", true) || adjustedSubtitleRaw.contains("Dialogue:", true) -> "ass"
                            else -> "srt"
                        }
                        subtitleFile = File(context.cacheDir, "musa_subtitles_" + System.nanoTime() + "." + subtitleExtension)
                        subtitleFile!!.writeText(adjustedSubtitleRaw, Charsets.UTF_8)
                        val color = when (options.subtitleColor) { "أصفر" -> "&H0000FFFF"; "سماوي" -> "&H00FFFF00"; "أخضر" -> "&H0000FF00"; "أحمر" -> "&H000000FF"; "أزرق" -> "&H00FF0000"; else -> "&H00FFFFFF" }
                        val bgAlpha = (255 - (options.subtitleBackgroundOpacity.coerceIn(0f, 1f) * 255f).toInt()).coerceIn(0,255)
                        val backColor = "&H" + "%02X".format(java.util.Locale.US, bgAlpha) + "000000"
                        val borderStyle = if (options.subtitleBackground) 3 else 1
                        val fontOption = fontDir?.let { ":fontsdir='" + filterPath(it.absolutePath) + "'" }.orEmpty()
                        val fontName = options.fontFamily.trim().ifBlank { "Arial" }.replace(",", "").replace("'", "")
                        val alignment = options.subtitleAlignment.coerceIn(1,9)
                        val outputPixelsPerDp = width.toFloat() / options.subtitlePreviewWidthDp.coerceAtLeast(1f)
                        val horizontalShift = (options.subtitleOffsetX * outputPixelsPerDp).toInt()
                        val verticalShift = (options.subtitleOffsetY * outputPixelsPerDp).toInt()
                        val marginLeft = when (alignment % 3) { 1 -> (24 + horizontalShift).coerceAtLeast(0); 2 -> (24 + horizontalShift).coerceAtLeast(0); else -> 24 }
                        val marginRight = when (alignment % 3) { 0 -> (24 - horizontalShift).coerceAtLeast(0); 2 -> (24 - horizontalShift).coerceAtLeast(0); else -> 24 }
                        val marginVertical = when (alignment) {
                            in 7..9 -> (options.subtitleMarginV + verticalShift).coerceAtLeast(0)
                            in 4..6 -> (options.subtitleMarginV + verticalShift).coerceAtLeast(0)
                            else -> (options.subtitleMarginV - verticalShift).coerceAtLeast(0)
                        }
                        val style = "FontName=" + fontName +
                            ",FontSize=" + options.subtitleSize.coerceIn(12,96) +
                            ",PrimaryColour=" + color +
                            ",Outline=" + options.subtitleOutline.coerceIn(0f,8f) +
                            ",Shadow=0,BorderStyle=" + borderStyle +
                            ",BackColour=" + (if (options.subtitleBackground) backColor else "&HFF000000") +
                            ",Bold=" + (if (options.subtitleBold) 1 else 0) +
                            ",Italic=" + (if (options.subtitleItalic) 1 else 0) +
                            ",Alignment=" + alignment +
                            ",MarginL=" + marginLeft + ",MarginR=" + marginRight +
                            ",MarginV=" + marginVertical
                        filters.add("subtitles='" + filterPath(subtitleFile!!.absolutePath) + "'" + fontOption + ":force_style='" + style + "'")
                    }
                    val args = StringBuilder("-y -threads 1 -filter_threads 1 -filter_complex_threads 1 ")
                    if (startMs > 0) args.append("-ss ").append(seconds(startMs)).append(' ')
                    args.append("-i ").append(quote(input.path)).append(' ')
                    var nextInputIndex = 1
                    val logoInputIndex = if (logoFile != null) {
                        args.append("-i ").append(quote(logoFile!!.path)).append(' ')
                        nextInputIndex++
                        nextInputIndex - 1
                    } else null
                    val overlayInputIndex = if (overlayFile != null) {
                        args.append("-stream_loop -1 -i ").append(quote(overlayFile!!.path)).append(' ')
                        nextInputIndex++
                        nextInputIndex - 1
                    } else null
                    var silenceInputIndex: Int? = null
                    if (musicFile != null && !hasOriginalAudio) {
                        silenceInputIndex = nextInputIndex++
                        args.append("-f lavfi -t ").append(seconds(endMs - startMs)).append(" -i anullsrc=channel_layout=stereo:sample_rate=48000 ")
                    }
                    val musicInputIndex = if (musicFile != null) {
                        val idx = nextInputIndex++
                        args.append("-stream_loop -1 -i ").append(quote(musicFile!!.path)).append(' ')
                        idx
                    } else null
                    val removedDurationMs = if (options.removeEndMs > options.removeStartMs) {
                        (minOf(endMs, options.removeEndMs) - maxOf(startMs, options.removeStartMs)).coerceAtLeast(0L)
                    } else 0L
                    val outputDuration = (((endMs - startMs - removedDurationMs).coerceAtLeast(1L)).toDouble() / speedFactor).toLong()
                    if (logoFile != null || overlayFile != null || musicFile != null) {
                        val graph = StringBuilder()
                        graph.append("[0:v]").append(filters.joinToString(",")).append("[base]")
                        var currentVideoLabel = "base"
                        if (logoFile != null) {
                            val logoScale = options.logoScale.coerceIn(0.1f, 5f)
                            val keyFilter = "format=rgba,colorchannelmixer=aa=" + options.logoOpacity.coerceIn(0f,1f) + ","
                            graph.append(";[").append(logoInputIndex).append(":v]").append(keyFilter)
                                .append("scale=w=").append(width * 0.14 * logoScale).append(":h=-1[logo]")
                            val logoPixelsPerDp = width.toFloat() / options.subtitlePreviewWidthDp.coerceAtLeast(1f)
                            val logoX = (options.logoOffsetX * logoPixelsPerDp).toInt()
                            val logoY = (options.logoOffsetY * logoPixelsPerDp).toInt()
                            graph.append(";[").append(currentVideoLabel).append("][logo]overlay=x='W-w-24+")
                                .append(logoX).append("':y='H-h-24+")
                                .append(logoY).append("':format=auto[vlogo]")
                            currentVideoLabel = "vlogo"
                        }
                        if (overlayFile != null) {
                            graph.append(";[").append(overlayInputIndex).append(":v]scale=w=")
                                .append(width * options.overlayScale.coerceIn(0.1f, 0.9f))
                                .append(":h=-1,format=rgba,colorchannelmixer=aa=")
                                .append(options.overlayOpacity.coerceIn(0f,1f)).append("[overlay]")
                            graph.append(";[").append(currentVideoLabel).append("][overlay]overlay=x='W-w-24+")
                                .append(options.overlayOffsetX.toInt()).append("':y='H-h-24+")
                                .append(options.overlayOffsetY.toInt()).append("':format=auto:eof_action=repeat[vout]")
                        } else {
                            graph.append(";[").append(currentVideoLabel).append("]null[vout]")
                        }
                        if (musicFile != null) {
                            val originalAudioLabel = if (hasOriginalAudio) "0:a" else (silenceInputIndex.toString() + ":a")
                            graph.append(";[").append(originalAudioLabel).append("]")
                            if (removedDurationMs > 0L) {
                                val cutStart = ((options.removeStartMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                                val cutEnd = ((options.removeEndMs - startMs).coerceAtMost(endMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                                if (cutEnd > cutStart) graph.append("aselect='not(between(t,$cutStart,$cutEnd))',asetpts=N/SR/TB,")
                            }
                            graph.append("volume=").append(options.audioVolume.coerceIn(0f,2f)).append("[a0]")
                            graph.append(";[").append(musicInputIndex).append(":a]")
                            if (removedDurationMs > 0L) {
                                val cutStart = ((options.removeStartMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                                val cutEnd = ((options.removeEndMs - startMs).coerceAtMost(endMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                                if (cutEnd > cutStart) graph.append("aselect='not(between(t,$cutStart,$cutEnd))',asetpts=N/SR/TB,")
                            }
                            graph.append("volume=").append(options.musicVolume.coerceIn(0f,2f)).append("[a1]")
                            graph.append(";[a0][a1]amix=inputs=2:duration=longest:dropout_transition=2")
                            if (options.playbackSpeed != 1f) graph.append(",atempo=").append(speedFactor)
                            if (options.fadeInMs > 0L) graph.append(",afade=t=in:st=0:d=").append(seconds((options.fadeInMs / speedFactor).toLong()))
                            if (options.fadeOutMs > 0L) {
                                val clipDuration = ((endMs - startMs) / speedFactor).toLong()
                                val fadeDuration = (options.fadeOutMs / speedFactor).toLong().coerceAtMost(clipDuration)
                                graph.append(",afade=t=out:st=").append(seconds(clipDuration - fadeDuration)).append(":d=").append(seconds(fadeDuration))
                            }
                            graph.append("[aout]")
                        }
                        args.append("-filter_complex ").append(quote(graph.toString())).append(" -map [vout] ")
                        if (musicFile != null) args.append("-map [aout] ")
                        else args.append("-map 0:a? ")
                    } else if (filters.isNotEmpty()) {
                        args.append("-vf ").append(quote(filters.joinToString(","))).append(' ')
                    }
                    if (musicFile == null && (options.audioVolume != 1f || options.playbackSpeed != 1f || options.fadeInMs > 0L || options.fadeOutMs > 0L || removedDurationMs > 0L)) {
                        val audioFilters = mutableListOf<String>()
                        if (removedDurationMs > 0L) {
                            val cutStart = ((options.removeStartMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                            val cutEnd = ((options.removeEndMs - startMs).coerceAtMost(endMs - startMs).coerceAtLeast(0L) / speedFactor).toDouble() / 1000.0
                            if (cutEnd > cutStart) {
                                audioFilters.add("aselect='not(between(t,$cutStart,$cutEnd))'")
                                audioFilters.add("asetpts=N/SR/TB")
                            }
                        }
                        if (options.playbackSpeed != 1f) audioFilters.add("atempo=" + speedFactor)
                        if (options.audioVolume != 1f) audioFilters.add("volume=" + options.audioVolume.coerceIn(0f,2f))
                        if (options.fadeInMs > 0L) audioFilters.add("afade=t=in:st=0:d=" + seconds((options.fadeInMs / speedFactor).toLong()))
                        if (options.fadeOutMs > 0L) {
                            val clipDuration = ((endMs - startMs) / speedFactor).toLong()
                            val fadeDuration = (options.fadeOutMs / speedFactor).toLong().coerceAtMost(clipDuration)
                            audioFilters.add("afade=t=out:st=" + seconds(clipDuration - fadeDuration) + ":d=" + seconds(fadeDuration))
                        }
                        args.append("-af ").append(quote(audioFilters.joinToString(","))).append(' ')
                    }
                    args.append("-t ").append(seconds(outputDuration)).append(' ')
                    args.append(videoCodecArgs).append(" -c:a aac -b:a 48k ")
                    args.append("-movflags +faststart ").append(quote(output.path))
                    val cmd = args.toString()
                    FFmpegKit.executeAsync(cmd, { session ->
                        Thread {
                            try {
                                val commandSucceeded = ReturnCode.isSuccess(session.getReturnCode()) && output.exists() && output.length() > 0L
                                val encodedCodec = if (commandSucceeded) {
                                    FFprobeKit.execute("-v error -select_streams v:0 -show_entries stream=codec_name -of default=noprint_wrappers=1:nokey=1 ${quote(output.path)}")
                                        .getOutput().orEmpty().trim().lowercase()
                                } else ""
                                val ok = commandSucceeded && encodedCodec == "av1"
                                val published = if (ok) publishToMovies(output) else false
                                val message = when {
                                    !commandSucceeded -> "فشل ترميز SVT-AV1: " + (session.getFailStackTrace() ?: session.getOutput().orEmpty().takeLast(1600))
                                    !ok -> "رفضت اعتماد الملف لأن فحصه لم يؤكد أن ترميز الفيديو AV1. نتيجة الفحص: " + encodedCodec
                                    published -> "اكتمل ضغط SVT-AV1 وتم فحص ترميز الملف وحُفظ في Movies/MusaVideoStudio."
                                    else -> "اكتمل ضغط SVT-AV1 وتم فحصه داخل مساحة التطبيق، لكن تعذر نسخه إلى مجلد Movies."
                                }
                                if (!ok) output.delete()
                                complete(Result(ok, if (ok) output else null, message))
                            } catch (error: Exception) {
                                output.delete()
                                complete(Result(false, null, "تعذر فحص الملف بعد التصدير: " + (error.message ?: "خطأ غير معروف")))
                            } finally {
                                input.delete(); logoFile?.delete(); overlayFile?.delete(); musicFile?.delete(); subtitleFile?.delete(); fontDir?.deleteRecursively()
                                running.set(false)
                            }
                        }.start()
                    }, { }, { stats: Statistics ->
                        progress((stats.time.toFloat() / (outputDuration.coerceAtLeast(1L).toFloat())).coerceIn(0f, 0.99f))
                    })
                }
            } catch (e: Exception) {
                input.delete(); output.delete(); running.set(false)
                complete(Result(false, null, e.message ?: "حدث خطأ أثناء التصدير."))
            }
        }.start()
    }

    fun exportSplitSegments(
        source: Uri, splitPoints: List<Long>, height: Int, crf: Int,
        progress: (Float) -> Unit, complete: (Result) -> Unit
    ) {
        if (!running.compareAndSet(false, true)) {
            complete(Result(false, null, "هناك عملية تصدير قيد التنفيذ.")); return
        }
        Thread {
            val input = File(context.cacheDir, "musa_split_source_" + System.nanoTime() + ".mp4")
            val outputDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val created = mutableListOf<File>()
            try {
                context.contentResolver.openInputStream(source)?.use { src -> input.outputStream().use { dst -> src.copyTo(dst) } }
                    ?: throw IllegalStateException("تعذر فتح الفيديو.")
                if (!outputDir.exists() && !outputDir.mkdirs()) throw IllegalStateException("تعذر إنشاء مجلد حفظ المقاطع.")
                val videoEncoder = detectAv1Encoder()
                val probe = FFprobeKit.execute("-v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 " + quote(input.path))
                val duration = probe.getOutput().orEmpty().trim().toDoubleOrNull()
                    ?: throw IllegalStateException("تعذرت قراءة مدة الفيديو.")
                if (height !in 144..4320 || crf !in 0..63) throw IllegalArgumentException("إعدادات الدقة أو CRF غير صالحة.")
                val totalMs = (duration * 1000).toLong()
                val cuts = (listOf(0L) + splitPoints.filter { it > 0L && it < totalMs }.distinct().sorted() + totalMs).distinct().sorted()
                if (cuts.size < 2) throw IllegalArgumentException("أضف نقطة تقسيم واحدة على الأقل.")
                val segments = cuts.zipWithNext().filter { it.second - it.first >= 500L }
                if (segments.isEmpty()) throw IllegalArgumentException("المقاطع الناتجة أقصر من نصف ثانية.")
                fun encode(index: Int) {
                    if (index >= segments.size) {
                        input.delete(); running.set(false)
                        complete(Result(true, created.lastOrNull(), "اكتمل تصدير " + created.size + " مقطع منفصل إلى مجلد Movies/MusaVideoStudio."))
                        return
                    }
                    val start = segments[index].first
                    val length = segments[index].second - start
                    val output = File(outputDir, "video_M_segment_" + (index + 1) + "_" + System.currentTimeMillis() + ".mp4")
                    val command = "-y -ss " + seconds(start) + " -i " + quote(input.path) +
                        " -t " + seconds(length) + " -vf scale=-2:" + height +
                        ":flags=lanczos " + av1CodecArgs(videoEncoder, crf) +
                        " -c:a aac -b:a 48k -movflags +faststart " + quote(output.path)
                    FFmpegKit.executeAsync(command, { session ->
                        val commandOk = ReturnCode.isSuccess(session.getReturnCode()) && output.exists() && output.length() > 0L
                        val codec = if (commandOk) FFprobeKit.execute("-v error -select_streams v:0 -show_entries stream=codec_name -of default=noprint_wrappers=1:nokey=1 ${quote(output.path)}").getOutput().orEmpty().trim() else ""
                        val ok = commandOk && codec.equals("av1", ignoreCase = true)
                        if (!ok) {
                            output.delete()
                            input.delete(); created.forEach { it.delete() }; running.set(false)
                            val reason = if (!commandOk) (session.getFailStackTrace() ?: session.getOutput().orEmpty().takeLast(900)) else "فحص الملف أعاد الترميز: " + codec
                            complete(Result(false, created.lastOrNull(), "فشل التحقق من AV1 للمقطع " + (index + 1) + ": " + reason))
                        } else {
                            created.add(output)
                            publishToMovies(output)
                            progress((index + 1).toFloat() / segments.size)
                            encode(index + 1)
                        }
                    }, { }, { })
                }
                encode(0)
            } catch (e: Exception) {
                input.delete(); created.forEach { it.delete() }; running.set(false)
                complete(Result(false, null, e.message ?: "تعذر تقسيم الفيديو."))
            }
        }.start()
    }

    private fun runParallel(
        input: File, output: File, height: Int, crf: Int, duration: Double, parts: Int, videoEncoder: String,
        progress: (Float) -> Unit, complete: (Result) -> Unit
    ) {
        require(parts in 2..3) { "عدد الأجزاء المدعوم 2 أو 3." }
        val partFiles = (0 until parts).map { File(output.parentFile, output.nameWithoutExtension + "_part" + (it + 1) + ".mp4") }
        val partProgress = FloatArray(parts)
        val finished = AtomicInteger(0)
        val failed = AtomicBoolean(false)
        val lock = Any()
        var failureMessage = ""

        fun cleanup() {
            partFiles.forEach { it.delete() }
            File(output.parentFile, output.nameWithoutExtension + "_concat.txt").delete()
            input.delete()
            output.delete()
        }

        fun verifyAndFinish(index: Int, session: com.arthenica.ffmpegkit.FFmpegSession) {
            Thread {
                val commandOk = ReturnCode.isSuccess(session.getReturnCode()) && partFiles[index].exists() && partFiles[index].length() > 0L
                val codec = if (commandOk) {
                    FFprobeKit.execute("-v error -select_streams v:0 -show_entries stream=codec_name -of default=noprint_wrappers=1:nokey=1 ${quote(partFiles[index].path)}")
                        .getOutput().orEmpty().trim()
                } else ""
                val valid = commandOk && codec.equals("av1", ignoreCase = true)
                var shouldMerge = false
                var shouldFail = false
                synchronized(lock) {
                    if (!valid && !failed.get()) {
                        failed.set(true)
                        failureMessage = if (!commandOk) {
                            session.getFailStackTrace() ?: session.getOutput().orEmpty().takeLast(1600)
                        } else "المقطع ${index + 1} لم ينتج AV1 (codec=$codec)."
                    }
                    if (valid) partProgress[index] = 1f
                    val count = finished.incrementAndGet()
                    progress(partProgress.average().toFloat() * 0.90f)
                    if (count == parts) {
                        shouldFail = failed.get()
                        shouldMerge = !shouldFail
                    }
                }
                if (shouldFail) {
                    cleanup()
                    running.set(false)
                    complete(Result(false, null, "فشل الضغط المتوازي: $failureMessage"))
                } else if (shouldMerge) {
                    val list = File(output.parentFile, output.nameWithoutExtension + "_concat.txt")
                    list.writeText(partFiles.joinToString("\n") { "file '" + it.absolutePath.replace("'", "'\\''") + "'" })
                    FFmpegKit.executeAsync(
                        "-y -f concat -safe 0 -i ${quote(list.path)} -map 0:v:0 -map 0:a? -c copy -movflags +faststart ${quote(output.path)}",
                        { merged ->
                            Thread {
                                try {
                                    val mergedOk = ReturnCode.isSuccess(merged.getReturnCode()) && output.exists() && output.length() > 0L
                                    val probe = if (mergedOk) FFprobeKit.execute(
                                        "-v error -select_streams v:0 -show_entries stream=codec_name -of default=noprint_wrappers=1:nokey=1 ${quote(output.path)}"
                                    ) else null
                                    val codec = probe?.getOutput().orEmpty().trim()
                                    val ok = mergedOk && ReturnCode.isSuccess(probe?.getReturnCode()) && codec.equals("av1", true)
                                    val published = if (ok) publishToMovies(output) else false
                                    partFiles.forEach { it.delete() }
                                    list.delete()
                                    input.delete()
                                    if (!ok) output.delete()
                                    running.set(false)
                                    progress(if (ok) 1f else 0.90f)
                                    val message = when {
                                        !mergedOk -> "فشل دمج المقاطع: ${merged.getFailStackTrace() ?: merged.getOutput().orEmpty().takeLast(1200)}"
                                        !ok -> "فشل فحص ملف AV1 بعد الدمج: $codec"
                                        published -> "اكتمل الضغط المتوازي SVT-AV1، وتم دمج الأجزاء وفحص الفيديو النهائي وحفظه في Movies/MusaVideoStudio."
                                        else -> "اكتمل الضغط المتوازي SVT-AV1 وتم فحص الفيديو النهائي، لكن تعذر نسخه إلى Movies."
                                    }
                                    complete(Result(ok, if (ok) output else null, message))
                                } catch (error: Exception) {
                                    cleanup()
                                    running.set(false)
                                    complete(Result(false, null, "تعذر فحص أو حفظ الملف المدمج: " + (error.message ?: "خطأ غير معروف")))
                                }
                            }.start()
                        }, { }, { })
                }
            }.start()
        }

        val segmentDuration = duration / parts
        for (index in 0 until parts) {
            val startSeconds = segmentDuration * index
            val lengthSeconds = if (index == parts - 1) duration - startSeconds else segmentDuration
            val command = "-y -ss " + "%.3f".format(java.util.Locale.US, startSeconds) +
                " -i ${quote(input.path)} -t " + "%.3f".format(java.util.Locale.US, lengthSeconds) +
                " -map 0:v:0 -map 0:a? -vf ${quote("scale=-2:$height:flags=lanczos")} " +
                av1CodecArgs(videoEncoder, crf) + " -c:a aac -b:a 48k -avoid_negative_ts make_zero " +
                "-movflags +faststart ${quote(partFiles[index].path)}"
            FFmpegKit.executeAsync(command, { session ->
                verifyAndFinish(index, session)
            }, { }, { stats: Statistics ->
                val value = (stats.time.toFloat() / (segmentDuration * 1000.0).toFloat().coerceAtLeast(1f)).coerceIn(0f, 0.99f)
                synchronized(lock) {
                    partProgress[index] = value
                    progress(partProgress.average().toFloat() * 0.90f)
                }
            })
        }
    }

    private fun makeKeyedLogoPng(source: File, hex: String, similarity: Float, blend: Float): File {
        val decoded = BitmapFactory.decodeFile(source.absolutePath)
            ?: throw IllegalStateException("تعذر فك صورة الشعار لإزالة الخلفية.")
        val maxSide = 2048f
        val scale = minOf(1f, maxSide / maxOf(decoded.width, decoded.height).toFloat())
        val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(
            decoded, (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1), true
        ) else decoded
        if (bitmap !== decoded) decoded.recycle()
        val target = runCatching { Color.parseColor("#" + hex.filter { it.isLetterOrDigit() }.take(6)) }.getOrDefault(Color.WHITE)
        val tr = Color.red(target).toFloat()
        val tg = Color.green(target).toFloat()
        val tb = Color.blue(target).toFloat()
        val threshold = similarity.coerceIn(0f, 1f) * 441f
        val feather = (blend.coerceIn(0f, 1f) * 120f).coerceAtLeast(1f)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices) {
            val p = pixels[i]
            val dr = Color.red(p) - tr
            val dg = Color.green(p) - tg
            val db = Color.blue(p) - tb
            val distance = kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat())
            val t = ((distance - (threshold - feather)) / (2f * feather)).coerceIn(0f, 1f)
            val smooth = t * t * (3f - 2f * t)
            val matte = (1f - smooth).coerceIn(0f, 1f)
            val alpha = (Color.alpha(p) * matte).toInt().coerceIn(0, 255)
            val r = Color.red(p).toFloat()
            val g = Color.green(p).toFloat()
            val b = Color.blue(p).toFloat()
            val rr: Int
            val gg: Int
            val bb: Int
            if (matte > 0.12f) {
                rr = ((r - tr * (1f - matte)) / matte).toInt().coerceIn(0, 255)
                gg = ((g - tg * (1f - matte)) / matte).toInt().coerceIn(0, 255)
                bb = ((b - tb * (1f - matte)) / matte).toInt().coerceIn(0, 255)
            } else {
                rr = r.toInt(); gg = g.toInt(); bb = b.toInt()
            }
            pixels[i] = Color.argb(alpha, rr, gg, bb)
        }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val output = File(context.cacheDir, "musa_logo_keyed_" + System.nanoTime() + ".png")
        output.outputStream().use { stream ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IllegalStateException("تعذر حفظ الشعار بعد إزالة الخلفية.")
        }
        if (bitmap !== decoded) bitmap.recycle()
        else bitmap.recycle()
        return output
    }

    private fun publishToMovies(source: File): Boolean = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MusaVideoStudio")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        val copied = context.contentResolver.openOutputStream(uri)?.use { out ->
            source.inputStream().use { it.copyTo(out) }
            true
        } ?: false
        if (!copied) {
            context.contentResolver.delete(uri, null, null)
            return@runCatching false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(uri, ready, null, null)
        }
        true
    }.getOrDefault(false)

    fun cancel() { FFmpegKit.cancel(); running.set(false) }
    private fun parseSubtitleTime(value: String): Long? {
        val parts = value.trim().replace(',', '.').split(':')
        return runCatching {
            val seconds = parts.last().toDouble()
            when (parts.size) {
                2 -> (parts[0].toLong() * 60_000L) + (seconds * 1000.0).toLong()
                3 -> (parts[0].toLong() * 3_600_000L) + (parts[1].toLong() * 60_000L) + (seconds * 1000.0).toLong()
                else -> null
            }
        }.getOrNull()
    }

    private fun formatSubtitleTime(ms: Long, ass: Boolean, separator: Char): String {
        val value = ms.coerceAtLeast(0L)
        val hours = value / 3_600_000L
        val minutes = (value % 3_600_000L) / 60_000L
        val secondsValue = (value % 60_000L) / 1000.0
        return if (ass) String.format(java.util.Locale.US, "%d:%02d:%05.2f", hours, minutes, secondsValue)
        else {
            val seconds = (value % 60_000L) / 1000L
            val millis = value % 1000L
            String.format(java.util.Locale.US, "%02d:%02d:%02d%c%03d", hours, minutes, seconds, separator, millis)
        }
    }

    private fun removeSubtitleRange(raw: String, startMs: Long, endMs: Long): String {
        if (endMs <= startMs) return raw
        val length = endMs - startMs
        val isAss = raw.contains("[Script Info]", true) || raw.contains("Dialogue:", true)
        if (isAss) {
            return raw.lineSequence().flatMap { line ->
                if (!line.startsWith("Dialogue:", true)) return@flatMap sequenceOf(line)
                val fields = line.substringAfter(':').trim().split(',', limit = 10).toMutableList()
                if (fields.size < 10) return@flatMap sequenceOf(line)
                val cueStart = parseSubtitleTime(fields[1]) ?: return@flatMap sequenceOf(line)
                val cueEnd = parseSubtitleTime(fields[2]) ?: return@flatMap sequenceOf(line)
                if (cueEnd <= startMs) return@flatMap sequenceOf(line)
                if (cueStart >= endMs) {
                    fields[1] = formatSubtitleTime(cueStart - length, true, '.')
                    fields[2] = formatSubtitleTime(cueEnd - length, true, '.')
                    return@flatMap sequenceOf("Dialogue: " + fields.joinToString(","))
                }
                val output = mutableListOf<String>()
                if (cueStart < startMs) {
                    val first = fields.toMutableList()
                    first[2] = formatSubtitleTime(startMs, true, '.')
                    output.add("Dialogue: " + first.joinToString(","))
                }
                if (cueEnd > endMs) {
                    val second = fields.toMutableList()
                    second[1] = formatSubtitleTime(startMs, true, '.')
                    second[2] = formatSubtitleTime(cueEnd - length, true, '.')
                    output.add("Dialogue: " + second.joinToString(","))
                }
                output.asSequence()
            }.joinToString("\n")
        }
        val blocks = raw.replace("\r", "").trim().split(Regex("\\n\\s*\\n"))
        val timeRegex = Regex("""\d{1,2}:\d{2}:\d{2}[,.]\d{3}|\d{1,2}:\d{2}[,.]\d{3}""")
        val result = mutableListOf<String>()
        for (block in blocks) {
            val lines = block.lines().toMutableList()
            val index = lines.indexOfFirst { it.contains("-->") }
            if (index < 0) { result.add(block); continue }
            val matches = timeRegex.findAll(lines[index]).take(2).toList()
            if (matches.size != 2) { result.add(block); continue }
            val cueStart = parseSubtitleTime(matches[0].value) ?: continue
            val cueEnd = parseSubtitleTime(matches[1].value) ?: continue
            fun rebuild(start: Long, end: Long): String {
                val line = lines[index]
                val first = formatSubtitleTime(start, false, if (matches[0].value.contains(',')) ',' else '.')
                val second = formatSubtitleTime(end, false, if (matches[1].value.contains(',')) ',' else '.')
                val builder = StringBuilder()
                var cursor = 0
                matches.forEachIndexed { i, match ->
                    builder.append(line.substring(cursor, match.range.first))
                    builder.append(if (i == 0) first else second)
                    cursor = match.range.last + 1
                }
                builder.append(line.substring(cursor))
                lines[index] = builder.toString()
                return lines.joinToString("\n")
            }
            if (cueEnd <= startMs) result.add(block)
            else if (cueStart >= endMs) result.add(rebuild(cueStart - length, cueEnd - length))
            else {
                if (cueStart < startMs) result.add(rebuild(cueStart, startMs))
                if (cueEnd > endMs) {
                    val tailLines = block.lines().toMutableList()
                    val tailStart = formatSubtitleTime(startMs, false, if (matches[0].value.contains(',')) ',' else '.')
                    val tailEnd = formatSubtitleTime(cueEnd - length, false, if (matches[1].value.contains(',')) ',' else '.')
                    val timeLine = tailLines[index]
                    val b = StringBuilder()
                    var cursor = 0
                    matches.forEachIndexed { i, match ->
                        b.append(timeLine.substring(cursor, match.range.first))
                        b.append(if (i == 0) tailStart else tailEnd)
                        cursor = match.range.last + 1
                    }
                    b.append(timeLine.substring(cursor))
                    tailLines[index] = b.toString()
                    result.add(tailLines.joinToString("\n"))
                }
            }
        }
        return result.mapIndexed { index, block ->
            val lines = block.lines().toMutableList()
            if (lines.isNotEmpty() && lines[0].trim().toIntOrNull() != null) lines[0] = (index + 1).toString()
            lines.joinToString("\n")
        }.joinToString("\n\n")
    }

    private fun shiftSubtitleTimes(raw: String, offsetMs: Long, speed: Float): String {
        if (offsetMs <= 0L && speed == 1f) return raw
        val isAss = raw.contains("[Script Info]", true) || raw.contains("Dialogue:", true)
        if (isAss) {
            return raw.lineSequence().mapNotNull { line ->
                if (!line.startsWith("Dialogue:", true)) return@mapNotNull line
                val fields = line.substringAfter(':').trim().split(',', limit = 10).toMutableList()
                if (fields.size < 10) return@mapNotNull line
                val start = parseSubtitleTime(fields[1]) ?: return@mapNotNull line
                val end = parseSubtitleTime(fields[2]) ?: return@mapNotNull line
                if (end <= offsetMs) return@mapNotNull null
                fields[1] = formatSubtitleTime(((start - offsetMs).coerceAtLeast(0L) / speed).toLong(), true, '.')
                fields[2] = formatSubtitleTime(((end - offsetMs).coerceAtLeast(0L) / speed).toLong(), true, '.')
                "Dialogue: " + fields.joinToString(",")
            }.joinToString("\n")
        }
        val blocks = raw.replace("\r", "").trim().split(Regex("\n\\s*\n"))
        val timeRegex = Regex("""\d{1,2}:\d{2}:\d{2}[,.]\d{3}|\d{1,2}:\d{2}[,.]\d{3}""")
        return blocks.mapNotNull { block ->
            val lines = block.lines().toMutableList()
            val index = lines.indexOfFirst { it.contains("-->") }
            if (index < 0) return@mapNotNull block
            val line = lines[index]
            val matches = timeRegex.findAll(line).take(2).toList()
            if (matches.size != 2) return@mapNotNull block
            val start = parseSubtitleTime(matches[0].value) ?: return@mapNotNull block
            val end = parseSubtitleTime(matches[1].value) ?: return@mapNotNull block
            if (end <= offsetMs) return@mapNotNull null
            val separator = if (matches[0].value.contains(',')) ',' else '.'
            val newStart = formatSubtitleTime(((start - offsetMs).coerceAtLeast(0L) / speed).toLong(), false, separator)
            val newEnd = formatSubtitleTime(((end - offsetMs).coerceAtLeast(0L) / speed).toLong(), false, separator)
            val rebuilt = StringBuilder()
            var cursor = 0
            matches.forEachIndexed { matchIndex, match ->
                rebuilt.append(line.substring(cursor, match.range.first))
                rebuilt.append(if (matchIndex == 0) newStart else newEnd)
                cursor = match.range.last + 1
            }
            rebuilt.append(line.substring(cursor))
            lines[index] = rebuilt.toString()
            lines.joinToString("\n")
        }.joinToString("\n\n")
    }

    private fun extensionFor(uri: Uri, fallback: String): String {
        return when (context.contentResolver.getType(uri)?.lowercase()) {
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/flac" -> "flac"
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-matroska" -> "mkv"
            else -> fallback
        }
    }

    private fun seconds(ms: Long) = "%.3f".format(java.util.Locale.US, ms / 1000.0)
    private fun filterPath(path: String) = path.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
    private fun quote(path: String) = "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
