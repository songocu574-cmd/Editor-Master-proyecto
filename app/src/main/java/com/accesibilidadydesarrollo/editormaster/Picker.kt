package com.accesibilidadydesarrollo.editormaster

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

object Perms {
    fun media(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_IMAGES)
        Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    fun hasMedia(): Boolean {
        val c = App.ctx
        return if (Build.VERSION.SDK_INT >= 33) {
            listOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO).all {
                ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED
            }
        } else ContextCompat.checkSelfPermission(c, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    var requestMedia: (() -> Unit)? = null
}

class VoiceSearch {
    private var rec: SpeechRecognizer? = null
    var active = false
    private var gen = 0

    fun destroy() {
        gen++; active = false
        try { rec?.cancel() } catch (e: Exception) { }
        try { rec?.destroy() } catch (e: Exception) { }
        rec = null
    }

    private fun errText(c: Int) = when (c) {
        7 -> "No te entendí. Intenta de nuevo"
        6 -> "No escuché nada"
        9 -> "Falta el permiso del micrófono"
        1, 2 -> "No hay conexión para la búsqueda por voz"
        8 -> "El reconocimiento de voz está ocupado. Intenta de nuevo"
        else -> "No se pudo usar la búsqueda por voz"
    }

    fun toggle(onText: (String) -> Unit) {
        if (active) { destroy(); Say.say("Búsqueda por voz cancelada"); return }
        if (!SpeechRecognizer.isRecognitionAvailable(App.ctx)) { Say.say("El reconocimiento de voz no está disponible en este teléfono"); return }
        destroy()
        val my = gen
        active = true
        Say.say("Di el nombre del archivo")
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (my != gen || !active) return@postDelayed
            try {
                val r = SpeechRecognizer.createSpeechRecognizer(App.ctx)
                rec = r
                r.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(b: Bundle?) {}
                    override fun onEvent(t: Int, b: Bundle?) {}
                    override fun onResults(b: Bundle?) {
                        if (my != gen) return
                        active = false
                        val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!t.isNullOrEmpty()) onText(t) else Say.say("No te entendí. Intenta de nuevo")
                    }
                    override fun onError(e: Int) { if (my != gen) return; active = false; Say.say(errText(e)) }
                })
                val it = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                it.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                r.startListening(it)
            } catch (e: Exception) { active = false; Say.say("No se pudo iniciar la búsqueda por voz") }
        }, 1300)
    }
}

private val SORTS: List<Pair<String, Comparator<Item>>> = listOf(
    "Más recientes primero" to Comparator { a, b -> if (a.mod != b.mod) b.mod.compareTo(a.mod) else a.lname.compareTo(b.lname) },
    "Más antiguos primero" to Comparator { a, b -> if (a.mod != b.mod) a.mod.compareTo(b.mod) else a.lname.compareTo(b.lname) },
    "Nombre de la A a la Z" to Comparator { a, b -> a.lname.compareTo(b.lname) },
    "Nombre de la Z a la A" to Comparator { a, b -> b.lname.compareTo(a.lname) },
    "Más grandes primero" to Comparator { a, b -> b.size.compareTo(a.size) },
    "Más pequeños primero" to Comparator { a, b -> a.size.compareTo(b.size) })

private var sortIdx = 0

