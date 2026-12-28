package at.sprout.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.*
import at.sprout.core.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object Notify {
    private const val REMINDERS = "reminders"
    private const val PARTNER = "partner"
    private const val UPDATES = "updates"
    const val EXTRA_TARGET = "tab"

    fun createChannels(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(REMINDERS, "Termine und Fristen", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(PARTNER, "Änderungen des anderen Handys", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(UPDATES, "Neue App-Version", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    fun reminder(c: Context, r: Reminder) = show(c, REMINDERS, r.key, r.title, r.text, "Erinnerung")

    fun partner(c: Context, changed: List<Record>) {
        if (changed.isEmpty()) return
        val who = changed.mapNotNull { it.lastChange?.by }.map(::displayName).distinct().joinToString()
        val what = changed.map { it[K.TITLE] }.filter { it.isNotBlank() }.distinct()
        show(c, PARTNER, "partner", "$who hat etwas geändert", what.take(5).joinToString().ifEmpty { "Einstellungen" }, "Neue Änderungen")
    }

    fun hints(c: Context, new: List<Hint>) = show(c, REMINDERS, "hints", "Bitte prüfen: ${new.map { it.title }.distinct().take(2).joinToString()}",
        new.take(3).joinToString("\n") { it.text }, "Neuer Hinweis", Screen.CHECKS.name)

    fun update(c: Context, u: AppUpdate) =
        show(c, UPDATES, "update", "Neue Version ${u.versionName}", "Antippen, um sie zu installieren.", "Neue App-Version", Screen.SETTINGS.name)

    private fun show(c: Context, channel: String, tag: String, title: String, text: String, public: String, target: String? = null) {
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val intent = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_TARGET, target)
        val open = PendingIntent.getActivity(c, tag.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun base(t: String) = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(t).setContentIntent(open).setAutoCancel(true)
        val n = base(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(base(public).build())
            .build()
        c.getSystemService(NotificationManager::class.java).notify(tag, 1, n)
    }
}

fun displayName(by: String) = by.substringBefore('|').ifEmpty { "Jemand" }

/** Zeigt fällige Erinnerungen und stellt den Wecker auf die nächste. */
object ReminderScheduler {
    private const val MAX_LATE = 24L * 60 * 60 * 1000

    @Synchronized
    fun run(c: Context, now: Long = System.currentTimeMillis()) {
        SproutWidget.update(c)
        val repo = c.repo
        val all = Reminders.all(repo.store.value, repo.prefs.reminderPrefs).map { it to it.at.millis() }
        val last = repo.prefs.lastReminder
        if (last > 0) {
            all.filter { (_, at) -> at in (maxOf(last, now - MAX_LATE) + 1)..now }.forEach { Notify.reminder(c, it.first) }
        }
        repo.prefs.lastReminder = now
        hints(c, now)

        val alarm = c.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(c, 0, Intent(c, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = all.firstOrNull { it.second > now }
        if (next == null) alarm.cancel(pending)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.second, pending)
    }

    /** Meldet neue wichtige Hinweise einmal, nicht nachts und nicht, während die App offen ist. */
    private fun hints(c: Context, now: Long) {
        val repo = c.repo
        val prefs = repo.prefs.reminderPrefs
        val time = now.asLocal()
        if (Reminders.isQuiet(time.toLocalTime(), prefs)) return
        val items = Catalog.effective(repo.store.value)
        val open = Checks.open(items, Timeline.of(items[SETTINGS_ID]) ?: return, time.toLocalDate()).filter { it.severe }
        val known = repo.prefs.knownHints
        val new = open.filter { known != null && it.key !in known }
        if (new.isNotEmpty() && prefs.deadlines && !MainActivity.visible) Notify.hints(c, new)
        repo.prefs.knownHints = open.map { it.key }.toSet()
    }

    private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = ReminderScheduler.run(c)
}

object Work {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic(c: Context) = WorkManager.getInstance(c).run {
        enqueueUniquePeriodicWork(
            "sync", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(online).build(),
        )
        enqueueUniquePeriodicWork(
            "update", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(3, TimeUnit.HOURS).setConstraints(online).build(),
        )
        Unit
    }

    fun files(c: Context) {
        WorkManager.getInstance(c).enqueueUniqueWork(
            "files", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<FileWorker>().setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build(),
        )
    }

    fun syncSoon(c: Context, delaySeconds: Long = 5) {
        WorkManager.getInstance(c).enqueueUniqueWork(
            "sync-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build(),
        )
    }
}

/** Fotos und PDFs hochladen, Vorschauen holen, endgültig Gelöschtes entfernen. */
class FileWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result = try {
        applicationContext.repo.syncFiles { isStopped }
        Result.success()
    } catch (_: DropboxAuthException) {
        Result.failure()
    } catch (_: FolderMissingException) {
        Result.failure()
    } catch (_: Exception) {
        Result.retry()
    }
}

class SyncWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result = try {
        val changed = applicationContext.repo.sync()
        if (applicationContext.repo.prefs.flag(Prefs.PARTNER, true) && !MainActivity.visible) {
            Notify.partner(applicationContext, changed)
        }
        Result.success()
    } catch (_: DropboxAuthException) {
        Result.failure()
    } catch (_: FolderMissingException) {
        Result.failure()
    } catch (_: NewerDataException) {
        Result.failure()
    } catch (_: Exception) {
        Result.retry()
    }
}

class UpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result = try {
        // Auch ohne Änderung kann ein Zeitraum ablaufen.
        ReminderScheduler.run(applicationContext)
        val prefs = applicationContext.repo.prefs
        AppUpdater.check()?.takeIf { it.versionCode > prefs.notifiedUpdate }?.let {
            Notify.update(applicationContext, it)
            prefs.notifiedUpdate = it.versionCode
        }
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}

/** Netzwerk! Nur im Hintergrund aufrufen. */
object AppUpdater {
    fun check(): AppUpdate? {
        val json = open("https://api.github.com/repos/${BuildConfig.REPO}/releases?per_page=30").inputStream
            .use { it.readBytes().decodeToString() }
        return Updates.newest(json, BuildConfig.BUILD_TYPE, BuildConfig.VERSION_CODE.toLong(), BuildConfig.REPO)
    }

    /** Lädt die APK und liefert den Aufruf des Android-Installers. Dieser prüft die Signatur. */
    fun download(c: Context, u: AppUpdate): Intent {
        val dir = File(c.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val apk = File(dir, "sprout.apk")
        open(u.url).inputStream.use { i -> apk.outputStream().use { i.copyTo(it) } }
        val info = c.packageManager.getPackageArchiveInfo(apk.path, 0)
        check(info?.packageName == c.packageName && info.longVersionCode == u.versionCode) { "Die geladene Datei passt nicht zur App." }
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun open(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 60_000
        setRequestProperty("User-Agent", "Sprout-App")
    }
}

fun Long.asLocal(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())
