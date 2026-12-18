package com.musa.videostudio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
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
    private val running = AtomicBoolean(false)

    fun inspectEncoders(callback: (Boolean, String) -> Unit) {
        Thread {
            val session = FFmpegKit.execute("-hide_banner -encoders")
            val found = ReturnCode.isSuccess(session.returnCode) && session.output.orEmpty().contains("libsvtav1", true)
            callback(found, if (found) "libsvtav1 متوفر" else "هذه المكتبة لا تحتوي libsvtav1؛ لن يبدأ التصدير.")
        }.start()
    }

    fun exportAv1(source: Uri, profile: Profile, customHeight: Int, customCrf: Int,
                  trimStartMs: Long = 0L, trimEndMs: Long = 0L, aspect: String = "أصلي",
                  subtitleText: String = "", subtitleSize: Int = 22, subtitleColor: String = "أبيض",
                  fontUri: Uri? = null, logoUri: Uri? = null, effect: String = "أصلي", speed: Float = 1f, transition: String = "بدون", rotation: Int = 0, flipHorizontal: Boolean = false, flipVertical: Boolean = false, volume: Float = 1f, logoKeyColor: String = "بدون", logoKeyStrength: Float = 0.18f, musicUri: Uri? = null, musicVolume: Float = 0.65f,
                  progress: (Float) -> Unit, complete: (Result) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            complete(Result(false, null, "هناك عملية تصدير قيد التنفيذ.")); return
        }
        Thread {
            val input = File(context.cacheDir, "musa_input_${System.nanoTime()}.mp4")
            val outputDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val output = File(outputDir, "AllVideo_${System.currentTimeMillis()}.mp4")
            var subtitleFile: File? = null
            var logoFile: File? = null
            var fontFile: File? = null
            var musicFile: File? = null
            try {
                context.contentResolver.openInputStream(source)?.use { src -> input.outputStream().use { dst -> src.copyTo(dst) } }
                    ?: throw IllegalStateException("تعذر فتح الفيديو.")
                val encoderProbe = FFmpegKit.execute("-hide_banner -encoders")
                if (!ReturnCode.isSuccess(encoderProbe.returnCode) || !encoderProbe.output.orEmpty().contains("libsvtav1", true)) {
                    throw IllegalStateException("مشفّر libsvtav1 غير موجود في المكتبة المضمّنة. لم يتم استخدام ترميز بديل.")
                }
                val probe = FFprobeKit.execute("-v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 ${quote(input.path)}")
                val duration = probe.output.orEmpty().trim().toDoubleOrNull()
                if (!ReturnCode.isSuccess(probe.returnCode) || duration == null || duration <= 0.0) throw IllegalStateException("تعذرت قراءة مدة الفيديو.")
                val fpsProbe = FFprobeKit.execute("-v error -select_streams v:0 -show_entries stream=avg_frame_rate -of csv=p=0 ${quote(input.path)}")
                val frameRate = fpsProbe.output.orEmpty().trim().takeIf { Regex("\\d+(?:/\\d+)?").matches(it) } ?: "24"
                val height = profile.height ?: customHeight
                val crf = profile.crf ?: customCrf
                if (height !in 144..4320 || crf !in 0..63) throw IllegalArgumentException("الدقة يجب أن تكون 144–4320 وCRF بين 0 و63.")
                val hasEdits = trimStartMs > 0L || (trimEndMs > 0L && trimEndMs < duration * 1000.0 - 500.0) ||
                    aspect != "أصلي" || effect != "أصلي" || speed != 1f || transition != "بدون" || rotation != 0 || flipHorizontal || flipVertical || volume != 1f || subtitleText.isNotBlank() || fontUri != null || logoUri != null || musicUri != null
                if (profile.parallelParts <= 1 || hasEdits) {
                    subtitleFile = if (subtitleText.isNotBlank()) {
                        val normalized = subtitleText.trimStart().removePrefix("\uFEFF")
                        if (!normalized.contains("-->") || normalized.contains("[Events]")) {
                            throw IllegalArgumentException("حرق الترجمة يدعم SRT وWebVTT حالياً؛ صيغة ASS غير مدعومة بعد.")
                        }
                        val srtText = normalized.removePrefix("WEBVTT").trim().replace(Regex("(\\d{2}:\\d{2}:\\d{2})\\.(\\d{3})")) { match -> "${match.groupValues[1]},${match.groupValues[2]}" }
                        File(context.cacheDir, "allvideo_subtitles_${System.nanoTime()}.srt").apply { writeText(srtText) }
                    } else null
                    logoFile = logoUri?.let { uri ->
                        val mime = context.contentResolver.getType(uri).orEmpty()
                        val ext = when (mime.lowercase()) { "image/jpeg" -> "jpg"; "image/webp" -> "webp"; "image/gif" -> "gif"; else -> "png" }
                        File(context.cacheDir, "allvideo_logo_${System.nanoTime()}.$ext").also { target ->
                        context.contentResolver.openInputStream(uri)?.use { src -> target.outputStream().use { dst -> src.copyTo(dst) } }
                    } }
                    fontFile = fontUri?.let { uri -> File(context.cacheDir, "allvideo_font_${System.nanoTime()}" + (uri.lastPathSegment?.substringAfterLast('.', "")?.let { if (it.isNotBlank()) ".$it" else ".ttf" } ?: ".ttf")).also { target ->
                        context.contentResolver.openInputStream(uri)?.use { src -> target.outputStream().use { dst -> src.copyTo(dst) } }
                    } }
                    musicFile = musicUri?.let { uri ->
                        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                        val uriExt = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
                        val ext = when {
                            uriExt in listOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus") -> uriExt
                            mime.contains("mpeg") -> "mp3"
                            mime.contains("wav") -> "wav"
                            mime.contains("aac") -> "aac"
                            mime.contains("ogg") -> "ogg"
                            mime.contains("flac") -> "flac"
                            else -> "m4a"
                        }
                        File(context.cacheDir, "allvideo_music_${System.nanoTime()}.$ext").also { target ->
                            context.contentResolver.openInputStream(uri)?.use { src -> target.outputStream().use { dst -> src.copyTo(dst) } }
                                ?: throw IllegalStateException("تعذرت قراءة ملف الموسيقى.")
                        }
                    }
                    val startSec = trimStartMs.coerceAtLeast(0L) / 1000.0
                    val endSec = if (trimEndMs > trimStartMs) trimEndMs / 1000.0 else duration
                    if (startSec >= endSec || endSec > duration + 0.5) throw IllegalArgumentException("نطاق القص غير صالح.")
                    val aspectFilter = when (aspect) {
                        "16:9" -> "scale=1920:1080:force_original_aspect_ratio=decrease,pad=1920:1080:(ow-iw)/2:(oh-ih)/2"
                        "9:16" -> "scale=1080:1920:force_original_aspect_ratio=decrease,pad=1080:1920:(ow-iw)/2:(oh-ih)/2"
                        "1:1" -> "scale=1080:1080:force_original_aspect_ratio=decrease,pad=1080:1080:(ow-iw)/2:(oh-ih)/2"
                        "4:3" -> "scale=1440:1080:force_original_aspect_ratio=decrease,pad=1440:1080:(ow-iw)/2:(oh-ih)/2"
                        "21:9" -> "scale=1920:823:force_original_aspect_ratio=decrease,pad=1920:823:(ow-iw)/2:(oh-ih)/2"
                        else -> "scale=-2:$height:flags=lanczos"
                    }
                    val effectFilter = when (effect) {
                        "رمادي" -> "hue=s=0"
                        "سيبيا" -> "colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131"
                        "ألوان زاهية" -> "eq=saturation=1.35:contrast=1.08"
                        "سينمائي" -> "eq=contrast=1.12:saturation=0.85:brightness=-0.02"
                        "ضبابي" -> "gblur=sigma=8"
                        "حدة" -> "unsharp=5:5:1.0:5:5:0.0"
                        else -> null
                    }
                    val subtitleFilter = subtitleFile?.let { file ->
                        val filterProbe = FFmpegKit.execute("-hide_banner -filters")
                        if (!ReturnCode.isSuccess(filterProbe.returnCode) || !Regex("\\s subtitles\\s").containsMatchIn(filterProbe.output.orEmpty())) {
                            throw IllegalStateException("مكتبة FFmpeg لا تحتوي مرشح subtitles/libass؛ تعذر حرق الترجمة.")
                        }
                        val escaped = file.absolutePath.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
                        val fontDir = fontFile?.parentFile?.absolutePath?.replace("\\", "\\\\")?.replace(":", "\\:")
                        val color = if (subtitleColor == "أصفر") "&H0000FFFF" else "&H00FFFFFF"
                        "subtitles='$escaped'" + (fontDir?.let { ":fontsdir='$it'" } ?: "") +
                            ":force_style='FontSize=$subtitleSize,PrimaryColour=$color\\,Outline=1\\,Shadow=0'"
                    }
                    val clipDuration = (endSec - startSec) / speed.coerceIn(0.5f, 2f)
                    val transformFilters = buildList {
                        when (rotation) {
                            90 -> add("transpose=clock")
                            180 -> { add("hflip"); add("vflip") }
                            270 -> add("transpose=cclock")
                        }
                        if (flipHorizontal) add("hflip")
                        if (flipVertical) add("vflip")
                    }
                    val speedFilter = if (speed != 1f) "setpts=PTS/$speed" else null
                    val fadeStart = (clipDuration - 0.7).coerceAtLeast(0.0)
                    val transitionFilters = when (transition) {
                        "تلاشي للداخل" -> listOf("fade=t=in:st=0:d=0.7")
                        "تلاشي للخارج" -> listOf("fade=t=out:st=$fadeStart:d=0.7")
                        "تلاشي للداخل والخارج" -> listOf("fade=t=in:st=0:d=0.7", "fade=t=out:st=$fadeStart:d=0.7")
                        else -> emptyList()
                    }
                    val preSpeedFilters = transformFilters + listOfNotNull(aspectFilter, effectFilter, subtitleFilter)
                    val filters = (preSpeedFilters + listOfNotNull(speedFilter) + transitionFilters + "fps=$frameRate").joinToString(",")
                    val postOverlayFilters = (listOfNotNull(speedFilter) + transitionFilters + "fps=$frameRate").joinToString(",")
                    val audioFilters = buildList {
                        if (volume != 1f) add("volume=${volume.coerceIn(0f, 2f)}")
                        if (speed != 1f) add("atempo=$speed")
                        if (transition == "تلاشي للداخل" || transition == "تلاشي للداخل والخارج") add("afade=t=in:st=0:d=0.7")
                        if (transition == "تلاشي للخارج" || transition == "تلاشي للداخل والخارج") add("afade=t=out:st=$fadeStart:d=0.7")
                    }.joinToString(",")
                    val audioFilterArg = if (audioFilters.isNotBlank()) "-af $audioFilters " else ""
                    val logoKeyFilter = when (logoKeyColor) {
                        "أبيض" -> "colorkey=0xFFFFFF"
                        "أسود" -> "colorkey=0x000000"
                        "أخضر" -> "chromakey=0x00FF00"
                        else -> null
                    }
                    val logoSimilarity = logoKeyStrength.coerceIn(0.02f, 0.5f)
                    val logoProcessing = "scale=iw*0.18:-1" + (logoKeyFilter?.let { ",$it:$logoSimilarity:0.08" } ?: "")
                    val sourceHasAudio = FFprobeKit.execute("-v error -select_streams a:0 -show_entries stream=index -of csv=p=0 ${quote(input.path)}").output.orEmpty().isNotBlank()
                    val musicIndex = if (logoFile != null) 2 else 1
                    val musicInput = musicFile?.let { "-stream_loop -1 -i ${quote(it.path)} " } ?: ""
                    val videoGraph = if (logoFile != null) {
                        "[0:v]${preSpeedFilters.joinToString(",")}[base];[1:v]$logoProcessing[mark];[base][mark]overlay=W-w-24:H-h-24:format=auto[composite];[composite]$postOverlayFilters[v]"
                    } else {
                        "[0:v]$filters[v]"
                    }
                    val audioGraph = if (musicFile != null) {
                        val musicChain = "volume=${musicVolume.coerceIn(0f, 2f)},aresample=48000,atrim=duration=$clipDuration,asetpts=PTS-STARTPTS"
                        if (sourceHasAudio) {
                            val sourceChain = audioFilters.ifBlank { "anull" }
                            "[0:a]$sourceChain[original];[$musicIndex:a]$musicChain[music];[original][music]amix=inputs=2:duration=first:dropout_transition=2:normalize=0[a]"
                        } else {
                            "[$musicIndex:a]$musicChain[a]"
                        }
                    } else null
                    val inputArgs = "-y -ss $startSec -i ${quote(input.path)} " +
                        (logoFile?.let { "-i ${quote(it.path)} " } ?: "") + musicInput + "-t $clipDuration "
                    val cmd = if (musicFile != null) {
                        val graph = listOf(videoGraph, audioGraph).filterNotNull().joinToString(";")
                        "$inputArgs-filter_complex \"$graph\" -map \"[v]\" -map \"[a]\" -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 128k -ar 48000 -movflags +faststart ${quote(output.path)}"
                    } else if (logoFile != null) {
                        "$inputArgs-filter_complex \"$videoGraph\" -map \"[v]\" -map 0:a? $audioFilterArg-c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 128k -ar 48000 -movflags +faststart ${quote(output.path)}"
                    } else {
                        "$inputArgs-vf \"$filters\" $audioFilterArg-c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 128k -ar 48000 -movflags +faststart ${quote(output.path)}"
                    }
                    // When edits are active, render them in one FFmpeg pass; parallel mode is reserved for untouched source encoding.
                    FFmpegKit.executeAsync(cmd, { session ->
                        val ok = ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0
                        if (ok) publishToMovies(output)
                        input.delete(); subtitleFile?.delete(); logoFile?.delete(); fontFile?.delete(); musicFile?.delete(); running.set(false)
                        complete(Result(ok, if (ok) output else null, if (ok) "اكتمل تصدير AV1" else "فشل FFmpeg: ${session.failStackTrace ?: session.output.orEmpty().takeLast(1200)}"))
                    }, { }, { stats: Statistics ->
                        progress((stats.time.toFloat() / ((endSec - startSec).toFloat() * 1000f)).coerceIn(0f, 0.99f))
                    })
                } else {
                    runParallel(input, output, height, crf, duration, profile.parallelParts, progress, complete)
                }
            } catch (e: Exception) {
                input.delete(); output.delete(); subtitleFile?.delete(); logoFile?.delete(); fontFile?.delete(); musicFile?.delete()
                running.set(false)
                complete(Result(false, null, e.message ?: "حدث خطأ أثناء التصدير."))
            }
        }.start()
    }

    private fun runParallel(input: File, output: File, height: Int, crf: Int, duration: Double, parts: Int,
                            progress: (Float) -> Unit, complete: (Result) -> Unit) {
        if (parts !in 2..3) throw IllegalArgumentException("عدد الأجزاء المدعوم 2 أو 3.")
        val partFiles = (0 until parts).map { File(output.parentFile, output.nameWithoutExtension + "_part$it.mp4") }
        val progressValues = FloatArray(parts)
        val finished = AtomicInteger(0)
        val failed = AtomicBoolean(false)
        val segmentDuration = duration / parts
        for (i in 0 until parts) {
            val start = segmentDuration * i
            val length = if (i == parts - 1) duration - start else segmentDuration
            val cmd = "-y -ss $start -i ${quote(input.path)} -t $length -vf scale=-2:$height:flags=lanczos -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 128k -ar 48000 -avoid_negative_ts make_zero ${quote(partFiles[i].path)}"
            FFmpegKit.executeAsync(cmd, { session ->
                if (!ReturnCode.isSuccess(session.returnCode) || !partFiles[i].exists() || partFiles[i].length() == 0L) failed.set(true)
                progressValues[i] = 1f
                if (finished.incrementAndGet() == parts) {
                    if (failed.get()) {
                        partFiles.forEach { it.delete() }; input.delete(); running.set(false)
                        complete(Result(false, null, "فشل ضغط أحد الأجزاء؛ لم يتم دمج ملف ناقص.")); return@executeAsync
                    }
                    progress(0.97f)
                    val list = File(output.parentFile, output.nameWithoutExtension + "_concat.txt")
                    list.writeText(partFiles.joinToString("\n") { "file '${it.absolutePath.replace("'", "'\\''")}'" })
                    FFmpegKit.executeAsync("-y -f concat -safe 0 -i ${quote(list.path)} -c copy -movflags +faststart ${quote(output.path)}", { merged ->
                        val ok = ReturnCode.isSuccess(merged.returnCode) && output.exists() && output.length() > 0
                        if (ok) publishToMovies(output)
                        partFiles.forEach { it.delete() }; list.delete(); input.delete(); running.set(false)
                        complete(Result(ok, if (ok) output else null, if (ok) "اكتمل الضغط المتوازي ودمج المقاطع" else "فشل دمج المقاطع: ${merged.failStackTrace ?: merged.output.orEmpty().takeLast(1000)}"))
                    }, { }, { })
                }
            }, { }, { stats: Statistics ->
                progressValues[i] = (stats.time.toFloat() / (segmentDuration.toFloat() * 1000f)).coerceIn(0f, 0.99f)
                progress(progressValues.average().toFloat() * 0.95f)
            })
        }
    }

    private fun publishToMovies(source: File) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AllVideo")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return
            context.contentResolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
        }
    }

    fun cancel() { FFmpegKit.cancel(); running.set(false) }
    private fun quote(path: String) = "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
