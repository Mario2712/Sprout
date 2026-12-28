package at.sprout.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Prüft Mutterschutz, Papamonat und Karenz. Quellen und Regeln: docs/KARENZ.md */
object Leave {
    const val PROTECTION = "Mutterschutz"
    const val DADDY_MONTH = "Papamonat"
    const val LEAVE = "Karenz"
    const val PART_TIME = "Elternteilzeit"

    /** Feld in den gemeinsamen Einstellungen: einkommensabhängiges Kinderbetreuungsgeld */
    const val INCOME_BASED = "kbgIncome"
    /** Kaiserschnitt, Früh- oder Mehrlingsgeburt */
    const val TWELVE_WEEKS = "twelveWeeks"
    /** Aufteilung: Mutter bis Tag 365 zu Hause, danach zwei Monate der andere Elternteil. */
    const val YEAR_PLAN = "yearPlan"

    private const val ONE_PARENT = 365L
    private const val BOTH_PARENTS = 426L
    private const val MIN_BLOCK = 61L
    private const val MAX_OVERLAP = 31L

    class Block(val record: Record, val who: String, val start: LocalDate, val end: LocalDate)
    class Result(val info: List<String>, val warnings: List<String>)
    class Change(val record: Record, val start: LocalDate, val end: LocalDate, val reason: String)

    /** Art des Zeitraums; ältere Einträge haben sie nur im Titel. */
    fun kind(r: Record): String = r[K.GROUP].ifBlank {
        listOf(PROTECTION, DADDY_MONTH, LEAVE, PART_TIME).firstOrNull { it.lowercase() in r[K.TITLE].lowercase() }.orEmpty()
    }

    private fun days(a: LocalDate, b: LocalDate) = if (b < a) 0 else ChronoUnit.DAYS.between(a, b) + 1

    /** Letzter Tag eines Monats ab [d], auch ab dem 31. */
    private fun monthEnd(d: LocalDate) = maxOf(d.plusMonths(1).minusDays(1), d.minusDays(1).plusMonths(1))

    private fun blocks(items: Map<String, Record>, kind: String): List<Block> = items.values
        .filter { it.type == Types.PERIOD && !it.deleted && kind(it) == kind }
        .mapNotNull { r ->
            val start = runCatching { LocalDate.parse(r[K.DATE]) }.getOrNull() ?: return@mapNotNull null
            Block(r, r[K.ASSIGNEE], start, Agenda.end(r) ?: return@mapNotNull null)
        }.sortedBy { it.start }

    /** Letzter Tag der Schutzfrist nach der Geburt. */
    fun protectionEnd(t: Timeline, twelveWeeks: Boolean): LocalDate {
        val birth = t.birth ?: t.edd
        // Was vor einer zu frühen Geburt an Schutzfrist fehlt, kommt danach dazu, höchstens bis 16 Wochen.
        val missing = ChronoUnit.DAYS.between(birth, t.edd).coerceIn(0, 56)
        return birth.plusDays(maxOf(if (twelveWeeks) 84 else 56, 56 + missing))
    }

