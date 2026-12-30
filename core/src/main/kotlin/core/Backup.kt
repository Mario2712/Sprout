package at.sprout.core

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Alles in einer ZIP-Datei: Originale, Vorschauen und zuletzt die Einträge.
 * Fehlt der letzte Teil, wurde der Export abgebrochen und wird abgelehnt.
 */
object Backup {
    private const val STORE = "sprout.json"
    private const val MAX_STORE = 20L * 1024 * 1024
    private const val MAX_PREVIEW = 5L * 1024 * 1024
    private val NAME = Regex("(files|previews)/[A-Za-z0-9-]{1,64}")

    class Content(val store: Store, private val dir: File) {
        val files: List<Record> = visibleFiles(store)
        val entries: Int = store.records.values.count { r ->
            !r.deleted && r.type != Types.FILE && r.type != Types.SETTINGS && r.fields.values.any { it.t > 0 }
        }
        fun file(id: String) = File(dir, "files/$id")
        fun preview(id: String) = File(dir, "previews/$id")
    }

    private fun visibleFiles(s: Store) = s.records.values.filter { r ->
        !r.deleted && r[K.REMOVED] != "1" && Files.isValid(r) && s.records[r[K.PARENT]].let { it == null || !it.deleted }
    }

    /** Liefert die Zahl der Dateien, deren Original nicht mehr zu finden war. */
    fun write(out: OutputStream, store: Store, preview: (Record) -> File, original: (Record) -> File?): Int {
        val missing = mutableSetOf<String>()
        val files = visibleFiles(store)
        ZipOutputStream(out.buffered()).use { zip ->
            fun add(name: String, f: File) {
                zip.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
            // Fotos und PDFs sind schon komprimiert.
            zip.setLevel(1)
            for (r in files) {
                val f = original(r)
                if (f == null) { missing += r.id; continue }
                add("files/${r.id}", f)
                preview(r).takeIf { it.exists() }?.let { add("previews/${r.id}", it) }
            }
            // Dateien im Papierkorb bleiben weg, Löschmarken der Einträge nicht.
            val keep = files.map { it.id }.toSet() - missing
            zip.putNextEntry(ZipEntry(STORE))
            zip.write(StoreCodec.encode(store.copy(records = store.records.filterValues { it.type != Types.FILE || it.id in keep })).toByteArray())
            zip.closeEntry()
        }
        return missing.size
    }

    /** Entpackt nach [dir] und prüft alles, bevor sich irgendetwas ändert. */
    fun read(input: InputStream, dir: File): Content {
        dir.deleteRecursively()
        var text: String? = null
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var total = 0L
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == STORE) {
                        text = java.io.ByteArrayOutputStream().also { zip.copyLimited(it, MAX_STORE) }.toString("UTF-8")
                    } else if (NAME.matches(e.name)) {
                        val f = File(dir, e.name).also { it.parentFile.mkdirs() }
                        total += f.outputStream().use { zip.copyLimited(it, if (e.name.startsWith("files/")) Files.MAX_SIZE else MAX_PREVIEW) }
                        require(total <= 2 * Files.MAX_TOTAL) { "Die Datei ist zu groß." }
                    }
                }
            }
        } catch (e: java.util.zip.ZipException) {
            throw IllegalArgumentException("Die Datei ist beschädigt.", e)
        } catch (e: java.io.EOFException) {
            throw IllegalArgumentException("Die Datei ist unvollständig. Bitte neu exportieren.", e)
        }
        val store = try {
            StoreCodec.decode(requireNotNull(text) { "Das ist kein vollständiger Sprout-Export." })
        } catch (e: kotlinx.serialization.SerializationException) {
            throw IllegalArgumentException("Die Datei ist beschädigt.", e)
        }
        require(store.records.all { (id, r) -> id == r.id }) { "Die Datei ist beschädigt." }
        val content = Content(store, dir)
        for (r in content.files) {
            val f = content.file(r.id)
            require(f.exists()) { "Der Export ist unvollständig: „${r[K.TITLE]}“ fehlt." }
            val head = f.inputStream().use { i -> ByteArray(16).let { it.copyOf(i.read(it).coerceAtLeast(0)) } }
            require(FileKind.sniff(head) == FileKind.ofPath(r[K.PATH])) { "Die Datei „${r[K.TITLE]}“ im Export ist beschädigt." }
        }
        return content
    }

    private fun InputStream.copyLimited(out: OutputStream, max: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val k = read(buffer)
            if (k < 0) return n
            n += k
            require(n <= max) { "Die Datei ist zu groß." }
            out.write(buffer, 0, k)
        }
    }

    /** Legt die Dateien zum Hochladen bereit. Erst danach [merge] aufrufen, sonst gäbe es Einträge ohne Datei. */
    fun place(c: Content, current: Store, box: FileBox) {
        val new = c.files.filter { needed(it, current) }
        val size = Files.used(current.records) + new.filter { it.id !in current.records }.sumOf(Files::size)
        if (size > Files.MAX_TOTAL) throw IOException("Der Speicher von 1 GB reicht dafür nicht.")
        for (r in new) {
            c.file(r.id).copyTo(box.outbox(r.id).also { it.parentFile.mkdirs() }, overwrite = true)
            c.preview(r.id).takeIf { it.exists() }?.copyTo(box.preview(r.id).also { it.parentFile.mkdirs() }, overwrite = true)
        }
    }

    private fun needed(r: Record, current: Store) = current.records[r.id].let { it == null || !it.deleted && it[K.UPLOADED] != "1" }

    /** Je Feld gewinnt die jüngere Eingabe. Dateien gelten hier als noch nicht hochgeladen. */
    fun merge(current: Store, c: Content): Store = Merge.stores(
        current,
        c.store.copy(records = c.store.records.mapValues { (_, r) -> when (r.type) {
            Types.FILE -> r.copy(fields = r.fields - K.UPLOADED)
            Types.SETTINGS -> r.copy(fields = r.fields.filterKeys { !AutoBackup.isInternal(it) })
            else -> r
        } }),
    )
}
