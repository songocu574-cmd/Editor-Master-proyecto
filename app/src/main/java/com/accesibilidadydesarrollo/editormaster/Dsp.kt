package com.accesibilidadydesarrollo.editormaster

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

object Dsp {
    const val BLK = 4096

    fun copyRange(inF: File, startB: Long, count: Long, wr: PcmWriter, prog: Prog? = null) {
        RandomAccessFile(inF, "r").use { r ->
            r.seek(startB)
            val b = ByteArray(1 shl 18)
            var left = count
            while (left > 0) {
                prog?.check()
                val n = r.read(b, 0, minOf(left, b.size.toLong()).toInt())
                if (n <= 0) break
                wr.raw(b, 0, n)
                left -= n
            }
        }
    }

    fun toStereo(p: Pcm, prog: Prog): Pcm =
        if (p.ch <= 2) p else convert(p, p.rate, 2, Work.tmp("down.pcm"), prog, "Mezclando a estéreo")

    fun fit(p: Pcm, rate: Int, ch: Int, prog: Prog, label: String): Pcm =
        if (p.rate == rate && p.ch == ch) p else convert(p, rate, ch, Work.tmp("fit.pcm"), prog, label)

    fun convert(inP: Pcm, outRate: Int, outCh: Int, out: File, prog: Prog, label: String): Pcm {
        val ratio = inP.rate.toDouble() / outRate
        val totalIn = maxOf(1L, inP.frames)
        PcmReader(inP.file, inP.ch).use { rd ->
            PcmWriter(out, outCh).use { wr ->
                val w = FrameWin(rd, inP.ch)
                val o = DoubleArray(2048 * outCh)
                var k = 0L
                var finished = false
                while (!finished) {
                    var cnt = 0
                    while (cnt < 2048) {
                        val pos = k * ratio
                        val g0 = floor(pos).toLong()
                        w.fill(g0 + 2)
                        if (g0 >= w.base + w.n) { finished = true; break }
                        val f = pos - g0
                        val l0 = w.at(g0, 0)
                        val l1 = w.at(g0 + 1, 0)
                        val r0 = if (inP.ch >= 2) w.at(g0, 1) else l0
                        val r1 = if (inP.ch >= 2) w.at(g0 + 1, 1) else l1
                        val l = l0 + (l1 - l0) * f
                        val r = r0 + (r1 - r0) * f
                        if (outCh == 1) o[cnt] = (l + r) / 2 else { o[cnt * 2] = l; o[cnt * 2 + 1] = r }
                        cnt++; k++
                    }
                    wr.write(o, cnt * outCh)
                    w.shiftTo(floor(k * ratio).toLong() - 1)
                    prog.report(label, minOf(99L, w.base * 100 / totalIn).toInt())
                }
            }
        }
        return Pcm(out, outRate, outCh)
    }

    fun streamFx(p: Pcm, out: File, fx: Fx, prog: Prog, label: String): Pcm {
        val ch = p.ch
        val total = maxOf(1L, p.file.length())
        var read = 0L
        PcmReader(p.file, ch, BLK).use { rd ->
            PcmWriter(out, ch).use { wr ->
                val v = DoubleArray(BLK * ch)
                while (true) {
                    val m = rd.read(v, 0, BLK)
                    if (m <= 0) break
                    fx.proc(v, m)
                    wr.write(v, m * ch)
                    read += m.toLong() * ch * 2
                    prog.report(label, minOf(99L, read * 100 / total).toInt())
                }
                var left = fx.tail
                while (left > 0) {
                    val m = minOf(BLK.toLong(), left).toInt()
                    java.util.Arrays.fill(v, 0, m * ch, 0.0)
                    fx.proc(v, m)
                    wr.write(v, m * ch)
                    left -= m
                    prog.check()
                }
                if (wr.clipped > 0) Say.say("Aviso: el resultado saturó el volumen en algunas partes. Si suena distorsionado, baja la ganancia.")
            }
        }
        return Pcm(out, p.rate, ch)
    }

    fun gain(p: Pcm, g: Double, out: File, prog: Prog, label: String) =
        streamFx(p, out, Fxs.gain(p.ch, g), prog, label)

