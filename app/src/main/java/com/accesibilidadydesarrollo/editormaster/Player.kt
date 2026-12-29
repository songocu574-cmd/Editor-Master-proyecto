package com.accesibilidadydesarrollo.editormaster

import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

const val END = Int.MAX_VALUE

class PlayerState(val uri: Uri, val label: String) {
    private val mp = MediaPlayer()
    var ok = false
    var preparing by mutableStateOf(true)
    var dur = 0
    var pos by mutableIntStateOf(0)
    var playing by mutableStateOf(false)
    private var pendingPlay = false
    private var pendingSeek: Int? = null
    var skip: ((Int) -> Int?)? = null
    var onState: ((Boolean) -> Unit)? = null
    var extra: () -> String = { "" }
    val player get() = mp

    init {
        try {
            mp.setOnPreparedListener {
                dur = it.duration.coerceAtLeast(0)
                ok = true
                preparing = false
                pendingSeek?.let { target -> seek(target) }
                pendingSeek = null
                if (pendingPlay) { pendingPlay = false; play() }
            }
            mp.setOnCompletionListener { playing = false; onState?.invoke(false) }
            mp.setOnErrorListener { _, _, _ ->
                ok = false; preparing = false; playing = false
                Say.say("No se pudo preparar este archivo para reproducirlo")
                true
            }
            mp.setDataSource(App.ctx, uri)
            mp.prepareAsync()
        } catch (e: Exception) { ok = false; preparing = false }
    }

    fun position(): Int = if (!ok) pos else try { mp.currentPosition } catch (e: Exception) { pos }

    fun seek(p: Int) {
        val safe = p.coerceIn(0, if (dur > 0) dur else Int.MAX_VALUE)
        if (!ok) { pendingSeek = safe; pos = safe; return }
        try {
            if (Build.VERSION.SDK_INT >= 26) mp.seekTo(safe.toLong(), MediaPlayer.SEEK_CLOSEST) else mp.seekTo(safe)
        } catch (e: Exception) { }
        pos = safe
    }

    fun play() {
        if (preparing) { pendingPlay = true; Say.say("Preparando el archivo para reproducirlo"); return }
        if (!ok) return
        try {
            if (position() >= dur - 200) seek(0)
            mp.start(); playing = true; Say.say("Reproduciendo"); onState?.invoke(true)
        } catch (e: Exception) { }
    }

    fun pause() {
        pendingPlay = false
        try { if (ok && mp.isPlaying) mp.pause() } catch (e: Exception) { }
        if (playing) { playing = false; onState?.invoke(false) }
    }

    fun toggle() { if (playing) { pause(); Say.say("Pausa en ${fmt(pos.toLong())}") } else play() }

    fun seekBy(delta: Int) {
        val p = (position() + delta).coerceIn(0, dur)
        seek(p)
        Say.say(fmtP(p.toLong()))
    }

    fun tick() {
        if (!ok || preparing) return
        try {
            var p = mp.currentPosition
            val f = skip
            if (f != null && mp.isPlaying) {
                val np = f(p)
                if (np != null) {
                    if (np >= dur - 30) {
                        mp.pause(); playing = false; onState?.invoke(false)
                        Say.say("Llegaste al final recortado")
                    } else { seek(np); p = np }
                }
            }
            pos = p
        } catch (e: Exception) { }
    }

    fun release() {
        pendingPlay = false
        try { mp.setOnPreparedListener(null); mp.setOnCompletionListener(null); mp.setOnErrorListener(null) } catch (e: Exception) { }
        try { mp.stop() } catch (e: Exception) { }
        try { mp.release() } catch (e: Exception) { }
    }
}

@Composable
fun rememberPlayer(uri: Uri, label: String): PlayerState {
    val p = remember(uri) { PlayerState(uri, label) }
    DisposableEffect(p) { onDispose { p.release() } }
    LaunchedEffect(p) { while (true) { delay(100); p.tick() } }
    return p
}

@Composable
fun PlayerPanel(p: PlayerState, seekButtons: Boolean = true, seekStepMs: Int = 0) {
    if (p.preparing) { Lbl("Preparando el archivo para reproducirlo..."); return }
    if (!p.ok) { Lbl("No se pudo abrir el archivo para escucharlo."); return }
    Lbl("Archivo: ${p.label}\nPosición: ${fmtP(p.pos.toLong())} de ${fmtP(p.dur.toLong())}${p.extra()}", 15)
    Slider(
        value = p.pos.toFloat(), onValueChange = { value ->
            val raw = value.toInt()
            val snapped = if (seekStepMs > 0) (raw.toDouble() / seekStepMs).roundToInt() * seekStepMs else raw
            p.seek(snapped.coerceIn(0, p.dur))
        },
        valueRange = 0f..maxOf(1, p.dur).toFloat(),
        modifier = Modifier.semantics {
            contentDescription = "Posición del reproductor para ${p.label}"
            stateDescription = "${fmt(p.pos.toLong())} de ${fmt(p.dur.toLong())}"
        }
    )
    Btn(if (p.playing) "Pausar" else "Reproducir") { p.toggle() }
    if (seekButtons) {
        Row(Modifier.fillMaxWidth()) {
            Btn("-5 s", Modifier.weight(1f)) { p.seekBy(-5000) }
            Btn("-1 s", Modifier.weight(1f)) { p.seekBy(-1000) }
            Btn("+1 s", Modifier.weight(1f)) { p.seekBy(1000) }
            Btn("+5 s", Modifier.weight(1f)) { p.seekBy(5000) }
        }
        Row(Modifier.fillMaxWidth()) {
            Btn("-0.5 s", Modifier.weight(1f)) { p.seekBy(-500) }
            Btn("-0.1 s", Modifier.weight(1f)) { p.seekBy(-100) }
            Btn("+0.1 s", Modifier.weight(1f)) { p.seekBy(100) }
            Btn("+0.5 s", Modifier.weight(1f)) { p.seekBy(500) }
        }
    }
}

/** Reproductor compartido para vistas previas cortas. */
object Preview {
    private var mp: MediaPlayer? = null
    var current: String? = null

    fun stop() {
        try { mp?.stop() } catch (e: Exception) { }
        try { mp?.release() } catch (e: Exception) { }
        mp = null
        current = null
    }

    fun play(uri: Uri, key: String? = null): Boolean {
        stop()
        val m = MediaPlayer()
        return try {
            m.setDataSource(App.ctx, uri)
            m.prepare()
            m.start()
            mp = m
            current = key
            true
        } catch (e: Exception) { try { m.release() } catch (x: Exception) { }; false }
    }

    fun play(f: java.io.File): Boolean = play(Uri.fromFile(f))
}
