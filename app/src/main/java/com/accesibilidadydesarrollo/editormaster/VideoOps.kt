package com.accesibilidadydesarrollo.editormaster

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

class VFormat(val id: String, val name: String)
class VQuality(val q: Int, val name: String)

object VideoOps {
    const val END_MS = 360000000L
    val FORMATS = listOf(
        VFormat("auto", "Automático, según la imagen"),
        VFormat("yt", "YouTube, horizontal 16 por 9"),
        VFormat("tt", "TikTok, Reels y Shorts, vertical 9 por 16"),
        VFormat("sq", "Cuadrado 1 por 1, para Instagram"))
    val QUALITIES = listOf(
        VQuality(1080, "1080p, Full HD"), VQuality(720, "720p, HD"),
        VQuality(480, "480p"), VQuality(360, "360p, la más ligera"))
    private val MP4_OK = setOf("video/avc", "video/hevc", "video/mp4v-es", "video/3gpp",
        "audio/mp4a-latm", "audio/3gpp", "audio/amr-wb")

    fun meta(uri: Uri): Pair<Long, Int> {
        val r = MediaMetadataRetriever()
        var d = 0L
        var rot = 0
        try {
            r.setDataSource(App.ctx, uri)
            d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } catch (e: Exception) { }
        try { r.release() } catch (e: Exception) { }
        return d to rot
    }

    fun videoSize(fmtId: String, q: Int, sw: Int?, sh: Int?): Pair<Int, Int> {
        val (rw, rh) = when (fmtId) {
            "yt" -> 16 to 9
            "tt" -> 9 to 16
            "sq" -> 1 to 1
            else -> if (sw != null && sh != null && sw < sh) 9 to 16 else 16 to 9
        }
        val w2: Double
        val h2: Double
        if (rw >= rh) { h2 = q.toDouble(); w2 = q.toDouble() * rw / rh } else { w2 = q.toDouble(); h2 = q.toDouble() * rh / rw }
        fun even(x: Double): Int { var n = Math.floor(x + 0.5).toInt(); if (n % 2 == 1) n++; return n }
        return even(w2) to even(h2)
    }

    class Tracks(val vi: Int, val ai: Int, val vf: MediaFormat?, val af: MediaFormat?)

