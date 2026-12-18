package com.musa.videostudio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Build
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.Locale

enum class ExportMode(val label: String, val height: Int?, val crf: Int?) {
    DONGHUA_1080("تصدير مضغوط 1080p للدونغهوا", 1080, 36),
    DONGHUA_720("تصدير مضغوط 720p للدونغهوا", 720, 38),
    ANIME_1080("تصدير مضغوط 1080p للإنمي", 1080, 38),
    ANIME_720("تصدير مضغوط 720p للإنمي", 720, 40),
    CUSTOM("تصدير مضغوط مخصص", null, null),
    PARALLEL_2("ضغط متوازي ثنائي", null, null),
    PARALLEL_3("ضغط متوازي ثلاثي", null, null)
}

object FfmpegEngine {
    private val main = Handler(Looper.getMainLooper())
    private val active = ConcurrentHashMap.newKeySet<Process>()
    @Volatile private var cancelRequested = false
    @Volatile private var cachedBinary: File? = null

    private fun binary(context: Context): File {
        cachedBinary?.takeIf { it.isFile && it.canExecute() }?.let { return it }
        require(Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) {
            "هذه النسخة مدمجة لمعمارية arm64-v8a فقط."
        }
        val target = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        check(target.isFile && target.length() > 0L && target.canExecute()) {
            "ملف FFmpeg التنفيذي غير موجود في مكتبات التطبيق المستخرجة."
        }
        cachedBinary = target
        return target
    }

    fun checkSvtAv1(context: Context, done: (Boolean, String) -> Unit) {
        Thread {
            val result = runCatching {
                val exe = binary(context.applicationContext)
                val process = ProcessBuilder(exe.absolutePath, "-hide_banner", "-encoders")
                    .redirectErrorStream(true).start()
                active.add(process)
                val output = process.inputStream.bufferedReader().use { it.readText() }
                val code = process.waitFor()
                active.remove(process)
                check(code == 0) { "تعذر تشغيل FFmpeg (رمز $code): ${output.takeLast(500)}" }
                check(Regex("libsvtav1", RegexOption.IGNORE_CASE).containsMatchIn(output)) {
                    "نسخة FFmpeg المدمجة لا تحتوي مرمّز libsvtav1."
                }
                "FFmpeg مدمج ويعمل، ومرمّز SVT-AV1 متاح."
            }
            main.post { result.onSuccess { done(true, it) }.onFailure { done(false, it.message ?: "تعذر فحص المحرك") } }
        }.start()
    }

