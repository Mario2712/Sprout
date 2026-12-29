package at.sprout.core

import java.time.LocalDate
import kotlin.test.*

class LeaveTest {
    // Erfundener Plan: Geburt am 1.3.2031 erwartet
    private val base = Store().s(K.EDD to "2031-03-01", Leave.INCOME_BASED to "1")
    private fun Store.s(vararg c: Pair<String, String>) = Merge.edit(this, SETTINGS_ID, Types.SETTINGS, c.toMap(), 1, "A")
    private fun Store.p(id: String, title: String, who: String, from: String, to: String) =
        Merge.edit(this, id, Types.PERIOD, mapOf(K.TITLE to title, K.ASSIGNEE to who, K.DATE to from, K.END to to), 2, "A")
    private fun Store.items() = Catalog.effective(this)
    private fun Store.t() = Timeline.of(items()[SETTINGS_ID])!!
    private fun Store.check() = Leave.check(items(), t())
    private val plan = base.p("m", "Mutterschutz", "Anna", "2031-01-04", "2031-04-26").p("p", "Papamonat", "Ben", "2031-03-02", "2031-04-01")
        .p("k1", "Karenz", "Anna", "2031-04-27", "2032-02-29").p("k2", "Karenz", "Ben", "2032-01-31", "2032-03-30")

    @Test fun `stimmiger Plan ohne Warnung`() {
        val s = plan.p("k2", "Karenz", "Ben", "2032-01-31", "2032-03-31")
        assertEquals(emptyList(), s.check().warnings)
        // Tag 365 ist der 28.2.2032; 29 gemeinsame Tage; 426 - 29 = Tag 397 = 31.3.2032
        assertTrue("Anna: Kinderbetreuungsgeld bis 28.2.2032." in s.check().info, "${s.check().info}")
        assertTrue("Ben: Kinderbetreuungsgeld von 31.1.2032 bis 31.3.2032, 61 Tage." in s.check().info, "${s.check().info}")
        assertTrue(s.check().info.any { "31.10.2031" in it && "30.9.2031" in it })
    }

    @Test fun `gemeinsame Tage verkuerzen gleich viel wie sie frueher beginnen`() {
        for (shift in 0L..29L) {
            val b = LocalDate.of(2031, 3, 1).minusDays(shift)
            val s = plan.p("k2", "Karenz", "Ben", "2032-01-31", "2032-05-31").s(K.BIRTH to "$b")
            assertTrue(s.check().info.any { "61 Tage" in it }, "$b ${s.check().info}")
        }
    }

    @Test fun `Verstoesse werden gemeldet`() {
        fun has(s: Store, text: String) = assertTrue(s.check().warnings.any { text in it }, "$text: ${s.check().warnings}")
        has(plan.p("k2", "Karenz", "Ben", "2032-02-15", "2032-03-30"), "mindestens zwei Monate")
        has(plan.p("k2", "Karenz", "Ben", "2032-01-31", "2032-03-29"), "Nur 59 Tage")
        has(plan.p("k2", "Karenz", "Ben", "2031-12-01", "2032-03-31"), "höchstens einen Monat")
        has(plan.p("k2", "Karenz", "Ben", "2031-12-01", "2032-03-31"), "höchstens 31")
        has(plan.p("k2", "Karenz", "Ben", "2032-04-01", "2032-06-30"), "bezieht niemand")
        has(plan.p("k2", "Karenz", "Ben", "2032-01-31", "2033-02-15"), "23. Lebensmonats")
        has(plan.p("p", "Papamonat", "Ben", "2031-03-01", "2031-03-31"), "Tag nach der Geburt")
        has(plan.p("p", "Papamonat", "Ben", "2031-03-20", "2031-05-10"), "28 bis 31")
        has(plan.p("p", "Papamonat", "Ben", "2031-04-10", "2031-05-10"), "Schutzfrist")
    }

    @Test fun `ohne Schalter kein Kinderbetreuungsgeld, ohne Karenz keine Meldung`() {
        assertTrue(plan.s(Leave.INCOME_BASED to "").let { Merge.edit(it, SETTINGS_ID, Types.SETTINGS, mapOf(Leave.INCOME_BASED to ""), 9, "A") }.check().info.none { "Kinderbetreuungsgeld" in it })
        assertTrue(base.check().let { it.info + it.warnings }.isEmpty())
    }

