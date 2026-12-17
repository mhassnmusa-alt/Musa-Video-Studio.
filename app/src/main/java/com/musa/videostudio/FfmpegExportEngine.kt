package com.musa.videostudio

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.Statistics
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Real FFmpeg runner. It refuses AV1 export unless libsvtav1 is present. */
class FfmpegExportEngine(private val context: Context) {
    data class Profile(val label: String, val height: Int?, val crf: Int?, val parallelParts: Int = 1)
    data class Result(val success: Boolean, val output: File?, val message: String)

    private val running = AtomicBoolean(false)

    fun inspectEncoders(callback: (Boolean, String) -> Unit) {
        Thread {
            val session = FFmpegKit.execute("-hide_banner -encoders")
            val found = ReturnCode.isSuccess(session.returnCode) &&
                session.output.orEmpty().contains("libsvtav1", ignoreCase = true)
            callback(found, if (found) "libsvtav1 متوفر" else "لا تتضمن المكتبة libsvtav1؛ لم يتم تشغيل تصدير بديل.")
        }.start()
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
        Thread {
            val input = File(context.cacheDir, "musa_input_${System.nanoTime()}.mp4")
            val output = File(context.getExternalFilesDir(null), "MusaStudio_${System.currentTimeMillis()}.mp4")
            try {
                context.contentResolver.openInputStream(source)?.use { src ->
                    input.outputStream().use { dst -> src.copyTo(dst) }
                } ?: throw IllegalStateException("تعذر فتح ملف الفيديو.")

                val encoderProbe = FFmpegKit.execute("-hide_banner -encoders")
                val encoders = encoderProbe.output.orEmpty()
                if (!ReturnCode.isSuccess(encoderProbe.returnCode) || !encoders.contains("libsvtav1")) {
                    input.delete()
                    running.set(false)
                    complete(Result(false, null, "مشفّر libsvtav1 غير موجود في المكتبة المضمّنة. لم يبدأ التصدير ولم يُستخدم بديل."))
                    return@Thread
                }

                val durationProbe = FFprobeKit.execute(
                    "-v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 ${quote(input.absolutePath)}"
                )
                val durationSeconds = durationProbe.output.orEmpty().trim().toDoubleOrNull() ?: 0.0
                if (!ReturnCode.isSuccess(durationProbe.returnCode) || durationSeconds <= 0.0) {
                    input.delete()
                    running.set(false)
                    complete(Result(false, null, "تعذرت قراءة مدة الفيديو؛ أُوقف التصدير."))
                    return@Thread
                }

                val height = profile.height ?: customHeight
                val crf = profile.crf ?: customCrf
                if (height !in 144..4320 || crf !in 0..63) {
                    input.delete()
                    running.set(false)
                    complete(Result(false, null, "الدقة يجب أن تكون بين 144 و4320 وCRF بين 0 و63."))
                    return@Thread
                }

                val command = "-y -i ${quote(input.absolutePath)} -vf scale=-2:$height:flags=lanczos -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 48k ${quote(output.absolutePath)}"
                FFmpegKit.executeAsync(
                    command,
                    { session ->
                        val ok = ReturnCode.isSuccess(session.returnCode) && output.exists() && output.length() > 0
                        input.delete()
                        running.set(false)
                        complete(
                            Result(
                                ok,
                                if (ok) output else null,
                                if (ok) "اكتمل التصدير" else "فشل FFmpeg: ${session.failStackTrace ?: session.output.orEmpty().takeLast(1200)}"
                            )
                        )
                    },
                    { },
                    { stats: Statistics ->
                        progress((stats.time.toFloat() / (durationSeconds * 1000f)).coerceIn(0f, 0.99f))
                    }
                )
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

    private fun quote(path: String): String =
        "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
