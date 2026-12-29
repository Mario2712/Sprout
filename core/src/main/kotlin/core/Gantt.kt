package at.sprout.core

import java.time.LocalDate

/** Zeilen des Balkenplans. */
object Gantt {
    enum class Lane(val label: String) { EXAMS("Untersuchungen und Termine"), VACCINES("Impfungen"), TASKS("Fristen und Aufgaben"), LEAVE("Arbeit und Karenz") }

    /** [together] = alle Einträge desselben Besuchs, den ersten eingeschlossen */
    class Bar(val entry: Entry, val together: List<Record> = listOf(entry.record)) {
        val from: LocalDate get() = entry.date
        val to: LocalDate get() = entry.until ?: entry.date
        val point: Boolean get() = entry.until == null
    }

    fun lane(r: Record): Lane = when {
        Catalog.exam(r.id)?.vaccine == true -> Lane.VACCINES
        r.type == Types.PERIOD -> Lane.LEAVE
        r.type == Types.TASK || r.type == Types.SHOPPING -> Lane.TASKS
        else -> Lane.EXAMS
    }

    /** Alles, was den Zeitraum von [start] bis vor [end] berührt. */
    fun bars(items: Map<String, Record>, t: Timeline, start: LocalDate, end: LocalDate): Map<Lane, List<Bar>> =
        Agenda.path(items, t).map(::Bar).filter { it.to >= start && it.from < end }.groupBy { lane(it.entry.record) }.toSortedMap().mapValues { (_, bars) ->
            val visits = Agenda.visits(bars.filter { it.entry.kind == Entry.Kind.EVENT }.map { it.entry.record }).associateBy { it.first().id }
            bars.mapNotNull { b -> if (b.entry.kind != Entry.Kind.EVENT) b else visits[b.entry.record.id]?.let { Bar(b.entry, it) } }
        }
}