    fun effect(p: Pcm, id: String, params: Map<String, Double>, out: File, prog: Prog, label: String): Pcm {
        val def = findEffect(id) ?: throw IllegalStateException("Efecto desconocido: $id")
        val fx = Fxs.build(id, p.rate, p.ch, normParams(def, params))
        return streamFx(p, out, fx, prog, label)
    }

    fun fades(p: Pcm, inMs: Long, outMs: Long, out: File, prog: Prog): Pcm {
        if (inMs <= 0 && outMs <= 0) return p
        val total = p.frames
        val ch = p.ch
        val fiF = p.rate * inMs / 1000
        val foF = p.rate * outMs / 1000
        var g0 = 0L
        val fx = object : Fx {
            override val tail = 0L
            override fun proc(v: DoubleArray, n: Int) {
                for (i in 0 until n) {
                    val g = g0 + i
                    var gain = 1.0
                    if (fiF > 0 && g < fiF) gain = g.toDouble() / fiF
                    if (foF > 0) {
                        val r = total - g
                        if (r <= foF) { val x = r.toDouble() / foF; if (x < gain) gain = x }
                    }
                    if (gain < 1.0) for (c in 0 until ch) v[i * ch + c] *= gain
                }
                g0 += n
            }
        }
        return streamFx(p, out, fx, prog, "Renderizando desvanecimiento")
    }

    fun peak(p: Pcm, prog: Prog): Double {
        var pk = 0.0
        var read = 0L
        val total = maxOf(1L, p.file.length())
        PcmReader(p.file, p.ch, BLK).use { rd ->
            val v = DoubleArray(BLK * p.ch)
            while (true) {
                val m = rd.read(v, 0, BLK)
                if (m <= 0) break
                for (i in 0 until m * p.ch) { val a = abs(v[i]); if (a > pk) pk = a }
                read += m.toLong() * p.ch * 2
                prog.report("Analizando niveles de volumen", minOf(99L, read * 100 / total).toInt())
            }
        }
        return pk
    }

    fun normalize(p: Pcm, targetDb: Double, out: File, prog: Prog): Pcm {
        val pk = peak(p, prog)
        if (pk < 16) throw IllegalStateException("El audio es casi silencio, no se puede normalizar")
        val g = 32767 * 10.0.pow(targetDb / 20) / pk
        return gain(p, g, out, prog, "Normalizando niveles")
    }

    fun reverse(p: Pcm, out: File, prog: Prog): Pcm {
        val ch = p.ch
        val totalF = maxOf(1L, p.frames)
        PcmReader(p.file, ch, BLK).use { rd ->
            PcmWriter(out, ch).use { wr ->
                var pos = totalF
                val v = DoubleArray(BLK * ch)
                val o = DoubleArray(BLK * ch)
                while (pos > 0) {
                    val n = minOf(BLK.toLong(), pos).toInt()
                    pos -= n
                    rd.seekFrame(pos)
                    val got = rd.read(v, 0, n)
                    if (got < n) throw IllegalStateException("Lectura incompleta al invertir el audio")
                    for (i in 0 until n) for (c in 0 until ch) o[i * ch + c] = v[(n - 1 - i) * ch + c]
                    wr.write(o, n * ch)
                    prog.report("Invirtiendo el audio", minOf(99L, (totalF - pos) * 100 / totalF).toInt())
                }
            }
        }
        return Pcm(out, p.rate, ch)
    }

    // ---------- Tono y tempo ----------
    fun pitchTempoLabel(semis: Double, tempo: Double) = when {
        semis != 0.0 && tempo != 100.0 -> "Renderizando tono y tempo"
        semis != 0.0 -> "Renderizando tono"
        else -> "Renderizando tempo"
    }

    fun pitchTempo(inP: Pcm, semis: Double, tempoPct: Double, prog: Prog): Pcm {
        val pf = 2.0.pow(semis / 12)
        val f = (tempoPct / 100) / pf
        val needStretch = abs(f - 1) > 0.0005
        val needPitch = abs(pf - 1) > 0.0005
        if (!needStretch && !needPitch) return inP
        val lbl = pitchTempoLabel(semis, tempoPct)
        val cut = if (needStretch && needPitch) 80 else 100
        var cur = inP
        if (needStretch) cur = stretch(cur, f, Work.tmp("estirado.pcm"), SubProg(prog, lbl, 0, cut), lbl)
        if (needPitch) cur = resampleCubic(cur, pf, Work.tmp("tono.pcm"), SubProg(prog, lbl, if (needStretch) cut else 0, 100), lbl)
        return cur
    }

