package at.sprout.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class Reminder(val key: String, val at: LocalDateTime, val recordId: String, val title: String, val text: String)

data class ReminderPrefs(
    val appointments: Boolean = true,
    val deadlines: Boolean = true,
    val quietFrom: LocalTime = LocalTime.of(21, 0),
    val quietTo: LocalTime = LocalTime.of(8, 0),
)

object Reminders {
    private val MORNING: LocalTime = LocalTime.of(9, 0)

    fun all(store: Store, prefs: ReminderPrefs = ReminderPrefs()): List<Reminder> {
        val items = Catalog.effective(store)
        val timeline = Timeline.of(items[SETTINGS_ID])
        // Mehrere Tests bei einem Besuch: nur einmal erinnern.
        val visits = items.values.filter { !it.deleted && isOpenEvent(it) }
        val visible = items.values.filter { r -> !r.deleted && !(isOpenEvent(r) && visits.first { it == r || Agenda.sameVisit(it, r) } != r) }
        return visible.flatMap { r ->
            when (r.type) {
                Types.EXAM -> when (ExamStatus.of(r[K.STATUS])) {
                    ExamStatus.OPEN -> if (prefs.deadlines) examDeadline(r, timeline, items) else emptyList()
                    ExamStatus.BOOKED -> if (prefs.appointments) appointment(r.visitTitle(visits), prefs) else emptyList()
                    else -> emptyList()
                }
                Types.APPOINTMENT ->
                    if (prefs.appointments && r[K.DONE] != "1") appointment(r.visitTitle(visits), prefs) else emptyList()
                Types.TASK, Types.SHOPPING ->
                    if (prefs.deadlines && r[K.DONE] != "1") taskDue(r, timeline) else emptyList()
                else -> emptyList()
            }
        }.plus(if (prefs.deadlines && timeline != null) notices(items, timeline) else emptyList())
            .plus(if (prefs.deadlines) shopping(items.values, timeline) else emptyList()).map { it.copy(at = outsideQuiet(it.at, prefs)) }.sortedBy { it.at }
    }

    private fun isOpenEvent(r: Record) = when (r.type) {
        Types.EXAM -> ExamStatus.of(r[K.STATUS]) == ExamStatus.BOOKED
        Types.APPOINTMENT -> r[K.DONE] != "1"
        else -> false
    }

    private fun Record.visitTitle(visits: List<Record>): Record {
        val title = visits.filter { it == this || Agenda.sameVisit(it, this) }.joinToString(", ") { it[K.TITLE] }
        return copy(fields = fields + (K.TITLE to Field(title, 0)))
    }

    private fun examDeadline(r: Record, timeline: Timeline?, items: Map<String, Record>): List<Reminder> {
        if (!Catalog.isActive(r)) return emptyList()
        val def = Catalog.exam(r.id) ?: return emptyList()
        val w = Catalog.window(def, timeline ?: return emptyList(), items)
        // Vor der Geburt sind Fenster des Kindes nur geschätzt: noch nicht erinnern.
        if (w.estimated || def.span == Span.UntilFirstBirthday) return emptyList()
        val before = listOf(14L, 7L, 2L).filter { w.end.minusDays(it) > w.start }
        return listOf(at(r, "start", w.start, "Ab heute möglich, bis ${w.end.de()}")) +
            before.map { at(r, "end-$it", w.end.minusDays(it), "Noch $it Tage Zeit, bis ${w.end.de()}") }
    }

    private fun notices(items: Map<String, Record>, t: Timeline): List<Reminder> = Leave.notices(items, t).flatMap { (r, from, until) ->
        val title = r.copy(fields = r.fields + (K.TITLE to Field("${Leave.kind(r)} beim Arbeitgeber melden", 0)))
        val who = r[K.ASSIGNEE].let { if (it.isBlank()) "" else "$it: " }
        listOf(at(title, "notice", from, "${who}Ab heute möglich, spätestens am ${until.de()}")) +
            listOf(14L, 2L).map { at(title, "notice-$it", until.minusDays(it), "${who}Noch $it Tage Zeit, bis ${until.de()}") }
    }

