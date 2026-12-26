package com.accesibilidadydesarrollo.editormaster

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import android.net.Uri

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
    var cuesRevision by remember { mutableIntStateOf(0) }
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

    @Suppress("UNUSED_VARIABLE") val cueListRevision = cuesRevision
    ScreenFrame(if (isVideo) "Efectos de sonido para video" else "Efectos de sonido para audio", onBack) {
        CardBox(C_BLUE) {
            Lbl("Archivo: ${source.name}\nDuración: ${fmtP(player.dur.toLong())}", 15)
            if (player.ok) PlayerPanel(player) else Btn(if (player.preparing) "Abriendo archivo…" else "No se pudo abrir el reproductor", color = if (player.preparing) C_TEAL else C_RED, onClick = {})
            Lbl("Reproduce y busca el punto exacto; usa los saltos de 0.1 segundos para ajustar la posición.", 14)
            Btn("Usar efecto de sonido aquí · ${fmtP(player.position().toLong())}", color = C_GREEN,
                desc = "Usar ${selected?.name ?: "efecto seleccionado"} aquí, en la posición actual ${fmtP(player.position().toLong())}") {
                val e = selected
                if (e == null) Say.say("Elige primero un efecto en la lista")
                else if (!player.ok) Say.say("Espera a que el archivo termine de abrirse")
                else {
                    cues.add(SoundCue(e.key, e.name, e.category, e.url, player.position().toLong().coerceAtLeast(0L), cueVolume))
                    selectedCueIndex = cues.lastIndex
                    cuesRevision++
                    Say.say("${e.name} agregado en ${fmtP(player.position().toLong())}. El efecto quedó separado del original")
                    selected = null
                }
            }
        }
        CardBox(C_PURPLE) {
            Lbl("Catálogo: 36 categorías y 1,005 efectos de audio/video. Se descarga cada archivo al escucharlo o usarlo.", 14)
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
                            Jobs.run("Descargando ${entry.name}", true, block = { SoundLibrary.getFileBlocking(entry) }, onOk = { file ->
                                selected = entry
                                if (Preview.play(Uri.fromFile(file))) Say.say("Escuchando ${entry.name}")
                                else Say.say("No se pudo reproducir ${entry.name}")
                            })
                        }
                        Btn("Usar", Modifier.weight(1f), C_BLUE, "Seleccionar el efecto ${entry.name} para colocarlo en la línea de tiempo") {
                            Preview.stop(); selected = entry; Say.say("${entry.name} seleccionado. Ajusta la posición y toca Usar efecto de sonido aquí")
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
            if (cues.isNotEmpty()) {
                Btn(if (selectedCueIndex in cues.indices) "Pista seleccionada: ${cues[selectedCueIndex].name}" else "Seleccionar última pista para moverla", color = C_PURPLE) {
                    selectedCueIndex = if (selectedCueIndex in cues.indices) selectedCueIndex else cues.lastIndex
                    Say.say("Pista ${selectedCueIndex + 1} seleccionada. Coloca el reproductor y usa mover punto")
                }
                if (selectedCueIndex in cues.indices) Btn("Mover punto de la pista seleccionada aquí · ${fmtP(player.position().toLong())}", color = C_PURPLE) {
                    cues[selectedCueIndex].positionMs = player.position().toLong().coerceAtLeast(0L)
                    cuesRevision++
                    Say.say("Posición de la pista ${selectedCueIndex + 1}: ${fmtP(cues[selectedCueIndex].positionMs)}")
                }
            }
            if (cues.isEmpty()) Lbl("Todavía no agregaste efectos. Elegí uno, ubicá el reproductor y agrégalo en el punto exacto.", 14)
            cues.forEachIndexed { index, cue ->
                Lbl("${if (selectedCueIndex == index) "Seleccionada. " else ""}Pista ${index + 1}: ${cue.name}; categoría ${cue.category}; posición ${fmtP(cue.positionMs)}; volumen ${num(cue.volume)} por ciento.", 14)
                Row(Modifier.fillMaxWidth()) {
                    Btn("Antes 0.1 s", Modifier.weight(1f)) { cue.positionMs = (cue.positionMs - 100).coerceAtLeast(0L); cuesRevision++; Say.say("Posición ${fmtP(cue.positionMs)}") }
                    Btn("Después 0.1 s", Modifier.weight(1f)) { cue.positionMs = (cue.positionMs + 100).coerceAtMost(if (player.dur > 0) player.dur.toLong() else Long.MAX_VALUE); cuesRevision++; Say.say("Posición ${fmtP(cue.positionMs)}") }
                }
                Row(Modifier.fillMaxWidth()) {
                    Btn("Bajar volumen", Modifier.weight(1f)) { cue.volume = (cue.volume - 10).coerceAtLeast(0.0); cuesRevision++; Say.say("Volumen ${num(cue.volume)} por ciento") }
                    Btn("Subir volumen", Modifier.weight(1f)) { cue.volume = (cue.volume + 10).coerceAtMost(300.0); cuesRevision++; Say.say("Volumen ${num(cue.volume)} por ciento") }
                }
                Row(Modifier.fillMaxWidth()) {
                    Btn("Escuchar", Modifier.weight(1f), desc = "Escuchar el efecto ${cue.name}") {
                        Jobs.run("Preparando ${cue.name}", true, block = { SoundLibrary.getFileBlocking(SoundEntry(cue.name, cue.category, cue.url)) }, onOk = { if (!Preview.play(Uri.fromFile(it))) Say.say("No se pudo reproducir el efecto") })
                    }
                    Btn("Quitar", Modifier.weight(1f), C_RED, desc = "Quitar ${cue.name} de la línea de tiempo; no borra el archivo del teléfono") {
                        cues.removeAt(index); if (selectedCueIndex == index) selectedCueIndex = -1 else if (selectedCueIndex > index) selectedCueIndex--; cuesRevision++; Say.say("Efecto quitado de la línea de tiempo. No se borró el archivo original")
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
        Btn(if (isVideo) "Exportar video con efectos" else "Exportar audio con efectos", color = C_BLUE) {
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
        Lbl("La exportación crea un archivo nuevo y mezcla las pistas al final. La línea de tiempo conserva cada efecto por separado mientras editas.", 13)
        Btn("Volver a elegir archivo", color = C_TEAL) { Preview.stop(); player.pause(); onBack() }
    }
}