    fun resampleCubic(p: Pcm, ratio: Double, out: File, prog: Prog, label: String): Pcm {
        val ch = p.ch
        val totalIn = maxOf(1L, p.frames)
        PcmReader(p.file, ch).use { rd ->
            PcmWriter(out, ch).use { wr ->
                val w = FrameWin(rd, ch)
                val o = DoubleArray(2048 * ch)
                var k = 0L
                var finished = false
                while (!finished) {
                    var cnt = 0
                    while (cnt < 2048) {
                        val pos = k * ratio
                        val g = floor(pos).toLong()
                        w.fill(g + 3)
                        if (g >= w.base + w.n) { finished = true; break }
                        val f = pos - g
                        for (c in 0 until ch) {
                            val y0 = w.at(g - 1, c); val y1 = w.at(g, c); val y2 = w.at(g + 1, c); val y3 = w.at(g + 2, c)
                            val c1 = 0.5 * (y2 - y0)
                            val c2 = y0 - 2.5 * y1 + 2 * y2 - 0.5 * y3
                            val c3 = 0.5 * (y3 - y0) + 1.5 * (y1 - y2)
                            o[cnt * ch + c] = ((c3 * f + c2) * f + c1) * f + y1
                        }
                        cnt++; k++
                    }
                    wr.write(o, cnt * ch)
                    w.shiftTo(floor(k * ratio).toLong() - 2)
                    prog.report(label, minOf(99L, maxOf(0L, w.base) * 100 / totalIn).toInt())
                }
            }
        }
        return Pcm(out, p.rate, ch)
    }

    /** Cambia la duración sin cambiar el tono (WSOLA). factor > 1 acelera. */
    fun stretch(inP: Pcm, factor: Double, out: File, prog: Prog, label: String): Pcm {
        val ch = inP.ch
        val H = if (inP.rate < 32000) 1024 else 2048
        val N = 2 * H
        val D = H / 4
        val CS = 16
        val NC = H / CS
        val FS = 2
        val FSTEP = 4
        val NF = H / FSTEP
        val Ha = H * factor
        val totalFrames = maxOf(1L, inP.frames)
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
        val win0 = DoubleArray(N) { if (it < H) 1.0 else win[it] }
        val acc = Array(ch) { DoubleArray(N) }
        val want = maxOf(1L, Math.round(totalFrames / factor))
        var wrote = 0L
        PcmReader(inP.file, ch).use { rd ->
            PcmWriter(out, ch).use { wr ->
                val w = FrameWin(rd, ch, true)
                val refc = DoubleArray(NC)
                val reff = DoubleArray(NF)
                val tmpOut = DoubleArray(H * ch)
                fun emit(count: Int) {
                    val c = minOf(count.toLong(), want - wrote).toInt()
                    if (c <= 0) return
                    for (i in 0 until c) for (cc in 0 until ch) tmpOut[i * ch + cc] = acc[cc][i]
                    wr.write(tmpOut, c * ch)
                    wrote += c
                }
                var k = 0L
                var prevA = 0L
                while (true) {
                    val pin = k * Ha
                    if (pin >= totalFrames) break
                    var a0 = 0L
                    if (k > 0) {
                        val c0 = floor(pin + 0.5).toLong()
                        w.ensure(c0 + D + N + 1)
                        val rs = prevA + H
                        w.ensure(rs + H + 1)
                        val rb = (rs - w.base).toInt()
                        var lo = c0 - D
                        val hi = c0 + D
                        if (lo < 0) lo = 0
                        val bm = w.mono
                        for (j in 0 until NC) refc[j] = bm[rb + j * CS]
                        var best = Double.MAX_VALUE
                        var bestA = c0
                        var cand = lo
                        while (cand <= hi) {
                            val cb = (cand - w.base).toInt()
                            var cost = 0.0
                            var j = 0
                            while (j < NC) {
                                val d = refc[j] - bm[cb + j * CS]
                                cost += d * d
                                if ((j and 15) == 15 && cost >= best) break
                                j++
                            }
                            if (cost < best) { best = cost; bestA = cand }
                            cand += CS
                        }
                        for (j in 0 until NF) reff[j] = bm[rb + j * FSTEP]
                        var lo2 = bestA - CS
                        var hi2 = bestA + CS
                        if (lo2 < lo) lo2 = lo
                        if (hi2 > hi) hi2 = hi
                        best = Double.MAX_VALUE
                        cand = lo2
                        while (cand <= hi2) {
                            val cb = (cand - w.base).toInt()
                            var cost = 0.0
                            var j = 0
                            while (j < NF) {
                                val d = reff[j] - bm[cb + j * FSTEP]
                                cost += d * d
                                if ((j and 31) == 31 && cost >= best) break
                                j++
                            }
                            if (cost < best) { best = cost; bestA = cand }
                            cand += FS
                        }
                        a0 = bestA
                    }
                    w.ensure(a0 + N + 1)
                    val ww = if (k == 0L) win0 else win
                    val off = (a0 - w.base).toInt()
                    val dd = w.d
                    for (c in 0 until ch) {
                        val ac = acc[c]
                        for (i in 0 until N) ac[i] += dd[(off + i) * ch + c] * ww[i]
                    }
                    emit(H)
                    for (c in 0 until ch) {
                        val ac = acc[c]
                        for (i in 0 until H) { ac[i] = ac[i + H]; ac[i + H] = 0.0 }
                    }
                    prevA = a0
                    k++
                    var keepFrom = minOf(floor(k * Ha + 0.5).toLong() - D, prevA + H)
                    if (keepFrom < 0) keepFrom = 0
                    w.shiftTo(keepFrom)
                    prog.report(label, minOf(99L, (pin * 100 / totalFrames).toLong()).toInt())
                }
                emit(H)
            }
        }
        return Pcm(out, inP.rate, ch)
    }

