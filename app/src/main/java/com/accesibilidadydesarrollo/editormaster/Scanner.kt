package com.accesibilidadydesarrollo.editormaster

import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

enum class Kind { AUDIO, VIDEO, IMAGE }

class Item(val uri: Uri, val name: String, val mod: Long, val size: Long, val folder: String, val dur: Long) {
    val lname: String = norm(name)
    val ext: String get() = name.substringAfterLast('.', "?").uppercase(Locale.ROOT)
}

fun sizeText(b: Long): String =
    if (b >= 1048576) String.format(Locale.US, "%.1f MB", b / 1048576.0) else "${maxOf(1L, b / 1024)} KB"

fun infoLine(i: Item): String {
    var t = i.ext
    if (i.dur > 0) t = "Duración ${fmt(i.dur)}, $t"
    if (i.size > 0) t += ", ${sizeText(i.size)}"
    return t
}

fun infoText(i: Item): String {
    var t = "Nombre: ${i.name}\nFormato: ${i.ext}"
    if (i.dur > 0) t += "\nDuración: ${fmt(i.dur)}"
    if (i.size > 0) t += "\nTamaño: ${sizeText(i.size)}"
    if (i.folder.isNotEmpty()) t += "\nCarpeta: ${i.folder}"
    return t
}

/**
 * Escaneo con MediaStore: una consulta al índice del sistema en un hilo de fondo.
 * No recorre carpetas ni abre archivos, así que no traba el teléfono.
 */
object Scanner {
    private val cache = HashMap<Kind, List<Item>>()
    fun cached(k: Kind): List<Item>? = cache[k]

    fun describeShared(uri: Uri): Item {
        val it = describe(uri)
        val mime = try { App.ctx.contentResolver.getType(uri).orEmpty() } catch (_: Exception) { "" }
        val kind = when {
            mime.startsWith("audio/") || it.ext in setOf("MP3", "WAV", "M4A", "AAC", "OGG", "FLAC") -> Kind.AUDIO
            mime.startsWith("video/") || it.ext in setOf("MP4", "M4V", "3GP", "MKV", "WEBM", "MOV") -> Kind.VIDEO
            else -> throw IllegalArgumentException("El tipo de archivo no es compatible")
        }
        if (kind == Kind.VIDEO && it.dur <= 0L) throw IllegalArgumentException("No se pudo leer la duración del video")
        return it
    }

    suspend fun scan(kind: Kind, force: Boolean = false): List<Item> {
        if (!force) cache[kind]?.let { return it }
        val list = withContext(Dispatchers.IO) { query(kind) }
        cache[kind] = list
        return list
    }

    @Suppress("DEPRECATION")
    private fun query(kind: Kind): List<Item> {
        val base = when (kind) {
            Kind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            Kind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            Kind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val proj = ArrayList<String>()
        proj.add(MediaStore.MediaColumns._ID)
        proj.add(MediaStore.MediaColumns.DISPLAY_NAME)
        proj.add(MediaStore.MediaColumns.SIZE)
        proj.add(MediaStore.MediaColumns.DATE_MODIFIED)
        proj.add(MediaStore.MediaColumns.DATA)
        if (kind != Kind.IMAGE) proj.add(MediaStore.MediaColumns.DURATION)
        val out = ArrayList<Item>()
        try {
            App.ctx.contentResolver.query(base, proj.toTypedArray(), null, null, null)?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val iMod = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val iData = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val iDur = if (kind != Kind.IMAGE) c.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION) else -1
                while (c.moveToNext()) {
                    val name = c.getString(iName) ?: continue
                    val data = c.getString(iData) ?: ""
                    if (data.contains("/WhatsApp Voice Notes/") || data.contains("/WhatsApp Business Voice Notes/")) continue
                    val folder = if (data.contains('/')) data.substringBeforeLast('/') else "Sin carpeta"
                    out.add(Item(android.content.ContentUris.withAppendedId(base, c.getLong(iId)), name,
                        c.getLong(iMod), c.getLong(iSize), folder, if (iDur >= 0) c.getLong(iDur) else 0L))
                }
            }
        } catch (e: Exception) { }
        return out
    }

    /** Describe un archivo elegido con el selector del sistema (SAF). */
    fun describe(uri: Uri): Item {
        var name = "archivo"
        var size = 0L
        try {
            App.ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = c.getString(n) ?: name
                    if (s >= 0) size = c.getLong(s)
                }
            }
        } catch (e: Exception) { }
        return Item(uri, name, System.currentTimeMillis() / 1000, size, "", VideoOps.meta(uri).first)
    }
}
