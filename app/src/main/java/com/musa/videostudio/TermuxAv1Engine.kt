package com.musa.videostudio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.util.Locale

data class Av1ExportProfile(
    val label: String,
    val height: Int,
    val crf: Int,
    val parallelParts: Int = 1
)

data class PreparedExport(
    val inputPath: String,
    val outputPath: String,
    val progressPath: String,
    val exitPath: String,
    val logPath: String
)

object TermuxAv1Engine {
    private const val RELATIVE_DIR = "Movies/MusaVideoStudio"

    fun prepare(context: Context, source: Uri, profile: Av1ExportProfile): PreparedExport {
        val resolver = context.contentResolver
        val inputName = "input_${System.currentTimeMillis()}.mp4"
        val outputName = "MusaStudio_${profile.height}p_crf${profile.crf}_${System.currentTimeMillis()}.mp4"
        val input = createMediaFile(context, inputName, "video/mp4")
        resolver.openOutputStream(input.first, "w").use { out ->
            requireNotNull(out) { "تعذر إنشاء ملف الإدخال في مجلد Movies" }
            resolver.openInputStream(source).use { ins ->
                requireNotNull(ins) { "تعذر قراءة الفيديو الأصلي" }.copyTo(out)
            }
        }
        val root = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio")
        val output = createMediaFile(context, outputName, "video/mp4")
        val progress = createMediaFile(context, "progress.txt", "text/plain")
        val exit = createMediaFile(context, "exit.txt", "text/plain")
        val log = createMediaFile(context, "ffmpeg-log.txt", "text/plain")
        return PreparedExport(
            input.second,
            output.second,
            File(root, "progress.txt").absolutePath,
            File(root, "exit.txt").absolutePath,
            File(root, "ffmpeg-log.txt").absolutePath
        )
    }