    @Test fun `Schutzfrist nach der Geburt`() {
        fun end(birth: String, twelve: Boolean = false) = "${Leave.protectionEnd(Timeline(LocalDate.of(2031, 3, 1), LocalDate.parse(birth)), twelve)}"
        assertEquals("2031-04-26", end("2031-03-01"))
        assertEquals("2031-05-01", end("2031-03-06")) // später: volle 8 Wochen
        assertEquals("2031-04-26", end("2031-02-19")) // 10 Tage früher: 10 Tage länger
        assertEquals("2031-05-24", end("2031-03-01", true))
        assertEquals("2031-04-23", end("2031-01-01")) // höchstens 16 Wochen
    }

    @Test fun `Anpassung erst nach der Geburt und danach stabil`() {
        assertTrue(Leave.adjust(plan.items(), plan.t()).isEmpty())
        val s = plan.s(K.BIRTH to "2031-03-06")
        val c = Leave.adjust(s.items(), s.t())
        assertEquals(listOf("m 2031-01-04 2031-05-01", "p 2031-03-07 2031-04-06", "k1 2031-05-02 2032-02-29"), c.map { "${it.record.id} ${it.start} ${it.end}" })
        val done = c.fold(s) { a, x -> Merge.edit(a, x.record.id, Types.PERIOD, mapOf(K.DATE to "${x.start}", K.END to "${x.end}"), 5, "A") }
        assertTrue(Leave.adjust(done.items(), done.t()).isEmpty())
    }

    @Test fun `ein Jahr Mutter, dann zwei Monate Vater`() {
        fun Store.shown() = Leave.adjust(items(), t()).map { "${it.record.id} ${it.start} ${it.end}" }
        fun Store.applied() = Leave.adjust(items(), t()).fold(this) { a, x -> Merge.edit(a, x.record.id, Types.PERIOD, mapOf(K.DATE to "${x.start}", K.END to "${x.end}"), 5, "A") }
        val s = plan.s(Leave.YEAR_PLAN to "1")
        // Tag 365 ist der 28.2.2032 (Schaltjahr), Tag 426 der 29.4.2032
        assertEquals(listOf("k1 2031-04-27 2032-02-28", "k2 2032-02-29 2032-04-29"), s.shown().filter { it[0] == 'k' })
        // Egal wann das Kind kommt: keine Lücke, keine Überschneidung, mindestens 61 Tage
        for (shift in -40L..14L) {
            val d = s.s(K.BIRTH to "${LocalDate.of(2031, 3, 1).plusDays(shift)}").applied()
            assertTrue(d.shown().isEmpty()); assertEquals(emptyList(), d.check().warnings, "$shift")
        }
        val part = s.applied().p("e", "Elternteilzeit", "Anna", "2032-02-29", "2033-02-28")
        assertTrue(part.check().warnings.single().startsWith("Anna: Elternteilzeit ist nicht möglich"))
        assertEquals(emptyList(), part.p("e", "Elternteilzeit", "Anna", "2032-04-30", "2033-02-28").check().warnings)
    }

    @Test fun `Import ersetzt nur unveraenderte fruehere Importwerte`() {
        val i = Import.parse("""{"sproutImport":1,"entries":[{"id":"k1","type":"period","fields":{"date":"2031-05-05","title":"Neu","end":"2032-03-01"},"was":{"date":"2031-04-27","title":"Alt"}}]}""")
        val r = Import.apply(plan, i, 9, "A").records["k1"]!!
        assertEquals(listOf("2031-05-05", "Karenz", "2032-02-29"), listOf(r[K.DATE], r[K.TITLE], r[K.END]))
        assertTrue(Import.preview(Import.apply(plan, i, 9, "A"), i).isEmpty())
    }

