package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

class ToolCtx(val item: Item, val v: Pcm, val close: () -> Unit)

@Composable
fun ToolHost(item: Item, v: Pcm, body: @Composable (ToolCtx) -> Unit) {
    val ctx = remember { ToolCtx(item, v) { Nav.pop() } }
    DisposableEffect(Unit) { onDispose { Work.finishWork() } }
    body(ctx)
}

/** Pide nombre y formato, procesa, exporta y muestra la ventana final. */
fun exportEdit(srcName: String, suffix: String, title: String, make: (Prog) -> Pcm, check: ((Pcm) -> Boolean)? = null) {
    Dlg.format(baseOf(srcName) + suffix) { ext, name ->
        Jobs.run(title, block = { prog -> make(prog) }, onOk = { pcm ->
            if (check != null && !check(pcm)) {
                pcm.file.delete()
            } else {
                Jobs.run("Exportando audio", bg = Ops.MSG_AUDIO, block = { prog ->
                    try { Ops.exportPcm(pcm, ext, name, prog) } finally { pcm.file.delete() }
                }, onOk = { pub -> Dlg.done(pub) })
            }
        })
    }
}

class CutState(dur: Long) {
    val dur = dur
    val L = mutableStateOf(0.0)
    val R = mutableStateOf(dur.toDouble())
    fun summary(): String {
        val a = if (L.value > 0) "Inicio: se recorta ${spoken(L.value.toLong())}" else "Inicio: sin recorte"
        val b = if (R.value < dur) "Final: termina en ${fmtP(R.value.toLong())}, se recorta ${spoken(dur - R.value.toLong())}" else "Final: sin recorte"
        return "$a\n$b\nQuedará: ${fmtP((R.value - L.value).toLong())}"
    }
    fun cuts(): List<Pair<Long, Long>> {
        val c = ArrayList<Pair<Long, Long>>()
        if (L.value > 0) c.add(0L to L.value.toLong())
        if (R.value < dur) c.add(R.value.toLong() to VideoOps.END_MS)
        return c
    }
}

@Composable
fun CutSliders(pl: PlayerState, st: CutState, noun: String) {
    val share = remember { mutableIntStateOf(0) }
    SideEffect {
        pl.extra = { "\n" + st.summary() }
        pl.skip = { pos ->
            if (st.L.value > 0 && pos < st.L.value) st.L.value.toInt()
            else if (st.R.value < st.dur && pos >= st.R.value) END else null
        }
    }
    val dur = st.dur.toDouble()
    CardBox(C_PURPLE) {
        Stepper("Inicio del $noun", st.L, { 0.0 }, { st.R.value - 100 }, MS_STEPS, share,
            { if (it <= 0) "sin recorte" else "se recorta " + spoken(it.toLong()) })
    }
    CardBox(C_PURPLE) {
        Stepper("Final del $noun", st.R, { st.L.value + 100 }, { dur }, MS_STEPS, share,
            { if (it >= dur) "sin recorte, termina en ${fmtP(dur.toLong())}" else "termina en ${fmtP(it.toLong())}, se recorta ${spoken((dur - it).toLong())}" })
    }
    Row(Modifier.fillMaxWidth()) {
        Btn("Escuchar el inicio", Modifier.weight(1f)) { pl.seek(st.L.value.toInt()); pl.play() }
        Btn("Escuchar el final", Modifier.weight(1f)) { pl.seek(maxOf(st.L.value, st.R.value - 4000).toInt()); pl.play() }
    }
    Btn("Quitar los recortes") { st.L.value = 0.0; st.R.value = dur; Say.say("Recortes quitados") }
}

