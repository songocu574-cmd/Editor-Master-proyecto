package com.accesibilidadydesarrollo.editormaster

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.view.View
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException

object App { lateinit var ctx: Application }

object Say {
    var view: View? = null
    fun say(t: String) {
        val v = view ?: return
        v.post { v.announceForAccessibility(t) }
    }
    @Suppress("DEPRECATION")
    fun vib() {
        try {
            val vb = App.ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) vb.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
            else vb.vibrate(30)
        } catch (e: Exception) { }
    }
}

object Work {
    private val RUN = System.currentTimeMillis().toString()
    private val cache get() = App.ctx.cacheDir
    private val tmpDir get() = File(cache, "em_tmp_$RUN")
    val workDir get() = File(cache, "em_work_$RUN")
    private val prevDir get() = File(cache, "em_prev_$RUN")
    private var counter = 0

    @Synchronized fun tmp(name: String): File { tmpDir.mkdirs(); counter++; return File(tmpDir, "${counter}_$name") }
    @Synchronized fun keep(name: String): File { workDir.mkdirs(); counter++; return File(workDir, "${counter}_$name") }
    @Synchronized fun preview(name: String): File { prevDir.mkdirs(); return File(prevDir, name) }
    fun cleanTmp() { tmpDir.deleteRecursively() }
    fun finishWork() { workDir.deleteRecursively() }

    fun commit(p: Pcm): Pcm {
        val dst = keep("v.pcm")
        if (!p.file.renameTo(dst)) { p.file.copyTo(dst, true); p.file.delete() }
        return Pcm(dst, p.rate, p.ch)
    }

    fun cleanOld() {
        try {
            val now = System.currentTimeMillis()
            cache.listFiles()?.forEach { f ->
                if (f.name.startsWith("em_") && now - f.lastModified() > 86400000L) f.deleteRecursively()
            }
        } catch (e: Exception) { }
    }
}

class JobCancelled : Exception()

open class Prog(private val sink: (String, Int) -> Unit) {
    @Volatile var cancelled = false
    private var lastLabel: String? = null
    private var lastPct = -1
    private var lastQ = 0
    open fun check() { if (cancelled) throw JobCancelled() }
    open fun report(label: String, pct: Int) {
        check()
        if (label != lastLabel) { lastLabel = label; lastPct = -1; lastQ = 0; Say.say(label) }
        if (pct != lastPct) {
            lastPct = pct
            sink(label, pct)
            val q = pct / 25
            if (q > lastQ && pct < 100) { lastQ = q; Say.say("$pct por ciento") }
        }
    }
}

class SubProg(private val parent: Prog, private val lbl: String, private val from: Int, private val to: Int) : Prog({ _, _ -> }) {
    override fun check() = parent.check()
    override fun report(label: String, pct: Int) { parent.report(lbl, from + (to - from) * pct / 100) }
}

class JobUi(val title: String, val indet: Boolean) {
    var label by mutableStateOf("Procesando, espere por favor...")
    var pct by mutableIntStateOf(0)
    var prog: Prog? = null
}

object Jobs {
    var current by mutableStateOf<JobUi?>(null)
    @Volatile var busy = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wl: PowerManager.WakeLock? = null

    fun <T> run(title: String, indet: Boolean = false, bg: String? = null, block: (Prog) -> T, onOk: (T) -> Unit) {
        if (busy) { Say.say("Hay otro proceso en curso. Espera a que termine."); return }
        busy = true
        val ui = JobUi(title, indet)
        val prog = Prog { l, p -> ui.label = "$l: $p por ciento"; ui.pct = p }
        ui.prog = prog
        current = ui
        Say.say(bg ?: title)
        try {
            val pm = App.ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "editormaster:job").also { it.acquire(2 * 3600 * 1000L) }
        } catch (e: Exception) { }
        scope.launch {
            var result: T? = null
            var err: Throwable? = null
            var cancelled = false
            try {
                result = withContext(Dispatchers.Default) { block(prog) }
            } catch (e: JobCancelled) { cancelled = true
            } catch (e: Throwable) { err = e }
            Work.cleanTmp()
            try { wl?.release() } catch (e: Exception) { }
            wl = null
            busy = false
            current = null
            if (cancelled) Say.say("Proceso cancelado")
            else if (err != null) {
                if (bg != null) Say.say("No se pudo completar la exportación")
                Dlg.msg("Error", err.message ?: err.toString())
            } else {
                if (bg == null) Say.say("Listo")
                try {
                    @Suppress("UNCHECKED_CAST")
                    onOk(result as T)
                } catch (e: Throwable) { Dlg.msg("Error", e.message ?: e.toString()) }
            }
        }
    }
}

sealed class Req
class FormatReq(val def: String, val cb: (String, String) -> Unit) : Req()
class TextReq(val title: String, val hint: String, val def: String, val cb: (String) -> Unit) : Req()
class MsgReq(val title: String, val text: String) : Req()
class DoneReq(val pub: Published, val note: String?) : Req()
class ConfirmReq(val text: String, val onDiscard: () -> Unit) : Req()

object Dlg {
    var req by mutableStateOf<Req?>(null)
    fun msg(t: String, x: String) { req = MsgReq(t, x); Say.say(t) }
    fun format(def: String, cb: (String, String) -> Unit) { req = FormatReq(def, cb); Say.say("Exportar como") }
    fun text(title: String, hint: String, def: String, cb: (String) -> Unit) { req = TextReq(title, hint, def, cb); Say.say(title) }
    fun done(p: Published, note: String? = null) { req = DoneReq(p, note); Say.say("Exportación terminada: ${p.name}") }
    fun confirm(text: String, onDiscard: () -> Unit) { req = ConfirmReq(text, onDiscard); Say.say("Cambios sin guardar") }
}

class Published(val name: String, val uri: Uri, val pathText: String)

object Output {
    const val DIR = "Editor Master"
    private fun legacyDir() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), DIR)

    fun unique(name: String, ext: String): String {
        var n = "$name.$ext"
        var k = 1
        while (exists(n)) { k++; n = "$name $k.$ext" }
        return n
    }

    private fun exists(display: String): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val c = App.ctx.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf(display, "Download/$DIR%"), null
            )
            c?.use { return it.count > 0 }
            return false
        }
        return File(legacyDir(), display).exists()
    }

    fun publish(src: File, display: String, mime: String): Published {
        val res = App.ctx.contentResolver
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, display)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$DIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = res.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: throw IOException("No se pudo crear el archivo en Descargas")
            try {
                res.openOutputStream(uri)!!.use { o -> src.inputStream().use { it.copyTo(o, 1 shl 16) } }
            } catch (e: Exception) { res.delete(uri, null, null); throw e }
            val cv2 = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            res.update(uri, cv2, null, null)
            src.delete()
            return Published(display, uri, "Descargas/$DIR/$display")
        }
        val dir = legacyDir()
        dir.mkdirs()
        val dst = File(dir, display)
        src.copyTo(dst, true)
        src.delete()
        MediaScannerConnection.scanFile(App.ctx, arrayOf(dst.path), null, null)
        return Published(display, Uri.fromFile(dst), dst.path)
    }
}
