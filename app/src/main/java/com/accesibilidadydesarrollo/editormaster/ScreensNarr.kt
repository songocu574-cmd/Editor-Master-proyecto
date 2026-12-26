package com.accesibilidadydesarrollo.editormaster

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay

val NARR = NarrSettings()

private val NARR_STEPS = listOf(
    1000.0 to "1 segundo", 5000.0 to "5 segundos", 15000.0 to "15 segundos", 30000.0 to "30 segundos",
    60000.0 to "1 minuto", 600000.0 to "10 minutos", 1800000.0 to "30 minutos", 3600000.0 to "60 minutos",
    1.0 to "1 milisegundo", 10.0 to "10 milisegundos", 50.0 to "50 milisegundos", 100.0 to "100 milisegundos", 500.0 to "500 milisegundos")

private fun modeName(m: String) = if (m == "insert") "Modo fusionar: se inserta y el audio continúa después" else "Modo sin fusionar: suena encima del audio"
private fun duckFmt(v: Double) = if (v >= 100) "100 por ciento, desactivado" else pctFmt(v)

private fun dropClips(it: NarrItem) {
    try { it.clip.file.delete() } catch (e: Exception) { }
    try { it.base?.file?.delete() } catch (e: Exception) { }
    try { it.wav?.delete() } catch (e: Exception) { }
}

@Composable
private fun NarratorDialog(onClose: () -> Unit, onDone: () -> Unit) {
    var engines by remember { mutableStateOf<List<EngineInfo>?>(null) }
    var voices by remember { mutableStateOf<List<VoiceInfo>?>(null) }
    var engIdx by remember { mutableIntStateOf(0) }
    var voiceIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { Tts.engines { l -> engines = l; engIdx = maxOf(0, l.indexOfFirst { it.pkg == NARR.engine }) } }
    LaunchedEffect(engines, engIdx) {
        val e = engines ?: return@LaunchedEffect
        voices = null
        Tts.voices(e[engIdx].pkg) { l -> voices = l; voiceIdx = (l.indexOfFirst { it.name == NARR.voice && e[engIdx].pkg == NARR.engine } + 1).coerceAtLeast(0) }
    }
    DisposableEffect(Unit) { onDispose { Preview.stop() } }
    FullDialog("Seleccionar narrador", onClose) {
        val e = engines
        if (e == null) Lbl("Buscando motores de voz instalados...", 14)
        else Spinner("Motor de voz", e.map { it.label }, engIdx) { engIdx = it }
        val v = voices
        if (e != null) {
            if (v == null) Lbl("Buscando las voces de este motor...", 14)
            else if (v.isEmpty()) Lbl("Este motor no informa sus voces. Se usará su voz predeterminada.", 14)
            else {
                Lbl("${v.size} voces instaladas", 14)
                Spinner("Voz del motor", listOf("Voz predeterminada del motor") + v.map { it.loc + ", " + it.name + if (it.net) " (necesita internet)" else "" }, voiceIdx) { voiceIdx = it }
            }
        }
        fun cur(): Pair<String?, String?> = (e?.get(engIdx)?.pkg) to (if (voiceIdx > 0) v?.getOrNull(voiceIdx - 1)?.name else null)
        Btn("Escuchar esta voz") {
            if (e == null) { Say.say("Espera a que termine la búsqueda de motores"); return@Btn }
            val s = NarrSettings().also { it.rate = NARR.rate; it.engine = cur().first; it.voice = cur().second }
            Jobs.run("Probando la voz", true, block = { Narr.previewVoice("Hola, esta es una prueba de la voz del narrador.", s, it) }, onOk = { f -> Preview.play(f) })
        }
        Btn("Cancelar") { Preview.stop(); onClose() }
        Btn("Aceptar", color = C_BLUE) {
            if (e == null) { Say.say("Espera a que termine la búsqueda de motores"); return@Btn }
            Preview.stop()
            NARR.engine = cur().first; NARR.voice = cur().second
            var lab = e[engIdx].label
            if (NARR.voice != null) lab += ", " + v!![voiceIdx - 1].loc + ", " + NARR.voice
            NARR.label = lab
            onClose(); Say.say("Narrador seleccionado: $lab"); onDone()
        }
    }
}

