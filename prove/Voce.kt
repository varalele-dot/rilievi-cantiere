import it.rilievi.cantiere.*
import org.vosk.*
import java.io.File
import java.nio.*
fun wav(f:File):ShortArray{ val b=f.readBytes(); var i=12; while(true){ val id=String(b,i,4); val n=ByteBuffer.wrap(b,i+4,4).order(ByteOrder.LITTLE_ENDIAN).int; if(id=="data"){ val m=minOf(n,b.size-i-8)/2; val s=ShortArray(m); ByteBuffer.wrap(b,i+8,m*2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s); return s }; i+=8+n } }
fun main(a:Array<String>){
 LibVosk.setLogLevel(LogLevel.WARNINGS)
 val m=Model("vosk-model-small-it-0.22"); val sp=SpeakerModel("vosk-model-spk-0.4")
 if(a[0]=="comandi"){
  for(voce in File("frasi").listFiles()!!.sorted()) for(rumore in listOf("","_rumore")){
   println("=== ${voce.name}$rumore"); val o=Orecchio(m,sp,16000); val c=Comandi(); 
   for(l in File("prove/copione.txt").readLines().filter{it.isNotBlank()}){
     val pezzi=l.split("|").map{it.trim()}; val esiti=mutableListOf<String>()
     fun dai(s:ShortArray){ var i=0; while(i<s.size){ val n=minOf(1600,s.size-i); for(f in o.senti(s.copyOfRange(i,i+n),n,c.libero!=null)){ esiti.add("«${f.testo}» "+c.esegui(f.testo).joinToString(" | "){it.risposta}) }; i+=n } }
     for(p in pezzi){ val pausa=p.toDoubleOrNull(); if(pausa!=null) dai(ShortArray((pausa*16000).toInt()){ ((Math.random()-.5)*20).toInt().toShort() }) else dai(wav(File(voce,p.replace(" ","_")+rumore+".wav"))) }
     dai(ShortArray(16000*2){ ((Math.random()-.5)*20).toInt().toShort() })
     println("${l.padEnd(52)} -> ${esiti.joinToString("  ##  ")}")
   }}
 } else {
  // Distanze del timbro tra persone vere.
  data class E(val v:FloatArray,val q:Int,val t:String)
  val tutti=File("persone").listFiles()!!.filter{it.isDirectory}.sorted().associate{d-> d.name to d.listFiles()!!.filter{it.name.endsWith(".wav")}.sorted().take(30).flatMap{f-> val r=Recognizer(m,16000f); r.setSpeakerModel(sp); val s=wav(f); val out=mutableListOf<E>(); FiltroVoce(16000).applica(s,s.size)
     // interi, e tagliati corti come un comando
     for(taglio in listOf(s, s.copyOfRange(minOf(s.size/4,8000),minOf(s.size,minOf(s.size/4,8000)+24000)))){ r.reset(); r.acceptWaveForm(taglio,taglio.size); val j=org.json.JSONObject(r.finalResult); j.optJSONArray("spk")?.let{x->out.add(E(FloatArray(x.length()){x.getDouble(it).toFloat()},j.optInt("spk_frames"),j.optString("text")))} }; r.close(); out } }.filter{it.value.size>=14}
  println("persone ${tutti.size}")
  for((nome,fascia) in listOf("corte <120" to 0..119,"medie 120-250" to 120..250,"lunghe >250" to 251..9999)){
   val stessa=mutableListOf<Double>(); val altra=mutableListOf<Double>()
   for((k,v) in tutti){ val lunghi=v.filter{it.q>150}.take(6); if(lunghi.size<4) continue; val p=Timbro.media(lunghi.map{it.v}); v.filter{x->x !in lunghi && x.q in fascia}.forEach{stessa.add(Timbro.distanza(p,it.v))}; tutti.filter{it.key!=k}.values.forEach{o->o.filter{it.q in fascia}.take(6).forEach{altra.add(Timbro.distanza(p,it.v))}} }
   println("$nome: stessa=${stessa.size} altre=${altra.size}")
   for(s in listOf(.4,.5,.55,.6,.65,.7,.75,.8)) println("  soglia $s: passa io ${"%.1f".format(100.0*stessa.count{it<s}/maxOf(1,stessa.size))}%  passano altri ${"%.1f".format(100.0*altra.count{it<s}/maxOf(1,altra.size))}%")
  }
 }
}
