package at.sprout.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.*

class RemindersTest {
    private val edd = LocalDate.of(2030, 10, 8)
    private val t = Timeline(edd)
    private val base = Merge.edit(Store(), SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to "$edd"), 1, "A")
    private fun Store.e(id: String, type: String, vararg c: Pair<String, String>) =
        Merge.edit(this, id, type, c.toMap(), 2, "A")
    private fun Store.of(id: String) = Reminders.all(this).filter { it.recordId == id }
    private fun appt(date: String, time: String) =
        base.e("a", Types.APPOINTMENT, K.TITLE to "Kontrolle", K.DATE to date, K.TIME to time).of("a").map { it.at }

    @Test fun `offene Untersuchung erinnert am Start und 14, 7, 2 Tage vor Ende`() {
        val w = t.resolve(Span.Ssw(18, 22))
        assertEquals(
            listOf(w.start, w.end.minusDays(14), w.end.minusDays(7), w.end.minusDays(2)),
            base.of("exam:su2").map { it.at.toLocalDate() },
        )
    }

    @Test fun `vereinbart oder erledigt erinnert nicht mehr an die Frist`() {
        assertTrue(base.e("exam:su2", Types.EXAM, K.STATUS to "done").of("exam:su2").isEmpty())
        val booked = base.e("exam:su2", Types.EXAM, K.STATUS to "booked", K.DATE to "2030-05-10", K.TIME to "10:30")
        assertEquals(
            listOf(LocalDateTime.parse("2030-05-09T10:30"), LocalDateTime.parse("2030-05-10T08:30")),
            booked.of("exam:su2").map { it.at },
        )
    }

    @Test fun `optionale Untersuchungen erst nach dem Einschalten`() {
        assertTrue(base.of("exam:nipt").isEmpty())
        assertTrue(base.e("exam:nipt", Types.EXAM, K.ACTIVE to "1").of("exam:nipt").isNotEmpty())
    }

    @Test fun `Fristen des Kindes erst nach der Geburt`() {
        assertTrue(base.of("exam:ku2").isEmpty())
        assertTrue(base.of("task:fzb").isEmpty())
        val born = base.e(SETTINGS_ID, Types.SETTINGS, K.BIRTH to "2030-10-01")
        assertTrue(born.of("exam:ku2").isNotEmpty())
        assertTrue(born.of("task:fzb").isNotEmpty())
    }

    @Test fun `Ruhezeit verschiebt, aber nie hinter den Termin`() {
        assertEquals(listOf("2030-05-09T09:15", "2030-05-10T08:00").map(LocalDateTime::parse), appt("2030-05-10", "09:15"))
        assertEquals(listOf("2030-05-09T08:00", "2030-05-09T20:59").map(LocalDateTime::parse), appt("2030-05-10", "07:30"))
        assertEquals(LocalDateTime.parse("2030-05-09T20:59"), appt("2030-05-10", "01:00").last())
    }

    @Test fun `Erinnerungen liegen nie in der Ruhezeit und Terminhinweise nie nach Beginn`() {
        for (m in 0 until 24 * 60 step 5) {
            val time = LocalTime.MIDNIGHT.plusMinutes(m.toLong())
            val start = LocalDate.parse("2030-05-10").atTime(time)
            for (at in appt("2030-05-10", "$time")) {
                assertTrue(at < start, "$time -> $at")
                assertTrue(at.toLocalTime() >= LocalTime.of(8, 0) && at.toLocalTime() < LocalTime.of(21, 0), "$time -> $at")
            }
        }
    }

    @Test fun `abschaltbar, geloeschte schweigen, Schluessel eindeutig`() {
        assertTrue(Reminders.all(base, ReminderPrefs(appointments = false, deadlines = false)).isEmpty())
        assertTrue(base.e("exam:su2", Types.EXAM, K.DELETED to "1").of("exam:su2").isEmpty())
        val keys = Reminders.all(base).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(Reminders.all(Store()).isEmpty())
    }
}