@Composable
fun FilePicker(kind: Kind, title: String, onPick: (Item) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var found by remember { mutableStateOf(Scanner.cached(kind)) }
    var reload by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var folderMode by remember { mutableStateOf(false) }
    var curFolder by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableIntStateOf(sortIdx) }
    val voice = remember { VoiceSearch() }
    var previewKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        if (found == null || reload > 0) {
            val r = Scanner.scan(kind, force = reload > 0)
            found = r
            Say.say("${r.size} archivos encontrados")
        }
    }
    DisposableEffect(Unit) { onDispose { voice.destroy(); Preview.stop() } }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) voice.toggle { query = it; Say.say("Buscando $it") } else Say.say("Falta el permiso del micrófono")
    }
    val safPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) { Preview.stop(); onPick(Scanner.describe(uri)) }
    }
    val mime = when (kind) { Kind.AUDIO -> "audio/*"; Kind.VIDEO -> "video/*"; Kind.IMAGE -> "image/*" }

    FullDialog(title, { Preview.stop(); onClose() }, scroll = false) {
        val all = found
        val filt = norm(query)
        Row(Modifier.fillMaxWidth()) {
            Field("Texto para buscar", query, { query = it }, modifier = Modifier.weight(1f))
            Btn("Voz", Modifier.wrapContentWidth().padding(start = 6.dp), C_BLUE, "Buscar por voz") {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    voice.toggle { query = it; Say.say("Buscando $it") }
                else micPerm.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (all == null) {
            Row(Modifier.padding(12.dp)) { CircularProgressIndicator(color = Color.White); Lbl("  Buscando archivos...") }
        } else {
            val shown: List<Item>
            var folders: List<Pair<String, Int>> = emptyList()
            if (folderMode && curFolder == null) {
                val counts = LinkedHashMap<String, Int>()
                for (i in all) if (filt.isEmpty() || norm(i.folder.substringAfterLast('/')).contains(filt)) counts[i.folder] = (counts[i.folder] ?: 0) + 1
                folders = counts.entries.sortedBy { norm(it.key.substringAfterLast('/')) }.map { it.key to it.value }
                shown = emptyList()
            } else {
                shown = all.filter { (curFolder == null || it.folder == curFolder) && (filt.isEmpty() || it.lname.contains(filt)) }
                    .sortedWith(SORTS[sort].second)
            }
            Lbl(if (folders.isNotEmpty() || (folderMode && curFolder == null)) "${folders.size} carpetas"
                else "${shown.size} archivos. Orden: ${SORTS[sort].first}", 14)
            if (all.isEmpty() && !Perms.hasMedia())
                Btn("Conceder permiso para ver tus archivos", color = C_ORANGE) { Perms.requestMedia?.invoke() }
            Spinner("Ordenar por", SORTS.map { it.first }, sort) { sort = it; sortIdx = it; Say.say(SORTS[it].first) }
            Row(Modifier.fillMaxWidth()) {
                Btn(if (folderMode) "Ver todos los archivos" else "Ver por carpetas", Modifier.weight(1f), C_TEAL) {
                    folderMode = !folderMode; curFolder = null; Preview.stop(); previewKey = null
                }
                Btn("Buscar de nuevo", Modifier.weight(1f)) { reload++; found = null }
            }
            Btn("Elegir de otra carpeta o app", color = C_BLUE, desc = "Abrir el selector de archivos del sistema") { safPick.launch(arrayOf(mime)) }
            if (folderMode && curFolder != null) Btn("Volver a la lista de carpetas", color = C_TEAL) { curFolder = null }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(folders, key = { it.first }) { f ->
                    val n = f.first.substringAfterLast('/')
                    Btn("$n (${f.second} archivos)", color = C_TEAL, desc = "Carpeta $n, ${f.second} archivos") {
                        curFolder = f.first; query = ""; Say.say("Carpeta $n")
                    }
                }
                items(shown, key = { it.uri.toString() }) { it ->
                    Btn(it.name, desc = "${it.name}. Toca para elegirlo. Mantén presionado para escuchar una vista previa.",
                        onLong = {
                            if (previewKey == it.uri.toString()) { Preview.stop(); previewKey = null; Say.say("Vista previa detenida") }
                            else if (kind == Kind.IMAGE) Say.say("Las imágenes no tienen vista previa de sonido")
                            else if (Preview.play(it.uri)) { previewKey = it.uri.toString(); Say.say("Vista previa de ${it.name}. Mantén presionado otra vez para detenerla") }
                            else Say.say("No se pudo reproducir este archivo")
                        }) { Preview.stop(); onPick(it) }
                }
            }
        }
        Btn("Cerrar", color = C_RED) { Preview.stop(); onClose() }
    }
}

