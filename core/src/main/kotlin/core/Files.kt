package at.sprout.core

import java.io.File
import java.time.LocalDate

enum class FileKind(val folder: String, val ext: String, val mime: String) {
    JPEG("Fotos", "jpg", "image/jpeg"),
    PNG("Fotos", "png", "image/png"),
    WEBP("Fotos", "webp", "image/webp"),
    HEIC("Fotos", "heic", "image/heic"),
    PDF("Dokumente", "pdf", "application/pdf");

    companion object {
        private val HEIF = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")

        /** Erkennt den Typ am Inhalt, nicht am Namen. null = nicht erlaubt, z. B. ein Video. */
        fun sniff(b: ByteArray): FileKind? {
            fun text(from: Int, n: Int) = if (b.size < from + n) "" else String(b, from, n, Charsets.ISO_8859_1)
            return when {
                text(0, 3) == "\u00ff\u00d8\u00ff" -> JPEG
                text(0, 4) == "\u0089PNG" -> PNG
                text(0, 4) == "RIFF" && text(8, 4) == "WEBP" -> WEBP
                text(4, 4) == "ftyp" && text(8, 4) in HEIF -> HEIC
                text(0, 5) == "%PDF-" -> PDF
                else -> null
            }
        }

        fun ofPath(path: String) = entries.firstOrNull { path.endsWith("." + it.ext) }
    }
}

/** Regeln für Fotos und PDFs. Eine Datei ist ein Eintrag vom Typ [Types.FILE], der auf seinen Haupteintrag zeigt. */
object Files {
    const val MAX_SIZE = 20L * 1024 * 1024
    const val MAX_PER_ENTRY = 10
    const val MAX_TOTAL = 1024L * 1024 * 1024
    private const val WARN_TOTAL = MAX_TOTAL * 8 / 10
    const val PREVIEWS = "Vorschau"

    private val ID = Regex("[A-Za-z0-9-]{1,64}")
    private val PATH = Regex("(Fotos|Dokumente)/[^/\\\\]{1,120}")

    /** Einträge kommen auch vom anderen Handy: nur Pfade benutzen, die die App selbst so vergeben hätte. */
    fun isValid(r: Record) = r.type == Types.FILE && ID.matches(r.id) && PATH.matches(r[K.PATH]) &&
        !r[K.PATH].substringAfter('/').startsWith(".") && FileKind.ofPath(r[K.PATH]) != null

    fun size(r: Record): Long = r[K.SIZE].toLongOrNull()?.coerceAtLeast(0) ?: 0

    fun of(records: Map<String, Record>, parent: String): List<Record> = records.values
        .filter { !it.deleted && isValid(it) && parent in parents(it) }.sortedBy { it.fields[K.PATH]?.t }

    /** Alle sichtbaren Dateien, neueste zuerst. */
    fun all(records: Map<String, Record>): List<Record> = records.values
        .filter { !it.deleted && isValid(it) && usedBy(records, it).isNotEmpty() }.sortedByDescending { it.fields[K.PATH]?.t }

    private const val LINK = "link:"
    fun isLink(key: String) = key.startsWith(LINK)

    /** Alle Einträge, bei denen die Datei hängt: zuerst der, bei dem sie hochgeladen wurde. Je Verknüpfung ein Feld, damit beide Handys gleichzeitig verknüpfen können. */
    fun parents(r: Record): List<String> =
        (listOf(r[K.PARENT]) + r.fields.filter { (k, f) -> isLink(k) && f.v == "1" }.keys.map { it.removePrefix(LINK) }).filter { it.isNotEmpty() }.distinct()

    fun usedBy(items: Map<String, Record>, r: Record): List<Record> = parents(r).mapNotNull { items[it] }.filter { !it.deleted }

    fun link(parent: String) = mapOf(LINK + parent to "1")