    fun export(
        context: Context,
        input: File,
        output: File,
        mode: ExportMode,
        customHeight: Int,
        customCrf: Int,
        progress: (Float) -> Unit,
        complete: (Boolean, String) -> Unit,
        settings: RenderSettings = RenderSettings()
    ) {
        cancelRequested = false
        Thread {
            val result = runCatching {
                require(input.isFile && input.length() > 0L) { "ملف الفيديو غير موجود أو فارغ." }
                validateSettings(settings)
                val exe = binary(context.applicationContext)
                val height = mode.height ?: customHeight
                val crf = mode.crf ?: customCrf
                require(height in 144..4320 && crf in 0..63) { "إعدادات الدقة أو CRF غير صالحة." }
                output.parentFile?.mkdirs()
                val parallel = mode == ExportMode.PARALLEL_2 || mode == ExportMode.PARALLEL_3
                if (parallel && !settings.hasAdvancedEdits()) {
                    exportParallel(exe, input, output, height, crf,
                        if (mode == ExportMode.PARALLEL_2) 2 else 3, progress)
                } else {
                    // Advanced timeline filters use one continuous render to preserve exact subtitle,
                    // trim, overlay and audio timestamps. Plain parallel presets retain parallel encoding.
                    val durationMs = probeDuration(exe, input)
                    val sourceDurations = mutableMapOf(input.absolutePath to durationMs)
                    val timeline = settings.timelineSegments.map { segment ->
                        val sourceFile = File(segment.sourcePath?.takeIf { it.isNotBlank() } ?: input.absolutePath)
                        require(sourceFile.isFile && sourceFile.length() > 0L) { "ملف أحد مقاطع المخطط الزمني غير موجود." }
                        val sourceDuration = sourceDurations.getOrPut(sourceFile.absolutePath) { probeDuration(exe, sourceFile) }
                        require(segment.startMs >= 0L && segment.endMs > segment.startMs && segment.endMs <= sourceDuration) {
                            "نطاق أحد المقاطع يتجاوز مدة ملفه المصدر."
                        }
                        segment.copy(sourcePath = sourceFile.absolutePath)
                    }
                    val renderDuration: Long
                    val args: List<String>
                    if (timeline.isNotEmpty()) {
                        val rawDuration = timeline.sumOf { it.endMs - it.startMs }
                        val transitionCount = if (settings.transitionType != TransitionType.NONE && timeline.size > 1) timeline.size - 1 else 0
                        if (transitionCount > 0) require(timeline.all { it.endMs - it.startMs > settings.transitionDurationMs }) { "مدة الانتقال يجب أن تكون أقصر من كل مقطع." }
                        renderDuration = rawDuration - transitionCount * settings.transitionDurationMs
                        require(renderDuration > 0L) { "المخطط الزمني فارغ أو مدة الانتقال طويلة." }
                        require(settings.fadeInMs <= renderDuration && settings.fadeOutMs <= renderDuration) { "مدة التلاشي يجب ألا تتجاوز مدة المخطط الزمني." }
                        args = buildTimelineArgs(exe, input, output, height, crf, settings, timeline, renderDuration)
                    } else {
                        val start = settings.trimStartMs.coerceAtLeast(0L)
                        val end = settings.trimEndMs?.coerceAtMost(durationMs) ?: durationMs
                        require(end > start) { "نهاية القص يجب أن تكون بعد بدايته." }
                        renderDuration = end - start
                        args = buildEncodeArgs(exe, input, output, height, crf, settings, renderDuration)
                    }
                    val code = runWithProgress(args, renderDuration, progress)
                    check(code == 0 && output.isFile && output.length() > 0L) {
                        "فشل التصدير. رمز FFmpeg: $code"
                    }
                }
                check(output.isFile && output.length() > 0L) { "لم يُنتج FFmpeg ملف فيديو صالحاً." }
                "اكتمل التصدير بنجاح: ${output.length() / (1024 * 1024)} MB"
            }
            main.post { result.onSuccess { complete(true, it) }.onFailure { complete(false, it.message ?: "فشل التصدير") } }
        }.start()
    }