/** Ranura para elegir un archivo (audio, video o imagen). */
@Composable
fun FileSlot(kind: Kind, name: String, Name: String, none: String, listen: Boolean, color: Color, value: Item?, onSet: (Item?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    if (picking) FilePicker(kind, "Elegir $name", { picking = false; onSet(it); Say.say("$Name seleccionado: ${it.name}") }, { picking = false })
    if (value == null) {
        Lbl("$Name: $none seleccionado", 15)
        Btn("Elegir $name", color = color) { picking = true }
        return
    }
    Lbl("$Name: ${value.name}\n${infoLine(value)}", 15)
    Row(Modifier.fillMaxWidth()) {
        if (listen) Btn("Escuchar", Modifier.weight(1f), desc = "Escuchar $name ${value.name}") { listening = true }
        Btn("Información", Modifier.weight(1f)) { Dlg.msg("Información del $name", infoText(value)) }
    }
    Row(Modifier.fillMaxWidth()) {
        Btn("Cambiar", Modifier.weight(1f)) { picking = true }
        Btn("Quitar", Modifier.weight(1f)) { onSet(null); Say.say("$Name quitado. No se borró el archivo del teléfono.") }
    }
    if (listening) ListenDialog(value, "Escuchar $name") { listening = false }
}

@Composable
fun ListenDialog(item: Item, title: String, onClose: () -> Unit) {
    val pl = rememberPlayer(item.uri, item.name)
    FullDialog(title, onClose) {
        PlayerPanel(pl)
        Btn("Cerrar", color = C_RED) { onClose() }
    }
}

class TrackItem(item: Item) {
    var item by mutableStateOf(item)
    val vol = mutableStateOf(100.0)
    val delay = mutableStateOf(0.0)
}

/** Lista reordenable de archivos (fusionar, mezclar y fusionar videos). */
@Composable
fun TrackList(kind: Kind, noun: String, Noun: String, color: Color, principal: Boolean, mix: Boolean, items: MutableList<TrackItem>) {
    var pickFor by remember { mutableStateOf<Int?>(null) }
    var listenIdx by remember { mutableStateOf<Int?>(null) }
    var settingsIdx by remember { mutableStateOf<Int?>(null) }
    Lbl("${items.size} ${noun}s en la lista", 15)
    if (items.isEmpty()) Lbl("La lista está vacía.", 15)
    items.forEachIndexed { i, t ->
        CardBox(color) {
            val tag = if (principal && i == 0) " (principal)" else ""
            Lbl("$Noun ${i + 1} de ${items.size}: ${t.item.name}$tag", 16)
            var line = infoLine(t.item)
            if (mix) line += if (i == 0) "\nVolumen ${num(t.vol.value)} por ciento. Retardo: no aplica"
                else "\nVolumen ${num(t.vol.value)} por ciento. Retardo ${num(t.delay.value)} segundos"
            Lbl(line, 14)
            val who = "$noun ${i + 1}, ${t.item.name}"
            Row(Modifier.fillMaxWidth()) {
                Btn("Escuchar", Modifier.weight(1f), desc = "Escuchar $who") { listenIdx = i }
                Btn("Información", Modifier.weight(1f), desc = "Información de $who") { Dlg.msg("Información del $noun ${i + 1}", infoText(t.item)) }
            }
            Row(Modifier.fillMaxWidth()) {
                Btn("Sustituir", Modifier.weight(1f), desc = "Sustituir $who") { pickFor = i }
                Btn("Quitar", Modifier.weight(1f), desc = "Quitar $who") {
                    items.removeAt(i); Say.say("$Noun ${i + 1} quitado de la lista. No se borró el archivo del teléfono. Quedan ${items.size}")
                }
            }
            Row(Modifier.fillMaxWidth()) {
                if (i > 0) Btn("Subir", Modifier.weight(1f), desc = "Subir $who") {
                    val x = items[i]; items[i] = items[i - 1]; items[i - 1] = x
                    Say.say("$Noun movido a la posición $i" + if (principal && i - 1 == 0) ". Ahora es el principal" else "")
                }
                if (i < items.size - 1) Btn("Bajar", Modifier.weight(1f), desc = "Bajar $who") {
                    val x = items[i]; items[i] = items[i + 1]; items[i + 1] = x
                    Say.say("$Noun movido a la posición ${i + 2}")
                }
            }
            if (mix) Btn("Volumen y retardo", desc = "Volumen y retardo de $who") { settingsIdx = i }
        }
    }
    Btn("Agregar $noun", color = color) { pickFor = -1 }
    pickFor?.let { idx ->
        FilePicker(kind, "Elegir $noun", { it2 ->
            pickFor = null
            if (idx < 0) { items.add(TrackItem(it2)); Say.say("$Noun agregado en la posición ${items.size}") }
            else { items[idx].item = it2; Say.say("$Noun ${idx + 1} sustituido por ${it2.name}") }
        }, { pickFor = null })
    }
    listenIdx?.let { i -> if (i < items.size) ListenDialog(items[i].item, "Escuchar $noun ${i + 1}") { listenIdx = null } else listenIdx = null }
    settingsIdx?.let { i ->
        if (i < items.size) {
            val t = items[i]
            val share = remember { mutableIntStateOf(0) }
            FullDialog("Volumen y retardo del audio ${i + 1}", { settingsIdx = null }) {
                CardBox(C_ORANGE) { Stepper("Volumen del audio ${i + 1}", t.vol, { 0.0 }, { 300.0 }, PCT_STEPS, share, ::pctFmt) }
                if (i > 0) CardBox(C_ORANGE) { Stepper("Retardo del audio ${i + 1}", t.delay, { 0.0 }, { 3600.0 }, SEC_STEPS, fmtv = ::secFmt) }
                Btn("Aceptar", color = C_BLUE) { settingsIdx = null; Say.say("Ajustes guardados") }
            }
        } else settingsIdx = null
    }
}
