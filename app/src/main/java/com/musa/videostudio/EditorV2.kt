package com.musa.videostudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class StudioCue(val startMs: Long, val endMs: Long, val text: String)
private data class StudioPreset(val title: String, val height: Int?, val crf: Int?, val parallel: Int = 1)

private val studioPresets = listOf(
    StudioPreset("تصدير مضغوط 1080p للدونغهوا", 1080, 36),
    StudioPreset("تصدير مضغوط 720p للدونغهوا", 720, 38),
    StudioPreset("تصدير مضغوط 1080p للإنمي", 1080, 38),
    StudioPreset("تصدير مضغوط 720p للإنمي", 720, 40),
    StudioPreset("تصدير مضغوط مخصص", null, null),
    StudioPreset("تصدير بضغط متوازي ثنائي", null, null, 2),
    StudioPreset("ضغط متوازي ثلاثي", null, null, 3)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusaStudioV2App() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("musa_studio_v2", 0) }
    var projectNames by remember { mutableStateOf(prefs.getStringSet("projects", setOf("مشروعي الأول"))!!.toList()) }
    var projectName by remember { mutableStateOf("مشروعي الأول") }
    var inEditor by remember { mutableStateOf(false) }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var subtitleUri by remember { mutableStateOf<Uri?>(null) }
    var fontUri by remember { mutableStateOf<Uri?>(null) }
    var fontFamily by remember { mutableStateOf("") }
    var logoUri by remember { mutableStateOf<Uri?>(null) }
    var subtitleText by remember { mutableStateOf("") }
    var subtitleDraft by remember { mutableStateOf("") }
    var subtitleSize by remember { mutableFloatStateOf(22f) }
    var subtitleColor by remember { mutableStateOf("أبيض") }
    var subtitleAlignment by remember { mutableIntStateOf(2) }
    var subtitleMarginV by remember { mutableIntStateOf(36) }
    var subtitleBackground by remember { mutableStateOf(false) }
    var subtitleBackgroundOpacity by remember { mutableFloatStateOf(0.65f) }
    var subtitleOutline by remember { mutableFloatStateOf(2f) }
    var subtitleBold by remember { mutableStateOf(false) }
    var subtitleItalic by remember { mutableStateOf(false) }
    var subtitleOffsetX by remember { mutableFloatStateOf(0f) }
    var subtitleOffsetY by remember { mutableFloatStateOf(0f) }
    var aspect by remember { mutableStateOf("أصلي") }
    var tool by remember { mutableStateOf("قص") }
    var status by remember { mutableStateOf("أنشئ مشروعاً ثم استورد فيديو للبدء") }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var trimStart by remember { mutableLongStateOf(0L) }
    var trimEnd by remember { mutableLongStateOf(0L) }
    var selectionStartMs by remember { mutableLongStateOf(-1L) }
    var selectionEndMs by remember { mutableLongStateOf(-1L) }
    var removeStartMs by remember { mutableLongStateOf(0L) }
    var removeEndMs by remember { mutableLongStateOf(0L) }
    var splitPoints by remember { mutableStateOf(listOf<Long>()) }
    var showExport by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(studioPresets[1]) }
    var customHeight by remember { mutableStateOf("1080") }
    var customCrf by remember { mutableStateOf("36") }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    val exportScope = rememberCoroutineScope()
    val ffmpegEngine = remember { FfmpegExportEngine(context) }
    var exportBusy by remember { mutableStateOf(false) }
    var fullscreenPreview by remember { mutableStateOf(false) }
    var previewZoom by remember { mutableFloatStateOf(1f) }
    var previewOffsetX by remember { mutableFloatStateOf(0f) }
    var previewOffsetY by remember { mutableFloatStateOf(0f) }
    var logoScale by remember { mutableFloatStateOf(1f) }
    var logoOpacity by remember { mutableFloatStateOf(1f) }
    var logoOffsetX by remember { mutableFloatStateOf(0f) }
    var logoOffsetY by remember { mutableFloatStateOf(0f) }
    var audioVolume by remember { mutableFloatStateOf(1f) }
    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var musicVolume by remember { mutableFloatStateOf(0.7f) }
    var overlayVideoUri by remember { mutableStateOf<Uri?>(null) }
    var overlayScale by remember { mutableFloatStateOf(0.35f) }
    var overlayOpacity by remember { mutableFloatStateOf(0.85f) }
    var overlayOffsetX by remember { mutableFloatStateOf(0f) }
    var overlayOffsetY by remember { mutableFloatStateOf(0f) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var blur by remember { mutableFloatStateOf(0f) }
    var sharpen by remember { mutableFloatStateOf(0f) }
    var sepia by remember { mutableStateOf(false) }
    var logoRemoveBackground by remember { mutableStateOf(false) }
    var logoBackgroundColor by remember { mutableStateOf("FFFFFF") }
    var logoSimilarity by remember { mutableFloatStateOf(0.18f) }
    var logoBlend by remember { mutableFloatStateOf(0.08f) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var fadeInMs by remember { mutableFloatStateOf(0f) }
    var fadeOutMs by remember { mutableFloatStateOf(0f) }
    var showFrameGuides by remember { mutableStateOf(true) }
    var cropLeft by remember { mutableFloatStateOf(0f) }
    var cropTop by remember { mutableFloatStateOf(0f) }
    var cropWidth by remember { mutableFloatStateOf(1f) }
    var cropHeight by remember { mutableFloatStateOf(1f) }
    var cropApplied by remember { mutableStateOf(false) }
    var applyFontToAll by remember { mutableStateOf(false) }
    var filmstripFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }

    val exoPlayer = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(exoPlayer) { onDispose { exoPlayer.release() } }
    val overlayPlayer = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(overlayPlayer) { onDispose { overlayPlayer.release() } }
    LaunchedEffect(overlayVideoUri) {
        if (overlayVideoUri != null) {
            overlayPlayer.setMediaItem(MediaItem.fromUri(overlayVideoUri!!))
            overlayPlayer.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            overlayPlayer.volume = 0f
            overlayPlayer.prepare()
            overlayPlayer.playWhenReady = true
        } else {
            overlayPlayer.pause()
            overlayPlayer.clearMediaItems()
        }
    }

    LaunchedEffect(videoUri, durationMs) {
        val source = videoUri ?: return@LaunchedEffect
        if (durationMs <= 0L) return@LaunchedEffect
        val frames = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, source)
                val secondsCount = ((durationMs + 999L) / 1000L).toInt().coerceIn(1, 7200)
                buildList {
                    for (second in 0 until secondsCount) {
                        val atUs = second.toLong() * 1_000_000L
                        val frame = retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        if (frame != null) {
                            val scale = minOf(1f, 96f / maxOf(frame.width, frame.height).toFloat())
                            add(if (scale < 1f) Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true) else frame)
                        }
                    }
                }
            } catch (_: Exception) { emptyList() } finally { runCatching { retriever.release() } }
        }
        filmstripFrames = frames
    }

    fun resetProject() {
        exoPlayer.clearMediaItems()
        videoUri = null; subtitleUri = null; fontUri = null; logoUri = null; musicUri = null; overlayVideoUri = null
        fontFamily = ""
        subtitleText = ""; subtitleDraft = ""; subtitleSize = 22f; subtitleColor = "أبيض"
        subtitleAlignment = 2; subtitleMarginV = 36; subtitleBackground = false
        subtitleBackgroundOpacity = 0.65f; subtitleOutline = 2f; subtitleBold = false; subtitleItalic = false
        subtitleOffsetX = 0f; subtitleOffsetY = 0f
        durationMs = 0L; positionMs = 0L; trimStart = 0L; trimEnd = 0L; selectionStartMs = -1L; selectionEndMs = -1L; removeStartMs = 0L; removeEndMs = 0L; splitPoints = emptyList()
        aspect = "أصلي"; previewZoom = 1f; previewOffsetX = 0f; previewOffsetY = 0f
        logoScale = 1f; logoOpacity = 1f; logoOffsetX = 0f; logoOffsetY = 0f; logoRemoveBackground = false
        logoBackgroundColor = "FFFFFF"; logoSimilarity = 0.18f; logoBlend = 0.08f
        audioVolume = 1f; musicVolume = 0.7f; overlayScale = 0.35f; overlayOpacity = 0.85f; overlayOffsetX = 0f; overlayOffsetY = 0f
        brightness = 0f; contrast = 1f; saturation = 1f; blur = 0f; sharpen = 0f; sepia = false
        playbackSpeed = 1f; fadeInMs = 0f; fadeOutMs = 0f
        showFrameGuides = true; cropLeft = 0f; cropTop = 0f; cropWidth = 1f; cropHeight = 1f; cropApplied = false; applyFontToAll = false
        status = "مشروع جديد — استورد فيديو للبدء."
    }

    fun readSavedUri(data: JSONObject, key: String): Uri? {
        val raw = data.opt(key)
        if (raw == null || raw == JSONObject.NULL) return null
        val value = raw.toString().trim()
        if (value.isEmpty() || value.equals("null", ignoreCase = true)) return null
        return runCatching { Uri.parse(value) }.getOrNull()
    }

    fun restoreProject(name: String) {
        val raw = prefs.getString("project_data_" + name, null) ?: run { resetProject(); return }
        runCatching {
            val data = JSONObject(raw)
            videoUri = readSavedUri(data, "videoUri")
            videoUri?.let { uri ->
                runCatching {
                    exoPlayer.setMediaItem(MediaItem.fromUri(uri))
                    exoPlayer.prepare()
                    exoPlayer.pause()
                }.onFailure { status = "تمت استعادة إعدادات المشروع، لكن تعذر فتح ملف الفيديو: " + it.message }
            }
            subtitleUri = readSavedUri(data, "subtitleUri")
            fontUri = readSavedUri(data, "fontUri")
            fontFamily = data.optString("fontFamily", "")
            logoUri = readSavedUri(data, "logoUri")
            musicUri = readSavedUri(data, "musicUri")
            overlayVideoUri = readSavedUri(data, "overlayVideoUri")
            overlayScale = data.optDouble("overlayScale", 0.35).toFloat()
            overlayOpacity = data.optDouble("overlayOpacity", 0.85).toFloat()
            overlayOffsetX = data.optDouble("overlayOffsetX", 0.0).toFloat()
            overlayOffsetY = data.optDouble("overlayOffsetY", 0.0).toFloat()
            musicVolume = data.optDouble("musicVolume", 0.7).toFloat()
            subtitleText = data.optString("subtitleText", "")
            subtitleSize = data.optDouble("subtitleSize", 22.0).toFloat()
            subtitleColor = data.optString("subtitleColor", "أبيض")
            subtitleAlignment = data.optInt("subtitleAlignment", 2)
            subtitleMarginV = data.optInt("subtitleMarginV", 36)
            subtitleBackground = data.optBoolean("subtitleBackground", false)
            subtitleBackgroundOpacity = data.optDouble("subtitleBackgroundOpacity", 0.65).toFloat()
            subtitleOutline = data.optDouble("subtitleOutline", 2.0).toFloat()
            subtitleBold = data.optBoolean("subtitleBold", false)
            subtitleItalic = data.optBoolean("subtitleItalic", false)
            subtitleOffsetX = data.optDouble("subtitleOffsetX", 0.0).toFloat()
            subtitleOffsetY = data.optDouble("subtitleOffsetY", 0.0).toFloat()
            trimStart = data.optLong("trimStart", 0L)
            trimEnd = data.optLong("trimEnd", 0L)
            removeStartMs = data.optLong("removeStartMs", 0L)
            removeEndMs = data.optLong("removeEndMs", 0L)
            positionMs = data.optLong("positionMs", 0L)
            durationMs = data.optLong("durationMs", 0L)
            aspect = data.optString("aspect", "أصلي")
            previewZoom = data.optDouble("previewZoom", 1.0).toFloat()
            previewOffsetX = data.optDouble("previewOffsetX", 0.0).toFloat()
            previewOffsetY = data.optDouble("previewOffsetY", 0.0).toFloat()
            logoScale = data.optDouble("logoScale", 1.0).toFloat()
            logoOpacity = data.optDouble("logoOpacity", 1.0).toFloat()
            logoOffsetX = data.optDouble("logoOffsetX", 0.0).toFloat()
            logoOffsetY = data.optDouble("logoOffsetY", 0.0).toFloat()
            audioVolume = data.optDouble("audioVolume", 1.0).toFloat()
            brightness = data.optDouble("brightness", 0.0).toFloat()
            contrast = data.optDouble("contrast", 1.0).toFloat()
            saturation = data.optDouble("saturation", 1.0).toFloat()
            blur = data.optDouble("blur", 0.0).toFloat()
            sharpen = data.optDouble("sharpen", 0.0).toFloat()
            sepia = data.optBoolean("sepia", false)
            playbackSpeed = data.optDouble("playbackSpeed", 1.0).toFloat()
            fadeInMs = data.optDouble("fadeInMs", 0.0).toFloat()
            fadeOutMs = data.optDouble("fadeOutMs", 0.0).toFloat()
            showFrameGuides = data.optBoolean("showFrameGuides", true)
            cropLeft = data.optDouble("cropLeft", 0.0).toFloat()
            cropTop = data.optDouble("cropTop", 0.0).toFloat()
            cropWidth = data.optDouble("cropWidth", 1.0).toFloat()
            cropHeight = data.optDouble("cropHeight", 1.0).toFloat()
            cropApplied = data.optBoolean("cropApplied", cropLeft > 0f || cropTop > 0f || cropWidth < 0.999f || cropHeight < 0.999f)
            applyFontToAll = data.optBoolean("applyFontToAll", false)
            tool = data.optString("tool", "قص")
            selectedPreset = studioPresets.firstOrNull { it.title == data.optString("selectedPreset", "") } ?: studioPresets[1]
            customHeight = data.optString("customHeight", "1080")
            customCrf = data.optString("customCrf", "36")
            logoRemoveBackground = data.optBoolean("logoRemoveBackground", false)
            logoBackgroundColor = data.optString("logoBackgroundColor", "FFFFFF")
            logoSimilarity = data.optDouble("logoSimilarity", 0.18).toFloat()
            logoBlend = data.optDouble("logoBlend", 0.08).toFloat()
            splitPoints = data.optString("splitPoints", "").split(",").mapNotNull { it.toLongOrNull() }
            status = "تم استعادة إعدادات المشروع."
        }.onFailure { status = "تعذر استعادة بعض إعدادات المشروع: " + it.message }
    }

    fun saveProjectNow() {
        if (projectName.isBlank()) {
            status = "اكتب اسم المشروع أولاً."
            return
        }
        val data = JSONObject()
            .put("videoUri", videoUri?.toString())
            .put("subtitleUri", subtitleUri?.toString())
            .put("fontUri", fontUri?.toString())
            .put("fontFamily", fontFamily)
            .put("logoUri", logoUri?.toString())
            .put("musicUri", musicUri?.toString())
            .put("musicVolume", musicVolume)
            .put("overlayVideoUri", overlayVideoUri?.toString())
            .put("overlayScale", overlayScale)
            .put("overlayOpacity", overlayOpacity)
            .put("overlayOffsetX", overlayOffsetX)
            .put("overlayOffsetY", overlayOffsetY)
            .put("subtitleText", subtitleText)
            .put("subtitleSize", subtitleSize)
            .put("subtitleColor", subtitleColor)
            .put("subtitleAlignment", subtitleAlignment)
            .put("subtitleMarginV", subtitleMarginV)
            .put("subtitleBackground", subtitleBackground)
            .put("subtitleBackgroundOpacity", subtitleBackgroundOpacity)
            .put("subtitleOutline", subtitleOutline)
            .put("subtitleBold", subtitleBold)
            .put("subtitleItalic", subtitleItalic)
            .put("subtitleOffsetX", subtitleOffsetX)
            .put("subtitleOffsetY", subtitleOffsetY)
            .put("trimStart", trimStart)
            .put("trimEnd", trimEnd)
            .put("removeStartMs", removeStartMs)
            .put("removeEndMs", removeEndMs)
            .put("positionMs", positionMs)
            .put("durationMs", durationMs)
            .put("aspect", aspect)
            .put("previewZoom", previewZoom)
            .put("previewOffsetX", previewOffsetX)
            .put("previewOffsetY", previewOffsetY)
            .put("logoScale", logoScale)
            .put("logoOpacity", logoOpacity)
            .put("logoOffsetX", logoOffsetX)
            .put("logoOffsetY", logoOffsetY)
            .put("audioVolume", audioVolume)
            .put("brightness", brightness)
            .put("contrast", contrast)
            .put("saturation", saturation)
            .put("blur", blur)
            .put("sharpen", sharpen)
            .put("sepia", sepia)
            .put("playbackSpeed", playbackSpeed)
            .put("fadeInMs", fadeInMs)
            .put("fadeOutMs", fadeOutMs)
            .put("showFrameGuides", showFrameGuides)
            .put("cropLeft", cropLeft)
            .put("cropTop", cropTop)
            .put("cropWidth", cropWidth)
            .put("cropHeight", cropHeight)
            .put("cropApplied", cropApplied)
            .put("applyFontToAll", applyFontToAll)
            .put("logoRemoveBackground", logoRemoveBackground)
            .put("logoBackgroundColor", logoBackgroundColor)
            .put("logoSimilarity", logoSimilarity)
            .put("logoBlend", logoBlend)
            .put("splitPoints", splitPoints.joinToString(","))
            .put("tool", tool)
            .put("selectedPreset", selectedPreset.title)
            .put("customHeight", customHeight)
            .put("customCrf", customCrf)
        val savedNames = (projectNames + projectName).distinct()
        val ok = prefs.edit()
            .putString("project_data_" + projectName, data.toString())
            .putStringSet("projects", savedNames.toSet())
            .commit()
        if (ok) {
            projectNames = savedNames
            status = "تم حفظ المشروع وكل تعديلات المعاينة بنجاح."
        } else {
            status = "تعذر حفظ المشروع. حاول مرة أخرى."
        }
    }

    LaunchedEffect(
        projectName, inEditor, videoUri, subtitleUri, fontUri, logoUri, musicUri, musicVolume, overlayVideoUri, overlayScale, overlayOpacity, overlayOffsetX, overlayOffsetY,
        subtitleText, subtitleDraft, subtitleSize, subtitleColor, subtitleAlignment, subtitleMarginV, subtitleBackground, subtitleBackgroundOpacity, subtitleOutline, subtitleBold, subtitleItalic, subtitleOffsetX, subtitleOffsetY,
        trimStart, trimEnd, removeStartMs, removeEndMs, aspect, previewZoom, previewOffsetX, previewOffsetY,
        logoScale, logoOpacity, logoOffsetX, logoOffsetY, audioVolume, brightness, contrast,
        saturation, blur, sharpen, sepia, playbackSpeed, fadeInMs, fadeOutMs,
        logoRemoveBackground, logoBackgroundColor, logoSimilarity, logoBlend, splitPoints,
        fontFamily, showFrameGuides, cropLeft, cropTop, cropWidth, cropHeight, cropApplied, applyFontToAll,
        tool, selectedPreset, customHeight, customCrf
    ) {
        if (inEditor) saveProjectNow()
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            videoUri = uri
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.prepare()
            exoPlayer.pause()
            status = "تم تحميل الفيديو. شغّله وحرّك المؤشر على الخط الزمني."
        }
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            subtitleUri = uri
            subtitleText = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }.getOrElse { status = "تعذرت قراءة ملف الترجمة: ${it.message}"; "" }
            status = "استوردت الترجمة. عدّل النص ثم راجع ظهوره في المعاينة."
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            fontUri = uri; status = "تم اختيار الخط؛ سيُمرّر إلى محرك حرق الترجمة."
        }
    }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            logoUri = uri
            if (videoUri != null) { exoPlayer.seekTo(positionMs); exoPlayer.playWhenReady = false }
            status = "تم اختيار الشعار. بقيت معاينة الفيديو على حالها؛ يمكنك تحريك الشعار ورؤية النتيجة مباشرة."
        }
    }

    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            musicUri = uri
            status = "تم استيراد مسار صوت خارجي وسيُمزج مع صوت الفيديو عند التصدير."
        }
    }

    val overlayVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            overlayVideoUri = uri
            status = "تم استيراد طبقة فيديو إضافية صامتة."
        }
    }

    LaunchedEffect(videoUri) {
        if (videoUri != null) {
            while (true) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0L) {
                    durationMs = d
                    if (trimEnd == 0L || trimEnd > d) trimEnd = d
                }
                delay(200)
            }
        }
    }

    LaunchedEffect(positionMs, overlayVideoUri) {
        if (overlayVideoUri != null) {
            val overlayDuration = overlayPlayer.duration
            val target = if (overlayDuration > 0L) positionMs % overlayDuration else positionMs
            if (kotlin.math.abs(overlayPlayer.currentPosition - target) > 700L) overlayPlayer.seekTo(target)
            overlayPlayer.playWhenReady = exoPlayer.isPlaying
        }
    }

    val cues = remember(subtitleText) { parseStudioSubtitles(subtitleText) }
    val timelineCues = remember(cues, removeStartMs, removeEndMs) {
        if (removeEndMs <= removeStartMs) cues else {
            buildList {
                cues.forEach { cue ->
                    when {
                        cue.endMs <= removeStartMs || cue.startMs >= removeEndMs -> add(cue)
                        else -> {
                            if (cue.startMs < removeStartMs) add(cue.copy(endMs = removeStartMs))
                            if (cue.endMs > removeEndMs) add(cue.copy(startMs = removeEndMs))
                        }
                    }
                }
            }
        }
    }
    val activeCue = cues.lastOrNull { positionMs in it.startMs..it.endMs }
    val logoBitmap = remember(logoUri, logoRemoveBackground, logoBackgroundColor, logoSimilarity, logoBlend) {
        logoUri?.let { uri -> runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val decoded = BitmapFactory.decodeStream(stream)
                if (decoded == null) null else {
                    val scale = minOf(1f, 768f / maxOf(decoded.width, decoded.height).toFloat())
                    val previewBitmap = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true) else decoded
                    if (logoRemoveBackground) makeColorKeyPreview(previewBitmap, logoBackgroundColor, logoSimilarity, logoBlend).asImageBitmap()
                    else previewBitmap.asImageBitmap()
                }
            }
        }.getOrNull() }
    }

    if (!inEditor) {
        Scaffold(
            containerColor = Color(0xFF080D19),
            topBar = {
                TopAppBar(
                    title = { Column {
                        Text("video M", fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Text("استوديو تحرير الفيديو", fontSize = 11.sp, color = Color.LightGray)
                    } },
                    actions = { TextButton(onClick = { showSettings = true }) { Text("⚙ الإعدادات") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF080D19))
                )
            }
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2E))) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("مشاريعك", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("المطور: موسى حسن موسى سليمان", color = Color.LightGray, fontSize = 12.sp)
                            OutlinedTextField(projectName, { projectName = it }, label = { Text("اسم المشروع") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(onClick = {
                                if (projectName.isNotBlank()) {
                                    if (projectName in projectNames) restoreProject(projectName)
                                    else {
                                        resetProject()
                                        projectNames = (projectNames + projectName).distinct()
                                        prefs.edit().putStringSet("projects", projectNames.toSet()).apply()
                                    }
                                    inEditor = true
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("إنشاء / فتح المشروع") }
                        }
                    }
                }
                item { Text("قائمة المشاريع", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                items(projectNames) { name ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2E)), onClick = { projectName = name; restoreProject(name); inEditor = true }) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(name)
                            Text("فتح ←", color = Color(0xFF9AAEFF))
                        }
                    }
                }
                item { Text("الإصدار 0.7.0 • محرر فيديو", color = Color.Gray, fontSize = 11.sp) }
            }
        }
    } else {
        Scaffold(
            containerColor = Color(0xFF080D19),
            topBar = {
                TopAppBar(
                    title = { Column {
                        Text(projectName, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("محرر الفيديو", fontSize = 11.sp, color = Color.LightGray)
                    } },
                    navigationIcon = { TextButton(onClick = { inEditor = false }) { Text("المشاريع") } },
                    actions = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { saveProjectNow() },
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) { Text("حفظ") }
                            Button(onClick = { saveProjectNow(); showExport = true }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("تصدير") }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF080D19))
                )
            }
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().weight(0.45f).heightIn(min = 100.dp, max = 230.dp).clipToBounds().background(Color.Black, RoundedCornerShape(14.dp)).border(if (showFrameGuides) 2.dp else 1.dp, if (showFrameGuides) Color(0xFF22D3EE) else Color(0xFF334155), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    if (videoUri == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("معاينة الفيديو", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("استورد فيديو لعرضه هنا", color = Color.Gray, fontSize = 12.sp)
                            Button(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("استيراد فيديو") }
                        }
                    } else {
                        AndroidView(
                            modifier = Modifier.fillMaxSize()
                                .graphicsLayer {
                                    val cropW = (if (cropApplied) cropWidth else 1f).coerceIn(0.1f, 1f)
                                    val cropH = (if (cropApplied) cropHeight else 1f).coerceIn(0.1f, 1f)
                                    scaleX = previewZoom / cropW
                                    scaleY = previewZoom / cropH
                                    translationX = (0.5f - ((if (cropApplied) cropLeft else 0f).coerceIn(0f, 1f - cropW) + cropW / 2f)) * size.width / cropW + previewOffsetX
                                    translationY = (0.5f - ((if (cropApplied) cropTop else 0f).coerceIn(0f, 1f - cropH) + cropH / 2f)) * size.height / cropH + previewOffsetY
                                }
                                .pointerInput(Unit) {
                                    detectTransformGestures { _, pan, zoomChange, _ ->
                                        previewZoom = (previewZoom * zoomChange).coerceIn(1f, 2.5f)
                                        previewOffsetX = (previewOffsetX + pan.x).coerceIn(-900f, 900f)
                                        previewOffsetY = (previewOffsetY + pan.y).coerceIn(-1200f, 1200f)
                                    }
                                },
                            factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply { player = exoPlayer } },
                            update = { it.player = exoPlayer }
                        )
                        if (overlayVideoUri != null) {
                            AndroidView(
                                modifier = Modifier.align(Alignment.Center).fillMaxWidth(overlayScale).aspectRatio(16f / 9f)
                                    .offset(x = overlayOffsetX.dp, y = overlayOffsetY.dp).graphicsLayer(alpha = overlayOpacity),
                                factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply { player = overlayPlayer } },
                                update = { it.player = overlayPlayer }
                            )
                        }
                        if (showFrameGuides) {
                            val cropActive = cropApplied
                            Box(Modifier.fillMaxSize().border(
                                2.dp,
                                if (cropActive) Color.Yellow else Color(0xFF22D3EE),
                                RoundedCornerShape(2.dp)
                            ), contentAlignment = Alignment.TopCenter) {
                                if (cropActive) Text(
                                    "معاينة الجزء المحتفظ به",
                                    color = Color.Yellow,
                                    fontSize = 10.sp,
                                    modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        IconButton(onClick = { fullscreenPreview = true }, modifier = Modifier.align(Alignment.TopEnd)) { Text("⛶", color = Color.White, fontSize = 25.sp) }
                        if (!activeCue?.text.isNullOrBlank()) {
                            val cueAlignment = when {
                                subtitleAlignment in 7..9 -> when (subtitleAlignment) { 7 -> Alignment.TopStart; 9 -> Alignment.TopEnd; else -> Alignment.TopCenter }
                                subtitleAlignment in 4..6 -> when (subtitleAlignment) { 4 -> Alignment.CenterStart; 6 -> Alignment.CenterEnd; else -> Alignment.Center }
                                else -> when (subtitleAlignment) { 1 -> Alignment.BottomStart; 3 -> Alignment.BottomEnd; else -> Alignment.BottomCenter }
                            }
                            Box(Modifier.fillMaxSize().padding(
                                start = 12.dp, end = 12.dp,
                                top = if (subtitleAlignment in 7..9) subtitleMarginV.dp else 12.dp,
                                bottom = if (subtitleAlignment in 1..3) subtitleMarginV.dp else 12.dp
                            ), contentAlignment = cueAlignment) {
                                Text(activeCue!!.text,
                                    color = when (subtitleColor) { "أصفر" -> Color.Yellow; "سماوي" -> Color.Cyan; "أخضر" -> Color.Green; "أحمر" -> Color.Red; "أزرق" -> Color.Blue; else -> Color.White },
                                    fontSize = subtitleSize.sp, textAlign = TextAlign.Center,
                                    fontWeight = if (subtitleBold) FontWeight.Bold else FontWeight.Normal,
                                    fontStyle = if (subtitleItalic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                                    modifier = Modifier.offset(x = subtitleOffsetX.dp, y = subtitleOffsetY.dp)
                                        .background(if (subtitleBackground) Color.Black.copy(alpha = subtitleBackgroundOpacity) else Color.Transparent, RoundedCornerShape(5.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .pointerInput(Unit) {
                                            detectDragGestures { change, drag ->
                                                change.consume()
                                                val density = context.resources.displayMetrics.density
                                                subtitleOffsetX = (subtitleOffsetX + drag.x / density).coerceIn(-500f, 500f)
                                                subtitleOffsetY = (subtitleOffsetY + drag.y / density).coerceIn(-900f, 900f)
                                            }
                                        }
                                )
                            }
                        }
                        logoBitmap?.let { bitmap ->
                            Image(
                                bitmap = bitmap,
                                contentDescription = "الشعار — اسحب للتحريك واقرص للتكبير والتصغير",
                                modifier = Modifier.align(Alignment.BottomEnd)
                                    .offset(x = logoOffsetX.dp, y = logoOffsetY.dp)
                                    .size((54f * logoScale).dp)
                                    .graphicsLayer(alpha = logoOpacity)
                                    .pointerInput(Unit) {
                                        detectTransformGestures { _, pan, zoomChange, _ ->
                                            val density = context.resources.displayMetrics.density
                                            logoOffsetX = (logoOffsetX + pan.x / density).coerceIn(-350f, 350f)
                                            logoOffsetY = (logoOffsetY + pan.y / density).coerceIn(-600f, 600f)
                                            logoScale = (logoScale * zoomChange).coerceIn(0.2f, 3f)
                                        }
                                    }
                                    .padding(6.dp)
                            )
                        }
                    }
                }

                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(formatStudioTime(positionMs), color = Color.White, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { exoPlayer.seekTo(0); positionMs = 0 }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("البداية") }
                        Button(onClick = { if (exoPlayer.isPlaying) { exoPlayer.pause(); overlayPlayer.pause() } else { exoPlayer.play(); if (overlayVideoUri != null) overlayPlayer.play() } }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(if (exoPlayer.isPlaying) "إيقاف" else "تشغيل") }
                    }
                    Text(formatStudioTime(durationMs), color = Color.White, fontSize = 12.sp)
                }

                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2E))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الخط الزمني", fontWeight = FontWeight.Bold)
                            Text("اسحب المؤشر للوصول لأي موضع", color = Color.LightGray, fontSize = 10.sp)
                        }
                        Slider(
                            value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                            onValueChange = { value -> positionMs = value.toLong(); exoPlayer.seekTo(positionMs) },
                            valueRange = 0f..(durationMs.coerceAtLeast(1L).toFloat())
                        )
                        Text("الفيديو — لقطة لكل ثانية من البداية حتى النهاية", color = Color(0xFF9AAEFF), fontSize = 10.sp)
                        if (filmstripFrames.isNotEmpty()) {
                            LazyRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                itemsIndexed(filmstripFrames) { index, frame ->
                                    val secondMs = (index * 1000L).coerceAtMost((durationMs - 1L).coerceAtLeast(0L))
                                    val inDeletedRange = removeEndMs > removeStartMs && secondMs in removeStartMs until removeEndMs
                                    val inSelection = selectionStartMs >= 0L && selectionEndMs >= 0L &&
                                        secondMs in minOf(selectionStartMs, selectionEndMs)..maxOf(selectionStartMs, selectionEndMs)
                                    Column(Modifier.width(58.dp)
                                        .border(if (inDeletedRange) 2.dp else if (inSelection) 2.dp else 0.dp,
                                            if (inDeletedRange) Color.Red else Color.Yellow, RoundedCornerShape(3.dp))
                                        .clickable {
                                            positionMs = secondMs
                                            exoPlayer.seekTo(secondMs)
                                            if (selectionStartMs < 0L || selectionEndMs >= 0L) {
                                                selectionStartMs = secondMs
                                                selectionEndMs = -1L
                                            } else {
                                                selectionEndMs = secondMs
                                                if (selectionEndMs < selectionStartMs) {
                                                    val swap = selectionStartMs
                                                    selectionStartMs = selectionEndMs
                                                    selectionEndMs = swap
                                                }
                                            }
                                        }, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Image(frame.asImageBitmap(), contentDescription = "الثانية ${index + 1}", modifier = Modifier.fillMaxWidth().height(38.dp))
                                        Text(formatStudioTime(index * 1000L), fontSize = 8.sp, color = Color.LightGray, maxLines = 1)
                                    }
                                }
                            }
                        } else Text("جارٍ تجهيز لقطات الفيديو لكل ثانية…", color = Color.Gray, fontSize = 10.sp)
                        if (selectionStartMs >= 0L) {
                            Text(
                                if (selectionEndMs >= 0L) "النطاق المحدد: ${formatStudioTime(minOf(selectionStartMs, selectionEndMs))} — ${formatStudioTime(maxOf(selectionStartMs, selectionEndMs))}"
                                else "بداية التحديد: ${formatStudioTime(selectionStartMs)} — اختر ثانية النهاية من شريط الفيديو",
                                color = Color.Yellow, fontSize = 10.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    enabled = selectionEndMs > selectionStartMs,
                                    onClick = {
                                        removeStartMs = selectionStartMs
                                        removeEndMs = selectionEndMs
                                        status = "تم تحديد الجزء للحذف مع ترجمتِه؛ سيُستبعد عند التصدير."
                                        selectionStartMs = -1L
                                        selectionEndMs = -1L
                                    }
                                ) { Text("حذف المحدد مع ترجمته") }
                                TextButton(onClick = { selectionStartMs = -1L; selectionEndMs = -1L }) { Text("إلغاء التحديد") }
                            }
                        }
                        if (removeEndMs > removeStartMs) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("سيُحذف: ${formatStudioTime(removeStartMs)} — ${formatStudioTime(removeEndMs)}", color = Color.Red, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = { removeStartMs = 0L; removeEndMs = 0L }) { Text("تراجع") }
                            }
                        }
                        Text("الترجمة — اضغط على أي مقطع للانتقال إلى توقيته", color = Color(0xFF9AAEFF), fontSize = 10.sp)
                        if (durationMs > 0L && timelineCues.isNotEmpty()) {
                            val timelineWidth = ((durationMs / 1000f) * 58f).coerceAtLeast(58f)
                            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                Box(Modifier.width(timelineWidth.dp).height(42.dp).background(Color(0xFF101827), RoundedCornerShape(5.dp))) {
                                    if (removeEndMs > removeStartMs) {
                                        Box(
                                            Modifier.offset(x = (removeStartMs / 1000f * 58f).dp)
                                                .width(((removeEndMs - removeStartMs) / 1000f * 58f).coerceAtLeast(2f).dp)
                                                .height(42.dp).background(Color.Red.copy(alpha = 0.22f))
                                        )
                                    }
                                    timelineCues.forEach { cue ->
                                        val left = (cue.startMs / 1000f * 58f).coerceIn(0f, timelineWidth)
                                        val cueWidth = ((cue.endMs - cue.startMs).coerceAtLeast(300L) / 1000f * 58f).coerceAtLeast(18f)
                                        Box(
                                            Modifier.offset(x = left.dp, y = 4.dp).width(cueWidth.dp).height(34.dp)
                                                .background(Color(0xFF176B63), RoundedCornerShape(4.dp))
                                                .border(1.dp, Color(0xFF54D6C5), RoundedCornerShape(4.dp))
                                                .clickable { positionMs = cue.startMs; exoPlayer.seekTo(cue.startMs) }
                                                .padding(horizontal = 3.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(cue.text.replace("\\n", " "), color = Color.White, fontSize = 8.sp, maxLines = 2, textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                            }
                        } else Text("سيظهر مسار الترجمة هنا بعد استيراد ملف SRT أو ASS.", color = Color.Gray, fontSize = 10.sp)
                        if (durationMs > 0L) {
                            Text("بداية المقطع: ${formatStudioTime(trimStart)}", fontSize = 10.sp, color = Color(0xFF9AAEFF))
                            Slider(value = trimStart.toFloat().coerceIn(0f, durationMs.toFloat()), onValueChange = { trimStart = it.toLong().coerceAtMost((trimEnd.takeIf { end -> end > 0L } ?: durationMs).coerceAtLeast(0L)) }, valueRange = 0f..durationMs.toFloat())
                            Text("نهاية المقطع: ${formatStudioTime(if (trimEnd > 0L) trimEnd else durationMs)}", fontSize = 10.sp, color = Color(0xFF9AAEFF))
                            Slider(value = (trimEnd.takeIf { it > 0L } ?: durationMs).toFloat().coerceIn(0f, durationMs.toFloat()), onValueChange = { trimEnd = it.toLong().coerceAtLeast(trimStart) }, valueRange = 0f..durationMs.toFloat())
                        }
                        if (splitPoints.isNotEmpty()) Text("علامات التقسيم: " + splitPoints.joinToString { formatStudioTime(it) }, fontSize = 10.sp, color = Color(0xFF9AAEFF))
                    }
                }

                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("قص", "تحريك واقتصاص", "اقتصاص الشاشة", "تقسيم", "نسبة الشاشة", "ترجمة", "الخطوط", "الشعار", "طبقات", "المؤثرات", "انتقالات", "صوت").forEach { label ->
                        FilterChip(selected = tool == label, onClick = { tool = label }, label = { Text(label) })
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2E))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (tool) {
                            "تحريك واقتصاص" -> {
                                Text("تحريك الفيديو داخل إطار المعاينة", fontWeight = FontWeight.Bold)
                                Text("التكبير / الاقتصاص: ${(previewZoom * 100).toInt()}%", fontSize = 11.sp)
                                Slider(value = previewZoom, onValueChange = { previewZoom = it }, valueRange = 1f..2.5f)
                                Text("الإزاحة الأفقية: ${previewOffsetX.toInt()} px", fontSize = 11.sp)
                                Slider(value = previewOffsetX, onValueChange = { previewOffsetX = it }, valueRange = -500f..500f)
                                Text("الإزاحة الرأسية: ${previewOffsetY.toInt()} px", fontSize = 11.sp)
                                Slider(value = previewOffsetY, onValueChange = { previewOffsetY = it }, valueRange = -700f..700f)
                                OutlinedButton(onClick = { previewZoom = 1f; previewOffsetX = 0f; previewOffsetY = 0f }) { Text("إعادة ضبط التحريك والاقتصاص") }
                                Text("سيُطبّق التكبير والإزاحة عند تصدير الفيديو.", color = Color(0xFF9AAEFF), fontSize = 10.sp)
                            }
                            "اقتصاص الشاشة" -> {
                                Text("اقتصاص جزء محدد من شاشة الفيديو", fontWeight = FontWeight.Bold)
                                Text("حدّد حدود الجزء الذي تريد الاحتفاظ به. سيُطبّق الاقتصاص عند التصدير.", color = Color.LightGray, fontSize = 10.sp)
                                Text("الحد الأيسر: ${(cropLeft * 100).toInt()}%")
                                Slider(value = cropLeft, onValueChange = { cropLeft = it.coerceIn(0f, 0.8f); cropWidth = cropWidth.coerceAtMost(1f - cropLeft).coerceAtLeast(0.1f); cropApplied = true }, valueRange = 0f..0.8f)
                                Text("الحد العلوي: ${(cropTop * 100).toInt()}%")
                                Slider(value = cropTop, onValueChange = { cropTop = it.coerceIn(0f, 0.8f); cropHeight = cropHeight.coerceAtMost(1f - cropTop).coerceAtLeast(0.1f); cropApplied = true }, valueRange = 0f..0.8f)
                                Text("عرض الجزء: ${(cropWidth * 100).toInt()}%")
                                Slider(value = cropWidth, onValueChange = { cropWidth = it.coerceIn(0.1f, 1f - cropLeft); cropApplied = true }, valueRange = 0.1f..(1f - cropLeft).coerceAtLeast(0.1f))
                                Text("ارتفاع الجزء: ${(cropHeight * 100).toInt()}%")
                                Slider(value = cropHeight, onValueChange = { cropHeight = it.coerceIn(0.1f, 1f - cropTop); cropApplied = true }, valueRange = 0.1f..(1f - cropTop).coerceAtLeast(0.1f))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { cropApplied = true; showFrameGuides = true; saveProjectNow(); status = "تم اعتماد الاقتصاص وحفظه وسيبقى عند الانتقال بين الأدوات." }) { Text("اعتماد الاقتصاص وحفظه") }
                                    OutlinedButton(onClick = { cropLeft = 0f; cropTop = 0f; cropWidth = 1f; cropHeight = 1f; cropApplied = false; saveProjectNow() }) { Text("إعادة ضبط الاقتصاص") }
                                }
                            }
                            "قص" -> {
                                Text("قص بداية ونهاية الفيديو", fontWeight = FontWeight.Bold)
                                Text("البداية: ${formatStudioTime(trimStart)}", fontSize = 11.sp)
                                Slider(value = trimStart.toFloat().coerceIn(0f, durationMs.coerceAtLeast(1).toFloat()), onValueChange = { trimStart = it.toLong().coerceAtMost(trimEnd.coerceAtLeast(0)) }, valueRange = 0f..durationMs.coerceAtLeast(1).toFloat())
                                Text("النهاية: ${formatStudioTime(trimEnd)}", fontSize = 11.sp)
                                Slider(value = trimEnd.toFloat().coerceIn(0f, durationMs.coerceAtLeast(1).toFloat()), onValueChange = { trimEnd = it.toLong().coerceAtLeast(trimStart) }, valueRange = 0f..durationMs.coerceAtLeast(1).toFloat())
                            }
                            "تقسيم" -> {
                                Text("تقسيم عند موضع المؤشر الحالي", fontWeight = FontWeight.Bold)
                                Button(onClick = {
                                    if (positionMs > 0 && positionMs < durationMs) {
                                        splitPoints = (splitPoints + positionMs).distinct().sorted()
                                        status = "أضيفت علامة تقسيم عند ${formatStudioTime(positionMs)}"
                                    }
                                }) { Text("إضافة نقطة تقسيم هنا") }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    splitPoints.forEach { point ->
                                        OutlinedButton(onClick = { splitPoints = splitPoints - point }, contentPadding = PaddingValues(horizontal = 7.dp)) {
                                            Text("حذف ${formatStudioTime(point)}")
                                        }
                                    }
                                }
                                OutlinedButton(onClick = { splitPoints = emptyList() }) { Text("مسح كل علامات التقسيم") }
                                if (exportBusy) {
                                    Text("تقدم التصدير: ${(exportProgress * 100).toInt()}%")
                                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
                                    TextButton(onClick = { ffmpegEngine.cancel(); status = "تم طلب إيقاف تصدير المقاطع." }) { Text("إيقاف التصدير") }
                                }
                                Button(
                                    onClick = {
                                        val source = videoUri
                                        val height = selectedPreset.height ?: customHeight.toIntOrNull() ?: 720
                                        val crf = selectedPreset.crf ?: customCrf.toIntOrNull() ?: 38
                                        if (source == null || splitPoints.isEmpty()) {
                                            status = "استورد فيديو وأضف نقطة تقسيم واحدة على الأقل."
                                        } else {
                                            exportBusy = true
                                            exportProgress = 0f
                                            status = "جارٍ تصدير المقاطع المنفصلة..."
                                            ffmpegEngine.exportSplitSegments(
                                                source, splitPoints, height, crf,
                                                progress = { value -> exportScope.launch { exportProgress = value } },
                                                complete = { result -> exportScope.launch {
                                                    exportBusy = false
                                                    exportProgress = if (result.success) 1f else exportProgress
                                                    status = result.message
                                                } }
                                            )
                                        }
                                    },
                                    enabled = !exportBusy && splitPoints.isNotEmpty(),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (exportBusy) "جارٍ التصدير..." else "تصدير المقاطع كملفات منفصلة") }
                                Text("يُصدّر كل جزء بين علامتي تقسيم في ملف MP4 مستقل بترميز AV1.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "نسبة الشاشة" -> {
                                Text("نسبة وأبعاد الإطار", fontWeight = FontWeight.Bold)
                                Button(onClick = { showFrameGuides = !showFrameGuides }) { Text(if (showFrameGuides) "إخفاء إطار الفيديو" else "تحديد إطار الفيديو") }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("أصلي", "16:9", "9:16", "1:1", "4:3", "21:9").forEach { r -> FilterChip(selected = aspect == r, onClick = { aspect = r; showFrameGuides = true }, label = { Text(r) }) }
                                }
                            }
                            "ترجمة" -> {
                                Button(onClick = { subtitlePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد ملف ترجمة") }
                                OutlinedTextField(subtitleText, { subtitleText = it }, modifier = Modifier.fillMaxWidth().height(110.dp), label = { Text("تحرير ملف الترجمة SRT / VTT / ASS") })
                                OutlinedTextField(subtitleDraft, { subtitleDraft = it }, modifier = Modifier.fillMaxWidth(),
                                    label = { Text("اكتب سطر ترجمة جديداً عند موضع التشغيل") }, minLines = 2)
                                Button(onClick = {
                                    if (subtitleDraft.isBlank()) status = "اكتب نص السطر الجديد أولاً."
                                    else {
                                        val start = positionMs.coerceAtLeast(0L)
                                        val end = start + 3000L
                                        fun stamp(ms: Long): String {
                                            val h = ms / 3600000L
                                            val m = (ms % 3600000L) / 60000L
                                            val s = (ms % 60000L) / 1000L
                                            val z = ms % 1000L
                                            return "%02d:%02d:%02d,%03d".format(java.util.Locale.US, h, m, s, z)
                                        }
                                        val nextCue = "${cues.size + 1}\n${stamp(start)} --> ${stamp(end)}\n${subtitleDraft.trim()}"
                                        subtitleText = listOf(subtitleText.trim(), nextCue).filter { it.isNotBlank() }.joinToString("\n\n")
                                        subtitleDraft = ""
                                        status = "أُضيف سطر الترجمة عند موضع التشغيل لمدة 3 ثوانٍ."
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("إضافة سطر عند المؤشر (3 ثوانٍ)") }
                                Text("الحجم: ${subtitleSize.toInt()}", fontSize = 11.sp)
                                Slider(value = subtitleSize, onValueChange = { subtitleSize = it }, valueRange = 12f..48f)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("أبيض", "أصفر", "سماوي", "أخضر", "أحمر", "أزرق").forEach { colorName ->
                                        FilterChip(selected = subtitleColor == colorName, onClick = { subtitleColor = colorName }, label = { Text(colorName) })
                                    }
                                }
                                Text("موضع الترجمة أفقياً", fontSize = 11.sp)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf(1 to "يسار", 2 to "وسط", 3 to "يمين").forEach { (v, label) ->
                                        FilterChip(selected = subtitleAlignment == v, onClick = { subtitleAlignment = v }, label = { Text(label) })
                                    }
                                }
                                Text("موضع الترجمة رأسياً", fontSize = 11.sp)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf(1 to "أسفل", 4 to "وسط", 7 to "أعلى").forEach { (v, label) ->
                                        FilterChip(selected = subtitleAlignment in v..(v + 2), onClick = {
                                            subtitleAlignment = v + when (subtitleAlignment % 3) { 1 -> 0; 0 -> 1; else -> 2 }
                                        }, label = { Text(label) })
                                    }
                                }
                                Text("الهامش الرأسي: $subtitleMarginV", fontSize = 11.sp)
                                Slider(value = subtitleMarginV.toFloat(), onValueChange = { subtitleMarginV = it.toInt() }, valueRange = 0f..300f)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = subtitleBackground, onCheckedChange = { subtitleBackground = it })
                                    Text("إظهار خلفية الترجمة")
                                }
                                if (subtitleBackground) {
                                    Text("شفافية الخلفية: ${(subtitleBackgroundOpacity * 100).toInt()}%", fontSize = 11.sp)
                                    Slider(value = subtitleBackgroundOpacity, onValueChange = { subtitleBackgroundOpacity = it }, valueRange = 0.1f..1f)
                                }
                                Text("حد النص الأسود: ${subtitleOutline.toInt()}", fontSize = 11.sp)
                                Slider(value = subtitleOutline, onValueChange = { subtitleOutline = it }, valueRange = 0f..8f)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = subtitleBold, onCheckedChange = { subtitleBold = it })
                                    Text("عريض")
                                    Spacer(Modifier.width(14.dp))
                                    Checkbox(checked = subtitleItalic, onCheckedChange = { subtitleItalic = it })
                                    Text("مائل")
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("افتراضي" to Triple(false, false, 2f), "أنمي" to Triple(false, false, 3f),
                                        "عريض" to Triple(true, false, 3f), "سينمائي" to Triple(false, true, 1f)).forEach { (name, style) ->
                                        FilterChip(selected = subtitleBold == style.first && subtitleItalic == style.second && subtitleOutline == style.third,
                                            onClick = { subtitleBold = style.first; subtitleItalic = style.second; subtitleOutline = style.third },
                                            label = { Text(name) })
                                    }
                                }
                                Text("اسحب الترجمة مباشرة فوق المعاينة لتحريكها. إعدادات الموضع والنمط تُحرق في الفيديو عند التصدير.", color = Color.LightGray, fontSize = 10.sp)
                                Text("عدد المقاطع المقروءة: ${cues.size}", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "الخطوط" -> {
                                Button(onClick = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد ملف خط TTF / OTF") }
                                Text(fontUri?.lastPathSegment ?: "لم يتم اختيار خط", color = Color.LightGray, fontSize = 11.sp)
                                OutlinedTextField(fontFamily, { fontFamily = it }, modifier = Modifier.fillMaxWidth(),
                                    label = { Text("اسم عائلة الخط كما يظهر في ملف الخط") }, singleLine = true)
                                Button(onClick = {
                                    if (fontUri == null) status = "استورد ملف الخط أولاً."
                                    else if (fontFamily.isBlank()) status = "اكتب اسم عائلة الخط كما يظهر داخل ملف الخط أولاً."
                                    else { applyFontToAll = true; status = "تم تعيين الخط ليُطبّق على جميع أسطر الترجمة عند التصدير." }
                                }, modifier = Modifier.fillMaxWidth()) { Text(if (applyFontToAll) "الخط مُطبّق على جميع الشروحات ✓" else "تطبيق الخط على كل الشروحات") }
                                Text("يُطبّق محرك التصدير اسم الخط المختار على جميع أسطر ملف الترجمة.", fontSize = 10.sp, color = Color.LightGray)
                            }
                            "الشعار" -> {
                                Button(onClick = { logoPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد شعار / علامة مائية") }
                                Text(logoUri?.lastPathSegment ?: "لم يتم اختيار شعار", color = Color.LightGray, fontSize = 11.sp)
                                Text("حرّك الشعار بالسحب مباشرة داخل المعاينة، واستخدم إصبعين للتكبير والتصغير. سترى التغيير فوراً.", color = Color(0xFF9AAEFF), fontSize = 11.sp)
                                Text("حجم الشعار: ${(logoScale * 100).toInt()}%", fontSize = 11.sp)
                                Slider(value = logoScale, onValueChange = { logoScale = it }, valueRange = 0.2f..3f)
                                Text("شفافية الشعار: ${(logoOpacity * 100).toInt()}%")
                                Slider(value = logoOpacity, onValueChange = { logoOpacity = it }, valueRange = 0f..1f)
                                Text("الموضع الأفقي: ${logoOffsetX.toInt()}", fontSize = 11.sp)
                                Slider(value = logoOffsetX, onValueChange = { logoOffsetX = it }, valueRange = -350f..350f)
                                Text("الموضع الرأسي: ${logoOffsetY.toInt()}", fontSize = 11.sp)
                                Slider(value = logoOffsetY, onValueChange = { logoOffsetY = it }, valueRange = -600f..600f)
                                OutlinedButton(onClick = { logoScale = 1f; logoOffsetX = 0f; logoOffsetY = 0f }) { Text("إعادة ضبط الشعار") }
                                Button(onClick = {
                                    if (logoUri == null) status = "اختر ملف الشعار أولاً."
                                    else { logoRemoveBackground = !logoRemoveBackground; status = if (logoRemoveBackground) "تم تفعيل إزالة الخلفية ذات اللون الموحد. اضبط اللون والقوة والتنعيم." else "تم إيقاف إزالة خلفية الشعار." }
                                }, modifier = Modifier.fillMaxWidth()) { Text(if (logoRemoveBackground) "إزالة الخلفية مفعّلة ✓" else "إزالة خلفية الشعار") }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("FFFFFF" to "أبيض", "000000" to "أسود", "00FF00" to "أخضر", "0000FF" to "أزرق").forEach { (hex, title) ->
                                        FilterChip(selected = logoBackgroundColor == hex, onClick = { logoBackgroundColor = hex }, label = { Text(title) })
                                    }
                                }
                                OutlinedTextField(logoBackgroundColor, { value ->
                                    logoBackgroundColor = value.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                                }, modifier = Modifier.fillMaxWidth(), label = { Text("لون الخلفية المخصص HEX (6 خانات)") }, singleLine = true)
                                Text("قوة إزالة اللون: ${(logoSimilarity * 100).toInt()}%")
                                Slider(value = logoSimilarity, onValueChange = { logoSimilarity = it }, valueRange = 0.05f..0.6f)
                                Text("تنعيم الحواف: ${(logoBlend * 100).toInt()}%")
                                Slider(value = logoBlend, onValueChange = { logoBlend = it }, valueRange = 0f..0.5f)
                                Text("اضبط القوة والتنعيم لتقليل الهالات حول الشعار. إزالة الخلفيات المعقدة تلقائياً غير متاحة.", fontSize = 10.sp, color = Color.LightGray)
                            }
                            "انتقالات" -> {
                                Text("سرعة المقطع: ${"%.2f".format(playbackSpeed)}×", fontWeight = FontWeight.Bold)
                                Slider(value = playbackSpeed, onValueChange = { playbackSpeed = it }, valueRange = 0.5f..2f)
                                Text("تلاشي الدخول: ${(fadeInMs / 1000).toInt()} ثانية")
                                Slider(value = fadeInMs, onValueChange = { fadeInMs = it }, valueRange = 0f..5000f)
                                Text("تلاشي الخروج: ${(fadeOutMs / 1000).toInt()} ثانية")
                                Slider(value = fadeOutMs, onValueChange = { fadeOutMs = it }, valueRange = 0f..5000f)
                                OutlinedButton(onClick = { playbackSpeed = 1f; fadeInMs = 0f; fadeOutMs = 0f }) { Text("إعادة ضبط السرعة والانتقالات") }
                                Text("تُطبّق السرعة وتلاشي الصورة والصوت عند التصدير. هذه انتقالات تلاشي للمقطع الحالي وليست انتقالات بين مقطعين منفصلين.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "طبقات" -> {
                                Button(onClick = { overlayVideoPicker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) { Text("إضافة طبقة فيديو فوق المقطع") }
                                Text(overlayVideoUri?.lastPathSegment ?: "لا توجد طبقة فيديو إضافية", color = Color.LightGray, fontSize = 10.sp)
                                if (overlayVideoUri != null) OutlinedButton(onClick = { overlayVideoUri = null }) { Text("إزالة الطبقة الإضافية") }
                                Text("حجم الطبقة: ${(overlayScale * 100).toInt()}%")
                                Slider(value = overlayScale, onValueChange = { overlayScale = it }, valueRange = 0.1f..0.9f)
                                Text("شفافية الطبقة: ${(overlayOpacity * 100).toInt()}%")
                                Slider(value = overlayOpacity, onValueChange = { overlayOpacity = it }, valueRange = 0f..1f)
                                Text("الموضع الأفقي: ${overlayOffsetX.toInt()}")
                                Slider(value = overlayOffsetX, onValueChange = { overlayOffsetX = it }, valueRange = -500f..500f)
                                Text("الموضع الرأسي: ${overlayOffsetY.toInt()}")
                                Slider(value = overlayOffsetY, onValueChange = { overlayOffsetY = it }, valueRange = -700f..700f)
                                Text("الطبقة الإضافية صامتة وتُكرر حتى نهاية الفيديو الرئيسي عند التصدير.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "المؤثرات" -> {
                                Text("السطوع: ${(brightness * 100).toInt()}%", fontWeight = FontWeight.Bold)
                                Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -1f..1f)
                                Text("التباين: ${(contrast * 100).toInt()}%")
                                Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.1f..3f)
                                Text("التشبع: ${(saturation * 100).toInt()}%")
                                Slider(value = saturation, onValueChange = { saturation = it }, valueRange = 0f..3f)
                                Text("التمويه: ${blur.toInt()}")
                                Slider(value = blur, onValueChange = { blur = it }, valueRange = 0f..20f)
                                Text("زيادة الحدة: ${(sharpen * 100).toInt()}%")
                                Slider(value = sharpen, onValueChange = { sharpen = it }, valueRange = 0f..2f)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = sepia, onCheckedChange = { sepia = it })
                                    Text("تأثير سيبيا")
                                }
                                OutlinedButton(onClick = { brightness = 0f; contrast = 1f; saturation = 1f; blur = 0f; sharpen = 0f; sepia = false }) { Text("إعادة ضبط المؤثرات") }
                                Text("تُطبّق المؤثرات المختارة على الفيديو عند التصدير.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "صوت" -> {
                                Button(onClick = { musicPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد موسيقى / مسار صوتي") }
                                Text(musicUri?.lastPathSegment ?: "لم يتم اختيار مسار صوت خارجي", color = Color.LightGray, fontSize = 10.sp)
                                if (musicUri != null) OutlinedButton(onClick = { musicUri = null }) { Text("إزالة مسار الصوت الخارجي") }
                                Text("مستوى الموسيقى: ${(musicVolume * 100).toInt()}%")
                                Slider(value = musicVolume, onValueChange = { musicVolume = it }, valueRange = 0f..2f)
                                Text("مستوى صوت الفيديو الأصلي: ${(audioVolume * 100).toInt()}%", fontWeight = FontWeight.Bold)
                                Slider(value = audioVolume, onValueChange = { audioVolume = it }, valueRange = 0f..2f)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { audioVolume = 0f }) { Text("كتم الصوت") }
                                    OutlinedButton(onClick = { audioVolume = 1f }) { Text("الوضع الأصلي") }
                                    OutlinedButton(onClick = { audioVolume = 1.5f }) { Text("رفع 150%") }
                                }
                                Text("يُمزج المسار الخارجي مع صوت الفيديو، ويمكن ضبط مستوى كل منهما أو كتم الصوت الأصلي.", color = Color.LightGray, fontSize = 10.sp)
                            }
                        }
                    }
                }
                Text(status, color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
        }
    }

    if (fullscreenPreview && videoUri != null) {
        Dialog(
            onDismissRequest = { fullscreenPreview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().graphicsLayer(
                            scaleX = previewZoom, scaleY = previewZoom,
                            translationX = previewOffsetX, translationY = previewOffsetY
                        ).pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                previewZoom = (previewZoom * zoomChange).coerceIn(1f, 2.5f)
                                previewOffsetX = (previewOffsetX + pan.x).coerceIn(-1400f, 1400f)
                                previewOffsetY = (previewOffsetY + pan.y).coerceIn(-1800f, 1800f)
                            }
                        },
                        factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply { player = exoPlayer } },
                        update = { it.player = exoPlayer }
                    )
                    if (overlayVideoUri != null) {
                        AndroidView(
                            modifier = Modifier.align(Alignment.Center).fillMaxWidth(overlayScale).aspectRatio(16f / 9f)
                                .offset(x = overlayOffsetX.dp, y = overlayOffsetY.dp).graphicsLayer(alpha = overlayOpacity),
                            factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply { player = overlayPlayer } },
                            update = { it.player = overlayPlayer }
                        )
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp)
                            .background(Color(0xAA080D19), RoundedCornerShape(12.dp)).padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(formatStudioTime(positionMs), color = Color.White, fontSize = 11.sp)
                            Button(onClick = {
                                if (exoPlayer.isPlaying) { exoPlayer.pause(); overlayPlayer.pause() }
                                else { exoPlayer.play(); if (overlayVideoUri != null) overlayPlayer.play() }
                            }) { Text(if (exoPlayer.isPlaying) "إيقاف" else "تشغيل") }
                            Text(formatStudioTime(durationMs), color = Color.White, fontSize = 11.sp)
                        }
                        Slider(
                            value = if (durationMs > 0L) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                            onValueChange = { value -> positionMs = value.toLong(); exoPlayer.seekTo(positionMs) },
                            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat()
                        )
                    }
                    if (!activeCue?.text.isNullOrBlank()) {
                        val cueAlignment = when {
                            subtitleAlignment in 7..9 -> when (subtitleAlignment) { 7 -> Alignment.TopStart; 9 -> Alignment.TopEnd; else -> Alignment.TopCenter }
                            subtitleAlignment in 4..6 -> when (subtitleAlignment) { 4 -> Alignment.CenterStart; 6 -> Alignment.CenterEnd; else -> Alignment.Center }
                            else -> when (subtitleAlignment) { 1 -> Alignment.BottomStart; 3 -> Alignment.BottomEnd; else -> Alignment.BottomCenter }
                        }
                        Box(Modifier.fillMaxSize().padding(
                            start = 16.dp, end = 16.dp,
                            top = if (subtitleAlignment in 7..9) subtitleMarginV.dp else 18.dp,
                            bottom = if (subtitleAlignment in 1..3) subtitleMarginV.dp else 18.dp
                        ), contentAlignment = cueAlignment) {
                            Text(activeCue!!.text,
                                color = when (subtitleColor) { "أصفر" -> Color.Yellow; "سماوي" -> Color.Cyan; "أخضر" -> Color.Green; "أحمر" -> Color.Red; "أزرق" -> Color.Blue; else -> Color.White },
                                fontSize = subtitleSize.sp, textAlign = TextAlign.Center,
                                fontWeight = if (subtitleBold) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (subtitleItalic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                                modifier = Modifier
                                    .offset(x = subtitleOffsetX.dp, y = subtitleOffsetY.dp)
                                    .background(if (subtitleBackground) Color.Black.copy(alpha = subtitleBackgroundOpacity) else Color.Transparent, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            val density = context.resources.displayMetrics.density
                                            subtitleOffsetX = (subtitleOffsetX + drag.x / density).coerceIn(-500f, 500f)
                                            subtitleOffsetY = (subtitleOffsetY + drag.y / density).coerceIn(-900f, 900f)
                                        }
                                    }
                            )
                        }
                    }
                    logoBitmap?.let { bitmap ->
                        Image(
                            bitmap = bitmap,
                            contentDescription = "الشعار — اسحب للتحريك واقرص للتكبير والتصغير",
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = logoOffsetX.dp, y = logoOffsetY.dp)
                                .size((54f * logoScale).dp)
                                .graphicsLayer(alpha = logoOpacity)
                                .pointerInput(Unit) {
                                    detectTransformGestures { _, pan, zoomChange, _ ->
                                        val density = context.resources.displayMetrics.density
                                        logoOffsetX = (logoOffsetX + pan.x / density).coerceIn(-350f, 350f)
                                        logoOffsetY = (logoOffsetY + pan.y / density).coerceIn(-600f, 600f)
                                        logoScale = (logoScale * zoomChange).coerceIn(0.2f, 3f)
                                    }
                                }
                                .padding(6.dp)
                        )
                    }
                    TextButton(onClick = { fullscreenPreview = false }, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                        Text("إغلاق ✕", color = Color.White)
                    }
                }
            }
        }
    }

    if (showExport) {
        var localPreset by remember { mutableStateOf(selectedPreset) }
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("تصدير AV1") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        studioPresets.forEach { p ->
                            FilterChip(
                                selected = localPreset == p,
                                onClick = { localPreset = p },
                                label = { Text(p.title, fontSize = 12.sp) }
                            )
                        }
                    }
                    if (localPreset.height == null) {
                        OutlinedTextField(customHeight, { customHeight = it.filter(Char::isDigit) }, label = { Text("الدقة الرأسية") }, singleLine = true)
                        OutlinedTextField(customCrf, { customCrf = it.filter(Char::isDigit) }, label = { Text("CRF") }, singleLine = true)
                    }
                    Text("الترميز: AV1 (SVT-AV1 إن توفر، وإلا libaom) • الصوت AAC", fontSize = 10.sp, color = Color.LightGray)
                    Text("التقدم: ${(exportProgress * 100).toInt()}%", fontSize = 11.sp)
                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
                    Text(status, fontSize = 11.sp, color = if (status.contains("فشل") || status.contains("تعذر") || status.contains("لم أجد")) Color(0xFFFF8A80) else Color(0xFFB0BEC5))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!exportBusy && exportProgress >= 1f) {
                        showExport = false
                    } else if (!exportBusy) {
                    selectedPreset = localPreset
                    val height = localPreset.height ?: customHeight.toIntOrNull()
                    val crf = localPreset.crf ?: customCrf.toIntOrNull()
                    if (height == null || height !in 144..4320 || crf == null || crf !in 0..63 || videoUri == null ||
                        (logoRemoveBackground && logoUri != null && logoBackgroundColor.length != 6)) {
                        status = if (logoRemoveBackground && logoUri != null && logoBackgroundColor.length != 6)
                            "أدخل لون خلفية صحيحاً بصيغة HEX من 6 خانات." else "تحقق من اختيار الفيديو والدقة (144–4320) و CRF (0–63)."
                    } else {
                        val profile = FfmpegExportEngine.Profile(localPreset.title, localPreset.height, localPreset.crf, localPreset.parallel)
                        saveProjectNow()
                        status = "يتم الآن فحص محرك AV1 وتجهيز التصدير..."
                        exportBusy = true
                        exportProgress = 0f
                        ffmpegEngine.exportAv1(
                            videoUri!!, profile, height, crf,
                            options = FfmpegExportEngine.RenderOptions(
                                trimStartMs = trimStart,
                                trimEndMs = if (durationMs > 0L && trimEnd >= durationMs) 0L else trimEnd,
                                removeStartMs = removeStartMs,
                                removeEndMs = removeEndMs,
                                aspect = aspect,
                                zoom = previewZoom,
                                offsetX = previewOffsetX,
                                offsetY = previewOffsetY,
                                cropLeft = if (cropApplied) cropLeft else 0f,
                                cropTop = if (cropApplied) cropTop else 0f,
                                cropWidth = if (cropApplied) cropWidth else 1f,
                                cropHeight = if (cropApplied) cropHeight else 1f,
                                subtitleUri = subtitleUri,
                                subtitleText = subtitleText,
                                subtitleSize = subtitleSize.toInt(),
                                subtitleColor = subtitleColor,
                                subtitleAlignment = subtitleAlignment,
                                subtitleMarginV = subtitleMarginV,
                                subtitleOffsetX = subtitleOffsetX,
                                subtitleOffsetY = subtitleOffsetY,
                                subtitlePreviewWidthDp = context.resources.displayMetrics.widthPixels / context.resources.displayMetrics.density,
                                subtitleBackground = subtitleBackground,
                                subtitleBackgroundOpacity = subtitleBackgroundOpacity,
                                subtitleOutline = subtitleOutline,
                                subtitleBold = subtitleBold,
                                subtitleItalic = subtitleItalic,
                                fontUri = if (applyFontToAll) fontUri else null,
                                fontFamily = if (applyFontToAll) fontFamily else "",
                                applyFontToAll = applyFontToAll,
                                logoUri = logoUri,
                                logoScale = logoScale,
                                logoOpacity = logoOpacity,
                                logoOffsetX = logoOffsetX,
                                logoOffsetY = logoOffsetY,
                                audioVolume = audioVolume,
                                musicUri = musicUri,
                                musicVolume = musicVolume,
                                brightness = brightness,
                                contrast = contrast,
                                saturation = saturation,
                                blur = blur,
                                sharpen = sharpen,
                                sepia = sepia,
                                logoRemoveBackground = logoRemoveBackground,
                                logoBackgroundColor = logoBackgroundColor,
                                logoSimilarity = logoSimilarity,
                                logoBlend = logoBlend,
                                overlayVideoUri = overlayVideoUri,
                                overlayScale = overlayScale,
                                overlayOpacity = overlayOpacity,
                                overlayOffsetX = overlayOffsetX,
                                overlayOffsetY = overlayOffsetY,
                                playbackSpeed = playbackSpeed,
                                fadeInMs = fadeInMs.toLong(),
                                fadeOutMs = fadeOutMs.toLong()
                            ),
                            progress = { value -> exportScope.launch { exportProgress = value } },
                            complete = { result -> exportScope.launch {
                                exportBusy = false
                                exportProgress = if (result.success) 1f else exportProgress
                                status = if (result.success) "${result.message}: ${result.output?.absolutePath}" else result.message
                            } }
                        )
                    }
                    }
                }, enabled = !exportBusy) {
                    Text(if (exportBusy) "جارٍ التصدير..." else if (exportProgress >= 1f) "تم التصدير — إغلاق" else "بدء التصدير")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (exportBusy) TextButton(onClick = { ffmpegEngine.cancel(); status = "تم طلب إيقاف التصدير." }) { Text("إيقاف التصدير") }
                    TextButton(onClick = { showExport = false }) { Text("إغلاق") }
                }
            }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("إعدادات البرنامج") },
            text = { Text("video M\nالمطور: موسى حسن موسى سليمان\nواجهة عربية • سمة ليلية\nالإصدار 0.7.0") },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("تم") } }
        )
    }
}

