package at.sprout.core

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.*

private class FakeBlobs : BlobStore {
    val files = mutableMapOf<String, ByteArray>()
    var failAfter = Int.MAX_VALUE
    private fun step() { if (failAfter-- <= 0) throw IOException("Netz weg") }
    override fun put(path: String, file: File) { step(); files[path] = file.readBytes() }
    override fun get(path: String, target: File): Boolean {
        step()
        val b = files[path] ?: return false
        target.parentFile.mkdirs(); target.writeBytes(b)
        return true
    }
    override fun delete(path: String) { step(); files.remove(path) }
}

/** Ein Handy mit eigener Ablage; die Einträge werden wie beim echten Sync zusammengeführt. */
private class Phone(val name: String, val blobs: FakeBlobs) {
    private val dir = createTempDirectory("sprout").toFile().also { it.deleteOnExit() }
    var store = Store()
    var now = 1_000L
    val box = FileBox(File(dir, "files"), File(dir, "cache"))
    val sync = FileSync(box, "/Debug", { store }, { id, c -> edit(id, Types.FILE, c) }, { now })
    fun edit(id: String, type: String, c: Map<String, String>) { store = Merge.edit(store, id, type, c, ++now, name) }
    fun add(id: String, parent: String = "p", bytes: String = "original-$id") {
        box.preview(id).apply { parentFile.mkdirs(); writeText("klein-$id") }
        box.outbox(id).apply { parentFile.mkdirs(); writeText(bytes) }
        edit(id, Types.FILE, mapOf(K.PARENT to parent, K.TITLE to "Bild", K.SIZE to "${bytes.length}",
            K.PATH to Files.path(id, "Ultraschall 2", FileKind.JPEG, LocalDate.of(2030, 1, 2))))
    }
    fun meet(o: Phone) { Merge.purge(Merge.stores(store, o.store), maxOf(now, o.now)).let { store = it; o.store = it } }
}

class FilesTest {
    private val day = LocalDate.of(2030, 1, 2)
    private val blobs = FakeBlobs()
    private val a = Phone("A", blobs)
    private val b = Phone("B", blobs)
    private val month = Merge.TRASH_MILLIS + 1

    @Test fun `Typ wird am Inhalt erkannt, Videos und Anderes nicht`() {
        fun s(t: String) = FileKind.sniff(t.toByteArray(Charsets.ISO_8859_1))
        assertEquals(FileKind.JPEG, s("\u00ff\u00d8\u00ff\u00e0xx"))
        assertEquals(FileKind.PNG, s("\u0089PNG\r\n"))
        assertEquals(FileKind.WEBP, s("RIFF1234WEBP"))
        assertEquals(FileKind.HEIC, s("0000ftypheic"))
        assertEquals(FileKind.PDF, s("%PDF-1.7"))
        for (bad in listOf("", "x", "0000ftypisom", "0000ftypmp42", "RIFF1234AVI ", "GIF89a", "PK\u0003\u0004", "<html>")) assertNull(s(bad), bad)
    }

    @Test fun `Dateinamen sind lesbar und unschaedlich`() {
        assertEquals("Fotos/2030-01-02 Größe 3 4 12345678.jpg", Files.path("12345678-90", " Größe: 3/4 ", FileKind.JPEG, day))
        assertEquals("Dokumente/2030-01-02 Datei abc.pdf", Files.path("abc", "../..", FileKind.PDF, day))
        for (t in listOf("../../x", "..\\y", "a\nb", "x".repeat(500), "", "…", "👶 Baby")) {
            val r = Record("abc", Types.FILE, mapOf(K.PATH to Field(Files.path("abc", t, FileKind.JPEG, day), 1)))
            assertTrue(Files.isValid(r), r[K.PATH])
        }
        for (p in listOf("Fotos/../sprout.json", "../x.jpg", "sprout.json", "Fotos/a/b.jpg", "Fotos/.jpg", "Fotos/x.exe", "/Fotos/x.jpg", "")) {
            assertFalse(Files.isValid(Record("abc", Types.FILE, mapOf(K.PATH to Field(p, 1)))), p)
        }
        assertFalse(Files.isValid(Record("../x", Types.FILE, mapOf(K.PATH to Field("Fotos/x.jpg", 1)))))
    }

