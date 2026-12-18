package com.accesibilidadydesarrollo.editormaster

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class EngineInfo(val label: String, val pkg: String?)
class VoiceInfo(val name: String, val loc: String, val net: Boolean)

class NarrItem(val id: Int) {
    var pos = 0L
    var text = ""
    var mode = "overlay"
    lateinit var clip: Pcm
    var vol = 100.0
    var duck = 30.0
    var durMs = 0L
    var fx: List<FxSpec> = emptyList()
    var base: Pcm? = null

    var wav: File? = null
    @JvmName("updateClipMetadata") fun setClip(c: Pcm) { clip = c; durMs = c.durMs; wav = null }
    fun fxText(): String = if (fx.isEmpty()) "Sin efectos" else fx.joinToString(", ") { fxName(it) }
}

fun fxName(e: FxSpec): String {
    if (e.id == "tono") return "Tono " + String.format("%+d", Math.round(e.params["semis"] ?: 0.0).toInt())
    return findEffect(e.id)?.name ?: e.id
}

class NarrSettings {
    var engine: String? = null
    var voice: String? = null
    var label = "voz predeterminada del sistema"
    var rate = 1.0
    var vol = 100.0
    var duck = 30.0
    fun text(): String {
        val d = if (duck < 100) "el audio baja a ${num(duck)} por ciento mientras habla la voz" else "ducking desactivado"
        return "Velocidad ${num(rate)}, volumen de la narración ${num(vol)} por ciento, $d"
    }
}

object Tts {
    private var engineCache: List<EngineInfo>? = null
    private val h = Handler(Looper.getMainLooper())

    fun engines(cb: (List<EngineInfo>) -> Unit) {
        engineCache?.let { cb(it); return }
        val list = mutableListOf(EngineInfo("Motor predeterminado", null))
        var t: TextToSpeech? = null
        var done = false
        fun finish() {
            if (done) return
            done = true
            engineCache = list
            try { t?.shutdown() } catch (e: Exception) { }
            cb(list)
        }
        try {
            t = TextToSpeech(App.ctx) { st ->
                h.post {
                    try { if (st == TextToSpeech.SUCCESS) t?.engines?.forEach { list.add(EngineInfo(it.label, it.name)) } } catch (e: Exception) { }
                    finish()
                }
            }
        } catch (e: Exception) { finish(); return }
        h.postDelayed({ finish() }, 5000)
    }

    fun voices(pkg: String?, cb: (List<VoiceInfo>) -> Unit) {
        val list = mutableListOf<VoiceInfo>()
        var t: TextToSpeech? = null
        var done = false
        fun finish() {
            if (done) return
            done = true
            try { t?.shutdown() } catch (e: Exception) { }
            cb(list.sortedWith(compareBy({ it.loc }, { it.name })))
        }
        try {
            val l = TextToSpeech.OnInitListener { st ->
                h.post {
                    try {
                        if (st == TextToSpeech.SUCCESS) t?.voices?.forEach {
                            list.add(VoiceInfo(it.name, it.locale.displayName, it.isNetworkConnectionRequired))
                        }
                    } catch (e: Exception) { }
                    finish()
                }
            }
            t = if (pkg != null) TextToSpeech(App.ctx, l, pkg) else TextToSpeech(App.ctx, l)
        } catch (e: Exception) { finish(); return }
        h.postDelayed({ finish() }, 6000)
    }