@Composable
private fun SettingsDialog(onClose: () -> Unit, onDone: () -> Unit) {
    val rate = remember { mutableStateOf(NARR.rate) }
    val vol = remember { mutableStateOf(NARR.vol) }
    val duck = remember { mutableStateOf(NARR.duck) }
    FullDialog("Ajustes de la voz", onClose) {
        CardBox(C_PURPLE) { Stepper("Velocidad de la voz", rate, { 0.5 }, { 2.0 }, listOf(0.05 to "0.05", 0.1 to "0.1", 0.25 to "0.25")) }
        CardBox(C_PURPLE) { Stepper("Volumen de la narración", vol, { 10.0 }, { 300.0 }, PCT_STEPS, fmtv = ::pctFmt) }
        CardBox(C_PURPLE) { Stepper("Volumen del audio mientras habla la voz", duck, { 0.0 }, { 100.0 }, PCT_STEPS, fmtv = ::duckFmt) }
        Btn("Cancelar") { onClose() }
        Btn("Aceptar", color = C_BLUE) {
            NARR.rate = rate.value; NARR.vol = vol.value; NARR.duck = duck.value
            onClose(); Say.say("Ajustes guardados. " + NARR.text()); onDone()
        }
    }
}

@Composable
private fun FxEffectDialog(it0: NarrItem, def: EffectDef, onClose: () -> Unit, onApply: (List<FxSpec>) -> Unit) {
    val st = rememberParamStates(def)
    val presets = FX_PRESETS[def.id] ?: emptyList()
    var sel by remember { mutableIntStateOf(0) }
    fun current(): List<FxSpec> {
        val kept = it0.fx.filter { x -> !(def.id == "tono" && x.id == "tono") && x.id != def.id }
        return kept + FxSpec(def.id, readParams(st))
    }
    DisposableEffect(Unit) { onDispose { Preview.stop() } }
    FullDialog(def.name, onClose) {
        if (presets.isNotEmpty()) Spinner("Presets de ${def.name}", listOf("Valores por defecto") + presets.map { it.first }, sel) {
            sel = it
            if (it == 0) setParams(st, def, null) else { setParams(st, def, presets[it - 1].second); Say.say(presets[it - 1].first) }
        }
        ParamSteppers(def, st)
        Btn("Escuchar la narración con este efecto", color = C_BLUE) {
            val base = it0.base ?: it0.clip; val l = current()
            Jobs.run("Preparando la muestra", true, block = { Narr.fxPreview(base, l, it) }, onOk = { f -> Preview.play(f) })
        }
        Btn("Aplicar este efecto a la narración", color = C_GREEN) { Preview.stop(); val l = current(); onClose(); onApply(l) }
        Btn("Cerrar sin aplicar") { Preview.stop(); onClose() }
    }
}

@Composable
private fun FxMenuDialog(it0: NarrItem, idx: Int, onClose: () -> Unit, refresh: () -> Unit) {
    var def by remember { mutableStateOf<EffectDef?>(null) }
    var combos by remember { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { Preview.stop() } }
    fun apply(list: List<FxSpec>) {
        val base = it0.base ?: it0.clip
        Jobs.run("Renderizando efectos de la narración", true, block = { Narr.fxApply(base, list, it) }, onOk = { clip ->
            if (it0.base == null) it0.base = it0.clip else try { it0.clip.file.delete() } catch (e: Exception) { }
            it0.wav?.delete()
            it0.setClip(clip); it0.fx = list
            rev++; refresh()
            Say.say("Efectos aplicados: ${it0.fxText()}. La narración dura ${spoken(it0.durMs)}")
        })
    }
    FullDialog("Efectos de audio de la narración $idx", onClose) {
        @Suppress("UNUSED_VARIABLE") val r = rev
        Lbl("Efectos de audio actuales: ${it0.fxText()}.\nDuración de la voz: ${spoken(it0.durMs)}", 15)
        Btn("Combinaciones de voces especiales", color = C_PURPLE) { combos = true }
        for (d in EFFECTS + TONO_DEF) Btn(d.name, color = C_ORANGE, desc = "Efecto ${d.name} con presets") { def = d }
        Btn("Escuchar la narración con los efectos actuales", color = C_BLUE) {
            Jobs.run("Preparando la narración", true, block = { Narr.clipToWav(it0.clip, it) }, onOk = { f -> Preview.play(f) })
        }
        Btn("Quitar todos los efectos", color = C_RED) {
            val b = it0.base
            if (b == null) { Say.say("Esta narración no tiene efectos"); return@Btn }
            try { it0.clip.file.delete() } catch (e: Exception) { }
            it0.setClip(b); it0.base = null; it0.fx = emptyList(); rev++; refresh()
            Say.say("Efectos quitados. Vuelve la voz original")
        }
        Btn("Cerrar") { Preview.stop(); onClose() }
    }
    def?.let { d -> FxEffectDialog(it0, d, { def = null }) { l -> apply(l) } }
    if (combos) {
        var sel by remember { mutableIntStateOf(0) }
        FullDialog("Combinaciones de efectos", { combos = false }) {
            Spinner("Combinación", FX_COMBOS.map { it.first }, sel) { sel = it; Say.say(FX_COMBOS[it].first) }
            Lbl("Incluye: " + FX_COMBOS[sel].second.joinToString(", ") { fxName(it) }, 14)
            Btn("Escuchar la narración con esta combinación", color = C_BLUE) {
                val base = it0.base ?: it0.clip; val l = FX_COMBOS[sel].second
                Jobs.run("Preparando la muestra", true, block = { Narr.fxPreview(base, l, it) }, onOk = { f -> Preview.play(f) })
            }
            Btn("Aplicar esta combinación a la narración $idx", color = C_GREEN) { Preview.stop(); val l = FX_COMBOS[sel].second; combos = false; apply(l) }
            Btn("Cerrar sin aplicar") { Preview.stop(); combos = false }
        }
    }
}

