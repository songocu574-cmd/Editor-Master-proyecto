package com.accesibilidadydesarrollo.editormaster

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.systemBarsPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val permissionRevision = mutableIntStateOf(0)
    private val sharedUri = mutableStateOf<Uri?>(null)
    private val sharedError = mutableStateOf<String?>(null)

    private fun acceptSharedIntent(intent: Intent?) {
        val u = when (intent?.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (u == null) { sharedUri.value = null; return }
        try {
            sharedUri.value = u; sharedError.value = null
        } catch (e: Exception) { sharedError.value = "No se pudo abrir el archivo compartido: ${e.message}" }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); acceptSharedIntent(intent) }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionRevision.intValue++
        if (Perms.hasMedia()) Say.say("Permisos concedidos") else Say.say("Sin permiso para ver tus archivos. Puedes elegir archivos con el selector del sistema.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        acceptSharedIntent(intent)
        Perms.requestMedia = { permLauncher.launch(Perms.media()) }
        setContent {
            val v = androidx.compose.ui.platform.LocalView.current
            SideEffect { Say.view = v }
            AppRoot(sharedUri.value, sharedError.value, permissionRevision.intValue) { sharedUri.value = null; sharedError.value = null }
        }
        if (!Perms.hasMedia()) Perms.requestMedia?.invoke()
    }
}

private const val URL_CANAL = "https://t.me/accesibilidadydesarrollo"
private val MSG_CONTACTO = "Hola, te escribo desde Editor Master para comunicarme con el desarrollador: quiero reportar un error o dar una sugerencia."
private val URL_CONTACTO = "https://wa.me/50557072954?text=" + Uri.encode(MSG_CONTACTO)

private fun openLink(ctx: Context, url: String, what: String) {
    try {
        val it = Intent(Intent.ACTION_VIEW, Uri.parse(url)); it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(it); Say.say("Abriendo $what")
    } catch (e: Exception) { Say.say("No se pudo abrir $what. Revisa que tengas la aplicación instalada.") }
}

@Composable
fun LinkButtons() {
    val ctx = LocalContext.current
    Btn("Únete a mi canal de Telegram", color = C_BLUE, desc = "Unirte al canal de Telegram del creador, Accesibilidad y Desarrollo") { openLink(ctx, URL_CANAL, "el canal de Telegram") }
    Btn("Contáctame con el desarrollador para comunicar errores o dar sugerencias", color = C_GREEN) { openLink(ctx, URL_CONTACTO, "WhatsApp") }
}

