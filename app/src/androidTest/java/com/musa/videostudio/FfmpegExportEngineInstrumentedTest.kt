package com.musa.videostudio

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class FfmpegExportEngineInstrumentedTest {

    @Test
    fun svtAv1ExportsAndParallelMergesProducePlayableAv1Files() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.cacheDir, "svt_av1_instrumentation_input.mp4")
        val generated = FFmpegKit.execute(
            "-y -f lavfi -i testsrc2=size=640x360:rate=24 " +
                "-f lavfi -i sine=frequency=1000:sample_rate=48000 -t 6 " +
                "-c:v mpeg4 -q:v 5 -c:a aac -b:a 64k ${input.absolutePath}"
        )
        assertTrue("Could not create test video: ${generated.getOutput()}", ReturnCode.isSuccess(generated.getReturnCode()))
        assertTrue("Test input file is missing", input.exists() && input.length() > 0L)

        val engine = FfmpegExportEngine(context)
        val outputs = mutableListOf<File>()
        try {
            for (parts in listOf(1, 2, 3)) {
                val latch = CountDownLatch(1)
                val resultRef = AtomicReference<FfmpegExportEngine.Result?>()
                engine.exportAv1(
                    Uri.fromFile(input),
                    FfmpegExportEngine.Profile("CI SVT-AV1", 180, 40, parts),
                    180,
                    40,
                    progress = {},
                    complete = { resultRef.set(it); latch.countDown() }
                )
                assertTrue("Export timed out for parallelParts=$parts", latch.await(12, TimeUnit.MINUTES))
                val result = resultRef.get()
                assertNotNull("No result for parallelParts=$parts", result)
                assertTrue("Export failed for parallelParts=$parts: ${result?.message}", result!!.success)
                val output = result.output
                assertNotNull("No output file for parallelParts=$parts", output)
                assertTrue("Output file missing for parallelParts=$parts", output!!.exists() && output.length() > 0L)
                val probe = FFprobeKit.execute(
                    "-v error -select_streams v:0 -show_entries stream=codec_name -of default=noprint_wrappers=1:nokey=1 ${output.absolutePath}"
                )
                assertTrue("ffprobe failed: ${probe.getOutput()}", ReturnCode.isSuccess(probe.getReturnCode()))
                assertEquals("av1", probe.getOutput().trim().lowercase())
                outputs.add(output)
            }
        } finally {
            outputs.forEach { it.delete() }
            input.delete()
        }
    }
}
