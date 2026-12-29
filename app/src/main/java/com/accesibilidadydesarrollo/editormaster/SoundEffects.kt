package com.accesibilidadydesarrollo.editormaster

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.zip.ZipInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.Normalizer

class SoundCue(
    val key: String,
    val name: String,
    val category: String,
    val url: String,
    var positionMs: Long = 0L,
    var volume: Double = 100.0
)

class SoundEntry(val name: String, val category: String, val url: String) {
    val key: String = sha256(url)
}

object SoundLibrary {
    data class Category(val name: String, val effects: List<SoundEntry>)
    @Volatile private var cached: List<Category>? = null

    fun categories(): List<Category> {
        cached?.let { return it }
        val json = App.ctx.assets.open("catalog.zip").use { asset ->
            ZipInputStream(asset).use { zip ->
                check(zip.nextEntry != null) { "El catálogo de efectos está vacío." }
                zip.bufferedReader().use { it.readText() }
            }
        }
        val root = JSONObject(json)
        val arr = root.getJSONArray("categories")
        val list = ArrayList<Category>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val ea = c.getJSONArray("effects")
            val entries = ArrayList<SoundEntry>(ea.length())
            for (j in 0 until ea.length()) {
                val e = ea.getJSONObject(j)
                entries.add(SoundEntry(e.getString("name"), c.getString("name"), e.getString("url")))
            }
            list.add(Category(c.getString("name"), entries))
        }
        val bundled = ZipInputStream(App.ctx.assets.open("sound_effects.zip")).use { zip ->
            buildList {
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory && entry.name.substringAfterLast('.', "").lowercase() in setOf("mp3", "wav", "m4a", "ogg", "aac", "flac")) {
                        val name = entry.name.substringAfterLast('/')
                        add(SoundEntry(name, "Incluidos en la aplicación", "bundled://$name"))
                    }
                    zip.closeEntry()
                }
            }
        }.sortedBy { norm(it.name) }
        // Agrupa los sonidos incluidos por su nombre; no mueve ni altera el ZIP original.
        fun localCategory(name: String): String {
            val n = norm(name)
            return when {
                n.contains("camera") || n.contains("camara") -> "Cámara"
                n.contains("clic") || n.contains("click") || n.contains("teclado") -> "Clics y teclado"
                n.contains("dinero") || n.contains("registradora") -> "Dinero"
                n.contains("notificacion") || n.contains("notification") || n.contains("ding") || n.startsWith("din_") -> "Notificaciones"
                n.contains("whoosh") || n.contains("swish") || n.contains("transicion") -> "Transiciones"
                n.contains("expresion") -> "Expresiones"
                n.contains("comico") -> "Cómicos"
                n.contains("aplausos") || n.contains("coro") || n.contains("arpa") -> "Musicales y aplausos"
                n.contains("pop") || n.contains("burbuja") -> "Pop y burbujas"
                n.contains("reloj") -> "Reloj"
                else -> "Otros efectos"
            }
        }
        bundled.groupBy { localCategory(it.name) }.toSortedMap().forEach { (name, entries) ->
            list.add(0, Category("Incluidos · $name", entries))
        }
        return list.also { cached = it }
    }

    fun defaultCategoryIndex(cats: List<Category>): Int {
        val bundled = cats.indexOfFirst { it.name.startsWith("Incluidos · ") }
        if (bundled >= 0) return bundled
        val i = cats.indexOfFirst { it.name == "36-WHOOSH" }
        return if (i >= 0) i else 0
    }

    fun isFavorite(key: String): Boolean = App.ctx.getSharedPreferences("sound_effect_favorites", 0).getBoolean(key, false)
    fun setFavorite(key: String, value: Boolean) {
        App.ctx.getSharedPreferences("sound_effect_favorites", 0).edit().putBoolean(key, value).apply()
    }

    fun cachedFile(entry: SoundEntry): File? {
        val f = File(App.ctx.cacheDir, "sound_effects/${entry.key}.${extension(entry.name)}")
        return f.takeIf { it.isFile && f.length() > 0 }
    }

    fun getFileBlocking(entry: SoundEntry): File = kotlinx.coroutines.runBlocking(Dispatchers.IO) { getFile(entry) }

    suspend fun getFile(entry: SoundEntry): File = withContext(Dispatchers.IO) {
        cachedFile(entry)?.let { return@withContext it }
        val dir = File(App.ctx.cacheDir, "sound_effects")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("No se pudo preparar la caché de efectos.")
        val part = File(dir, "${entry.key}.download")
        if (entry.url.startsWith("bundled://")) {
            try {
                val wantedName = entry.url.removePrefix("bundled://")
                val wanted = "Audio Library sources/" + wantedName
                fun assetKey(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFD)
                    .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9.]"), "")
                var found = false
                ZipInputStream(App.ctx.assets.open("sound_effects.zip")).use { zip ->
                    while (true) {
                        val z = zip.nextEntry ?: break
                        if (z.name == wanted || assetKey(z.name.substringAfterLast('/')) == assetKey(wantedName)) {
                            part.outputStream().buffered(65536).use { output -> zip.copyTo(output, 65536) }
                            found = true
                            break
                        }
                        zip.closeEntry()
                    }
                }
                if (!found) throw IllegalStateException("No se encontró el recurso incluido ${entry.name}.")
                if (part.length() < 32 || !sniff(part)) throw IllegalStateException("El recurso incluido ${entry.name} no parece un audio compatible.")
                val final = File(dir, "${entry.key}.${extension(entry.name)}")
                if (!part.renameTo(final)) { part.copyTo(final, overwrite = true); part.delete() }
                return@withContext final
            } catch (e: Exception) { part.delete(); throw e }
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(entry.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000; readTimeout = 30000; instanceFollowRedirects = true
                setRequestProperty("User-Agent", "EditorMaster/1.0 (Android)")
            }
            conn.connect()
            if (conn.responseCode !in 200..299) throw IllegalStateException("Google Drive respondió HTTP ${conn.responseCode} al descargar ${entry.name}.")
            val type = conn.contentType.orEmpty().lowercase()
            if (type.contains("text/html") || type.contains("text/plain")) throw IllegalStateException("El enlace de ${entry.name} no entregó el audio. Puede requerir acceso o confirmación de Google Drive.")
            conn.inputStream.use { input -> part.outputStream().buffered(65536).use { output -> input.copyTo(output, 65536) } }
            if (!part.isFile || part.length() < 32 || !sniff(part)) throw IllegalStateException("La descarga de ${entry.name} no parece un audio compatible.")
            val final = File(dir, "${entry.key}.${extension(entry.name)}")
            if (!part.renameTo(final)) { part.copyTo(final, overwrite = true); part.delete() }
            final
        } catch (e: Exception) { part.delete(); throw e }
        finally { conn?.disconnect() }
    }

    private fun sniff(file: File): Boolean {
        val b = ByteArray(16)
        val n = file.inputStream().use { it.read(b) }
        if (n < 4) return false
        val s = String(b, 0, n, Charsets.ISO_8859_1)
        val mp3Frame = n > 1 && b[0] == 0xFF.toByte() && (b[1].toInt() and 0xE0) == 0xE0
        val mp4Box = n >= 8 && String(b, 4, 4, Charsets.ISO_8859_1) in setOf("ftyp", "moov", "mdat", "wide", "free")
        return s.startsWith("ID3") || s.startsWith("RIFF") || s.startsWith("OggS") || s.startsWith("fLaC") ||
            s.startsWith("\u001aE\u00df\u00a3") || mp3Frame || mp4Box
    }

    private fun extension(name: String) = name.substringAfterLast('.', "mp3").lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "mp3" }
}

private fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

object SoundEffectRender {
    fun render(input: Uri, isVideo: Boolean, cues: List<SoundCue>, ext: String, name: String, prog: Prog): Published {
        require(cues.isNotEmpty()) { "Agrega al menos un efecto de sonido a la línea de tiempo." }
        val videoMeta = if (isVideo) VideoOps.meta(input) else null
        val durationMs = videoMeta?.first ?: 0L
        val rotation = videoMeta?.second ?: 0
        if (isVideo && durationMs <= 0) throw IllegalStateException("No se pudo leer la duración del video.")
        val base = if (isVideo) Ops.videoAudio(input, durationMs, prog, "Analizando el audio del video")
            else Codec.decode(input, Work.tmp("sfx_base.pcm"), prog, "Analizando el audio seleccionado")
        val master = Dsp.fit(Dsp.toStereo(base, prog), base.rate, 2, prog, "Preparando pista estéreo")
        if (master.frames < 1) throw IllegalStateException("El archivo no tiene audio procesable.")
        val tracks = ArrayList<Dsp.MixTrack>()
        tracks.add(Dsp.MixTrack(master, 1.0, 0L))
        for ((i, cue) in cues.sortedBy { it.positionMs }.withIndex()) {
            prog.check()
            val file = SoundLibrary.getFileBlocking(SoundEntry(cue.name, cue.category, cue.url))
            val decodedFx = Codec.decode(Uri.fromFile(file), Work.tmp("sfx_$i.pcm"), prog, "Preparando efecto ${i + 1} de ${cues.size}")
            var fx = Dsp.fit(Dsp.toStereo(decodedFx, prog), master.rate, 2, prog, "Sincronizando efecto ${i + 1}")
            val delay = cue.positionMs.coerceAtLeast(0L) * master.rate / 1000
            if (delay >= master.frames && isVideo) continue
            if (isVideo) fx = Dsp.truncate(fx, (master.frames - delay).coerceAtLeast(0L) * 4, Work.tmp("sfx_cut_$i.pcm"), prog)
            if (fx.frames > 0) tracks.add(Dsp.MixTrack(fx, cue.volume.coerceIn(0.0, 300.0) / 100.0, delay))
        }
        val mixed = Dsp.mix(tracks, Work.tmp("sfx_mix.pcm"), prog)
        return if (isVideo) {
            val safe = Dsp.truncate(mixed, durationMs * master.rate / 1000 * 4, Work.tmp("sfx_video_duration.pcm"), prog)
            val aac = Work.tmp("sfx_video_audio.m4a")
            Codec.m4a(safe, aac, prog, "Renderizando la pista del video")
            val out = Work.tmp("sfx_video.mp4")
            VideoOps.remux(input, aac, out, rotation, prog)
            Ops.publishVideo(out, name)
        } else Ops.exportPcm(mixed, ext, name, prog)
    }