@Composable
fun PitchTempoScreen(t: ToolCtx) {
    val tempo = remember { mutableStateOf(100.0) }
    val semis = remember { mutableStateOf(0.0) }
    val pl = rememberPlayer(t.item.uri, t.item.name)
    val origMs = t.v.durMs
    ScreenFrame("Tono y tempo", t.close) {
        PlayerPanel(pl, seekButtons = false)
        CardBox(C_ORANGE) {
            Stepper("Tempo", tempo, { 50.0 }, { 200.0 }, listOf(1.0 to "1 por ciento", 5.0 to "5 por ciento", 10.0 to "10 por ciento", 25.0 to "25 por ciento"),
                fmtv = { if (it == 100.0) "100 por ciento, sin cambio" else if (it > 100) "${num(it)} por ciento, más rápido" else "${num(it)} por ciento, más lento" })
        }
        CardBox(C_PURPLE) {
            Stepper("Tono", semis, { -12.0 }, { 12.0 }, listOf(1.0 to "1 semitono", 0.5 to "medio semitono", 2.0 to "2 semitonos", 12.0 to "una octava"),
                fmtv = {
                    val a = Math.abs(it); val u = if (a == 1.0) " semitono" else " semitonos"
                    if (it == 0.0) "sin cambio" else if (it > 0) "más ${num(a)}$u, más agudo" else "menos ${num(a)}$u, más grave"
                })
        }
        CardBox(C_GREEN) {
            Lbl("Duración actual: ${fmt(origMs)}\nDuración con estos ajustes: ${fmt((origMs * 100 / tempo.value).toLong())}", 15)
        }
        Btn("Escuchar una muestra", color = C_BLUE) {
            if (semis.value == 0.0 && tempo.value == 100.0) { Say.say("Cambia el tono o el tempo para probar un cambio"); return@Btn }
            pl.pause(); Preview.stop()
            val s = semis.value; val tp = tempo.value; val start = pl.pos.toLong()
            Jobs.run("Preparando muestra", block = { Ops.previewPitchTempo(t.item.uri, start, s, tp, it) }, onOk = {
                if (Preview.play(it)) Say.say("Reproduciendo la muestra de unos ocho segundos desde la posición elegida")
                else Dlg.msg("Error", "No se pudo reproducir la muestra.")
            })
        }
        Btn("Detener la muestra") { Preview.stop(); Say.say("Muestra detenida") }
        Btn("Restablecer") { semis.value = 0.0; tempo.value = 100.0; Say.say("Tono y tempo restablecidos") }
        Btn("Exportar", color = C_ORANGE) {
            Preview.stop()
            if (semis.value == 0.0 && tempo.value == 100.0) { Say.say("No hay cambios que exportar. Cambia el tono o el tempo."); return@Btn }
            pl.pause()
            val s = semis.value; val tp = tempo.value
            val jobTitle = Dsp.pitchTempoLabel(s, tp)
            val suffix = when {
                s != 0.0 && tp != 100.0 -> "_tono_tempo"
                s != 0.0 -> "_tono"
                else -> "_tempo"
            }
            exportEdit(t.item.name, suffix, jobTitle, { Ops.pitchTempo(t.v, s, tp, it) })
        }
    }
}

@Composable
fun TrimEndsScreen(t: ToolCtx) {
    val pl = rememberPlayer(t.item.uri, t.item.name)
    val st = remember { CutState(t.v.durMs) }
    ScreenFrame("Cortar audio", t.close) {
        PlayerPanel(pl, seekButtons = true)
        CutSliders(pl, st, "audio")
        Btn("Exportar", color = C_BLUE) {
            if (st.L.value <= 0 && st.R.value >= st.dur) { Say.say("Cambia el inicio o el final para recortar"); return@Btn }
            pl.pause()
            val cuts = st.cuts()
            exportEdit(t.item.name, "_recortado", "Recortando audio", { Ops.cuts(t.v, cuts, emptyList(), it) })
        }
    }
}

