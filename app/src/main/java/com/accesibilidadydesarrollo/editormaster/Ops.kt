package com.accesibilidadydesarrollo.editormaster

import android.net.Uri
import java.io.File

class DuckOpts(
    val video: Boolean, val voice: Uri, val music: Uri,
    val voiceVol: Double, val musicVol: Double, val duck: Double, val thr: Double,
    val atk: Double, val hold: Double, val rel: Double, val delayMs: Long, val loop: Boolean,
    val ext: String = "m4a", val name: String = "",
    val preview: Boolean = false, val startMs: Long = 0, val lenMs: Long = 0, val musicOffsetMs: Long = 0)

object Ops {
    const val MSG_AUDIO = "Exportando audio. Renderizando el archivo final, por favor espere."
    const val MSG_VIDEO = "Exportando video. Renderizando el proyecto, por favor espere."

    fun commitSafe(p: Pcm): Pcm {
        if (p.file.parentFile == Work.workDir) {
            val c = Work.keep("v.pcm")
            p.file.copyTo(c, true)
            return Pcm(c, p.rate, p.ch)
        }
        return Work.commit(p)
    }

    fun importAudio(uri: Uri, prog: Prog): Pcm {
        val raw = Codec.decode(uri, Work.tmp("open.pcm"), prog, "Importando archivo")
        return Work.commit(Dsp.toStereo(raw, prog))
    }

    fun exportPcm(p: Pcm, ext: String, name: String, prog: Prog): Published {
        val display = Output.unique(name, ext)
        val f = Work.tmp("export.$ext")
        if (ext == "wav") Codec.wav(p, f, prog, "Renderizando audio WAV") else Codec.m4a(p, f, prog, "Renderizando audio M4A")
        prog.check()
        val pub = Output.publish(f, display, if (ext == "wav") "audio/x-wav" else "audio/mp4")
        return pub
    }

    fun publishVideo(f: File, name: String): Published =
        Output.publish(f, Output.unique(name, "mp4"), "video/mp4")

    // ---------- Ediciones sobre el audio abierto ----------
    fun cuts(v: Pcm, cuts: List<Pair<Long, Long>>, sil: List<Dsp.Sil>, prog: Prog) =
        commitSafe(Dsp.assemble(v, cuts, sil, null, Work.tmp("asm.pcm"), prog))

    fun trimSilence(v: Pcm, t: Dsp.Trim, prog: Prog) =
        commitSafe(Dsp.assemble(v, emptyList(), emptyList(), t, Work.tmp("asm.pcm"), prog))

    fun fade(v: Pcm, inMs: Long, outMs: Long, prog: Prog) = commitSafe(Dsp.fades(v, inMs, outMs, Work.tmp("fade.pcm"), prog))

    fun effect(v: Pcm, id: String, params: Map<String, Double>, prog: Prog): Pcm {
        val name = findEffect(id)?.name ?: id
        return commitSafe(Dsp.effect(v, id, params, Work.tmp("fx.pcm"), prog, "Renderizando efecto $name"))
    }

    fun pitchTempo(v: Pcm, semis: Double, tempo: Double, prog: Prog) = commitSafe(Dsp.pitchTempo(v, semis, tempo, prog))
    fun normalize(v: Pcm, prog: Prog) = commitSafe(Dsp.normalize(v, -1.0, Work.tmp("norm.pcm"), prog))
    fun reverse(v: Pcm, prog: Prog) = commitSafe(Dsp.reverse(v, Work.tmp("rev.pcm"), prog))

    // ---------- Vistas previas ----------
    private fun window(uri: Uri, startMs: Long, lenMs: Long, prog: Prog): Pcm {
        val raw = Codec.decode(uri, Work.tmp("pv.pcm"), prog, "Preparando muestra", startMs, lenMs)
        return Dsp.toStereo(raw, prog)
    }

    private fun toPreviewWav(p: Pcm, prog: Prog, name: String = "preview.wav"): File {
        val out = Work.preview(name)
        Codec.wav(p, out, prog, "Preparando muestra")
        return out
    }

    fun previewPitchTempo(uri: Uri, startMs: Long, semis: Double, tempo: Double, prog: Prog): File =
        toPreviewWav(Dsp.pitchTempo(window(uri, startMs, 8000, prog), semis, tempo, prog), prog)

