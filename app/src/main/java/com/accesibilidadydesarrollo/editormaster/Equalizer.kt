package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.io.File
import kotlin.math.*

data class EqBand(val filter: Int, val frequency: Double, val gainDb: Double, val q: Double)

/** RBJ biquad DSP, streaming mono/stereo PCM in bounded blocks. */
private class EqBiquad(rate: Int, band: EqBand) {
    private val b0: Double; private val b1: Double; private val b2: Double
    private val a1: Double; private val a2: Double
    private val z1 = DoubleArray(2); private val z2 = DoubleArray(2)
    init {
        val f=band.frequency.coerceIn(20.0,rate/2.0*0.98)
        val w=2.0*PI*f/rate; val c=cos(w); val s=sin(w)
        val q=band.q.coerceIn(0.1,100.0); val alpha=s/(2*q)
        // Web Audio interprets the Q parameter in dB for lowpass and highpass.
        val alphaRes=s/(2*10.0.pow(q/20.0))
        val g=band.gainDb.coerceIn(-24.0,24.0); val a=10.0.pow(g/40.0)
        val k=when(band.filter.coerceIn(0,6)) {
            0 -> doubleArrayOf((1-c)/2,1-c,(1-c)/2,1+alphaRes,-2*c,1-alphaRes)
            1 -> doubleArrayOf((1+c)/2,-(1+c),(1+c)/2,1+alphaRes,-2*c,1-alphaRes)
            2 -> doubleArrayOf(alpha,0.0,-alpha,1+alpha,-2*c,1-alpha)
            3 -> doubleArrayOf(1.0,-2*c,1.0,1+alpha,-2*c,1-alpha)
            4 -> doubleArrayOf(1+alpha*a,-2*c,1-alpha*a,1+alpha/a,-2*c,1-alpha/a)
            else -> {
                val beta=2*sqrt(a)*(s/2*sqrt(2.0)) // RBJ shelf with S=1, like Web Audio
                if(band.filter==5) doubleArrayOf(a*((a+1)-(a-1)*c+beta),2*a*((a-1)-(a+1)*c),a*((a+1)-(a-1)*c-beta),(a+1)+(a-1)*c+beta,-2*((a-1)+(a+1)*c),(a+1)+(a-1)*c-beta)
                else doubleArrayOf(a*((a+1)+(a-1)*c+beta),-2*a*((a-1)+(a+1)*c),a*((a+1)+(a-1)*c-beta),(a+1)-(a-1)*c+beta,2*((a-1)-(a+1)*c),(a+1)-(a-1)*c-beta)
            }
        }
        b0=k[0]/k[3]; b1=k[1]/k[3]; b2=k[2]/k[3]; a1=k[4]/k[3]; a2=k[5]/k[3]
    }
    fun process(v: DoubleArray,n: Int,ch: Int) {
        for(i in 0 until n) for(c in 0 until ch) {
            val ix=i*ch+c; val x=v[ix]; val y=b0*x+z1[c]
            z1[c]=b1*x-a1*y+z2[c]; z2[c]=b2*x-a2*y; v[ix]=y
        }
    }
}

object EqDsp {
    val filterNames=listOf("Pasa bajos","Pasa altos","Pasa banda","Rechaza banda","Pico / campana","Estante de graves","Estante de agudos")
    fun apply(input:Pcm,bands:List<EqBand>,out:File,prog:Prog):Pcm {
        require(bands.isNotEmpty()) { "Agrega al menos una banda" }
        require(input.ch in 1..2) { "El ecualizador admite audio mono o estéreo" }
        val chain=bands.map { EqBiquad(input.rate,it) }; val ch=input.ch
        val total=maxOf(1L,input.frames); var done=0L
        PcmReader(input.file,ch,Dsp.BLK).use { rd -> PcmWriter(out,ch).use { wr ->
            val buf=DoubleArray(Dsp.BLK*ch)
            while(true) { prog.check(); val n=rd.read(buf,0,Dsp.BLK); if(n<=0) break
                chain.forEach { it.process(buf,n,ch) }; wr.write(buf,n*ch); done+=n
                prog.report("Ecualizando audio",minOf(99L,done*100/total).toInt())
            }
            if(wr.clipped>0) Say.say("Aviso: el audio saturó. Reduce la ganancia de las bandas")
        } }
        return Pcm(out,input.rate,ch)
    }
}

private class EqBandUi(freq:Double) {
    val filter=mutableIntStateOf(4); val frequency=mutableStateOf(freq)
    val gain=mutableStateOf(0.0); val q=mutableStateOf(0.7)
    val freqStep=mutableIntStateOf(0); val qStep=mutableIntStateOf(2)
    fun snapshot()=EqBand(filter.intValue,frequency.value,gain.value,q.value)
}