@Composable
fun FragmentScreen(t: ToolCtx) {
    val pl = rememberPlayer(t.item.uri, t.item.name)
    var a by remember { mutableStateOf<Long?>(null) }
    var b by remember { mutableStateOf<Long?>(null) }
    fun valid() = a != null && b != null && b!! > a!!
    SideEffect {
        pl.extra = {
            "\nInicio del fragmento: ${a?.let { fmtP(it) } ?: "sin marcar"}\nFinal del fragmento: ${b?.let { fmtP(it) } ?: "sin marcar"}" +
                if (valid()) "\nSe quitarán ${spoken(b!! - a!!)}" else ""
        }
        pl.skip = { pos -> if (valid() && pos >= a!! && pos < b!!) b!!.toInt() else null }
    }
    ScreenFrame("Quitar fragmento", t.close) {
        PlayerPanel(pl)
        Btn("Marcar el inicio del fragmento aquí", color = C_PURPLE) {
            a = pl.position().toLong(); if (b != null && b!! <= a!!) b = null; Say.say("Inicio marcado en ${fmtP(a!!)}")
        }
        Btn("Marcar el final del fragmento aquí", color = C_PURPLE) {
            val p = pl.position().toLong()
            if (a != null && p <= a!!) Say.say("El final debe estar después del inicio") else { b = p; Say.say("Final marcado en ${fmtP(p)}") }
        }
        Btn("Escuchar cómo queda sin el fragmento") {
            if (!valid()) Say.say("Marca primero el inicio y el final") else { pl.seek(maxOf(0L, a!! - 3000).toInt()); pl.play() }
        }
        Btn("Borrar las marcas") { a = null; b = null; Say.say("Marcas borradas") }
        Btn("Exportar", color = C_BLUE) {
            if (!valid()) { Say.say("Marca primero el inicio y el final"); return@Btn }
            if (a!! <= 0 && b!! >= pl.dur) { Say.say("No puedes quitar todo el audio"); return@Btn }
            pl.pause()
            val cut = a!! to b!!
            exportEdit(t.item.name, "_sin_fragmento", "Quitando fragmento", { Ops.cuts(t.v, listOf(cut), emptyList(), it) })
        }
    }
}

@Composable
fun SilenceScreen(t: ToolCtx) {
    val pl = rememberPlayer(t.item.uri, t.item.name)
    var dlg by remember { mutableStateOf<Long?>(null) }
    ScreenFrame("Insertar silencio", t.close) {
        PlayerPanel(pl)
        if (!pl.playing) Btn("Insertar silencio en esta posición", color = C_BLUE) { pl.pause(); dlg = pl.position().toLong() }
    }
    dlg?.let { pos ->
        var txt by remember { mutableStateOf("1") }
        var sec by remember { mutableStateOf(true) }
        FullDialog("Insertar silencio en ${fmt(pos)}", { dlg = null }) {
            Field("Cantidad de silencio, de 1 a 8 dígitos", txt, { txt = it.filter { c -> c.isDigit() }.take(8) }, numeric = true)
            Btn("Unidad: ${if (sec) "segundos" else "milisegundos"}. Toca para cambiar") { sec = !sec; Say.say(if (sec) "Segundos" else "Milisegundos") }
            Btn("Exportar", color = C_BLUE) {
                val n = txt.toLongOrNull()
                if (n == null) { Say.say("Escribe una cantidad"); return@Btn }
                if (n <= 0) { Say.say("La cantidad debe ser mayor que cero"); return@Btn }
                val ms = if (sec) n * 1000 else n
                if (ms > 3600000) { Say.say("El máximo es una hora de silencio"); return@Btn }
                dlg = null
                exportEdit(t.item.name, "_silencio", "Insertando silencio", { Ops.cuts(t.v, emptyList(), listOf(Dsp.Sil(pos, ms)), it) })
            }
            Btn("Cerrar") { dlg = null }
        }
    }
}

