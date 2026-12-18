package com.musa.videostudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import kotlin.math.sqrt

/** Removes a near-uniform background connected to the image border. */
object LogoBackgroundRemover {
    fun removeSolidEdgeBackground(input: File, output: File, tolerance: Int = 46, feather: Int = 34): File {
        require(input.exists()) { "ملف الشعار غير موجود" }
        val decoded = BitmapFactory.decodeFile(input.absolutePath) ?: error("صيغة الصورة غير مدعومة")
        val bitmap = decoded.copy(Bitmap.Config.ARGB_8888, true)
        decoded.recycle()
        val w = bitmap.width
        val h = bitmap.height
        require(w > 0 && h > 0 && w.toLong() * h.toLong() <= 24_000_000L) { "أبعاد الصورة كبيرة جداً للمعالجة الآمنة" }
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val corners = intArrayOf(pixels[0], pixels[w - 1], pixels[(h - 1) * w], pixels[h * w - 1])
        val bg = intArrayOf(
            corners.map { (it ushr 16) and 255 }.average().toInt(),
            corners.map { (it ushr 8) and 255 }.average().toInt(),
            corners.map { it and 255 }.average().toInt()
        )
        val seen = BooleanArray(w * h)
        val queue = ArrayDeque<Int>()
        fun distance(c: Int): Double {
            val r = ((c ushr 16) and 255) - bg[0]
            val g = ((c ushr 8) and 255) - bg[1]
            val b = (c and 255) - bg[2]
            return sqrt((r*r + g*g + b*b).toDouble())
        }
        fun add(i: Int) {
            if (i !in pixels.indices || seen[i] || distance(pixels[i]) > tolerance + feather) return
            seen[i] = true
            queue.addLast(i)
        }
        for (x in 0 until w) { add(x); add((h - 1) * w + x) }
        for (y in 0 until h) { add(y * w); add(y * w + w - 1) }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % w
            if (x > 0) add(i - 1)
            if (x < w - 1) add(i + 1)
            if (i >= w) add(i - w)
            if (i < pixels.size - w) add(i + w)
        }
        for (i in pixels.indices) if (seen[i]) {
            val d = distance(pixels[i]).toInt()
            val alpha = if (d <= tolerance) 0 else (((d - tolerance).toFloat() / feather.coerceAtLeast(1)) * 255f).toInt().coerceIn(0, 255)
            pixels[i] = (pixels[i] and 0x00FFFFFF) or (alpha shl 24)
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        output.parentFile?.mkdirs()
        FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return output
    }
}