@Composable
fun AboutScreen(onClose: () -> Unit, permissionRevision: Int = 0) {
    val ctx = LocalContext.current
    var notificationsAllowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = granted
        if (granted) UpdateNotificationSchedule.checkNow(ctx)
        Say.say(if (granted) "Avisos de actualizaciones activados" else "Permiso de avisos no concedido; puedes cambiarlo en los ajustes de Android")
    }
    var updateResult by remember { mutableStateOf<String?>(null) }
    var releaseUrl by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    ScreenFrame("Acerca de y tutorial", onClose) {
        Lbl("Editor Master · versión ${BuildConfig.VERSION_NAME}", 16)
        @Suppress("UNUSED_VARIABLE") val permissionRevisionSeen = permissionRevision
        CardBox(C_TEAL) {
            Lbl("Permisos de la aplicación",18)
            val mediaAudio = ctx.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED || (Build.VERSION.SDK_INT < 33 && ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED)
            val mediaVideo = ctx.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED || (Build.VERSION.SDK_INT < 33 && ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED)
            val mic = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val notifications = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            Lbl("Audio: ${if(mediaAudio) "concedido" else "no concedido"}\nVideo: ${if(mediaVideo) "concedido" else "no concedido"}\nMicrófono para búsqueda por voz: ${if(mic) "concedido" else "no concedido"}\nNotificaciones: ${if(notifications) "concedido" else "no concedido"}",14)
            Btn("Revisar permisos de archivos"){Perms.requestMedia?.invoke()}
            if(Build.VERSION.SDK_INT>=33 && !notifications) Btn("Activar permiso de notificaciones",color=C_BLUE){notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)}
        }
        Btn("Comprobar actualizaciones oficiales", color = C_BLUE, desc = "Consultar ahora las versiones publicadas en GitHub") {
            if (checking) { Say.say("Ya se está comprobando"); return@Btn }
            if (Jobs.busy) { Say.say("Espera a que termine el proceso actual antes de comprobar"); return@Btn }
            checking = true; updateResult = "Consultando lanzamientos oficiales de GitHub…"; releaseUrl = null
            Jobs.run("Comprobando actualizaciones", indet = true, block = {
                ReleaseChecker.check(BuildConfig.VERSION_NAME)
            }, onOk = { result ->
                checking = false
                updateResult = result.message
                releaseUrl = result.url
                Say.say(if (result.updateAvailable) "Hay una actualización publicada" else "Comprobación terminada")
            })
        }
        updateResult?.let { Lbl(it, 14) }
        releaseUrl?.let { url -> Btn("Abrir lanzamiento oficial en GitHub", color = C_GREEN) { openLink(ctx, url, "el lanzamiento oficial") } }
        if (Build.VERSION.SDK_INT >= 33) {
            if (!notificationsAllowed) {
                Btn("Activar avisos de nuevas versiones", color = C_BLUE, desc = "Permitir avisos cuando se publique una nueva versión estable") {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                Lbl("Android 13 o posterior requiere tu permiso para mostrar notificaciones. Si lo deniegas, puedes habilitarlo después en los ajustes del sistema.", 14)
            } else {
                Lbl("La comprobación en segundo plano está programada aproximadamente cada 24 horas con conexión. Android puede retrasarla, y los avisos también dependen de que estén habilitados en Ajustes y en el canal de notificaciones.", 14)
            }
        } else {
            Lbl("La app consulta versiones estables en segundo plano aproximadamente cada 24 horas cuando Android lo permita y hay conexión. El horario exacto depende del sistema y del ahorro de batería.", 14)
        }

        LinkButtons()
        Lbl("Tutorial de uso", 20)
        for ((t, b) in TUTORIAL) { Lbl(t, 17); Lbl(b, 15) }
        Btn("Copiar el tutorial") {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Tutorial", TUTORIAL.joinToString("\n\n") { it.first + "\n" + it.second }))
            Say.say("Tutorial copiado")
        }
    }
}

@Composable
fun AppRoot(sharedUri: Uri? = null, sharedError: String? = null, permissionRevision: Int = 0, clearShared: () -> Unit = {}) {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(color = C_BG, modifier = Modifier.fillMaxSize()) {
            val top = Nav.stack.lastOrNull()
            if (top != null) key(top) { top() } else MainMenu(sharedUri, sharedError, permissionRevision, clearShared)
            DialogHost()
        }
    }
}