    @Test fun `selbst eingetragene Zeiten werden geprueft`() {
        fun has(s: Store, text: String) = assertTrue(s.check().warnings.any { text in it }, "$text: ${s.check().warnings}")
        has(plan.p("m", "Mutterschutz", "Anna", "2031-01-20", "2031-04-26"), "8 Wochen vor dem errechneten Termin, also am 4.1.2031")
        has(plan.p("m", "Mutterschutz", "Anna", "2031-01-04", "2031-04-20"), "bis zum Ende der Schutzfrist am 26.4.2031")
        has(plan.p("k1", "Karenz", "Anna", "2031-04-20", "2032-02-29"), "frühestens nach der Schutzfrist")
        has(plan.p("k2", "Karenz", "Ben", "2032-04-01", "2032-06-30"), "direkt anschließen")
        has(plan.p("k3", "Karenz", "Anna", "2032-03-31", "2032-05-30").p("k4", "Karenz", "Ben", "2032-05-31", "2032-07-30"), "höchstens zweimal")
        // Erinnerung an die Meldung wandert mit dem selbst gewählten Beginn
        val r = Reminders.all(plan.p("k2", "Karenz", "Ben", "2032-03-01", "2032-04-30")).filter { it.recordId == "k2" }
        assertEquals(listOf("2031-11-01", "2031-11-17", "2031-11-29"), r.map { "${it.at.toLocalDate()}" })
    }

    @Test fun `Untersuchungen, Impfungen, Fristen und Termine werden geprueft`() {
        val today = LocalDate.of(2030, 9, 1) // SSW 15
        fun Store.e(id: String, vararg f: Pair<String, String>) = Merge.edit(this, id, Catalog.base[id]?.type ?: Types.APPOINTMENT, mapOf(*f), 3, "A")
        fun Store.hints(id: String, day: LocalDate = today) = items().let { Checks.record(it.getValue(id), it, t(), day) }
        val su2 = Catalog.window(Catalog.exam("exam:su2")!!, base.t(), base.items())
        fun at(d: LocalDate) = base.e("exam:su2", K.STATUS to "booked", K.DATE to "$d")
        assertTrue(at(su2.start).hints("exam:su2").isEmpty()); assertTrue(at(su2.end).hints("exam:su2").isEmpty())
        assertTrue("liegt vor" in at(su2.start.minusDays(1)).hints("exam:su2").single().text)
        assertTrue(at(su2.end.plusDays(1)).hints("exam:su2").single().let { "liegt nach" in it.text && "Kinderbetreuungsgeld" in it.text && it.severe })
        assertTrue(base.hints("exam:su2", su2.end).isEmpty())
        assertTrue(base.hints("exam:su2", su2.end.plusDays(1)).single().severe)
        assertTrue(base.hints("exam:nipt", su2.end).isEmpty()) // nicht eingeplant
        assertTrue("Zukunft" in base.e("exam:su2", K.STATUS to "done", K.DATE to "${su2.start}").hints("exam:su2").single().text)

        val born = base.s(K.BIRTH to "2031-03-01").e("vac:6fach1", K.STATUS to "done", K.DATE to "2031-05-20")
        assertTrue("Mindestabstand" in born.e("vac:6fach2", K.STATUS to "booked", K.DATE to "2031-07-19").hints("vac:6fach2").single().text)
        assertTrue(born.e("vac:6fach2", K.STATUS to "booked", K.DATE to "2031-07-20").hints("vac:6fach2").isEmpty())
        assertTrue("liegt nach" in born.e("vac:rota2", K.STATUS to "booked", K.DATE to "2031-09-01").hints("vac:rota2").single().text)

        assertTrue(base.hints("task:papamonat").isEmpty())
        val late = base.e("task:papamonat", K.DUE to "2030-12-20")
        assertTrue(late.hints("task:papamonat").single().severe)
        assertTrue(late.e("task:papamonat", K.DONE to "1").hints("task:papamonat").isEmpty())

        val two = base.e("a1", K.TITLE to "Eins", K.DATE to "2030-09-05", K.TIME to "10:00", K.PLACE to "X").e("a2", K.TITLE to "Zwei", K.DATE to "2030-09-05", K.TIME to "10:30", K.PLACE to "Y")
        assertTrue("Zwei" in two.hints("a1").single().text)
        assertTrue(two.e("a2", K.TIME to "11:00").hints("a1").isEmpty())
        assertTrue(two.e("a2", K.TIME to "10:00", K.PLACE to "X").hints("a1").isEmpty())

        // „Geklärt“ blendet aus, eine neue Lage kommt wieder
        val open = Checks.open(late.items(), late.t(), today)
        assertEquals(1, open.size)
        val ok = late.s(open.single().key to "1")
        assertTrue(Checks.open(ok.items(), ok.t(), today).isEmpty())
        assertEquals(1, ok.let { Merge.edit(it, "task:papamonat", Types.TASK, mapOf(K.DUE to "2030-12-21"), 4, "A") }.let { Checks.open(it.items(), it.t(), today) }.size)
    }