@Composable
private fun TimingDialog(it0: NarrItem, src: Uri, dur: Int, onClose: () -> Unit, onSave: () -> Unit) {
    val start = remember { mutableStateOf(it0.pos.toDouble()) }
    val end = remember { mutableStateOf((it0.pos + it0.durMs).toDouble()) }
    val share = remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { Preview.stop() } }
    FullDialog("Ajustar el tiempo de la narración", onClose) {
        Lbl("Empieza en ${fmtP(start.value.toLong())} y termina en ${fmtP(start.value.toLong() + it0.durMs)}", 16)
        CardBox(C_PURPLE) {
            Stepper("Inicio de la narración", start, { 0.0 }, { dur.toDouble() }, NARR_STEPS, share, { fmtP(it.toLong()) }) { end.value = it + it0.durMs }
        }
        CardBox(C_PURPLE) {
            Stepper("Final de la narración", end, { it0.durMs.toDouble() }, { dur + it0.durMs.toDouble() }, NARR_STEPS, share, { fmtP(it.toLong()) }) { start.value = it - it0.durMs }
        }
        Btn("Escuchar cómo queda") {
            val p = start.value.toLong()
            Jobs.run("Preparando la vista previa", true, block = { Ops.previewApplied(src, it0, p, it) }, onOk = { f -> Preview.play(f) })
        }
        Btn("Cancelar") { Preview.stop(); onClose() }
        Btn("Aceptar", color = C_BLUE) {
            Preview.stop(); it0.pos = start.value.toLong(); onClose(); onSave()
            Say.say("Tiempo guardado. Empieza en ${fmtP(it0.pos)}")
        }
    }
}

@Composable
private fun VolumeDialog(it0: NarrItem, onClose: () -> Unit, onSave: () -> Unit) {
    val vol = remember { mutableStateOf(it0.vol) }
    val duck = remember { mutableStateOf(it0.duck) }
    FullDialog("Volumen y ducking", onClose) {
        CardBox(C_PURPLE) { Stepper("Volumen de la narración", vol, { 10.0 }, { 300.0 }, PCT_STEPS, fmtv = ::pctFmt) }
        CardBox(C_PURPLE) { Stepper("Volumen del audio mientras habla la voz", duck, { 0.0 }, { 100.0 }, PCT_STEPS, fmtv = ::duckFmt) }
        Btn("Cancelar") { onClose() }
        Btn("Aceptar", color = C_BLUE) { it0.vol = vol.value; it0.duck = duck.value; onClose(); onSave(); Say.say("Guardado") }
    }
}