    private fun buildTimelineArgs(
        exe: File, input: File, output: File, height: Int, crf: Int,
        s: RenderSettings, segments: List<RenderSegment>, totalMs: Long
    ): List<String> {
        val segmentFiles = segments.map { File(it.sourcePath?.takeIf { path -> path.isNotBlank() } ?: input.absolutePath).absoluteFile }
        val uniqueFiles = segmentFiles.distinctBy { it.absolutePath }
        val inputIndex = uniqueFiles.mapIndexed { index, file -> file.absolutePath to index }.toMap()
        val audioByPath = uniqueFiles.associate { it.absolutePath to hasAudio(exe, it) }
        val hasOriginalAudio = segments.indices.any { audioByPath[segmentFiles[it].absolutePath] == true }
        val hasLogo = s.logoFile?.isFile == true
        val hasMusic = s.audioFile?.isFile == true
        val logoIndex = uniqueFiles.size
        val musicIndex = logoIndex + if (hasLogo) 1 else 0
        val args = mutableListOf(exe.absolutePath, "-y", "-hide_banner")
        uniqueFiles.forEach { args += listOf("-i", it.absolutePath) }
        if (hasLogo) {
            if (s.logoFile!!.extension.equals("gif", true)) args += listOf("-stream_loop", "-1", "-i", s.logoFile.absolutePath)
            else args += listOf("-loop", "1", "-i", s.logoFile.absolutePath)
        }
        if (hasMusic) args += listOf("-stream_loop", "-1", "-i", s.audioFile!!.absolutePath)

        val ratio = s.canvasRatio.ratio
        val canvasFilters = if (ratio == null) listOf("scale=-2:" + height + ":flags=lanczos") else {
            val width = even((height * ratio).toInt())
            val size = width.toString() + ":" + height
            if (s.canvasFit == CanvasFit.FIT)
                listOf("scale=" + size + ":force_original_aspect_ratio=decrease:flags=lanczos",
                    "pad=" + size + ":(ow-iw)*" + s.cropXPercent + "/100:(oh-ih)*" + s.cropYPercent + "/100")
            else listOf("scale=" + size + ":force_original_aspect_ratio=increase:flags=lanczos",
                "crop=" + size + ":(iw-ow)*" + s.cropXPercent + "/100:(ih-oh)*" + s.cropYPercent + "/100")
        }
        val subtitleFilter = s.subtitleFile?.takeIf { it.isFile }?.let { file ->
            val fonts = s.fontsDirectory?.takeIf { it.isDirectory }?.let { ":fontsdir='" + escapeFilterPath(it.absolutePath) + "'" }.orEmpty()
            val rgb = s.subtitleColor.uppercase()
            val assBgr = rgb.substring(4, 6) + rgb.substring(2, 4) + rgb.substring(0, 2)
            val safeFontName = s.subtitleFontName.replace(Regex("[^\\p{L}\\p{N} _-]"), "")
            val style = "FontName=" + safeFontName +
                ",FontSize=" + s.subtitleSize + ",PrimaryColour=&H00" + assBgr +
                ",Bold=" + (if (s.subtitleBold) 1 else 0) + ",Outline=2,Shadow=1,Alignment=2,MarginV=" + s.subtitleMarginV
            "subtitles=filename='" + escapeFilterPath(file.absolutePath) + "'" + fonts + ":force_style='" + style + "'"
        }
        val effect = when (s.videoEffect) {
            VideoEffect.NONE -> null
            VideoEffect.GRAYSCALE -> "hue=s=0"
            VideoEffect.SEPIA -> "colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131"
            VideoEffect.VINTAGE -> "eq=contrast=1.15:saturation=0.75:brightness=0.03"
            VideoEffect.SHARPEN -> "unsharp=5:5:0.8:3:3:0.4"
            VideoEffect.BLUR -> "boxblur=2:1"
        }
        val graph = mutableListOf<String>()
        val videoLabels = mutableListOf<String>()
        val audioLabels = mutableListOf<String>()

        uniqueFiles.forEachIndexed { sourceIndex, file ->
            val segmentIndices = segments.indices.filter { segmentFiles[it].absolutePath == file.absolutePath }
            if (segmentIndices.size == 1) {
                graph += "[" + sourceIndex + ":v]null[vin" + segmentIndices[0] + "]"
            } else {
                graph += "[" + sourceIndex + ":v]split=" + segmentIndices.size +
                    segmentIndices.joinToString("") { "[vin" + it + "]" }
            }
            val audioIndices = segmentIndices.filter { audioByPath[file.absolutePath] == true }
            if (audioIndices.size == 1) {
                graph += "[" + sourceIndex + ":a]anull[ain" + audioIndices[0] + "]"
            } else if (audioIndices.size > 1) {
                graph += "[" + sourceIndex + ":a]asplit=" + audioIndices.size +
                    audioIndices.joinToString("") { "[ain" + it + "]" }
            }
        }

        segments.forEachIndexed { index, segment ->
            val filters = mutableListOf<String>()
            subtitleFilter?.let { filters += it }
            filters += "trim=start=" + seconds(segment.startMs) + ":end=" + seconds(segment.endMs)
            filters += "setpts=PTS-STARTPTS"
            filters += "settb=AVTB"
            filters += canvasFilters
            effect?.let { filters += it }
            filters += "fps=30"
            filters += "format=yuv420p"
            filters += "setsar=1"
            graph += "[vin" + index + "]" + filters.joinToString(",") + "[v" + index + "]"
            videoLabels += "[v" + index + "]"
            if (hasOriginalAudio) {
                val duration = segment.endMs - segment.startMs
                if (audioByPath[segmentFiles[index].absolutePath] == true) {
                    graph += "[ain" + index + "]atrim=start=" + seconds(segment.startMs) + ":end=" + seconds(segment.endMs) +
                        ",asetpts=PTS-STARTPTS,aresample=48000,aformat=sample_fmts=fltp:channel_layouts=stereo[a" + index + "]"
                } else {
                    graph += "anullsrc=channel_layout=stereo:sample_rate=48000,atrim=duration=" +
                        seconds(duration) + ",aformat=sample_fmts=fltp:channel_layouts=stereo,asetpts=PTS-STARTPTS[a" + index + "]"
                }
                audioLabels += "[a" + index + "]"
            }
        }
        val transitionOn = s.transitionType != TransitionType.NONE && segments.size > 1 && s.transitionDurationMs > 0L
        if (transitionOn) {
            require(segments.all { it.endMs - it.startMs > s.transitionDurationMs }) { "مدة الانتقال يجب أن تكون أقصر من كل مقطع." }
            var current = "v0"
            var elapsed = segments[0].endMs - segments[0].startMs
            for (i in 1 until segments.size) {
                val next = "vx" + i
                val offset = (elapsed - s.transitionDurationMs).coerceAtLeast(0L)
                graph += "[" + current + "][v" + i + "]xfade=transition=" + s.transitionType.ffmpeg +
                    ":duration=" + seconds(s.transitionDurationMs) + ":offset=" + seconds(offset) + "[" + next + "]"
                current = next
                elapsed += (segments[i].endMs - segments[i].startMs) - s.transitionDurationMs
            }
            graph += "[" + current + "]null[basev]"
        } else if (segments.size == 1) {
            graph += "[v0]null[basev]"
        } else {
            graph += videoLabels.joinToString("") + "concat=n=" + segments.size + ":v=1:a=0[basev]"
        }
        val needsFade = s.fadeInMs > 0L || s.fadeOutMs > 0L
        if (needsFade) {
            val fades = mutableListOf<String>()
            if (s.fadeInMs > 0L) fades += "fade=t=in:st=0:d=" + seconds(s.fadeInMs)
            if (s.fadeOutMs > 0L) fades += "fade=t=out:st=" + seconds((totalMs - s.fadeOutMs).coerceAtLeast(0L)) + ":d=" + seconds(s.fadeOutMs)
            graph += "[basev]" + fades.joinToString(",") + "[faded]"
        }
        val baseVideo = if (needsFade) "faded" else "basev"
        if (hasLogo) {
            graph += "[" + logoIndex + ":v][" + baseVideo + "]scale2ref=w=main_w*" + s.logoSizePercent + "/100:h=-1[logo][baseforlogo]"
            graph += "[logo]format=rgba,colorchannelmixer=aa=" + s.logoOpacity + "[logoalpha]"
            graph += "[baseforlogo][logoalpha]overlay=x=(W-w)*" + s.logoXPercent + "/100:y=(H-h)*" + s.logoYPercent + "/100:shortest=1[vout]"
        } else graph += "[" + baseVideo + "]null[vout]"
        if (hasOriginalAudio) {
            if (transitionOn) {
                var currentAudio = "a0"
                for (i in 1 until segments.size) {
                    val next = "ax" + i
                    graph += "[" + currentAudio + "][a" + i + "]acrossfade=d=" + seconds(s.transitionDurationMs) + ":c1=tri:c2=tri[" + next + "]"
                    currentAudio = next
                }
                graph += "[" + currentAudio + "]anull[srca]"
            } else if (segments.size == 1) graph += "[a0]anull[srca]"
            else graph += audioLabels.joinToString("") + "concat=n=" + segments.size + ":v=0:a=1[srca]"
        }
        if (hasMusic && hasOriginalAudio) {
            graph += "[srca]volume=" + s.sourceAudioVolume + "[original]"
            graph += "[" + musicIndex + ":a]volume=" + s.addedAudioVolume + "[music]"
            graph += "[original][music]amix=inputs=2:duration=first:dropout_transition=2[aout]"
        } else if (hasMusic) {
            graph += "[" + musicIndex + ":a]volume=" + s.addedAudioVolume + ",atrim=duration=" + seconds(totalMs) + "[aout]"
        } else if (hasOriginalAudio) graph += "[srca]volume=" + s.sourceAudioVolume + "[aout]"
        args += listOf("-filter_complex", graph.joinToString(";"), "-map", "[vout]")
        if (hasOriginalAudio || hasMusic) args += listOf("-map", "[aout]")
        args += listOf("-c:v", "libsvtav1", "-preset", "6", "-crf", crf.toString(),
            "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-ar", "48000",
            "-movflags", "+faststart", "-progress", "pipe:1", "-nostats", "-t", seconds(totalMs))
        if (hasMusic && !hasOriginalAudio) args += "-shortest"
        args += output.absolutePath
        return args
    }

