package com.musa.videostudio

import java.io.File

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
 * Safe placeholder until an Android-compatible FFmpeg/SVT-AV1 runtime is bundled.
 * Never reports a successful export when no encoder is available.
 */
object FfmpegEngine {
    fun checkSvtAv1(done: (Boolean, String) -> Unit) {
        done(false, "محرك AV1 غير مضمّن حالياً. تم تعطيل التصدير مؤقتاً لتجنب إنتاج ملف غير صالح.")
    }

    fun export(
        input: File,
        output: File,
        mode: ExportMode,
        customHeight: Int,
        customCrf: Int,
        progress: (Long) -> Unit,
        complete: (Boolean, String) -> Unit
    ) {
        complete(false, "لا يمكن التصدير قبل إضافة محرك FFmpeg/SVT-AV1 متوافق مع Android.")
    }

    fun cancel() = Unit
}