@Composable
fun TrimSilenceScreen(t: ToolCtx) {
    val thr = remember { mutableStateOf(-40.0) }
    val minMs = remember { mutableStateOf(500.0) }
    val keep = remember { mutableStateOf(150.0) }
    ScreenFrame("Eliminar silencios", t.close) {
        CardBox(C_PURPLE) { Stepper("Umbral de silencio", thr, { -80.0 }, { -10.0 }, listOf(1.0 to "1 decibelio", 5.0 to "5 decibelios", 10.0 to "10 decibelios"), fmtv = ::dbFmt) }
        CardBox(C_PURPLE) { Stepper("Duración mínima de la pausa", minMs, { 50.0 }, { 60000.0 }, SMALL_MS_STEPS, fmtv = ::msFmt) }
        CardBox(C_PURPLE) { Stepper("Silencio que se conserva", keep, { 0.0 }, { 5000.0 }, SMALL_MS_STEPS, fmtv = ::msFmt) }
        Btn("Exportar", color = C_BLUE) {
            val tr = Dsp.Trim(thr.value, minMs.value.toLong(), keep.value.toLong())
            exportEdit(t.item.name, "_sin_silencios", "Eliminando silencios", { Ops.trimSilence(t.v, tr, it) }) { v ->
                if (v.bytes >= t.v.bytes) { Say.say("No se encontraron silencios largos con esos ajustes. No se exportó nada."); false } else true
            }
        }
    }
}

@Composable
fun FadeScreen(t: ToolCtx) {
    val fi = remember { mutableStateOf(0.0) }
    val fo = remember { mutableStateOf(0.0) }
    val share = remember { mutableIntStateOf(0) }
    val f: (Double) -> String = { if (it <= 0) "sin desvanecimiento" else secFmt(it) }
    ScreenFrame("Desvanecimiento", t.close) {
        CardBox(C_PURPLE) { Stepper("Desvanecimiento al inicio", fi, { 0.0 }, { 600.0 }, SEC_STEPS, share, f) }
        CardBox(C_PURPLE) { Stepper("Desvanecimiento al final", fo, { 0.0 }, { 600.0 }, SEC_STEPS, share, f) }
        Btn("Exportar", color = C_BLUE) {
            val a = (fi.value * 1000).toLong(); val b = (fo.value * 1000).toLong()
            if (a <= 0 && b <= 0) { Say.say("Sube al menos un desvanecimiento por encima de cero"); return@Btn }
            if (a + b > t.v.durMs) { Say.say("Los dos desvanecimientos suman más que la duración del audio, que es ${fmt(t.v.durMs)}"); return@Btn }
            exportEdit(t.item.name, "_desvanecido", "Aplicando desvanecimiento", { Ops.fade(t.v, a, b, it) })
        }
    }
}

@Composable
fun EffectScreen(def: EffectDef, t: ToolCtx) {
    val st = rememberParamStates(def)
    val start = remember { mutableStateOf(0.0) }
    ScreenFrame(def.name, t.close) {
        ParamSteppers(def, st)
        CardBox(C_BLUE) {
            Stepper("Inicio de la muestra de prueba", start, { 0.0 }, { 36000.0 },
                listOf(1.0 to "1 segundo", 5.0 to "5 segundos", 10.0 to "10 segundos", 30.0 to "30 segundos", 60.0 to "1 minuto", 600.0 to "10 minutos"), fmtv = ::secFmt)
        }
        Btn("Escuchar una muestra", color = C_BLUE) {
            Preview.stop()
            val pr = readParams(st); val s = (start.value * 1000).toLong()
            Jobs.run("Preparando muestra", block = { Ops.previewEffect(t.item.uri, s, def.id, pr, it) }, onOk = {
                if (Preview.play(it)) Say.say("Reproduciendo la muestra") else Dlg.msg("Error", "No se pudo reproducir la muestra.")
            })
        }
        Btn("Detener la muestra") { Preview.stop(); Say.say("Muestra detenida") }
        Btn("Exportar", color = C_BLUE) {
            Preview.stop()
            val pr = readParams(st)
            exportEdit(t.item.name, "_" + def.id, "Renderizando efecto", { Ops.effect(t.v, def.id, pr, it) })
        }
    }
}