    @Test fun `Vorschlaege fuer Arzt und Ort aus frueheren Eintraegen`() {
        fun Store.e(id: String, type: String, t: Long, vararg f: Pair<String, String>) = Merge.edit(this, id, type, mapOf(*f), t, "A")
        val s = base.e("exam:su1", Types.EXAM, 10, K.DOCTOR to "Dr. Frau", K.PLACE to "Hauptplatz").e("exam:us1", Types.EXAM, 20, K.DOCTOR to "Dr. Bild")
            .e("exam:ku1", Types.EXAM, 30, K.DOCTOR to "Dr. Kind").e("w", Types.APPOINTMENT, 40, K.TITLE to "Weg", K.DOCTOR to "Dr. Weg", K.DELETED to "1")
            .e("c", Types.CONTACT, 1, K.TITLE to "Dr. Kontakt", K.PLACE to "Nebengasse").e("exam:su3", Types.EXAM, 5, K.DOCTOR to "dr. frau ")
        val i = s.items()
        assertEquals(listOf("Dr. Frau", "Dr. Bild", "Dr. Kind", "Dr. Kontakt"), Suggest.values(i, i["exam:su2"]!!, K.DOCTOR))
        assertEquals("Dr. Kind", Suggest.values(i, i["exam:ku2"]!!, K.DOCTOR).first())
        fun at(d: String) = Record("exam:su2", Types.EXAM, mapOf(K.DOCTOR to Field(d, 0)))
        assertEquals("Hauptplatz", Suggest.place(i, at("dr. frau"))); assertEquals("Nebengasse", Suggest.place(i, at("Dr. Kontakt")))
        assertNull(Suggest.place(i, at("Dr. Bild"))); assertNull(Suggest.place(i, at("")))
        assertEquals("Nebengasse", Suggest.values(i, at("Dr. Kontakt"), K.PLACE).first())
    }

    @Test fun `Vorsorge nach Dringlichkeit gegliedert`() {
        val today = base.t().resolve(Span.Ssw(15, 15)).start
        fun Store.e(id: String, vararg f: Pair<String, String>) = Merge.edit(this, id, Types.EXAM, mapOf(*f), 3, "A")
        val s = base.e("exam:us1", K.STATUS to "done", K.DATE to "2030-08-01").e("exam:heb1", K.STATUS to "booked", K.DATE to "2030-09-10")
            .e("eigen", K.TITLE to "Zahnarzt")
        fun at(x: Store, d: LocalDate, v: Boolean = false) = Care.sections(x.items(), v, x.t(), d).mapValues { (_, l) -> l.map { it.id } }
        val m = at(s, today)
        assertEquals(listOf("exam:us1"), m[Care.Section.DONE]); assertEquals(listOf("exam:heb1"), m[Care.Section.BOOKED]); assertEquals(listOf("eigen"), m[Care.Section.UNDATED])
        assertEquals("exam:su1", m[Care.Section.NOW]!!.first()); assertTrue("exam:gg" in m[Care.Section.NOW]!!)
        assertTrue("exam:su2" in m[Care.Section.SOON]!! && "exam:su5" in m[Care.Section.LATER]!!)
        assertTrue("exam:ku1" in m[Care.Section.FIRST_YEAR]!! && "exam:ku9" in m[Care.Section.CHILD]!! && "exam:nipt" in m[Care.Section.OFF]!!)
        assertTrue("exam:su1" in at(s, today.plusWeeks(3))[Care.Section.MISSED]!!)
        val mine = Merge.edit(Merge.edit(s, "m", Types.APPOINTMENT, mapOf(K.TITLE to "Zahnarzt", K.DATE to "2030-09-09", K.MEDICAL to "1"), 3, "A"), "k", Types.APPOINTMENT, mapOf(K.TITLE to "Kurs", K.DATE to "2030-09-09"), 3, "A")
        assertEquals(listOf("m", "exam:heb1"), at(mine, today)[Care.Section.BOOKED])
        assertTrue(at(mine, today, true).values.flatten().none { it == "m" })
        // Nichts fehlt, nichts doppelt
        for (v in listOf(true, false)) assertEquals((if (v) Catalog.vaccines.size else Catalog.exams.size + 1), at(s, today, v).values.flatten().distinct().size)
        val born = s.s(K.BIRTH to "2031-03-02")
        val b = at(born, LocalDate.of(2031, 3, 4))
        assertTrue("exam:ku1" in b[Care.Section.NOW]!! && "exam:ku2" in b[Care.Section.SOON]!! && "exam:ku4" in b[Care.Section.LATER]!! && "exam:ku9" in b[Care.Section.CHILD]!!)
        assertNull(b[Care.Section.FIRST_YEAR])
    }