@Composable
fun EqualizerScreen(t:ToolCtx) {
    val bands=remember { mutableStateListOf(EqBandUi(1000.0)) }
    var active by remember { mutableIntStateOf(0) }
    val band=bands[active]
    val freqSteps=listOf(1.0 to "1 Hz",5.0 to "5 Hz",10.0 to "10 Hz",25.0 to "25 Hz",50.0 to "50 Hz",100.0 to "100 Hz",250.0 to "250 Hz",500.0 to "500 Hz",1000.0 to "1000 Hz")
    val qSteps=listOf(0.01 to "0.01",0.05 to "0.05",0.1 to "0.1",0.25 to "0.25",0.5 to "0.5",1.0 to "1",2.0 to "2",5.0 to "5",10.0 to "10")
    val player=rememberPlayer(t.item.uri,t.item.name)
    ScreenFrame("Ecualizador",t.close) {
        PlayerPanel(player,seekButtons=false)
        CardBox(C_PURPLE) {
            Lbl("Banda ${active+1} de ${bands.size}",17)
            if(bands.size>1) Row(Modifier.fillMaxWidth()) {
                Btn("Banda anterior",Modifier.weight(1f)){active=(active-1).coerceAtLeast(0)}
                Btn("Banda siguiente",Modifier.weight(1f)){active=(active+1).coerceAtMost(bands.lastIndex)}
            }
            Spinner("Filtro",EqDsp.filterNames,band.filter.intValue){band.filter.intValue=it}
            Lbl("Frecuencia: ${num(band.frequency.value)} Hz · paso ${freqSteps[band.freqStep.intValue].second}",16)
            Row(Modifier.fillMaxWidth()) {
                Btn("Frecuencia menos",Modifier.weight(1f)){band.frequency.value=(band.frequency.value-freqSteps[band.freqStep.intValue].first).coerceAtLeast(20.0)}
                Btn("Frecuencia más",Modifier.weight(1f)){band.frequency.value=(band.frequency.value+freqSteps[band.freqStep.intValue].first).coerceAtMost(20000.0)}
            }
            Btn("Cambiar paso de frecuencia"){band.freqStep.intValue=(band.freqStep.intValue+1)%freqSteps.size}
        }
        CardBox(C_ORANGE) {
            Lbl("Ganancia: ${num(band.gain.value)} dB",16)
            Row(Modifier.fillMaxWidth()) {
                Btn("Bajar 1 dB",Modifier.weight(1f)){band.gain.value=(band.gain.value-1).coerceAtLeast(-24.0)}
                Btn("Subir 1 dB",Modifier.weight(1f)){band.gain.value=(band.gain.value+1).coerceAtMost(24.0)}
            }
            Lbl("Q: ${num(band.q.value)} · paso ${qSteps[band.qStep.intValue].second}",16)
            Row(Modifier.fillMaxWidth()) {
                Btn("Q menos",Modifier.weight(1f)){band.q.value=(band.q.value-qSteps[band.qStep.intValue].first).coerceAtLeast(0.1)}
                Btn("Q más",Modifier.weight(1f)){band.q.value=(band.q.value+qSteps[band.qStep.intValue].first).coerceAtMost(100.0)}
            }
            Btn("Cambiar paso de Q"){band.qStep.intValue=(band.qStep.intValue+1)%qSteps.size}
        }
        Row(Modifier.fillMaxWidth()) {
            Btn("Añadir banda",Modifier.weight(1f),C_BLUE){
                if(bands.size<8){val defaults=listOf(1000.0,250.0,4000.0,80.0,8000.0,500.0,2000.0,12000.0);bands.add(EqBandUi(defaults[bands.size]));active=bands.lastIndex;Say.say("Banda ${active+1} añadida")}
                else Say.say("Máximo de ocho bandas")
            }
            Btn("Quitar banda",Modifier.weight(1f),C_RED){if(bands.size>1){bands.removeAt(active);active=active.coerceAtMost(bands.lastIndex);Say.say("Banda eliminada")}else Say.say("Debe quedar al menos una banda")}
        }
        Btn("Restablecer ecualizador"){bands.clear();bands.add(EqBandUi(1000.0));active=0;Say.say("Ecualizador restablecido")}
        Btn("Escuchar muestra",color=C_TEAL){player.pause();Preview.stop();val settings=bands.map{it.snapshot()};val pos=player.pos.toLong();Jobs.run("Preparando muestra",block={p->Ops.previewEqualizer(t.item.uri,pos,settings,p)},onOk={f->if(Preview.play(f))Say.say("Reproduciendo muestra ecualizada")else Dlg.msg("Error","No se pudo reproducir la muestra")})}
        Btn("Detener muestra"){Preview.stop();Say.say("Muestra detenida")}
        Btn("Exportar audio ecualizado",color=C_GREEN){Preview.stop();player.pause();val settings=bands.map{it.snapshot()};exportEdit(t.item.name,"_ecualizado","Ecualizando audio",{p->Ops.equalizer(t.v,settings,p)})}
    }
}