@Composable
fun SimpleOpScreen(title: String, jobTitle: String, suffix: String, t: ToolCtx, op: (Pcm, Prog) -> Pcm) {
    ScreenFrame(title, t.close) {
        Btn("Exportar", color = C_BLUE) { exportEdit(t.item.name, suffix, jobTitle, { op(t.v, it) }) }
    }
}

@Composable
fun TracksScreen(mix: Boolean, onClose: () -> Unit) {
    val tracks = remember { mutableStateListOf<TrackItem>() }
    ScreenFrame(if (mix) "Mezclar audios" else "Fusionar audios", onClose) {
        TrackList(Kind.AUDIO, "audio", "Audio", C_ORANGE, mix, mix, tracks)
        Btn("Exportar", color = C_BLUE) {
            val n = tracks.size
            if (!mix && n < 1) { Say.say("Agrega al menos un audio"); return@Btn }
            if (mix && n < 2) { Say.say("Agrega al menos dos audios"); return@Btn }
            val uris = tracks.map { it.item.uri }
            val vols = tracks.map { it.vol.value }
            val dels = tracks.map { it.delay.value }
            Dlg.format(baseOf(tracks[0].item.name)) { ext, name ->
                if (mix) Jobs.run("Exportando mezcla de audio", bg = Ops.MSG_AUDIO, block = { Ops.mix(uris, vols, dels, ext, name, it) }, onOk = { Dlg.done(it) })
                else Jobs.run("Exportando audio fusionado", bg = Ops.MSG_AUDIO, block = { Ops.merge(uris, ext, name, it) }, onOk = { Dlg.done(it) })
            }
        }
    }
}

