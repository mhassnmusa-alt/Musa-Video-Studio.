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
    data class RenderOptions(
        val trimStartMs: Long = 0L, val trimEndMs: Long = 0L,
        val aspect: String = "أصلي", val zoom: Float = 1f,
        val offsetX: Float = 0f, val offsetY: Float = 0f,
        val subtitleUri: Uri? = null, val subtitleText: String = "",
        val subtitleSize: Int = 22, val subtitleColor: String = "أبيض",
        val fontUri: Uri? = null, val logoUri: Uri? = null,
        val logoScale: Float = 1f, val logoOffsetX: Float = 0f, val logoOffsetY: Float = 0f,
        val audioVolume: Float = 1f,
        val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f,
        val blur: Float = 0f, val sharpen: Float = 0f, val sepia: Boolean = false,
        val logoRemoveBackground: Boolean = false, val logoBackgroundColor: String = "FFFFFF",
        val logoSimilarity: Float = 0.18f, val logoBlend: Float = 0.08f,
        val playbackSpeed: Float = 1f, val fadeInMs: Long = 0L, val fadeOutMs: Long = 0L
    ) {
        fun hasComposition(): Boolean = trimStartMs > 0L || trimEndMs > 0L ||
            aspect != "أصلي" || zoom != 1f || offsetX != 0f || offsetY != 0f ||
            subtitleUri != null || subtitleText.isNotBlank() || logoUri != null || audioVolume != 1f ||
            brightness != 0f || contrast != 1f || saturation != 1f || blur > 0f || sharpen > 0f || sepia || logoRemoveBackground ||
            playbackSpeed != 1f || fadeInMs > 0L || fadeOutMs > 0L
    }
    private val running = AtomicBoolean(false)

    fun inspectEncoders(callback: (Boolean, String) -> Unit) {
        Thread {
            val session = FFmpegKit.execute("-hide_banner -encoders")
            val found = ReturnCode.isSuccess(session.returnCode) && session.output.orEmpty().contains("libsvtav1", true)
            callback(found, if (found) "libsvtav1 متوفر" else "هذه المكتبة لا تحتوي libsvtav1؛ لن يبدأ التصدير.")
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
            val output = File(outputDir, "MusaStudio_${System.currentTimeMillis()}.mp4")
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
                val height = profile.height ?: customHeight
                val crf = profile.crf ?: customCrf
                if (height !in 144..4320 || crf !in 0..63) throw IllegalArgumentException("الدقة يجب أن تكون 144–4320 وCRF بين 0 و63.")
                val startMs = options.trimStartMs.coerceAtLeast(0L)
                val endMs = if (options.trimEndMs <= 0L) (duration * 1000).toLong() else options.trimEndMs
                if (startMs >= endMs || endMs > duration * 1000 + 1000) throw IllegalArgumentException("نطاق القص غير صالح.")
                if (profile.parallelParts > 1 && options.hasComposition()) {
                    throw IllegalArgumentException("الضغط المتوازي لا يدعم التعديلات المركبة حالياً. اختر تصديراً عادياً لتطبيقها.")
                }
                if (profile.parallelParts > 1) {
                    runParallel(input, output, height, crf, duration, profile.parallelParts, progress, complete)
                } else {
                    val filters = mutableListOf<String>()
                    val ratio = when (options.aspect) {
                        "16:9" -> 16.0 / 9.0
                        "9:16" -> 9.0 / 16.0
                        "1:1" -> 1.0
                        "4:3" -> 4.0 / 3.0
                        "21:9" -> 21.0 / 9.0
                        else -> 16.0 / 9.0
                    }
                    val width = ((height * ratio).toInt() / 2 * 2)
                    val outHeight = height / 2 * 2
                    val zoom = options.zoom.coerceIn(1f, 4f)
                    if (zoom > 1.001f || options.offsetX != 0f || options.offsetY != 0f) {
                        filters.add("crop=iw/$zoom:ih/$zoom:(iw-iw/$zoom)/2-" + options.offsetX + ":(ih-ih/$zoom)/2-" + options.offsetY)
                    }
                    if (options.aspect == "أصلي") {
                        filters.add("scale=-2:$outHeight:flags=lanczos")
                    } else {
                        filters.add("scale=$width:$outHeight:force_original_aspect_ratio=increase:flags=lanczos")
                        filters.add("crop=$width:$outHeight")
                    }
                    filters.add("setsar=1")
                    if (options.playbackSpeed != 1f) filters.add("setpts=PTS/" + options.playbackSpeed.coerceIn(0.25f,4f))
                    if (options.fadeInMs > 0L) filters.add("fade=t=in:st=0:d=" + seconds(options.fadeInMs))
                    if (options.fadeOutMs > 0L) {
                        val clipDuration = (endMs - startMs).coerceAtLeast(1L)
                        val fadeDuration = options.fadeOutMs.coerceAtMost(clipDuration)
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
                        val fontFile = File(fontDir, "custom_font.ttf")
                        context.contentResolver.openInputStream(options.fontUri)?.use { src -> fontFile.outputStream().use { dst -> src.copyTo(dst) } }
                            ?: throw IllegalStateException("تعذر قراءة ملف الخط.")
                    }
                    var logoFile: File? = null
                    options.logoUri?.let { uri ->
                        logoFile = File(context.cacheDir, "musa_logo_" + System.nanoTime())
                        context.contentResolver.openInputStream(uri)?.use { src -> logoFile!!.outputStream().use { dst -> src.copyTo(dst) } }
                            ?: throw IllegalStateException("تعذر قراءة ملف الشعار.")
                    }
                    var subtitleFile: File? = null
                    if (options.subtitleUri != null || options.subtitleText.isNotBlank()) {
                        subtitleFile = File(context.cacheDir, "musa_subtitles_" + System.nanoTime() + ".srt")
                        if (options.subtitleUri != null) {
                            context.contentResolver.openInputStream(options.subtitleUri)?.use { src -> subtitleFile!!.outputStream().use { dst -> src.copyTo(dst) } }
                                ?: throw IllegalStateException("تعذر قراءة ملف الترجمة.")
                        } else subtitleFile!!.writeText(options.subtitleText, Charsets.UTF_8)
                        val color = if (options.subtitleColor == "أصفر") "&H0000FFFF" else "&H00FFFFFF"
                        val fontOption = fontDir?.let { ":fontsdir='" + filterPath(it.absolutePath) + "'" }.orEmpty()
                        val fontName = if (fontDir != null) "custom_font" else "Arial"
                        filters.add("subtitles='" + filterPath(subtitleFile!!.absolutePath) + "'" + fontOption + ":force_style='FontName=" + fontName + ",FontSize=" + options.subtitleSize.coerceIn(12,96) + ",PrimaryColour=" + color + ",Outline=1,Shadow=0,Alignment=2,MarginV=28'")
                    }
                    val args = StringBuilder("-y ")
                    if (startMs > 0) args.append("-ss ").append(seconds(startMs)).append(' ')
                    args.append("-i ").append(quote(input.path)).append(' ')
                    if (logoFile != null) args.append("-i ").append(quote(logoFile!!.path)).append(' ')
                    if (endMs < duration * 1000 - 1) args.append("-t ").append(seconds(endMs - startMs)).append(' ')
                    if (logoFile != null) {
                        val logoScale = options.logoScale.coerceIn(0.1f, 5f)
                        val keyFilter = if (options.logoRemoveBackground) "format=rgba,colorkey=0x" + options.logoBackgroundColor.filter { it.isLetterOrDigit() }.take(6) + ":" + options.logoSimilarity.coerceIn(0f,1f) + ":" + options.logoBlend.coerceIn(0f,1f) + "," else ""
                        val graph = "[0:v]" + filters.joinToString(",") + "[base];[1:v]" + keyFilter + "scale=w='iw*min(" + (width * 0.14 * logoScale) + "/iw,1)':h=-1[logo];[base][logo]overlay=x='W-w-24+" + options.logoOffsetX.toInt() + "':y='H-h-24+" + options.logoOffsetY.toInt() + "':format=auto[vout]"
                        args.append("-filter_complex ").append(quote(graph)).append(" -map [vout] -map 0:a? ")
                    } else if (filters.isNotEmpty()) {
                        args.append("-vf ").append(quote(filters.joinToString(","))).append(' ')
                    }
                    args.append("-c:v libsvtav1 -preset 6 -crf ").append(crf).append(" -c:a aac -b:a 192k ")
                    if (options.audioVolume != 1f || options.playbackSpeed != 1f) {
                        val audioFilters = mutableListOf<String>()
                        if (options.playbackSpeed != 1f) audioFilters.add("atempo=" + options.playbackSpeed.coerceIn(0.5f,2f))
                        if (options.audioVolume != 1f) audioFilters.add("volume=" + options.audioVolume.coerceIn(0f,2f))
                        args.append("-af ").append(quote(audioFilters.joinToString(","))).append(' ')
                    }
                    args.append("-movflags +faststart ").append(quote(output.path))
                    val cmd = args.toString()
                    FFmpegKit.executeAsync(cmd, { session ->
                        val ok = ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0
                        if (ok) publishToMovies(output)
                        input.delete(); logoFile?.delete(); subtitleFile?.delete(); fontDir?.deleteRecursively(); running.set(false)
                        complete(Result(ok, if (ok) output else null, if (ok) "اكتمل تصدير AV1 مع التعديلات" else "فشل FFmpeg: " + (session.failStackTrace ?: session.output.orEmpty().takeLast(1600))))
                    }, { }, { stats: Statistics ->
                        progress((stats.time.toFloat() / ((endMs - startMs).coerceAtLeast(1L).toFloat())).coerceIn(0f, 0.99f))
                    })
                }
            } catch (e: Exception) {
                input.delete(); output.delete(); running.set(false)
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
            val cmd = "-y -ss $start -i ${quote(input.path)} -t $length -vf scale=-2:$height:flags=lanczos -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 48k -avoid_negative_ts make_zero ${quote(partFiles[i].path)}"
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
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MusaVideoStudio")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return
            context.contentResolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
        }
    }

    fun cancel() { FFmpegKit.cancel(); running.set(false) }
    private fun seconds(ms: Long) = "%.3f".format(java.util.Locale.US, ms / 1000.0)
    private fun filterPath(path: String) = path.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
    private fun quote(path: String) = "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