    // ---------- Cortes ----------
    class Keep(val s: Long, val e: Long?)
    sealed class Op
    class SilOp(val ms: Long) : Op()
    class CopyOp(val s: Long, val e: Long?) : Op()
    class Sil(val pos: Long, val ms: Long)

    private fun keepsOf(cuts: List<Pair<Long, Long>>, dur: Long): List<Keep> {
        val keeps = ArrayList<Keep>()
        var cursor = 0L
        for (x in cuts.sortedBy { it.first }) {
            if (x.first > cursor) keeps.add(Keep(cursor, x.first))
            if (x.second > cursor) cursor = x.second
        }
        if (cursor < dur) keeps.add(Keep(cursor, null))
        return keeps
    }

    private fun buildOps(keeps: List<Keep>, silences: List<Sil>): List<Op> {
        val sil = silences.sortedBy { it.pos }
        val ops = ArrayList<Op>()
        var si = 0
        for (k in keeps) {
            while (si < sil.size && sil[si].pos <= k.s) { ops.add(SilOp(sil[si].ms)); si++ }
            var cur = k.s
            while (si < sil.size && (k.e == null || sil[si].pos < k.e)) {
                val p = sil[si].pos
                if (p > cur) { ops.add(CopyOp(cur, p)); cur = p }
                ops.add(SilOp(sil[si].ms)); si++
            }
            ops.add(CopyOp(cur, k.e))
        }
        while (si < sil.size) { ops.add(SilOp(sil[si].ms)); si++ }
        return ops
    }

    class Trim(val thr: Double, val minMs: Long, val keepMs: Long)

    private fun msToByte(ms: Long, p: Pcm) = (ms * p.rate / 1000) * p.ch * 2

    fun assemble(p: Pcm, cuts: List<Pair<Long, Long>>, silences: List<Sil>, trim: Trim?, out: File, prog: Prog): Pcm {
        val keeps = keepsOf(cuts, p.durMs)
        if (keeps.isEmpty()) throw IllegalStateException("Todo el audio está cortado")
        val ops = buildOps(keeps, silences)
        PcmWriter(out, p.ch).use { wr ->
            for ((i, op) in ops.withIndex()) {
                prog.report("Ensamblando audio", minOf(99, i * 100 / maxOf(1, ops.size)))
                when (op) {
                    is SilOp -> wr.zeros(op.ms * p.rate / 1000)
                    is CopyOp -> {
                        val sB = msToByte(op.s, p)
                        var eB = if (op.e != null) msToByte(op.e, p) else p.bytes
                        if (eB > p.bytes) eB = p.bytes
                        if (eB > sB) {
                            if (trim != null) removeSilence(p, sB, eB, trim, wr, prog)
                            else copyRange(p.file, sB, eB - sB, wr, prog)
                        }
                    }
                }
            }
        }
        return Pcm(out, p.rate, p.ch)
    }

