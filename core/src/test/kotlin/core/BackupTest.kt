package at.sprout.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class BackupTest {
    private val tmp = createTempDirectory("backup").toFile()
    private fun box(n: String) = FileBox(File(tmp, "$n/files"), File(tmp, "$n/cache"))
    private val jpeg = byteArrayOf(-1, -40, -1, 1, 2, 3)
    private fun Store.e(id: String, type: String, t: Long, vararg f: Pair<String, String>) = Merge.edit(this, id, type, mapOf(*f), t, "A")
    private fun Store.file(id: String, parent: String, b: FileBox): Store {
        b.preview(id).apply { parentFile.mkdirs(); writeText("klein-$id") }
        b.original(Record(id, Types.FILE, mapOf(K.PATH to Field("Fotos/$id.jpg", 1)))).apply { parentFile.mkdirs(); writeBytes(jpeg) }
        return e(id, Types.FILE, 5, K.PARENT to parent, K.TITLE to "Bild $id", K.SIZE to "6", K.PATH to "Fotos/$id.jpg", K.UPLOADED to "1")
    }
    private val old = box("debug")
    private val store = Store().e(SETTINGS_ID, Types.SETTINGS, 1, K.EDD to "2031-03-01").e("n", Types.NOTE, 2, K.TITLE to "Notiz")
        .e("shop:0-0", Types.SHOPPING, 3, K.DELETED to "1").e("weg", Types.NOTE, 3, K.TITLE to "Weg", K.DELETED to "1")
        .file("f1", "n", old).file("f2", "exam:su1", old).file("f3", "weg", old)

    private fun zip(s: Store = store, original: (Record) -> File? = { old.original(it).takeIf(File::exists) }): Pair<ByteArray, Int> {
        val out = ByteArrayOutputStream()
        val missing = Backup.write(out, s, { old.preview(it.id) }, original)
        return out.toByteArray() to missing
    }
    private fun read(b: ByteArray) = Backup.read(ByteArrayInputStream(b), File(tmp, "in"))

    @Test fun `alles kommt in der neuen App an und wird dort hochgeladen`() {
        val (bytes, missing) = zip()
        assertEquals(0, missing)
        val c = read(bytes)
        assertEquals(listOf("f1", "f2"), c.files.map { it.id }); assertEquals(1, c.entries)
        val new = box("release")
        Backup.place(c, Store(), new)
        var s = Backup.merge(Store(), c)
        assertEquals("2031-03-01", s.records[SETTINGS_ID]!![K.EDD])
        assertTrue(Catalog.effective(s)["shop:0-0"]!!.deleted) // gelöschte Vorgaben kommen nicht zurück
        assertEquals("", s.records["f1"]!![K.UPLOADED])
        val sent = mutableMapOf<String, Int>()
        val remote = object : BlobStore {
            override fun put(path: String, file: File) { sent[path] = file.length().toInt() }
            override fun get(path: String, target: File) = false
            override fun delete(path: String) = Unit
        }
        FileSync(new, "/Release", { s }, { id, f -> s = Merge.edit(s, id, Types.FILE, f, 9, "A") }).run(remote)
        assertEquals(setOf("/Release/Fotos/f1.jpg", "/Release/Vorschau/f1.jpg", "/Release/Fotos/f2.jpg", "/Release/Vorschau/f2.jpg"), sent.keys)
        assertEquals("1", s.records["f1"]!![K.UPLOADED])
        // Nochmals importieren ändert nichts und lädt nichts neu
        Backup.place(c, s, new)
        assertFalse(new.outbox("f1").exists())
        assertEquals(s, Backup.merge(s, c))
    }

    @Test fun `Wochensicherung ist faellig und wechselt die Dateien`() {
        val day = LocalDate.of(2031, 1, 5)
        assertFalse(AutoBackup.due(Store(), day)) // nie einen leeren Stand sichern
        var s = Store().e(SETTINGS_ID, Types.SETTINGS, 1, K.EDD to "2031-03-01")
        val slots = (0..5).map { i ->
            val d = day.plusDays(i * 7L)
            assertTrue(AutoBackup.due(s, d))
            val slot = AutoBackup.nextSlot(s)
            s = s.e(SETTINGS_ID, Types.SETTINGS, 10L + i, AutoBackup.DATE to "$d", AutoBackup.SLOT to "$slot")
            assertFalse(AutoBackup.due(s, d.plusDays(6)))
            slot
        }
        assertEquals(listOf(0, 1, 2, 3, 0, 1), slots)
        assertTrue(AutoBackup.due(s, day)) // Datum liegt in der Zukunft
        assertTrue(Merge.changedByOthers(Store().e(SETTINGS_ID, Types.SETTINGS, 1, K.EDD to "2031-03-01"), s, "B").isEmpty())
        assertEquals("", Backup.merge(Store(), Backup.read(ByteArrayInputStream(zip(s).first), File(tmp, "in"))).records[SETTINGS_ID]!![AutoBackup.DATE])
    }

    @Test fun `frueherer Stand kommt zurueck, Neues bleibt`() {
        val old = AutoBackup.decode(AutoBackup.encode(store, LocalDate.of(2031, 1, 5)))
        assertEquals(1, old.entries)
        val now = store.e("n", Types.NOTE, 50, K.TITLE to "Verpfuscht", K.NOTE to "neu").e("shop:0-1", Types.SHOPPING, 50, K.DELETED to "1").e("shop:0-1", Types.SHOPPING, 50, K.TITLE to "x")
            .e("spaeter", Types.NOTE, 50, K.TITLE to "Später").e("f1", Types.FILE, 50, K.DELETED to "1").e("f2", Types.FILE, 50, K.DELETED to "1", K.REMOVED to "1").e("weg", Types.NOTE, 50, K.DELETED to "")
        assertEquals(1, AutoBackup.differences(now, old.store))
        val r = AutoBackup.restore(now, old.store, 60, "B")
        assertEquals(listOf("Notiz", "", "Später"), listOf(r.records["n"]!![K.TITLE], r.records["n"]!![K.NOTE], r.records["spaeter"]!![K.TITLE]))
        assertFalse(r.records["f1"]!!.deleted); assertTrue(r.records["f2"]!!.deleted); assertFalse(r.records["weg"]!!.deleted)
        // Gewinnt auch gegen das andere Handy und ist danach stabil
        assertEquals("Notiz", Merge.stores(now, r).records["n"]!![K.TITLE])
        assertEquals(0, AutoBackup.differences(r, old.store))
        // Geänderte Vorgabe fällt auf die Vorgabe zurück, nicht auf leer
        val before = Store().e("shop:0-1", Types.SHOPPING, 1, K.PRICE to "5")
        val back = AutoBackup.restore(before.e("shop:0-1", Types.SHOPPING, 5, K.TITLE to "Falsch"), before, 9, "B")
        assertEquals(Catalog.base["shop:0-1"]!![K.TITLE], Catalog.effective(back)["shop:0-1"]!![K.TITLE])
        // Leeres Handy: alles wieder da
        assertEquals(store.records.keys - setOf("shop:0-0", "weg"), AutoBackup.restore(Store(), old.store, 9, "B").records.keys)
        assertFailsWith<Exception> { AutoBackup.decode("{kaputt") }
    }

    @Test fun `neuere Eingaben bleiben`() {
        val c = read(zip().first)
        val current = Store().e("n", Types.NOTE, 9, K.TITLE to "Neuer").e("eigen", Types.NOTE, 1, K.TITLE to "Eigen")
        val s = Backup.merge(current, c)
        assertEquals("Neuer", s.records["n"]!![K.TITLE]); assertEquals("Eigen", s.records["eigen"]!![K.TITLE])
    }

    @Test fun `fehlende Originale werden gezaehlt und ausgelassen`() {
        val (bytes, missing) = zip { if (it.id == "f1") null else old.original(it) }
        assertEquals(1, missing)
        assertEquals(listOf("f2"), read(bytes).files.map { it.id })
    }

    @Test fun `beschaedigte und fremde Dateien werden abgelehnt`() {
        val good = zip().first
        for (n in listOf(good.size / 3, good.size / 2)) assertFailsWith<IllegalArgumentException> { read(good.copyOf(n)) }
        assertFailsWith<IllegalArgumentException> { read("kein zip".toByteArray()) }
        fun made(vararg e: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z -> e.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        }.toByteArray()
        assertFailsWith<IllegalArgumentException> { read(made("anderes.txt" to jpeg)) }
        assertFailsWith<IllegalArgumentException> { read(made("sprout.json" to "{kaputt".toByteArray())) }
        val json = StoreCodec.encode(store).toByteArray()
        assertFailsWith<IllegalArgumentException> { read(made("sprout.json" to json)) } // Dateien fehlen
        assertFailsWith<IllegalArgumentException> { read(made("files/f1" to "Video".toByteArray(), "files/f2" to jpeg, "sprout.json" to json)) }
        // Pfade nach außen werden nie geschrieben
        read(made("files/../../boese" to jpeg, "files/f1" to jpeg, "files/f2" to jpeg, "sprout.json" to json))
        assertTrue(tmp.walk().none { it.name == "boese" })
        assertFailsWith<NewerDataException> { read(made("sprout.json" to StoreCodec.encode(store.copy(version = 99)).toByteArray())) }
    }
}