    fun equalizer(v: Pcm, bands: List<EqBand>, prog: Prog): Pcm =
        commitSafe(EqDsp.apply(v, bands, Work.tmp("eq.pcm"), prog))

    fun spatial(v: Pcm, opts: SpatialOptions, prog: Prog): Pcm =
        commitSafe(SpatialDsp.apply(v, opts, Work.tmp("spatial.pcm"), prog))

    fun previewSpatial(uri: Uri, startMs: Long, opts: SpatialOptions, prog: Prog): File {
        val w=window(uri,startMs,8000,prog)
        return toPreviewWav(SpatialDsp.apply(w,opts,Work.tmp("spatial_preview.pcm"),prog),prog,"spatial_preview.wav")
    }

    fun previewEqualizer(uri: Uri, startMs: Long, bands: List<EqBand>, prog: Prog): File {
        val w = window(uri, startMs, 8000, prog)
        return toPreviewWav(EqDsp.apply(w, bands, Work.tmp("eq_preview.pcm"), prog), prog, "eq_preview.wav")
    }

    fun previewEffect(uri: Uri, startMs: Long, id: String, params: Map<String, Double>, prog: Prog): File {
        val w = window(uri, startMs, 8000, prog)
        return toPreviewWav(Dsp.effect(w, id, params, Work.tmp("pvfx.pcm"), prog, "Renderizando efecto"), prog)
    }

    fun previewApplied(src: Uri, it: NarrItem, posMs: Long, prog: Prog): File {
        val winStart = maxOf(0L, posMs - 3000)
        val w = window(src, winStart, it.durMs + 6000, prog)
        return toPreviewWav(Narr.place(w, it, posMs - winStart, prog), prog, "preview_applied.wav")
    }

    // ---------- Fusionar y mezclar ----------
    fun merge(uris: List<Uri>, ext: String, name: String, prog: Prog): Published {
        val pcms = uris.mapIndexed { i, u -> Codec.decode(u, Work.tmp("m$i.pcm"), prog, "Analizando pista ${i + 1}") }
        val tr = pcms[0].rate
        val tch = minOf(2, pcms.maxOf { it.ch })
        val parts = pcms.mapIndexed { i, p -> Dsp.fit(p, tr, tch, prog, "Sincronizando pista ${i + 1}") }
        val merged = Dsp.concat(parts, Work.tmp("merged.pcm"), prog)
        return exportPcm(merged, ext, name, prog)
    }

    fun mix(uris: List<Uri>, vols: List<Double>, dels: List<Double>, ext: String, name: String, prog: Prog): Published {
        val pcms = uris.mapIndexed { i, u -> Codec.decode(u, Work.tmp("x$i.pcm"), prog, "Analizando pista ${i + 1}") }
        val tr = pcms[0].rate
        val masterFrames = pcms[0].frames
        if (masterFrames < 1) throw IllegalStateException("El primer audio está vacío")
        val tracks = ArrayList<Dsp.MixTrack>()
        for ((i, p0) in pcms.withIndex()) {
            var use = Dsp.fit(p0, tr, 2, prog, "Sincronizando pista ${i + 1}")
            var delayFrames = 0L
            if (i > 0) {
                delayFrames = (dels[i] * tr).toLong()
                if (delayFrames >= masterFrames) throw IllegalStateException("El retardo del audio ${i + 1} es mayor que la duración del primer audio")
                use = Dsp.loopTo(use, (masterFrames - delayFrames) * 4, Work.tmp("loop$i.pcm"), prog)
            }
            tracks.add(Dsp.MixTrack(use, vols[i] / 100, delayFrames))
        }
        var mixed = Dsp.mix(tracks, Work.tmp("mix.pcm"), prog)
        val ms = minOf(3000L, (mixed.durMs * 0.25).toLong())
        mixed = Dsp.fades(mixed, 0, ms, Work.tmp("mixfade.pcm"), prog)
        return exportPcm(mixed, ext, name, prog)
    }

    // ---------- Video ----------
    fun videoToAudio(v: Uri, ext: String, name: String, prog: Prog): Published {
        val raw = Codec.decode(v, Work.tmp("v2a.pcm"), prog, "Extrayendo pista de audio")
        return exportPcm(Dsp.toStereo(raw, prog), ext, name, prog)
    }