/** Estudio de narración compartido por "Narración" (audio) y "Narrar un video". */
@Composable
fun NarrationStudio(title: String, noun: String, srcUri: Uri, srcName: String, both: Boolean, loseOnClose: Boolean,
                    items: SnapshotStateList<NarrItem>, finishText: String, onFinish: () -> Unit, onClose: () -> Unit) {
    val pl = rememberPlayer(srcUri, srcName)
    var rev by remember { mutableIntStateOf(0) }
    var dlgNarrator by remember { mutableStateOf(false) }
    var dlgSettings by remember { mutableStateOf(false) }
    var settingsRev by remember { mutableIntStateOf(0) }
    var askFor by remember { mutableStateOf<NarrItem?>(null) }
    var askNew by remember { mutableStateOf(false) }
    var askPos by remember { mutableLongStateOf(0L) }
    var timingFor by remember { mutableStateOf<NarrItem?>(null) }
    var volFor by remember { mutableStateOf<NarrItem?>(null) }
    var fxFor by remember { mutableStateOf<NarrItem?>(null) }
    var pvOn by remember { mutableStateOf(false) }
    var nid by remember { mutableIntStateOf(items.maxOfOrNull { it.id } ?: 0) }
    var lastPrev by remember { mutableStateOf<Pair<String, java.io.File>?>(null) }

    fun refresh() { items.sortBy { it.pos }; rev++ }
    DisposableEffect(Unit) { onDispose { Preview.stop(); if (loseOnClose) items.forEach { dropClips(it) } } }

    // Vista previa en vivo: el audio suena y cada narración entra en su momento exacto.
    LaunchedEffect(pvOn) {
        if (!pvOn) return@LaunchedEffect
        val fired = HashSet<NarrItem>()
        var last = pl.position()
        for (i in items) if (i.pos < last) fired.add(i)
        var np: MediaPlayer? = null
        var narrDone = false
        var waiting = false
        val main = pl.player
        try {
            main.setVolume(1f, 1f); main.start(); pl.playing = true
            while (pvOn) {
                delay(40)
                if (narrDone) {
                    narrDone = false
                    try { np?.release() } catch (e: Exception) { }
                    np = null; main.setVolume(1f, 1f)
                    if (waiting) { waiting = false; main.start() }
                }
                if (!waiting) {
                    val pos = pl.position()
                    if (!main.isPlaying) { Say.say("Fin de la vista previa"); pvOn = false; break }
                    if (pos < last - 300) {
                        try { np?.release() } catch (e: Exception) { }; np = null; main.setVolume(1f, 1f)
                        fired.clear(); for (i in items) if (i.pos < pos) fired.add(i)
                    }
                    for (i in items.toList()) {
                        if (i in fired || i.pos > pos) continue
                        fired.add(i)
                        val off = (pos - i.pos).toInt()
                        val w = i.wav
                        if (off < i.durMs && w != null && w.exists()) {
                            try { np?.release() } catch (e: Exception) { }
                            val m = MediaPlayer()
                            try {
                                m.setDataSource(w.path); m.prepare()
                                val v = minOf(1f, (i.vol / 100).toFloat()); m.setVolume(v, v)
                                if (off > 0) m.seekTo(off)
                                m.setOnCompletionListener { narrDone = true }
                                m.start(); np = m
                                if (i.mode == "insert" && off == 0) { waiting = true; main.pause() }
                                else if (i.duck < 100) { val d = (i.duck / 100).toFloat(); main.setVolume(d, d) }
                            } catch (e: Exception) { try { m.release() } catch (x: Exception) { } }
                        }
                        if (waiting) break
                    }
                    last = pos
                }
            }
        } finally {
            try { np?.release() } catch (e: Exception) { }
            try { main.setVolume(1f, 1f); main.pause() } catch (e: Exception) { }
            pl.playing = false
            pvOn = false
        }
    }

    fun startPreview() {
        if (pvOn) { pvOn = false; Say.say("Vista previa en pausa en ${fmt(pl.position().toLong())}"); return }
        if (items.isEmpty()) { Say.say("Todavía no hay narraciones guardadas. Aplica una narración aquí y luego prueba la vista previa."); return }
        Preview.stop(); pl.pause()
        if (items.any { it.wav?.exists() != true }) {
            Jobs.run("Preparando la vista previa", true, block = { prog ->
                for (i in items.toList()) if (i.wav?.exists() != true) { val f = Work.keep("clip.wav"); Codec.wav(i.clip, f, prog, "Preparando la vista previa"); i.wav = f }
                true
            }, onOk = { pvOn = true; Say.say("Reproduciendo la vista previa") })
        } else { pvOn = true; Say.say("Reproduciendo la vista previa") }
    }

    fun generate(text: String, mode: String, pos: Long, reuse: java.io.File?, existing: NarrItem?) {
        val s = NarrSettings().also { it.rate = NARR.rate; it.engine = NARR.engine; it.voice = NARR.voice }
        Jobs.run("Generando la narración", true, block = { Narr.make(text, s, reuse, it) }, onOk = { clip ->
            val it0 = existing ?: NarrItem(++nid).also { n -> n.pos = pos; items.add(n) }
            if (existing != null) { dropClips(it0); it0.fx = emptyList(); it0.base = null }
            it0.text = text; it0.mode = mode; it0.setClip(clip)
            it0.vol = NARR.vol; it0.duck = NARR.duck
            refresh()
            Say.say("Narración guardada. Dura ${spoken(it0.durMs)}")
        })
    }

    ScreenFrame(title, { if (loseOnClose && items.isNotEmpty()) Dlg.confirm("Tienes ${items.size} narraciones guardadas que aún no se aplicaron al $noun. Si cierras, se perderán.", onClose) else onClose() }) {
        @Suppress("UNUSED_VARIABLE") val r = rev
        @Suppress("UNUSED_VARIABLE") val r2 = settingsRev
        CardBox(C_BLUE) {
            SideEffect { pl.extra = { "\nNarraciones guardadas: ${items.size}" } }
            PlayerPanel(pl, seekButtons = false)
            Row(Modifier.fillMaxWidth()) {
                Btn("Atrasar 1 s", Modifier.weight(1f)) { pl.seekBy(-1000) }
                Btn("Adelantar 1 s", Modifier.weight(1f)) { pl.seekBy(1000) }
            }
            Btn(if (pvOn) "Pausar vista previa" else "Reproducir vista previa", color = C_GREEN) { startPreview() }
        }
        CardBox(C_PURPLE) {
            Lbl("Narrador: ${NARR.label}", 15)
            Btn("Seleccionar narrador", color = C_PURPLE, desc = "Seleccionar narrador: motor de voz y voz") { pl.pause(); pvOn = false; dlgNarrator = true }
            Btn("Ajustes de la voz", color = C_PURPLE, desc = "Ajustes de la voz: velocidad, volumen y ducking") { pl.pause(); pvOn = false; dlgSettings = true }
            Lbl(NARR.text(), 14)
        }
        CardBox(C_BLUE) {
            Btn("Aplicar narración aquí", color = C_BLUE, desc = "Aplicar narración aquí, en la posición actual del reproductor") {
                pvOn = false; pl.pause(); askPos = pl.position().toLong(); askNew = true
            }
        }
        CardBox(C_PURPLE) {
            if (items.isEmpty()) Lbl("Sin narraciones guardadas", 14)
            items.forEachIndexed { i, it0 ->
                CardBox(C_PURPLE) {
                    val short = if (it0.text.length > 80) it0.text.take(80) + "..." else it0.text
                    Lbl("Narración ${i + 1} de ${items.size}: empieza en ${fmtP(it0.pos)}, termina en ${fmtP(it0.pos + it0.durMs)}, dura ${spoken(it0.durMs)}. ${modeName(it0.mode)}", 15)
                    Lbl("Texto: $short", 14)
                    Lbl("Efectos de audio: ${it0.fxText()}\nVolumen ${num(it0.vol)} por ciento. Ducking ${num(it0.duck)} por ciento.", 14)
                    val who = "narración ${i + 1}"
                    Row(Modifier.fillMaxWidth()) {
                        Btn("Escuchar la voz", Modifier.weight(1f), desc = "Escuchar la voz de la $who") {
                            pl.pause(); pvOn = false
                            Jobs.run("Preparando la narración", true, block = { Narr.clipToWav(it0.clip, it) }, onOk = { f -> Preview.play(f) })
                        }
                        Btn("Ajustar el tiempo", Modifier.weight(1f), desc = "Ajustar el tiempo de la $who") { pl.pause(); pvOn = false; timingFor = it0 }
                    }
                    Btn("Cambiar el texto", desc = "Cambiar el texto de la $who. Se vuelve a generar con el narrador seleccionado") {
                        pl.pause(); pvOn = false; askFor = it0
                    }
                    Btn("Añadir efecto de audio", color = C_ORANGE, desc = "Añadir o cambiar efectos de audio de la $who: radio antigua, teléfono, eco, reverberación, robot y tono") { pl.pause(); pvOn = false; fxFor = it0 }
                    Btn("Volumen y ducking", color = C_PURPLE, desc = "Volumen y ducking de la $who") { volFor = it0 }
                    Btn("Quitar la narración", color = C_RED, desc = "Quitar la $who") {
                        pvOn = false; dropClips(it0); items.remove(it0); refresh(); Say.say("Narración ${i + 1} quitada. Quedan ${items.size}")
                    }
                }
            }
        }
        Btn(finishText, color = C_GREEN) {
            pl.pause(); pvOn = false; Preview.stop()
            if (items.isEmpty()) Say.say("Todavía no hay narraciones guardadas") else onFinish()
        }
    }

    if (dlgNarrator) NarratorDialog({ dlgNarrator = false }) { settingsRev++ }
    if (dlgSettings) SettingsDialog({ dlgSettings = false }) { settingsRev++ }
    if (askNew || askFor != null) {
        val ex = askFor
        var text by remember(ex, askNew) { mutableStateOf(ex?.text ?: "") }
        var mode by remember(ex, askNew) { mutableStateOf(ex?.mode ?: "overlay") }
        val close = { askNew = false; askFor = null; Preview.stop() }
        FullDialog(if (ex != null) "Cambiar el texto de la narración" else "Aplicar narración en ${fmtP(askPos)}", close) {
            Field("Texto de la narración", text, { text = it }, singleLine = false)
            if (both) Btn("${modeName(mode)}. Toca para cambiar") { mode = if (mode == "insert") "overlay" else "insert"; Say.say(modeName(mode)) }
            Btn("Reproducir vista previa de narración") {
                val t = text.trim()
                if (t.isEmpty()) { Say.say("Escribe primero el texto de la narración"); return@Btn }
                val s = NarrSettings().also { it.rate = NARR.rate; it.engine = NARR.engine; it.voice = NARR.voice }
                val key = "${NARR.engine}|${NARR.voice}|${NARR.rate}|$t"
                Jobs.run("Generando la vista previa de la narración", true, block = { Narr.previewVoice(t, s, it) }, onOk = { f -> lastPrev = key to f; Preview.play(f) })
            }
            Btn("Cancelar") { close() }
            Btn("Aceptar y continuar", color = C_BLUE) {
                val t = text.trim()
                if (t.isEmpty()) { Say.say("Escribe el texto de la narración"); return@Btn }
                val key = "${NARR.engine}|${NARR.voice}|${NARR.rate}|$t"
                val reuse = lastPrev?.takeIf { it.first == key && it.second.exists() }?.second
                val pos = ex?.pos ?: askPos
                close()
                generate(t, mode, pos, reuse, ex)
            }
        }
    }
    timingFor?.let { TimingDialog(it, srcUri, pl.dur, { timingFor = null }) { refresh() } }
    volFor?.let { VolumeDialog(it, { volFor = null }) { refresh() } }
    fxFor?.let { FxMenuDialog(it, items.indexOf(it) + 1, { fxFor = null }) { refresh() } }
}

@Composable
fun NarrationScreen(t: ToolCtx) {
    val items = remember { mutableStateListOf<NarrItem>() }
    NarrationStudio("Narración", "audio", t.item.uri, t.item.name, true, false, items, "Exportar", {
        exportEdit(t.item.name, "_narrado", "Renderizando audio", { Narr.applyAll(t.v, items.toList(), it) })
    }, t.close)
}

@Composable
fun VideoNarrationScreen(video: Item, onClose: () -> Unit) {
    val items = remember { mutableStateListOf<NarrItem>() }
    DisposableEffect(Unit) { onDispose { Work.finishWork() } }
    NarrationStudio("Narrar un video", "video", video.uri, video.name, false, true, items, "Exportar", {
        Dlg.text("Nombre del video", "Nombre del video narrado", baseOf(video.name) + "_narrado") { name ->
            val list = items.toList()
            Jobs.run("Renderizando video", bg = Ops.MSG_VIDEO, block = { Ops.videoNarrations(video.uri, list, name, it) }, onOk = { Dlg.done(it) })
        }
    }, onClose)
}
