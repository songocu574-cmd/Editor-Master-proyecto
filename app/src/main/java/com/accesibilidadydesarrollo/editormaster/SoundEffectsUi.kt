package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.VideoView
import kotlinx.coroutines.delay
import androidx.compose.material3.Slider
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import android.net.Uri
import android.media.AudioManager

// Serialize seeks: a late callback must never replace a newer requested position.
private class VideoSeekCoordinator {
    var media: android.media.MediaPlayer? = null
    var desired: Int? = null
    private var inFlight: Int? = null
    val pending: Boolean get() = inFlight != null || desired != null

    fun request(target: Int) {
        desired = target
        if (inFlight == null) startNext()
    }
    private fun startNext() {
        val mp = media ?: return
        val target = desired ?: return
        desired = null
        inFlight = target
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26)
                mp.seekTo(target.toLong(), android.media.MediaPlayer.SEEK_CLOSEST)
            else mp.seekTo(target)
        } catch (_: Exception) { inFlight = null; desired = null }
    }
    fun complete() {
        inFlight = null
        if (desired != null) startNext()
    }
    fun reset() { media = null; desired = null; inFlight = null }
}

private data class CueSnapshot(val key: String, val name: String, val category: String, val url: String, val positionMs: Long, val volume: Double)

private fun copyCue(c: SoundCue) = CueSnapshot(c.key, c.name, c.category, c.url, c.positionMs, c.volume)
private fun restoreCues(dst: MutableList<SoundCue>, src: List<CueSnapshot>) {
    dst.clear()
    src.forEach { dst.add(SoundCue(it.key, it.name, it.category, it.url, it.positionMs, it.volume)) }
}

