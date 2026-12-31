package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.io.File
import kotlin.math.*

data class EqBand(val filter: Int, val frequency: Double, val gainDb: Double, val q: Double)

private class EqBiquad(rate: Int, band: EqBand) {
    private val b0:Double; private val b1:Double; private val b2:Double; private val a1:Double; private val a2:Double
    private val z1=DoubleArray(2); private val z2=DoubleArray(2)
    init {
        val f=band.frequency.coerceIn(20.0,rate/2.0*0.98); val w=2*PI*f/rate; val c=cos(w); val s=sin(w)
        val q=band.q.coerceIn(0.1,100.0); val alpha=s/(2*q); val g=band.gainDb.coerceIn(-24.0,24.0); val a=10.0.pow(g/40)
        val k=when(band.filter.coerceIn(0,6)) {
            0 -> doubleArrayOf((1-c)/2,1-c,(1-c)/2,1+alpha,-2*c,1-alpha)
            1 -> doubleArrayOf((1+c)/2,-(1+c),(1+c)/2,1+alpha,-2*c,1-alpha)
            2 -> doubleArrayOf(alpha,0.0,-alpha,1+alpha,-2*c,1-alpha)
            3 -> doubleArrayOf(1.0,-2*c,1.0,1+alpha,-2*c,1-alpha)
            4 -> doubleArrayOf(1+alpha*a,-2*c,1-alpha*a,1+alpha/a,-2*c,1-alpha/a)
            else -> { val beta=2*sqrt(a)*(s/2*sqrt(2.0));
                if(band.filter==5) doubleArrayOf(a*((a+1)-(a-1)*c+beta),2*a*((a-1)-(a+1)*c),a*((a+1)-(a-1)*c-beta),(a+1)+(a-1)*c+beta,-2*((a-1)+(a+1)*c),(a+1)+(a-1)*c-beta)
                else doubleArrayOf(a*((a+1)+(a-1)*c+beta),-2*a*((a-1)+(a+1)*c),a*((a+1)+(a-1)*c-beta),(a+1)-(a-1)*c+beta,2*((a-1)-(a+1)*c),(a+1)-(a-1)*c-beta)
            }
        }
        b0=k[0]/k[3]; b1=k[1]/k[3]; b2=k[2]/k[3]; a1=k[4]/k[3]; a2=k[5]/k[3]
    }
    fun process(v:DoubleArray,n:Int,ch:Int) { for(i in 0 until n) for(c in 0 until ch) { val ix=i*ch+c; val x=v[ix]; val y=b0*x+z1[c]; z1[c]=b1*x-a1*y+z2[c]; z2[c]=b2*x-a2*y; v[ix]=y } }
}

object EqDsp {
    fun apply(input:Pcm,bands:List<EqBand>,out:File,prog:Prog):Pcm {
        require(input.ch in 1..2) { "El ecualizador admite audio mono o estéreo" }
        val chain=bands.map { EqBiquad(input.rate,it) }; val ch=input.ch; val total=maxOf(1L,input.frames); var done=0L
        PcmReader(input.file,ch,Dsp.BLK).use { rd -> PcmWriter(out,ch).use { wr ->
            val buf=DoubleArray(Dsp.BLK*ch)
            while(true) { prog.check(); val n=rd.read(buf,0,Dsp.BLK); if(n<=0) break; chain.forEach{it.process(buf,n,ch)}; wr.write(buf,n*ch); done+=n; prog.report("Ecualizando el audio",minOf(99L,done*100/total).toInt()) }
            if(wr.clipped>0) Say.say("Aviso: el audio saturó; bajá los niveles")
        } }
        return Pcm(out,input.rate,ch)
    }
}

private data class EqControl(val title:String,val freq:Double,val filter:Int,val state:MutableIntState)

@Composable
fun EqualizerScreen(t:ToolCtx) {
    val bass=remember { mutableIntStateOf(67) }; val mids=remember { mutableIntStateOf(67) }; val treble=remember { mutableIntStateOf(67) }
    val player=rememberPlayer(t.item.uri,t.item.name)
    fun settings()=listOf(EqBand(5,150.0,(bass.intValue-67)*0.35,0.707),EqBand(4,1000.0,(mids.intValue-67)*0.35,1.0),EqBand(6,6000.0,(treble.intValue-67)*0.35,0.707))
    ScreenFrame("Ecualizador de 3 bandas",t.close) {
        Lbl("Ajustá graves, medios y agudos. Cada control va del 1 al 100; 67 es el nivel inicial y neutral. El audio original no se modifica.",15)
        PlayerPanel(player,seekButtons=false)
        listOf(EqControl("Graves",150.0,5,bass),EqControl("Medios",1000.0,4,mids),EqControl("Agudos",6000.0,6,treble)).forEach { control ->
            CardBox(if(control.title=="Medios") C_ORANGE else C_PURPLE) {
                Lbl("${control.title}: ${control.state.intValue} de 100${if(control.state.intValue==67) " · nivel inicial" else ""}",18)
                Slider(value=control.state.intValue.toFloat(),onValueChange={control.state.intValue=it.roundToInt().coerceIn(1,100)},valueRange=1f..100f,steps=98,
                    modifier=Modifier.fillMaxWidth().semantics { contentDescription="Nivel de ${control.title}, de 1 a 100" })
                Row(Modifier.fillMaxWidth()) {
                    Btn("Bajar ${control.title}",Modifier.weight(1f)){control.state.intValue=(control.state.intValue-1).coerceAtLeast(1)}
                    Btn("Subir ${control.title}",Modifier.weight(1f)){control.state.intValue=(control.state.intValue+1).coerceAtMost(100)}
                }
            }
        }
        Btn("Restablecer a 67",color=C_BTN){bass.intValue=67;mids.intValue=67;treble.intValue=67;Say.say("Graves, medios y agudos en 67")}
        Btn("Escuchar muestra",color=C_TEAL){player.pause();Preview.stop();val cfg=settings();val pos=player.pos.toLong();Jobs.run("Preparando muestra ecualizada",block={p->Ops.previewEqualizer(t.item.uri,pos,cfg,p)},onOk={f->if(!Preview.play(f))Say.say("No se pudo reproducir la muestra")})}
        Btn("Detener muestra"){Preview.stop();Say.say("Muestra detenida")}
        Btn("Exportar audio ecualizado",color=C_GREEN){Preview.stop();player.pause();val cfg=settings();exportEdit(t.item.name,"_ecualizado","Ecualizando audio",{p->Ops.equalizer(t.v,cfg,p)})}
    }
}