    fun videoAudio(v: Uri, durMs: Long, prog: Prog, label: String): Pcm {
        return try {
            Codec.decode(v, Work.tmp("va.pcm"), prog, label)
        } catch (e: IllegalStateException) {
            if (e.message?.contains("pista de audio") != true) throw e
            Dsp.silence(durMs, Work.tmp("sil.pcm"))
        }
    }

    private fun finishVideo(v: Uri, audio: Pcm, durMs: Long, rot: Int, name: String, prog: Prog): Published {
        val frames = durMs * audio.rate / 1000
        val t = Dsp.truncate(audio, frames * audio.ch * 2, Work.tmp("trunc.pcm"), prog)
        val aac = Work.tmp("audio.m4a")
        Codec.m4a(t, aac, prog, "Renderizando pista de audio")
        val out = Work.tmp("video.mp4")
        VideoOps.remux(v, aac, out, rot, prog)
        return publishVideo(out, name)
    }

    fun cutVideo(src: Uri, cuts: List<Pair<Long, Long>>, name: String, prog: Prog): Pair<Published, String?> {
        val out = Work.tmp("cut.mp4")
        val note = VideoOps.cut(src, cuts, out, prog)
        return publishVideo(out, name) to note
    }

    fun mergeVideos(uris: List<Uri>, name: String, prog: Prog): Published {
        require(uris.size >= 2) { "Agrega al menos dos videos para fusionar." }
        val out = Work.tmp("merge.mp4")
        VideoOps.merge(uris, out, prog)
        return publishVideo(out, name)
    }

    fun splitVideo(src: Uri, parts: Int, baseName: String, prog: Prog): List<Published> {
        val durationMs = VideoOps.meta(src).first
        require(durationMs >= 200) { "No se pudo leer la duración del video." }
        require(parts in 2..minOf(100L, durationMs / 100L).toInt()) { "El número de fragmentos es demasiado alto para la duración del video." }
        val outputs = ArrayList<Published>(parts)
        for (i in 0 until parts) {
            prog.check()
            val start = durationMs * i / parts
            val end = durationMs * (i + 1) / parts
            val out = Work.tmp("split_${i + 1}.mp4")
            VideoOps.cut(src, listOf(0L to start, end to VideoOps.END_MS), out,
                SubProg(prog, "Dividiendo video: fragmento ${i + 1} de $parts", i * 100 / parts, (i + 1) * 100 / parts))
            outputs.add(publishVideo(out, "${baseName}_parte_${(i + 1).toString().padStart(2, '0')}"))
        }
        return outputs
    }

    fun imageAudioVideo(audio: Uri, image: Uri, fmtId: String, q: Int, name: String, prog: Prog): Published {
        val aacOut = Work.tmp("v_audio.m4a")
        var durSec: Double
        var aacFile = aacOut
        val (ms0, _) = VideoOps.meta(audio)
        val isAac = try {
            val ex = android.media.MediaExtractor()
            ex.setDataSource(App.ctx, audio, null)
            var m = ""
            for (i in 0 until ex.trackCount) { val s = ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME) ?: ""; if (s.startsWith("audio/")) { m = s; break } }
            ex.release(); m == "audio/mp4a-latm"
        } catch (e: Exception) { false }
        if (isAac && ms0 > 0) {
            // Se copia el M4A a un archivo local para poder leerlo por ruta
            App.ctx.contentResolver.openInputStream(audio)!!.use { i -> aacOut.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
            durSec = ms0 / 1000.0
        } else {
            val raw = Codec.decode(audio, Work.tmp("v.pcm"), prog, "Analizando audio")
            val st = Dsp.toStereo(raw, prog)
            durSec = st.durMs / 1000.0
            Codec.m4a(st, aacOut, prog, "Renderizando pista de audio")
        }
        val out = Work.tmp("imgvideo.mp4")
        VideoOps.imageVideo(image, aacFile, durSec, fmtId, q, out, prog)
        return publishVideo(out, name)
    }

