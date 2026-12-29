package com.accesibilidadydesarrollo.editormaster

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Schedules best-effort release polling; Android controls the exact execution time. */
object UpdateNotificationSchedule {
    private const val UNIQUE_WORK = "editor_master_release_check"
    private const val IMMEDIATE_WORK = "editor_master_release_check_now"

    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ReleaseNotificationWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<ReleaseNotificationWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}

class ReleaseNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            ensureReleaseChannel(applicationContext)
            val installedVersion = try {
                if (Build.VERSION.SDK_INT >= 33) {
                    applicationContext.packageManager.getPackageInfo(
                        applicationContext.packageName,
                        PackageManager.PackageInfoFlags.of(0)
                    ).versionName
                } else {
                    @Suppress("DEPRECATION")
                    applicationContext.packageManager.getPackageInfo(applicationContext.packageName, 0).versionName
                }
            } catch (_: Exception) { null } ?: "0.0.0"

            val checked = ReleaseChecker.check(installedVersion)
            val releases = checked.newerReleases
            if (releases.isEmpty()) return@withContext Result.success()
            val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val notifiedTags = prefs.getStringSet(KEY_NOTIFIED_TAGS, emptySet()).orEmpty().toMutableSet()
            val pendingReleases = releases.filter { it.tag !in notifiedTags }
            if (pendingReleases.isEmpty()) return@withContext Result.success()

            // On Android 13+ permission is runtime-controlled. Leave all tags unmarked so a
            // later permitted run can notify rather than falsely recording notifications.
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    applicationContext, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) return@withContext Result.success()
            val notificationManager = NotificationManagerCompat.from(applicationContext)
            if (!notificationManager.areNotificationsEnabled()) return@withContext Result.success()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = (applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .getNotificationChannel(CHANNEL_ID)
                if (channel == null || channel.importance == NotificationManager.IMPORTANCE_NONE) return@withContext Result.success()
            }

            for (release in pendingReleases) {
                val releaseUrl = release.url.takeIf { it.startsWith("https://github.com/") }
                    ?: "https://github.com/songocu574-cmd/Editor-Master-proyecto/releases"
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pendingIntent = PendingIntent.getActivity(
                    applicationContext, release.tag.hashCode(), viewIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notes = release.notes.ifBlank { "El lanzamiento no incluye notas de versión." }
                val cleanNotes = notes.replace(Regex("[`*_>#\\[\\]()]"), " ")
                    .replace(Regex("\\s+"), " ").trim()
                val shortNotes = cleanNotes.take(180).let { if (cleanNotes.length > 180) "$it…" else it }
                val expanded = "Versión ${release.version} disponible.\n\nNovedades:\n$notes\n\nToca para abrir el lanzamiento oficial en GitHub. La app no descarga ni instala APK automáticamente."
                val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("Nueva versión de Editor Master · ${release.version}")
                    .setContentText(shortNotes.ifBlank { "Abre el lanzamiento para ver sus novedades." })
                    .setStyle(NotificationCompat.BigTextStyle().bigText(expanded.take(4000)))
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build()
                try {
                    notificationManager.notify(release.tag.hashCode(), notification)
                    notifiedTags.add(release.tag)
                    prefs.edit().putStringSet(KEY_NOTIFIED_TAGS, notifiedTags.toSet()).apply()
                } catch (_: SecurityException) {
                    // Permission may change between checking and posting; unposted tag remains pending.
                    break
                }
            }
            Result.success()
        } catch (_: Exception) {
            // WorkManager retries unexpected errors using its backoff policy.
            Result.retry()
        }
    }

    companion object {
        const val CHANNEL_ID = "release_updates"
        private const val PREFS = "EditorMasterAjustes"
        private const val KEY_NOTIFIED_TAGS = "versiones_avisadas"
    }
}

fun ensureReleaseChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            ReleaseNotificationWorker.CHANNEL_ID,
            "Actualizaciones de Editor Master",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos cuando se publique una nueva versión estable en GitHub."
        }
        manager.createNotificationChannel(channel)
    }
}