    @Test fun `gleichzeitige Tests am selben Ort sind ein Besuch`() {
        fun Store.e(id: String, time: String, place: String, status: String = "booked") =
            Merge.edit(this, id, Types.EXAM, mapOf(K.ACTIVE to "1", K.STATUS to status, K.DATE to "2030-08-20", K.TIME to time, K.PLACE to place), 3, "A")
        val s = base.e("exam:combined", "11:40", "X").e("exam:nipt", "11:40", "X").e("exam:ets", "11:40", "Y").e("exam:organ", "", "X").e("exam:us1", "", "X").e("exam:praeeklampsie", "11:40", "X", "done")
        val start = LocalDate.of(2030, 8, 1)
        val bars = Gantt.bars(s.items(), s.t(), start, start.plusMonths(1))[Gantt.Lane.EXAMS]!!.filter { it.point }
        assertEquals(setOf(setOf("exam:combined", "exam:nipt"), setOf("exam:ets"), setOf("exam:organ"), setOf("exam:us1"), setOf("exam:praeeklampsie")), bars.map { b -> b.together.map { it.id }.toSet() }.toSet())
        assertEquals(5, bars.size); assertTrue(bars.all { it.entry.record.id == it.together.first().id })
    }

    @Test fun `Fragen gehoeren zu Terminen`() {
        fun Store.e(id: String, type: String, vararg f: Pair<String, String>) = Merge.edit(this, id, type, mapOf(*f), 3, "A")
        val s = base.e("exam:us1", Types.EXAM, K.STATUS to "booked", K.DATE to "2030-08-20", K.TIME to "10:00").e("exam:su1", Types.EXAM, K.STATUS to "booked", K.DATE to "2030-08-20", K.TIME to "10:00")
            .e("kurs", Types.APPOINTMENT, K.TITLE to "Kurs", K.DATE to "2030-08-21").e("allgemein", Types.QUESTION, K.TITLE to "Allgemein?")
            .e("us", Types.QUESTION, K.TITLE to "Bild?", K.EVENT to "exam:us1").e("weg", Types.QUESTION, K.TITLE to "Weg?", K.EVENT to "gibtsnicht").e("fertig", Types.QUESTION, K.TITLE to "Fertig?", K.DONE to "1")
        fun of(x: Store, id: String) = x.items().let { i -> Agenda.questionsFor(i, i[id]!!).map { it.id } }
        assertEquals(listOf("us", "allgemein", "weg"), of(s, "exam:us1")); assertEquals(listOf("us", "allgemein", "weg"), of(s, "exam:su1"))
        assertTrue(of(s, "kurs").isEmpty()); assertEquals(listOf("allgemein", "weg"), of(s, "exam:su2"))
        // Unbeantwortetes eines erledigten Termins taucht beim nächsten wieder auf, Beantwortetes bleibt beim Termin
        val done = s.e("exam:us1", Types.EXAM, K.STATUS to "done")
        assertTrue("us" in of(done, "exam:su2")); assertEquals(listOf("us"), of(done.e("us", Types.QUESTION, K.DONE to "1"), "exam:us1"))
        assertEquals(listOf("exam:su1", "exam:us1", "kurs"), Agenda.upcoming(s.items(), s.t(), LocalDate.of(2030, 8, 20)).map { it.id })
        val q = Lists.questions(s.items().values.filter { it.type == Types.QUESTION }, s.items())
        assertEquals(listOf("Für den nächsten Arzttermin" to 2, "Ultraschall 1" to 1, "Geklärt" to 1), q.map { it.label to it.rows.size })
    }