    @Test fun `Grenzen`() {
        fun no(size: Long, kind: FileKind? = FileKind.JPEG) = Files.refuse(a.store.records, "p", kind, size)
        assertNull(no(Files.MAX_SIZE))
        assertNotNull(no(Files.MAX_SIZE + 1)); assertNotNull(no(0)); assertNotNull(no(5, null))
        repeat(9) { a.add("f$it") }
        assertNull(no(5))
        a.add("f9")
        assertNotNull(no(5))
        assertNull(Files.refuse(a.store.records, "anderer", FileKind.PDF, 5))
        a.edit("f0", Types.FILE, mapOf(K.DELETED to "1"))
        assertNull(no(5))
        a.edit("f1", Types.FILE, mapOf(K.SIZE to "${Files.MAX_TOTAL * 8 / 10}"))
        assertTrue(Files.nearlyFull(a.store.records))
        a.edit("f0", Types.FILE, mapOf(K.SIZE to "${Files.MAX_TOTAL / 5}")) // auch der Papierkorb zählt
        assertNotNull(no(50))
        a.edit("f0", Types.FILE, mapOf(K.REMOVED to "1"))
        assertNull(no(50))
    }

    @Test fun `anderes Handy bekommt die Vorschau sofort und das Original auf Wunsch`() {
        a.edit("p", Types.NOTE, mapOf(K.TITLE to "Eintrag"))
        a.add("f1")
        assertTrue(a.sync.pending())
        a.sync.run(blobs)
        assertFalse(a.sync.pending())
        assertFalse(a.box.outbox("f1").exists())
        assertEquals(setOf("/Debug/Vorschau/f1.jpg", "/Debug/Fotos/2030-01-02 Ultraschall 2 f1.jpg"), blobs.files.keys)
        b.meet(a)
        assertEquals(listOf("f1"), Files.all(b.store.records).map { it.id })
        b.sync.run(blobs)
        assertEquals("klein-f1", b.box.preview("f1").readText())
        val r = b.store.records["f1"]!!
        assertFalse(b.box.original(r).exists())
        assertEquals("original-f1", b.sync.original(r) { blobs }!!.readText())
        assertEquals("original-f1", b.sync.original(r) { fail("liegt schon am Handy") }!!.readText())
    }

    @Test fun `Abbruch an jeder Stelle verliert nichts`() {
        for (n in 0..3) {
            val blobs = FakeBlobs(); val p = Phone("A", blobs)
            p.add("f1"); p.add("f2")
            blobs.failAfter = n
            assertFailsWith<IOException> { p.sync.run(blobs) }
            assertTrue(p.sync.pending(), "$n")
            blobs.failAfter = Int.MAX_VALUE
            p.sync.run(blobs)
            assertEquals(4, blobs.files.size, "$n")
            assertFalse(p.sync.pending(), "$n")
        }
    }

    @Test fun `ohne Dropbox bleibt das Original nutzbar`() {
        a.add("f1")
        assertEquals("original-f1", a.sync.original(a.store.records["f1"]!!) { null }!!.readText())
        assertTrue(a.box.outbox("f1").exists())
        b.meet(a)
        assertNull(b.sync.original(b.store.records["f1"]!!) { null })
        assertFalse(b.sync.pending(), "noch nicht hochgeladen: nichts zu laden")
    }

    @Test fun `endgueltig geloescht erst nach 30 Tagen, dann ueberall`() {
        a.add("f1"); a.add("f2"); a.sync.run(blobs); b.meet(a); b.sync.run(blobs)
        a.edit("f1", Types.FILE, mapOf(K.DELETED to "1"))
        a.now += 1000; a.sync.run(blobs)
        assertEquals(4, blobs.files.size)
        a.edit("f1", Types.FILE, mapOf(K.DELETED to ""))
        a.now += month; a.sync.run(blobs)
        assertEquals(4, blobs.files.size, "wiederhergestellt")
        a.edit("f1", Types.FILE, mapOf(K.DELETED to "1"))
        a.now += month; b.now = a.now
        b.meet(a) // leert den Eintrag, der Pfad muss bleiben
        assertTrue(b.sync.pending())
        b.sync.run(blobs)
        assertEquals(setOf("/Debug/Vorschau/f2.jpg", "/Debug/Fotos/2030-01-02 Ultraschall 2 f2.jpg"), blobs.files.keys)
        assertFalse(b.box.preview("f1").exists())
        a.meet(b)
        assertFalse(a.sync.pending())
        a.sync.run(blobs)
        assertFalse(a.box.preview("f1").exists()); assertTrue(a.box.preview("f2").exists())
    }

    @Test fun `geloeschter Eintrag nimmt seine Dateien mit`() {
        a.edit("p", Types.NOTE, mapOf(K.TITLE to "Eintrag")); a.add("f1"); a.add("x", parent = "exam:us2"); a.sync.run(blobs)
        a.edit("p", Types.NOTE, mapOf(K.DELETED to "1"))
        assertTrue(Files.all(a.store.records).none { it.id == "f1" })
        a.sync.run(blobs); assertEquals(4, blobs.files.size)
        a.now += month
        a.store = Merge.purge(a.store, a.now)
        a.sync.run(blobs)
        assertEquals(2, blobs.files.size)
        assertFalse(a.sync.pending())
    }