    fun check(items: Map<String, Record>, t: Timeline): Result {
        val settings = items[SETTINGS_ID]
        val birth = t.birth ?: t.edd
        val info = mutableListOf<String>()
        val warn = mutableListOf<String>()
        val protection = protectionEnd(t, settings?.get(TWELVE_WEEKS) == "1")

        blocks(items, DADDY_MONTH).forEach {
            if (it.start <= birth) warn += "Der Papamonat kann frühestens am Tag nach der Geburt beginnen, also am ${birth.plusDays(1).de()}."
            if (it.end > protection) warn += "Der Papamonat muss bis zum Ende der Schutzfrist am ${protection.de()} vorbei sein."
            if (days(it.start, it.end) !in 28..31) warn += "Für den Familienzeitbonus muss die Familienzeit 28 bis 31 Tage dauern."
        }

        blocks(items, PROTECTION).forEach {
            if (it.start > t.edd.minusDays(56)) warn += "Der Mutterschutz beginnt 8 Wochen vor dem errechneten Termin, also am ${t.edd.minusDays(56).de()}."
            if (it.end < protection) warn += "Der Mutterschutz dauert bis zum Ende der Schutzfrist am ${protection.de()}."
        }
        val leave = blocks(items, LEAVE)
        (leave + blocks(items, PART_TIME)).forEach {
            if (it.start <= protection) warn += "${it.name()}: ${kind(it.record)} kann frühestens nach der Schutzfrist beginnen, also am ${protection.plusDays(1).de()}."
        }
        if (leave.zipWithNext().count { (a, b) -> a.who != b.who } > 2) warn += "Die Karenz darf höchstens zweimal geteilt werden, das sind drei Teile."
        leave.zipWithNext().forEach { (a, b) ->
            if (b.start > a.end.plusDays(1)) warn += "Zwischen ${a.end.de()} und ${b.start.de()} ist niemand in Karenz. Der nächste Teil muss direkt anschließen."
        }
        leave.forEach {
            if (it.end.plusDays(1) < it.start.plusMonths(2)) warn += "${it.name()}: Die Karenz muss mindestens zwei Monate dauern."
        }
        val both = leave.map { it.who }.distinct().size > 1
        val shared = leave.zipWithNext().filter { (a, b) -> a.who != b.who && b.start <= a.end }
        if (shared.any { (a, b) -> minOf(a.end, b.end) > monthEnd(b.start) }) warn += "Gleichzeitige Karenz ist nur beim ersten Wechsel und höchstens einen Monat lang möglich."
        val months = if (!both) 22L else if (shared.isEmpty()) 24L else 23L
        if (leave.any { it.end >= birth.plusMonths(months) }) warn += "Karenz ist bei eurer Aufteilung nur bis zum Ende des $months. Lebensmonats möglich, also bis ${birth.plusMonths(months).minusDays(1).de()}."
        for (p in blocks(items, PART_TIME)) leave.filter { it.who != p.who && it.start <= p.end && p.start <= it.end }.forEach {
            warn += "${p.name()}: Elternteilzeit ist nicht möglich, solange ${it.name()} in Karenz ist (bis ${it.end.de()})."
        }
        notices(items, t).forEach { (r, from, until) -> info += "${r[K.ASSIGNEE].ifBlank { "Ohne Name" }}: ${kind(r)} spätestens am ${until.de()} beim Arbeitgeber melden, frühestens am ${from.de()}." }

        if (settings?.get(INCOME_BASED) == "1") benefit(leave, birth, info, warn)
        return Result(info, warn)
    }

    class Notice(val record: Record, val from: LocalDate, val until: LocalDate) {
        operator fun component1() = record
        operator fun component2() = from
        operator fun component3() = until
    }

    /** Meldung beim Arbeitgeber: 3 bis 4 Monate vorher. Beginnt sie direkt nach der Schutzfrist, gilt deren Ende. */
    fun notices(items: Map<String, Record>, t: Timeline): List<Notice> {
        val protection = protectionEnd(t, items[SETTINGS_ID]?.get(TWELVE_WEEKS) == "1")
        return (blocks(items, LEAVE) + blocks(items, PART_TIME)).filter { it.start > protection.plusDays(1) }
            .map { Notice(it.record, it.start.minusMonths(4), it.start.minusMonths(3)) }
    }

    private fun Block.name() = who.ifBlank { "Ohne Name" }

    private fun unpaid(b: Block, paidUntil: LocalDate): String {
        val from = paidUntil.plusDays(1)
        return "${b.name()}: " + (if (from == b.end) "Am ${from.de()}" else "Vom ${from.de()} bis ${b.end.de()}") + " ist Karenz ohne Kinderbetreuungsgeld."
    }

