package at.sprout.core

import kotlin.test.*

class ImportTest {
    private fun file(vararg e: String) = """{"sproutImport":1,"entries":[${e.joinToString()}]}"""
    private fun e(id: String, type: String, vararg f: Pair<String, String>) =
        """{"id":"$id","type":"$type","fields":{${f.joinToString { "\"${it.first}\":\"${it.second}\"" }}}}"""
    private fun Store.edit(id: String, type: String, vararg c: Pair<String, String>) = Merge.edit(this, id, type, c.toMap(), 5, "A|1")

    @Test fun `ergaenzt Vorgaben und legt Neues an, zweimal schadet nicht`() {
        val items = Import.parse(file(e("exam:us2", "exam", "date" to "2030-02-02", "status" to "booked"), e("own:1", "task", "title" to "Neu", "due" to "B+3")))
        val s = Import.apply(Store(), items, 9, "B|2")
        assertEquals("2030-02-02", Catalog.effective(s)["exam:us2"]!![K.DATE])
        assertEquals("Ultraschall 2", Catalog.effective(s)["exam:us2"]!![K.TITLE])
        assertEquals("Neu", s.records["own:1"]!![K.TITLE])
        assertEquals(listOf("Ultraschall 2", "Neu"), Import.preview(Store(), items))
        assertTrue(Import.preview(s, items).isEmpty())
        assertEquals(s, Import.apply(s, items, 99, "C|3"))
    }

    @Test fun `eigene Eingaben, Geleertes und Geloeschtes bleiben`() {
        val s = Store().edit("exam:us2", Types.EXAM, K.DATE to "2030-01-01").edit("a", Types.TASK, K.TITLE to "Alt", K.NOTE to "x")
            .let { Merge.edit(it, "a", Types.TASK, mapOf(K.NOTE to ""), 6, "A|1") }.edit("b", Types.TASK, K.TITLE to "Weg", K.DELETED to "1")
        val items = Import.parse(file(e("exam:us2", "exam", "date" to "2030-02-02", "place" to "Ort"),
            e("a", "task", "title" to "Neu", "note" to "y"), e("b", "task", "title" to "Neu")))
        val out = Import.apply(s, items, 9, "B|2")
        assertEquals("2030-01-01", out.records["exam:us2"]!![K.DATE])
        assertEquals("Ort", out.records["exam:us2"]!![K.PLACE])
        assertEquals(s.records["a"], out.records["a"])
        assertEquals(s.records["b"], out.records["b"])
    }

    @Test fun `Ungueltiges wird ganz abgelehnt`() {
        val bad = listOf(
            "", "Text", "{}", "[]", """{"sproutImport":2,"entries":[]}""", file(),
            file(e("settings", "settings", "edd" to "2030-01-01")), file(e("x", "file", "title" to "x")), file(e("../x", "task", "title" to "x")),
            file(e("exam:us2", "task", "title" to "x")), file(e("x", "task")), file(e("x", "task", "title" to "x", "deleted" to "1")),
            file(e("x", "period", "title" to "x", "date" to "31.12.2030")), file(e("x", "task", "title" to "x", "due" to "bald")),
            file(e("x", "task", "title" to "x"), e("x", "task", "title" to "y")),
        )
        for (b in bad) assertFailsWith<IllegalArgumentException>(b) { Import.parse(b) }
    }

    @Test fun `Personen lassen sich zuordnen`() {
        val items = Import.parse(file(e("x", "task", "title" to "Mama fragen", "assignee" to "Mama"), e("y", "appointment", "title" to "T", "companion" to "Beide")))
        assertEquals(listOf("Mama"), Import.people(items))
        val out = Import.rename(items, mapOf("Mama" to "Anna"))
        assertEquals("Anna", out[0].fields[K.ASSIGNEE])
        assertEquals("Mama fragen", out[0].fields[K.TITLE])
        assertEquals("Beide", out[1].fields[K.COMPANION])
    }

    @Test fun `ein Besuch mit mehreren Tests erinnert nur einmal`() {
        val same = arrayOf(K.STATUS to "booked", K.DATE to "2030-04-04", K.TIME to "11:00", K.PLACE to "Ort")
        val s = Store().edit(SETTINGS_ID, Types.SETTINGS, K.EDD to "2030-10-08")
            .edit("exam:combined", Types.EXAM, K.ACTIVE to "1", *same).edit("exam:nipt", Types.EXAM, K.ACTIVE to "1", *same)
            .edit("z", Types.APPOINTMENT, K.TITLE to "Anderswo", K.DATE to "2030-04-04", K.TIME to "11:00", K.PLACE to "B")
            .edit("p", Types.PERIOD, K.TITLE to "Karenz", K.DATE to "2030-04-01", K.END to "2030-05-01")
        val day = Reminders.all(s).filter { "/day-" in it.key }
        assertEquals(setOf("Combined Test, NIPT", "Anderswo"), day.map { it.title }.toSet())
        assertEquals(2, day.size)
        val items = Catalog.effective(s)
        val t = Timeline.of(items[SETTINGS_ID])!!
        val home = Agenda.home(items, t, java.time.LocalDate.of(2030, 4, 2))
        assertEquals(1, home.together.size + if (home.next!!.record.id == "z") 1 else 0)
        assertTrue((home.week + home.soon).none { it.record.type == Types.PERIOD })
        assertEquals("2030-05-01", "${Agenda.path(items, t).single { it.record.id == "p" }.until}")
    }

    @Test fun `offene Fragen`() {
        val s = Store().edit("a", Types.QUESTION, K.TITLE to "A").edit("b", Types.QUESTION, K.TITLE to "B", K.DONE to "1")
        assertEquals(listOf("a"), Agenda.questions(s.records.values).map { it.id })
    }
}
