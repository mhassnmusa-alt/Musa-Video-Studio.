package com.musa.videostudio

import android.net.Uri
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BG=Color(0xFF0A0D15)
private val PANEL=Color(0xFF171D2A)
private val ACCENT=Color(0xFF9B86FF)

class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{StudioApp()}}
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable private fun StudioApp(){
 val ctx=LocalContext.current
 val scope=rememberCoroutineScope()
 val projectStore=remember(ctx){ProjectStore(ctx)}
 var projectId by remember{mutableStateOf(java.util.UUID.randomUUID().toString())}
 var videoUri by remember{mutableStateOf<Uri?>(null)}
 var source by remember{mutableStateOf<File?>(null)}
 var timelineClips by remember{mutableStateOf(listOf<TimelineClip>())}
 var timelineEdited by remember{mutableStateOf(false)}
 var selectedClipId by remember{mutableStateOf("main-video")}
 var clipTrimIn by remember{mutableStateOf("0")}
 var clipTrimOut by remember{mutableStateOf("0")}
 var selectedCueIndex by remember{mutableIntStateOf(-1)}
 var cueText by remember{mutableStateOf("")}
 var cueStart by remember{mutableStateOf("0")}
 var cueEnd by remember{mutableStateOf("0")}
 var subtitle by remember{mutableStateOf("")}
 var subtitleName by remember{mutableStateOf("لا توجد ترجمة")}
 var subtitleCues by remember{mutableStateOf(emptyList<SubtitleCue>())}
 var fontName by remember{mutableStateOf("خط النظام")}
 var subtitleFontFamilyName by remember{mutableStateOf("")}
 var defaultSubtitleFamilyName by remember{mutableStateOf("Arial")}
 var importedFontFamily by remember{mutableStateOf<FontFamily>(FontFamily.Default)}
 var logoName by remember{mutableStateOf("لا يوجد شعار")}
 var logoFile by remember{mutableStateOf<File?>(null)}
 var logoBusy by remember{mutableStateOf(false)}
 var audioName by remember{mutableStateOf("لا يوجد صوت")}
 var audioFile by remember{mutableStateOf<File?>(null)}
 var trimStart by remember{mutableStateOf("0")}
 var trimEnd by remember{mutableStateOf("")}
 var canvasRatio by remember{mutableStateOf(CanvasRatio.ORIGINAL)}
 var canvasFit by remember{mutableStateOf(CanvasFit.FIT)}
 var cropX by remember{mutableIntStateOf(50)}
 var cropY by remember{mutableIntStateOf(50)}
 var videoEffect by remember{mutableStateOf(VideoEffect.NONE)}
 var fadeIn by remember{mutableStateOf("0")}
 var fadeOut by remember{mutableStateOf("0")}
 var transitionType by remember{mutableStateOf(TransitionType.NONE)}
 var transitionDuration by remember{mutableStateOf("500")}
 var mode by remember{mutableStateOf(ExportMode.DONGHUA_1080)}
 var height by remember{mutableStateOf("1080")}
 var crf by remember{mutableStateOf("36")}
 var fontSize by remember{mutableStateOf("42")}
 var subY by remember{mutableStateOf("88")}
 var subtitleColor by remember{mutableStateOf("FFFFFF")}
 var subtitleBold by remember{mutableStateOf(false)}
 var logoSize by remember{mutableStateOf("18")}
 var logoX by remember{mutableStateOf("90")}
 var logoY by remember{mutableStateOf("8")}
 var logoOpacity by remember{mutableFloatStateOf(1f)}
 var addedAudioVolume by remember{mutableFloatStateOf(1f)}
 var sourceAudioVolume by remember{mutableFloatStateOf(1f)}
 var status by remember{mutableStateOf("اختر فيديو للبدء")}
 var encoder by remember{mutableStateOf("جارٍ فحص FFmpeg…")}
 var running by remember{mutableStateOf(false)}
 var exportProgress by remember{mutableFloatStateOf(0f)}
 var playhead by remember{mutableLongStateOf(0L)}
 var projectName by remember{mutableStateOf("مشروع جديد")}
 val logoBitmap=remember(logoFile){logoFile?.let{runCatching{BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap()}.getOrNull()}}
 val previewSubtitleColor=remember(subtitleColor){runCatching{Color(android.graphics.Color.parseColor("#$subtitleColor"))}.getOrDefault(Color.White)}
 val projects=remember(projectStore){mutableStateListOf<Pair<String,String>>().apply{addAll(projectStore.list())}}
 fun refreshProjects(){projects.clear();projects.addAll(projectStore.list())}
 fun reflowClips(items:List<TimelineClip>):List<TimelineClip>{var cursor=0L;return items.map{clip->val length=(clip.sourceOutMs-clip.sourceInMs).coerceAtLeast(0L);clip.copy(startMs=cursor,endMs=cursor+length).also{cursor+=length}}}
 fun ensureDefaultFonts():String{
  val dir=File(ctx.filesDir,"fonts").apply{mkdirs()}
  val candidates=listOf(
   "/system/fonts/NotoSansArabic-Regular.ttf" to "Noto Sans Arabic",
   "/system/fonts/NotoSansArabicUI-Regular.ttf" to "Noto Sans Arabic UI",
   "/system/fonts/NotoNaskhArabic-Regular.ttf" to "Noto Naskh Arabic",
   "/system/fonts/NotoSans-Regular.ttf" to "Noto Sans",
   "/system/fonts/Roboto-Regular.ttf" to "Roboto",
   "/system/fonts/DroidSansFallback.ttf" to "Droid Sans Fallback"
  )
  val found=candidates.firstOrNull{File(it.first).isFile}?:return "Arial"
  val sourceFont=File(found.first)
  val target=File(dir,"system_fallback_"+sourceFont.name)
  if(!target.isFile)sourceFont.copyTo(target,overwrite=true)
  return found.second
 }
 val player=remember(videoUri){ExoPlayer.Builder(ctx).build().apply{videoUri?.let{setMediaItem(MediaItem.fromUri(it));prepare()};playWhenReady=false}}
 DisposableEffect(player){onDispose{player.release()}}
 val videoPick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->
  if(u!=null){
   status="جارٍ استيراد الفيديو إلى مساحة المشروع…"
   scope.launch{
    val result=withContext(Dispatchers.IO){runCatching{
     runCatching{ctx.contentResolver.takePersistableUriPermission(u,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
     val dir=File(ctx.filesDir,"project_media").apply{mkdirs()}
     val ext=(u.lastPathSegment?: "video.mp4").substringAfterLast(".", "mp4").replace(Regex("[^A-Za-z0-9]"),"").ifBlank{"mp4"}
     val f=File(dir,projectId+"_source."+ext)
     val stream=ctx.contentResolver.openInputStream(u)?:error("تعذر فتح ملف الفيديو")
     stream.use{input->FileOutputStream(f).use{input.copyTo(it)}}
     f
    }}
    result.onSuccess{f->videoUri=u;source=f;timelineClips=emptyList();timelineEdited=false;selectedClipId="main-video";status="تم استيراد الفيديو وحفظ نسخة دائمة للمشروع"}
     .onFailure{status="تعذر تجهيز الفيديو: ${it.message}"}
   }
  }
 }
 val addClipPick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null){
  status="جارٍ إضافة فيديو إلى المخطط الزمني…"
  scope.launch{
   val result=withContext(Dispatchers.IO){runCatching{
    val dir=File(ctx.filesDir,"project_media").apply{mkdirs()}
    val ext=(u.lastPathSegment?:"clip.mp4").substringAfterLast(".","mp4").replace(Regex("[^A-Za-z0-9]"),"").ifBlank{"mp4"}
    val id=java.util.UUID.randomUUID().toString()
    val f=File(dir,projectId+"_clip_"+id+"."+ext)
    val stream=ctx.contentResolver.openInputStream(u)?:error("تعذر فتح ملف الفيديو الإضافي")
    stream.use{input->FileOutputStream(f).use{input.copyTo(it)}}
    val retriever=MediaMetadataRetriever()
    val duration=try{retriever.setDataSource(f.absolutePath);retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L}finally{retriever.release()}
    require(duration>0L){"تعذر قراءة مدة الفيديو الإضافي"}
    Triple(f,duration,id)
   }}
   result.onSuccess{(f,duration,id)->
    val existing=timelineClips.ifEmpty{
     val firstDuration=player.duration
     if(source!=null&&firstDuration>0L)listOf(TimelineClip("main-video",source!!.absolutePath,0,0L,firstDuration,0L,firstDuration,"video")) else emptyList()
    }
    if(existing.isEmpty())status="انتظر حتى تكتمل معاينة الفيديو الأول ثم أضف فيديو آخر" else{
     val ordered=reflowClips(existing)
     val start=ordered.lastOrNull()?.endMs?:0L
     timelineClips=ordered+TimelineClip(id,f.absolutePath,0,start,start+duration,0L,duration,"video")
     timelineEdited=true;selectedClipId=id;source=f;videoUri=Uri.fromFile(f)
     status="تمت إضافة الفيديو إلى المسار الزمني"
    }
   }.onFailure{status="تعذرت إضافة الفيديو: ${it.message}"}
  }
 }}
 val subPick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null){
  status="جارٍ استيراد ملف الترجمة…"
  scope.launch{
   val result=withContext(Dispatchers.IO){runCatching{
    val displayName=u.lastPathSegment?.substringAfterLast('/')?: "subtitle.srt"
    val ext=displayName.substringAfterLast('.', "").lowercase()
    require(ext in listOf("srt","ass","ssa","vtt","txt")){"الصيغ المدعومة: SRT وASS وSSA وVTT وTXT"}
    val content=ctx.contentResolver.openInputStream(u)?.bufferedReader(Charsets.UTF_8)?.use{it.readText()}?:error("تعذر فتح ملف الترجمة")
    displayName to content
   }}
   result.onSuccess{(displayName,content)->
    subtitleName=displayName
    subtitle=content
    subtitleCues=SubtitleParser.parse(content,displayName)
    if(displayName.substringAfterLast(".","").equals("txt",true)&&subtitleCues.isEmpty()&&content.isNotBlank()){
     subtitleCues=listOf(SubtitleCue(0L,player.duration.takeIf{it>0L}?:3_600_000L,content.trim()))
     subtitle=SubtitleParser.toSrt(subtitleCues);subtitleName="imported_text.srt"
    }
    selectedCueIndex=-1
    status=if(subtitleCues.isNotEmpty())"تم استيراد ${subtitleCues.size} مقطع ترجمة" else "تم فتح الملف لكن لم تُكتشف مقاطع ترجمة صالحة"
   }.onFailure{status="تعذرت قراءة الترجمة: ${it.message}"}
  }
 }}
 val fontPick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null){
  status="جارٍ استيراد الخط من الهاتف…"
  scope.launch{
   val result=withContext(Dispatchers.IO){runCatching{
    val displayName=u.lastPathSegment?.substringAfterLast('/')?: "font.ttf"
    val ext=displayName.substringAfterLast('.', "").lowercase()
    require(ext in listOf("ttf","otf","ttc")){"اختر ملف خط TTF أو OTF أو TTC"}
    val dir=File(ctx.filesDir,"fonts").apply{mkdirs()}
    val safeName=displayName.replace(Regex("[^A-Za-z0-9._-]"),"_")
    val f=File(dir,safeName)
    val input=ctx.contentResolver.openInputStream(u)?:error("تعذر فتح ملف الخط")
    input.use{stream->FileOutputStream(f).use{stream.copyTo(it)}}
    val typeface=Typeface.createFromFile(f)
    Triple(f,typeface,safeName)
   }}
   result.onSuccess{(f,typeface,safeName)->
    importedFontFamily=FontFamily(typeface)
    fontName=safeName
    subtitleFontFamilyName=safeName.substringBeforeLast(".")
    status="تم استيراد الخط وتفعيله للمعاينة؛ أدخل اسم عائلة الخط الصحيح لحرقه في الفيديو"
   }.onFailure{status="تعذر تثبيت الخط: ${it.message}"}
  }
 }}
 val logoPick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null){
  status="جارٍ استيراد الشعار…"
  scope.launch{val result=withContext(Dispatchers.IO){runCatching{
   val dir=File(ctx.filesDir,"logos").apply{mkdirs()}
   val ext=(u.lastPathSegment?: "logo.png").substringAfterLast('.', "png").lowercase().let{if(it in listOf("png","jpg","jpeg","webp","gif"))it else "png"}
   val f=File(dir,"logo_original."+ext)
   val stream=ctx.contentResolver.openInputStream(u)?:error("تعذر فتح ملف الشعار")
   stream.use{input->FileOutputStream(f).use{input.copyTo(it)}}
   f
  }}
   result.onSuccess{logoFile=it;logoName=it.name;status="تم استيراد الشعار وحفظ نسخة داخل التطبيق"}.onFailure{status="تعذر استيراد الشعار: ${it.message}"}
  }
 }}
 val audioPick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null){
  status="جارٍ استيراد ملف الصوت…"
  scope.launch{val result=withContext(Dispatchers.IO){runCatching{
   val dir=File(ctx.filesDir,"audio").apply{mkdirs()}
   val ext=(u.lastPathSegment?:"audio.m4a").substringAfterLast(".","m4a").replace(Regex("[^A-Za-z0-9]"),"").ifBlank{"m4a"}
   val f=File(dir,"music_"+projectId+"."+ext)
   val stream=ctx.contentResolver.openInputStream(u)?:error("تعذر فتح ملف الصوت")
   stream.use{input->FileOutputStream(f).use{input.copyTo(it)}}
   f
  }}
   result.onSuccess{audioFile=it;audioName=it.name;status="تم استيراد الصوت وتجهيزه للتصدير"}.onFailure{status="تعذر استيراد الصوت: ${it.message}"}
  }
 }}
 val savePick=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")){u->if(u!=null){
  val out=File(ctx.cacheDir,"musa_export.mp4")
  scope.launch{val result=withContext(Dispatchers.IO){runCatching{require(out.isFile&&out.length()>0L){"ملف التصدير غير موجود"};val target=ctx.contentResolver.openOutputStream(u)?:error("تعذر فتح وجهة الحفظ");target.use{o->out.inputStream().use{it.copyTo(o)}}}}
   result.onSuccess{status="تم حفظ الفيديو"}.onFailure{status="تعذر حفظ الناتج: ${it.message}"}
  }
 }}
 LaunchedEffect(Unit){defaultSubtitleFamilyName=withContext(Dispatchers.IO){runCatching{ensureDefaultFonts()}.getOrDefault("Arial")};FfmpegEngine.checkSvtAv1(ctx){_,msg->encoder=msg}}
 LaunchedEffect(player){while(true){playhead=player.currentPosition.coerceAtLeast(0L);delay(100)}}
 LaunchedEffect(selectedClipId,timelineClips){timelineClips.firstOrNull{it.id==selectedClipId}?.let{clipTrimIn=it.sourceInMs.toString();clipTrimOut=it.sourceOutMs.toString()}}
 LaunchedEffect(videoUri){if(videoUri!=null){repeat(80){if(player.duration>0L){val active=timelineClips.firstOrNull{it.id==selectedClipId};if(active!=null&&source?.absolutePath==active.sourceUri)player.seekTo(active.sourceInMs);if(timelineClips.isEmpty()){timelineClips=listOf(TimelineClip("main-video",source?.absolutePath.orEmpty(),0,0L,player.duration,0L,player.duration,"video"));selectedClipId="main-video"};return@LaunchedEffect};delay(250)}}}
 MaterialTheme(colorScheme=darkColorScheme(primary=ACCENT,background=BG,surface=PANEL)){
  CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl){
   Scaffold(containerColor=BG,topBar={TopAppBar(title={Column{Text("MUSA VIDEO STUDIO",fontWeight=FontWeight.Black);Text("موسى حسن موسى سليمان • محرر الفيديو",fontSize=11.sp,color=Color.LightGray)}},actions={TextButton(onClick={if(!running)savePick.launch("MusaVideoStudio.mp4")}){Text("حفظ الناتج")}},colors=TopAppBarDefaults.topAppBarColors(containerColor=BG))}){padding->
    LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal=13.dp),verticalArrangement=Arrangement.spacedBy(11.dp),contentPadding=PaddingValues(bottom=28.dp)){
     item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(onClick={videoPick.launch(arrayOf("video/*"))},Modifier.weight(1f)){Text("استيراد فيديو")};OutlinedButton(onClick={projectId=java.util.UUID.randomUUID().toString();projectName="مشروع جديد";videoUri=null;source=null;timelineClips=emptyList();timelineEdited=false;selectedClipId="main-video";subtitle="";subtitleCues=emptyList();subtitleName="لا توجد ترجمة";status="تم إنشاء مشروع جديد"},Modifier.weight(1f)){Text("مشروع جديد")}}}
     item{PanelCard("إدارة المشاريع"){OutlinedTextField(projectName,{projectName=it},label={Text("اسم المشروع")},modifier=Modifier.fillMaxWidth());Button(onClick={runCatching{val clips=timelineClips.ifEmpty{source?.takeIf{it.exists()}?.let{listOf(TimelineClip("main-video",it.absolutePath,0,0L,player.duration.coerceAtLeast(0L),0L,player.duration.coerceAtLeast(0L)))}?:emptyList()};projectStore.save(StudioProject(projectId,projectName,System.currentTimeMillis(),System.currentTimeMillis(),clips,subtitle,settings=mapOf("timelineEdited" to timelineEdited.toString(),"trimStart" to trimStart,"trimEnd" to trimEnd,"fontName" to fontName,"subtitleFontFamilyName" to subtitleFontFamilyName,"fontSize" to fontSize,"subY" to subY,"subtitleColor" to subtitleColor,"subtitleBold" to subtitleBold.toString(),"logoPath" to (logoFile?.absolutePath?: ""),"logoSize" to logoSize,"logoX" to logoX,"logoY" to logoY,"logoOpacity" to logoOpacity.toString(),"addedAudioVolume" to addedAudioVolume.toString(),"sourceAudioVolume" to sourceAudioVolume.toString(),"audioPath" to (audioFile?.absolutePath?: ""),"canvasRatio" to canvasRatio.name,"canvasFit" to canvasFit.name,"cropX" to cropX.toString(),"cropY" to cropY.toString(),"videoEffect" to videoEffect.name,"fadeIn" to fadeIn,"fadeOut" to fadeOut,"transitionType" to transitionType.name,"transitionDuration" to transitionDuration,"mode" to mode.name,"height" to height,"crf" to crf,"subtitleName" to subtitleName)));refreshProjects();status="تم حفظ المشروع محلياً داخل التطبيق"}.onFailure{status="تعذر حفظ المشروع: ${it.message}"}},modifier=Modifier.fillMaxWidth()){Text("حفظ المشروع")};if(projects.isEmpty())Text("لا توجد مشاريع محفوظة بعد",color=Color.LightGray,fontSize=11.sp);projects.forEach{p->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(p.second,fontWeight=FontWeight.Medium);Text(p.first.take(8),fontSize=9.sp,color=Color.LightGray)};TextButton(onClick={runCatching{val saved=projectStore.load(p.first);projectId=saved.id;projectName=saved.name;timelineClips=saved.clips;timelineEdited=saved.settings["timelineEdited"]=="true";selectedClipId=saved.clips.firstOrNull()?.id?:"main-video";subtitle=saved.subtitleText;subtitleName=saved.settings["subtitleName"]?:"subtitle.srt";subtitleCues=SubtitleParser.parse(subtitle,subtitleName);trimStart=saved.settings["trimStart"]?:"0";trimEnd=saved.settings["trimEnd"]?:"";fontName=saved.settings["fontName"]?:"خط النظام";subtitleFontFamilyName=saved.settings["subtitleFontFamilyName"]?.takeIf{it.isNotBlank()}?:if(fontName=="خط النظام")defaultSubtitleFamilyName else fontName.substringBeforeLast(".");runCatching{val ff=File(ctx.filesDir,"fonts/$fontName");if(ff.exists())importedFontFamily=FontFamily(Typeface.createFromFile(ff))};fontSize=saved.settings["fontSize"]?:"42";subY=saved.settings["subY"]?:"88";subtitleColor=saved.settings["subtitleColor"]?:"FFFFFF";subtitleBold=saved.settings["subtitleBold"]=="true";logoSize=saved.settings["logoSize"]?:"18";logoX=saved.settings["logoX"]?:"90";logoY=saved.settings["logoY"]?:"8";logoOpacity=saved.settings["logoOpacity"]?.toFloatOrNull()?:1f;addedAudioVolume=saved.settings["addedAudioVolume"]?.toFloatOrNull()?:1f;sourceAudioVolume=saved.settings["sourceAudioVolume"]?.toFloatOrNull()?:1f;logoFile=saved.settings["logoPath"]?.takeIf{it.isNotBlank()}?.let{File(it).takeIf{f->f.exists()}};logoName=logoFile?.name?:"لا يوجد شعار";audioFile=saved.settings["audioPath"]?.takeIf{it.isNotBlank()}?.let{File(it).takeIf{f->f.exists()}};audioName=audioFile?.name?:"لا يوجد صوت";canvasRatio=runCatching{CanvasRatio.valueOf(saved.settings["canvasRatio"]?:"ORIGINAL")}.getOrDefault(CanvasRatio.ORIGINAL);canvasFit=runCatching{CanvasFit.valueOf(saved.settings["canvasFit"]?:"FIT")}.getOrDefault(CanvasFit.FIT);cropX=saved.settings["cropX"]?.toIntOrNull()?.coerceIn(0,100)?:50;cropY=saved.settings["cropY"]?.toIntOrNull()?.coerceIn(0,100)?:50;videoEffect=runCatching{VideoEffect.valueOf(saved.settings["videoEffect"]?:"NONE")}.getOrDefault(VideoEffect.NONE);fadeIn=saved.settings["fadeIn"]?:"0";fadeOut=saved.settings["fadeOut"]?:"0";transitionType=runCatching{TransitionType.valueOf(saved.settings["transitionType"]?:"NONE")}.getOrDefault(TransitionType.NONE);transitionDuration=saved.settings["transitionDuration"]?:"500";mode=runCatching{ExportMode.valueOf(saved.settings["mode"]?:"DONGHUA_1080")}.getOrDefault(ExportMode.DONGHUA_1080);height=saved.settings["height"]?:"1080";crf=saved.settings["crf"]?:"36";val clip=saved.clips.firstOrNull{it.kind=="video" || it.id=="main-video"};if(clip!=null){val f=File(clip.sourceUri);if(f.exists()){source=f;videoUri=Uri.fromFile(f)}else{source=null;videoUri=null;status="فُتح المشروع لكن ملف الفيديو غير موجود"}}else{source=null;videoUri=null;status="تم فتح المشروع"}}.onFailure{status="تعذر فتح المشروع: ${it.message}"};if(status=="تم فتح المشروع")status="تم فتح المشروع: ${p.second}"}){Text("فتح")};TextButton(onClick={runCatching{val newId=java.util.UUID.randomUUID().toString();projectStore.duplicate(p.first,newId,p.second+" - نسخة");refreshProjects();status="تم إنشاء نسخة من المشروع"}.onFailure{status="تعذر نسخ المشروع: ${it.message}"}}){Text("نسخ")}}}}}
     item{PanelCard("معاينة الفيديو"){if(videoUri==null)Box(Modifier.fillMaxWidth().height(205.dp).background(Color.Black,RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){Text("استورد فيديو لعرضه",color=Color.LightGray)}else BoxWithConstraints(Modifier.fillMaxWidth().height(225.dp).background(Color.Black,RoundedCornerShape(14.dp))){
      val ratio=canvasRatio.ratio
      val containerRatio=maxWidth.value/225f
      val previewWidth=if(ratio==null||ratio>=containerRatio)maxWidth else 225.dp*ratio
      val previewHeight=if(ratio==null)225.dp else if(ratio>=containerRatio)previewWidth/ratio else 225.dp
      Box(Modifier.width(previewWidth).height(previewHeight).align(Alignment.Center)){
       AndroidView(modifier=Modifier.fillMaxSize(),factory={context->PlayerView(context).also{view->view.player=player;view.useController=true;view.resizeMode=if(canvasFit==CanvasFit.FILL)AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT}},update={it.player=player;it.resizeMode=if(canvasFit==CanvasFit.FILL)AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT})
       if(logoBitmap!=null){val w=previewWidth*((logoSize.toFloatOrNull()?:18f).coerceIn(1f,100f)/100f);Image(bitmap=logoBitmap,contentDescription="شعار المعاينة",contentScale=ContentScale.Fit,alpha=logoOpacity,modifier=Modifier.width(w).offset(x=(previewWidth-w)*((logoX.toFloatOrNull()?:90f).coerceIn(0f,100f)/100f),y=previewHeight*((logoY.toFloatOrNull()?:8f).coerceIn(0f,100f)/100f)))}
       val currentCue=subtitleCues.firstOrNull{playhead>=it.startMs&&playhead<=it.endMs}
       if(currentCue!=null)Text(currentCue.text,color=previewSubtitleColor,fontSize=(fontSize.toIntOrNull()?:42).coerceIn(8,96).sp,fontWeight=if(subtitleBold)FontWeight.Bold else FontWeight.Normal,fontFamily=importedFontFamily,modifier=Modifier.align(Alignment.BottomCenter).padding(bottom=(subY.toIntOrNull()?:70).coerceIn(0,300).dp))
      }
     };Text(source?.name?: "لا يوجد ملف مصدر",color=Color.LightGray,fontSize=11.sp);Text("المؤثر المختار: ${videoEffect.label} • يظهر تطبيقه النهائي بعد التصدير",fontSize=10.sp,color=Color.LightGray)}}
     item{PanelCard("المخطط الزمني متعدد المقاطع"){
      Text("المسار الرئيسي • ${timelineClips.size} مقطع",color=ACCENT,fontWeight=FontWeight.Bold)
      OutlinedButton(onClick={addClipPick.launch(arrayOf("video/*"))},enabled=source!=null,modifier=Modifier.fillMaxWidth()){Text("إضافة فيديو إلى المسار")}
      if(timelineClips.isEmpty())Text("استورد فيديو لإنشاء مقطع زمني.",color=Color.LightGray,fontSize=11.sp)
      timelineClips.forEachIndexed{index,clip->
       Card(colors=CardDefaults.cardColors(containerColor=if(clip.id==selectedClipId)Color(0xFF293B59) else Color(0xFF101722)),modifier=Modifier.fillMaxWidth()){
        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
         Column(Modifier.weight(1f)){Text("مقطع ${index+1}",fontWeight=FontWeight.Bold);Text("${clip.sourceInMs} – ${clip.sourceOutMs} ms",fontSize=10.sp,color=Color.LightGray)}
         RadioButton(selected=clip.id==selectedClipId,onClick={val file=File(clip.sourceUri);if(file.isFile){selectedClipId=clip.id;if(source?.absolutePath==file.absolutePath)player.seekTo(clip.sourceInMs)else{source=file;videoUri=Uri.fromFile(file)}}else status="ملف هذا المقطع غير موجود داخل مساحة المشروع"})
        }
       }
      }
      if(timelineClips.any{it.id==selectedClipId}){
       Text("قص المقطع المحدد",color=ACCENT,fontWeight=FontWeight.Bold)
       NumField("بداية المصدر للمقطع (ms)",clipTrimIn){clipTrimIn=it}
       NumField("نهاية المصدر للمقطع (ms)",clipTrimOut){clipTrimOut=it}
       OutlinedButton(onClick={
        val idx=timelineClips.indexOfFirst{it.id==selectedClipId}
        val clip=timelineClips.getOrNull(idx)
        val from=clipTrimIn.toLongOrNull()
        val to=clipTrimOut.toLongOrNull()
        if(clip==null||from==null||to==null||from<0L||to<=from||to>player.duration){
         status="أدخل بداية ونهاية صحيحتين داخل مدة الفيديو"
        }else{
         timelineClips=reflowClips(timelineClips.toMutableList().apply{set(idx,clip.copy(sourceInMs=from,sourceOutMs=to))})
         timelineEdited=true
         status="تم تطبيق قص المقطع المحدد مع إعادة ضبط ترتيب المقاطع"
        }
       },enabled=source!=null&&player.duration>0L,modifier=Modifier.fillMaxWidth()){Text("تطبيق قص المقطع")}
      }
      Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
       OutlinedButton(onClick={
        val clip=timelineClips.firstOrNull{it.id==selectedClipId}
        val cut=player.currentPosition.coerceAtLeast(0L)
        if(clip==null)status="اختر مقطعاً أولاً" else if(cut<=clip.sourceInMs||cut>=clip.sourceOutMs)status="حرّك المؤشر إلى داخل المقطع لتقسيمه" else{
         val idx=timelineClips.indexOfFirst{it.id==clip.id}
         val left=clip.copy(id=java.util.UUID.randomUUID().toString(),sourceOutMs=cut,endMs=clip.startMs+(cut-clip.sourceInMs))
         val right=clip.copy(id=java.util.UUID.randomUUID().toString(),startMs=left.endMs,sourceInMs=cut)
         timelineClips=reflowClips(timelineClips.toMutableList().apply{removeAt(idx);add(idx,right);add(idx,left)})
         selectedClipId=right.id;timelineEdited=true;status="تم تقسيم المقطع عند ${cut} ms"
        }
       },enabled=source!=null){Text("تقسيم عند المؤشر")}
       OutlinedButton(onClick={
        val idx=timelineClips.indexOfFirst{it.id==selectedClipId}
        if(idx<0)status="اختر مقطعاً" else{timelineClips=reflowClips(timelineClips.toMutableList().apply{removeAt(idx)});selectedClipId=timelineClips.firstOrNull()?.id?:"";timelineEdited=true;status="تم حذف المقطع من المخطط"}
       },enabled=timelineClips.isNotEmpty()){Text("حذف")}
      }
      Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
       OutlinedButton(onClick={val i=timelineClips.indexOfFirst{it.id==selectedClipId};if(i>0){timelineClips=reflowClips(timelineClips.toMutableList().apply{add(i-1,removeAt(i))});timelineEdited=true}},enabled=timelineClips.indexOfFirst{it.id==selectedClipId}>0){Text("تحريك لليسار")}
       OutlinedButton(onClick={val i=timelineClips.indexOfFirst{it.id==selectedClipId};if(i>=0&&i<timelineClips.lastIndex){timelineClips=reflowClips(timelineClips.toMutableList().apply{add(i+1,removeAt(i))});timelineEdited=true}},enabled=timelineClips.indexOfFirst{it.id==selectedClipId} in 0 until (timelineClips.size-1)){Text("تحريك لليمين")}
      }
      Text("المقاطع ستُرتّب وتُدمج أثناء التصدير. حذف المقطع لا يحذف الملف الأصلي.",fontSize=10.sp,color=Color.LightGray)
     }}
     item{PanelCard("المخطط الزمني والقص"){Text("موضع التشغيل: ${playhead} ms",color=ACCENT,fontSize=11.sp);LinearProgressIndicator(progress={if(player.duration>0)(playhead.toFloat()/player.duration).coerceIn(0f,1f) else 0f},modifier=Modifier.fillMaxWidth());Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){OutlinedButton(onClick={player.seekTo(0)},enabled=videoUri!=null){Text("البداية")};Button(onClick={if(player.isPlaying)player.pause() else player.play()},enabled=videoUri!=null){Text("تشغيل / إيقاف")}};if(timelineEdited){Text("تم تحرير المقاطع منفردة؛ استخدم حقول قص المقطع المحدد في المسار الزمني. القص العام للمصدر معطّل لتجنب تغيير جميع المقاطع.",fontSize=11.sp,color=Color.LightGray)}else{NumField("بداية القص بالمللي ثانية",trimStart){trimStart=it};NumField("نهاية القص بالمللي ثانية (اتركها فارغة للنهاية)",trimEnd){trimEnd=it};Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){OutlinedButton(onClick={trimStart=player.currentPosition.coerceAtLeast(0L).toString()},enabled=videoUri!=null){Text("تحديد بداية من الموضع الحالي")};OutlinedButton(onClick={trimEnd=player.currentPosition.coerceAtLeast(0L).toString()},enabled=videoUri!=null){Text("تحديد نهاية من الموضع الحالي")}};Text("سيُطبّق نطاق القص عند التصدير مع بقاء الملف الأصلي دون تغيير.",fontSize=11.sp,color=Color.LightGray)}}}
     item{PanelCard("استيراد الترجمة"){Button(onClick={subPick.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text("اختيار ملف ترجمة من الهاتف")};Text("الصيغ المدعومة: SRT / ASS / SSA / VTT / TXT",fontSize=10.sp,color=Color.LightGray);Text(subtitleName,color=Color.LightGray,fontSize=11.sp);Text("مقاطع الترجمة المكتشفة: ${subtitleCues.size}",color=ACCENT,fontSize=12.sp)}}
     item{PanelCard("تحرير الترجمة"){OutlinedButton(onClick={val start=player.currentPosition.coerceAtLeast(0L);val cue=SubtitleCue(start,start+2000L,"نص جديد");subtitleCues=subtitleCues+cue;subtitle=SubtitleParser.toSrt(subtitleCues);subtitleName="edited.srt";selectedCueIndex=subtitleCues.lastIndex;cueText=cue.text;cueStart=cue.startMs.toString();cueEnd=cue.endMs.toString()},enabled=videoUri!=null){Text("إضافة مقطع ترجمة عند موضع التشغيل")}
     subtitleCues.forEachIndexed{index,cue->OutlinedButton(onClick={selectedCueIndex=index;cueText=cue.text;cueStart=cue.startMs.toString();cueEnd=cue.endMs.toString()},modifier=Modifier.fillMaxWidth()){Text("${index+1}. ${cue.startMs}–${cue.endMs} ms  ${cue.text.take(75)}",fontSize=10.sp)}}
     if(selectedCueIndex in subtitleCues.indices){
      Text("تعديل المقطع رقم ${selectedCueIndex+1}",color=ACCENT,fontWeight=FontWeight.Bold)
      NumField("بداية المقطع بالمللي ثانية",cueStart){cueStart=it}
      NumField("نهاية المقطع بالمللي ثانية",cueEnd){cueEnd=it}
      OutlinedTextField(cueText,{cueText=it},modifier=Modifier.fillMaxWidth(),label={Text("نص المقطع")})
      Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
       Button(onClick={val a=cueStart.toLongOrNull();val b=cueEnd.toLongOrNull();if(a==null||b==null||a<0L||b<=a)status="توقيت المقطع غير صالح" else{subtitleCues=subtitleCues.toMutableList().also{it[selectedCueIndex]=it[selectedCueIndex].copy(startMs=a,endMs=b,text=cueText)};subtitle=SubtitleParser.toSrt(subtitleCues);subtitleName="edited.srt";status="تم تحديث مقطع الترجمة وحفظه بصيغة SRT"}},modifier=Modifier.weight(1f)){Text("تطبيق التعديل")}
       OutlinedButton(onClick={subtitleCues=subtitleCues.toMutableList().also{it.removeAt(selectedCueIndex)};subtitle=SubtitleParser.toSrt(subtitleCues);subtitleName="edited.srt";selectedCueIndex=-1;status="تم حذف مقطع الترجمة"},modifier=Modifier.weight(1f)){Text("حذف المقطع")}
      }
     }
     OutlinedTextField(subtitle,{subtitle=it;subtitleCues=SubtitleParser.parse(it,subtitleName);selectedCueIndex=-1},modifier=Modifier.fillMaxWidth().height(140.dp),label={Text("تعديل نص الترجمة")})}}
     item{PanelCard("استيراد الخط من الهاتف"){Button(onClick={fontPick.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text("اختيار ملف خط من الهاتف")};Text("الصيغ المدعومة: TTF / OTF / TTC",fontSize=10.sp,color=Color.LightGray);Text("ملف الخط النشط: $fontName",color=Color.LightGray,fontSize=11.sp);OutlinedTextField(subtitleFontFamilyName,{subtitleFontFamilyName=it},label={Text("اسم عائلة الخط داخل ملف الخط")},supportingText={Text("يُستخدم هذا الاسم عند حرق الترجمة. اتركه افتراضياً إذا لم تعرفه.")},modifier=Modifier.fillMaxWidth())
     Text("معاينة الخط العربي: موسى ستوديو لتحرير الفيديو",fontFamily=importedFontFamily,fontSize=fontSize.toIntOrNull()?.coerceIn(8,96)?.sp?:20.sp,color=previewSubtitleColor)
     NumField("حجم الخط",fontSize){fontSize=it};NumField("موضع الترجمة (MarginV)",subY){subY=it};NumField("لون الترجمة HEX دون #",subtitleColor){subtitleColor=it};Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=subtitleBold,onCheckedChange={subtitleBold=it});Text("خط عريض")};Text("سيتم حرق ملف الترجمة أثناء التصدير باستخدام الخطوط الموجودة في مجلد fonts.",fontSize=11.sp,color=Color.LightGray)}}
     item{PanelCard("الشعار والصوت"){OutlinedButton(onClick={logoPick.launch(arrayOf("image/*"))},modifier=Modifier.fillMaxWidth()){Text("إضافة شعار")};Text(logoName,color=Color.LightGray,fontSize=11.sp)
     OutlinedButton(onClick={
      val f=logoFile
      if(f==null)status="استورد الشعار أولاً" else {
       logoBusy=true
       val out=File(ctx.filesDir,"logos/logo_no_background.png")
       Thread{
        val result=runCatching{LogoBackgroundRemover.removeSolidEdgeBackground(f,out)}
        (ctx as? ComponentActivity)?.runOnUiThread{
         logoBusy=false
         result.onSuccess{logoFile=it;logoName=it.name;status="أزيلت الخلفية الموحدة وحُفظ الشعار بصيغة PNG شفافة"}
          .onFailure{status="تعذرت إزالة الخلفية: ${it.message}"}
        }
       }.start()
      }
     },enabled=logoFile!=null&&!logoBusy,modifier=Modifier.fillMaxWidth()){Text(if(logoBusy)"جارٍ إزالة الخلفية…" else "إزالة خلفية الشعار (دون إنترنت)")}
     Text("ملاحظة: إزالة الخلفية الحالية تعمل مع الخلفيات الموحدة المتصلة بالحواف، وليست إزالة ذكية للخلفيات المعقدة.",fontSize=10.sp,color=Color.LightGray)
     NumField("حجم الشعار %",logoSize){logoSize=it};NumField("موضع أفقي %",logoX){logoX=it};NumField("موضع رأسي %",logoY){logoY=it};Text("شفافية الشعار: ${(logoOpacity*100).toInt()}%",fontSize=11.sp);Slider(value=logoOpacity,onValueChange={logoOpacity=it},valueRange=0f..1f);OutlinedButton(onClick={audioPick.launch(arrayOf("audio/*"))},modifier=Modifier.fillMaxWidth()){Text("إضافة موسيقى أو صوت")};Text(audioName,color=Color.LightGray,fontSize=11.sp);Text("مستوى صوت الموسيقى: ${(addedAudioVolume*100).toInt()}%",fontSize=10.sp);Slider(value=addedAudioVolume,onValueChange={addedAudioVolume=it},valueRange=0f..3f);Text("مستوى صوت الفيديو الأصلي: ${(sourceAudioVolume*100).toInt()}%",fontSize=10.sp);Slider(value=sourceAudioVolume,onValueChange={sourceAudioVolume=it},valueRange=0f..3f);Text("يتم دمج الصوتين أثناء التصدير.",fontSize=10.sp,color=Color.LightGray)}}
     item{PanelCard("نسبة أبعاد الفيديو والاقتصاص"){CanvasRatio.values().forEach{ratio->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=canvasRatio==ratio,onClick={canvasRatio=ratio});Text(ratio.label,fontSize=12.sp)}};Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=canvasFit==CanvasFit.FIT,onClick={canvasFit=CanvasFit.FIT},label={Text("ملاءمة دون قص")});FilterChip(selected=canvasFit==CanvasFit.FILL,onClick={canvasFit=CanvasFit.FILL},label={Text("ملء مع اقتصاص")})};Text("موضع الإطار أفقي: $cropX%",fontSize=10.sp);Slider(value=cropX.toFloat(),onValueChange={cropX=it.toInt()},valueRange=0f..100f);Text("موضع الإطار رأسي: $cropY%",fontSize=10.sp);Slider(value=cropY.toFloat(),onValueChange={cropY=it.toInt()},valueRange=0f..100f);Text("موضع الاقتصاص يطبق عند التصدير. الوضع الأصلي يحافظ على إعدادات التصدير القياسية.",fontSize=10.sp,color=Color.LightGray)}}
     item{PanelCard("المؤثرات والانتقالات"){VideoEffect.values().forEach{effect->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=videoEffect==effect,onClick={videoEffect=effect});Text(effect.label,fontSize=12.sp)}};Divider(color=Color.DarkGray);Text("انتقال بين المقاطع",color=ACCENT,fontWeight=FontWeight.Bold);TransitionType.values().forEach{transition->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=transitionType==transition,onClick={transitionType=transition});Text(transition.label,fontSize=12.sp)}};NumField("مدة الانتقال بالمللي ثانية",transitionDuration){transitionDuration=it};NumField("مدة التلاشي عند بداية الفيديو بالمللي ثانية",fadeIn){fadeIn=it};NumField("مدة التلاشي عند نهاية الفيديو بالمللي ثانية",fadeOut){fadeOut=it};Text("تُطبّق المؤثرات والانتقالات عند وجود مقطعين أو أكثر أثناء التصدير.",fontSize=10.sp,color=Color.LightGray)}}
     item{PanelCard("تصدير AV1 المضغوط"){ExportMode.values().forEach{m->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=mode==m,onClick={mode=m});Text(m.label,fontSize=12.sp)}};Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(height,{height=it},label={Text("الدقة")},modifier=Modifier.weight(1f),singleLine=true);OutlinedTextField(crf,{crf=it},label={Text("CRF")},modifier=Modifier.weight(1f),singleLine=true)};Text(encoder,color=Color(0xFFFFCC80),fontSize=11.sp);Button(onClick={
      val src=source;val h=height.toIntOrNull();val c=crf.toIntOrNull()
      if(src==null)status="استورد فيديو أولاً" else if(timelineEdited&&timelineClips.isEmpty())status="المخطط الزمني فارغ؛ أضف مقطعاً أو أعد استيراد الفيديو" else if(h==null||h !in 144..4320||c==null||c !in 0..63)status="قيمة الدقة أو CRF غير صحيحة" else{
       running=true;exportProgress=0f;status="التحقق من مرمّز SVT-AV1…";val out=File(ctx.cacheDir,"musa_export.mp4")
       FfmpegEngine.checkSvtAv1(ctx){ok,msg->
        encoder=msg
        if(!ok){running=false;status=msg}else{
         val subFile=if(subtitle.isNotBlank()){
          val ext=subtitleName.substringAfterLast(".","srt").lowercase().let{if(it in listOf("srt","ass","ssa","vtt"))it else "srt"}
          File(ctx.cacheDir,"musa_subtitle.$ext").apply{writeText(subtitle,Charsets.UTF_8)}
         }else null
         val startMs=trimStart.toLongOrNull()?:0L
         val endMs=trimEnd.toLongOrNull()
         if(startMs<0L||(endMs!=null&&endMs<=startMs)){running=false;status="نطاق القص غير صالح"}
         else FfmpegEngine.export(ctx,src,out,mode,h,c,{fraction->exportProgress=fraction},{success,result->
          running=false
          if(success)exportProgress=1f
          status=result
          if(success)savePick.launch("MusaVideoStudio.mp4")
         },RenderSettings(
          trimStartMs=startMs,trimEndMs=endMs,timelineSegments=if(timelineEdited)timelineClips.map{RenderSegment(it.sourceInMs,it.sourceOutMs,it.sourceUri)}else emptyList(),subtitleFile=subFile,fontsDirectory=File(ctx.filesDir,"fonts"),
          subtitleSize=fontSize.toIntOrNull()?.coerceIn(8,160)?:42,
          subtitleMarginV=subY.toIntOrNull()?.coerceIn(0,2000)?:70,
          subtitleFontName=subtitleFontFamilyName.ifBlank{if(fontName=="خط النظام")defaultSubtitleFamilyName else fontName.substringBeforeLast(".")},subtitleColor=subtitleColor,subtitleBold=subtitleBold,
          logoFile=logoFile,logoOpacity=logoOpacity,addedAudioVolume=addedAudioVolume,sourceAudioVolume=sourceAudioVolume,logoSizePercent=logoSize.toIntOrNull()?.coerceIn(1,100)?:18,
          logoXPercent=logoX.toIntOrNull()?.coerceIn(0,100)?:90,
          logoYPercent=logoY.toIntOrNull()?.coerceIn(0,100)?:8,
          audioFile=audioFile,canvasRatio=canvasRatio,canvasFit=canvasFit,cropXPercent=cropX,cropYPercent=cropY,videoEffect=videoEffect,fadeInMs=(fadeIn.toLongOrNull()?:0L),fadeOutMs=(fadeOut.toLongOrNull()?:0L),transitionType=transitionType,transitionDurationMs=(transitionDuration.toLongOrNull()?:500L)
         ))
        }
       }
      }
     },enabled=!running,modifier=Modifier.fillMaxWidth()){Text("ابدأ تصدير AV1")};if(running || exportProgress>0f){Column(verticalArrangement=Arrangement.spacedBy(6.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(running)"جارٍ التصدير" else if(exportProgress>=1f)"اكتمل التصدير" else "آخر عملية تصدير",color=Color.White,fontSize=12.sp);Text("${(exportProgress*100).toInt()}%",color=Color(0xFF42A5F5),fontWeight=FontWeight.Bold)};LinearProgressIndicator(progress={exportProgress.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(8.dp),color=Color(0xFF2196F3),trackColor=Color(0xFF26384D),strokeCap= androidx.compose.ui.graphics.StrokeCap.Round)}};if(running){OutlinedButton(onClick={FfmpegEngine.cancel();running=false;status="تم طلب الإلغاء"},modifier=Modifier.fillMaxWidth()){Text("إلغاء")}}}}
     item{Text(status,color=Color.LightGray,fontSize=12.sp)}
    }
   }
  }
 }
}

@Composable private fun PanelCard(title:String,content:@Composable ColumnScope.()->Unit){Card(colors=CardDefaults.cardColors(containerColor=PANEL),shape=RoundedCornerShape(19.dp)){Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text(title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=17.sp);content()}}}
@Composable private fun NumField(label:String,value:String,onChange:(String)->Unit){OutlinedTextField(value,onChange,label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=true)}
