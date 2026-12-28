package at.sprout.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** Ein Hinweis. [record] fehlt, wenn er den Karenzplan als Ganzes betrifft. */
class Hint(val record: Record?, val text: String, val severe: Boolean) {
    val title: String get() = record?.get(K.TITLE) ?: "Karenz und Geld"
    /** Ändert sich die Lage, ändert sich der Text und ein abgehakter Hinweis kommt wieder. */
    val key: String get() = "ok:${record?.id ?: "leave"}:${text.hashCode().toUInt().toString(16)}"
}

/** Prüft Einträge gegen Zeitfenster, Mindestabstände und gesetzliche Fristen. Verhindert nie das Speichern. */
object Checks {
    /** Letzter erlaubter Tag, siehe Vorgaben im Catalog. */
    private val limits = mapOf(
        "task:papamonat" to "E-93", "task:papamonat2" to "B+7", "task:karenz" to "B+56", "task:fzb" to "B+121", "task:kbg" to "B+182",
    )

    /** Alle nicht als geklärt markierten Hinweise, wichtige zuerst. */
    fun open(items: Map<String, Record>, t: Timeline, today: LocalDate): List<Hint> {
        val settings = items[SETTINGS_ID]
        return (items.values.filter { !it.deleted }.flatMap { record(it, items, t, today) } + Leave.check(items, t).warnings.map { Hint(null, it, true) })
            .filter { settings?.get(it.key) != "1" }.distinctBy { it.key }.sortedBy { !it.severe }
    }

    fun record(r: Record, items: Map<String, Record>, t: Timeline, today: LocalDate): List<Hint> = when (r.type) {
        Types.EXAM -> exam(r, items, t, today) + clash(r, items, today)
        Types.APPOINTMENT -> clash(r, items, today)
        Types.TASK -> limit(r, t)
        else -> emptyList()
    }

    private fun Record.day() = runCatching { LocalDate.parse(this[K.DATE]) }.getOrNull()

    private fun exam(r: Record, items: Map<String, Record>, t: Timeline, today: LocalDate): List<Hint> {
        val def = Catalog.exam(r.id) ?: return emptyList()
        if (!Catalog.isActive(r)) return emptyList()
        val w = Catalog.window(def, t, items)
        val end = t.resolve(def.span).end // ohne Verlängerung durch eine späte Vordosis
        val range = "${w.start.de()} – ${maxOf(end, w.start).de()}" + if (w.estimated) ", geschätzt" else ""
        val ask = if (def.kbg) " Klärt mit Ordination und Krankenkasse, ob sie fürs Kinderbetreuungsgeld zählt." else if (def.vaccine) " Besprecht das mit der Ordination." else ""
        val status = ExamStatus.of(r[K.STATUS])
        val date = r.day()
        if (status == ExamStatus.OPEN) {
            if (w.estimated || w.end >= today) return emptyList()
            val missed = if (def.kbg) "Sie ist Voraussetzung für das volle Kinderbetreuungsgeld. Bitte rasch eintragen oder mit der Ordination klären."
            else if (def.vaccine) "Fragt die Ordination, ob und wie ihr sie nachholen könnt." else "Falls schon erledigt, bitte eintragen."
            return listOf(Hint(r, "Der Zeitraum ($range) ist vorbei. $missed", def.kbg))
        }
        if (date == null) return if (def.kbg) listOf(Hint(r, "Es fehlt das Datum. Ohne Datum lässt sich der Zeitraum ($range) nicht prüfen.", false)) else emptyList()
        return buildList {
            val previous = def.after?.let { items[it.id] }?.takeIf { !it.deleted && ExamStatus.of(it[K.STATUS]) != ExamStatus.OPEN }?.day()
            if (date < w.start) add(Hint(r, if (previous != null && date >= t.resolve(def.span).start) {
                "Der Mindestabstand zur vorigen Dosis am ${previous.de()} ist nicht erreicht, möglich ab ${w.start.de()}.$ask"
            } else "Der ${date.de()} liegt vor dem vorgesehenen Zeitraum ($range).$ask", def.kbg || def.vaccine))
            else if (date > end) add(Hint(r, "Der ${date.de()} liegt nach dem vorgesehenen Zeitraum ($range).$ask", def.kbg))
            if (status >= ExamStatus.DONE && date > today) add(Hint(r, "Als durchgeführt markiert, das Datum ${date.de()} liegt aber in der Zukunft.", false))
        }
    }

    /** Zwei Termine an verschiedenen Orten oder zu knapp hintereinander. */
    private fun clash(r: Record, items: Map<String, Record>, today: LocalDate): List<Hint> {
        fun Record.start(): LocalTime? = if (deleted || Agenda.isDone(this) || type == Types.EXAM && ExamStatus.of(this[K.STATUS]) == ExamStatus.OPEN) null
        else runCatching { LocalTime.parse(this[K.TIME]) }.getOrNull()
        val day = r.day()?.takeIf { it >= today } ?: return emptyList()
        val start = r.start() ?: return emptyList()
        return items.values.filter { o ->
            (o.type == Types.EXAM || o.type == Types.APPOINTMENT) && o.id != r.id && o.day() == day && !Agenda.sameVisit(o, r) &&
                o.start()?.let { Duration.between(it, start).abs() < Duration.ofHours(1) } == true
        }.map { Hint(r, "Knapp beieinander: „${it[K.TITLE]}“ ist am selben Tag um ${it[K.TIME]}.", false) }
    }

    private fun limit(r: Record, t: Timeline): List<Hint> {
        if (Agenda.isDone(r)) return emptyList()
        val last = limits[r.id]?.let(t::due) ?: return emptyList()
        val due = t.due(r[K.DUE]) ?: return emptyList()
        return if (due > last) listOf(Hint(r, "Eingetragen ist der ${due.de()}, die gesetzliche Frist endet aber am ${last.de()}.", true)) else emptyList()
    }
}
