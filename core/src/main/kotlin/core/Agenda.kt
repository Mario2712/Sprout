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
    enum class Kind { EVENT, WINDOW, TASK, PERIOD }
}

object Agenda {
    private const val SOON_DAYS = 35L

    class Home(val week: List<Entry>, val soon: List<Entry>, val next: Entry?,
        /** Weiteres zur selben Zeit am selben Ort, z. B. mehrere Tests bei einem Besuch */
        val together: List<Entry> = emptyList(),
    )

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
            Types.PERIOD -> date?.let { Entry(r, it, end(r) ?: it, Entry.Kind.PERIOD) }
            Types.TASK, Types.SHOPPING -> r[K.DUE].takeIf { it.isNotBlank() }?.let(t::due)?.let {
                Entry(r, it, kind = Entry.Kind.TASK, done = isDone(r), estimated = r[K.DUE].startsWith("B") && t.birth == null)
            }
            else -> null
        }
    }.sortedWith(compareBy({ it.date }, { it.record[K.TIME] }, { it.until }, { it.record[K.TITLE] }))

    fun end(r: Record): LocalDate? = runCatching { LocalDate.parse(r[K.END]) }.getOrNull()

    fun sameVisit(a: Record, b: Record): Boolean =
        a[K.TIME].isNotBlank() && listOf(K.DATE, K.TIME, K.PLACE).all { a[it] == b[it] }

    /** Fasst zusammen, was zur selben Zeit am selben Ort stattfindet; Erledigtes bleibt getrennt. Die Reihenfolge bleibt. */
    fun visits(events: List<Record>): List<List<Record>> =
        events.groupBy { r -> if (r[K.TIME].isBlank()) r.id else listOf(r[K.DATE], r[K.TIME], r[K.PLACE], isDone(r)) }.values.toList()

    private val SECTIONS = setOf("Erledigt", "Überfällig", "Nächste 7 Tage", "Bald", "Später")

    /** Aufgaben nach Dringlichkeit; ohne Datum nach Liste, Erledigtes zuletzt. */
    fun tasks(rows: Collection<Record>, t: Timeline, today: LocalDate): List<Pair<String, List<Record>>> {
        val due = rows.associateWith { r -> r[K.DUE].takeIf { it.isNotBlank() }?.let(t::due) }
        fun section(r: Record): Pair<Int, String> {
            val d = due[r]
            return when {
                isDone(r) -> 9 to "Erledigt"
                d == null -> 5 to r[K.GROUP].ifBlank { "Ohne Datum" }.let { if (it in SECTIONS) "$it (Liste)" else it }
                d < today -> 0 to "Überfällig"
                d <= today.plusDays(6) -> 1 to "Nächste 7 Tage"
                d <= today.plusDays(SOON_DAYS) -> 2 to "Bald"
                else -> 3 to "Später"
            }
        }
        return rows.groupBy(::section).toList().sortedWith(compareBy({ it.first.first }, { it.first.second }))
            .map { (s, list) -> s.second to list.sortedWith(compareBy({ due[it] ?: LocalDate.MAX }, { it[K.PRIORITY] != "Hoch" }, { it[K.TITLE] })) }
    }

    /** Eine Aufgabe zu einem festen Zeitpunkt ist eigentlich ein Termin. */
    fun asAppointment(v: Map<String, String>): Map<String, String> = mapOf(
        K.TITLE to v[K.TITLE], K.DATE to v[K.DUE], K.COMPANION to v[K.ASSIGNEE], K.NOTE to v[K.NOTE], K.LINK to v[K.LINK], K.DONE to v[K.DONE], K.GROUP to v[K.GROUP],
    ).mapNotNull { (k, x) -> x?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()

    /** Offene Fragen für Ordination oder Hebamme. */
    fun questions(items: Collection<Record>): List<Record> =
        items.filter { it.type == Types.QUESTION && !it.deleted && !isDone(it) }.sortedWith(compareBy({ it[K.GROUP] }, { it[K.TITLE] }))

    /** Fragen zu einem Termin: die ihm zugeordneten, bei Arztterminen auch alle offenen ohne eigenen Termin. */
    fun questionsFor(items: Map<String, Record>, event: Record): List<Record> {
        val medical = event.type == Types.EXAM || event[K.MEDICAL] == "1"
        return items.values.filter { it.type == Types.QUESTION && !it.deleted }.mapNotNull { q ->
            val target = items[q[K.EVENT]]?.takeIf { !it.deleted }
            when {
                q[K.EVENT] == event.id || target != null && sameVisit(target, event) -> 0 to q
                isDone(q) || isDone(event) || !medical -> null
                target == null || isDone(target) -> 1 to q
                else -> null
            }
        }.sortedWith(compareBy({ it.first }, { it.second[K.GROUP] }, { it.second[K.TITLE] })).map { it.second }
    }

    /** Termine, denen man noch eine Frage zuordnen kann. */
    fun upcoming(items: Map<String, Record>, t: Timeline, today: LocalDate): List<Record> =
        path(items, t).filter { it.kind == Entry.Kind.EVENT && !it.done && it.date >= today }.map { it.record }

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
        val all = path(items, t).filter { it.kind != Entry.Kind.PERIOD && !it.estimated && (!it.done || doneToday(it.record)) }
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
        val together = all.filter { it.kind == Entry.Kind.EVENT && !it.done && it != next && next != null && sameVisit(it.record, next.record) }
        return Home(week.sortedBy { it.done }, soon, next, together)
    }

    /** Offenes nach Dringlichkeit, ohne den nächsten Termin: der steht schon groß darüber. */
    fun focus(home: Home): List<Entry> =
        (home.week + home.soon).filter { e -> !e.done && e.record != home.next?.record && home.together.none { it.record == e.record } }

    fun isMine(r: Record, me: String): Boolean = r[K.ASSIGNEE].ifBlank { r[K.COMPANION] }.let { it == BOTH || it == me && me.isNotBlank() }

    /** Nach der Geburt: die nächsten Untersuchungen und Impfungen des Kindes. */
    fun child(items: Map<String, Record>, t: Timeline, today: LocalDate): List<Entry> =
        if (t.birth == null) emptyList()
        else path(items, t).filter { Catalog.exam(it.record.id)?.child == true && !it.done && (it.until ?: it.date) >= today }

    /** Überschrift und nächster Termin für das Widget. */
    fun summary(items: Map<String, Record>, t: Timeline, today: LocalDate): Pair<String, String> {
        val h = home(items, t, today)
        val event = h.next?.let { e -> (listOf(e) + h.together).joinToString(", ") { it.record[K.TITLE] } + "\n${e.date.de()} ${e.record[K.TIME]}".trimEnd() }
        return headline(t, today).let { "${it.first} · ${it.second}" } to (event ?: "Kein Termin eingetragen")
    }

    fun headline(t: Timeline, today: LocalDate): Pair<String, String> {
        val birth = t.birth
        if (birth == null || today < birth) {
            val left = t.daysToGo(today)
            return "SSW ${t.week(today)}" to if (left >= 0) "noch $left Tage" else "${-left} Tage über dem Termin"
        }
        val days = java.time.temporal.ChronoUnit.DAYS.between(birth, today)
        val months = java.time.temporal.ChronoUnit.MONTHS.between(birth, today)
        return when {
            days == 0L -> "Heute geboren" to "Willkommen!"
            days < 14 -> (if (days == 1L) "1 Tag alt" else "$days Tage alt") to "1. bis 2. Lebenswoche"
            days < 84 -> "${days / 7} Wochen alt" to "${days / 7 + 1}. Lebenswoche"
            else -> "$months Monate alt" to "${months + 1}. Lebensmonat"
        }
    }

    /** Phasen, für die jetzt eingekauft werden soll, mit den offenen Besorgungen. */
    fun shopping(items: Map<String, Record>, t: Timeline, today: LocalDate): Map<Phase, List<Record>> = Phase.entries
        .filter { p -> !(p.from.startsWith("B") && t.birth == null) && t.due(p.from)!! <= today }
        .associateWith { p -> items.values.filter { it.type == Types.SHOPPING && !it.deleted && !isDone(it) && it[K.PHASE] == p.key } }
        .filterValues { it.isNotEmpty() }
}
