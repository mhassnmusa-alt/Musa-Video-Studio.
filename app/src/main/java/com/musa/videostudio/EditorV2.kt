package com.musa.videostudio

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlinx.coroutines.launch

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
fun AllVideoStudioApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("all_video_studio", 0) }
    var projectNames by remember { mutableStateOf(prefs.getStringSet("projects", setOf("مشروعي الأول"))!!.toList()) }
    var projectName by remember { mutableStateOf("مشروعي الأول") }
    val projectStore = remember { VideoProjectStore(context) }
    var project by remember { mutableStateOf(projectStore.loadLast() ?: VideoProject(name = projectName)) }
    var inEditor by remember { mutableStateOf(false) }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var musicUri by remember { mutableStateOf<Uri?>(null) }
    var musicVolume by remember { mutableFloatStateOf(0.65f) }
    var subtitleUri by remember { mutableStateOf<Uri?>(null) }
    var fontUri by remember { mutableStateOf<Uri?>(null) }
    var logoUri by remember { mutableStateOf<Uri?>(null) }
    var subtitleText by remember { mutableStateOf("") }
    var subtitleSize by remember { mutableFloatStateOf(22f) }
    var subtitleColor by remember { mutableStateOf("أبيض") }
    var aspect by remember { mutableStateOf("أصلي") }
    var effect by remember { mutableStateOf("أصلي") }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var transition by remember { mutableStateOf("بدون") }
    var rotation by remember { mutableIntStateOf(0) }
    var flipHorizontal by remember { mutableStateOf(false) }
    var flipVertical by remember { mutableStateOf(false) }
    var audioVolume by remember { mutableFloatStateOf(1f) }
    var logoKeyColor by remember { mutableStateOf("بدون") }
    var logoKeyStrength by remember { mutableFloatStateOf(0.18f) }
    var tool by remember { mutableStateOf("قص") }
    var status by remember { mutableStateOf("أنشئ مشروعاً ثم استورد فيديو للبدء") }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var trimStart by remember { mutableLongStateOf(0L) }
    var trimEnd by remember { mutableLongStateOf(0L) }
    var splitPoints by remember { mutableStateOf(listOf<Long>()) }
    var showExport by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(studioPresets.first()) }
    var customHeight by remember { mutableStateOf("1080") }
    var customCrf by remember { mutableStateOf("36") }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    val exportScope = rememberCoroutineScope()
    val ffmpegEngine = remember { FfmpegExportEngine(context) }
    var exportBusy by remember { mutableStateOf(false) }

    val exoPlayer = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(exoPlayer) { onDispose { exoPlayer.release() } }

    LaunchedEffect(project.id) {
        trimStart = project.trimStartMs
        trimEnd = project.trimEndMs
        aspect = project.aspect
        effect = project.effect
        playbackSpeed = project.speed
        rotation = project.rotation
        flipHorizontal = project.flipHorizontal
        flipVertical = project.flipVertical
        audioVolume = project.volume
        transition = project.transition
        subtitleText = project.subtitleText
        subtitleSize = project.subtitleSize.toFloat()
        subtitleColor = project.subtitleColor
        fontUri = project.fontUri?.let { Uri.parse(it) }
        logoUri = project.logoUri?.let { Uri.parse(it) }
        logoKeyColor = project.logoKeyColor
        logoKeyStrength = project.logoKeyStrength
        musicUri = project.musicUri?.let { Uri.parse(it) }
        musicVolume = project.musicVolume
        val savedAudio = project.tracks.firstOrNull { it.kind == TrackKind.AUDIO }?.clips?.lastOrNull()
        if (musicUri == null && savedAudio != null) musicUri = runCatching { Uri.parse(savedAudio.sourceUri) }.getOrNull()
        val savedClip = project.tracks.firstOrNull { it.kind == TrackKind.VIDEO }?.clips?.lastOrNull()
        if (savedClip != null) {
            val savedUri = runCatching { Uri.parse(savedClip.sourceUri) }.getOrNull()
            if (savedUri != null) {
                videoUri = savedUri
                exoPlayer.setMediaItem(MediaItem.fromUri(savedUri))
                exoPlayer.prepare()
                exoPlayer.pause()
            }
        }
    }

    LaunchedEffect(project.id, trimStart, trimEnd, aspect, effect, playbackSpeed, rotation, flipHorizontal, flipVertical,
        audioVolume, transition, subtitleText, subtitleSize, subtitleColor, fontUri, logoUri, logoKeyColor,
        logoKeyStrength, musicUri, musicVolume) {
        delay(500)
        val updated = project.copy(
            trimStartMs = trimStart, trimEndMs = trimEnd, aspect = aspect, effect = effect,
            speed = playbackSpeed, rotation = rotation, flipHorizontal = flipHorizontal, flipVertical = flipVertical,
            volume = audioVolume, transition = transition, subtitleText = subtitleText,
            subtitleSize = subtitleSize.toInt(), subtitleColor = subtitleColor,
            fontUri = fontUri?.toString(), logoUri = logoUri?.toString(),
            logoKeyColor = logoKeyColor, logoKeyStrength = logoKeyStrength,
            musicUri = musicUri?.toString(), musicVolume = musicVolume,
            updatedAt = System.currentTimeMillis()
        )
        project = updated
        projectStore.save(updated)
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            videoUri = uri
            val videoTrack = project.tracks.firstOrNull { it.kind == TrackKind.VIDEO } ?: project.tracks.first()
            val nextTimelineStart = videoTrack.clips.maxOfOrNull { it.timelineEndMs } ?: 0L
            val clip = TimelineClip(sourceUri = uri.toString(), trackId = videoTrack.id, timelineStartMs = nextTimelineStart, label = uri.lastPathSegment ?: "فيديو")
            projectStore.checkpoint(project)
            project = project.copy(tracks = project.tracks.map { if (it.id == videoTrack.id) it.copy(clips = it.clips + clip) else it }, updatedAt = System.currentTimeMillis())
            projectStore.save(project)
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.prepare()
            exoPlayer.pause()
            status = "تم تحميل الفيديو. شغّله وحرّك المؤشر على الخط الزمني."
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            musicUri = uri
            val audioTrack = project.tracks.firstOrNull { it.kind == TrackKind.AUDIO } ?: project.tracks.first()
            val audioClip = TimelineClip(sourceUri = uri.toString(), trackId = audioTrack.id, sourceEndMs = durationMs, label = uri.lastPathSegment ?: "موسيقى")
            projectStore.checkpoint(project)
            project = project.copy(tracks = project.tracks.map { if (it.id == audioTrack.id) it.copy(clips = it.clips + audioClip) else it }, updatedAt = System.currentTimeMillis())
            projectStore.save(project)
            status = "تم استيراد مسار الموسيقى؛ سيُمزج مع صوت الفيديو عند التصدير."
        }
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            subtitleUri = uri
            subtitleText = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }.getOrElse { status = "تعذرت قراءة ملف الترجمة: ${it.message}"; "" }
            status = "استوردت الترجمة. عدّل النص ثم راجع ظهوره في المعاينة."
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { fontUri = uri; status = "تم اختيار الخط؛ سيُمرّر إلى libass عند حرق الترجمة، أما معاينة الخط الحية فلم تُربط بعد." }
    }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { logoUri = uri; status = "تم اختيار الشعار. ملفات PNG الشفافة تحتفظ بقنوات ألفا." }
    }

    LaunchedEffect(videoUri) {
        if (videoUri != null) {
            while (true) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val d = exoPlayer.duration
                if (d > 0L) {
                    durationMs = d
                    if (trimEnd == 0L || trimEnd > d) trimEnd = d
                    val track = project.tracks.firstOrNull { it.kind == TrackKind.VIDEO }
                    val pending = track?.clips?.lastOrNull { it.sourceUri == videoUri.toString() && it.sourceEndMs == 0L }
                    if (track != null && pending != null) {
                        project = project.copy(tracks = project.tracks.map { t ->
                            if (t.id == track.id) t.copy(clips = t.clips.map { c -> if (c.id == pending.id) c.copy(sourceEndMs = d) else c }) else t
                        }, updatedAt = System.currentTimeMillis())
                        projectStore.save(project)
                    }
                }
                delay(200)
            }
        }
    }

    val cues = remember(subtitleText) { parseStudioSubtitles(subtitleText) }
    val activeCue = cues.lastOrNull { positionMs in it.startMs..it.endMs }
    val logoBitmap = remember(logoUri) {
        logoUri?.let { uri -> runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull() }
    }

    if (!inEditor) {
        Scaffold(
            containerColor = Color(0xFF080D19),
            topBar = {
                TopAppBar(
                    title = { Column {
                        Text("ALL VIDEO", fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Text("All video • محرر احترافي", fontSize = 11.sp, color = Color.LightGray)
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
                                    projectNames = (projectNames + projectName).distinct()
                                    prefs.edit().putStringSet("projects", projectNames.toSet()).apply()
                                    project = projectStore.list().firstOrNull { it.name == projectName } ?: VideoProject(name = projectName)
                                    projectStore.save(project)
                                    inEditor = true
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("إنشاء / فتح المشروع") }
                        }
                    }
                }
                item { Text("قائمة المشاريع", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                items(projectNames) { name ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2E)), onClick = {
                        projectName = name
                        project = projectStore.list().firstOrNull { it.name == name } ?: VideoProject(name = name)
                        projectStore.save(project)
                        inEditor = true
                    }) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(name)
                            Text("فتح ←", color = Color(0xFF9AAEFF))
                        }
                    }
                }
                item { Text("الإصدار 0.2 • واجهة تحرير قيد التطوير", color = Color.Gray, fontSize = 11.sp) }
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { projectStore.undo(project)?.let { project = it; projectStore.save(it); status = "تم التراجع" } }) { Text("↶") }
                            TextButton(onClick = { projectStore.redo(project)?.let { project = it; projectStore.save(it); status = "تمت الإعادة" } }) { Text("↷") }
                            Button(onClick = { showExport = true }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("تصدير") }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF080D19))
                )
            }
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    if (videoUri == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("معاينة الفيديو", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("استورد فيديو لعرضه هنا", color = Color.Gray, fontSize = 12.sp)
                            Button(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("استيراد فيديو") }
                        }
                    } else {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx -> PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            } },
                            update = { it.player = exoPlayer }
                        )
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (!activeCue?.text.isNullOrBlank()) {
                                Surface(color = Color(0x99000000), shape = RoundedCornerShape(5.dp)) {
                                    Text(activeCue!!.text, color = if (subtitleColor == "أصفر") Color.Yellow else Color.White, fontSize = subtitleSize.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                }
                            }
                            logoBitmap?.let { Image(bitmap = it, contentDescription = "الشعار", modifier = Modifier.size(54.dp).align(Alignment.End).padding(6.dp)) }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(formatStudioTime(positionMs), color = Color.White, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { exoPlayer.seekTo(0); positionMs = 0 }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("البداية") }
                        Button(onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(if (exoPlayer.isPlaying) "إيقاف" else "تشغيل") }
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
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            project.tracks.forEach { track ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(track.name, color = Color(0xFFB8C8E8), fontSize = 10.sp, modifier = Modifier.width(100.dp))
                                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (track.clips.isEmpty()) {
                                            Text("مسار فارغ", color = Color.DarkGray, fontSize = 10.sp)
                                        } else track.clips.forEach { clip ->
                                            Surface(color = when (track.kind) {
                                                TrackKind.VIDEO -> Color(0xFF294D83)
                                                TrackKind.AUDIO -> Color(0xFF315D4C)
                                                TrackKind.TEXT -> Color(0xFF75558D)
                                                TrackKind.OVERLAY -> Color(0xFF8A6338)
                                            }, shape = RoundedCornerShape(5.dp)) {
                                                Text(clip.label.ifBlank { "مقطع" }, color = Color.White, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (splitPoints.isNotEmpty()) Text("علامات التقسيم: " + splitPoints.joinToString { formatStudioTime(it) }, fontSize = 10.sp, color = Color(0xFF9AAEFF))
                    }
                }

                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("قص", "تقسيم", "نسبة الشاشة", "تدوير", "السرعة", "مؤثرات", "ترجمة", "الخطوط", "الشعار", "انتقالات", "صوت").forEach { label ->
                        FilterChip(selected = tool == label, onClick = { tool = label }, label = { Text(label) })
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2E))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (tool) {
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
                                    val track = project.tracks.firstOrNull { it.kind == TrackKind.VIDEO }
                                    val clip = track?.clips?.firstOrNull { positionMs > it.timelineStartMs && positionMs < it.timelineEndMs }
                                    if (track != null && clip != null) {
                                        val sourceCut = clip.sourceStartMs + ((positionMs - clip.timelineStartMs) * clip.speed).toLong()
                                        val left = clip.copy(sourceEndMs = sourceCut)
                                        val right = clip.copy(id = java.util.UUID.randomUUID().toString(), sourceStartMs = sourceCut, timelineStartMs = positionMs)
                                        projectStore.checkpoint(project)
                                        project = project.copy(tracks = project.tracks.map { t ->
                                            if (t.id == track.id) t.copy(clips = t.clips.flatMap { if (it.id == clip.id) listOf(left, right) else listOf(it) }) else t
                                        }, updatedAt = System.currentTimeMillis())
                                        projectStore.save(project)
                                        status = "تم تقسيم المقطع إلى جزأين عند ${formatStudioTime(positionMs)}"
                                    } else {
                                        splitPoints = (splitPoints + positionMs).distinct().sorted()
                                        status = "لا يوجد مقطع عند المؤشر؛ أضيفت علامة تقسيم فقط."
                                    }
                                }) { Text("تقسيم المقطع عند المؤشر") }
                                Text("يُقسّم المقطع داخل بيانات المشروع. إخراج جميع المسارات معاً ما زال ضمن بناء محرك التركيب.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "نسبة الشاشة" -> {
                                Text("نسبة وأبعاد الإطار", fontWeight = FontWeight.Bold)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("أصلي", "16:9", "9:16", "1:1", "4:3", "21:9").forEach { r -> FilterChip(selected = aspect == r, onClick = { aspect = r }, label = { Text(r) }) }
                                }
                            }
                            "تدوير" -> {
                                Text("تدوير الفيديو", fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(0, 90, 180, 270).forEach { angle ->
                                        FilterChip(selected = rotation == angle, onClick = { rotation = angle }, label = { Text("${angle}°") })
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected = flipHorizontal, onClick = { flipHorizontal = !flipHorizontal }, label = { Text("قلب أفقي") })
                                    FilterChip(selected = flipVertical, onClick = { flipVertical = !flipVertical }, label = { Text("قلب عمودي") })
                                }
                                Text("يُنفّذ التدوير والقلب فعلياً داخل سلسلة الفلاتر عند التصدير.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "السرعة" -> {
                                Text("سرعة الفيديو والصوت: ${"%.2f".format(playbackSpeed)}x", fontWeight = FontWeight.Bold)
                                Slider(value = playbackSpeed, onValueChange = { playbackSpeed = it }, valueRange = 0.5f..2f, steps = 5)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("0.5x بطيء", color = Color.LightGray, fontSize = 10.sp)
                                    Text("1x طبيعي", color = Color.LightGray, fontSize = 10.sp)
                                    Text("2x سريع", color = Color.LightGray, fontSize = 10.sp)
                                }
                                Text("تغيير السرعة يُطبّق على الفيديو والصوت عند التصدير. المعاينة الحية للسرعة قيد الربط.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "مؤثرات" -> {
                                Text("مؤثرات الصورة وتدرج الألوان", fontWeight = FontWeight.Bold)
                                val effects = listOf("أصلي", "رمادي", "سيبيا", "ألوان زاهية", "سينمائي", "ضبابي", "حدة")
                                effects.chunked(3).forEach { group ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        group.forEach { name ->
                                            FilterChip(selected = effect == name, onClick = { effect = name }, label = { Text(name) })
                                        }
                                    }
                                }
                                Text("تُطبّق المؤثرات فعلياً عبر FFmpeg عند التصدير. معاينة التأثير المباشرة قيد الربط.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "ترجمة" -> {
                                Button(onClick = { subtitlePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد ملف ترجمة") }
                                OutlinedTextField(subtitleText, { subtitleText = it }, modifier = Modifier.fillMaxWidth().height(110.dp), label = { Text("نص الترجمة (SRT / WebVTT)") })
                                Text("الحجم: ${subtitleSize.toInt()}", fontSize = 11.sp)
                                Slider(value = subtitleSize, onValueChange = { subtitleSize = it }, valueRange = 12f..48f)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = subtitleColor == "أبيض", onClick = { subtitleColor = "أبيض" }, label = { Text("أبيض") })
                                    FilterChip(selected = subtitleColor == "أصفر", onClick = { subtitleColor = "أصفر" }, label = { Text("أصفر") })
                                }
                                Text("عدد المقاطع المقروءة: ${cues.size}", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "الخطوط" -> {
                                Button(onClick = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد ملف خط TTF / OTF") }
                                Text(fontUri?.lastPathSegment ?: "لم يتم اختيار خط", color = Color.LightGray, fontSize = 11.sp)
                                Text("يُمرّر الخط المختار إلى FFmpeg/libass عند حرق الترجمة. تغيير الخط في المعاينة الحية لم يُفعّل بعد.", fontSize = 10.sp, color = Color.LightGray)
                            }
                            "الشعار" -> {
                                Button(onClick = { logoPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) { Text("استيراد شعار / علامة مائية") }
                                Text(logoUri?.lastPathSegment ?: "لم يتم اختيار شعار", color = Color.LightGray, fontSize = 11.sp)
                                Text("إزالة خلفية بلون موحّد (Chroma Key)", fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("بدون", "أبيض", "أسود", "أخضر").forEach { key ->
                                        FilterChip(selected = logoKeyColor == key, onClick = { logoKeyColor = key }, label = { Text(key) })
                                    }
                                }
                                Text("قوة إزالة اللون: ${(logoKeyStrength * 100).toInt()}%", color = Color.LightGray, fontSize = 10.sp)
                                Slider(value = logoKeyStrength, onValueChange = { logoKeyStrength = it }, valueRange = 0.02f..0.5f)
                                Text("هذه إزالة للون الخلفية المتجانس مع تنعيم الحواف، وليست إزالة ذكية للخلفيات المعقدة.", fontSize = 10.sp, color = Color.LightGray)
                            }
                            "انتقالات" -> {
                                Text("تأثيرات دخول وخروج المقطع", fontWeight = FontWeight.Bold)
                                listOf("بدون", "تلاشي للداخل", "تلاشي للخارج", "تلاشي للداخل والخارج").forEach { name ->
                                    FilterChip(selected = transition == name, onClick = { transition = name }, label = { Text(name) })
                                }
                                Text("تُطبّق تأثيرات التلاشي على الفيديو والصوت عند التصدير. الانتقالات بين مقطعين مختلفين تحتاج محرك تركيب متعدد المقاطع.", color = Color.LightGray, fontSize = 10.sp)
                            }
                            "صوت" -> {
                                Button(onClick = { musicPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text(if (musicUri == null) "استيراد موسيقى / مسار صوت" else "تغيير ملف الموسيقى") }
                                Text(musicUri?.lastPathSegment ?: "لم يتم اختيار مسار موسيقى", color = Color.LightGray, fontSize = 10.sp)
                                Text("مستوى الموسيقى: ${(musicVolume * 100).toInt()}%", fontWeight = FontWeight.Bold)
                                Slider(value = musicVolume, onValueChange = { musicVolume = it }, valueRange = 0f..2f, steps = 7)
                                Text("مستوى صوت الفيديو الأصلي: ${(audioVolume * 100).toInt()}%", fontWeight = FontWeight.Bold)
                                Slider(value = audioVolume, onValueChange = { audioVolume = it }, valueRange = 0f..2f, steps = 7)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("كتم", color = Color.LightGray, fontSize = 10.sp)
                                    Text("100%", color = Color.LightGray, fontSize = 10.sp)
                                    Text("200%", color = Color.LightGray, fontSize = 10.sp)
                                }
                                Text("يُمزج ملف الموسيقى مع صوت الفيديو عند التصدير. مزج عدة مسارات موسيقى مستقلة ما زال غير مكتمل.", color = Color.LightGray, fontSize = 10.sp)
                            }
                        }
                    }
                }
                Text(status, color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
        }
    }

    if (showExport) {
        var localPreset by remember { mutableStateOf(selectedPreset) }
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("تصدير AV1") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 440.dp)) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(studioPresets) { p ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = localPreset == p, onClick = { localPreset = p })
                                Text(p.title, fontSize = 12.sp)
                            }
                        }
                    }
                    if (localPreset.height == null) {
                        OutlinedTextField(customHeight, { customHeight = it.filter(Char::isDigit) }, label = { Text("الدقة الرأسية") }, singleLine = true)
                        OutlinedTextField(customCrf, { customCrf = it.filter(Char::isDigit) }, label = { Text("CRF") }, singleLine = true)
                    }
                    Text("الترميز المطلوب: libsvtav1 • preset 6 • AAC 48k", fontSize = 10.sp, color = Color.LightGray)
                    Text("التقدم: ${(exportProgress * 100).toInt()}%", fontSize = 11.sp)
                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.fillMaxWidth())
                    Text("يستخدم التطبيق مكتبة FFmpeg المضمّنة. لن يبدأ التصدير إلا إذا تأكد من وجود libsvtav1 فعلياً.", fontSize = 10.sp, color = Color(0xFFFFCC80))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedPreset = localPreset
                    val height = localPreset.height ?: customHeight.toIntOrNull()
                    val crf = localPreset.crf ?: customCrf.toIntOrNull()
                    if (height == null || height !in 144..4320 || crf == null || crf !in 0..63 || videoUri == null) {
                        status = "تحقق من اختيار الفيديو والدقة (144–4320) و CRF (0–63)."
                    } else {
                        val profile = FfmpegExportEngine.Profile(localPreset.title, localPreset.height, localPreset.crf, localPreset.parallel)
                        status = "يتم الآن فحص محرك AV1 وتجهيز التصدير..."
                        exportBusy = true
                        exportProgress = 0f
                        ffmpegEngine.exportAv1(
                            videoUri!!, profile, height, crf,
                            trimStartMs = trimStart, trimEndMs = trimEnd, aspect = aspect,
                            subtitleText = subtitleText, subtitleSize = subtitleSize.toInt(), subtitleColor = subtitleColor,
                            fontUri = fontUri, logoUri = logoUri, effect = effect, speed = playbackSpeed, transition = transition, rotation = rotation, flipHorizontal = flipHorizontal, flipVertical = flipVertical, volume = audioVolume, logoKeyColor = logoKeyColor, logoKeyStrength = logoKeyStrength, musicUri = musicUri, musicVolume = musicVolume,
                            progress = { value -> exportScope.launch { exportProgress = value } },
                            complete = { result -> exportScope.launch {
                                exportBusy = false
                                exportProgress = if (result.success) 1f else exportProgress
                                status = if (result.success) "${result.message}: ${result.output?.absolutePath}" else result.message
                            } }
                        )
                    }
                    showExport = false
                }) { Text(if (exportBusy) "جارٍ التصدير" else "بدء التصدير") }
            },
            dismissButton = { TextButton(onClick = { showExport = false }) { Text("إغلاق") } }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("إعدادات البرنامج") },
            text = { Text("All video\nالمطور: موسى حسن موسى سليمان\nواجهة عربية • سمة ليلية\nالإصدار 0.2 — بناء تجريبي") },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("تم") } }
        )
    }
}

private fun parseStudioSubtitles(raw: String): List<StudioCue> {
    val blocks = raw.replace("\r", "").trim().split(Regex("\\n\\s*\\n"))
    return blocks.mapNotNull { block ->
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val timeLine = lines.firstOrNull { it.contains("-->") } ?: return@mapNotNull null
        val parts = timeLine.split("-->")
        if (parts.size != 2) return@mapNotNull null
        val start = parseStudioTimestamp(parts[0].trim()) ?: return@mapNotNull null
        val end = parseStudioTimestamp(parts[1].trim().split(" ")[0]) ?: return@mapNotNull null
        val timeIndex = lines.indexOf(timeLine)
        val text = lines.drop(timeIndex + 1).joinToString("\n").replace(Regex("<[^>]+>"), "")
        if (text.isBlank()) null else StudioCue(start, end, text)
    }.sortedBy { it.startMs }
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