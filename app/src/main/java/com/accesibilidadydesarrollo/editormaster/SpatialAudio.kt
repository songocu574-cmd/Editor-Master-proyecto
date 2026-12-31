package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import java.io.File
import kotlin.math.*

data class SpatialOptions(val rotating:Boolean,val rpm:Double,val depth:Double,val width:Double,val center:Double,val reverse:Boolean,val distance:Double,val room:Double)

object SpatialDsp {
    fun apply(input:Pcm,opts:SpatialOptions,out:File,prog:Prog):Pcm {
        val normalized=if(input.ch==1) Dsp.convert(input,input.rate,2,Work.tmp("spatial_stereo.pcm"),prog,"Preparando audio estéreo") else input
        val stereo=normalized; val rate=stereo.rate; val ch=stereo.ch
        val frames=maxOf(1L,stereo.frames); val total=maxOf(1L,stereo.file.length()); var done=0L; var frame=0L
        val delayN=maxOf(1,(rate*0.09).toInt()); val delayL=DoubleArray(delayN); val delayR=DoubleArray(delayN); var delayAt=0
        val room=opts.room.coerceIn(0.0,60.0)/100.0; val distanceGain=1.0-0.65*opts.distance.coerceIn(0.0,100.0)/100.0
        PcmReader(stereo.file,ch,Dsp.BLK).use { rd -> PcmWriter(out,ch).use { wr ->
            val v=DoubleArray(Dsp.BLK*ch); val turns=opts.rpm.coerceIn(0.02,4.0)/60.0
            while(true) {
                prog.check(); val n=rd.read(v,0,Dsp.BLK); if(n<=0) break
                for(i in 0 until n) {
                    val phase=if(opts.rotating) 2*PI*frame/rate*turns*(if(opts.reverse)-1 else 1) else 0.0
                    val sweep=if(opts.rotating) sin(phase) else opts.center.coerceIn(-100.0,100.0)/100.0
                    val pan=(sweep*opts.depth.coerceIn(0.0,100.0)/100.0).coerceIn(-1.0,1.0)
                    val angle=(pan+1)*PI/4; val leftGain=cos(angle)*sqrt(2.0); val rightGain=sin(angle)*sqrt(2.0)
                    val width=opts.width.coerceIn(0.0,200.0)/100.0
                    val l=v[i*ch]; val r=if(ch>1)v[i*ch+1] else l
                    val mid=(l+r)*0.5; val side=(l-r)*0.5*width
                    val wl=mid+side; val wr=mid-side
                    val dryL=wl*leftGain*distanceGain; val dryR=wr*rightGain*distanceGain
                    val echoL=delayL[delayAt]; val echoR=delayR[delayAt]
                    delayL[delayAt]=dryL+echoR*room*0.35; delayR[delayAt]=dryR+echoL*room*0.35
                    delayAt=(delayAt+1)%delayN
                    v[i*ch]=dryL+echoL*room; if(ch>1)v[i*ch+1]=dryR+echoR*room
                    frame++
                }
                wr.write(v,n*ch); done+=n.toLong()*ch*2
                prog.report(if(opts.rotating) "Creando movimiento de audio 8D" else "Procesando audio espacial 3D",minOf(99L,done*100/total).toInt())
            }
            if(wr.clipped>0)Say.say("Aviso: el efecto espacial saturó el audio; bajá el volumen antes de exportar")
        } }
        return Pcm(out,rate,ch)
    }
}

@Composable
fun SpatialAudioScreen(is8d:Boolean,t:ToolCtx) {
    val rpm=remember { mutableStateOf(0.35) }; val depth=remember { mutableStateOf(85.0) }; val width=remember { mutableStateOf(130.0) }; val center=remember { mutableStateOf(0.0) }; val distance=remember { mutableStateOf(0.0) }; val room=remember { mutableStateOf(10.0) }
    var reverse by remember { mutableStateOf(false) }; val player=rememberPlayer(t.item.uri,t.item.name)
    val title=if(is8d) "Audio 8D" else "Audio 3D"
    fun cfg()=SpatialOptions(is8d,rpm.value,depth.value,width.value,center.value,reverse,distance.value,room.value)
    ScreenFrame(title,t.close) {
        Lbl(if(is8d) "El sonido se desplaza de un lado al otro. Ajustá velocidad, profundidad y anchura. Es un efecto estéreo, no audio binaural con seguimiento de cabeza." else "Ubicá el sonido en el panorama estéreo y ajustá profundidad y anchura. Es una espacialización estéreo por software, no reproduce una sala 3D con HRTF." ,15)
        PlayerPanel(player,seekButtons=false)
        if(is8d) CardBox(C_PURPLE) {
            Stepper("Rotaciones por minuto",rpm,{0.02},{4.0},listOf(0.02 to "muy lento",0.05 to "lento",0.1 to "0.1",0.25 to "0.25",0.5 to "0.5",1.0 to "1",2.0 to "2"),fmtv={"${num(it)} rpm"})
            Btn("Dirección: ${if(reverse) "antihoraria" else "horaria"}. Toca para cambiar"){reverse=!reverse;Say.say(if(reverse) "Dirección antihoraria" else "Dirección horaria")}
        } else CardBox(C_PURPLE) {
            Stepper("Posición izquierda o derecha",center,{ -100.0},{100.0},listOf(1.0 to "1",5.0 to "5",10.0 to "10",25.0 to "25"),fmtv={if(it==0.0) "centro" else if(it<0) "${num(abs(it))} a la izquierda" else "${num(it)} a la derecha"})
        }
        CardBox(C_TEAL) {
            Stepper("Distancia aparente",distance,{0.0},{100.0},listOf(1.0 to "1",5.0 to "5",10.0 to "10",25.0 to "25"),fmtv={"${num(it)} por ciento"})
            Stepper("Ambiente / eco corto",room,{0.0},{60.0},listOf(1.0 to "1",5.0 to "5",10.0 to "10",25.0 to "25"),fmtv={"${num(it)} por ciento"})
            Stepper("Profundidad del movimiento",depth,{0.0},{100.0},listOf(1.0 to "1",5.0 to "5",10.0 to "10",25.0 to "25"),fmtv={"${num(it)} por ciento"})
            Stepper("Anchura estéreo",width,{0.0},{200.0},listOf(1.0 to "1",5.0 to "5",10.0 to "10",25.0 to "25"),fmtv={"${num(it)} por ciento"})
        }
        Btn("Escuchar muestra",color=C_BLUE){player.pause();Preview.stop();val o=cfg();val pos=player.pos.toLong();Jobs.run("Preparando muestra $title",block={p->Ops.previewSpatial(t.item.uri,pos,o,p)},onOk={f->if(!Preview.play(f))Say.say("No se pudo reproducir la muestra")})}
        Btn("Detener muestra"){Preview.stop()}
        Btn("Exportar $title",color=C_GREEN){Preview.stop();player.pause();val o=cfg();exportEdit(t.item.name,if(is8d)"_8d" else "_3d",if(is8d)"Creando audio 8D" else "Procesando audio 3D",{p->Ops.spatial(t.v,o,p)})}
    }
}