    private fun removeSilence(p: Pcm, startB: Long, endB: Long, t: Trim, wr: PcmWriter, prog: Prog) {
        val fb = p.ch * 2
        val win = max(1, p.rate / 100)
        val winBytes = win * fb
        val thr = 32768 * 10.0.pow(t.thr / 20)
        val total = max(0L, endB - startB)
        val flags = ArrayList<Boolean>()
        RandomAccessFile(p.file, "r").use { r ->
            r.seek(startB)
            val b = ByteArray(winBytes)
            var consumed = 0L
            while (true) {
                val want = minOf(winBytes.toLong(), total - consumed).toInt()
                if (want < fb) break
                r.readFully(b, 0, want)
                val bb = ByteBuffer.wrap(b, 0, want).order(ByteOrder.LITTLE_ENDIAN)
                var pk = 0
                for (i in 0 until (want / 2)) { val a = abs(bb.getShort(i * 2).toInt()); if (a > pk) pk = a }
                consumed += want
                flags.add(pk < thr)
                if (flags.size % 500 == 0) prog.report("Analizando silencios", minOf(99L, consumed * 100 / maxOf(1L, total)).toInt())
            }
        }
        val nw = flags.size
        val minWin = max(1, (t.minMs / 10).toInt())
        val keepWin = (t.keepMs / 10).toInt()
        val drop = BooleanArray(nw)
        var i = 0
        while (i < nw) {
            if (flags[i]) {
                var j = i
                while (j + 1 < nw && flags[j + 1]) j++
                if (j - i + 1 >= minWin) for (q in (i + keepWin)..j) drop[q] = true
                i = j + 1
            } else i++
        }
        var q = 0
        while (q < nw) {
            if (drop[q]) { q++; continue }
            var e = q
            while (e + 1 < nw && !drop[e + 1]) e++
            val sB = startB + q.toLong() * winBytes
            val eB = startB + minOf((e + 1).toLong() * winBytes, total)
            copyRange(p.file, sB, eB - sB, wr, prog)
            q = e + 1
        }
    }

    // ---------- Mezcla, bucles y ducking ----------
    fun loopTo(p: Pcm, targetBytes: Long, out: File, prog: Prog): Pcm {
        var len = p.file.length()
        len -= len % 4
        if (len < 4) throw IllegalStateException("La música está vacía")
        var left = targetBytes - (targetBytes % 4)
        RandomAccessFile(p.file, "r").use { r ->
            java.io.FileOutputStream(out).use { o ->
                val b = ByteArray(1 shl 18)
                var pos = 0L
                while (left > 0) {
                    prog.check()
                    var n = minOf(b.size.toLong(), len - pos, left).toInt()
                    n -= n % 4
                    if (n <= 0) { r.seek(0); pos = 0; continue }
                    r.seek(pos)
                    val g = r.read(b, 0, n)
                    if (g <= 0) { pos = 0; continue }
                    o.write(b, 0, g)
                    pos += g; left -= g
                    if (pos >= len) pos = 0
                }
            }
        }
        return Pcm(out, p.rate, p.ch)
    }

    class MixTrack(val p: Pcm, val vol: Double, val delay: Long)