private fun makeColorKeyPreview(source: android.graphics.Bitmap, hex: String, similarity: Float, blend: Float): android.graphics.Bitmap {
    val target = runCatching { android.graphics.Color.parseColor("#" + hex.filter { it.isLetterOrDigit() }.take(6)) }
        .getOrDefault(android.graphics.Color.WHITE)
    val tr = android.graphics.Color.red(target).toFloat()
    val tg = android.graphics.Color.green(target).toFloat()
    val tb = android.graphics.Color.blue(target).toFloat()
    val threshold = similarity.coerceIn(0f, 1f) * 441f
    val feather = (blend.coerceIn(0f, 1f) * 120f).coerceAtLeast(1f)
    val bitmap = source.copy(android.graphics.Bitmap.Config.ARGB_8888, true) ?: return source
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    for (i in pixels.indices) {
        val p = pixels[i]
        val dr = android.graphics.Color.red(p) - tr
        val dg = android.graphics.Color.green(p) - tg
        val db = android.graphics.Color.blue(p) - tb
        val distance = kotlin.math.sqrt(dr * dr + dg * dg + db * db)
        val t = ((distance - (threshold - feather)) / (2f * feather)).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        val matte = (1f - smooth).coerceIn(0f, 1f)
        val alpha = (android.graphics.Color.alpha(p) * matte).toInt().coerceIn(0, 255)
        val sourceR = android.graphics.Color.red(p).toFloat()
        val sourceG = android.graphics.Color.green(p).toFloat()
        val sourceB = android.graphics.Color.blue(p).toFloat()
        val cleanR: Int
        val cleanG: Int
        val cleanB: Int
        if (matte > 0.12f) {
            cleanR = ((sourceR - tr * (1f - matte)) / matte).toInt().coerceIn(0, 255)
            cleanG = ((sourceG - tg * (1f - matte)) / matte).toInt().coerceIn(0, 255)
            cleanB = ((sourceB - tb * (1f - matte)) / matte).toInt().coerceIn(0, 255)
        } else {
            cleanR = sourceR.toInt(); cleanG = sourceG.toInt(); cleanB = sourceB.toInt()
        }
        pixels[i] = android.graphics.Color.argb(alpha, cleanR, cleanG, cleanB)
    }
    bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return bitmap
}