@Composable
fun MainMenu(sharedUri: Uri? = null, sharedError: String? = null, permissionRevision: Int = 0, clearShared: () -> Unit = {}) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("EditorMasterAjustes", Context.MODE_PRIVATE) }
    var welcome by remember { mutableStateOf(!prefs.getBoolean("bienvenida_vista", false)) }
    var pickAudio by remember { mutableStateOf<(@Composable (ToolCtx) -> Unit)?>(null) }
    var pickVideo by remember { mutableStateOf<((Item) -> Unit)?>(null) }
    var effectsMenu by remember { mutableStateOf(false) }

    fun tool(screen: @Composable (ToolCtx) -> Unit) {
        if (Jobs.busy) { Say.say("Espera a que termine el proceso en curso"); return }
        effectsMenu = false
        pickAudio = screen
    }
    fun video(action: (Item) -> Unit) { if (Jobs.busy) { Say.say("Espera a que termine el proceso en curso"); return }; pickVideo = action }

    val sharedItem = remember(sharedUri) { sharedUri?.let { try { Scanner.describeShared(it) } catch (e: Exception) { null } } }
    if (sharedUri != null && !welcome) {
        FullDialog("Editar archivo recibido", { clearShared() }) {
            if (sharedItem == null) {
                Lbl(sharedError ?: "No se pudo reconocer el archivo compartido. Verifica que sea un audio o video compatible.", 15)
                Btn("Cerrar", color = C_RED) { clearShared() }
            } else {
                val item = sharedItem
                Lbl("Archivo listo: ${item.name}\n${infoLine(item)}\nEl original se conserva.", 15)
                if (item.ext in setOf("MP3","WAV","M4A","AAC","OGG","FLAC")) {
                    val choices: List<Pair<String, @Composable (ToolCtx) -> Unit>> = listOf(
                        "Tono y tempo" to { PitchTempoScreen(it) }, "Ecualizador de 3 bandas" to { EqualizerScreen(it) },
                        "Audio 3D" to { SpatialAudioScreen(false,it) }, "Audio 8D" to { SpatialAudioScreen(true,it) },
                        "Cortar audio" to { TrimEndsScreen(it) }
                    )
                    choices.forEach { (label, screen) -> Btn(label,color=C_BLUE) {
                        Jobs.run("Importando archivo compartido", block={ Ops.importAudio(item.uri,it) }, onOk={ pcm -> Nav.push { ToolHost(item,pcm,screen) }; clearShared() })
                    } }
                    Btn("Efectos de sonido",color=C_GREEN) { Nav.push { SoundEffectsScreen(false,item){Nav.pop()} }; clearShared() }
                } else {
                    Btn("Cortar video",color=C_TEAL) { Nav.push { VideoCutScreen(item){Nav.pop()} }; clearShared() }
                    Btn("Dividir video",color=C_TEAL) { Nav.push { VideoSplitScreen(item){Nav.pop()} }; clearShared() }
                    Btn("Efectos de sonido",color=C_GREEN) { Nav.push { SoundEffectsScreen(true,item){Nav.pop()} }; clearShared() }
                }
                Btn("Cerrar", color=C_RED) { clearShared() }
            }
        }
        return
    }

    if (welcome) {
        FullDialog("Bienvenido a Editor Master", {}) {
            Lbl("Este tutorial aparece una sola vez. Puedes volver a abrirlo desde Acerca de y tutorial.", 15)
            for ((title, body) in TUTORIAL) { Lbl(title, 17); Lbl(body, 14) }
            LinkButtons()
            Btn("Continuar", color = C_BLUE) { prefs.edit().putBoolean("bienvenida_vista", true).apply(); welcome = false }
        }
        return
    }

    val audioTools = listOf<Pair<String, () -> Unit>>(
        "Tono y tempo" to { tool { PitchTempoScreen(it) } },
        "Ecualizador de 3 bandas" to { tool { EqualizerScreen(it) } },
        "Audio 3D" to { tool { SpatialAudioScreen(false, it) } },
        "Audio 8D" to { tool { SpatialAudioScreen(true, it) } },
        "Cortar audio" to { tool { TrimEndsScreen(it) } },
        "Quitar fragmento" to { tool { FragmentScreen(it) } },
        "Insertar silencio" to { tool { SilenceScreen(it) } },
        "Eliminar silencios" to { tool { TrimSilenceScreen(it) } },
        "Desvanecimiento" to { tool { FadeScreen(it) } },
        "Narración" to { tool { NarrationScreen(it) } },
        "Normalizar volumen" to { tool { SimpleOpScreen("Normalizar volumen", "Normalizando niveles", "_normalizado", it) { v, p -> Ops.normalize(v, p) } } },
        "Invertir audio" to { tool { SimpleOpScreen("Invertir audio", "Invirtiendo el audio", "_invertido", it) { v, p -> Ops.reverse(v, p) } } },
        "Efectos de audio" to { effectsMenu = true },
        "Biblioteca de efectos de sonido para audio" to { Nav.push { SoundEffectsScreen(false) { Nav.pop() } } },
        "Fusionar audios" to { Nav.push { TracksScreen(false) { Nav.pop() } } },
        "Mezclar audios" to { Nav.push { TracksScreen(true) { Nav.pop() } } },
        "Ducking con audio" to { Nav.push { DuckScreen(false) { Nav.pop() } } }
    )
    val videoTools = listOf<Pair<String, () -> Unit>>(
        "Añadir efectos de sonido" to { Nav.push { SoundEffectsScreen(true) { Nav.pop() } } },
        "Cortar video" to { video { v -> Nav.push { VideoCutScreen(v) { Nav.pop() } } } },
        "Dividir video" to { video { v -> Nav.push { VideoSplitScreen(v) { Nav.pop() } } } },
        "Video a audio" to { video { v -> Dlg.format(baseOf(v.name)) { ext, name -> Jobs.run("Exportando audio del video", bg = Ops.MSG_AUDIO, block = { Ops.videoToAudio(v.uri, ext, name, it) }, onOk = { Dlg.done(it) }) } } },
        "Narrar un video" to { video { v -> Nav.push { VideoNarrationScreen(v) { Nav.pop() } } } },
        "Música a un video" to { Nav.push { VideoMusicScreen { Nav.pop() } } },
        "Ducking en un video" to { Nav.push { DuckScreen(true) { Nav.pop() } } },
        "Fusionar videos" to { Nav.push { VideoMergeScreen { Nav.pop() } } },
        "Imagen y audio a video" to { Nav.push { ImageVideoScreen { Nav.pop() } } }
    )
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    val filteredAudio = audioTools.filter { query.isEmpty() || it.first.contains(query, ignoreCase = true) }
    val filteredVideo = videoTools.filter { query.isEmpty() || it.first.contains(query, ignoreCase = true) }
    Column(Modifier.fillMaxSize().background(C_BG).systemBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Text("Editor Master", color = Color.White, fontSize = 26.sp, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
        Field("Buscar herramienta", search, { search = it }, modifier = Modifier.fillMaxWidth())
        if (filteredAudio.isNotEmpty()) CardBox(C_PURPLE) {
            Text("Audio", color = Color.White, fontSize = 21.sp, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })
            Lbl("Editar, combinar y dar forma al sonido", 14)
            filteredAudio.forEach { (label, action) -> Btn(label, color = if (label.startsWith("Biblioteca")) C_GREEN else C_PURPLE, desc = "Audio: $label") { action() } }
        }
        if (filteredVideo.isNotEmpty()) CardBox(C_TEAL) {
            Text("Video", color = Color.White, fontSize = 21.sp, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })
            Lbl("Cortar, narrar, musicalizar y exportar", 14)
            filteredVideo.forEach { (label, action) -> Btn(label, color = if (label.startsWith("Biblioteca")) C_GREEN else C_TEAL, desc = "Video: $label") { action() } }
        }
        if (filteredAudio.isEmpty() && filteredVideo.isEmpty()) Lbl("No se encontraron herramientas. Prueba otra búsqueda.", 15)
        Text("Información", color = Color.White, fontSize = 21.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() })
        Btn("Acerca de y tutorial · versión ${BuildConfig.VERSION_NAME}", color = C_BLUE) { Nav.push { AboutScreen({ Nav.pop() }, permissionRevision) } }
        Btn("Cerrar aplicación", color = C_RED) {
            if (Jobs.busy) Say.say("Espera a que termine el proceso en curso") else { Say.say("Aplicación cerrada"); (ctx as? android.app.Activity)?.finish() }
        }
    }

    if (effectsMenu) FullDialog("Efectos de audio", { effectsMenu = false }) {
        for (d in EFFECTS) Btn(d.name, color = C_GREEN) { tool { EffectScreen(d, it) } }
        Btn("Cerrar", color = C_RED) { effectsMenu = false }
    }
    pickAudio?.let { sc ->
        FilePicker(Kind.AUDIO, "Elegir audio", { item ->
            pickAudio = null
            Jobs.run("Importando archivo", block = { Ops.importAudio(item.uri, it) }, onOk = { v -> Nav.push { ToolHost(item, v, sc) } })
        }, { pickAudio = null })
    }
    pickVideo?.let { act ->
        FilePicker(Kind.VIDEO, "Elegir video", { item -> pickVideo = null; act(item) }, { pickVideo = null })
    }
}
