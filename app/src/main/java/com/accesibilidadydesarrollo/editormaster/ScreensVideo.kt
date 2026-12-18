package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

@Composable
fun VideoCutScreen(first: Item, onClose: () -> Unit) {
    var video by remember { mutableStateOf(first) }
    var picking by remember { mutableStateOf(false) }
    key(video.uri) {
        val pl = rememberPlayer(video.uri, video.name)
        val st = remember { CutState(maxOf(1, pl.dur).toLong()) }
        ScreenFrame("Cortar video", onClose) {
            Lbl("Video: ${video.name}\n${infoLine(video)}", 15)
            PlayerPanel(pl)
            CutSliders(pl, st, "video")
            Btn("Exportar", color = C_BLUE) {
                val cuts = st.cuts()
                if (cuts.isEmpty()) { Say.say("Primero cambia el inicio o el final para recortar algo"); return@Btn }
                pl.pause()
                val v = video
                Dlg.text("Nombre del video", "Escribe el nombre del video cortado", baseOf(v.name) + "_cortado") { name ->
                    Jobs.run("Exportando video cortado", bg = Ops.MSG_VIDEO, block = { Ops.cutVideo(v.uri, cuts, name, it) },
                        onOk = { r -> Dlg.done(r.first, r.second) })
                }
            }
            Btn("Información del video") { Dlg.msg("Información del video", infoText(video)) }
            Btn("Elegir otro video") { pl.pause(); picking = true }
        }
    }
    if (picking) FilePicker(Kind.VIDEO, "Elegir otro video para cortar", { picking = false; video = it }, { picking = false })
}

@Composable
fun VideoMusicScreen(onClose: () -> Unit) {
    var video by remember { mutableStateOf<Item?>(null) }
    var music by remember { mutableStateOf<Item?>(null) }
    var loop by remember { mutableStateOf(true) }
    val share = remember { mutableIntStateOf(0) }
    val vo = remember { mutableStateOf(100.0) }
    val vm = remember { mutableStateOf(40.0) }
    val dl = remember { mutableStateOf(0.0) }
    ScreenFrame("Música a un video", onClose) {
        FileSlot(Kind.VIDEO, "video", "Video", "ninguno", true, C_TEAL, video) { video = it }
        FileSlot(Kind.AUDIO, "música", "Música", "ninguna", true, C_TEAL, music) { music = it }
        CardBox(C_TEAL) { Stepper("Volumen del audio original", vo, { 0.0 }, { 300.0 }, PCT_STEPS, share, ::pctFmt) }
        CardBox(C_TEAL) { Stepper("Volumen de la música", vm, { 0.0 }, { 300.0 }, PCT_STEPS, share, ::pctFmt) }
        CardBox(C_TEAL) { Stepper("Retardo de la música", dl, { 0.0 }, { 3600.0 }, SEC_STEPS, fmtv = ::secFmt) }
        Btn("Repetir la música: ${if (loop) "sí" else "no"}. Toca para cambiar") { loop = !loop; Say.say(if (loop) "Repetir activado" else "Repetir desactivado") }
        Btn("Exportar", color = C_BLUE) {
            val v = video; val m = music
            if (v == null) { Say.say("Elige un video primero"); return@Btn }
            if (m == null) { Say.say("Elige la música primero"); return@Btn }
            val a = vo.value; val b = vm.value; val d = dl.value; val lp = loop
            Dlg.text("Nombre del video", "Escribe el nombre del video", baseOf(v.name) + "_música") { name ->
                Jobs.run("Exportando video con música", bg = Ops.MSG_VIDEO, block = { Ops.videoMusic(v.uri, m.uri, a, b, d, lp, name, it) }, onOk = { Dlg.done(it) })
            }
        }
    }
}

@Composable
fun VideoMergeScreen(onClose: () -> Unit) {
    val vids = remember { mutableStateListOf<TrackItem>() }
    ScreenFrame("Fusionar videos", onClose) {
        TrackList(Kind.VIDEO, "video", "Video", C_TEAL, false, false, vids)
        Btn("Exportar", color = C_BLUE) {
            if (vids.size < 2) { Say.say("Agrega al menos dos videos"); return@Btn }
            val uris = vids.map { it.item.uri }
            Dlg.text("Nombre del video", "Escribe el nombre del video fusionado", baseOf(vids[0].item.name)) { name ->
                Jobs.run("Exportando video fusionado", bg = Ops.MSG_VIDEO, block = { Ops.mergeVideos(uris, name, it) }, onOk = { Dlg.done(it) })
            }
        }
    }
}

@Composable
fun ImageVideoScreen(onClose: () -> Unit) {
    var audio by remember { mutableStateOf<Item?>(null) }
    var image by remember { mutableStateOf<Item?>(null) }
    var fIdx by remember { mutableIntStateOf(0) }
    var qIdx by remember { mutableIntStateOf(1) }
    ScreenFrame("Imagen y audio a video", onClose) {
        FileSlot(Kind.AUDIO, "audio", "Audio", "ninguno", true, C_TEAL, audio) { audio = it }
        FileSlot(Kind.IMAGE, "imagen", "Imagen", "ninguna", false, C_TEAL, image) { image = it }
        Spinner("Formato del video", VideoOps.FORMATS.map { it.name }, fIdx) { fIdx = it }
        Spinner("Calidad de la imagen del video", VideoOps.QUALITIES.map { it.name }, qIdx) { qIdx = it }
        val f = VideoOps.FORMATS[fIdx]; val q = VideoOps.QUALITIES[qIdx]
        if (f.id == "auto") Lbl("Tamaño: horizontal o vertical según la imagen, con ${q.q} píxeles en el lado corto.", 14)
        else { val (w, h) = VideoOps.videoSize(f.id, q.q, null, null); Lbl("Tamaño del video: $w por $h píxeles.", 14) }
        Btn("Exportar", color = C_BLUE) {
            val a = audio; val im = image
            if (a == null) { Say.say("Elige un audio primero"); return@Btn }
            if (im == null) { Say.say("Elige una imagen primero"); return@Btn }
            Dlg.text("Nombre del video", "Escribe el nombre del video", baseOf(a.name)) { name ->
                Jobs.run("Exportando video", bg = Ops.MSG_VIDEO, block = { Ops.imageAudioVideo(a.uri, im.uri, f.id, q.q, name, it) }, onOk = { Dlg.done(it) })
            }
        }
    }
}
