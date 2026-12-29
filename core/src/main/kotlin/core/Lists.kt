package at.sprout.core

import java.time.LocalDate

/** Aufklappbare Abschnitte für die Listen: offen ist nur, was bald dran ist. */
object Lists {
    class Section(val label: String, val open: Boolean, val rows: List<Record>)

    private const val DONE = "Erledigt"
    private val URGENT = setOf("Überfällig", "Nächste 7 Tage", "Bald")

    fun tasks(rows: List<Record>, t: Timeline, today: LocalDate): List<Section> {
        val all = Agenda.tasks(rows, t, today)
        val urgent = all.any { it.first in URGENT }
        return all.mapIndexed { i, (label, list) -> Section(label, label in URGENT || !urgent && i == 0 && label != DONE, list) }
    }

    /** Nach Zeitpunkt, darin nach Kategorie. Eigenes ohne Zeitpunkt steht oben. */
    fun shopping(rows: List<Record>, t: Timeline): List<Section> {
        val order = compareBy<Record>({ it[K.GROUP].lowercase() }, { it[K.PRIORITY] != "Hoch" }, { it[K.DUE].takeIf(String::isNotBlank)?.let(t::due) ?: LocalDate.MAX }, { it[K.TITLE] })
        val (done, open) = rows.partition(Agenda::isDone)
        val phases = open.groupBy { Phase.of(it[K.PHASE]) }.toList().sortedBy { it.first?.ordinal ?: -1 }
        val first = phases.firstOrNull { it.first != null }?.first
        return phases.map { (p, list) -> Section(p?.label ?: "Ohne Zeitpunkt", p == null || p == first, list.sortedWith(order)) } +
            if (done.isEmpty()) emptyList() else listOf(Section(DONE, false, done.sortedWith(order)))
    }

    fun questions(rows: List<Record>, items: Map<String, Record>): List<Section> {
        val (done, open) = rows.partition(Agenda::isDone)
        fun event(q: Record) = items[q[K.EVENT]]?.takeIf { !it.deleted && !Agenda.isDone(it) }
        val groups = open.groupBy(::event).toList().sortedBy { (e, _) -> e?.get(K.DATE).orEmpty() }
        return groups.map { (e, list) -> Section(e?.get(K.TITLE) ?: "Für den nächsten Arzttermin", true, list.sortedWith(compareBy({ it[K.GROUP] }, { it[K.TITLE] }))) } +
            if (done.isEmpty()) emptyList() else listOf(Section("Geklärt", false, done.sortedBy { it[K.TITLE] }))
    }

    private const val LIKE = "like:"
    /** Wem ein Babyname gefällt */
    fun likes(r: Record): List<String> = r.fields.filter { (k, f) -> k.startsWith(LIKE) && f.v == "1" }.keys.map { it.removePrefix(LIKE) }.sorted()
    fun like(me: String, on: Boolean) = mapOf(LIKE + me to if (on) "1" else "")
}
