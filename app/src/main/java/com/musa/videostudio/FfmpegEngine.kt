package com.musa.videostudio
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

enum class ExportMode(val label:String,val height:Int?,val crf:Int?){
 DONGHUA_1080("تصدير مضغوط 1080p للدونغهوا",1080,36),
 DONGHUA_720("تصدير مضغوط 720p للدونغهوا",720,38),
 ANIME_1080("تصدير مضغوط 1080p للإنمي",1080,38),
 ANIME_720("تصدير مضغوط 720p للإنمي",720,40),
 CUSTOM("تصدير مضغوط مخصص",null,null), PARALLEL_2("ضغط متوازي ثنائي",null,null), PARALLEL_3("ضغط متوازي ثلاثي",null,null)
}
object FfmpegEngine {
 fun checkSvtAv1(done:(Boolean,String)->Unit){
  FFmpegKit.executeAsync("-hide_banner -encoders",{s->
   val found=ReturnCode.isSuccess(s.returnCode)&&s.output.orEmpty().contains("libsvtav1",true)
   done(found,if(found)"مرمّز SVT-AV1 متاح" else "FFmpeg مدمج، لكن libsvtav1 غير موجود في هذه الحزمة؛ تم إيقاف التصدير.")
  })
 }
 fun export(input:File,output:File,mode:ExportMode,customHeight:Int,customCrf:Int,progress:(Long)->Unit,complete:(Boolean,String)->Unit){
  if(mode==ExportMode.PARALLEL_2||mode==ExportMode.PARALLEL_3){complete(false,"الضغط المتوازي يحتاج تقطيع keyframes ومزامنة الصوت قبل الدمج؛ لم نفعّل تنفيذاً قد ينتج ملفاً تالفاً.");return}
  val h=mode.height?:customHeight;val c=mode.crf?:customCrf
  val cmd="-y -i ${q(input.absolutePath)} -vf \"scale=-2:$h:flags=lanczos\" -c:v libsvtav1 -preset 6 -crf $c -c:a aac -b:a 48k ${q(output.absolutePath)}"
  FFmpegKitConfig.enableStatisticsCallback{st->progress(st.time.toLong().coerceAtLeast(0))}
  FFmpegKit.executeAsync(cmd,{s->
   val ok=ReturnCode.isSuccess(s.returnCode)&&output.exists()&&output.length()>0
   complete(ok,if(ok)"اكتمل التصدير" else s.failStackTrace.orEmpty().ifBlank{s.allLogsAsString.orEmpty().takeLast(1200)})
  },null,{st->progress(st.time.toLong().coerceAtLeast(0))})
 }
 fun cancel()=FFmpegKit.cancel()
 private fun q(s:String)="\""+s.replace("\"","\\\"")+"\""
}