    @Test fun `eine Datei bei mehreren Eintraegen`() {
        for (id in listOf("p", "q")) a.edit(id, Types.NOTE, mapOf(K.TITLE to id)); a.add("f1")
        // Beide Handys verknüpfen gleichzeitig: nichts geht verloren
        a.sync.run(blobs); a.meet(b)
        a.edit("f1", Types.FILE, Files.link("q")); b.edit("f1", Types.FILE, Files.link("shop:4-0")); a.meet(b)
        fun file() = a.store.records["f1"]!!
        assertEquals(listOf("p", "q", "shop:4-0"), Files.parents(file()).sorted())
        for (id in listOf("p", "q", "shop:4-0")) assertEquals(listOf("f1"), Files.of(a.store.records, id).map { it.id })
        val items = Catalog.effective(a.store)
        assertEquals(1, Files.all(items).size); assertEquals(Files.size(file()), Files.used(a.store.records))
        assertEquals(listOf("f1"), Search.find(items, "Bild").map { it.id }); assertTrue(Search.find(items, "1").none { it.id == "f1" })
        // Beim ersten Eintrag entfernen: Ein anderer übernimmt
        a.edit("f1", Types.FILE, Files.unlink(file(), "p", listOf("q", "shop:4-0")))
        assertEquals(listOf("q", "shop:4-0"), Files.parents(file()))
        a.edit("f1", Types.FILE, Files.unlink(file(), "shop:4-0", listOf("q"))); assertEquals(listOf("q"), Files.parents(file()))
        a.edit("f1", Types.FILE, Files.link("shop:4-0"))
        // Ein Eintrag endgültig weg: Die Datei bleibt, solange ein anderer sie braucht
        a.edit("q", Types.NOTE, mapOf(K.DELETED to "1")); a.edit("q", Types.NOTE, mapOf(K.PURGED to "1")); a.sync.run(blobs)
        assertEquals(2, blobs.files.size); assertEquals(1, Files.all(Catalog.effective(a.store)).size)
        a.edit("shop:4-0", Types.SHOPPING, mapOf(K.DELETED to "1")); a.edit("shop:4-0", Types.SHOPPING, mapOf(K.PURGED to "1")); a.sync.run(blobs)
        assertTrue(blobs.files.isEmpty())
        // Entwurf ohne gespeicherten Eintrag wird beim Abgleich nicht gelöscht
        a.add("f2", "entwurf"); a.sync.run(blobs); a.sync.run(blobs); assertEquals(2, blobs.files.size)
    }

    @Test fun `gleiche Dateien zusammenfuehren`() {
        for (id in listOf("p", "q", "r")) a.edit(id, Types.NOTE, mapOf(K.TITLE to id))
        a.add("f1", "p", "gleich"); a.add("f2", "q", "gleich"); a.add("f3", "r", "gleich"); a.add("f4", "r", "anders-lang")
        val alike = Files.lookAlikes(a.store.records)
        assertEquals(listOf(setOf("f1", "f2", "f3")), alike.map { g -> g.map { it.id }.toSet() })
        val (keep, links, rest) = Files.merge(alike.single().shuffled())
        assertEquals("f1", keep.id); assertEquals(setOf("f2", "f3"), rest.map { it.id }.toSet())
        a.edit("f1", Types.FILE, links)
        assertEquals(listOf("p", "q", "r"), Files.parents(a.store.records["f1"]!!).sorted())
        assertEquals(Files.hash(a.box.outbox("f1")), Files.hash(a.box.outbox("f2"))); assertNotEquals(Files.hash(a.box.outbox("f1")), Files.hash(a.box.outbox("f4")))
    }

