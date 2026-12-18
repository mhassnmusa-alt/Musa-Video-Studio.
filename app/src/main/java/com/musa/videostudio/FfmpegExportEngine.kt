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
                  progress: (Float) -> Unit, complete: (Result) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            complete(Result(false, null, "هناك عملية تصدير قيد التنفيذ.")); return
        }
        Thread {
            val input = File(context.cacheDir, "musa_input_${System.nanoTime()}.mp4")
            val outputDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val output = File(outputDir, "AllVideo_${System.currentTimeMillis()}.mp4")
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
                if (profile.parallelParts <= 1) {
                    val cmd = "-y -i ${quote(input.path)} -vf scale=-2:$height:flags=lanczos -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 128k -ar 48000 -movflags +faststart ${quote(output.path)}"
                    FFmpegKit.executeAsync(cmd, { session ->
                        val ok = ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0
                        if (ok) publishToMovies(output)
                        input.delete(); running.set(false)
                        complete(Result(ok, if (ok) output else null, if (ok) "اكتمل تصدير AV1" else "فشل FFmpeg: ${session.failStackTrace ?: session.output.orEmpty().takeLast(1200)}"))
                    }, { }, { stats: Statistics ->
                        progress((stats.time.toFloat() / (duration.toFloat() * 1000f)).coerceIn(0f, 0.99f))
                    })
                } else {
                    runParallel(input, output, height, crf, duration, profile.parallelParts, progress, complete)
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
