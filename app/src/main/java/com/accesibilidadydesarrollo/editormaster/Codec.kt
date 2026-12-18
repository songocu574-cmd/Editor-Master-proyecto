package com.accesibilidadydesarrollo.editormaster

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Codec {
    fun decode(src: Uri, out: File, prog: Prog, label: String, startMs: Long = 0, maxMs: Long = 0): Pcm {
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        var os: FileOutputStream? = null
        var rate: Int
        var chn: Int
        try {
            ex.setDataSource(App.ctx, src, null)
            var idx = -1
            var fm: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) { idx = i; fm = f; break }
            }
            if (idx < 0 || fm == null) throw IllegalStateException("El archivo no tiene pista de audio")
            ex.selectTrack(idx)
            val mime = fm.getString(MediaFormat.KEY_MIME)!!
            rate = fm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            chn = fm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durUs = if (fm.containsKey(MediaFormat.KEY_DURATION)) fm.getLong(MediaFormat.KEY_DURATION) else 0L
            if (durUs > 0 && maxMs == 0L) {
                val need = durUs / 1e6 * rate * chn * 2
                val free = App.ctx.cacheDir.usableSpace
                if (free > 0 && free < need * 1.5 + 50_000_000)
                    throw IllegalStateException("No hay espacio suficiente en el teléfono para procesar este audio. Libera memoria e inténtalo de nuevo.")
            }
            if (startMs > 0) ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            dec = MediaCodec.createDecoderByType(mime)
            dec.configure(fm, null, null, 0)
            dec.start()
            os = FileOutputStream(out)
            val fc = os.channel
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var written = 0L
            while (!outDone) {
                prog.check()
                var did = false
                if (!inDone) {
                    val ii = dec.dequeueInputBuffer(0)
                    if (ii >= 0) {
                        val ib = dec.getInputBuffer(ii)!!
                        val sz = ex.readSampleData(ib, 0)
                        if (sz < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            val st = ex.sampleTime
                            dec.queueInputBuffer(ii, 0, sz, st, 0)
                            if (durUs > 0 && st >= 0 && maxMs == 0L) prog.report(label, minOf(99L, st * 100 / durUs).toInt())
                            ex.advance()
                        }
                        did = true
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, if (did) 0L else 5000L)
                if (oi >= 0) {
                    val ob = dec.getOutputBuffer(oi)!!
                    if (info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        fc.write(ob)
                        written += info.size
                    }
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    dec.releaseOutputBuffer(oi, false)
                    if (eos) outDone = true
                    if (maxMs > 0 && written >= (maxMs * rate / 1000) * chn * 2) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = dec.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    chn = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (nf.containsKey(MediaFormat.KEY_PCM_ENCODING) && nf.getInteger(MediaFormat.KEY_PCM_ENCODING) != 2)
                        throw IllegalStateException("Este audio se decodifica en un formato PCM no soportado")
                }
            }
            os.close()
            os = null
            RandomAccessFile(out, "rw").use { r -> r.setLength(r.length() - (r.length() % (chn * 2))) }
            return Pcm(out, rate, chn)
        } finally {
            try { os?.close() } catch (e: Exception) { }
            try { dec?.stop() } catch (e: Exception) { }
            try { dec?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
        }
    }

    private fun wavHeader(p: Pcm, size: Long): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt((36 + size).toInt()); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(p.ch.toShort())
        b.putInt(p.rate); b.putInt(p.rate * p.ch * 2); b.putShort((p.ch * 2).toShort()); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(size.toInt())
        return b.array()
    }

    fun wav(p: Pcm, out: File, prog: Prog, label: String) {
        val size = p.bytes
        FileOutputStream(out).use { fo ->
            fo.write(wavHeader(p, size))
            FileInputStream(p.file).use { fi ->
                val b = ByteArray(1 shl 20)
                var done = 0L
                while (done < size) {
                    val n = fi.read(b, 0, minOf(b.size.toLong(), size - done).toInt())
                    if (n <= 0) break
                    fo.write(b, 0, n)
                    done += n
                    prog.report(label, minOf(99L, done * 100 / maxOf(1L, size)).toInt())
                }
            }
        }
    }

    fun m4a(p: Pcm, out: File, prog: Prog, label: String) {
        val rate = p.rate
        val ch = p.ch
        val fm = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, ch)
        fm.setInteger(MediaFormat.KEY_AAC_PROFILE, 2)
        fm.setInteger(MediaFormat.KEY_BIT_RATE, if (ch == 1) 96000 else 160000)
        fm.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        val total = maxOf(1L, p.bytes)
        var enc: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var started = false
        val fis = FileInputStream(p.file)
        try {
            enc = MediaCodec.createEncoderByType("audio/mp4a-latm")
            enc.configure(fm, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val fc = fis.channel
            val info = MediaCodec.BufferInfo()
            var track = -1
            var fed = 0L
            var inDone = false
            var outDone = false
            fun pts() = fed / (2L * ch) * 1000000L / rate
            while (!outDone) {
                prog.check()
                var did = false
                if (!inDone) {
                    val ii = enc.dequeueInputBuffer(0)
                    if (ii >= 0) {
                        val ib = enc.getInputBuffer(ii)!!
                        ib.clear()
                        val cap = ib.capacity()
                        ib.limit(cap - (cap % (2 * ch)))
                        val n = fc.read(ib)
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, pts(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            enc.queueInputBuffer(ii, 0, n, pts(), 0)
                            fed += n
                            prog.report(label, minOf(99L, fed * 100 / total).toInt())
                        }
                        did = true
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, if (did) 0L else 5000L)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(enc.outputFormat)
                    muxer.start()
                    started = true
                } else if (oi >= 0) {
                    val ob = enc.getOutputBuffer(oi)!!
                    val cfg = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (info.size > 0 && !cfg && started) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        muxer.writeSampleData(track, ob, info)
                    }
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    enc.releaseOutputBuffer(oi, false)
                    if (eos) outDone = true
                }
            }
        } finally {
            try { fis.close() } catch (e: Exception) { }
            try { enc?.stop() } catch (e: Exception) { }
            try { enc?.release() } catch (e: Exception) { }
            if (started) try { muxer?.stop() } catch (e: Exception) { }
            try { muxer?.release() } catch (e: Exception) { }
        }
    }

    /** Convierte un WAV de TTS a PCM. Si no es PCM 16 bits se decodifica con MediaCodec. */
    fun wavToPcm(wav: File, out: File, prog: Prog): Pcm {
        try {
            val head = ByteArray(8192)
            val got = FileInputStream(wav).use { it.read(head) }
            if (got >= 44 && String(head, 0, 4) == "RIFF") {
                val bb = ByteBuffer.wrap(head, 0, got).order(ByteOrder.LITTLE_ENDIAN)
                var pos = 12
                var tag = 0; var ch = 0; var rate = 0; var bits = 0
                var dOff = -1; var dLen = 0L
                while (pos + 8 <= got) {
                    val id = String(head, pos, 4)
                    val sz = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                    if (id == "fmt ") {
                        tag = bb.getShort(pos + 8).toInt() and 0xFFFF
                        ch = bb.getShort(pos + 10).toInt()
                        rate = bb.getInt(pos + 12)
                        bits = bb.getShort(pos + 22).toInt()
                    } else if (id == "data") { dOff = pos + 8; dLen = sz; break }
                    pos += (8 + sz + (sz % 2)).toInt()
                }
                if (dOff > 0 && (tag == 1 || tag == 65534) && bits == 16 && ch in 1..2) {
                    val fileLen = wav.length()
                    var len = dLen
                    if (len <= 0 || dOff + len > fileLen) len = fileLen - dOff
                    len -= len % (ch * 2)
                    if (len <= 0) throw IllegalStateException("La narración quedó vacía. Prueba con otro motor de voz.")
                    RandomAccessFile(wav, "r").use { r ->
                        r.seek(dOff.toLong())
                        FileOutputStream(out).use { o ->
                            val b = ByteArray(1 shl 18)
                            var left = len
                            while (left > 0) {
                                val n = r.read(b, 0, minOf(left, b.size.toLong()).toInt())
                                if (n <= 0) break
                                o.write(b, 0, n); left -= n
                            }
                        }
                    }
                    return Pcm(out, rate, ch)
                }
            }
        } catch (e: IllegalStateException) { throw e } catch (e: Exception) { }
        return decode(Uri.fromFile(wav), out, prog, "Importando narración")
    }
}