    /** Bloqueante: llamar desde un hilo de trabajo. */
    fun synth(text: String, rate: Double, pkg: String?, voice: String?, out: File, prog: Prog) {
        val maxLen = try { TextToSpeech.getMaxSpeechInputLength() - 100 } catch (e: Throwable) { 3900 }
        if (text.length > maxLen) throw IllegalStateException("La narración es demasiado larga para el motor de voz. Divídela en partes más cortas.")
        var tts: TextToSpeech? = null
        val initLatch = CountDownLatch(1)
        var initOk = false
        h.post {
            try {
                val l = TextToSpeech.OnInitListener { st -> initOk = st == TextToSpeech.SUCCESS; initLatch.countDown() }
                tts = if (pkg != null) TextToSpeech(App.ctx, l, pkg) else TextToSpeech(App.ctx, l)
            } catch (e: Exception) { initLatch.countDown() }
        }
        try {
            if (!initLatch.await(15, TimeUnit.SECONDS) || !initOk) throw IllegalStateException("No se pudo iniciar el motor de voz elegido")
            val t = tts!!
            t.setSpeechRate(rate.toFloat())
            if (voice != null) try { t.voices?.firstOrNull { it.name == voice }?.let { t.setVoice(it) } } catch (e: Exception) { }
            val done = CountDownLatch(1)
            var err = false
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { done.countDown() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { err = true; done.countDown() }
            })
            out.delete()
            val r = t.synthesizeToFile(text, Bundle(), out, "em_narr")
            if (r != TextToSpeech.SUCCESS) throw IllegalStateException("El motor de voz no pudo generar la narración")
            var waited = 0
            while (!done.await(250, TimeUnit.MILLISECONDS)) {
                prog.check()
                waited += 250
                if (waited > 180000) throw IllegalStateException("La narración tardó demasiado en generarse")
            }
            if (err || out.length() <= 44) throw IllegalStateException("El motor de voz no pudo generar la narración")
        } finally {
            h.post { try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { } }
        }
    }
}

object Narr {
    /** Genera la narración y la deja en la carpeta de trabajo. */
    fun make(text: String, s: NarrSettings, reuseWav: File?, prog: Prog): Pcm {
        val wav = reuseWav ?: Work.tmp("narr.wav").also { Tts.synth(text, s.rate, s.engine, s.voice, it, prog) }
        val pcm = Codec.wavToPcm(wav, Work.tmp("clip.pcm"), prog)
        return Work.commit(pcm)
    }

    fun previewVoice(text: String, s: NarrSettings, prog: Prog): File {
        val out = Work.preview("narr_preview.wav")
        Tts.synth(text, s.rate, s.engine, s.voice, out, prog)
        return out
    }

    fun clipToWav(c: Pcm, prog: Prog): File {
        val out = Work.preview("narr_clip.wav")
        Codec.wav(c, out, prog, "Preparando la narración")
        return out
    }

    fun place(cur: Pcm, it: NarrItem, posMs: Long, prog: Prog): Pcm {
        var nr = Dsp.fit(it.clip, cur.rate, cur.ch, prog, "Sincronizando narración")
        if (it.vol != 100.0) nr = Dsp.gain(nr, it.vol / 100, Work.tmp("narr_gain.pcm"), prog, "Equilibrando volumen de la narración")
        return if (it.mode == "insert") Dsp.insertClip(cur, nr, posMs, Work.tmp("ins.pcm"), prog)
        else Dsp.overlay(cur, nr, posMs, it.duck, Work.tmp("ovl.pcm"), prog)
    }

    fun applyAll(v: Pcm, items: List<NarrItem>, prog: Prog): Pcm {
        var cur = v
        val list = items.sortedByDescending { it.pos }
        for ((i, it) in list.withIndex()) {
            cur = place(cur, it, it.pos, SubProg(prog, "Renderizando audio", i * 100 / list.size, (i + 1) * 100 / list.size))
        }
        return Ops.commitSafe(cur)
    }

    private fun fxStages(base: Pcm, list: List<FxSpec>, prog: Prog): Pcm {
        var cur = base
        for ((i, e) in list.withIndex()) {
            val sp = SubProg(prog, "Renderizando efectos", i * 100 / list.size, (i + 1) * 100 / list.size)
            cur = if (e.id == "tono") Dsp.pitchTempo(cur, Math.round(e.params["semis"] ?: 0.0).toDouble(), 100.0, sp)
            else Dsp.effect(cur, e.id, e.params, Work.tmp("fx.pcm"), sp, "Renderizando efectos")
        }
        return cur
    }

    fun fxApply(base: Pcm, list: List<FxSpec>, prog: Prog): Pcm {
        val r = fxStages(base, list, prog)
        if (r.file == base.file) throw IllegalStateException("Ese ajuste no cambia nada en la voz.")
        return Work.commit(r)
    }

    fun fxPreview(base: Pcm, list: List<FxSpec>, prog: Prog): File {
        val r = fxStages(base, list, prog)
        val out = Work.preview("narr_fxprev.wav")
        Codec.wav(r, out, prog, "Preparando la muestra")
        return out
    }
}