    fun preview(input: Uri, isVideo: Boolean, cues: List<SoundCue>, windowStartMs: Long, prog: Prog): File {
        require(cues.isNotEmpty()) { "Agrega al menos un efecto para escuchar la mezcla." }
        val rangeStart = windowStartMs.coerceAtLeast(0L)
        val rangeLen = if (isVideo) {
            val duration = VideoOps.meta(input).first
            if (duration <= 0) throw IllegalStateException("No se pudo leer la duración del video.")
            minOf(12000L, (duration - rangeStart).coerceAtLeast(0L))
        } else 12000L
        if (rangeLen <= 0) throw IllegalStateException("La posición está fuera de la duración del archivo.")
        val base = if (isVideo) {
            try { Codec.decode(input, Work.tmp("sfx_preview_base.pcm"), prog, "Preparando el audio del video", rangeStart, rangeLen) }
            catch (e: IllegalStateException) {
                if (e.message?.contains("pista de audio") != true) throw e
                Dsp.silence(rangeLen, Work.tmp("sfx_preview_silence.pcm"))
            }
        } else Codec.decode(input, Work.tmp("sfx_preview_base.pcm"), prog, "Preparando la vista previa", rangeStart, rangeLen)
        val decodedMaster = Dsp.fit(Dsp.toStereo(base, prog), base.rate, 2, prog, "Preparando pista estéreo")
        val master = Dsp.slice(decodedMaster, 0, rangeLen, Work.tmp("sfx_preview_window.pcm"), prog)
        val tracks = ArrayList<Dsp.MixTrack>()
        tracks.add(Dsp.MixTrack(master, 1.0, 0L))
        for ((i, cue) in cues.sortedBy { it.positionMs }.withIndex()) {
            prog.check()
            val relMs = cue.positionMs - rangeStart
            if (relMs < 0 || relMs >= rangeLen) continue
            val file = SoundLibrary.getFileBlocking(SoundEntry(cue.name, cue.category, cue.url))
            val decodedFx = Codec.decode(Uri.fromFile(file), Work.tmp("sfx_preview_$i.pcm"), prog, "Preparando efectos ${i + 1}")
            var fx = Dsp.fit(Dsp.toStereo(decodedFx, prog), master.rate, 2, prog, "Sincronizando efectos")
            val cueStart = (cue.positionMs - rangeStart).coerceAtLeast(0L)
            val remaining = (rangeLen - cueStart).coerceAtLeast(0L)
            fx = Dsp.truncate(fx, remaining * master.rate / 1000 * 4, Work.tmp("sfx_preview_cut_$i.pcm"), prog)
            if (fx.frames > 0) tracks.add(Dsp.MixTrack(fx, cue.volume.coerceIn(0.0, 300.0) / 100.0, cueStart * master.rate / 1000))
        }
        val mixed = Dsp.mix(tracks, Work.tmp("sfx_preview_mix.pcm"), prog)
        val preview = Work.preview("sound_effects_preview.wav")
        Codec.wav(mixed, preview, prog, "Preparando la mezcla para escuchar")
        return preview
    }
}
