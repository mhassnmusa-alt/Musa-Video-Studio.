package com.musa.videostudio

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MediaItem
import androidx.media3.ui.PlayerView
import androidx.compose.material3.Slider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class ExportPreset(val title: String, val height: Int, val crf: Int) {
    fun command(input: String, output: String) =
        """ffmpeg -y -i "$input" -vf "scale=-2:$height:flags=lanczos" -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 48k "$output""""
}

private data class Cue(val start: String, val end: String, var text: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MusaStudioApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusaStudioApp() {
    val context = LocalContext.current
    val bg = Color(0xFF0B1020)
    val panel = Color(0xFF151D32)
    val accent = Color(0xFF8B9CFF)
    var video by remember { mutableStateOf<Uri?>(null) }
    var subtitleName by remember { mutableStateOf("لم يتم استيراد ترجمة") }
    var subtitleText by remember { mutableStateOf("") }
    var fontName by remember { mutableStateOf("الخط الافتراضي") }
    var audioName by remember { mutableStateOf("لا يوجد صوت إضافي") }
    var logoName by remember { mutableStateOf("لا يوجد شعار") }
    var projectName by remember { mutableStateOf("مشروع جديد") }
    var projects by remember { mutableStateOf(listOf("مشروع جديد")) }
    var selectedPreset by remember { mutableStateOf("تصدير مضغوط 1080p للدونغهوا") }
    var customHeight by remember { mutableStateOf("1080") }
    var customCrf by remember { mutableStateOf("36") }
    var subtitleSize by remember { mutableStateOf("42") }
    var subtitleY by remember { mutableStateOf("88") }
    var logoScale by remember { mutableStateOf("18") }
    var logoX by remember { mutableStateOf("90") }
    var logoY by remember { mutableStateOf("8") }
    var cropLeft by remember { mutableStateOf("0") }
    var cropTop by remember { mutableStateOf("0") }
    var cropWidth by remember { mutableStateOf("100") }
    var cropHeight by remember { mutableStateOf("100") }
    var status by remember { mutableStateOf("جاهز لاستيراد ملفات المشروع") }
    var showExport by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            video = uri
            status = "تم تحميل الفيديو. يمكنك تشغيله ومعاينته أثناء التحرير."
        }
    }
    val player = remember(video) {
        ExoPlayer.Builder(context).build().apply {
            video?.let { setMediaItem(MediaItem.fromUri(it)); prepare() }
            playWhenReady = false
        }
    }
    var durationMs by remember { mutableLongStateOf(0L) }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(video) { durationMs = player.duration.coerceAtLeast(0L) }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            subtitleName = uri.lastPathSegment ?: "ملف ترجمة"
            subtitleText = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }.getOrElse { status = "تعذرت قراءة الملف: ${it.message}"; "" }
            status = "تم استيراد نص الترجمة ويمكنك تعديله في محرر النصوص."
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) fontName = uri.lastPathSegment ?: "خط مستورد"
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) audioName = uri.lastPathSegment ?: "ملف صوت"
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) logoName = uri.lastPathSegment ?: "صورة الشعار"
    }

    val presets = listOf(
        ExportPreset("تصدير مضغوط 1080p للدونغهوا",1080,36),
        ExportPreset("تصدير مضغوط 720p للدونغهوا",720,38),
        ExportPreset("تصدير مضغوط 1080p للأنمي",1080,38),
        ExportPreset("تصدير مضغوط 720p للأنمي",720,40)
    )

    MaterialTheme(colorScheme = darkColorScheme(
        primary = accent, background = bg, surface = panel,
        onBackground = Color.White, onSurface = Color.White
    )) {
        CompositionLocalProvider(LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            Scaffold(containerColor = bg, topBar = {
                TopAppBar(
                    title = { Column {
                        Text(if (editing) projectName else "MUSA VIDEO STUDIO", fontSize = 17.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                        Text(if (editing) "محرر الفيديو والترجمة" else "استوديو تحرير الفيديو", fontSize = 12.sp, color = Color.LightGray)
                    }},
                    navigationIcon = { if (editing) TextButton(onClick = { editing = false }) { Text("رجوع") } },
                    actions = { if (editing) TextButton(onClick = { showExport = true }) { Text("تصدير") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = bg)
                )
            }) { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 30.dp)
                ) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(22.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("مساحة العمل", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("المطور والمنتج: موسى حسن موسى سليمان", color = Color.LightGray, fontSize = 12.sp)
                                OutlinedTextField(projectName, { projectName = it }, label = { Text("اسم المشروع") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { projects = projects + projectName + " - نسخة"; status = "تم إنشاء نسخة مشروع مستقلة في قائمة الجلسة" }, modifier = Modifier.weight(1f)) { Text("تكرار المشروع") }
                                    OutlinedButton(onClick = { projects = projects + "مشروع ${projects.size + 1}"; projectName = projects.last() }, modifier = Modifier.weight(1f)) { Text("مشروع جديد") }
                                }
                                Text("المشاريع الحالية: ${projects.joinToString(" • ")}", fontSize = 11.sp, color = Color.LightGray)
                            }
                        }
                    }
                    item {
                        SectionCard("استيراد الوسائط", panel) {
                            Text(video?.lastPathSegment ?: "لم يتم اختيار فيديو", color = Color.LightGray, fontSize = 12.sp)
                            Button(onClick = { videoPicker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) { Text("اختيار فيديو") }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { subtitlePicker.launch(arrayOf("text/*","application/x-subrip","application/octet-stream")) }, modifier = Modifier.weight(1f)) { Text("استيراد ترجمة") }
                                OutlinedButton(onClick = { fontPicker.launch(arrayOf("font/*","application/octet-stream")) }, modifier = Modifier.weight(1f)) { Text("استيراد خط") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f)) { Text("إضافة صوت") }
                                OutlinedButton(onClick = { imagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) { Text("إضافة شعار") }
                            }
                            Text("الترجمة: $subtitleName", fontSize = 11.sp, color = Color.LightGray)
                            Text("الخط: $fontName", fontSize = 11.sp, color = Color.LightGray)
                            Text("الصوت: $audioName", fontSize = 11.sp, color = Color.LightGray)
                            Text("الشعار: $logoName", fontSize = 11.sp, color = Color.LightGray)
                        }
                    }
                    item {
                        SectionCard("معاينة الفيديو أثناء التحرير", panel) {
                            if (video == null) {
                                Box(Modifier.fillMaxWidth().height(210.dp).background(Color.Black, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    Text("استورد فيديو لعرضه هنا", color = Color.LightGray)
                                }
                            } else {
                                AndroidView(modifier = Modifier.fillMaxWidth().height(230.dp),
                                    factory = { viewContext -> PlayerView(viewContext).apply { this.player = player; useController = true } },
                                    update = { it.player = player })
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { if (player.isPlaying) player.pause() else player.play() }) { Text(if (player.isPlaying) "إيقاف مؤقت" else "تشغيل") }
                                    OutlinedButton(onClick = { player.seekTo(0) }) { Text("البداية") }
                                    Text("${player.currentPosition / 1000} ث", color = Color.LightGray)
                                }
                                Slider(value = if (durationMs > 0) (player.currentPosition.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                                    onValueChange = { fraction -> if (durationMs > 0) player.seekTo((durationMs * fraction).toLong()) })
                                Text("المعاينة تعمل على الفيديو الأصلي دون إنشاء نسخة إضافية.", fontSize = 11.sp, color = Color.LightGray)
                            }
                        }
                    }
                    item {
                        SectionCard("محرر الترجمة والأنماط", panel) {
                            OutlinedTextField(subtitleText, { subtitleText = it }, modifier = Modifier.fillMaxWidth().height(150.dp), label = { Text("نص الترجمة (يمكن تعديله)") })
                            NumberField("حجم الخط", subtitleSize) { subtitleSize = it }
                            NumberField("موضع الترجمة الرأسي %", subtitleY) { subtitleY = it }
                            Text("إعدادات النمط: الحجم والموضع محفوظان ضمن إعدادات المشروع. تطبيق الأنماط على جميع الأسطر أو السطر المحدد يحتاج محرّك تركيب الترجمة.", fontSize = 11.sp, color = Color.LightGray)
                        }
                    }
                    item {
                        SectionCard("القص وتغيير أبعاد الفيديو", panel) {
                            Text("قيم القص بالنسبة المئوية من إطار الفيديو", fontSize = 12.sp, color = Color.LightGray)
                            NumberField("بداية القص من اليسار %", cropLeft) { cropLeft = it }
                            NumberField("بداية القص من الأعلى %", cropTop) { cropTop = it }
                            NumberField("عرض منطقة القص %", cropWidth) { cropWidth = it }
                            NumberField("ارتفاع منطقة القص %", cropHeight) { cropHeight = it }
                            Text("يمكن حفظ نسب أبعاد شائعة: 16:9، 9:16، 1:1، 4:3، 21:9. المعاينة والسحب المباشر والتقسيم على المخطط الزمني ضمن مراحل المحرّك التالية.", fontSize = 11.sp, color = Color.LightGray)
                        }
                    }
                    item {
                        SectionCard("الشعار والعلامة المائية", panel) {
                            NumberField("حجم الشعار %", logoScale) { logoScale = it }
                            NumberField("الموضع الأفقي %", logoX) { logoX = it }
                            NumberField("الموضع الرأسي %", logoY) { logoY = it }
                            Text("إزالة الخلفية مع الحفاظ على حواف PNG تتطلب معالجة شفافية/قصّاً دقيقاً؛ لم يتم تفعيلها في هذه النسخة بعد.", fontSize = 11.sp, color = Color.LightGray)
                        }
                    }
                    item {
                        SectionCard("تصدير AV1 المضغوط", panel) {
                            presets.forEach { preset ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = selectedPreset == preset.title, onClick = { selectedPreset = preset.title })
                                    Text(preset.title, fontSize = 13.sp)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedPreset == "تصدير مضغوط مخصص", onClick = { selectedPreset = "تصدير مضغوط مخصص" })
                                Text("تصدير مضغوط مخصص")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NumberField("الدقة", customHeight, Modifier.weight(1f)) { customHeight = it }
                                NumberField("CRF", customCrf, Modifier.weight(1f)) { customCrf = it }
                            }
                            OutlinedButton(onClick = { showExport = true }, modifier = Modifier.fillMaxWidth()) { Text("عرض أمر التصدير") }
                            Text("تنبيه: لا يبدأ الضغط فعلياً حتى تضمين نسخة FFmpeg متوافقة تحتوي libsvtav1 والتحقق منها على الجهاز.", color = Color(0xFFFFCC80), fontSize = 11.sp)
                        }
                    }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A43))) {
                            Column(Modifier.padding(14.dp)) {
                                Text("حالة المشروع", fontWeight = FontWeight.Bold)
                                Text(status, color = Color.LightGray, fontSize = 12.sp)
                            }
                        }
                    }
                    item {
                        Text("Musa Video Studio • الإصدار التأسيسي 0.1.0", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    if (showExport) {
        val chosen = presets.firstOrNull { it.title == selectedPreset }
        val h = chosen?.height ?: customHeight.toIntOrNull() ?: 1080
        val crf = chosen?.crf ?: customCrf.toIntOrNull() ?: 36
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("إعداد التصدير") },
            text = { Text("ffmpeg -y -i input.mp4 -vf \"scale=-2:$h:flags=lanczos\" -c:v libsvtav1 -preset 6 -crf $crf -c:a aac -b:a 48k output.mp4") },
            confirmButton = { TextButton(onClick = { showExport = false; status = "تم إعداد قيم التصدير. التنفيذ ينتظر دمج محرّك FFmpeg." }) { Text("حسناً") } },
            dismissButton = { TextButton(onClick = { showExport = false }) { Text("إغلاق") } }
        )
    }
}

@Composable
private fun SectionCard(title: String, color: Color, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = color), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            content()
        })
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, modifier = modifier, label = { Text(label, fontSize = 11.sp) }, singleLine = true)
}
