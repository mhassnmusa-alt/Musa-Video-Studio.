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

/** All media processing runs inside this APK through its bundled native FFmpeg library. */
class StudioRenderEngine(private val context: Context) {
    private val busy = AtomicBoolean(false)
    data class RenderResult(val success: Boolean, val savedUri: Uri?, val message: String)

    fun render(project: StudioProject, progress: (Float) -> Unit, finished: (RenderResult) -> Unit) {
        if (!busy.compareAndSet(false, true)) {
            finished(RenderResult(false, null, "يوجد تصدير قيد التنفيذ"))
            return
        }
        Thread {
            val work = File(context.cacheDir, "studio_render_${System.nanoTime()}").apply { mkdirs() }
            val output = File(work, "render.mp4")
            try {
                val encoderProbe = FFmpegKit.execute("-hide_banner -encoders")
                if (!ReturnCode.isSuccess(encoderProbe.returnCode) || !encoderProbe.output.orEmpty().contains("libsvtav1", true)) {
                    throw IllegalStateException("مشفّر libsvtav1 غير متوفر في المكتبة المضمّنة؛ لم يتم استخدام بديل.")
                }
                val sourceUri = project.sourceUri?.let(Uri::parse)
                    ?: throw IllegalArgumentException("لم يتم اختيار فيديو للمشروع")
                val video = copyUri(sourceUri, File(work, "source_video"))
                val watermark = if (project.watermark.enabled) {
                    project.watermark.imageUri?.let { copyUri(Uri.parse(it), File(work, "watermark_image")) }
                } else null
                val replacementAudio = project.audio.replacementAudioUri?.let {
                    copyUri(Uri.parse(it), File(work, "replacement_audio"))
                }
                val assFile = if (project.subtitles.enabled && project.subtitles.content.isNotBlank()) {
                    File(work, "captions.ass").also {
                        it.writeText(StudioSubtitleWriter.toAss(project.subtitles), Charsets.UTF_8)
                    }
                } else null

                val probe = FFprobeKit.execute("-v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 ${quote(video.path)}")
                val duration = probe.output.orEmpty().trim().toDoubleOrNull()
                    ?: throw IllegalStateException("تعذرت قراءة مدة الفيديو")
                val command = StudioRenderCommandBuilder.build(
                    project,
                    StudioRenderCommandBuilder.Inputs(
                        videoPath = video.path,
                        watermarkPath = watermark?.path,
                        replacementAudioPath = replacementAudio?.path,
                        subtitleAssPath = assFile?.path
                    ),
                    output.path
                )
                FFmpegKit.executeAsync(command, { result ->
                    val encoded = ReturnCode.isSuccess(result.returnCode) && output.exists() && output.length() > 0L
                    val uri = if (encoded) publish(output) else null
                    work.deleteRecursively()
                    busy.set(false)
                    finished(RenderResult(encoded && uri != null, uri, when {
                        encoded && uri != null -> "اكتمل التصدير وحُفظ في Movies/MusaVideoStudio"
                        encoded -> "تم الترميز لكن تعذر حفظ الملف في مكتبة الفيديو"
                        else -> "فشل التصدير: ${result.failStackTrace ?: result.output.orEmpty().takeLast(1000)}"
                    }))
                }, { }, { stats: Statistics ->
                    progress((stats.time.toDouble() / (duration * 1000.0)).toFloat().coerceIn(0f, 0.99f))
                })
            } catch (error: Exception) {
                work.deleteRecursively()
                busy.set(false)
                finished(RenderResult(false, null, error.message ?: "تعذر بدء التصدير"))
            }
        }.start()
    }

    fun cancel() {
        FFmpegKit.cancel()
        busy.set(false)
    }

    private fun copyUri(uri: Uri, destination: File): File {
        context.contentResolver.openInputStream(uri)?.use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalArgumentException("تعذر فتح أحد ملفات المشروع")
        if (!destination.exists() || destination.length() == 0L) {
            throw IllegalStateException("أحد ملفات المشروع فارغ")
        }
        return destination
    }

    private fun publish(file: File): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "MusaStudio_${System.currentTimeMillis()}.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MusaVideoStudio")
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                file.inputStream().use { input -> input.copyTo(stream) }
            } ?: throw IllegalStateException("تعذر فتح ملف الحفظ")
            uri
        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            null
        }
    }

    private fun quote(path: String) = "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
