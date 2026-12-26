package at.sprout.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Window(val start: LocalDate, val end: LocalDate, val estimated: Boolean = false) {
    operator fun contains(d: LocalDate) = d in start..end
}

/** Rechnet aus dem errechneten Geburtstermin. „10. SSW“ = 9+0 bis 9+6. */
data class Timeline(val edd: LocalDate, val birth: LocalDate? = null) {
    val lmp: LocalDate = edd.minusDays(280)

    fun gestationDays(d: LocalDate): Int = ChronoUnit.DAYS.between(lmp, d).toInt()

    /** z. B. „9+4“ */
    fun weekPlusDay(d: LocalDate): String = gestationDays(d).let { "${it.floorDiv(7)}+${it.mod(7)}" }

    /** Laufende Schwangerschaftswoche, z. B. 10 bei 9+4 */
    fun week(d: LocalDate): Int = gestationDays(d).floorDiv(7) + 1

    fun daysToGo(d: LocalDate): Int = ChronoUnit.DAYS.between(d, edd).toInt()

    private val base get() = birth ?: edd

    fun resolve(span: Span): Window = when (span) {
        is Span.Ssw -> Window(lmp.plusDays((span.from - 1) * 7L), lmp.plusDays(span.to * 7L - 1))
        is Span.Gestation -> Window(lmp.plusDays(span.from.toLong()), lmp.plusDays(span.to.toLong()))
        is Span.LifeWeek -> Window(base.plusDays((span.from - 1) * 7L), base.plusDays(span.to * 7L - 1), birth == null)
        is Span.LifeMonth ->
            Window(base.plusMonths(span.from - 1L), base.plusMonths(span.to.toLong()).minusDays(1), birth == null)
        Span.UntilFirstBirthday -> Window(lmp, base.plusYears(1).minusDays(1), birth == null)
    }

    /** Fälligkeit: „2027-01-31“, „E-56“ (Tage ab errechnetem Termin) oder „B+182“ (Tage ab Geburt). */
    fun due(rule: String): LocalDate? {
        val m = Regex("([EB])([+-]\\d+)").matchEntire(rule)
            ?: return runCatching { LocalDate.parse(rule) }.getOrNull()
        val days = m.groupValues[2].toLong()
        return (if (m.groupValues[1] == "E") edd else base).plusDays(days)
    }

    companion object {
        fun of(settings: Record?): Timeline? {
            val edd = settings?.get(K.EDD)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
            return Timeline(edd, runCatching { LocalDate.parse(settings[K.BIRTH]) }.getOrNull())
        }
    }
}

sealed interface Span {
    val label: String

    data class Ssw(val from: Int, val to: Int) : Span {
        override val label get() = if (from == 1) "bis Ende SSW $to" else "SSW $from–$to"
    }

    /** Tage seit der letzten Regel, für Angaben wie 11+0 bis 13+6 */
    data class Gestation(val from: Int, val to: Int) : Span {
        override val label get() = "${from / 7}+${from % 7} bis ${to / 7}+${to % 7}"
    }

    data class LifeWeek(val from: Int, val to: Int) : Span {
        override val label get() = if (from == to) "$from. Lebenswoche" else "$from.–$to. Lebenswoche"
    }

    data class LifeMonth(val from: Int, val to: Int) : Span {
        override val label get() = "$from.–$to. Lebensmonat"
    }

    data object UntilFirstBirthday : Span {
        override val label get() = "bis zum 1. Geburtstag"
    }
}