    @Test fun `Listen oeffnen nur, was bald dran ist`() {
        val i = Merge.edit(base, "shop:4-0", Types.SHOPPING, mapOf(K.DONE to "1"), 3, "A").items().values.toList()
        val shop = Lists.shopping(i.filter { it.type == Types.SHOPPING }, base.t())
        assertEquals(listOf("Vor der Geburt", "Erste Wochen", "Ab etwa 6 Monaten", "Ab etwa 9–12 Monaten", "Erledigt"), shop.map { it.label })
        assertEquals(listOf(true, false, false, false, false), shop.map { it.open })
        assertEquals(shop.first().rows.map { it[K.GROUP] }.distinct().size, shop.first().rows.zipWithNext().count { (a, b) -> a[K.GROUP] != b[K.GROUP] } + 1)
        val tasks = Lists.tasks(i.filter { it.type == Types.TASK }, base.t(), LocalDate.of(2030, 9, 1))
        assertTrue(tasks.first { it.label == "Kliniktasche" }.let { !it.open }); assertTrue(tasks.first().open)
        assertEquals(listOf("Anna"), Lists.likes(Record("n", Types.NAME, (Lists.like("Anna", true) + Lists.like("Ben", false)).mapValues { Field(it.value, 1) })))
        fun file(parent: String, t: Long) = Record("f", Types.FILE, mapOf(K.PATH to Field("Fotos/x.jpg", t), K.PARENT to Field(parent, t)))
        val day = 24L * 60 * 60 * 1000
        fun orphans(f: Record, now: Long) = Files.orphans(base.items() + ("f" to f), now).size
        assertEquals(listOf(1, 0, 0), listOf(orphans(file("neu", 1), day + 2), orphans(file("neu", 1), day), orphans(file("exam:su1", 1), day * 9)))
    }

    @Test fun `vorhandene Kategorien`() {
        fun Store.e(id: String, type: String, g: String, vararg f: Pair<String, String>) = Merge.edit(this, id, type, mapOf(K.TITLE to id, K.GROUP to g, *f), 3, "A")
        val i = base.e("a", Types.APPOINTMENT, "Beratung").e("t", Types.TASK, "beratung ").e("ä", Types.TASK, "Ämter").e("x", Types.TASK, "Weg", K.DELETED to "1").e("c", Types.CONTACT, "Physiotherapie").items()
        assertEquals(listOf("Ämter", Catalog.GROUP_OFFICE, "Beratung", Catalog.GROUP_EARLY, Catalog.GROUP_BAG), Suggest.groups(i, Types.TASK))
        assertEquals(Suggest.groups(i, Types.TASK), Suggest.groups(i, Types.APPOINTMENT))
        assertTrue("Schlafen" in Suggest.groups(i, Types.SHOPPING) && "Beratung" !in Suggest.groups(i, Types.SHOPPING))
        assertTrue(Suggest.groups(i, Types.QUESTION).containsAll(listOf("Physiotherapie", "Hebamme")))
        assertEquals("Kliniktasche", Suggest.group(Suggest.groups(i, Types.TASK), " kliniktasche")); assertEquals("Neu", Suggest.group(emptyList(), "Neu "))
    }