    fun mix(tracks: List<MixTrack>, out: File, prog: Prog): Pcm {
        val B = 2048
        val rd = tracks.map { PcmReader(it.p.file, 2, B) }
        val skip = LongArray(tracks.size) { tracks[it].delay }
        val eof = BooleanArray(tracks.size)
        var maxLen = 1L
        for (t in tracks) maxLen = max(maxLen, t.p.frames + t.delay)
        try {
            PcmWriter(out, 2).use { wr ->
                val acc = DoubleArray(B * 2)
                val tmp = DoubleArray(B * 2)
                var done = 0L
                while (true) {
                    java.util.Arrays.fill(acc, 0.0)
                    var maxN = 0
                    for (ti in tracks.indices) {
                        var pos = 0
                        if (skip[ti] > 0) { val z = minOf(skip[ti], B.toLong()).toInt(); skip[ti] -= z.toLong(); pos = z }
                        if (pos < B && !eof[ti]) {
                            val m = rd[ti].read(tmp, 0, B - pos)
                            if (m < B - pos) eof[ti] = true
                            for (i in 0 until m * 2) acc[pos * 2 + i] += tmp[i] * tracks[ti].vol
                            pos += m
                        }
                        if (pos > maxN) maxN = pos
                    }
                    if (maxN == 0) break
                    wr.write(acc, maxN * 2)
                    done += maxN
                    prog.report("Mezclando pistas", minOf(99L, done * 100 / maxLen).toInt())
                }
                if (wr.clipped > 0) Say.say("Aviso: la mezcla saturó el volumen en algunas partes. Si suena distorsionada, baja los volúmenes.")
            }
        } finally { rd.forEach { try { it.close() } catch (e: Exception) { } } }
        return Pcm(out, tracks[0].p.rate, 2)
    }

    class DuckP(val voiceVol: Double, val musicVol: Double, val duck: Double, val thr: Double,
                val atk: Double, val hold: Double, val rel: Double, val delayFrames: Long)

    fun duckMix(voice: Pcm, music: Pcm, d: DuckP, out: File, prog: Prog): Pcm {
        val rate = voice.rate
        val total = voice.frames
        val thr = 32768 * 10.0.pow(d.thr / 20)
        val holdF = (rate * d.hold / 1000).toInt()
        val aA = 1 - exp(-1 / (rate * max(1.0, d.atk) / 1000))
        val aR = 1 - exp(-1 / (rate * max(1.0, d.rel) / 1000))
        val duck = d.duck / 100
        val vVol = d.voiceVol / 100
        val mVol = d.musicVol / 100
        var skip = d.delayFrames
        var env = 0.0
        var hold = 0
        val B = 2048
        PcmReader(voice.file, 2, B).use { fv ->
            PcmReader(music.file, 2, B).use { fm ->
                PcmWriter(out, 2).use { wr ->
                    val vs = DoubleArray(B * 2)
                    val ms = DoubleArray(B * 2)
                    val o = DoubleArray(B * 2)
                    var done = 0L
                    while (done < total) {
                        val nv = fv.read(vs, 0, minOf(B.toLong(), total - done).toInt())
                        if (nv <= 0) break
                        var lead = 0
                        if (skip > 0) { lead = minOf(skip, nv.toLong()).toInt(); skip -= lead }
                        val need = nv - lead
                        var got = 0
                        if (need > 0) got = fm.read(ms, 0, need)
                        for (i in 0 until nv) {
                            val l = vs[i * 2]; val r = vs[i * 2 + 1]
                            val lvl = max(abs(l), abs(r))
                            if (lvl > thr) hold = holdF
                            var target = 0.0
                            if (hold > 0) { target = 1.0; hold-- }
                            env += (target - env) * (if (target > env) aA else aR)
                            val g = mVol * (1 - (1 - duck) * env)
                            var ml = 0.0; var mr = 0.0
                            val mi = i - lead
                            if (mi >= 0 && mi < got) { ml = ms[mi * 2]; mr = ms[mi * 2 + 1] }
                            o[i * 2] = l * vVol + ml * g
                            o[i * 2 + 1] = r * vVol + mr * g
                        }
                        wr.write(o, nv * 2)
                        done += nv
                        prog.report("Aplicando el ducking", minOf(99L, done * 100 / maxOf(1L, total)).toInt())
                    }
                    if (wr.clipped > 0) Say.say("Aviso: la mezcla saturó el volumen en algunas partes. Si suena distorsionada, baja los volúmenes.")
                }
            }
        }
        return Pcm(out, rate, 2)
    }

    fun truncate(p: Pcm, maxBytes: Long, out: File, prog: Prog): Pcm {
        val count = minOf(p.file.length(), maxBytes)
        PcmWriter(out, p.ch).use { wr -> copyRange(p.file, 0, count, wr, prog) }
        return Pcm(out, p.rate, p.ch)
    }