    /** Ein Hinweis je Phase, nicht einer je Besorgung. */
    private fun shopping(items: Collection<Record>, timeline: Timeline?): List<Reminder> = Phase.entries.mapNotNull { p ->
        if (p.from.startsWith("B") && timeline?.birth == null) return@mapNotNull null
        val day = timeline?.due(p.from) ?: return@mapNotNull null
        val open = items.filter { it.type == Types.SHOPPING && !it.deleted && it[K.DONE] != "1" && it[K.PHASE] == p.key }
        if (open.isEmpty()) return@mapNotNull null
        val names = open.take(3).joinToString { it[K.TITLE] } + if (open.size > 3) " und mehr" else ""
        Reminder("phase:${p.key}/$day", day.atTime(MORNING), "phase:${p.key}", "Besorgungen: ${p.label}", names)
    }

    private fun taskDue(r: Record, timeline: Timeline?): List<Reminder> {
        val rule = r[K.DUE]
        if (rule.startsWith("B") && timeline?.birth == null) return emptyList()
        val due = timeline?.due(rule) ?: runCatching { LocalDate.parse(rule) }.getOrNull() ?: return emptyList()
        return listOf(
            at(r, "due-7", due.minusDays(7), "Fällig in 7 Tagen, am ${due.de()}"),
            at(r, "due-1", due.minusDays(1), "Morgen fällig"),
        )
    }

    private fun appointment(r: Record, prefs: ReminderPrefs): List<Reminder> {
        val date = runCatching { LocalDate.parse(r[K.DATE]) }.getOrNull() ?: return emptyList()
        val time = runCatching { LocalTime.parse(r[K.TIME]) }.getOrNull()
        val place = r[K.PLACE].takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
        val dayBefore = date.minusDays(1)
        if (time == null) {
            return listOf(at(r, "day-$date", dayBefore, "Morgen$place"))
        }
        val start = date.atTime(time)
        val twoHours = beforeEvent(start.minusHours(2), start, prefs)
        return listOf(
            Reminder("${r.id}/day-$start", start.minusDays(1), r.id, r[K.TITLE], "Morgen um $time$place"),
            Reminder("${r.id}/2h-$start", twoHours, r.id, r[K.TITLE], "${date.de()} um $time$place"),
        )
    }

    private fun at(r: Record, key: String, day: LocalDate, text: String) =
        Reminder("${r.id}/$key-$day", day.atTime(MORNING), r.id, r[K.TITLE], text)

    fun isQuiet(t: LocalTime, p: ReminderPrefs) = when {
        p.quietFrom == p.quietTo -> false
        p.quietFrom < p.quietTo -> t >= p.quietFrom && t < p.quietTo
        else -> t >= p.quietFrom || t < p.quietTo
    }

    /** In der Ruhezeit auf deren Ende verschieben. */
    private fun outsideQuiet(at: LocalDateTime, p: ReminderPrefs): LocalDateTime {
        if (!isQuiet(at.toLocalTime(), p)) return at
        val end = at.toLocalDate().atTime(p.quietTo)
        return if (end > at) end else end.plusDays(1)
    }

    /** Käme die verschobene Erinnerung erst nach Terminbeginn, dann lieber am Abend davor. */
    private fun beforeEvent(at: LocalDateTime, start: LocalDateTime, p: ReminderPrefs): LocalDateTime {
        if (outsideQuiet(at, p) < start) return at
        var evening = at.toLocalDate().atTime(p.quietFrom).minusMinutes(1)
        if (evening > at) evening = evening.minusDays(1)
        return evening
    }
}

fun LocalDate.de(): String = "%d.%d.%d".format(dayOfMonth, monthValue, year)