@Composable
private fun VideoPreview(
    item: Item,
    player: PlayerState,
    cues: List<SoundCue>,
    cuesRevision: Int,
    sharedPosition: MutableIntState,
    sharedDuration: MutableIntState
) {
    var videoView by remember(item.uri) { mutableStateOf<VideoView?>(null) }
    var duration by remember(item.uri) { mutableIntStateOf(0) }
    var prepared by remember(item.uri) { mutableStateOf(false) }
    var playing by remember(item.uri) { mutableStateOf(false) }
    var dragging by remember(item.uri) { mutableStateOf(false) }
    val seekCoordinator = remember(item.uri) { VideoSeekCoordinator() }
    val cueSnapshot = remember(cuesRevision) { cues.map(::copyCue) }
    var effectPlayers by remember(item.uri) { mutableStateOf(emptyList<android.media.MediaPlayer>()) }
    var scheduled by remember(item.uri) { mutableStateOf(emptyList<Runnable>()) }
    fun stopEffects() {
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        scheduled.forEach { h.removeCallbacks(it) }
        scheduled = emptyList()
        effectPlayers.forEach { try { it.stop() } catch (_: Exception) { }; try { it.release() } catch (_: Exception) { } }
        effectPlayers = emptyList()
    }
    LaunchedEffect(videoView) {
        while (videoView != null) {
            val view = videoView
            try {
                if (!dragging && !seekCoordinator.pending && view?.isPlaying == true) {
                    sharedPosition.intValue = view.currentPosition.coerceIn(0, maxOf(0, duration))
                }
            } catch (_: Exception) { }
            delay(100)
        }
    }
    DisposableEffect(item.uri) {
        onDispose { stopEffects(); seekCoordinator.reset(); try { videoView?.stopPlayback() } catch (_: Exception) { } }
    }
    AndroidView(factory = { ctx ->
        VideoView(ctx).apply {
            setVideoURI(item.uri)
            setOnPreparedListener { mp ->
                duration = mp.duration.coerceAtLeast(0)
                sharedDuration.intValue = duration
                prepared = true
                mp.isLooping = false
                mp.setVolume(1f, 1f)
                seekCoordinator.media = mp
                mp.setOnSeekCompleteListener { seekCoordinator.complete() }
                seekCoordinator.request(sharedPosition.intValue.coerceIn(0, duration))
                if (playing) start()
            }
            setOnCompletionListener { sharedPosition.intValue = duration; playing = false; stopEffects() }
            setOnErrorListener { _, what, extra ->
                prepared = false; playing = false
                Say.say("No se pudo reproducir el video. Error $what, detalle $extra")
                stopEffects(); true
            }
            videoView = this
        }
    }, modifier = Modifier.fillMaxWidth().height(240.dp))
    fun playEffectsFrom(fromMs: Int) {
        stopEffects()
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val scheduledNow = ArrayList<Runnable>()
        val playersNow = ArrayList<android.media.MediaPlayer>()
        scheduled = scheduledNow
        effectPlayers = playersNow
        cueSnapshot.filter { it.positionMs < duration }.forEach { cue ->
            try {
                val file = SoundLibrary.getFileBlocking(SoundEntry(cue.name, cue.category, cue.url))
                val fx = android.media.MediaPlayer()
                playersNow.add(fx)
                fx.setOnErrorListener { mp, _, _ -> try { mp.release() } catch (_: Exception) { }; true }
                fx.setAudioStreamType(AudioManager.STREAM_MUSIC)
                fx.setDataSource(file.path)
                val vol = (cue.volume / 100.0).toFloat().coerceIn(0f, 1f)
                fx.setVolume(vol, vol)
                fx.setOnPreparedListener { media ->
                    val now = try { videoView?.currentPosition ?: fromMs } catch (_: Exception) { fromMs }
                    val delayMs = cue.positionMs - now
                    if (delayMs <= 0L) {
                        val seekMs = (-delayMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        try { if (seekMs > 0) media.seekTo(seekMs); media.start() } catch (_: Exception) { }
                    } else {
                        val run = Runnable {
                            try {
                                val current = videoView?.currentPosition ?: fromMs
                                val late = (current - cue.positionMs).coerceAtLeast(0)
                                if (current < duration && late < 60000) { if (late > 0) media.seekTo(late.toInt()); media.start() }
                            } catch (_: Exception) { }
                        }
                        scheduledNow.add(run); h.postDelayed(run, delayMs)
                    }
                }
                fx.prepareAsync()
            } catch (_: Exception) { }
        }
    }
    fun seekVideo(requestedMs: Int) {
        if (!prepared || videoView == null) { Say.say("Espera a que cargue el video"); return }
        val target = requestedMs.coerceIn(0, maxOf(0, duration))
        sharedPosition.intValue = target
        seekCoordinator.request(target)
    }
    fun adjustVideo(delta: Int) {
        if (!prepared) { Say.say("Espera a que cargue el video"); return }
        if (playing) { try { videoView?.pause() } catch (_: Exception) { }; playing = false; stopEffects() }
        seekVideo((sharedPosition.intValue.toLong() + delta).coerceIn(0L, duration.toLong()).toInt())
        Say.say(fmtP(sharedPosition.intValue.toLong()))
    }
    Lbl("Vista previa del video${if (!prepared) " · cargando…" else ""}: ${fmtP(sharedPosition.intValue.toLong())} de ${fmtP(duration.toLong())}", 14)
    Row(Modifier.fillMaxWidth()) {
        Btn(if (playing) "Pausar video" else "Reproducir video", Modifier.weight(1f), C_BLUE) {
            val view = videoView
            if (!prepared || view == null) Say.say("Espera a que cargue la vista previa del video")
            else if (playing) {
                try { view.pause() } catch (_: Exception) { }
                if (!seekCoordinator.pending) sharedPosition.intValue = try { view.currentPosition } catch (_: Exception) { sharedPosition.intValue }
                playing = false; stopEffects()
            } else {
                val at = sharedPosition.intValue.coerceIn(0, maxOf(0, duration))
                try {
                    seekVideo(at)
                    view.start(); playing = true; playEffectsFrom(at)
                } catch (_: Exception) { Say.say("No se pudo iniciar la vista previa") }
            }
        }
        Btn("Detener video", Modifier.weight(1f), C_PURPLE) {
            try { videoView?.pause() } catch (_: Exception) { }
            playing = false
            seekVideo(0)
            stopEffects()
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Btn("Atrasar 0.1 s", Modifier.weight(1f), C_PURPLE, "Atrasar el video 100 milisegundos") { adjustVideo(-100) }
        Btn("Adelantar 0.1 s", Modifier.weight(1f), C_PURPLE, "Adelantar el video 100 milisegundos") { adjustVideo(100) }
    }
    Slider(
        value = sharedPosition.intValue.toFloat().coerceIn(0f, maxOf(1, duration).toFloat()),
        onValueChange = { value ->
            dragging = true
            sharedPosition.intValue = ((value / 100f).roundToInt() * 100).coerceIn(0, maxOf(0, duration))
        },
        onValueChangeFinished = {
            val target = sharedPosition.intValue
            if (playing) { try { videoView?.pause() } catch (_: Exception) { }; playing = false; stopEffects() }
            seekVideo(target)
            dragging = false
        },
        valueRange = 0f..maxOf(1, duration).toFloat(),
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = "Barra de tiempo del video, ajustes de 100 milisegundos"
            stateDescription = "${fmtP(sharedPosition.intValue.toLong())} de ${fmtP(duration.toLong())}"
            progressBarRangeInfo = ProgressBarRangeInfo(sharedPosition.intValue.toFloat().coerceIn(0f, maxOf(1, duration).toFloat()), 0f..maxOf(1, duration).toFloat())
            setProgress { value ->
                val current = sharedPosition.intValue.toFloat()
                when { value > current -> adjustVideo(100); value < current -> adjustVideo(-100); else -> Unit }
                true
            }
        }
    )
}

@Composable
fun SoundEffectsScreen(isVideo: Boolean, onClose: () -> Unit) {
    var source by remember { mutableStateOf<Item?>(null) }
    var adding by remember { mutableStateOf(false) }
    if (source == null) {
        ScreenFrame(if (isVideo) "Efectos de sonido para video" else "Efectos de sonido para audio", onClose) {
            Lbl("Elige el archivo que vas a editar. Los efectos se colocan como pistas separadas; el original no se sobrescribe.", 15)
            Btn(if (isVideo) "Elegir video" else "Elegir audio", color = C_BLUE) { adding = true }
            if (adding) FilePicker(if (isVideo) Kind.VIDEO else Kind.AUDIO, if (isVideo) "Elegir video" else "Elegir audio", {
                source = it; adding = false
            }, { adding = false })
        }
    } else {
        SoundTimelineEditor(source!!, isVideo) { source = null }
    }
}

@Composable
private fun SoundTimelineEditor(source: Item, isVideo: Boolean, onBack: () -> Unit) {
    val categories = remember { SoundLibrary.categories() }
    var categoryIndex by remember { mutableIntStateOf(SoundLibrary.defaultCategoryIndex(categories)) }
    var showCategories by remember { mutableStateOf(false) }
    var showEffects by remember { mutableStateOf(false) }
    var previewRequest by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<SoundEntry?>(null) }
    var onlyFavorites by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val cues = remember(source.uri) { mutableStateListOf<SoundCue>() }
    val undoStack = remember(source.uri) { mutableStateListOf<List<CueSnapshot>>() }
    val redoStack = remember(source.uri) { mutableStateListOf<List<CueSnapshot>>() }
    var cuesRevision by remember { mutableIntStateOf(0) }
    fun saveUndo() { undoStack.add(cues.map(::copyCue)); if (undoStack.size > 100) undoStack.removeAt(0); redoStack.clear() }
    fun undo() { if (undoStack.isNotEmpty()) { redoStack.add(cues.map(::copyCue)); restoreCues(cues, undoStack.removeAt(undoStack.lastIndex)); cuesRevision++; Say.say("Último cambio deshecho") } else Say.say("No hay cambios para deshacer") }
    fun redo() { if (redoStack.isNotEmpty()) { undoStack.add(cues.map(::copyCue)); restoreCues(cues, redoStack.removeAt(redoStack.lastIndex)); cuesRevision++; Say.say("Cambio rehecho") } else Say.say("No hay cambios para rehacer") }
    var selectedCueIndex by remember { mutableIntStateOf(-1) }
    var favoritesRevision by remember { mutableIntStateOf(0) }
    var visibleLimit by remember(categoryIndex) { mutableIntStateOf(50) }
    @Suppress("UNUSED_VARIABLE") val favoriteListRevision = favoritesRevision
    val player = rememberPlayer(source.uri, source.name)
    val videoPosition = remember(source.uri) { mutableIntStateOf(0) }
    val videoDuration = remember(source.uri) { mutableIntStateOf(0) }
    val editPosition = if (isVideo) videoPosition.intValue else player.position()
    var exportBusy by remember { mutableStateOf(false) }
    var previewStart by remember { mutableLongStateOf(0L) }
    var cueVolume by remember { mutableStateOf(100.0) }
    val categoryEffects = categories.getOrNull(categoryIndex)?.effects.orEmpty()
    val shown = remember(categoryIndex, onlyFavorites, query, favoritesRevision) {
        categoryEffects.filter { entry ->
            (!onlyFavorites || SoundLibrary.isFavorite(entry.key)) && (query.isBlank() || norm(entry.name).contains(norm(query)))
        }
    }
    fun addSelectedCue(entry: SoundEntry? = selected) {
        val e = entry
        if (e == null) Say.say("Elige primero un efecto en la lista")
        else if (if (isVideo) videoDuration.intValue <= 0 else !player.ok) Say.say("Espera a que el archivo termine de abrirse")
        else {
            saveUndo()
            cues.add(SoundCue(e.key, e.name, e.category, e.url, editPosition.toLong().coerceAtLeast(0L), cueVolume))
            selectedCueIndex = cues.lastIndex
            cuesRevision++
            Say.say("${e.name} agregado en ${fmtP(editPosition.toLong())}. El original se conserva")
            selected = null
        }
    }

    @Suppress("UNUSED_VARIABLE") val cueListRevision = cuesRevision
    ScreenFrame(if (isVideo) "Efectos de sonido para video" else "Efectos de sonido para audio", onBack) {
        CardBox(C_BLUE) {
            Lbl("Archivo: ${source.name}\nDuración: ${fmtP((if (isVideo) videoDuration.intValue else player.dur).toLong())}", 15)
            if (isVideo) VideoPreview(source, player, cues, cuesRevision, videoPosition, videoDuration)
            if (!isVideo) {
                if (player.ok) PlayerPanel(player, seekStepMs = 100) else Btn(if (player.preparing) "Abriendo archivo…" else "No se pudo abrir el reproductor", color = if (player.preparing) C_TEAL else C_RED, onClick = {})
            }
            Lbl("Reproduce y busca el punto exacto; usa los saltos de 0.1 segundos para ajustar la posición.", 14)
            Btn("Agregar efectos de sonido · ${fmtP(editPosition.toLong())}", color = C_GREEN,
                desc = "Abrir el submenú de categorías de efectos de sonido") {
                showCategories = !showCategories
                showEffects = false
                selected = null
                previewRequest++
                Preview.stop()
            }
        }
        if (showCategories) CardBox(C_PURPLE) {
            if (!showEffects) {
                Lbl("Categorías de efectos de sonido", 18)
                Lbl("Elegí una categoría para ver solo los 34 efectos que compartiste en el ZIP local.", 14)
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    categories.forEachIndexed { index, category ->
                        Btn("${category.name} · ${category.effects.size} efectos", color = if (index == categoryIndex) C_TEAL else C_BTN,
                            desc = "Abrir la categoría ${category.name}, ${category.effects.size} efectos") {
                            categoryIndex = index; selected = null; query = ""; visibleLimit = 50
                            onlyFavorites = false; previewRequest++; Preview.stop(); showEffects = true
                        }
                    }
                }
            } else {
                Lbl("Efectos de sonido · ${categories.getOrNull(categoryIndex)?.name.orEmpty()}", 18)
                Btn("Volver a categorías", color = C_BTN) { selected = null; previewRequest++; Preview.stop(); showEffects = false }
                Field("Buscar en esta categoría", query, { query = it })
                Btn(if (onlyFavorites) "Mostrar todos los efectos" else "Ver solo favoritos", color = C_ORANGE) { onlyFavorites = !onlyFavorites }
                val displayed = shown.take(visibleLimit)
                Lbl(if (shown.isEmpty()) "No hay efectos en este filtro." else "Mostrando ${displayed.size} de ${shown.size} efectos", 14)
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    displayed.forEach { entry ->
                        val isSelected = selected?.key == entry.key
                        val isFavorite = SoundLibrary.isFavorite(entry.key)
                        CardBox(if (isSelected) C_TEAL else C_BTN) {
                            Btn(if (isSelected) "▶ ${entry.name} · seleccionado" else "▶ ${entry.name}", color = if (isSelected) C_TEAL else C_BTN,
                                desc = "Reproducir la vista previa del efecto ${entry.name}") {
                                selected = entry
                                previewRequest++
                                val request = previewRequest
                                Preview.stop()
                                Jobs.run(if (entry.url.startsWith("bundled://")) "Preparando ${entry.name}" else "Descargando ${entry.name}", true,
                                    block = { SoundLibrary.getFileBlocking(entry) }, onOk = { file ->
                                        if (request == previewRequest && showCategories && showEffects && selected?.key == entry.key) {
                                            if (!Preview.play(Uri.fromFile(file))) Say.say("No se pudo reproducir ${entry.name}")
                                            else Say.say("Reproduciendo ${entry.name}")
                                        }
                                    })
                            }
                            if (isSelected) {
                                Spinner("Opciones para ${entry.name}", listOf("Elegir acción", if (isFavorite) "Quitar de favoritos" else "Marcar como favorito"), 0) { action ->
                                    if (action == 1) {
                                        SoundLibrary.setFavorite(entry.key, !isFavorite); favoritesRevision++
                                        Say.say(if (isFavorite) "Quitado de favoritos" else "Agregado a favoritos")
                                    }
                                }
                                Btn("Usar este efecto", color = C_BLUE,
                                    desc = "Agregar ${entry.name} a la línea de tiempo en ${fmtP(editPosition.toLong())}") {
                                    previewRequest++; Preview.stop(); addSelectedCue(entry)
                                }
                            }
                        }
                    }
                    if (displayed.size < shown.size) Btn("Cargar 50 más", color = C_BLUE) { visibleLimit += 50 }
                }
            }
        }
        CardBox(C_TEAL) {
            @Suppress("UNUSED_VARIABLE") val currentRevision = cuesRevision
            Lbl("Línea de tiempo de efectos: ${cues.size}", 17)
            Row(Modifier.fillMaxWidth()) {
                Btn("Deshacer", Modifier.weight(1f), C_PURPLE, "Deshacer el último cambio en las pistas") { undo() }
                Btn("Rehacer", Modifier.weight(1f), C_PURPLE, "Rehacer el cambio deshecho") { redo() }
            }
            if (cues.isNotEmpty()) {
                Btn(if (selectedCueIndex in cues.indices) "Pista seleccionada: ${cues[selectedCueIndex].name}" else "Seleccionar última pista para moverla", color = C_PURPLE) {
                    selectedCueIndex = if (selectedCueIndex in cues.indices) selectedCueIndex else cues.lastIndex
                    Say.say("Pista ${selectedCueIndex + 1} seleccionada. Coloca el reproductor y usa mover punto")
                }
                if (selectedCueIndex in cues.indices) Btn("Mover pista seleccionada aquí · ${fmtP(editPosition.toLong())}", color = C_PURPLE) {
                    saveUndo()
                    cues[selectedCueIndex].positionMs = editPosition.toLong().coerceAtLeast(0L)
                    cuesRevision++
                    Say.say("Posición de la pista ${selectedCueIndex + 1}: ${fmtP(cues[selectedCueIndex].positionMs)}")
                }
            }
            if (cues.isEmpty()) Lbl("Todavía no agregaste efectos. Elegí uno, ubicá el reproductor y agrégalo en el punto exacto.", 14)
            cues.forEachIndexed { index, cue ->
                Lbl("${if (selectedCueIndex == index) "Seleccionada. " else ""}Pista ${index + 1}: ${cue.name}; categoría ${cue.category}; posición ${fmtP(cue.positionMs)}; volumen ${num(cue.volume)} por ciento.", 14)
                Row(Modifier.fillMaxWidth()) {
                    Btn("Antes 0.1 s", Modifier.weight(1f)) { saveUndo(); cue.positionMs = (cue.positionMs - 100).coerceAtLeast(0L); cuesRevision++; Say.say("Posición ${fmtP(cue.positionMs)}") }
                    Btn("Después 0.1 s", Modifier.weight(1f)) { saveUndo(); val mediaDuration = if (isVideo) videoDuration.intValue else player.dur
                    cue.positionMs = (cue.positionMs + 100).coerceAtMost(if (mediaDuration > 0) mediaDuration.toLong() else Long.MAX_VALUE); cuesRevision++; Say.say("Posición ${fmtP(cue.positionMs)}") }
                }
                Row(Modifier.fillMaxWidth()) {
                    Btn("Bajar volumen", Modifier.weight(1f)) { saveUndo(); cue.volume = (cue.volume - 10).coerceAtLeast(0.0); cuesRevision++; Say.say("Volumen ${num(cue.volume)} por ciento") }
                    Btn("Subir volumen", Modifier.weight(1f)) { saveUndo(); cue.volume = (cue.volume + 10).coerceAtMost(300.0); cuesRevision++; Say.say("Volumen ${num(cue.volume)} por ciento") }
                }
                Row(Modifier.fillMaxWidth()) {
                    Btn("Escuchar", Modifier.weight(1f), desc = "Escuchar el efecto ${cue.name}") {
                        Jobs.run("Preparando ${cue.name}", true, block = { SoundLibrary.getFileBlocking(SoundEntry(cue.name, cue.category, cue.url)) }, onOk = { if (!Preview.play(Uri.fromFile(it))) Say.say("No se pudo reproducir el efecto") })
                    }
                    Btn("Quitar", Modifier.weight(1f), C_RED, desc = "Quitar ${cue.name} de la línea de tiempo; no borra el archivo del teléfono") {
                        saveUndo(); cues.removeAt(index); if (selectedCueIndex == index) selectedCueIndex = -1 else if (selectedCueIndex > index) selectedCueIndex--; cuesRevision++; Say.say("Efecto quitado de la línea de tiempo. No se borró el archivo original")
                    }
                }
            }
        }
        Btn("Ajustar punto de vista previa · ${fmtP(previewStart)}", color = C_PURPLE, desc = "Ajustar inicio de la vista previa; actual ${fmtP(previewStart)}") {
            previewStart = editPosition.toLong().coerceAtLeast(0L)
            Say.say("La vista previa empieza en ${fmtP(previewStart)}")
        }
        Btn("Escuchar la mezcla cerca del punto", color = C_TEAL) {
            if (cues.isEmpty()) Say.say("Agrega al menos un efecto a la línea de tiempo")
            else {
                val snapshot = cues.map { SoundCue(it.key, it.name, it.category, it.url, it.positionMs, it.volume) }
                Jobs.run("Preparando vista previa de efectos", true, block = { SoundEffectRender.preview(source.uri, isVideo, snapshot, previewStart, it) }, onOk = {
                    if (!Preview.play(it)) Say.say("No se pudo reproducir la mezcla")
                })
            }
        }
        Btn(if (isVideo) "Exportar y aplicar cambios" else "Exportar audio con efectos", color = C_BLUE,
            desc = if (isVideo) "Exportar el video en un archivo nuevo con todos los efectos aplicados; el original se conserva" else "Exportar audio con efectos en un archivo nuevo") {
            if (exportBusy) { Say.say("Espera a que termine la exportación"); return@Btn }
            if (cues.isEmpty()) { Say.say("Agrega al menos un efecto a la línea de tiempo"); return@Btn }
            val snapshot = cues.map { SoundCue(it.key, it.name, it.category, it.url, it.positionMs, it.volume) }
            exportBusy = true
            if (isVideo) Dlg.text("Exportar video", "Nombre del video con efectos", baseOf(source.name) + "_efectos") { name ->
                Jobs.run("Renderizando video con efectos", bg = Ops.MSG_VIDEO, block = {
                    SoundEffectRender.render(source.uri, true, snapshot, "mp4", name, it)
                }, onOk = { exportBusy = false; Dlg.done(it) })
            } else Dlg.format(baseOf(source.name) + "_efectos") { ext, name ->
                Jobs.run("Renderizando audio con efectos", bg = Ops.MSG_AUDIO, block = {
                    SoundEffectRender.render(source.uri, false, snapshot, ext, name, it)
                }, onOk = { exportBusy = false; Dlg.done(it) })
            }
        }
        Lbl("El video exportado es un archivo nuevo con los efectos aplicados. El original no se modifica; las pistas separadas se conservan hasta salir de esta edición.", 13)
        Btn("Volver a elegir archivo", color = C_TEAL) { Preview.stop(); player.pause(); showCategories = false; showEffects = false; onBack() }
    }
}