    /** Einkommensabhängiges Kinderbetreuungsgeld für einen oder zwei Teile. Tag 1 ist der Tag der Geburt. */
    private fun benefit(leave: List<Block>, birth: LocalDate, info: MutableList<String>, warn: MutableList<String>) {
        if (leave.isEmpty()) return
        if (leave.size > 2 || leave.size == 2 && leave[0].who == leave[1].who) {
            info += "Das Kinderbetreuungsgeld rechnet die App nur für höchstens einen Teil je Elternteil."
            return
        }
        val first = leave[0]
        val firstEnd = minOf(first.end, birth.plusDays(ONE_PARENT - 1))
        info += "${first.name()}: Kinderbetreuungsgeld bis ${firstEnd.de()}."
        if (first.end > firstEnd) info += unpaid(first, firstEnd)
        val second = leave.getOrNull(1) ?: return
        val overlap = days(second.start, firstEnd)
        if (overlap > MAX_OVERLAP) warn += "Ihr bezieht $overlap Tage gleichzeitig Kinderbetreuungsgeld, erlaubt sind höchstens $MAX_OVERLAP."
        // Gemeinsame Tage verkürzen die gesamte Anspruchsdauer.
        val secondEnd = minOf(second.end, birth.plusDays(BOTH_PARENTS - 1 - overlap))
        val length = days(second.start, secondEnd)
        if (length < MIN_BLOCK) {
            warn += "${second.name()}: Nur $length Tage Kinderbetreuungsgeld möglich, nötig sind mindestens $MIN_BLOCK am Stück."
        } else {
            info += "${second.name()}: Kinderbetreuungsgeld von ${second.start.de()} bis ${secondEnd.de()}, $length Tage."
        }
        if (second.end > secondEnd && length >= MIN_BLOCK) info += unpaid(second, secondEnd)
        if (second.start > firstEnd.plusDays(1)) warn += "Zwischen ${firstEnd.de()} und ${second.start.de()} bezieht niemand Kinderbetreuungsgeld."
    }

    private fun yearPlan(items: Map<String, Record>, t: Timeline): List<Change> {
        val birth = t.birth ?: t.edd
        val protection = protectionEnd(t, items[SETTINGS_ID]?.get(TWELVE_WEEKS) == "1")
        val mother = blocks(items, PROTECTION).singleOrNull() ?: return emptyList()
        val (own, other) = blocks(items, LEAVE).partition { it.who == mother.who }
        val second = birth.plusDays(ONE_PARENT)
        return listOfNotNull(
            Change(mother.record, t.edd.minusDays(56), protection, "8 Wochen vor dem Termin bis Ende der Schutzfrist"),
            blocks(items, DADDY_MONTH).singleOrNull()?.let { Change(it.record, birth.plusDays(1), birth.plusDays(1).plusMonths(1).minusDays(1), "Ein Monat ab dem Tag nach der Geburt") },
            own.singleOrNull()?.let { Change(it.record, protection.plusDays(1), second.minusDays(1), "Bis zum 365. Tag ab der Geburt") },
            other.singleOrNull()?.let { Change(it.record, second, maxOf(second.plusMonths(2).minusDays(1), second.plusDays(MIN_BLOCK - 1)), "Zwei Monate direkt danach, mindestens $MIN_BLOCK Tage") },
        ).filter { "${it.start}" != it.record[K.DATE] || "${it.end}" != it.record[K.END] }
    }

    /** Vorschläge, sobald das echte Geburtsdatum eingetragen ist; mit [YEAR_PLAN] schon ab dem errechneten Termin. */
    fun adjust(items: Map<String, Record>, t: Timeline): List<Change> {
        if (items[SETTINGS_ID]?.get(YEAR_PLAN) == "1") return yearPlan(items, t)
        val birth = t.birth ?: return emptyList()
        val protection = protectionEnd(t, items[SETTINGS_ID]?.get(TWELVE_WEEKS) == "1")
        val out = mutableListOf<Change>()
        val mother = blocks(items, PROTECTION)
        mother.lastOrNull()?.let { if (it.end != protection && it.start <= protection) out += Change(it.record, it.start, protection, "Ende der Schutzfrist") }
        blocks(items, DADDY_MONTH).singleOrNull()?.let {
            if (it.start <= birth || it.start > birth.plusDays(7)) {
                val start = birth.plusDays(1)
                out += Change(it.record, start, start.plusDays(days(it.start, it.end) - 1), "Am Tag nach der Geburt")
            }
        }
        val next = protection.plusDays(1)
        blocks(items, LEAVE).firstOrNull { l -> mother.any { it.who == l.who } }?.let {
            if (it.start != next && it.end > next) out += Change(it.record, next, it.end, "Direkt nach der Schutzfrist")
        }
        return out
    }
}