    /** Von einem Eintrag lösen. Die Datei selbst bleibt, [others] sind die übrigen Einträge. */
    fun unlink(r: Record, parent: String, others: List<String>): Map<String, String> = when {
        r[K.PARENT] != parent -> mapOf(LINK + parent to "")
        else -> mapOf(K.PARENT to others.first(), LINK + others.first() to "", LINK + parent to "")
    }

    /** Endgültig gelöscht ist mindestens ein Eintrag, und kein anderer braucht die Datei noch. */
    private fun abandoned(r: Record, records: Map<String, Record>, now: Long): Boolean {
        val all = parents(r)
        fun gone(id: String) = records[id]?.let { Merge.isPurged(it, now) } == true
        return all.any(::gone) && all.none { !gone(it) && (it in records || it in Catalog.base) }
    }

    /** Dateien, die gleich groß und vom gleichen Typ sind. Ob sie wirklich gleich sind, zeigt erst der Inhalt. */
    fun lookAlikes(records: Map<String, Record>): List<List<Record>> =
        all(records).filter { size(it) > 0 }.groupBy { size(it) to FileKind.ofPath(it[K.PATH]) }.values.filter { it.size > 1 }

    /** Aus gleichen Dateien wird eine: Die älteste bleibt und hängt danach bei allen Einträgen. */
    fun merge(same: List<Record>): Triple<Record, Map<String, String>, List<Record>> {
        val sorted = same.sortedWith(compareBy({ it.fields[K.PATH]?.t ?: 0 }, { it.id }))
        val keep = sorted.first()
        val rest = sorted.drop(1)
        val links = rest.flatMap(::parents).distinct().filter { it !in parents(keep) }.fold(emptyMap<String, String>()) { m, p -> m + link(p) }
        return Triple(keep, links, rest)
    }

    fun hash(f: File): String = f.inputStream().use { i ->
        val d = java.security.MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) { val n = i.read(buffer); if (n < 0) break; d.update(buffer, 0, n) }
        d.digest().joinToString("") { "%02x".format(it) }
    }

    /** Belegter Platz, auch durch den Papierkorb. */
    fun used(records: Map<String, Record>): Long =
        records.values.filter { it.type == Types.FILE && it[K.REMOVED] != "1" }.sumOf(::size)

    fun nearlyFull(records: Map<String, Record>) = used(records) >= WARN_TOTAL

    /** Grund, warum die Datei nicht dazukann, oder null. */
    fun refuse(records: Map<String, Record>, parent: String, kind: FileKind?, size: Long): String? = when {
        size > MAX_SIZE -> "Die Datei ist größer als 20 MB."
        size <= 0 -> "Die Datei ist leer."
        kind == null -> "Nur Fotos und PDFs sind möglich."
        of(records, parent).size >= MAX_PER_ENTRY -> "Mehr als $MAX_PER_ENTRY Dateien je Eintrag sind nicht möglich."
        used(records) + size > MAX_TOTAL -> "Der Speicher von 1 GB ist voll. Leert den Papierkorb in den Einstellungen, um Platz zu schaffen."
        else -> null
    }

    /** Lesbarer Name, damit man die Dateien auch direkt in der Dropbox findet. */
    fun path(id: String, title: String, kind: FileKind, day: LocalDate): String {
        val name = title.map { if (it.isISOControl() || it in "/\\:*?\"<>|") ' ' else it }.joinToString("")
            .split(' ').filter { it.isNotEmpty() }.joinToString(" ").take(60).trim(' ', '.').ifEmpty { "Datei" }
        return "${kind.folder}/$day $name ${id.take(8)}.${kind.ext}"
    }

    /** Dateien zu einem Eintrag, der nach einem Tag noch immer nicht gespeichert wurde, etwa weil die App beendet wurde. */
    fun orphans(items: Map<String, Record>, now: Long): List<Record> = items.values.filter { r ->
        !r.deleted && isValid(r) && parents(r).none { it in items } && now - (r.fields[K.PATH]?.t ?: now) > 24L * 60 * 60 * 1000
    }

    /** Platz, den Dateien im Papierkorb noch belegen, auch die gelöschter Einträge */
    fun inTrash(records: Map<String, Record>): Long = used(records) - all(records).sumOf(::size)

    /** Dateien, die selbst oder deren Eintrag endgültig gelöscht sind. */
    fun expired(records: Map<String, Record>, now: Long): List<Record> {
        fun gone(r: Record?) = r != null && Merge.isPurged(r, now)
        return records.values.filter { isValid(it) && it[K.REMOVED] != "1" && (gone(it) || abandoned(it, records, now)) }
    }
}

