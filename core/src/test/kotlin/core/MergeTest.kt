package at.sprout.core

import kotlin.random.Random
import kotlin.test.*

class MergeTest {
    private val day = 24L * 60 * 60 * 1000
    private fun Store.e(id: String, now: Long, by: String, vararg c: Pair<String, String>) =
        Merge.edit(this, id, Types.SHOPPING, c.toMap(), now, by)

    @Test fun `verschiedene Felder bleiben beide erhalten`() {
        val s = Store().e("x", 1, "A", K.TITLE to "Bett", K.PRICE to "100")
        val m = Merge.stores(s.e("x", 5, "A", K.PRICE to "90"), s.e("x", 4, "B", K.ASSIGNEE to "B"))
        assertEquals("90", m.records["x"]!![K.PRICE])
        assertEquals("B", m.records["x"]!![K.ASSIGNEE])
    }

    @Test fun `beim selben Feld gewinnt die spaetere Aenderung`() {
        val s = Store().e("x", 1, "A", K.TITLE to "alt")
        val m = Merge.stores(s.e("x", 9, "B", K.TITLE to "neu"), s.e("x", 5, "A", K.TITLE to "mittel"))
        assertEquals("neu", m.records["x"]!![K.TITLE])
    }

    @Test fun `Reihenfolge ist egal`() {
        val r = Random(1)
        repeat(300) {
            val s = List(3) {
                var x = Store()
                repeat(6) {
                    x = x.e("r${r.nextInt(3)}", r.nextLong(1, 6), "AB"[r.nextInt(2)].toString(),
                        "f${r.nextInt(3)}" to "${r.nextInt(4)}")
                }
                x
            }
            assertEquals(Merge.stores(s[0], s[1]), Merge.stores(s[1], s[0]))
            assertEquals(Merge.stores(Merge.stores(s[0], s[1]), s[2]), Merge.stores(s[0], Merge.stores(s[1], s[2])))
            assertEquals(Merge.stores(s[0], s[0]), Merge.stores(s[0], Store()))
        }
    }

    @Test fun `eigene Aenderung gewinnt auch wenn die Uhr nachgeht`() {
        val s = Store().e("x", 1000, "B", K.TITLE to "B").e("x", 10, "A", K.TITLE to "A")
        assertEquals("A", s.records["x"]!![K.TITLE])
        assertTrue(s.records["x"]!!.fields[K.TITLE]!!.t > 1000)
    }

    @Test fun `unveraenderte Felder werden nicht geschrieben`() {
        val s = Store().e("x", 1, "A", K.TITLE to "Bett", K.PRICE to "1").e("x", 2, "B", K.TITLE to "Bett", K.PRICE to "2")
        assertEquals("A", s.records["x"]!!.fields[K.TITLE]!!.by)
        assertEquals("B", s.records["x"]!!.fields[K.PRICE]!!.by)
        assertSame(s, s.e("x", 3, "A", K.TITLE to "Bett"))
    }

    @Test fun `Papierkorb leert nach 30 Tagen und nichts kommt zurueck`() {
        val s = Store().e("x", 1, "A", K.TITLE to "Bett")
        val del = s.e("x", 2, "A", K.DELETED to "1")
        assertEquals("Bett", Merge.purge(del, 29 * day).records["x"]!![K.TITLE])
        val purged = Merge.purge(del, 31 * day)
        assertEquals("", purged.records["x"]!![K.TITLE])
        val offline = s.e("x", 3 * day, "B", K.PRICE to "5")
        assertTrue(Merge.purge(Merge.stores(purged, offline), 40 * day).records["x"]!!.deleted)
    }

    @Test fun `Wiederherstellen schlaegt Loeschen`() {
        val s = Store().e("x", 1, "A", K.TITLE to "Bett").e("x", 2, "A", K.DELETED to "1").e("x", 3, "B", K.DELETED to "")
        assertFalse(Merge.purge(s, 90 * day).records["x"]!!.deleted)
    }

    @Test fun `Vorgaben erscheinen und lassen sich aendern und loeschen`() {
        val s = Merge.edit(Store(), "task:kbg", Types.TASK, mapOf(K.DONE to "1"), 5, "A")
        val r = Catalog.effective(s).getValue("task:kbg")
        assertEquals("1", r[K.DONE])
        assertEquals("Kinderbetreuungsgeld beantragen", r[K.TITLE])
        // Leeren einer Vorgabe muss ebenfalls halten
        val c = Merge.edit(s, "task:kbg", Types.TASK, mapOf(K.DUE to ""), 6, "A")
        assertEquals("", Catalog.effective(c).getValue("task:kbg")[K.DUE])
    }

    @Test fun `nur fremde Aenderungen werden gemeldet`() {
        val a = Store().e("x", 1, "A", K.TITLE to "Bett")
        val b = a.e("y", 2, "B", K.TITLE to "Wagen").e("z", 3, "A", K.TITLE to "eigenes")
        assertEquals(listOf("y"), Merge.changedByOthers(a, b, "A").map { it.id })
    }

    @Test fun `Speicherformat`() {
        val s = Store().e("x", 1, "A", K.TITLE to "Müsli „1“\n2")
        assertEquals(s, StoreCodec.decode(StoreCodec.encode(s)))
        assertFailsWith<NewerDataException> { StoreCodec.decode("""{"version":99,"records":{}}""") }
        StoreCodec.decode("""{"version":1,"records":{},"neu":1}""")
    }
}