    @Test fun `Aufgaben nach Dringlichkeit und als Termin`() {
        val today = LocalDate.of(2030, 9, 1)
        fun task(id: String, vararg f: Pair<String, String>) = Record(id, Types.TASK, mapOf(K.TITLE to id, *f).mapValues { Field(it.value, 1) })
        val s = Agenda.tasks(listOf(task("spaet", K.DUE to "2031-01-01"), task("tasche", K.GROUP to "Kliniktasche"), task("ohne"), task("name", K.GROUP to "Später"), task("fertig", K.DONE to "1", K.DUE to "2030-08-01"),
            task("alt", K.DUE to "2030-08-31"), task("b", K.DUE to "2030-09-07"), task("a", K.DUE to "2030-09-01"), task("bald", K.DUE to "2030-09-08")), base.t(), today)
        assertEquals(listOf("Überfällig" to listOf("alt"), "Nächste 7 Tage" to listOf("a", "b"), "Bald" to listOf("bald"), "Später" to listOf("spaet"),
            "Kliniktasche" to listOf("tasche"), "Ohne Datum" to listOf("ohne"), "Später (Liste)" to listOf("name"), "Erledigt" to listOf("fertig")), s.map { (n, l) -> n to l.map { it.id } })
        assertEquals(mapOf(K.TITLE to "Beratung", K.DATE to "2030-09-07", K.COMPANION to BOTH, K.GROUP to "x"), Agenda.asAppointment(mapOf(K.TITLE to "Beratung", K.DUE to "2030-09-07", K.ASSIGNEE to BOTH, K.NOTE to "", K.GROUP to "x")))
    }

    @Test fun `Suche findet Woerter in allen Feldern`() {
        val s = plan.let { Merge.edit(it, "n", Types.NOTE, mapOf(K.TITLE to "Größe", K.NOTE to "Kinderwagen für Oma"), 3, "A") }
            .let { Merge.edit(it, "x", Types.NOTE, mapOf(K.TITLE to "Größe alt", K.DELETED to "1"), 3, "A") }
        fun find(q: String) = Search.find(s.items(), q).map { it.id }
        assertEquals("n", find("grosse").first()); assertFalse("x" in find("grosse"))
        assertEquals(listOf("n"), find("OMA größe"))
        assertEquals("shop:4-0", find("kinderwagen").first())
        assertTrue("n" in find("kinderwagen"))
        assertTrue(find("  ").isEmpty()); assertTrue(find("gibtesnicht").isEmpty()); assertTrue(find("2031-03").isEmpty().not())
    }

    @Test fun `Balkenplan zeigt, was den Zeitraum beruehrt`() {
        val start = LocalDate.of(2031, 3, 1)
        val bars = Gantt.bars(plan.items(), plan.t(), start, start.plusMonths(1))
        assertEquals(listOf("m", "p"), bars[Gantt.Lane.LEAVE]!!.map { it.entry.record.id })
        assertTrue(bars.values.flatten().all { it.to >= start && it.from < start.plusMonths(1) })
        assertTrue(bars[Gantt.Lane.VACCINES].orEmpty().all { it.entry.record.id.startsWith("vac:") })
    }

    @Test fun `Fokus, Zustaendigkeit, Kind und Ueberschrift`() {
        val today = LocalDate.of(2031, 1, 10)
        val s = Merge.edit(plan, "a", Types.APPOINTMENT, mapOf(K.TITLE to "Termin", K.DATE to "2031-01-12", K.TIME to "10:00"), 3, "A")
        val h = Agenda.home(s.items(), s.t(), today)
        assertTrue(Agenda.focus(h).none { it.record.id == "a" }); assertTrue(Agenda.focus(h).isNotEmpty())
        fun r(who: String) = Record("x", Types.TASK, mapOf(K.ASSIGNEE to Field(who, 1)))
        assertEquals(listOf(true, true, false, false), listOf("Anna", BOTH, "Ben", "").map { Agenda.isMine(r(it), "Anna") })
        assertFalse(Agenda.isMine(r(""), ""))
        assertTrue(Agenda.child(s.items(), s.t(), today).isEmpty())
        val born = s.s(K.BIRTH to "2031-03-02")
        assertEquals("exam:ku1", Agenda.child(born.items(), born.t(), LocalDate.of(2031, 3, 3)).first { it.record.id.startsWith("exam:ku") }.record.id)
        assertEquals("SSW 33" to "noch 50 Tage", Agenda.headline(s.t(), today))
        assertEquals("1 Tag alt", Agenda.headline(born.t(), LocalDate.of(2031, 3, 3)).first)
        assertEquals("5 Wochen alt" to "6. Lebenswoche", Agenda.headline(born.t(), LocalDate.of(2031, 4, 8)))
        assertEquals("3 Monate alt" to "4. Lebensmonat", Agenda.headline(born.t(), LocalDate.of(2031, 6, 5)))
        assertEquals("Termin\n12.1.2031 10:00", Agenda.summary(s.items(), s.t(), today).second)
    }
}
