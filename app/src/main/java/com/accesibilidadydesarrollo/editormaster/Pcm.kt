package com.accesibilidadydesarrollo.editormaster

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/** Audio PCM de 16 bits intercalado, guardado en un archivo temporal. */
class Pcm(val file: File, val rate: Int, val ch: Int) {
    val bytes: Long get() { val l = file.length(); return l - (l % (ch * 2)) }
    val frames: Long get() = bytes / (ch * 2)
    val durMs: Long get() = frames * 1000 / rate
}

class PcmReader(file: File, val ch: Int, val cap: Int = 8192) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val buf = ByteArray(cap * ch * 2)
    fun seekFrame(f: Long) { raf.seek(f * ch * 2) }
    fun seekByte(b: Long) { raf.seek(b) }

    /** Lee hasta [frames] fotogramas en out a partir del fotograma outOff. Devuelve los leídos. */
    fun read(out: DoubleArray, outOff: Int, frames: Int): Int {
        var done = 0
        while (done < frames) {
            val want = minOf(frames - done, cap)
            val bytes = want * ch * 2
            var got = 0
            while (got < bytes) {
                val r = raf.read(buf, got, bytes - got)
                if (r <= 0) break
                got += r
            }
            val fr = got / (ch * 2)
            var p = 0
            var o = (outOff + done) * ch
            for (i in 0 until fr * ch) {
                out[o++] = ((buf[p].toInt() and 0xFF) or (buf[p + 1].toInt() shl 8)).toShort().toDouble()
                p += 2
            }
            done += fr
            if (fr < want) break
        }
        return done
    }

    override fun close() { raf.close() }
}

class PcmWriter(file: File, val ch: Int) : Closeable {
    private val os = BufferedOutputStream(FileOutputStream(file), 1 shl 16)
    var clipped = 0L
    private var bytes = ByteArray(1 shl 15)

    fun write(v: DoubleArray, nSamples: Int) {
        if (bytes.size < nSamples * 2) bytes = ByteArray(nSamples * 2)
        var p = 0
        for (i in 0 until nSamples) {
            var x = v[i]
            if (x > 32767.0) { x = 32767.0; clipped++ } else if (x < -32768.0) { x = -32768.0; clipped++ }
            val s = Math.floor(x + 0.5).toInt()
            bytes[p++] = s.toByte()
            bytes[p++] = (s shr 8).toByte()
        }
        os.write(bytes, 0, nSamples * 2)
    }

    fun raw(b: ByteArray, off: Int, len: Int) { os.write(b, off, len) }

    fun zeros(frames: Long) {
        val z = ByteArray(1 shl 16)
        var left = frames * ch * 2
        while (left > 0) {
            val n = minOf(left, z.size.toLong()).toInt()
            os.write(z, 0, n)
            left -= n
        }
    }

    override fun close() { os.close() }
}

/** Ventana deslizante sobre un archivo PCM (para remuestreo y estiramiento). */
class FrameWin(private val rd: PcmReader, val ch: Int, private val withMono: Boolean = false) {
    var base = 0L
    var n = 0
    var eof = false
    var d = DoubleArray(ch * 16384)
    var mono = DoubleArray(if (withMono) d.size else 0)
    private var r1 = 0.0
    private var r2 = 0.0
    private var r3 = 0.0
    private val tmp = DoubleArray(ch * 4096)

    private fun cap(need: Int) {
        if (need * ch > d.size) {
            var c = d.size
            while (c < need * ch) c *= 2
            d = d.copyOf(c)
            if (withMono) mono = mono.copyOf(c)
        }
    }

    private fun load() {
        val m = rd.read(tmp, 0, 4096)
        if (m <= 0) { eof = true; return }
        cap(n + m)
        System.arraycopy(tmp, 0, d, n * ch, m * ch)
        if (withMono) {
            for (i in 0 until m) {
                var s = 0.0
                for (c in 0 until ch) s += tmp[i * ch + c]
                val x = s / ch
                mono[n + i] = (x + r1 + r2 + r3) * 0.25
                r3 = r2; r2 = r1; r1 = x
            }
        }
        n += m
    }

    fun fill(upTo: Long) { while (base + n < upTo && !eof) load() }

    fun ensure(upTo: Long) {
        fill(upTo)
        if (eof && base + n < upTo) {
            val need = (upTo - base - n).toInt()
            cap(n + need)
            java.util.Arrays.fill(d, n * ch, (n + need) * ch, 0.0)
            if (withMono) java.util.Arrays.fill(mono, n, n + need, 0.0)
            n += need
        }
    }

    fun shiftTo(nb: Long) {
        if (nb <= base) return
        if (nb >= base + n) {
            if (!eof) rd.seekFrame(nb)
            n = 0
            base = nb
            return
        }
        val dd = (nb - base).toInt()
        if (dd < 4096) return
        val keep = n - dd
        System.arraycopy(d, dd * ch, d, 0, keep * ch)
        if (withMono) System.arraycopy(mono, dd, mono, 0, keep)
        n = keep
        base += dd
    }

    fun at(g: Long, c: Int): Double {
        var i = (g - base).toInt()
        if (i < 0) i = 0
        if (i >= n) i = n - 1
        if (i < 0) return 0.0
        return d[i * ch + c]
    }
}