private fun parseStudioSubtitles(raw: String): List<StudioCue> {
    val clean = raw.replace("\r", "")
    val standard = clean.trim().split(Regex("\\n\\s*\\n")).mapNotNull { block ->
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val timeLine = lines.firstOrNull { it.contains("-->") } ?: return@mapNotNull null
        val parts = timeLine.split("-->")
        if (parts.size != 2) return@mapNotNull null
        val start = parseStudioTimestamp(parts[0].trim()) ?: return@mapNotNull null
        val end = parseStudioTimestamp(parts[1].trim().split(" ")[0]) ?: return@mapNotNull null
        val timeIndex = lines.indexOf(timeLine)
        val text = lines.drop(timeIndex + 1).joinToString("\n").replace(Regex("<[^>]+>"), "")
        if (text.isBlank()) null else StudioCue(start, end, text)
    }
    val ass = clean.lineSequence().filter { it.startsWith("Dialogue:", true) }.mapNotNull { line ->
        val fields = line.substringAfter(':').trim().split(',', limit = 10)
        if (fields.size < 10) return@mapNotNull null
        val start = parseStudioTimestamp(fields[1].trim()) ?: return@mapNotNull null
        val end = parseStudioTimestamp(fields[2].trim()) ?: return@mapNotNull null
        val text = fields[9].replace("\\N", "\n").replace(Regex("\\{[^}]*}"), "").trim()
        if (text.isBlank()) null else StudioCue(start, end, text)
    }.toList()
    return (standard + ass).sortedBy { it.startMs }
}

private fun parseStudioTimestamp(value: String): Long? {
    val clean = value.replace(',', '.')
    val p = clean.split(":")
    if (p.size != 3) return null
    val sec = p[2].toDoubleOrNull() ?: return null
    return ((p[0].toLongOrNull() ?: return null) * 3600_000L) +
        ((p[1].toLongOrNull() ?: return null) * 60_000L) + (sec * 1000).toLong()
}

private fun formatStudioTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    return "%02d:%02d".format(total / 60, total % 60)
}