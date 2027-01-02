package at.sprout.app

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.core.content.edit
import at.sprout.core.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.KeyStore
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SproutApp : Application() {
    val repo by lazy { Repo(this) }

    override fun onCreate() {
        super.onCreate()
        Notify.createChannels(this)
        Work.schedulePeriodic(this)
    }
}

val Context.repo: Repo get() = (applicationContext as SproutApp).repo

/** Einzige Quelle für Daten und Einstellungen auf diesem Handy. */
class Repo(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "sprout.json"))
    private val lock = Any()
    private val syncLock = Any()
    private val _store = MutableStateFlow(load())
    val store: StateFlow<Store> = _store

    /** Meldung zum letzten Sync, leer wenn alles passt. */
    val syncError = MutableStateFlow(if (Prefs(context).loginOutdated) "Die Dropbox-Verbindung wurde umgestellt. Bitte in den Einstellungen einmal neu anmelden." else "")
    val fileError = MutableStateFlow("")
    val prefs = Prefs(context)

    val box = FileBox(context.filesDir, context.cacheDir)
    private val fileLock = Any()
    private val fileSync = FileSync(box, REMOTE_DIR, { store.value }, { id, changes -> edit(id, Types.FILE, changes); flush() })

    /** Zählt hoch, wenn neue Vorschauen auf dem Handy liegen. */
    val filesRevision = MutableStateFlow(0)

    private fun dropbox() = prefs.refreshToken?.let { DropboxClient(BuildConfig.DROPBOX_APP_KEY, it) }

    private fun load(): Store =
        if (file.baseFile.exists()) StoreCodec.decode(file.readFully().decodeToString()) else Store()

    /** Meldung, wenn sich nichts auf dem Handy speichern lässt, z. B. bei vollem Speicher. */
    val diskError = MutableStateFlow("")

    /** Schreiben, Erinnerungen und Widget: nacheinander im Hintergrund, damit beim Antippen nichts wartet. */
    private val background = Executors.newSingleThreadExecutor()
    private val scheduled = AtomicBoolean()

    /** Gilt sofort im Speicher; auf die Platte kommt immer der neueste Stand, mehrere Änderungen in einem Schritt. */
    private fun change(f: (Store) -> Store): Store {
        val new = synchronized(lock) {
            val new = f(_store.value)
            if (new == _store.value) return new
            _store.value = new
            new
        }
        if (scheduled.compareAndSet(false, true)) background.execute {
            scheduled.set(false)
            write(_store.value)
            ReminderScheduler.run(context)
        }
        return new
    }

    private fun write(store: Store) {
        var out: java.io.FileOutputStream? = null
        try {
            out = file.startWrite()
            out.write(StoreCodec.encode(store).toByteArray())
            file.finishWrite(out)
            diskError.value = ""
        } catch (e: java.io.IOException) {
            out?.let(file::failWrite)
            diskError.value = "Änderungen lassen sich nicht auf dem Handy speichern. Ist der Speicher voll?"
        }
    }

    /** Wartet, bis alles auf der Platte ist: bevor die App in den Hintergrund geht und bevor Dateien verschoben werden. */
    fun flush() {
        try {
            background.submit {}.get(10, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            // Der Schreibvorgang läuft weiter.
        }
    }

    class Undo(val text: String, val run: () -> Unit)
    val undo = MutableSharedFlow<Undo>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Wie [edit], bietet danach aber kurz „Rückgängig“ an. */
    fun editWithUndo(r: Record, changes: Map<String, String>, text: String) {
        val before = changes.keys.associateWith { r[it] }
        edit(r.id, r.type, changes)
        undo.tryEmit(Undo(text) { edit(r.id, r.type, before) })
    }

    fun edit(id: String, type: String, changes: Map<String, String>) {
        change { Merge.edit(it, id, type, changes, System.currentTimeMillis(), prefs.author) }
        if (prefs.refreshToken != null) Work.syncSoon(context)
    }

    private fun items() = Catalog.effective(store.value)

    /** Die Datei nur von diesem Eintrag lösen. false = kein anderer verwendet sie, es hat sich nichts geändert. */
    fun detach(r: Record, parent: String): Boolean {
        val others = Files.usedBy(items(), r).map { it.id }.filter { it != parent }
        if (others.isEmpty()) return false
        edit(r.id, Types.FILE, Files.unlink(r, parent, others))
        return true
    }

    /** Bereits vorhandene Datei mit demselben Inhalt, soweit das ohne Netz feststellbar ist. */
    fun sameFile(hash: String, size: Long, kind: FileKind): Record? = Files.all(items()).firstOrNull { r ->
        Files.size(r) == size && FileKind.ofPath(r[K.PATH]) == kind &&
            (r[K.HASH].ifEmpty { listOf(box.original(r), box.outbox(r.id)).firstOrNull { it.exists() }?.let(Files::hash).orEmpty() }) == hash
    }

    /** Netzwerk! Vergleicht gleich große Dateien am Inhalt und führt echte Doppelte zusammen. Liefert, wie viele wegfielen. */
    fun mergeDuplicates(): Int {
        var removed = 0
        for (group in Files.lookAlikes(items())) {
            val hashes = group.mapNotNull { r -> (r[K.HASH].ifEmpty { original(r)?.let(Files::hash).orEmpty() }).takeIf { it.isNotEmpty() }?.let { r to it } }
            for ((hash, same) in hashes.groupBy({ it.second }, { it.first })) {
                if (same.size < 2) continue
                val (keep, links, rest) = Files.merge(same)
                // Erst verknüpfen, dann löschen: So ist die Datei nie ohne Eintrag.
                edit(keep.id, Types.FILE, links + (K.HASH to hash))
                purge(rest)
                removed += rest.size
            }
        }
        return removed
    }

    /** Endgültig löschen, ohne die 30 Tage abzuwarten. Dateien verschwinden beim nächsten Abgleich auch aus der Dropbox. */
    fun purge(chosen: List<Record>) {
        if (chosen.isEmpty()) return
        // Die Dateien eines Eintrags gehen mit, außer ein anderer Eintrag verwendet sie noch.
        val ids = chosen.map { it.id }.toSet()
        val records = chosen + items().let { items ->
            val now = System.currentTimeMillis()
            items.values.filter { f ->
                f.type == Types.FILE && f.id !in ids && Files.parents(f).let { p -> p.any { it in ids } && p.none { it !in ids && items[it]?.let { e -> !Merge.isPurged(e, now) } == true } }
            }
        }
        val connected = prefs.refreshToken != null
        change { store ->
            val now = maxOf(System.currentTimeMillis(), records.maxOf { it.fields[K.DELETED]?.t ?: 0 })
            Merge.purge(records.fold(store) { s, r ->
                val deleted = Merge.edit(s, r.id, r.type, mapOf(K.DELETED to "1"), now, prefs.author)
                val mark = maxOf(now, deleted.records.getValue(r.id).fields[K.DELETED]?.t ?: now)
                // Ohne Dropbox gibt es nichts mehr abzuwarten, der Platz ist gleich frei.
                val local = if (r.type == Types.FILE && !connected) mapOf(K.REMOVED to "1") else emptyMap()
                Merge.edit(deleted, r.id, r.type, mapOf(K.PURGED to "1") + local, mark, prefs.author)
            }, now)
        }
        if (connected) Work.syncSoon(context)
        else records.filter { it.type == Types.FILE && Files.isValid(it) }.forEach { box.preview(it.id).delete(); box.outbox(it.id).delete(); box.original(it).delete() }
    }

    /** Räumt Dateien weg, deren Eintrag nie gespeichert wurde. */
    fun cleanUp() = Files.orphans(Catalog.effective(store.value), System.currentTimeMillis()).let(::purge)

    /** Der neue Eintrag übernimmt die Dateien, der alte kommt in den Papierkorb. */
    fun replace(old: String, new: String) {
        val r = store.value.records[old]?.takeIf { !it.deleted } ?: return
        Files.of(store.value.records, old).forEach { f -> edit(f.id, Types.FILE, Files.link(new)); edit(f.id, Types.FILE, Files.unlink(f, old, listOf(new) + Files.parents(f).filter { it != old })) }
        edit(old, r.type, mapOf(K.DELETED to "1"))
    }

    fun import(items: List<Import.Item>) {
        change { Import.apply(it, items, System.currentTimeMillis(), prefs.author) }
        if (prefs.refreshToken != null) Work.syncSoon(context)
    }

    /** Netzwerk, falls Originale erst geladen werden müssen! Liefert die Zahl der nicht mehr auffindbaren Dateien. */
    fun export(out: java.io.OutputStream): Int = synchronized(fileLock) {
        val before = File(context.cacheDir, "originals").list().orEmpty().toSet()
        try {
            Backup.write(out, store.value, { box.preview(it.id) }, ::original)
        } finally {
            // Nur für den Export Geladenes braucht keinen Platz mehr.
            File(context.cacheDir, "originals").listFiles().orEmpty().filter { it.name !in before }.forEach { it.delete() }
        }
    }

    fun readBackup(input: java.io.InputStream): Backup.Content = Backup.read(input, File(context.cacheDir, "backup"))

    fun discardBackup() { File(context.cacheDir, "backup").deleteRecursively() }

    fun importBackup(c: Backup.Content) {
        synchronized(fileLock) {
            Backup.place(c, store.value, box)
            change { Backup.merge(it, c) }
        }
        discardBackup()
        filesRevision.value++
        flush()
        if (prefs.refreshToken != null) Work.syncSoon(context)
    }

    /** Netzwerk! Nur im Hintergrund aufrufen. Liefert Änderungen der anderen Person. */
    fun sync(): List<Record> = synchronized(syncLock) {
        val client = dropbox() ?: return emptyList()
        try {
            val before = _store.value
            val merged = Sync(client, REMOTE_FILE, LEGACY_FILE).run(before)
            // Inzwischen kann hier weitergetippt worden sein, daher nochmals zusammenführen.
            val after = change { Merge.stores(it, merged) }
            flush()
            // Erster Abgleich nach dem Verbinden: Dort gibt es vielleicht noch gar keine Sicherung.
            val first = prefs.lastSync == 0L
            prefs.lastSync = System.currentTimeMillis()
            syncError.value = ""
            if (fileSync.pending()) Work.files(context)
            runCatching { backUp(client, after, first) } // klappt sonst beim nächsten Abgleich
            Merge.changedByOthers(before, after, prefs.author)
        } catch (e: Exception) {
            syncError.value = when (e) {
                is DropboxAuthException, is NewerDataException, is FolderMissingException -> e.message.orEmpty()
                else -> "Noch nicht synchronisiert. Wird automatisch wiederholt."
            }
            throw e
        }
    }

    private fun backUp(client: DropboxClient, store: Store, first: Boolean) {
        val today = LocalDate.now()
        if (!AutoBackup.due(store, today) && !(first && Timeline.of(store.records[SETTINGS_ID]) != null)) return
        val slot = AutoBackup.nextSlot(store)
        val tmp = File.createTempFile("sicherung", null, context.cacheDir)
        try {
            tmp.writeText(AutoBackup.encode(store, today))
            client.put(AutoBackup.path(REMOTE_DIR, slot), tmp)
        } finally {
            tmp.delete()
        }
        // Das andere Handy sieht das Datum und sichert diese Woche nicht noch einmal.
        edit(SETTINGS_ID, Types.SETTINGS, mapOf(AutoBackup.DATE to "$today", AutoBackup.SLOT to "$slot"))
    }

    /** Netzwerk! Vorhandene Sicherungen, neueste zuerst. Unlesbare werden übersprungen. */
    fun backups(): List<AutoBackup.Snapshot> {
        val client = dropbox() ?: return emptyList()
        val tmp = File.createTempFile("sicherung", null, context.cacheDir)
        try {
            return (0 until AutoBackup.SLOTS).mapNotNull { slot ->
                if (client.get(AutoBackup.path(REMOTE_DIR, slot), tmp)) runCatching { AutoBackup.decode(tmp.readText()) }.getOrNull() else null
            }.sortedByDescending { it.date }
        } finally {
            tmp.delete()
        }
    }

    fun restore(old: AutoBackup.Snapshot) {
        change { AutoBackup.restore(it, old.store, System.currentTimeMillis(), prefs.author) }
        filesRevision.value++
        if (prefs.refreshToken != null) Work.syncSoon(context)
    }

    /** Netzwerk! Eigene Sperre, damit große Fotos den Abgleich der Einträge nicht aufhalten. */
    fun syncFiles(stopped: () -> Boolean): Unit = synchronized(fileLock) {
        val client = dropbox() ?: return
        try {
            fileSync.run(client, stopped)
            fileError.value = ""
        } catch (e: DropboxFullException) {
            fileError.value = e.message.orEmpty()
            throw e
        } finally {
            filesRevision.value++
        }
    }

    /** Netzwerk, falls das Original noch nicht auf dem Handy ist. */
    fun original(r: Record): File? = fileSync.original(r, ::dropbox)

    /** Netzwerk! Löscht den Zugang immer lokal und widerruft ihn, wenn möglich, auch bei Dropbox. */
    fun disconnect() = synchronized(syncLock) {
        val token = prefs.refreshToken ?: return@synchronized
        prefs.refreshToken = null
        prefs.lastSync = 0
        syncError.value = ""
        try {
            DropboxClient(BuildConfig.DROPBOX_APP_KEY, token).revoke()
        } catch (_: DropboxAuthException) {
            // war schon ungültig
        } catch (e: java.io.IOException) {
            throw java.io.IOException("Auf diesem Handy getrennt, aber Dropbox war nicht erreichbar. Bitte die App auf dropbox.com unter den verbundenen Apps trennen.", e)
        }
    }

    private companion object {
        // Eigener Unterordner, damit Tests nie die echten Daten berühren. Dropbox legt ihn beim ersten Hochladen an.
        val REMOTE_DIR = if (BuildConfig.DEBUG) "/Debug" else "/Release"
        val REMOTE_FILE = "$REMOTE_DIR/sprout.json"

        // Bis 0.7.0 lagen die Testdaten direkt im eingestellten Ordner.
        val LEGACY_FILE = if (BuildConfig.DEBUG) "/sprout-debug.json" else null
    }
}

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("sprout", Context.MODE_PRIVATE)

    private val deviceId: String
        get() = p.getString("device", null) ?: UUID.randomUUID().toString().take(8).also { id -> p.edit { putString("device", id) } }

    var myName: String
        get() = p.getString("name", "").orEmpty()
        set(v) = p.edit { putString("name", v.replace("|", "").trim()) }

    /** Name plus Geräte-ID, damit gleiche Namen auf zwei Handys unterscheidbar bleiben. */
    val author: String get() = "$myName|$deviceId"

    /** Ein Zugang gilt nur für die Dropbox-App, mit der er entstanden ist. Hat die App einen neuen Key, zählt der alte nicht mehr. */
    val loginOutdated: Boolean get() = p.contains("token") && p.getString("tokenKey", null) != BuildConfig.DROPBOX_APP_KEY

    var refreshToken: String?
        get() = if (loginOutdated) null else p.getString("token", null)?.let { runCatching { Crypto.decrypt(it) }.getOrNull() }
        // Sofort auf die Platte: Geht der Zugang verloren, muss das Handy neu verbunden werden.
        set(v) = p.edit(commit = true) {
            remove("lastSync")
            remove("folder") // bis 0.29.0: Ordner in der ganzen Dropbox
            if (v == null) { remove("token"); remove("tokenKey") }
            else { putString("token", Crypto.encrypt(v)); putString("tokenKey", BuildConfig.DROPBOX_APP_KEY) }
        }

    var lastSync: Long
        get() = p.getLong("lastSync", 0)
        set(v) = p.edit { putLong("lastSync", v) }

    var lastReminder: Long
        get() = p.getLong("lastReminder", 0)
        set(v) = p.edit { putLong("lastReminder", v) }

    var notifiedUpdate: Long
        get() = p.getLong("notifiedUpdate", 0)
        set(v) = p.edit { putLong("notifiedUpdate", v) }

    /** Schon gemeldete Hinweise; null = noch nie geprüft */
    var knownHints: Set<String>?
        get() = p.getStringSet("knownHints", null)
        set(v) = p.edit { putStringSet("knownHints", v) }

    fun flag(key: String, default: Boolean) = p.getBoolean(key, default)
    fun setFlag(key: String, v: Boolean) = p.edit { putBoolean(key, v) }

    fun time(key: String, default: String): LocalTime = LocalTime.parse(p.getString(key, default))
    fun setTime(key: String, v: String) = p.edit { putString(key, v) }

    val reminderPrefs
        get() = ReminderPrefs(
            appointments = flag(APPOINTMENTS, true),
            deadlines = flag(DEADLINES, true),
            quietFrom = time(QUIET_FROM, "21:00"),
            quietTo = time(QUIET_TO, "08:00"),
        )

    companion object {
        const val APPOINTMENTS = "remindAppointments"
        const val DEADLINES = "remindDeadlines"
        const val PARTNER = "notifyPartner"
        const val LIGHT = "lightTheme"
        const val MINE = "onlyMine"
        const val QUIET_FROM = "quietFrom"
        const val QUIET_TO = "quietTo"
    }
}

/** Verschlüsselt den Dropbox-Zugang mit einem Schlüssel, der das Handy nicht verlassen kann. */
private object Crypto {
    private const val ALIAS = "dropbox"
    private const val IV = 12

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    fun encrypt(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(s: String): String {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, IV))
        return c.doFinal(b, IV, b.size - IV).decodeToString()
    }
}
