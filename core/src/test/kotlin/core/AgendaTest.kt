package at.sprout.core

import java.time.LocalDate
import java.time.Period
import kotlin.test.*

class AgendaTest {
    private val edd = LocalDate.of(2030, 10, 8)
    private val base = Merge.edit(Store(), SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to "$edd"), 1, "Anna|x")
    private fun Store.e(id: String, type: String, vararg c: Pair<String, String>) = Merge.edit(this, id, type, c.toMap(), 2, "Ben|y")
    private fun born(date: String) = base.e(SETTINGS_ID, Types.SETTINGS, K.BIRTH to date)
    private fun Store.items() = Catalog.effective(this)
    private fun Store.t() = Timeline.of(items()[SETTINGS_ID])!!
    private fun Store.window(id: String) = Catalog.window(Catalog.exam(id)!!, t(), items())
    private fun Store.home(d: LocalDate, doneToday: (Record) -> Boolean = { false }) = Agenda.home(items(), t(), d, doneToday)
    private fun day(s: String) = LocalDate.parse(s)

    @Test fun `RSV richtet sich nach dem Geburtsmonat`() {
        assertEquals(day("2031-10-01")..day("2031-11-30"), born("2031-04-01").window("vac:rsv").let { it.start..it.end })
        assertEquals(day("2030-10-01")..day("2030-11-30"), born("2030-09-30").window("vac:rsv").let { it.start..it.end })
        assertEquals(day("2030-10-01")..day("2030-10-07"), born("2030-10-01").window("vac:rsv").let { it.start..it.end })
        assertEquals(day("2031-03-31")..day("2031-04-06"), born("2031-03-31").window("vac:rsv").let { it.start..it.end })
    }

    @Test fun `Influenza erst mit 6 Monaten und nur in der Saison`() {
        fun w(b: String) = born(b).window("vac:flu1").let { "${it.start} ${it.end}" }
        assertEquals("2031-01-27 2031-02-28", w("2030-07-27"))
        assertEquals("2031-10-01 2031-11-30", w("2030-10-08"))
        assertEquals("2030-11-15 2031-02-28", w("2030-05-15"))
        assertEquals("2032-02-29 2032-02-29", w("2031-08-29"))
        for (i in 0L..800L) {
            val b = day("2030-01-01").plusDays(i)
            val win = born("$b").window("vac:flu1")
            assertTrue(win.start <= win.end && win.start >= b.plusMonths(6), "$b")
            assertTrue(win.start.monthValue !in 3..9, "$b")
        }
    }

    @Test fun `6-fach beginnt nach 6 vollendeten Wochen, Folgedosis mit Mindestabstand`() {
        val s = born("2030-10-01")
        assertEquals(Window(day("2030-11-12"), day("2030-12-31")), s.window("vac:6fach1"))
        val first = s.e("vac:6fach1", Types.EXAM, K.STATUS to "done", K.DATE to "2030-12-30")
        assertEquals(day("2031-02-28"), first.window("vac:6fach2").start)
        assertEquals(day("2031-02-28"), first.window("vac:6fach2").end)
        val early = s.e("vac:6fach1", Types.EXAM, K.STATUS to "done", K.DATE to "2030-11-13")
        assertEquals(day("2031-01-13"), early.window("vac:6fach2").start)
        assertEquals(s.window("vac:6fach2"), s.e("vac:6fach1", Types.EXAM, K.DATE to "2030-12-30").window("vac:6fach2"), "offen zählt nicht")
    }

    @Test fun `zweite MMR nach dem 1 Geburtstag schon nach 4 Wochen`() {
        fun start(d: String) = born("2030-10-01").e("vac:mmr1", Types.EXAM, K.STATUS to "done", K.DATE to d).window("vac:mmr2").start
        assertEquals(day("2031-12-20"), start("2031-09-20"))
        assertEquals(day("2031-11-07"), start("2031-10-10"))
    }

    @Test fun `Impfungen sind schluessig`() {
        val t = born("2030-10-01").t()
        val ids = Catalog.vaccines.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        Catalog.vaccines.forEach { v ->
            v.after?.let { a -> assertTrue(ids.indexOf(a.id) in 0 until ids.indexOf(v.id), v.id) }
            val w = t.resolve(v.span)
            assertTrue(w.start <= w.end, v.id)
        }
        assertEquals(10, Catalog.exams.count { it.kbg })
        assertTrue(Catalog.vaccines.none { it.kbg })
        // 27. bis 36. SSW
        assertEquals(Window(edd.minusDays(98), edd.minusDays(29)), t.resolve(Catalog.exam("vac:pertussis")!!.span))
        assertTrue(Period.between(t.birth, t.resolve(Catalog.exam("vac:rota2")!!.span).end).toTotalMonths() < 6)
    }

    @Test fun `Impfung abschaltbar, dann keine Erinnerung`() {
        val s = born("2030-10-01")
        fun Store.n(id: String) = Reminders.all(this).count { it.recordId == id }
        assertTrue(s.n("vac:menb1") > 0)
        assertEquals(0, s.e("vac:menb1", Types.EXAM, K.ACTIVE to "").n("vac:menb1"))
        assertEquals(0, s.n("vac:rota3"))
        assertEquals(0, base.n("vac:6fach1"), "vor der Geburt keine Kinderimpfungen")
        assertTrue(base.n("vac:pertussis") > 0)
    }

    @Test fun `bestehende Besorgungen behalten ihre ID`() {
        val items = Store().items()
        mapOf("shop:0-0" to "Babybett oder Beistellbett", "shop:0-3" to "Schlafsäcke", "shop:1-3" to "Jacke oder Overall",
            "shop:2-4" to "Fieberthermometer", "shop:3-2" to "Spucktücher", "shop:4-3" to "Wickeltasche").forEach { (id, title) ->
            assertEquals(title, items[id]!![K.TITLE])
        }
        assertTrue(items.values.filter { it.type == Types.SHOPPING }.all { Phase.of(it[K.PHASE]) != null })
    }

    @Test fun `Besorgungen erscheinen erst in ihrer Phase`() {
        assertEquals(emptySet(), Agenda.shopping(base.items(), base.t(), edd.minusDays(85)).keys)
        assertEquals(setOf(Phase.BEFORE), Agenda.shopping(base.items(), base.t(), edd.minusDays(84)).keys)
        assertFalse(Phase.SOLIDS in Agenda.shopping(base.items(), base.t(), edd.plusDays(200)).keys, "ohne Geburt")
        val s = born("2030-10-01")
        val solids = Agenda.shopping(s.items(), s.t(), day("2030-10-01").plusDays(150))[Phase.SOLIDS]!!
        assertTrue(solids.any { it[K.TITLE] == "Hochstuhl" })
        val r = Reminders.all(s).single { it.recordId == "phase:m6" }
        assertEquals(day("2030-10-01").plusDays(150), r.at.toLocalDate())
        val allDone = solids.fold(s) { acc, x -> acc.e(x.id, Types.SHOPPING, K.DONE to "1") }
        assertTrue(Reminders.all(allDone).none { it.recordId == "phase:m6" })
    }

    @Test fun `Startseite ordnet nach Woche und Bald`() {
        val today = day("2030-05-01")
        val s = base.e("a", Types.APPOINTMENT, K.TITLE to "heute", K.DATE to "2030-05-01")
            .e("b", Types.APPOINTMENT, K.TITLE to "in 6", K.DATE to "2030-05-07")
            .e("c", Types.APPOINTMENT, K.TITLE to "in 7", K.DATE to "2030-05-08")
            .e("d", Types.APPOINTMENT, K.TITLE to "gestern", K.DATE to "2030-04-30")
            .e("e", Types.TASK, K.TITLE to "überfällig", K.DUE to "2030-04-01")
            .e("f", Types.TASK, K.TITLE to "fern", K.DUE to "2030-08-01")
            .e("g", Types.TASK, K.TITLE to "fertig", K.DUE to "2030-05-03", K.DONE to "1")
            .e("exam:su2", Types.EXAM, K.STATUS to "booked", K.DATE to "2030-04-20")
        val h = s.home(today)
        val week = h.week.map { it.record.id }
        assertTrue(week.containsAll(listOf("a", "b", "e", "exam:su2")), "$week")
        assertTrue(listOf("c", "d", "f", "g").none { it in week }, "$week")
        assertTrue("c" in h.soon.map { it.record.id })
        assertEquals("a", h.next!!.record.id)
        assertEquals("g", s.home(today) { it.id == "g" }.week.last().record.id)
        assertTrue((h.week + h.soon).none { it.record.id == "f" || it.estimated })
    }

    @Test fun `offenes Fenster wird in der letzten Woche dringend und verschwindet danach`() {
        val w = base.window("exam:us2")
        fun where(d: LocalDate) = base.home(d).let { h ->
            when { h.week.any { it.record.id == "exam:us2" } -> "Woche"; h.soon.any { it.record.id == "exam:us2" } -> "Bald"; else -> "" }
        }
        assertEquals("", where(w.start.minusDays(36)))
        assertEquals("Bald", where(w.start.minusDays(35)))
        assertEquals("Bald", where(w.start))
        assertEquals("Bald", where(w.end.minusDays(7)))
        assertEquals("Woche", where(w.end.minusDays(6)))
        assertEquals("Woche", where(w.end))
        assertEquals("", where(w.end.plusDays(1)))
    }

    @Test fun `abhaken und zuruecknehmen`() {
        val today = day("2030-05-01")
        fun Store.tick(id: String, on: Boolean) = items()[id]!!.let { Merge.edit(this, id, it.type, Agenda.toggle(it, on, today), 5, "Ben|y") }
        val s = base.e("exam:su2", Types.EXAM, K.STATUS to "booked", K.DATE to "2030-05-01")
        val done = s.tick("exam:su2", true)
        assertTrue(Agenda.isDone(done.items()["exam:su2"]!!))
        val back = Merge.edit(done, "exam:su2", Types.EXAM, Agenda.toggle(done.items()["exam:su2"]!!, false, today), 9, "Ben|y")
        assertEquals("booked", back.items()["exam:su2"]!![K.STATUS])
        assertEquals("2030-05-01", s.tick("vac:pertussis", true).items()["vac:pertussis"]!![K.DATE])
        assertEquals("", s.tick("exam:us2", true).items()["exam:us2"]!![K.DATE])
        assertEquals("1", s.tick("task:klinik", true).items()["task:klinik"]!![K.DONE])
    }

    @Test fun `Personen aus den Eintraegen`() {
        assertEquals(listOf("Anna", "Ben"), people(base.e("x", Types.NOTE, K.TITLE to "a").items().values))
        assertEquals(emptyList(), people(Store().items().values))
    }
}
