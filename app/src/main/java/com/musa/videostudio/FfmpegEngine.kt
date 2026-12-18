package com.musa.videostudio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Build
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class ExportMode(val label: String, val height: Int?, val crf: Int?) {
    DONGHUA_1080("تصدير مضغوط 1080p للدونغهوا", 1080, 36),
    DONGHUA_720("تصدير مضغوط 720p للدونغهوا", 720, 38),
    ANIME_1080("تصدير مضغوط 1080p للإنمي", 1080, 38),
    ANIME_720("تصدير مضغوط 720p للإنمي", 720, 40),
    CUSTOM("تصدير مضغوط مخصص", null, null),
    PARALLEL_2("ضغط متوازي ثنائي", null, null),
    PARALLEL_3("ضغط متوازي ثلاثي", null, null)
}

/**
 * Runs the bundled Android FFmpeg executable. The executable is produced by
 * scripts/build-ffmpeg-android.sh and contains the official SVT-AV1 encoder.
 */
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
        // Android 10+ blocks execve() from writable app data directories.
        // JNI libraries are extracted by PackageManager into the read-only nativeLibraryDir.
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
        complete: (Boolean, String) -> Unit
    ) {
        cancelRequested = false
        Thread {
            val result = runCatching {
                require(input.isFile && input.length() > 0L) { "ملف الفيديو غير موجود أو فارغ." }
                val exe = binary(context.applicationContext)
                val height = mode.height ?: customHeight
                val crf = mode.crf ?: customCrf
                require(height in 144..4320 && crf in 0..63) { "إعدادات الدقة أو CRF غير صالحة." }
                output.parentFile?.mkdirs()
                if (mode == ExportMode.PARALLEL_2 || mode == ExportMode.PARALLEL_3) {
                    exportParallel(exe, input, output, height, crf, if (mode == ExportMode.PARALLEL_2) 2 else 3, progress)
                } else {
                    val durationMs = probeDuration(exe, input)
                    require(durationMs > 0L) { "مدة الفيديو غير صالحة لقياس تقدم التصدير." }
                    val args = encodeArgs(exe, input, output, height, crf)
                    val code = runWithProgress(args, durationMs, progress)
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

    private fun encodeArgs(exe: File, input: File, output: File, height: Int, crf: Int): List<String> =
        listOf(
            exe.absolutePath, "-y", "-hide_banner", "-i", input.absolutePath,
            "-map", "0:v:0", "-map", "0:a?", "-vf", "scale=-2:$height:flags=lanczos",
            "-c:v", "libsvtav1", "-preset", "6", "-crf", crf.toString(),
            "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-ar", "48000",
            "-movflags", "+faststart", "-progress", "pipe:1", "-nostats", output.absolutePath
        )

    private fun runWithProgress(args: List<String>, durationMs: Long, progress: (Float) -> Unit): Int {
        check(!cancelRequested) { "أُلغي التصدير." }
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        active.add(process)
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (cancelRequested) process.destroyForcibly()
                val timestampUs = when {
                    line.startsWith("out_time_us=") -> line.substringAfter('=').toLongOrNull()
                    line.startsWith("out_time_ms=") -> line.substringAfter('=').toLongOrNull()?.times(1000L)
                    else -> null
                }
                if (timestampUs != null && durationMs > 0L) {
                    val fraction = (timestampUs.toDouble() / (durationMs * 1000.0)).toFloat().coerceIn(0f, 0.99f)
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
                        "-ss", "%.3f".format(java.util.Locale.US, startMs / 1000.0),
                        "-i", input.absolutePath,
                        "-t", "%.3f".format(java.util.Locale.US, (endMs - startMs) / 1000.0),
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
                            if (line.startsWith("out_time_ms=")) {
                                val micros = line.substringAfter('=').toLongOrNull() ?: 0L
                                completed[index] = (micros / 1000L).coerceAtMost(endMs - startMs)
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
            val concatArgs = listOf(
                exe.absolutePath, "-y", "-hide_banner", "-f", "concat", "-safe", "0",
                "-i", list.absolutePath, "-c", "copy", "-movflags", "+faststart",
                output.absolutePath
            )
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