    private fun videoLabelsForSplit(count: Int, prefix: String): String = (0 until count).joinToString("") { "[" + prefix + it + "]" }

    private fun validateSettings(s: RenderSettings) {
        require(s.trimStartMs >= 0L && (s.trimEndMs == null || s.trimEndMs > s.trimStartMs)) { "نطاق القص غير صالح." }
        require(s.subtitleSize in 8..160 && s.subtitleMarginV in 0..2000) { "إعدادات الترجمة غير صالحة." }
        require(s.subtitleColor.matches(Regex("[0-9A-Fa-f]{6}"))) { "لون الترجمة يجب أن يكون ست خانات HEX." }
        require(s.logoSizePercent in 1..100 && s.logoXPercent in 0..100 && s.logoYPercent in 0..100) { "موضع أو حجم الشعار غير صالح." }
        require(s.logoOpacity in 0f..1f && s.addedAudioVolume in 0f..3f && s.sourceAudioVolume in 0f..3f) { "مستوى الصوت أو شفافية الشعار غير صالح." }
        require(s.cropXPercent in 0..100 && s.cropYPercent in 0..100) { "موضع الاقتصاص غير صالح." }
        require(s.transitionDurationMs in 0L..10_000L) { "مدة الانتقال غير صالحة." }
        require(s.fadeInMs >= 0L && s.fadeOutMs >= 0L) { "مدة التلاشي لا يمكن أن تكون سالبة." }
        s.subtitleFile?.let { require(it.isFile) { "ملف الترجمة غير موجود." } }
        s.logoFile?.let { require(it.isFile) { "ملف الشعار غير موجود." } }
        s.audioFile?.let { require(it.isFile) { "ملف الصوت غير موجود." } }
    }