/** Ablage auf dem Handy: Vorschauen und wartende Uploads dauerhaft, geladene Originale nur im Cache. */
class FileBox(private val files: File, private val cache: File) {
    fun preview(id: String) = File(files, "previews/$id.jpg")
    fun outbox(id: String) = File(files, "outbox/$id")
    fun original(r: Record) = File(cache, "originals/${r[K.PATH].substringAfter('/')}")
}

/** Überträgt Dateien. Kann jederzeit abbrechen und macht beim nächsten Mal dort weiter. */
class FileSync(
    private val box: FileBox,
    private val dir: String,
    private val store: () -> Store,
    private val edit: (String, Map<String, String>) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val missing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun uploads() = store().records.values.filter { !it.deleted && Files.isValid(it) && it[K.UPLOADED] != "1" && box.outbox(it.id).exists() }
    private fun previews() = store().records.values
        .filter { !it.deleted && Files.isValid(it) && it[K.UPLOADED] == "1" && it.id !in missing && !box.preview(it.id).exists() }

    fun pending(): Boolean = uploads().isNotEmpty() || previews().isNotEmpty() || Files.expired(store().records, clock()).isNotEmpty()

    fun run(remote: BlobStore, stopped: () -> Boolean = { false }) {
        for (r in uploads()) {
            if (stopped()) return
            val file = box.outbox(r.id)
            val preview = box.preview(r.id)
            if (preview.exists()) remote.put(previewPath(r.id), preview)
            remote.put(path(r), file)
            edit(r.id, mapOf(K.UPLOADED to "1"))
            val cached = box.original(r).also { it.parentFile.mkdirs() }
            if (!file.renameTo(cached)) file.delete()
        }
        for (r in previews()) {
            if (stopped()) return
            if (!remote.get(previewPath(r.id), box.preview(r.id))) missing += r.id
        }
        for (r in Files.expired(store().records, clock())) {
            if (stopped()) return
            remote.delete(path(r))
            remote.delete(previewPath(r.id))
            edit(r.id, mapOf(K.DELETED to "1", K.REMOVED to "1"))
        }
        // Gilt auch für Dateien, die das andere Handy endgültig gelöscht hat
        store().records.values.filter { Files.isValid(it) && it[K.REMOVED] == "1" }.forEach {
            box.preview(it.id).delete(); box.outbox(it.id).delete(); box.original(it).delete()
        }
    }

    /** Original auf dem Handy, bei Bedarf aus der Dropbox geladen. null = nicht (mehr) vorhanden. */
    fun original(r: Record, remote: () -> BlobStore?): File? {
        val cached = box.original(r)
        if (cached.exists()) return cached
        val waiting = box.outbox(r.id)
        if (waiting.exists()) {
            // Kopie mit richtigem Namen, sonst erkennt die Anzeige-App den Typ nicht.
            cached.parentFile.mkdirs()
            return waiting.copyTo(cached, overwrite = true)
        }
        if (r[K.UPLOADED] != "1") return null
        return cached.takeIf { remote()?.get(path(r), it) == true }
    }

    private fun path(r: Record) = "$dir/${r[K.PATH]}"
    private fun previewPath(id: String) = "$dir/${Files.PREVIEWS}/$id.jpg"
}
