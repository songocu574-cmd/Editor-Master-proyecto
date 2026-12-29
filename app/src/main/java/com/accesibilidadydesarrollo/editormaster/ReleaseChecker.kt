package com.accesibilidadydesarrollo.editormaster

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseCheckResult(
    val updateAvailable: Boolean,
    val message: String,
    val url: String? = null,
    val releaseVersion: String? = null,
    val releaseNotes: String? = null,
    val releaseTag: String? = null,
    val newerReleases: List<ReleaseNotice> = emptyList()
)

data class ReleaseNotice(
    val tag: String,
    val version: String,
    val notes: String,
    val url: String
)

/** Reads public, non-draft GitHub Releases only. Never downloads or installs assets. */
object ReleaseChecker {
    private const val API = "https://api.github.com/repos/songocu574-cmd/Editor-Master-proyecto/releases?per_page=100"
    private const val RELEASES_PAGE = "https://github.com/songocu574-cmd/Editor-Master-proyecto/releases"

    fun check(installedVersion: String): ReleaseCheckResult {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Editor-Master-Android")
            }
            if (connection.responseCode !in 200..299)
                return ReleaseCheckResult(false, "GitHub respondió con un error (${connection.responseCode}). Intenta de nuevo más tarde.")
            val releases = JSONArray(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val published = (0 until releases.length()).map { releases.getJSONObject(it) }
                .filter { !it.optBoolean("draft", true) && !it.optBoolean("prerelease", true) }
            if (published.isEmpty()) return ReleaseCheckResult(
                false, "No hay lanzamientos oficiales publicados todavía. Cuando haya uno, aparecerá aquí. No se descargó ningún APK.", RELEASES_PAGE)
            fun tagOf(item: org.json.JSONObject) = item.optString("tag_name").ifBlank { item.optString("name") }
            val release = published.reduce { best, candidate ->
                if (compareVersions(tagOf(candidate), tagOf(best)) > 0) candidate else best
            }
            val remoteVersion = tagOf(release).ifBlank { "versión publicada" }
            val cleanRemote = remoteVersion.removePrefix("v").removePrefix("V")
            val cleanInstalled = installedVersion.removePrefix("v").removePrefix("V")
            val newerReleases = published
                .filter { compareVersions(tagOf(it).removePrefix("v").removePrefix("V"), cleanInstalled) > 0 }
                .sortedWith { a, b -> compareVersions(tagOf(a), tagOf(b)) }
                .map { item ->
                    val itemTag = tagOf(item).ifBlank { "release" }
                    val itemVersion = itemTag.ifBlank { "versión publicada" }
                    val itemNotes = item.optString("body").trim().ifBlank { "El lanzamiento no incluye notas de versión." }
                    val itemUrl = item.optString("html_url").takeIf { it.startsWith("https://github.com/") } ?: RELEASES_PAGE
                    ReleaseNotice(itemTag, itemVersion, itemNotes, itemUrl)
                }
            val hasUpdate = compareVersions(cleanRemote, cleanInstalled) > 0
            val notes = release.optString("body").trim().ifBlank { "El lanzamiento no incluye notas de versión." }
            val officialUrl = release.optString("html_url").takeIf { it.startsWith("https://github.com/") } ?: RELEASES_PAGE
            val message = if (hasUpdate) {
                "Nueva versión: $remoteVersion\nVersión instalada: $installedVersion\n\nNovedades:\n$notes\n\nAbre el lanzamiento oficial para revisar sus archivos y notas. La app no instala ni verifica APK automáticamente."
            } else {
                "Estás al día. Versión instalada: $installedVersion · lanzamiento más reciente: $remoteVersion.\n\nNovedades publicadas:\n$notes"
            }
            return ReleaseCheckResult(hasUpdate, message, officialUrl, remoteVersion, notes, release.optString("tag_name").ifBlank { remoteVersion }, newerReleases)
        } catch (e: Exception) {
            return ReleaseCheckResult(false, "No se pudo consultar GitHub (${e.localizedMessage ?: "sin conexión o tiempo agotado"}). Comprueba tu conexión y vuelve a intentarlo. No se instaló ni descargó nada.")
        } finally { connection?.disconnect() }
    }

    /** Numeric dot-separated comparison (1.10.0 > 1.9.9); ignores any suffix after the numbers. */
    private fun compareVersions(left: String, right: String): Int {
        val a = versionKey(left); val b = versionKey(right)
        for (i in 0 until maxOf(a.size, b.size)) {
            val cmp = a.getOrElse(i) { 0L }.compareTo(b.getOrElse(i) { 0L })
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun versionKey(value: String): List<Long> {
        val version = Regex("\\d+(?:\\.\\d+)*").find(value)?.value ?: "0"
        return version.split('.').map { it.toLongOrNull() ?: 0L }
    }
}