    private fun buildEncodeArgs(
        exe: File, input: File, output: File, height: Int, crf: Int,
        s: RenderSettings, durationMs: Long
    ): List<String> {
        val args = mutableListOf(exe.absolutePath, "-y", "-hide_banner")
        if (s.trimStartMs > 0L) args += listOf("-ss", seconds(s.trimStartMs))
        args += listOf("-i", input.absolutePath)
        if (s.logoFile?.isFile == true) { if (s.logoFile.extension.equals("gif", true)) args += listOf("-stream_loop", "-1", "-i", s.logoFile.absolutePath) else args += listOf("-loop", "1", "-i", s.logoFile.absolutePath) }
        val audioIndex = if (s.logoFile?.isFile == true) 2 else 1
        if (s.audioFile?.isFile == true) { args += listOf("-stream_loop", "-1", "-i", s.audioFile.absolutePath) }
        if (s.trimEndMs != null) args += listOf("-t", seconds(durationMs))

        val filters = mutableListOf<String>()
        val ratio = s.canvasRatio.ratio
        if (ratio == null) {
            filters += "scale=-2:$height:flags=lanczos"
        } else {
            val width = even((height * ratio).toInt())
            val canvas = "${width}:$height"
            if (s.canvasFit == CanvasFit.FIT) {
                filters += "scale=$canvas:force_original_aspect_ratio=decrease:flags=lanczos"
                filters += "pad=$canvas:(ow-iw)*${s.cropXPercent}/100:(oh-ih)*${s.cropYPercent}/100"
            } else {
                filters += "scale=$canvas:force_original_aspect_ratio=increase:flags=lanczos"
                filters += "crop=$canvas:(iw-ow)*${s.cropXPercent}/100:(ih-oh)*${s.cropYPercent}/100"
            }
        }
        s.subtitleFile?.takeIf { it.isFile }?.let { file ->
            val fontDir = s.fontsDirectory?.takeIf { it.isDirectory }?.let { ":fontsdir='${escapeFilterPath(it.absolutePath)}'" }.orEmpty()
            val rgb = s.subtitleColor.uppercase()
            val assBgr = rgb.substring(4, 6) + rgb.substring(2, 4) + rgb.substring(0, 2)
            val safeFontName = s.subtitleFontName.replace(Regex("[^\\p{L}\\p{N} _-]"), "")
            val style = "FontName=$safeFontName,FontSize=${s.subtitleSize},PrimaryColour=&H00$assBgr,Bold=${if(s.subtitleBold)1 else 0},Outline=2,Shadow=1,Alignment=2,MarginV=${s.subtitleMarginV}"
            filters += "subtitles=filename='${escapeFilterPath(file.absolutePath)}'$fontDir:force_style='$style'"
        }

        when (s.videoEffect) {
            VideoEffect.NONE -> Unit
            VideoEffect.GRAYSCALE -> filters += "hue=s=0"
            VideoEffect.SEPIA -> filters += "colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131"
            VideoEffect.VINTAGE -> filters += "eq=contrast=1.15:saturation=0.75:brightness=0.03"
            VideoEffect.SHARPEN -> filters += "unsharp=5:5:0.8:3:3:0.4"
            VideoEffect.BLUR -> filters += "boxblur=2:1"
        }
        require(s.fadeInMs >= 0L && s.fadeOutMs >= 0L && s.fadeInMs <= durationMs && s.fadeOutMs <= durationMs) { "مدة الانتقال غير صالحة." }
        if (s.fadeInMs > 0L) filters += "fade=t=in:st=0:d=${seconds(s.fadeInMs)}"
        if (s.fadeOutMs > 0L) filters += "fade=t=out:st=${seconds((durationMs - s.fadeOutMs).coerceAtLeast(0L))}:d=${seconds(s.fadeOutMs)}"

        val hasLogo = s.logoFile?.isFile == true
        val hasAddedAudio = s.audioFile?.isFile == true
        val hasSourceAudio = hasAudio(exe, input)
        val useGraph = hasLogo || hasAddedAudio || (s.sourceAudioVolume != 1f && hasSourceAudio)
        if (!useGraph) {
            args += listOf("-vf", filters.joinToString(","))
        } else {
            val graph = mutableListOf<String>()
            val baseChain = filters.joinToString(",")
            if (hasLogo) {
                graph += "[0:v]$baseChain[basev]"
                val size = s.logoSizePercent.coerceIn(1,100)
                graph += "[1:v][basev]scale2ref=w=main_w*$size/100:h=-1[logo][baseforlogo]"
                graph += "[logo]format=rgba,colorchannelmixer=aa=${s.logoOpacity.coerceIn(0f,1f)}[logoalpha]"
                val x = s.logoXPercent.coerceIn(0,100)
                val y = s.logoYPercent.coerceIn(0,100)
                graph += "[baseforlogo][logoalpha]overlay=x=(W-w)*$x/100:y=(H-h)*$y/100:shortest=1[vout]"
            } else {
                graph += "[0:v]$baseChain[vout]"
            }
            if (hasAddedAudio && hasSourceAudio) {
                graph += "[0:a]volume=${s.sourceAudioVolume}[srca]"
                graph += "[$audioIndex:a]volume=${s.addedAudioVolume}[musa]"
                graph += "[srca][musa]amix=inputs=2:duration=first:dropout_transition=2[aout]"
            } else if (hasAddedAudio) {
                graph += "[$audioIndex:a]volume=${s.addedAudioVolume}[aout]"
            } else if (hasSourceAudio) {
                graph += "[0:a]volume=${s.sourceAudioVolume}[aout]"
            }
            args += listOf("-filter_complex", graph.joinToString(";"), "-map", "[vout]")
            if (hasAddedAudio || (hasSourceAudio && s.sourceAudioVolume != 1f)) args += listOf("-map", "[aout]")
            else args += listOf("-map", "0:a?")
        }

        args += listOf(
            "-c:v", "libsvtav1", "-preset", "6", "-crf", crf.toString(),
            "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-ar", "48000",
            "-movflags", "+faststart", "-progress", "pipe:1", "-nostats"
        )
        if (hasAddedAudio && !hasSourceAudio) args += "-shortest"
        args += output.absolutePath
        return args
    }

