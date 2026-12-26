package com.accesibilidadydesarrollo.editormaster

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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

class MainActivity : ComponentActivity() {
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Perms.hasMedia()) Say.say("Permisos concedidos") else Say.say("Sin permiso para ver tus archivos. Puedes elegir archivos con el selector del sistema.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Perms.requestMedia = { permLauncher.launch(Perms.media()) }
        setContent {
            val v = androidx.compose.ui.platform.LocalView.current
            SideEffect { Say.view = v }
            AppRoot()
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
fun AboutScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    ScreenFrame("Acerca de y tutorial", onClose) {
        LinkButtons()
        for ((t, b) in TUTORIAL) { Lbl(t, 17); Lbl(b, 15) }
        Btn("Copiar el tutorial") {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Tutorial", TUTORIAL.joinToString("\n\n") { it.first + "\n" + it.second }))
            Say.say("Tutorial copiado")
        }
    }
}

@Composable
fun AppRoot() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(color = C_BG, modifier = Modifier.fillMaxSize()) {
            val top = Nav.stack.lastOrNull()
            if (top != null) key(top) { top() } else MainMenu()
            DialogHost()
        }
    }
}

@Composable
fun MainMenu() {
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

    if (welcome) {
        FullDialog("Bienvenido a Editor Master", {}) {
            LinkButtons()
            Btn("Continuar", color = C_BLUE) { prefs.edit().putBoolean("bienvenida_vista", true).apply(); welcome = false }
        }
        return
    }

    Column(Modifier.fillMaxSize().background(C_BG).systemBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Text("Editor Master", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
        Btn("Tono y tempo", color = C_PURPLE) { tool { PitchTempoScreen(it) } }
        Btn("Cortar audio", color = C_PURPLE) { tool { TrimEndsScreen(it) } }
        Btn("Quitar fragmento", color = C_PURPLE) { tool { FragmentScreen(it) } }
        Btn("Insertar silencio", color = C_PURPLE) { tool { SilenceScreen(it) } }
        Btn("Eliminar silencios", color = C_PURPLE) { tool { TrimSilenceScreen(it) } }
        Btn("Desvanecimiento", color = C_PURPLE) { tool { FadeScreen(it) } }
        Btn("Narración", color = C_PURPLE) { tool { NarrationScreen(it) } }
        Btn("Normalizar volumen", color = C_PURPLE) { tool { SimpleOpScreen("Normalizar volumen", "Normalizando niveles", "_normalizado", it) { v, p -> Ops.normalize(v, p) } } }
        Btn("Invertir audio", color = C_PURPLE) { tool { SimpleOpScreen("Invertir audio", "Invirtiendo el audio", "_invertido", it) { v, p -> Ops.reverse(v, p) } } }
        Btn("Efectos de audio", color = C_PURPLE) { effectsMenu = true }
        Btn("Biblioteca de efectos de sonido para audio", color = C_GREEN) { Nav.push { SoundEffectsScreen(false) { Nav.pop() } } }
        Btn("Biblioteca de efectos de sonido para video", color = C_TEAL) { Nav.push { SoundEffectsScreen(true) { Nav.pop() } } }
        Btn("Fusionar audios", color = C_PURPLE) { Nav.push { TracksScreen(false) { Nav.pop() } } }
        Btn("Mezclar audios", color = C_PURPLE) { Nav.push { TracksScreen(true) { Nav.pop() } } }
        Btn("Ducking con audio", color = C_PURPLE) { Nav.push { DuckScreen(false) { Nav.pop() } } }
        Btn("Cortar video", color = C_TEAL) { video { v -> Nav.push { VideoCutScreen(v) { Nav.pop() } } } }
        Btn("Video a audio", color = C_TEAL) {
            video { v -> Dlg.format(baseOf(v.name)) { ext, name ->
                Jobs.run("Exportando audio del video", bg = Ops.MSG_AUDIO, block = { Ops.videoToAudio(v.uri, ext, name, it) }, onOk = { Dlg.done(it) })
            } }
        }
        Btn("Narrar un video", color = C_TEAL) { video { v -> Nav.push { VideoNarrationScreen(v) { Nav.pop() } } } }
        Btn("Música a un video", color = C_TEAL) { Nav.push { VideoMusicScreen { Nav.pop() } } }
        Btn("Ducking en un video", color = C_TEAL) { Nav.push { DuckScreen(true) { Nav.pop() } } }
        Btn("Fusionar videos", color = C_TEAL) { Nav.push { VideoMergeScreen { Nav.pop() } } }
        Btn("Imagen y audio a video", color = C_TEAL) { Nav.push { ImageVideoScreen { Nav.pop() } } }
        Btn("Acerca de y tutorial", color = C_BLUE) { Nav.push { AboutScreen { Nav.pop() } } }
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
