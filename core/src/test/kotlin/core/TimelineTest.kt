package at.sprout.core

import java.time.LocalDate
import kotlin.test.*

class TimelineTest {
    // Fiktiver Termin
    private val t = Timeline(LocalDate.of(2030, 10, 8))
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun `Wochen zaehlen ab 280 Tagen vor dem Termin`() {
        assertEquals(d("2030-01-01"), t.lmp)
        assertEquals("9+0", t.weekPlusDay(t.lmp.plusDays(63)))
        assertEquals(10, t.week(t.lmp.plusDays(63)))
        assertEquals(10, t.week(t.lmp.plusDays(69)))
        assertEquals("40+0", t.weekPlusDay(t.edd))
        assertEquals(0, t.daysToGo(t.edd))
    }

    @Test fun `SSW-Fenster umfassen ganze Wochen`() {
        val w = t.resolve(Span.Ssw(18, 22))
        assertEquals("17+0", t.weekPlusDay(w.start))
        assertEquals("21+6", t.weekPlusDay(w.end))
        assertFalse(w.estimated)
        assertEquals("11+0 bis 13+6", Span.Gestation(77, 97).label)
    }

    @Test fun `Kinderfenster sind bis zur Geburt geschaetzt`() {
        assertTrue(t.resolve(Span.LifeWeek(4, 7)).estimated)
        val born = t.copy(birth = d("2030-10-01"))
        assertEquals(Window(d("2030-10-01"), d("2030-10-07")), born.resolve(Span.LifeWeek(1, 1)))
        assertEquals(Window(d("2030-12-01"), d("2031-02-28")), born.resolve(Span.LifeMonth(3, 5)))
    }

    @Test fun `Monatsende bei Geburt am 31`() {
        val born = t.copy(birth = d("2030-08-31"))
        assertEquals(d("2031-02-28"), born.resolve(Span.LifeMonth(7, 9)).start)
    }

    @Test fun `Faelligkeiten`() {
        assertEquals(t.edd.minusDays(56), t.due("E-56"))
        assertEquals(t.edd.plusDays(7), t.due("B+7"))
        assertEquals(d("2030-10-08"), t.copy(birth = d("2030-10-01")).due("B+7"))
        assertEquals(d("2030-05-05"), t.due("2030-05-05"))
        assertNull(t.due(""))
        assertNull(t.due("Unsinn"))
    }

    @Test fun `Papamonat-Ankuendigung liegt nie spaeter als 3 Monate vor dem Termin`() {
        val rule = Catalog.base.getValue("task:papamonat")[K.DUE]
        for (i in 0L..1500L) {
            val x = Timeline(d("2030-01-01").plusDays(i))
            assertTrue(x.due(rule)!! <= x.edd.minusMonths(3), "ET ${x.edd}")
        }
    }

    @Test fun `Nachweis-Erinnerung liegt im 15 Lebensmonat`() {
        val rule = Catalog.base.getValue("task:kbg2")[K.DUE]
        for (i in 0L..1500L) {
            val b = d("2030-01-01").plusDays(i)
            val x = Timeline(b, b)
            assertTrue(x.due(rule)!! in x.resolve(Span.LifeMonth(15, 15)), "Geburt $b")
        }
    }

    @Test fun `genau zehn Untersuchungen zaehlen fuers Kinderbetreuungsgeld`() {
        val kbg = Catalog.exams.filter { it.kbg }
        assertEquals(5, kbg.count { !it.child })
        assertEquals(5, kbg.count { it.child })
        assertEquals(Catalog.exams.size, Catalog.exams.map { it.id }.toSet().size)
    }
}