    private fun pick(ex: MediaExtractor): Tracks {
        var vi = -1; var ai = -1
        var vf: MediaFormat? = null; var af: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/") && vi < 0) { vi = i; vf = f }
            else if (mime.startsWith("audio/") && ai < 0) { ai = i; af = f }
        }
        return Tracks(vi, ai, vf, af)
    }

    private fun checkMp4(mime: String) {
        if (mime !in MP4_OK) throw IllegalStateException(
            "Este archivo usa un formato ($mime) que no se puede guardar en MP4 sin recodificar. Usa un video H.264 o H.265 con audio AAC.")
    }

    private fun sampleBuf(vararg f: MediaFormat?): ByteBuffer {
        var size = 4194304
        for (x in f) if (x != null && x.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) size = maxOf(size, x.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
        return ByteBuffer.allocate(size)
    }

    private fun fi(f: MediaFormat, k: String): Int = try { f.getInteger(k) } catch (e: Exception) { -1 }

    private fun sig(vf: MediaFormat, af: MediaFormat?, rot: Int): String {
        var s = "${vf.getString(MediaFormat.KEY_MIME)} ${fi(vf, MediaFormat.KEY_WIDTH)}x${fi(vf, MediaFormat.KEY_HEIGHT)} rot$rot"
        s += if (af != null) " | ${af.getString(MediaFormat.KEY_MIME)} ${fi(af, MediaFormat.KEY_SAMPLE_RATE)}/${fi(af, MediaFormat.KEY_CHANNEL_COUNT)}" else " | sin audio"
        return s
    }

    private fun keyframes(src: Uri, prog: Prog): List<Long> {
        val ex = MediaExtractor()
        val list = ArrayList<Long>()
        try {
            ex.setDataSource(App.ctx, src, null)
            val t = pick(ex)
            if (t.vi < 0) return list
            ex.selectTrack(t.vi)
            var n = 0
            while (true) {
                val tm = ex.sampleTime
                if (tm < 0) break
                if ((ex.sampleFlags and 1) != 0) list.add(tm)
                if (!ex.advance()) break
                if (++n % 2000 == 0) prog.check()
            }
        } catch (e: JobCancelled) { throw e } catch (e: Exception) { } finally { try { ex.release() } catch (e: Exception) { } }
        return list
    }

    /** Corta sin recodificar. Devuelve una nota si algún final de corte se movió a un fotograma clave. */
    fun cut(src: Uri, cutsMs: List<Pair<Long, Long>>, out: File, prog: Prog): String? {
        val (durMs, rot) = meta(src)
        val endUs = END_MS * 1000
        val keys = keyframes(src, prog)
        val adjusted = ArrayList<String>()
        val list = ArrayList<LongArray>()
        for (c in cutsMs) {
            val s = maxOf(0L, c.first * 1000)
            var e = c.second * 1000
            if (e < endUs) {
                val snapped = keys.firstOrNull { it >= e }
                val ne = snapped ?: endUs
                if (snapped != null && ne - e > 100000) adjusted.add(fmtP(ne / 1000))
                e = ne
            }
            if (e > s) list.add(longArrayOf(s, e))
        }
        list.sortBy { it[0] }
        val merged = ArrayList<LongArray>()
        for (c in list) {
            val last = merged.lastOrNull()
            if (last != null && c[0] <= last[1]) { if (c[1] > last[1]) last[1] = c[1] } else merged.add(longArrayOf(c[0], c[1]))
        }
        if (merged.isEmpty()) throw IllegalStateException("No hay cortes válidos")
        fun removedBefore(t: Long): Long {
            var r = 0L
            for (c in merged) { if (c[0] > t) break; r += if (t >= c[1]) c[1] - c[0] else t - c[0] }
            return r
        }
        fun inCut(t: Long): Boolean {
            for (c in merged) { if (c[0] > t) break; if (t < c[1]) return true }
            return false
        }
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            ex.setDataSource(App.ctx, src, null)
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val map = HashMap<Int, Int>()
            val fmts = ArrayList<MediaFormat>()
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    checkMp4(mime)
                    ex.selectTrack(i)
                    map[i] = muxer.addTrack(f)
                    fmts.add(f)
                }
            }
            if (map.isEmpty()) throw IllegalStateException("El archivo no tiene pistas de video ni de audio")
            try { muxer.setOrientationHint(rot) } catch (e: Exception) { }
            muxer.start()
            started = true
            val info = MediaCodec.BufferInfo()
            val buf = sampleBuf(*fmts.toTypedArray())
            var wrote = 0
            while (true) {
                buf.clear()
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                val st = ex.sampleTime
                val ti = ex.sampleTrackIndex
                if (!inCut(st)) {
                    val pts = maxOf(0L, st - removedBefore(st))
                    info.set(0, n, pts, ex.sampleFlags)
                    muxer.writeSampleData(map[ti]!!, buf, info)
                    wrote++
                }
                if (durMs > 0) prog.report("Cortando video", minOf(99L, maxOf(0L, st / 10 / durMs)).toInt())
                ex.advance()
            }
            if (wrote == 0) throw IllegalStateException("Todo el video está cortado")
        } finally {
            try { ex.release() } catch (e: Exception) { }
            if (started) try { muxer?.stop() } catch (e: Exception) { }
            try { muxer?.release() } catch (e: Exception) { }
        }
        return if (adjusted.isNotEmpty())
            "Ojo: un video solo puede reanudarse en un fotograma clave, así que el final de un corte se movió hasta " + adjusted.joinToString(", ") + "."
        else null
    }

    /** Une la imagen de video de vUri con la pista de audio de audioFile. */
    fun remux(vUri: Uri, audioFile: File, out: File, rot: Int, prog: Prog) {
        val exV = MediaExtractor()
        val exA = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            exV.setDataSource(App.ctx, vUri, null)
            exA.setDataSource(audioFile.path)
            val tv = pick(exV)
            if (tv.vi < 0) throw IllegalStateException("El archivo no tiene pista de video")
            checkMp4(tv.vf!!.getString(MediaFormat.KEY_MIME) ?: "")
            val ta = pick(exA)
            if (ta.ai < 0) throw IllegalStateException("No se pudo preparar la pista de audio")
            exV.selectTrack(tv.vi)
            exA.selectTrack(ta.ai)
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try { muxer.setOrientationHint(rot) } catch (e: Exception) { }
            val vT = muxer.addTrack(tv.vf)
            val aT = muxer.addTrack(ta.af!!)
            muxer.start()
            started = true
            val info = MediaCodec.BufferInfo()
            val buf = sampleBuf(tv.vf, ta.af)
            var count = 0
            while (true) {
                val tvT = exV.sampleTime
                val taT = exA.sampleTime
                if (tvT < 0 && taT < 0) break
                val useV = tvT >= 0 && (taT < 0 || tvT <= taT)
                val ex = if (useV) exV else exA
                val tr = if (useV) vT else aT
                val st = if (useV) tvT else taT
                buf.clear()
                val n = ex.readSampleData(buf, 0)
                if (n >= 0) { info.set(0, n, st, ex.sampleFlags); muxer.writeSampleData(tr, buf, info) }
                ex.advance()
                if (++count % 300 == 0) prog.report("Montando video final", 50)
            }
        } finally {
            try { exV.release() } catch (e: Exception) { }
            try { exA.release() } catch (e: Exception) { }
            if (started) try { muxer?.stop() } catch (e: Exception) { }
            try { muxer?.release() } catch (e: Exception) { }
        }
    }

    fun merge(uris: List<Uri>, out: File, prog: Prog) {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        var base = 0L
        var vT = -1; var aT = -1
        var refSig = ""
        val info = MediaCodec.BufferInfo()
        try {
            for ((idx, u) in uris.withIndex()) {
                val n = idx + 1
                val (durMs, rot) = meta(u)
                val durUs = durMs * 1000
                var maxPts = 0L
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(App.ctx, u, null)
                    val t = pick(ex)
                    if (t.vi < 0) throw IllegalStateException("El video $n no tiene pista de video")
                    val s = sig(t.vf!!, t.af, rot)
                    if (n == 1) {
                        checkMp4(t.vf.getString(MediaFormat.KEY_MIME) ?: "")
                        if (t.af != null) checkMp4(t.af.getString(MediaFormat.KEY_MIME) ?: "")
                        refSig = s
                        try { muxer.setOrientationHint(rot) } catch (e: Exception) { }
                        vT = muxer.addTrack(t.vf)
                        if (t.af != null) aT = muxer.addTrack(t.af)
                        muxer.start()
                        started = true
                    } else if (s != refSig) throw IllegalStateException(
                        "El video $n tiene un formato distinto al primero. Para fusionar sin recodificar deben coincidir códec, resolución, rotación y audio.\nPrimero: $refSig\nVideo $n: $s")
                    val buf = sampleBuf(t.vf, t.af)
                    ex.selectTrack(t.vi)
                    if (t.ai >= 0) ex.selectTrack(t.ai)
                    val map = HashMap<Int, Int>()
                    map[t.vi] = vT
                    if (t.ai >= 0) map[t.ai] = aT
                    while (true) {
                        buf.clear()
                        val sz = ex.readSampleData(buf, 0)
                        if (sz < 0) break
                        val st = ex.sampleTime
                        val ti = ex.sampleTrackIndex
                        info.set(0, sz, base + st, ex.sampleFlags)
                        val track = map[ti]
                        if (track != null && track >= 0) muxer.writeSampleData(track, buf, info)
                        if (st > maxPts) maxPts = st
                        var frac = if (durUs > 0) st.toDouble() / durUs else 0.0
                        if (frac > 1) frac = 1.0
                        prog.report("Fusionando videos", minOf(99, ((idx + frac) * 100 / uris.size).toInt()))
                        ex.advance()
                    }
                } finally { try { ex.release() } catch (e: Exception) { } }
                base += maxOf(durUs, maxPts)
            }
        } finally {
            if (started) try { muxer.stop() } catch (e: Exception) { }
            try { muxer.release() } catch (e: Exception) { }
        }
    }

    private fun loadBitmap(uri: Uri): Bitmap? {
        val res = App.ctx.contentResolver
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        res.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while ((o.outWidth / s) > 2600 || (o.outHeight / s) > 2600) s *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = s
        var bmp = res.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
        var deg = 0
        try {
            res.openInputStream(uri)?.use { ins ->
                val exif = android.media.ExifInterface(ins)
                when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> deg = 90; 3 -> deg = 180; 8 -> deg = 270
                }
            }
        } catch (e: Exception) { }
        if (deg != 0) try {
            val m = Matrix(); m.postRotate(deg.toFloat())
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } catch (e: Exception) { }
        return bmp
    }

    /** Video con una imagen fija (1 fotograma por segundo) y la pista de audio. */
    fun imageVideo(imgUri: Uri, aacFile: File, durSec: Double, fmtId: String, quality: Int, out: File, prog: Prog) {
        val src = loadBitmap(imgUri) ?: throw IllegalStateException("No se pudo leer la imagen")
        val (w2, h2) = videoSize(fmtId, quality, src.width, src.height)
        val frame = Bitmap.createBitmap(w2, h2, Bitmap.Config.ARGB_8888)
        val c = Canvas(frame)
        c.drawColor(Color.BLACK)
        val sc = minOf(w2.toFloat() / src.width, h2.toFloat() / src.height)
        val nw = maxOf(2, (src.width * sc).toInt())
        val nh = maxOf(2, (src.height * sc).toInt())
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        c.drawBitmap(scaled, ((w2 - nw) / 2).toFloat(), ((h2 - nh) / 2).toFloat(), null)
        var br = (1500000L * (w2.toLong() * h2) / (1280L * 720)).toInt()
        if (br < 500000) br = 500000
        if (br > 5000000) br = 5000000
        val vf = MediaFormat.createVideoFormat("video/avc", w2, h2)
        vf.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        vf.setInteger(MediaFormat.KEY_BIT_RATE, br)
        vf.setInteger(MediaFormat.KEY_FRAME_RATE, 1)
        vf.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        var enc: MediaCodec? = null
        var surf: android.view.Surface? = null
        var muxer: MediaMuxer? = null
        val ex = MediaExtractor()
        var started = false
        try {
            enc = MediaCodec.createEncoderByType("video/avc")
            try { enc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) } catch (e: Exception) {
                throw IllegalStateException("Este teléfono no puede crear un video de $w2 por $h2. Elige una calidad menor.\n${e.message}")
            }
            surf = enc.createInputSurface()
            enc.start()
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            ex.setDataSource(aacFile.path)
            var aFmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { aFmt = f; ex.selectTrack(i); break }
            }
            if (aFmt == null) throw IllegalStateException("No se pudo preparar la pista de audio")
            val info = MediaCodec.BufferInfo()
            var vTrack = -1; var aTrack = -1
            var outK = 0L
            val encd: MediaCodec = enc
            val mx: MediaMuxer = muxer
            val aF: MediaFormat = aFmt
            fun drain(): Boolean {
                while (true) {
                    val oi = encd.dequeueOutputBuffer(info, 2000)
                    if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        vTrack = mx.addTrack(encd.outputFormat)
                        aTrack = mx.addTrack(aF)
                        mx.start(); started = true
                    } else if (oi >= 0) {
                        val ob = encd.getOutputBuffer(oi)!!
                        val cfg = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (info.size > 0 && !cfg && started) {
                            ob.position(info.offset); ob.limit(info.offset + info.size)
                            info.set(info.offset, info.size, outK * 1000000L, info.flags)
                            mx.writeSampleData(vTrack, ob, info)
                            outK++
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encd.releaseOutputBuffer(oi, false)
                        if (eos) return true
                    } else if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) return false
                }
            }
            val n = Math.floor(durSec).toInt() + 1
            for (i in 0 until n) {
                prog.report("Renderizando video", minOf(99, i * 100 / n))
                val cv = surf.lockCanvas(null)
                cv.drawBitmap(frame, 0f, 0f, null)
                surf.unlockCanvasAndPost(cv)
                drain()
            }
            enc.signalEndOfInputStream()
            val t0 = System.currentTimeMillis()
            while (!drain()) {
                prog.check()
                if (System.currentTimeMillis() - t0 > 30000) throw IllegalStateException("El codificador de video no respondió. Inténtalo de nuevo.")
            }
            if (!started) throw IllegalStateException("El codificador de video no produjo datos")
            prog.report("Sincronizando audio y video", 50)
            val buf = sampleBuf(aFmt)
            while (true) {
                buf.clear()
                val sz = ex.readSampleData(buf, 0)
                if (sz < 0) break
                info.set(0, sz, ex.sampleTime, ex.sampleFlags)
                muxer.writeSampleData(aTrack, buf, info)
                ex.advance()
            }
        } finally {
            try { enc?.stop() } catch (e: Exception) { }
            try { enc?.release() } catch (e: Exception) { }
            try { surf?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
            if (started) try { muxer?.stop() } catch (e: Exception) { }
            try { muxer?.release() } catch (e: Exception) { }
            try { frame.recycle(); scaled.recycle(); src.recycle() } catch (e: Exception) { }
        }
    }
}