    @Test fun `Papierkorb leeren gibt den Platz sofort frei`() {
        a.edit("p", Types.NOTE, mapOf(K.TITLE to "Notiz")); a.add("f1"); a.add("f2"); a.sync.run(blobs); a.meet(b); b.sync.run(blobs)
        assertEquals(0, Files.inTrash(a.store.records))
        a.edit("f1", Types.FILE, mapOf(K.DELETED to "1"))
        assertEquals(Files.size(a.store.records["f1"]!!), Files.inTrash(a.store.records))
        a.sync.run(blobs); assertEquals(4, blobs.files.size) // noch im Papierkorb
        a.edit("f1", Types.FILE, mapOf(K.PURGED to "1")); a.sync.run(blobs)
        assertEquals(2, blobs.files.size); assertEquals(0, Files.inTrash(a.store.records))
        // Ganzer Eintrag: die Datei geht mit, auch das andere Handy räumt auf und nichts kommt zurück
        a.edit("p", Types.NOTE, mapOf(K.DELETED to "1")); a.edit("p", Types.NOTE, mapOf(K.PURGED to "1")); a.sync.run(blobs); a.meet(b); b.sync.run(blobs)
        assertTrue(blobs.files.isEmpty()); assertFalse(b.box.preview("f2").exists())
        assertEquals("", b.store.records["p"]!![K.TITLE]); assertTrue(b.store.records["p"]!!.deleted)
        // Wiederhergestellt und später erneut gelöscht: wieder normaler Papierkorb
        val again = Merge.edit(Merge.edit(b.store, "p", Types.NOTE, mapOf(K.DELETED to "", K.TITLE to "Neu"), 5_000, "B"), "p", Types.NOTE, mapOf(K.DELETED to "1"), 6_000, "B")
        assertFalse(Merge.isPurged(again.records["p"]!!, 6_001)); assertEquals("Neu", Merge.purge(again, 6_001).records["p"]!![K.TITLE])
    }

    @Test fun `Hinweis ans andere Handy erst, wenn die Datei da ist`() {
        a.add("f1", "exam:us1"); a.add("f2", "noch-nicht-gespeichert")
        assertTrue(Merge.changedByOthers(Store(), a.store, "B").isEmpty())
        a.sync.run(blobs)
        assertEquals(listOf("f1"), Merge.changedByOthers(Store(), a.store, "B").map { it.id })
        a.edit("f1", Types.FILE, mapOf(K.REMOVED to "1"))
        assertTrue(Merge.changedByOthers(Store(), a.store, "B").isEmpty())
    }

    @Test fun `Dropbox-Client laedt Dateien hoch, herunter und loescht sie`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val stored = mutableMapOf<String, ByteArray>(); var folder = false; var fail = false
        fun p(s: String) = Regex("\"path\":\"([^\"]*)\"").find(s)!!.groupValues[1]
        server.createContext("/") { x ->
            val body = x.requestBody.readBytes()
            val arg = x.requestHeaders.getFirst("Dropbox-API-Arg").orEmpty()
            fun reply(code: Int, b: ByteArray) { x.sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong()); x.responseBody.use { it.write(b) } }
            val none = """{"error_summary":"path/not_found/"}""".toByteArray()
            when (x.requestURI.path) {
                "/oauth2/token" -> reply(200, """{"access_token":"t"}""".toByteArray())
                "/2/files/get_metadata" -> if (folder) reply(200, """{".tag":"folder"}""".toByteArray()) else reply(409, none)
                "/2/files/upload" -> if (fail) reply(409, """{"error_summary":"path/insufficient_space/"}""".toByteArray()) else { stored[p(arg)] = body; reply(200, "{}".toByteArray()) }
                "/2/files/download" -> stored[p(arg)]?.let { reply(200, it) } ?: reply(409, none)
                "/2/files/delete_v2" -> if (stored.remove(p(body.decodeToString())) != null) reply(200, "{}".toByteArray())
                    else reply(409, """{"error_summary":"path_lookup/not_found/"}""".toByteArray())
            }
        }
        server.start()
        val dir = createTempDirectory("sprout").toFile()
        try {
            val h = "http://127.0.0.1:${server.address.port}"
            val c = DropboxClient("k", "r", "/Baby", h, h)
            val big = File(dir, "gross").apply { writeBytes(ByteArray(3_000_000) { (it % 251).toByte() }) }
            assertFailsWith<FolderMissingException> { c.put("/Debug/a.jpg", big) }
            folder = true
            c.put("/Debug/a.jpg", big)
            assertContentEquals(big.readBytes(), stored["/Baby/Debug/a.jpg"])
            val target = File(dir, "neu/b.jpg")
            assertTrue(c.get("/Debug/a.jpg", target))
            assertContentEquals(big.readBytes(), target.readBytes())
            assertFalse(c.get("/Debug/fehlt.jpg", File(dir, "fehlt")))
            assertFalse(File(dir, "fehlt").exists())
            fail = true
            assertFailsWith<DropboxFullException> { c.put("/Debug/c.jpg", big) }
            c.delete("/Debug/a.jpg"); c.delete("/Debug/a.jpg")
            assertTrue(stored.isEmpty())
        } finally {
            server.stop(0); dir.deleteRecursively()
        }
    }
}
