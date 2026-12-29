package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.Slider
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
fun VideoSplitScreen(first: Item, onClose: () -> Unit) {
    var video by remember { mutableStateOf(first) }
    val partCountState = remember(video.uri) { mutableStateOf(2.0) }
    val parts = partCountState.value.toInt()
    var duration by remember(video.uri) { mutableLongStateOf(video.dur.takeIf { it > 0 } ?: 0L) }
    var choosingVideo by remember { mutableStateOf(false) }
    val videoPlayer = rememberPlayer(video.uri, video.name)
    LaunchedEffect(video.uri) {
        duration = if (video.dur > 0L) video.dur
        else withContext(Dispatchers.IO) { VideoOps.meta(video.uri).first }
    }
    LaunchedEffect(videoPlayer.dur) { if (videoPlayer.dur > 0) duration = videoPlayer.dur.toLong() }
    ScreenFrame("Dividir video", onClose) {
        Lbl("Video: ${video.name}\nDuración: ${fmtP(duration)}", 15)
        PlayerPanel(videoPlayer, seekButtons = false)
        Lbl("Vista previa y posición para dividir", 14)
        Slider(value = videoPlayer.position().toFloat().coerceIn(0f, maxOf(1, videoPlayer.dur).toFloat()),
            onValueChange = { videoPlayer.pause(); videoPlayer.seek((it / 100f).roundToInt() * 100) },
            valueRange = 0f..maxOf(1, videoPlayer.dur).toFloat(),
            modifier = Modifier.semantics { contentDescription = "Barra de tiempo del video para dividir"; stateDescription = "${fmtP(videoPlayer.position().toLong())} de ${fmtP(duration)}" })
        val maximum = minOf(100L, duration / 100L).toInt().coerceAtLeast(2)
        CardBox(C_PURPLE) {
            Stepper("Cantidad de fragmentos iguales", partCountState, { 2.0 }, { maximum.toDouble() },
                listOf(1.0 to "1 fragmento"), fmtv = { it.toInt().toString() + if (it.toInt() == 1) " fragmento" else " fragmentos" })
            Lbl("Se crearán $parts archivos de aproximadamente ${fmtP(duration / parts)} cada uno. El original se conserva.", 14)
        }
        Btn("Dividir y exportar", color = C_BLUE) {
            if (duration <= 0) { Say.say("No se pudo leer la duración del video"); return@Btn }
            if (parts !in 2..maximum) { Say.say("Elige entre 2 y $maximum fragmentos"); return@Btn }
            Dlg.text("Nombre de los fragmentos", "Nombre base para los archivos", baseOf(video.name)) { name ->
                videoPlayer.pause()
                Jobs.run("Dividiendo video en $parts fragmentos", bg = Ops.MSG_VIDEO,
                    block = { Ops.splitVideo(video.uri, parts, name, it) },
                    onOk = { outputs -> Dlg.msg("División terminada", outputs.joinToString("\n") { it.name }) })
            }
        }
        Btn("Elegir otro video") { choosingVideo = true }
    }
    if (choosingVideo) FilePicker(Kind.VIDEO, "Elegir video para dividir", { video = it; choosingVideo = false }, { choosingVideo = false })
}

@Composable
fun VideoMergeScreen(onClose: () -> Unit) {
    val vids = remember { mutableStateListOf<TrackItem>() }
    ScreenFrame("Fusionar videos", onClose) {
        Lbl("Agrega y ordena los videos como en Fusionar audios. Puedes escuchar, sustituir, quitar y cambiar el orden antes de exportar.", 14)
        TrackList(Kind.VIDEO, "video", "Video", C_TEAL, false, false, vids)
        Btn("Exportar", color = C_BLUE) {
            if (vids.isEmpty()) { Say.say("Agrega al menos un video"); return@Btn }
            if (vids.size == 1) { Say.say("Agrega otro video para fusionar"); return@Btn }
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
