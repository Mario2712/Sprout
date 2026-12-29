package at.sprout.core

import java.time.LocalDate

/** Untersuchungen oder Impfungen, gegliedert nach dem, was gerade ansteht. */
object Care {
    /** [open] = beim Öffnen aufgeklappt */
    enum class Section(val label: String, val open: Boolean) {
        MISSED("Zeitraum vorbei", true),
        BOOKED("Vereinbart", true),
        NOW("Jetzt möglich", true),
        SOON("In den nächsten 8 Wochen", true),
        UNDATED("Noch ohne Datum", true),
        LATER("Später", false),
        FIRST_YEAR("Baby im ersten Lebensjahr", false),
        CHILD("Kind ab einem Jahr", false),
        OFF("Nicht eingeplant", false),
        DONE("Erledigt", false),
    }

    fun sections(items: Map<String, Record>, vaccines: Boolean, t: Timeline, today: LocalDate): Map<Section, List<Record>> {
        val rows = items.values.filter {
            !it.deleted && (it.type == Types.EXAM && (Catalog.exam(it.id)?.vaccine == true) == vaccines || !vaccines && it.type == Types.APPOINTMENT && it[K.MEDICAL] == "1")
        }
        fun day(r: Record) = runCatching { LocalDate.parse(r[K.DATE]) }.getOrNull()
        fun start(r: Record) = Catalog.exam(r.id)?.let { Catalog.window(it, t, items).start }
        fun section(r: Record): Section {
            val status = ExamStatus.of(r[K.STATUS])
            val def = Catalog.exam(r.id)
            return when {
                Agenda.isDone(r) -> Section.DONE
                !Catalog.isActive(r) -> Section.OFF
                r.type == Types.APPOINTMENT || status == ExamStatus.BOOKED -> Section.BOOKED
                def == null -> Section.UNDATED
                else -> {
                    val w = Catalog.window(def, t, items)
                    when {
                        w.estimated && def.child -> if (w.start < t.edd.plusYears(1)) Section.FIRST_YEAR else Section.CHILD
                        w.end < today -> Section.MISSED
                        w.start <= today -> Section.NOW
                        w.start <= today.plusWeeks(8) -> Section.SOON
                        t.birth != null && w.start >= t.birth.plusYears(1) -> Section.CHILD
                        else -> Section.LATER
                    }
                }
            }
        }
        return rows.groupBy(::section).toSortedMap().mapValues { (s, list) ->
            when (s) {
                Section.DONE -> list.sortedByDescending { day(it) ?: start(it) ?: LocalDate.MIN }
                Section.NOW -> list.sortedBy { Catalog.window(Catalog.exam(it.id)!!, t, items).end }
                else -> list.sortedWith(compareBy({ day(it) ?: start(it) ?: LocalDate.MAX }, { it[K.TIME] }))
            }
        }
    }
}
