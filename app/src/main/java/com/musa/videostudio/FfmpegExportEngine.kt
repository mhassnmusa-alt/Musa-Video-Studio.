package com.musa.videostudio

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.Statistics
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Executes real FFmpeg jobs. It refuses AV1 export unless the requested
 * libsvtav1 encoder is present in this exact FFmpeg build.
 */
class FfmpegExportEngine(private val context: Context) {
    data class Profile(val label: String, val height: Int?, val crf: Int?, val parallelParts: Int = 1)
    data class Result(val success: Boolean, val output: File?, val message: String)

    private val running = AtomicBoolean(false)

    fun inspectEncoders(callback: (Boolean, String) -> Unit) {
        FFmpegKit.executeAsync("-hide_banner -encoders") { session ->
            val output = session.output.orEmpty()
            val hasSvt = output.contains("libsvtav1", ignoreCase = true)
            callback(hasSvt, if (hasSvt) "libsvtav1 متوفر" else "هذه الحزمة لا تحتوي libsvtav1؛ لن يتم تشغيل تصدير بديل.")
        }
    }

    fun exportAv1(
        source: Uri,
        profile: Profile,
        customHeight: Int,
        customCrf: Int,
        progress: (Float) -> Unit,
        complete: (Result) -> Unit
    ) {
        if (!running.compareAndSet(false, true)) {
            complete(Result(false, null, "هناك عملية تصدير قيد التنفيذ."))
            return
        }
        val input = File(context.cacheDir, "musa_input_${System.nanoTime()}.mp4")
        val output = File(context.getExternalFilesDir(null), "MusaStudio_${System.currentTimeMillis()}.mp4")
        Thread {
            try {
                context.contentResolver.openInputStream(source)?.use { src ->
                    input.outputStream().use { dst -> src.copyTo(dst) }
                } ?: throw IllegalStateException("تعذر فتح ملف الفيديو.")
                FFmpegKit.executeAsync("-hide_banner -encoders") { probe ->
                    val encoders = probe.output.orEmpty()
                    if (!ReturnCode.isSuccess(probe.returnCode) || !encoders.contains("libsvtav1")) {
                        input.delete()
                        running.set(false)
                        complete(Result(false, null, "مشفّر libsvtav1 غير موجود في المكتبة المضمّنة. لم يبدأ التصدير ولم يُستخدم بديل."))
                        return@executeAsync
                    }
                    val h = profile.height ?: customHeight
                    val crf = profile.crf ?: customCrf
                    if (h !in 144..4320 || crf !in 0..63) {
                        input.delete()
                        running.set(false)
                        complete(Result(false, null, "الدقة يجب أن تكون بين 144 و4320 وCRF بين 0 و63."))
                        return@executeAsync
                    }
                    val command = "-y -i ${quote(input.absolutePath)} -vf scale=-2:$h:flags=lanczos -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 48k -progress pipe:1 ${quote(output.absolutePath)}"
                    FFmpegKit.executeAsync(
                        command,
                        { session ->
                            val ok = ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0
                            input.delete()
                            running.set(false)
                            complete(Result(ok, if (ok) output else null, if (ok) "اكتمل التصدير" else "فشل FFmpeg: ${session.failStackTrace ?: session.output.orEmpty().takeLast(1200)}"))
                        },
                        { },
                        { stats: Statistics ->
                            val durationMs = 0L
                            val t = stats.time.toFloat()
                            if (durationMs > 0) progress((t / durationMs).coerceIn(0f, 0.99f))
                        }
                    )
                }
            } catch (e: Exception) {
                input.delete()
                running.set(false)
                complete(Result(false, null, e.message ?: "حدث خطأ أثناء تجهيز الفيديو."))
            }
        }.start()
    }

    fun cancel() {
        FFmpegKit.cancel()
        running.set(false)
    }

    private fun quote(path: String): String = "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}