    private fun hasAudio(exe: File, input: File): Boolean {
        val p = ProcessBuilder(exe.absolutePath, "-hide_banner", "-i", input.absolutePath)
            .redirectErrorStream(true).start()
        val output = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        return Regex("Stream #\\d+:\\d+.*Audio:", RegexOption.IGNORE_CASE).containsMatchIn(output)
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.3f", ms.coerceAtLeast(0L) / 1000.0)
    private fun even(value: Int) = if (value % 2 == 0) value else value - 1

    private fun escapeFilterPath(path: String): String =
        path.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
            .replace(",", "\\,").replace("[", "\\[").replace("]", "\\]")

    private fun runWithProgress(args: List<String>, durationMs: Long, progress: (Float) -> Unit): Int {
        check(!cancelRequested) { "أُلغي التصدير." }
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        active.add(process)
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (cancelRequested) process.destroyForcibly()
                val timestamp = when {
                    line.startsWith("out_time_us=") -> line.substringAfter('=').toLongOrNull()
                    line.startsWith("out_time_ms=") -> line.substringAfter('=').toLongOrNull()?.times(1000L)
                    else -> null
                }
                if (timestamp != null && durationMs > 0L) {
                    val fraction = (timestamp.toDouble() / (durationMs * 1000.0)).toFloat().coerceIn(0f, 0.99f)
                    main.post { progress(fraction) }
                }
            }
        }
        val code = process.waitFor()
        active.remove(process)
        check(!cancelRequested) { "أُلغي التصدير." }
        return code
    }

    private fun probeDuration(exe: File, input: File): Long {
        val process = ProcessBuilder(exe.absolutePath, "-hide_banner", "-i", input.absolutePath)
            .redirectErrorStream(true).start()
        active.add(process)
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        active.remove(process)
        val match = Regex("Duration: (\\d{2}):(\\d{2}):(\\d{2}(?:\\.\\d+)?)").find(output)
            ?: error("تعذر قراءة مدة الفيديو لتقسيمه.")
        val hours = match.groupValues[1].toLong()
        val minutes = match.groupValues[2].toLong()
        val seconds = match.groupValues[3].toDouble()
        return ((hours * 3600 + minutes * 60 + seconds) * 1000.0).toLong()
    }

    private fun exportParallel(
        exe: File, input: File, output: File, height: Int, crf: Int, parts: Int,
        progress: (Float) -> Unit
    ) {
        val duration = probeDuration(exe, input)
        require(duration > 0L) { "مدة الفيديو غير صالحة." }
        val dir = File(output.parentFile, "parallel_${System.currentTimeMillis()}").apply { mkdirs() }
        val completed = ConcurrentHashMap<Int, Long>()
        val pool = Executors.newFixedThreadPool(parts)
        try {
            val jobs = (0 until parts).map { index ->
                pool.submit<Boolean> {
                    val startMs = duration * index / parts
                    val endMs = duration * (index + 1) / parts
                    val segment = File(dir, "part_$index.mp4")
                    val args = listOf(
                        exe.absolutePath, "-y", "-hide_banner",
                        "-ss", seconds(startMs), "-i", input.absolutePath,
                        "-t", seconds(endMs - startMs),
                        "-map", "0:v:0", "-map", "0:a?", "-vf", "scale=-2:$height:flags=lanczos",
                        "-c:v", "libsvtav1", "-preset", "6", "-crf", crf.toString(),
                        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-ar", "48000",
                        "-movflags", "+faststart", "-progress", "pipe:1", "-nostats", segment.absolutePath
                    )
                    val process = ProcessBuilder(args).redirectErrorStream(true).start()
                    active.add(process)
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (cancelRequested) process.destroyForcibly()
                            val micros = when {
                                line.startsWith("out_time_us=") -> line.substringAfter('=').toLongOrNull()
                                line.startsWith("out_time_ms=") -> line.substringAfter('=').toLongOrNull()
                                else -> null
                            }
                            if (micros != null) {
                                completed[index] = (micros / 1000L).coerceIn(0L, endMs - startMs)
                                val fraction = (completed.values.sum().toDouble() / duration.toDouble()).toFloat().coerceIn(0f, 0.99f)
                                main.post { progress(fraction) }
                            }
                        }
                    }
                    val code = process.waitFor()
                    active.remove(process)
                    check(!cancelRequested) { "أُلغي التصدير." }
                    check(code == 0 && segment.isFile && segment.length() > 0L) {
                        "فشل ترميز الجزء ${index + 1} (رمز $code)."
                    }
                    true
                }
            }
            jobs.forEach { check(it.get()) }
            val list = File(dir, "concat.txt")
            list.writeText((0 until parts).joinToString("\n") { index ->
                "file '${File(dir, "part_$index.mp4").absolutePath.replace("'", "'\\''")}'"
            })
            val concatArgs = listOf(exe.absolutePath, "-y", "-hide_banner", "-f", "concat", "-safe", "0",
                "-i", list.absolutePath, "-c", "copy", "-movflags", "+faststart", output.absolutePath)
            val process = ProcessBuilder(concatArgs).redirectErrorStream(true).start()
            active.add(process)
            val log = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            active.remove(process)
            check(code == 0) { "فشل دمج الأجزاء: ${log.takeLast(600)}" }
        } finally {
            pool.shutdownNow()
            pool.awaitTermination(2, TimeUnit.SECONDS)
            dir.deleteRecursively()
        }
    }

    fun cancel() {
        cancelRequested = true
        active.forEach { it.destroyForcibly() }
        active.clear()
    }
}
