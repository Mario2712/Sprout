package at.sprout.core

import java.time.LocalDate

/** Eine Zeile der Startseite oder des Zeitstrahls. */
data class Entry(
    val record: Record,
    val date: LocalDate,
    /** Ende des Zeitfensters, wenn noch kein Termin vereinbart ist */
    val until: LocalDate? = null,
    val kind: Kind,
    val done: Boolean = false,
    val estimated: Boolean = false,
) {
    enum class Kind { EVENT, WINDOW, TASK }
}

object Agenda {
    private const val SOON_DAYS = 35L

    class Home(val week: List<Entry>, val soon: List<Entry>, val next: Entry?)

    fun isDone(r: Record): Boolean =
        if (r.type == Types.EXAM) ExamStatus.of(r[K.STATUS]) >= ExamStatus.DONE else r[K.DONE] == "1"

    /** Was beim Abhaken gespeichert wird. */
    fun toggle(r: Record, done: Boolean, today: LocalDate): Map<String, String> = when {
        r.type != Types.EXAM -> mapOf(K.DONE to if (done) "1" else "")
        !done -> mapOf(K.STATUS to if (r[K.DATE].isBlank()) "" else ExamStatus.BOOKED.key)
        // Das Impfdatum bestimmt den Abstand zur nächsten Dosis.
        Catalog.exam(r.id)?.vaccine == true && r[K.DATE].isBlank() ->
            mapOf(K.STATUS to ExamStatus.DONE.key, K.DATE to "$today")
        else -> mapOf(K.STATUS to ExamStatus.DONE.key)
    }

    /** Alles mit Datum, zeitlich geordnet. */
    fun path(items: Map<String, Record>, t: Timeline): List<Entry> = items.values.filter { !it.deleted }.mapNotNull { r ->
        val date = runCatching { LocalDate.parse(r[K.DATE]) }.getOrNull()
        when (r.type) {
            Types.APPOINTMENT -> date?.let { Entry(r, it, kind = Entry.Kind.EVENT, done = isDone(r)) }
            Types.EXAM -> exam(r, date, items, t)
            Types.TASK, Types.SHOPPING -> r[K.DUE].takeIf { it.isNotBlank() }?.let(t::due)?.let {
                Entry(r, it, kind = Entry.Kind.TASK, done = isDone(r), estimated = r[K.DUE].startsWith("B") && t.birth == null)
            }
            else -> null
        }
    }.sortedWith(compareBy({ it.date }, { it.record[K.TIME] }, { it.until }, { it.record[K.TITLE] }))

    private fun exam(r: Record, date: LocalDate?, items: Map<String, Record>, t: Timeline): Entry? {
        if (!Catalog.isActive(r)) return null
        if (date != null && ExamStatus.of(r[K.STATUS]) != ExamStatus.OPEN) return Entry(r, date, kind = Entry.Kind.EVENT, done = isDone(r))
        val def = Catalog.exam(r.id)?.takeIf { it.span != Span.UntilFirstBirthday } ?: return null
        val w = Catalog.window(def, t, items)
        return Entry(r, w.start, w.end, Entry.Kind.WINDOW, isDone(r), w.estimated)
    }

    /** Startseite: diese Woche (samt Überfälligem) und die folgenden Wochen. */
    fun home(items: Map<String, Record>, t: Timeline, today: LocalDate, doneToday: (Record) -> Boolean = { false }): Home {
        val weekEnd = today.plusDays(6)
        val soonEnd = today.plusDays(SOON_DAYS)
        val all = path(items, t).filter { !it.estimated && (!it.done || doneToday(it.record)) }
        val week = mutableListOf<Entry>()
        val soon = mutableListOf<Entry>()
        for (e in all) {
            // Bei einem offenen Zeitfenster drängt das Ende, nicht der Beginn.
            val due = if (e.until != null && e.date <= today) e.until else e.date
            when {
                e.done -> week += e
                e.kind == Entry.Kind.WINDOW && due < today -> Unit
                e.kind == Entry.Kind.EVENT && e.record.type == Types.APPOINTMENT && e.date < today -> Unit
                due <= weekEnd && !(e.kind == Entry.Kind.WINDOW && e.date > today) -> week += e
                due <= soonEnd || (e.kind == Entry.Kind.WINDOW && e.date <= soonEnd) -> soon += e
            }
        }
        val next = all.firstOrNull { it.kind == Entry.Kind.EVENT && !it.done && it.date >= today }
        return Home(week.sortedBy { it.done }, soon, next)
    }

    /** Phasen, für die jetzt eingekauft werden soll, mit den offenen Besorgungen. */
    fun shopping(items: Map<String, Record>, t: Timeline, today: LocalDate): Map<Phase, List<Record>> = Phase.entries
        .filter { p -> !(p.from.startsWith("B") && t.birth == null) && t.due(p.from)!! <= today }
        .associateWith { p -> items.values.filter { it.type == Types.SHOPPING && !it.deleted && !isDone(it) && it[K.PHASE] == p.key } }
        .filterValues { it.isNotEmpty() }
}