    fun videoMusic(v: Uri, m: Uri, volOrig: Double, volMusic: Double, delaySec: Double, loop: Boolean, name: String, prog: Prog): Published {
        val (durMs, rot) = VideoOps.meta(v)
        if (durMs <= 0) throw IllegalStateException("No se pudo leer la duración del video")
        val vp = videoAudio(v, durMs, prog, "Analizando audio del video")
        val mp = Codec.decode(m, Work.tmp("vm_m.pcm"), prog, "Analizando música")
        val tr = vp.rate
        val vUse = Dsp.fit(vp, tr, 2, prog, "Sincronizando audio del video")
        var mUse = Dsp.fit(mp, tr, 2, prog, "Sincronizando música")
        val vidFrames = durMs * tr / 1000
        val delayFrames = (delaySec * tr).toLong()
        if (delayFrames >= vidFrames) throw IllegalStateException("El retardo de la música es mayor que la duración del video")
        if (loop) mUse = Dsp.loopTo(mUse, (vidFrames - delayFrames) * 4, Work.tmp("vm_loop.pcm"), prog)
        val mixed = Dsp.mix(listOf(Dsp.MixTrack(vUse, volOrig / 100, 0), Dsp.MixTrack(mUse, volMusic / 100, delayFrames)), Work.tmp("vm_mix.pcm"), prog)
        return finishVideo(v, mixed, durMs, rot, name, prog)
    }

    fun videoNarrations(v: Uri, items: List<NarrItem>, name: String, prog: Prog): Published {
        val (durMs, rot) = VideoOps.meta(v)
        if (durMs <= 0) throw IllegalStateException("No se pudo leer la duración del video")
        var cur = Dsp.toStereo(videoAudio(v, durMs, prog, "Analizando audio del video"), prog)
        val list = items.sortedBy { it.pos }
        for ((i, it) in list.withIndex())
            cur = Narr.place(cur, it, it.pos, SubProg(prog, "Renderizando video", i * 100 / list.size, (i + 1) * 100 / list.size))
        return finishVideo(v, cur, durMs, rot, name, prog)
    }

    // ---------- Ducking (audio, video y muestra) ----------
    fun duck(o: DuckOpts, prog: Prog): Any {
        var durMs = 0L
        var rot = 0
        if (o.video && !o.preview) {
            val m = VideoOps.meta(o.voice)
            durMs = m.first; rot = m.second
            if (durMs <= 0) throw IllegalStateException("No se pudo leer la duración del video")
        }
        val vLbl = if (o.video) "Analizando el audio del video" else "Analizando la voz"
        val vp: Pcm
        val mp: Pcm
        if (o.preview) {
            vp = Codec.decode(o.voice, Work.tmp("dk_v.pcm"), prog, vLbl, o.startMs, o.lenMs)
            mp = Codec.decode(o.music, Work.tmp("dk_m.pcm"), prog, "Analizando la música", o.musicOffsetMs, o.lenMs)
        } else {
            vp = if (o.video) videoAudio(o.voice, durMs, prog, vLbl) else Codec.decode(o.voice, Work.tmp("dk_v.pcm"), prog, vLbl)
            mp = Codec.decode(o.music, Work.tmp("dk_m.pcm"), prog, "Analizando la música")
        }
        val tr = vp.rate
        val vUse = Dsp.fit(vp, tr, 2, prog, "Sincronizando la voz")
        var mUse = Dsp.fit(mp, tr, 2, prog, "Sincronizando la música")
        val voiceFrames = vUse.frames
        if (voiceFrames < 1) throw IllegalStateException("La voz no tiene audio en esa posición. Elige una posición de inicio menor.")
        val delayFrames = o.delayMs * tr / 1000
        if (delayFrames >= voiceFrames) throw IllegalStateException("El retardo de la música es mayor que la duración de la voz")
        if (o.loop) mUse = Dsp.loopTo(mUse, (voiceFrames - delayFrames) * 4, Work.tmp("dk_loop.pcm"), prog)
        val mixed = Dsp.duckMix(vUse, mUse, Dsp.DuckP(o.voiceVol, o.musicVol, o.duck, o.thr, o.atk, o.hold, o.rel, delayFrames), Work.tmp("dk_mix.pcm"), prog)
        if (o.preview) {
            val out = Work.preview("duck_preview.wav")
            Codec.wav(mixed, out, prog, "Preparando muestra")
            return out
        }
        return if (o.video) finishVideo(o.voice, mixed, durMs, rot, o.name, prog) else exportPcm(mixed, o.ext, o.name, prog)
    }
}