    fun slice(p: Pcm, startMs: Long, lengthMs: Long, out: File, prog: Prog): Pcm {
        val frameBytes = p.ch * 2L
        val start = ((startMs.coerceAtLeast(0L) * p.rate / 1000) * frameBytes).coerceAtMost(p.bytes)
        val requested = (lengthMs.coerceAtLeast(0L) * p.rate / 1000) * frameBytes
        val count = minOf(requested, p.bytes - start)
        PcmWriter(out, p.ch).use { wr -> copyRange(p.file, start, count, wr, prog) }
        return Pcm(out, p.rate, p.ch)
    }

    fun silence(durMs: Long, out: File): Pcm {
        PcmWriter(out, 2).use { it.zeros(44100L * durMs / 1000) }
        return Pcm(out, 44100, 2)
    }

    fun concat(parts: List<Pcm>, out: File, prog: Prog): Pcm {
        PcmWriter(out, parts[0].ch).use { wr -> for (x in parts) copyRange(x.file, 0, x.file.length(), wr, prog) }
        return Pcm(out, parts[0].rate, parts[0].ch)
    }

    // ---------- Narración ----------
    fun insertClip(cur: Pcm, nr: Pcm, posMs: Long, out: File, prog: Prog): Pcm {
        val total = cur.bytes
        var posB = msToByte(posMs, cur)
        if (posB > total) posB = total
        PcmWriter(out, cur.ch).use { wr ->
            copyRange(cur.file, 0, posB, wr, prog)
            copyRange(nr.file, 0, nr.file.length(), wr, prog)
            copyRange(cur.file, posB, total - posB, wr, prog)
        }
        return Pcm(out, cur.rate, cur.ch)
    }

    fun overlay(cur: Pcm, nr: Pcm, posMs: Long, duckPct: Double, out: File, prog: Prog): Pcm {
        val ch = cur.ch
        val rate = cur.rate
        val total = cur.frames
        val nFrames = nr.frames
        val startF = minOf(total, posMs * rate / 1000)
        val endF = startF + nFrames
        val duck = duckPct / 100
        val ducking = duck < 0.999
        val zoneEnd = if (ducking) endF + (rate * 1.5).toLong() else endF
        val outTotal = max(total, endF)
        val thr = 300.0
        val holdF = (rate * 0.15).toInt()
        val aA = 1 - exp(-1 / (rate * 0.02))
        val aR = 1 - exp(-1 / (rate * 0.25))
        var env = 0.0
        var hold = 0
        val B = 4096
        PcmReader(cur.file, ch, B).use { fi ->
            PcmReader(nr.file, ch, B).use { fn ->
                PcmWriter(out, ch).use { wr ->
                    val v = DoubleArray(B * ch)
                    val nv = DoubleArray(B * ch)
                    var g0 = 0L
                    while (g0 < outTotal) {
                        val m = minOf(B.toLong(), outTotal - g0).toInt()
                        java.util.Arrays.fill(v, 0, m * ch, 0.0)
                        if (g0 < total) fi.read(v, 0, minOf(m.toLong(), total - g0).toInt())
                        val a = max(g0, startF)
                        val b = minOf(g0 + m, zoneEnd)
                        if (b > a) {
                            val ne = minOf(b, endF)
                            var nn = 0
                            if (ne > a) nn = fn.read(nv, 0, (ne - a).toInt())
                            val off = (a - g0).toInt()
                            for (i in 0 until (b - a).toInt()) {
                                var g = 1.0
                                if (ducking) {
                                    var lvl = 0.0
                                    if (i < nn) for (c in 0 until ch) lvl = max(lvl, abs(nv[i * ch + c]))
                                    if (lvl > thr) hold = holdF
                                    var target = 0.0
                                    if (hold > 0) { target = 1.0; hold-- }
                                    env += (target - env) * (if (target > env) aA else aR)
                                    g = 1 - (1 - duck) * env
                                }
                                for (c in 0 until ch) {
                                    val j = (off + i) * ch + c
                                    v[j] = v[j] * g + (if (i < nn) nv[i * ch + c] else 0.0)
                                }
                            }
                        }
                        wr.write(v, m * ch)
                        g0 += m
                        prog.report("Colocando la narración", minOf(99L, g0 * 100 / maxOf(1L, outTotal)).toInt())
                    }
                }
            }
        }
        return Pcm(out, rate, ch)
    }
}
