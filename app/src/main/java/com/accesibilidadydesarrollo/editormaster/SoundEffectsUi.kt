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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import android.net.Uri
import android.media.AudioManager

private data class CueSnapshot(val key: String, val name: String, val category: String, val url: String, val positionMs: Long, val volume: Double)

private fun copyCue(c: SoundCue) = CueSnapshot(c.key, c.name, c.category, c.url, c.positionMs, c.volume)
private fun restoreCues(dst: MutableList<SoundCue>, src: List<CueSnapshot>) {
    dst.clear()
    src.forEach { dst.add(SoundCue(it.key, it.name, it.category, it.url, it.positionMs, it.volume)) }
}

@Composable
private fun VideoPreview(item: Item, player: PlayerState, cues: List<SoundCue>, cuesRevision: Int) {
    var videoView by remember(item.uri) { mutableStateOf<VideoView?>(null) }
    var position by remember(item.uri) { mutableIntStateOf(0) }
    LaunchedEffect(player.pos) { if (videoView?.isPlaying != true) { position = player.pos; try { videoView?.seekTo(position) } catch (_: Exception) { } } }
    LaunchedEffect(player.ok) { if (player.ok) try { player.player.setVolume(0f, 0f) } catch (_: Exception) { } }
    LaunchedEffect(videoView, player) {
        player.onState = { isPlaying ->
            try {
                if (isPlaying) { videoView?.seekTo(player.pos); videoView?.start() }
                else videoView?.pause()
            } catch (_: Exception) { }
        }
    }
    var duration by remember(item.uri) { mutableIntStateOf(0) }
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
    LaunchedEffect(player.dur) { if (player.dur > 0) { duration = player.dur; try { videoView?.seekTo(player.pos) } catch (_: Exception) { } } }
    DisposableEffect(item.uri) {
        onDispose { stopEffects(); try { videoView?.stopPlayback() } catch (_: Exception) { } }
    }
    LaunchedEffect(videoView) {
        while (videoView != null) {
            try {
                if (videoView?.isPlaying == true) position = videoView?.currentPosition ?: position
            } catch (_: Exception) { }
            delay(100)
        }
    }
    AndroidView(factory = { ctx ->
        VideoView(ctx).apply {
            setVideoURI(item.uri)
            setOnPreparedListener { mp -> duration = mp.duration; mp.isLooping = false; mp.setVolume(0f, 0f); player.seek(mp.currentPosition) }
            setOnCompletionListener { position = duration; player.pause(); stopEffects() }
            setOnErrorListener { _, _, _ -> Say.say("No se pudo reproducir el video"); player.pause(); stopEffects(); true }
            videoView = this
        }
    }, modifier = Modifier.fillMaxWidth().height(220.dp))
    fun playEffectsFrom(fromMs: Int) {
        stopEffects()
        val sourceStartMs = player.position()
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
                    val elapsed = (sourceStartMs - fromMs).coerceAtLeast(0)
                    val cueOffset = cue.positionMs - fromMs
                    val delayMs = cueOffset - elapsed
                    if (delayMs <= 0L) {
                        val seekMs = (-delayMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        try { if (seekMs > 0) media.seekTo(seekMs); media.start() } catch (_: Exception) { }
                    } else {
                        val run = Runnable {
                            try {
                                val now = videoView?.currentPosition ?: sourceStartMs
                                val late = (now - cue.positionMs).coerceAtLeast(0)
                                if (now < duration && late < 60000) { if (late > 0) media.seekTo(late.toInt()); media.start() }
                            } catch (_: Exception) { }
                        }
                        scheduledNow.add(run); h.postDelayed(run, delayMs)
                    }
                }
                fx.prepareAsync()
            } catch (_: Exception) { }
        }
    }
    Lbl("Vista previa del video: ${fmtP(position.toLong())} de ${fmtP(duration.toLong())}", 14)
    Row(Modifier.fillMaxWidth()) {
        Btn(if (player.playing) "Pausar video" else "Reproducir video", Modifier.weight(1f), C_BLUE) {
            if (player.playing) { player.pause(); stopEffects() }
            else { player.pos = position; playEffectsFrom(position); player.play() }
        }
        Btn("Detener video", Modifier.weight(1f), C_PURPLE) { player.pos = 0; player.pause(); stopEffects(); try { videoView?.seekTo(0) } catch (_: Exception) { } }
    }
    Slider(value = position.toFloat().coerceIn(0f, maxOf(1, duration).toFloat()),
        onValueChange = { value -> position = (value / 100f).roundToInt() * 100; player.pos = position; player.pause(); stopEffects(); videoView?.seekTo(position) },
        valueRange = 0f..maxOf(1, duration).toFloat(),
        modifier = Modifier.semantics { contentDescription = "Barra de tiempo de vista previa para ${item.name}"; stateDescription = "${fmtP(position.toLong())} de ${fmtP(duration.toLong())}" })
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
        else if (!player.ok) Say.say("Espera a que el archivo termine de abrirse")
        else {
            saveUndo()
            cues.add(SoundCue(e.key, e.name, e.category, e.url, player.position().toLong().coerceAtLeast(0L), cueVolume))
            selectedCueIndex = cues.lastIndex
            cuesRevision++
            Say.say("${e.name} agregado en ${fmtP(player.position().toLong())}. El original se conserva")
            selected = null
        }
    }

    @Suppress("UNUSED_VARIABLE") val cueListRevision = cuesRevision
    ScreenFrame(if (isVideo) "Efectos de sonido para video" else "Efectos de sonido para audio", onBack) {
        CardBox(C_BLUE) {
            Lbl("Archivo: ${source.name}\nDuración: ${fmtP(player.dur.toLong())}", 15)
            if (isVideo) VideoPreview(source, player, cues, cuesRevision)
            if (!isVideo) {
                if (player.ok) PlayerPanel(player, seekStepMs = 100) else Btn(if (player.preparing) "Abriendo archivo…" else "No se pudo abrir el reproductor", color = if (player.preparing) C_TEAL else C_RED, onClick = {})
            }
            Lbl("Reproduce y busca el punto exacto; usa los saltos de 0.1 segundos para ajustar la posición.", 14)
            Btn("Agregar efectos de sonido · ${fmtP(player.position().toLong())}", color = C_GREEN,
                desc = "Agregar el efecto seleccionado a la línea de tiempo en ${fmtP(player.position().toLong())}") { addSelectedCue() }
        }
        CardBox(C_PURPLE) {
            Lbl("Catálogo en línea: 36 categorías y 1,005 efectos. También hay 34 efectos seleccionados incluidos en la aplicación, disponibles sin conexión.", 14)
            Field("Buscar en esta categoría", query, { query = it })
            Spinner("Categoría de efectos", categories.map { it.name }, categoryIndex) { categoryIndex = it; selected = null; query = ""; visibleLimit = 50; Preview.stop() }
            Btn(if (onlyFavorites) "Mostrar toda la categoría" else "Ver favoritos de esta categoría", color = C_ORANGE) { onlyFavorites = !onlyFavorites }
            Lbl("Categoría predeterminada: ${categories.getOrNull(SoundLibrary.defaultCategoryIndex(categories))?.name ?: "primera categoría"} (whoosh).", 14)
            Lbl("Efecto elegido: ${selected?.name ?: "ninguno"}", 15)
            if (shown.isEmpty()) Lbl("No hay efectos en este filtro.", 14)
            else Lbl("Mostrando ${minOf(visibleLimit, shown.size)} de ${shown.size} efectos. Busca para reducir la lista.", 14)
            if (selected != null) {
                Lbl("Volumen inicial del próximo efecto", 14)
                Row(Modifier.fillMaxWidth()) {
                    Btn("Bajar volumen", Modifier.weight(1f)) { cueVolume = (cueVolume - 10).coerceAtLeast(0.0); Say.say("Volumen ${num(cueVolume)} por ciento") }
                    Btn("Subir volumen", Modifier.weight(1f)) { cueVolume = (cueVolume + 10).coerceAtMost(300.0); Say.say("Volumen ${num(cueVolume)} por ciento") }
                }
                Lbl("Volumen ${num(cueVolume)} por ciento", 14)
            }
            val displayed = shown.take(visibleLimit)
            if (shown.isNotEmpty() && displayed.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                displayed.forEach { entry ->
                    var favorite by remember(entry.key) { mutableStateOf(SoundLibrary.isFavorite(entry.key)) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.material3.Text(entry.name, color = Color.White, modifier = Modifier
                            .weight(1f).semantics { contentDescription = "${entry.name}, ${entry.category}" }.padding(8.dp))
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Btn("Escuchar", Modifier.weight(1f), C_TEAL, "Escuchar efecto ${entry.name}") {
                            Jobs.run(if (entry.url.startsWith("bundled://")) "Preparando ${entry.name}" else "Descargando ${entry.name}", true, block = { SoundLibrary.getFileBlocking(entry) }, onOk = { file ->
                                selected = entry
                                if (Preview.play(Uri.fromFile(file))) Say.say("Escuchando ${entry.name}")
                                else Say.say("No se pudo reproducir ${entry.name}")
                            })
                        }
                        Btn("Usar", Modifier.weight(1f), C_BLUE, "Agregar el efecto ${entry.name} a la posición actual de la línea de tiempo") {
                            Preview.stop(); addSelectedCue(entry)
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Btn(if (favorite) "Quitar favorito" else "Agregar a favorito", Modifier.weight(1f),
                            if (favorite) C_ORANGE else C_BTN, "${if (favorite) "Quitar de" else "Agregar a"} favoritos: ${entry.name}") {
                            favorite = !favorite; SoundLibrary.setFavorite(entry.key, favorite); favoritesRevision++
                            if (onlyFavorites && !favorite) Say.say("Quitado de favoritos; ya no aparece en este filtro")
                            else Say.say(if (favorite) "Agregado a favoritos" else "Quitado de favoritos")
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
                if (selectedCueIndex in cues.indices) Btn("Mover pista seleccionada aquí · ${fmtP(player.position().toLong())}", color = C_PURPLE) {
                    saveUndo()
                    cues[selectedCueIndex].positionMs = player.position().toLong().coerceAtLeast(0L)
                    cuesRevision++
                    Say.say("Posición de la pista ${selectedCueIndex + 1}: ${fmtP(cues[selectedCueIndex].positionMs)}")
                }
            }
            if (cues.isEmpty()) Lbl("Todavía no agregaste efectos. Elegí uno, ubicá el reproductor y agrégalo en el punto exacto.", 14)
            cues.forEachIndexed { index, cue ->
                Lbl("${if (selectedCueIndex == index) "Seleccionada. " else ""}Pista ${index + 1}: ${cue.name}; categoría ${cue.category}; posición ${fmtP(cue.positionMs)}; volumen ${num(cue.volume)} por ciento.", 14)
                Row(Modifier.fillMaxWidth()) {
                    Btn("Antes 0.1 s", Modifier.weight(1f)) { saveUndo(); cue.positionMs = (cue.positionMs - 100).coerceAtLeast(0L); cuesRevision++; Say.say("Posición ${fmtP(cue.positionMs)}") }
                    Btn("Después 0.1 s", Modifier.weight(1f)) { saveUndo(); cue.positionMs = (cue.positionMs + 100).coerceAtMost(if (player.dur > 0) player.dur.toLong() else Long.MAX_VALUE); cuesRevision++; Say.say("Posición ${fmtP(cue.positionMs)}") }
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
            previewStart = player.position().toLong().coerceAtLeast(0L)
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
        Btn("Volver a elegir archivo", color = C_TEAL) { Preview.stop(); player.pause(); onBack() }
    }
}