@Composable
fun DuckScreen(video: Boolean, onClose: () -> Unit) {
    var voice by remember { mutableStateOf<Item?>(null) }
    var music by remember { mutableStateOf<Item?>(null) }
    var loop by remember { mutableStateOf(true) }
    val pct = remember { mutableIntStateOf(0) }
    val msShare = remember { mutableIntStateOf(0) }
    val vVol = remember { mutableStateOf(100.0) }
    val mVol = remember { mutableStateOf(70.0) }
    val duck = remember { mutableStateOf(25.0) }
    val thr = remember { mutableStateOf(-40.0) }
    val atk = remember { mutableStateOf(20.0) }
    val hold = remember { mutableStateOf(200.0) }
    val rel = remember { mutableStateOf(400.0) }
    val delay = remember { mutableStateOf(0.0) }
    val start = remember { mutableStateOf(0.0) }
    val ms4 = listOf(5.0 to "5 milisegundos", 10.0 to "10 milisegundos", 50.0 to "50 milisegundos", 100.0 to "100 milisegundos")
    fun opts(preview: Boolean, ext: String = "m4a", name: String = "", startMs: Long = 0, lenMs: Long = 0, mOff: Long = 0, delayMs: Long = (delay.value * 1000).toLong()) =
        DuckOpts(video, voice!!.uri, music!!.uri, vVol.value, mVol.value, duck.value, thr.value, atk.value, hold.value, rel.value,
            delayMs, loop, ext, name, preview, startMs, lenMs, mOff)
    ScreenFrame(if (video) "Ducking en un video" else "Ducking con audio", onClose) {
        FileSlot(if (video) Kind.VIDEO else Kind.AUDIO, if (video) "video" else "audio con la voz", if (video) "Video" else "Audio con la voz", "ninguno", true, C_TEAL, voice) { voice = it }
        FileSlot(Kind.AUDIO, "música", "Música", "ninguna", true, C_TEAL, music) { music = it }
        CardBox(C_TEAL) {
            Stepper(if (video) "Volumen del audio original del video" else "Volumen de la voz", vVol, { 0.0 }, { 300.0 }, PCT_STEPS, pct, ::pctFmt)
            Stepper("Volumen normal de la música", mVol, { 0.0 }, { 300.0 }, PCT_STEPS, pct, ::pctFmt)
            Stepper("Música mientras habla la voz, en porcentaje de su volumen normal", duck, { 0.0 }, { 100.0 }, PCT_STEPS, pct, ::pctFmt)
        }
        CardBox(C_PURPLE) { Stepper("Sensibilidad para detectar la voz", thr, { -60.0 }, { -15.0 }, listOf(1.0 to "1 decibelio", 5.0 to "5 decibelios"), fmtv = ::dbFmt) }
        CardBox(C_ORANGE) {
            Stepper("Rapidez al bajar la música", atk, { 5.0 }, { 500.0 }, ms4, msShare, ::msFmt)
            Stepper("Espera antes de subir la música cuando la voz calla", hold, { 0.0 }, { 2000.0 }, ms4, msShare, ::msFmt)
            Stepper("Rapidez al subir la música", rel, { 20.0 }, { 3000.0 }, ms4, msShare, ::msFmt)
        }
        CardBox(C_TEAL) { Stepper("Retardo de entrada de la música", delay, { 0.0 }, { 3600.0 }, SEC_STEPS, fmtv = ::secFmt) }
        Btn("Repetir la música: ${if (loop) "sí" else "no"}. Toca para cambiar") { loop = !loop; Say.say(if (loop) "Repetir activado" else "Repetir desactivado") }
        CardBox(C_BLUE) {
            Stepper("Inicio de la muestra", start, { 0.0 }, { 36000.0 },
                listOf(1.0 to "1 segundo", 5.0 to "5 segundos", 10.0 to "10 segundos", 30.0 to "30 segundos", 60.0 to "1 minuto", 600.0 to "10 minutos"), fmtv = ::secFmt)
            Btn("Escuchar una muestra", color = C_BLUE) {
                if (voice == null || music == null) { Say.say(if (video) "Elige el video y la música primero" else "Elige el audio con la voz y la música primero"); return@Btn }
                Preview.stop()
                val sMs = (start.value * 1000).toLong(); val dMs = (delay.value * 1000).toLong()
                val pvDelay = maxOf(0L, dMs - sMs)
                if (pvDelay >= 10000) { Say.say("La música entra después de esa muestra. Elige un inicio de muestra mayor o baja el retardo."); return@Btn }
                var mOff = maxOf(0L, sMs - dMs)
                val mDur = VideoOps.meta(music!!.uri).first
                if (loop && mDur > 0) mOff %= mDur
                val o = opts(true, startMs = sMs, lenMs = 10000, mOff = mOff, delayMs = pvDelay)
                Jobs.run("Preparando muestra", block = { Ops.duck(o, it) as java.io.File }, onOk = {
                    if (Preview.play(it)) Say.say("Reproduciendo la muestra de diez segundos") else Dlg.msg("Error", "No se pudo reproducir la muestra.")
                })
            }
            Btn("Detener la muestra") { Preview.stop(); Say.say("Muestra detenida") }
        }
        Btn("Exportar", color = C_GREEN) {
            if (voice == null || music == null) { Say.say("Elige primero los dos archivos"); return@Btn }
            Preview.stop()
            if (video) Dlg.text("Nombre del video", "Escribe el nombre del video con ducking", baseOf(voice!!.name) + "_ducking") { n ->
                val o = opts(false, name = n)
                Jobs.run("Exportando video con ducking", bg = Ops.MSG_VIDEO, block = { Ops.duck(o, it) as Published }, onOk = { Dlg.done(it) })
            } else Dlg.format(baseOf(voice!!.name) + "_ducking") { ext, n ->
                val o = opts(false, ext, n)
                Jobs.run("Exportando audio con ducking", bg = Ops.MSG_AUDIO, block = { Ops.duck(o, it) as Published }, onOk = { Dlg.done(it) })
            }
        }
    }
}