    fun launch(context: Context, prepared: PreparedExport, profile: Av1ExportProfile) {
        val q = ::shellQuote
        val ffmpeg = "${'$'}PREFIX/bin/ffmpeg"
        val ffprobe = "${'$'}PREFIX/bin/ffprobe"
        val durationProbe = "${ffprobe} -v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 ${q(prepared.inputPath)}"
        val common = "-c:v libsvtav1 -preset 6 -crf ${profile.crf} -c:a aac -b:a 48k"
        val filter = "-vf scale=-2:${profile.height}:flags=lanczos"
        val script = buildString {
            append("set +e; ")
            append("mkdir -p ${q(File(prepared.outputPath).parent!!)}; ")
            append("rm -f ${q(prepared.progressPath)} ${q(prepared.exitPath)}; ")
            append("if ! ${q(ffmpeg)} -hide_banner -encoders 2>/dev/null | grep -q libsvtav1; then echo 'NO_SVT_AV1' > ${q(prepared.exitPath)}; exit 2; fi; ")
            append("DUR=$(${durationProbe}); ")
            if (profile.parallelParts == 1) {
                append("${q(ffmpeg)} -hide_banner -y -i ${q(prepared.inputPath)} $filter $common -progress ${q(prepared.progressPath)} -nostats ${q(prepared.outputPath)} > ${q(prepared.logPath)} 2>&1; RC=${'$'}?; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            } else {
                val n = profile.parallelParts
                append("DURMS=$(awk -v d=${'$'}DUR 'BEGIN{printf \"%d\",d*1000000}'); PART=$(awk -v d=${'$'}DUR -v n=$n 'BEGIN{printf \"%.6f\",d/n}'); ")
                append("PIDS=''; ")
                for (i in 0 until n) {
                    val startVar = "start_$i"
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    val prog = prepared.progressPath + "_$i"
                    append("start_$i=$(awk -v p=${'
                }
                append("while true; do DONE=0; SUM=0; ")
                for (i in 0 until n) {
                    val prog = prepared.progressPath + "_$i"
                    append("if [ -f ${q(prog)} ]; then V=$(grep '^out_time_ms=' ${q(prog)} | tail -1 | cut -d= -f2); SUM=$(awk -v s=${'$'}SUM -v v=${'$'}{V:-0} 'BEGIN{print s+v}'); fi; ")
                }
                append("PCT=$(awk -v s=${'$'}SUM -v d=${'$'}DURMS 'BEGIN{if(d>0)printf \"%d\",s/d*100/n;else print 0}'); echo ${'$'}PCT > ${q(prepared.progressPath)}; ")
                append("ALIVE=0; for PID in ${'$'}PIDS; do kill -0 ${'$'}PID 2>/dev/null && ALIVE=1; done; [ ${'$'}ALIVE -eq 0 ] && break; sleep 1; done; ")
                append("RC=0; for PID in ${'$'}PIDS; do wait ${'$'}PID || RC=1; done; ")
                val concat = prepared.outputPath.removeSuffix(".mp4") + "_concat.txt"
                append(": > ${q(concat)}; ")
                for (i in 0 until n) {
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    append("echo \"file '${'$'}{").append(q(part)).append("}'\" >> ${q(concat)}; ")
                }
                append("if [ ${'$'}RC -eq 0 ]; then ${q(ffmpeg)} -hide_banner -y -f concat -safe 0 -i ${q(concat)} -c copy ${q(prepared.outputPath)} >> ${q(prepared.logPath)} 2>&1 || RC=1; fi; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/storage/emulated/0/Movies/MusaVideoStudio")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
    }

    fun progress(prepared: PreparedExport, durationMs: Long): Float {
        val f = File(prepared.progressPath)
        if (!f.exists()) return 0f
        val value = f.readText().trim().toFloatOrNull() ?: run {
            val text = f.readText()
            val micros = Regex("out_time_ms=(\\d+)").findAll(text).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return 0f
            if (durationMs <= 0L) return 0f
            return (micros.toFloat() / (durationMs * 1000f)).coerceIn(0f, 0.99f)
        }
        return value.coerceIn(0f, 99f) / 100f
    }

    fun exitCode(prepared: PreparedExport): String? =
        File(prepared.exitPath).takeIf { it.exists() }?.readText()?.trim()

    private fun createMediaFile(context: Context, name: String, mime: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "تعذر إنشاء الملف $name" }
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio/$name").absolutePath
        return uri to path
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
}PART -v i=$i 'BEGIN{printf \"%.6f\",p*i}'); ${q(ffmpeg)} -hide_banner -y -ss ${'
                }
                append("while true; do DONE=0; SUM=0; ")
                for (i in 0 until n) {
                    val prog = prepared.progressPath + "_$i"
                    append("if [ -f ${q(prog)} ]; then V=$(grep '^out_time_ms=' ${q(prog)} | tail -1 | cut -d= -f2); SUM=$(awk -v s=${'$'}SUM -v v=${'$'}{V:-0} 'BEGIN{print s+v}'); fi; ")
                }
                append("PCT=$(awk -v s=${'$'}SUM -v d=${'$'}DURMS 'BEGIN{if(d>0)printf \"%d\",s/d*100/n;else print 0}'); echo ${'$'}PCT > ${q(prepared.progressPath)}; ")
                append("ALIVE=0; for PID in ${'$'}PIDS; do kill -0 ${'$'}PID 2>/dev/null && ALIVE=1; done; [ ${'$'}ALIVE -eq 0 ] && break; sleep 1; done; ")
                append("RC=0; for PID in ${'$'}PIDS; do wait ${'$'}PID || RC=1; done; ")
                val concat = prepared.outputPath.removeSuffix(".mp4") + "_concat.txt"
                append(": > ${q(concat)}; ")
                for (i in 0 until n) {
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    append("echo \"file '${'$'}{").append(q(part)).append("}'\" >> ${q(concat)}; ")
                }
                append("if [ ${'$'}RC -eq 0 ]; then ${q(ffmpeg)} -hide_banner -y -f concat -safe 0 -i ${q(concat)} -c copy ${q(prepared.outputPath)} >> ${q(prepared.logPath)} 2>&1 || RC=1; fi; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/storage/emulated/0/Movies/MusaVideoStudio")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
    }

    fun progress(prepared: PreparedExport, durationMs: Long): Float {
        val f = File(prepared.progressPath)
        if (!f.exists()) return 0f
        val value = f.readText().trim().toFloatOrNull() ?: run {
            val text = f.readText()
            val micros = Regex("out_time_ms=(\\d+)").findAll(text).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return 0f
            if (durationMs <= 0L) return 0f
            return (micros.toFloat() / (durationMs * 1000f)).coerceIn(0f, 0.99f)
        }
        return value.coerceIn(0f, 99f) / 100f
    }

    fun exitCode(prepared: PreparedExport): String? =
        File(prepared.exitPath).takeIf { it.exists() }?.readText()?.trim()

    private fun createMediaFile(context: Context, name: String, mime: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "تعذر إنشاء الملف $name" }
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio/$name").absolutePath
        return uri to path
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
}start_$i -i ${q(prepared.inputPath)} -t ${'
                }
                append("while true; do DONE=0; SUM=0; ")
                for (i in 0 until n) {
                    val prog = prepared.progressPath + "_$i"
                    append("if [ -f ${q(prog)} ]; then V=$(grep '^out_time_ms=' ${q(prog)} | tail -1 | cut -d= -f2); SUM=$(awk -v s=${'$'}SUM -v v=${'$'}{V:-0} 'BEGIN{print s+v}'); fi; ")
                }
                append("PCT=$(awk -v s=${'$'}SUM -v d=${'$'}DURMS 'BEGIN{if(d>0)printf \"%d\",s/d*100/n;else print 0}'); echo ${'$'}PCT > ${q(prepared.progressPath)}; ")
                append("ALIVE=0; for PID in ${'$'}PIDS; do kill -0 ${'$'}PID 2>/dev/null && ALIVE=1; done; [ ${'$'}ALIVE -eq 0 ] && break; sleep 1; done; ")
                append("RC=0; for PID in ${'$'}PIDS; do wait ${'$'}PID || RC=1; done; ")
                val concat = prepared.outputPath.removeSuffix(".mp4") + "_concat.txt"
                append(": > ${q(concat)}; ")
                for (i in 0 until n) {
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    append("echo \"file '${'$'}{").append(q(part)).append("}'\" >> ${q(concat)}; ")
                }
                append("if [ ${'$'}RC -eq 0 ]; then ${q(ffmpeg)} -hide_banner -y -f concat -safe 0 -i ${q(concat)} -c copy ${q(prepared.outputPath)} >> ${q(prepared.logPath)} 2>&1 || RC=1; fi; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/storage/emulated/0/Movies/MusaVideoStudio")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
    }

    fun progress(prepared: PreparedExport, durationMs: Long): Float {
        val f = File(prepared.progressPath)
        if (!f.exists()) return 0f
        val value = f.readText().trim().toFloatOrNull() ?: run {
            val text = f.readText()
            val micros = Regex("out_time_ms=(\\d+)").findAll(text).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return 0f
            if (durationMs <= 0L) return 0f
            return (micros.toFloat() / (durationMs * 1000f)).coerceIn(0f, 0.99f)
        }
        return value.coerceIn(0f, 99f) / 100f
    }

    fun exitCode(prepared: PreparedExport): String? =
        File(prepared.exitPath).takeIf { it.exists() }?.readText()?.trim()

    private fun createMediaFile(context: Context, name: String, mime: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "تعذر إنشاء الملف $name" }
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio/$name").absolutePath
        return uri to path
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
}PART $filter $common -progress ${q(prog)} -nostats ${q(part)} > ${q(prepared.logPath + "_$i")} 2>&1 & PIDS=\"${'
                }
                append("while true; do DONE=0; SUM=0; ")
                for (i in 0 until n) {
                    val prog = prepared.progressPath + "_$i"
                    append("if [ -f ${q(prog)} ]; then V=$(grep '^out_time_ms=' ${q(prog)} | tail -1 | cut -d= -f2); SUM=$(awk -v s=${'$'}SUM -v v=${'$'}{V:-0} 'BEGIN{print s+v}'); fi; ")
                }
                append("PCT=$(awk -v s=${'$'}SUM -v d=${'$'}DURMS 'BEGIN{if(d>0)printf \"%d\",s/d*100/n;else print 0}'); echo ${'$'}PCT > ${q(prepared.progressPath)}; ")
                append("ALIVE=0; for PID in ${'$'}PIDS; do kill -0 ${'$'}PID 2>/dev/null && ALIVE=1; done; [ ${'$'}ALIVE -eq 0 ] && break; sleep 1; done; ")
                append("RC=0; for PID in ${'$'}PIDS; do wait ${'$'}PID || RC=1; done; ")
                val concat = prepared.outputPath.removeSuffix(".mp4") + "_concat.txt"
                append(": > ${q(concat)}; ")
                for (i in 0 until n) {
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    append("echo \"file '${'$'}{").append(q(part)).append("}'\" >> ${q(concat)}; ")
                }
                append("if [ ${'$'}RC -eq 0 ]; then ${q(ffmpeg)} -hide_banner -y -f concat -safe 0 -i ${q(concat)} -c copy ${q(prepared.outputPath)} >> ${q(prepared.logPath)} 2>&1 || RC=1; fi; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/storage/emulated/0/Movies/MusaVideoStudio")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
    }

    fun progress(prepared: PreparedExport, durationMs: Long): Float {
        val f = File(prepared.progressPath)
        if (!f.exists()) return 0f
        val value = f.readText().trim().toFloatOrNull() ?: run {
            val text = f.readText()
            val micros = Regex("out_time_ms=(\\d+)").findAll(text).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return 0f
            if (durationMs <= 0L) return 0f
            return (micros.toFloat() / (durationMs * 1000f)).coerceIn(0f, 0.99f)
        }
        return value.coerceIn(0f, 99f) / 100f
    }

    fun exitCode(prepared: PreparedExport): String? =
        File(prepared.exitPath).takeIf { it.exists() }?.readText()?.trim()

    private fun createMediaFile(context: Context, name: String, mime: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "تعذر إنشاء الملف $name" }
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio/$name").absolutePath
        return uri to path
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
}PIDS ${'
                }
                append("while true; do DONE=0; SUM=0; ")
                for (i in 0 until n) {
                    val prog = prepared.progressPath + "_$i"
                    append("if [ -f ${q(prog)} ]; then V=$(grep '^out_time_ms=' ${q(prog)} | tail -1 | cut -d= -f2); SUM=$(awk -v s=${'$'}SUM -v v=${'$'}{V:-0} 'BEGIN{print s+v}'); fi; ")
                }
                append("PCT=$(awk -v s=${'$'}SUM -v d=${'$'}DURMS 'BEGIN{if(d>0)printf \"%d\",s/d*100/n;else print 0}'); echo ${'$'}PCT > ${q(prepared.progressPath)}; ")
                append("ALIVE=0; for PID in ${'$'}PIDS; do kill -0 ${'$'}PID 2>/dev/null && ALIVE=1; done; [ ${'$'}ALIVE -eq 0 ] && break; sleep 1; done; ")
                append("RC=0; for PID in ${'$'}PIDS; do wait ${'$'}PID || RC=1; done; ")
                val concat = prepared.outputPath.removeSuffix(".mp4") + "_concat.txt"
                append(": > ${q(concat)}; ")
                for (i in 0 until n) {
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    append("echo \"file '${'$'}{").append(q(part)).append("}'\" >> ${q(concat)}; ")
                }
                append("if [ ${'$'}RC -eq 0 ]; then ${q(ffmpeg)} -hide_banner -y -f concat -safe 0 -i ${q(concat)} -c copy ${q(prepared.outputPath)} >> ${q(prepared.logPath)} 2>&1 || RC=1; fi; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/storage/emulated/0/Movies/MusaVideoStudio")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
    }

    fun progress(prepared: PreparedExport, durationMs: Long): Float {
        val f = File(prepared.progressPath)
        if (!f.exists()) return 0f
        val value = f.readText().trim().toFloatOrNull() ?: run {
            val text = f.readText()
            val micros = Regex("out_time_ms=(\\d+)").findAll(text).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return 0f
            if (durationMs <= 0L) return 0f
            return (micros.toFloat() / (durationMs * 1000f)).coerceIn(0f, 0.99f)
        }
        return value.coerceIn(0f, 99f) / 100f
    }

    fun exitCode(prepared: PreparedExport): String? =
        File(prepared.exitPath).takeIf { it.exists() }?.readText()?.trim()

    private fun createMediaFile(context: Context, name: String, mime: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "تعذر إنشاء الملف $name" }
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio/$name").absolutePath
        return uri to path
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
}!\"; ")
                }
                append("while true; do DONE=0; SUM=0; ")
                for (i in 0 until n) {
                    val prog = prepared.progressPath + "_$i"
                    append("if [ -f ${q(prog)} ]; then V=$(grep '^out_time_ms=' ${q(prog)} | tail -1 | cut -d= -f2); SUM=$(awk -v s=${'$'}SUM -v v=${'$'}{V:-0} 'BEGIN{print s+v}'); fi; ")
                }
                append("PCT=$(awk -v s=${'$'}SUM -v d=${'$'}DURMS 'BEGIN{if(d>0)printf \"%d\",s/d*100/n;else print 0}'); echo ${'$'}PCT > ${q(prepared.progressPath)}; ")
                append("ALIVE=0; for PID in ${'$'}PIDS; do kill -0 ${'$'}PID 2>/dev/null && ALIVE=1; done; [ ${'$'}ALIVE -eq 0 ] && break; sleep 1; done; ")
                append("RC=0; for PID in ${'$'}PIDS; do wait ${'$'}PID || RC=1; done; ")
                val concat = prepared.outputPath.removeSuffix(".mp4") + "_concat.txt"
                append(": > ${q(concat)}; ")
                for (i in 0 until n) {
                    val part = prepared.outputPath.removeSuffix(".mp4") + "_part$i.mp4"
                    append("echo \"file '${'$'}{").append(q(part)).append("}'\" >> ${q(concat)}; ")
                }
                append("if [ ${'$'}RC -eq 0 ]; then ${q(ffmpeg)} -hide_banner -y -f concat -safe 0 -i ${q(concat)} -c copy ${q(prepared.outputPath)} >> ${q(prepared.logPath)} 2>&1 || RC=1; fi; ")
                append("echo ${'$'}RC > ${q(prepared.exitPath)}")
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/storage/emulated/0/Movies/MusaVideoStudio")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        }
        context.startService(intent)
    }

    fun progress(prepared: PreparedExport, durationMs: Long): Float {
        val f = File(prepared.progressPath)
        if (!f.exists()) return 0f
        val value = f.readText().trim().toFloatOrNull() ?: run {
            val text = f.readText()
            val micros = Regex("out_time_ms=(\\d+)").findAll(text).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return 0f
            if (durationMs <= 0L) return 0f
            return (micros.toFloat() / (durationMs * 1000f)).coerceIn(0f, 0.99f)
        }
        return value.coerceIn(0f, 99f) / 100f
    }

    fun exitCode(prepared: PreparedExport): String? =
        File(prepared.exitPath).takeIf { it.exists() }?.readText()?.trim()

    private fun createMediaFile(context: Context, name: String, mime: String): Pair<Uri, String> {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = requireNotNull(context.contentResolver.insert(collection, values)) { "تعذر إنشاء الملف $name" }
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "MusaVideoStudio/$name").absolutePath
        return uri to path
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
