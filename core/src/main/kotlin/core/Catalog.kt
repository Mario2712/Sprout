package at.sprout.core

import java.time.LocalDate
import java.time.Period

data class ExamDef(
    val id: String,
    val title: String,
    val span: Span,
    /** Voraussetzung für das Kinderbetreuungsgeld in voller Höhe */
    val kbg: Boolean = false,
    /** Selbstzahler-Untersuchung, muss erst eingeschaltet werden */
    val optional: Boolean = false,
    val child: Boolean = false,
    val info: String = "",
    val vaccine: Boolean = false,
    /** Im kostenfreien Impfprogramm? null = bitte erfragen */
    val free: Boolean? = null,
    val after: After? = null,
)

/** Mindestabstand zur vorigen Dosis; [late] gilt, wenn diese erst nach dem 1. Geburtstag war. */
data class After(val id: String, val gap: Period, val late: Period = gap)

/** Wofür eine Besorgung gebraucht wird und ab wann die App daran erinnert. */
enum class Phase(val key: String, val label: String, val from: String) {
    BEFORE("before", "Vor der Geburt", "E-84"),
    WEEKS("weeks", "Erste Wochen", "E-42"),
    SOLIDS("m6", "Ab etwa 6 Monaten", "B+150"),
    MOBILE("m9", "Ab etwa 9–12 Monaten", "B+240");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }
    }
}

/** Vorgaben der App. Quellen und Prüfdatum: docs/UNTERSUCHUNGEN.md */
object Catalog {
    val exams: List<ExamDef> = listOf(
        ExamDef("exam:su1", "Schwangerenuntersuchung 1 inkl. Labor", Span.Ssw(1, 16), kbg = true),
        ExamDef("exam:us1", "Ultraschall 1", Span.Ssw(8, 16)),
        ExamDef("exam:am", "Allgemein- und familienmedizinische Untersuchung", Span.Ssw(14, 20)),
        ExamDef("exam:gg", "Gesundheitsgespräch", Span.Ssw(14, 20)),
        ExamDef("exam:heb1", "Hebammenberatung 1", Span.Ssw(14, 20)),
        ExamDef("exam:su2", "Schwangerenuntersuchung 2", Span.Ssw(18, 22), kbg = true),
        ExamDef("exam:us2", "Ultraschall 2", Span.Ssw(18, 22)),
        ExamDef("exam:su3", "Schwangerenuntersuchung 3 inkl. Labor", Span.Ssw(24, 28), kbg = true),
        ExamDef("exam:heb2", "Hebammenberatung 2", Span.Ssw(24, 34)),
        ExamDef("exam:su4", "Schwangerenuntersuchung 4", Span.Ssw(30, 34), kbg = true),
        ExamDef("exam:us3", "Ultraschall 3", Span.Ssw(30, 34)),
        ExamDef("exam:su5", "Schwangerenuntersuchung 5", Span.Ssw(35, 38), kbg = true),
        ExamDef("exam:us4", "Ultraschall 4", Span.Ssw(35, 38)),
        ExamDef("exam:elternberatung", "Elternberatung", Span.UntilFirstBirthday,
            info = "In einer Familienberatungsstelle."),

        ExamDef("exam:ku1", "Kindesuntersuchung 1", Span.LifeWeek(1, 1), kbg = true, child = true),
        ExamDef("exam:hueft1", "Hüftultraschall 1", Span.LifeWeek(1, 1), child = true),
        ExamDef("exam:hoeren", "Hörscreening", Span.LifeWeek(1, 4), child = true),
        ExamDef("exam:ku2", "Kindesuntersuchung 2 inkl. Orthopädie", Span.LifeWeek(4, 7), kbg = true, child = true),
        ExamDef("exam:hueft2", "Hüftultraschall 2", Span.LifeWeek(6, 8), child = true),
        ExamDef("exam:ku3", "Kindesuntersuchung 3", Span.LifeMonth(3, 5), kbg = true, child = true),
        ExamDef("exam:ku4", "Kindesuntersuchung 4 inkl. HNO", Span.LifeMonth(7, 9), kbg = true, child = true),
        ExamDef("exam:ku5", "Kindesuntersuchung 5 inkl. Augen", Span.LifeMonth(10, 14), kbg = true, child = true),
        ExamDef("exam:ku6", "Kindesuntersuchung 6", Span.LifeMonth(22, 26), child = true),
        ExamDef("exam:augen", "Augenfachärztliche Untersuchung", Span.LifeMonth(22, 36), child = true),
        ExamDef("exam:ku7", "Kindesuntersuchung 7", Span.LifeMonth(34, 38), child = true),
        ExamDef("exam:ku8", "Kindesuntersuchung 8", Span.LifeMonth(46, 50), child = true),
        ExamDef("exam:ku9", "Kindesuntersuchung 9", Span.LifeMonth(58, 62), child = true),

        ExamDef("exam:combined", "Combined Test", Span.Gestation(77, 97), optional = true),
        ExamDef("exam:ets", "Sonografisches Ersttrimester-Screening", Span.Ssw(12, 14), optional = true),
        ExamDef("exam:praeeklampsie", "Präeklampsie-Screening", Span.Ssw(12, 14), optional = true,
            info = "Meist zusammen mit dem Ersttrimester-Screening."),
        ExamDef("exam:nipt", "NIPT", Span.Ssw(12, 14), optional = true,
            info = "Zeitfenster als Paket mit dem Ersttrimester-Screening. Einzeln mit der Ordination klären."),
        ExamDef("exam:organ", "Organscreening", Span.Gestation(133, 160), optional = true),
    )

    private fun vac(
        id: String, title: String, span: Span, free: Boolean?, info: String = "", after: After? = null,
        optional: Boolean = false, child: Boolean = true,
    ) = ExamDef("vac:$id", title, span, optional = optional, child = child, info = info, vaccine = true, free = free, after = after)

    private fun after(id: String, gap: Period, late: Period = gap) = After("vac:$id", gap, late)

    /** Quelle und Erläuterungen: docs/IMPFUNGEN.md */
    val vaccines: List<ExamDef> = listOf(
        vac("pertussis", "Keuchhusten (Schwangere)", Span.Ssw(27, 36), null, child = false,
            info = "In jeder Schwangerschaft empfohlen, unabhängig von der letzten Impfung. Schützt das Baby in den ersten Monaten."),
        vac("pertussis-umfeld", "Keuchhusten (enge Kontaktpersonen)", Span.Ssw(27, 36), null, child = false,
            info = "Für alle, die mit dem Neugeborenen Kontakt haben. Impfpass prüfen lassen, ob eine Auffrischung nötig ist. " +
                "Der Zeitraum ist ein Vorschlag der App."),

        vac("rsv", "RSV-Immunisierung", Span.Rsv, true,
            "Antikörper, keine klassische Impfung. Geburt Oktober bis März: in der ersten Lebenswoche. Geburt April bis September: " +
                "im Herbst vor der ersten Saison. Das kostenfreie Programm wird jede Saison neu festgelegt."),
        vac("6fach1", "6-fach-Impfung, 1. Dosis", Span.WeekToMonth(7, 3), true,
            "Diphtherie, Tetanus, Keuchhusten, Polio, Hib, Hepatitis B. Möglichst früh ab der vollendeten 6. Lebenswoche."),
        vac("pneu1", "Pneumokokken, 1. Dosis", Span.WeekToMonth(7, 3), true, "Frühgeborene werden nach einem anderen Schema geimpft."),
        vac("rota1", "Rotavirus, 1. Dosis", Span.WeekToMonth(7, 3), true,
            "Schluckimpfung. Je nach Impfstoff 2 oder 3 Dosen, die Serie muss bis zur 24. bzw. 32. Lebenswoche fertig sein."),
        vac("rota2", "Rotavirus, 2. Dosis", Span.LifeWeek(11, 24), true, "4 Wochen nach der 1. Dosis.",
            after("rota1", Period.ofWeeks(4))),
        vac("rota3", "Rotavirus, 3. Dosis", Span.LifeWeek(15, 32), true, "Nur beim Impfstoff RotaTeq nötig.",
            after("rota2", Period.ofWeeks(4)), optional = true),
        vac("menb1", "Meningokokken B, 1. Dosis", Span.LifeMonth(3, 5), false, "Möglichst früh ab dem vollendeten 2. Lebensmonat."),
        vac("6fach2", "6-fach-Impfung, 2. Dosis", Span.LifeMonth(4, 5), true, "2 Monate nach der 1. Dosis.",
            after("6fach1", Period.ofMonths(2))),
        vac("pneu2", "Pneumokokken, 2. Dosis", Span.LifeMonth(4, 5), true, "8 Wochen nach der 1. Dosis.",
            after("pneu1", Period.ofWeeks(8))),
        vac("menb2", "Meningokokken B, 2. Dosis", Span.LifeMonth(5, 7), false, "Frühestens 2 Monate nach der 1. Dosis.",
            after("menb1", Period.ofMonths(2))),
        vac("flu1", "Influenza, 1. Dosis", Span.Flu(), true, "Bei der ersten Impfung 2 Dosen, danach jährlich im Herbst."),
        vac("flu2", "Influenza, 2. Dosis", Span.Flu(28), true, "4 Wochen nach der 1. Dosis.", after("flu1", Period.ofWeeks(4))),
        vac("mmr1", "Masern-Mumps-Röteln, 1. Dosis", Span.LifeMonth(10, 12), true,
            "Unbedingt vor dem Start in Krippe oder Kindergarten."),
        vac("6fach3", "6-fach-Impfung, 3. Dosis", Span.LifeMonth(11, 12), true, "6 Monate nach der 2. Dosis.",
            after("6fach2", Period.ofMonths(6))),
        vac("pneu3", "Pneumokokken, 3. Dosis", Span.LifeMonth(12, 15), true, "Frühestens 6 Monate nach der 2. Dosis.",
            after("pneu2", Period.ofMonths(6))),
        vac("mmr2", "Masern-Mumps-Röteln, 2. Dosis", Span.LifeMonth(13, 15), true,
            "3 Monate nach der 1. Dosis. War diese erst nach dem 1. Geburtstag: frühestens 4 Wochen danach.",
            after("mmr1", Period.ofMonths(3), Period.ofWeeks(4))),
        vac("acwy", "Meningokokken ACWY", Span.LifeMonth(13, 13), false, "Eine Dosis, möglichst früh im 13. Lebensmonat."),
        vac("menb3", "Meningokokken B, 3. Dosis", Span.LifeMonth(13, 15), false, "Mindestens 6 Monate nach der 2. Dosis.",
            after("menb2", Period.ofMonths(6))),
        vac("var1", "Feuchtblattern (Varizellen), 1. Dosis", Span.LifeMonth(13, 24), false, "Ab dem 1. Geburtstag."),
        vac("var2", "Feuchtblattern (Varizellen), 2. Dosis", Span.LifeMonth(13, 24), false, "Am besten 6 Wochen nach der 1. Dosis.",
            after("var1", Period.ofWeeks(6))),
        vac("fsme", "FSME (Zecken)", Span.LifeMonth(13, 24), false, "Ab dem 1. Geburtstag, mehrere Teilimpfungen. Termine mit der Ordination planen."),
    )

    private val examById = (exams + vaccines).associateBy { it.id }

    /** Zeitfenster einer Untersuchung oder Impfung. Nach einer eingetragenen Vordosis zählt der Mindestabstand. */
    fun window(def: ExamDef, t: Timeline, items: Map<String, Record>): Window {
        val w = t.resolve(def.span)
        val after = def.after ?: return w
        val before = items[after.id] ?: return w
        if (before.deleted || ExamStatus.of(before[K.STATUS]) == ExamStatus.OPEN) return w
        val date = runCatching { LocalDate.parse(before[K.DATE]) }.getOrNull() ?: return w
        val late = date >= (t.birth ?: t.edd).plusYears(1)
        val start = maxOf(w.start, date.plus(if (late) after.late else after.gap))
        // Das Ende ist oft eine harte Altersgrenze und wird nie von selbst verlängert.
        return w.copy(start = start, end = maxOf(w.end, start))
    }
    fun exam(id: String): ExamDef? = examById[id]

    fun canSwitchOff(id: String): Boolean = exam(id)?.let { it.optional || it.vaccine } == true
    fun isActive(r: Record): Boolean = !canSwitchOff(r.id) || r[K.ACTIVE] == "1"

    const val GROUP_OFFICE = "Behörden & Arbeit"
    const val GROUP_EARLY = "Früh organisieren"
    const val GROUP_BAG = "Kliniktasche"

    private const val OE = "https://www.oesterreich.gv.at/de/themen/"
    private const val WORK = OE + "arbeit_beruf_und_pension/Karenz-und-Mutterschutz"
    private const val MONEY = OE + "familie_und_partnerschaft/finanzielle-unterstuetzungen/"
    private const val BIRTH = OE + "familie_und_partnerschaft/geburt-eines-kindes"

    private data class Task(val id: String, val title: String, val due: String, val note: String, val link: String)

    private val office = listOf(
        Task("arbeitgeber", "Schwangerschaft dem Arbeitgeber melden", "", "Mit errechnetem Geburtstermin.", WORK),
        Task("papamonat", "Papamonat beim Arbeitgeber ankündigen", "E-93",
            "Spätestens 3 Monate vor dem errechneten Geburtstermin.", WORK),
        Task("schutzfrist", "Beginn der Schutzfrist beim Arbeitgeber melden", "E-78",
            "In der 4. Woche vor Beginn der Schutzfrist. Diese beginnt in der Regel 8 Wochen vor dem Termin.", WORK),
        Task("wochengeld", "Wochengeld bei der Krankenkasse beantragen", "E-56",
            "Ab Beginn der Schutzfrist, mit ärztlicher Bestätigung des Geburtstermins.", MONEY),
        Task("geburtsurkunde", "Geburtsurkunde besorgen", "B+14", "Der Termin ist ein Vorschlag, keine Frist.", BIRTH),
        Task("papamonat2", "Antritt des Papamonats bekannt geben", "B+7", "Spätestens 1 Woche nach der Geburt.", WORK),
        Task("mitversicherung", "Kind mitversichern", "B+14", "Der Termin ist ein Vorschlag, keine Frist.", BIRTH),
        Task("familienbeihilfe", "Familienbeihilfe prüfen", "B+56",
            "Kommt meist ohne Antrag. Wenn kein Schreiben eintrifft, beim Finanzamt nachfragen. " +
                "Der Termin ist ein Vorschlag.", MONEY),
        Task("kbg", "Kinderbetreuungsgeld beantragen", "B+28",
            "Ab dem Tag der Geburt möglich, rückwirkend nur begrenzt. Der Termin ist ein Vorschlag. " +
                "Beilegen: Nachweise der 5 Schwangerenuntersuchungen und der 1. Kindesuntersuchung.",
            MONEY + "3/2"),
        Task("karenz", "Karenz beim Arbeitgeber melden", "B+56",
            "Bei Karenz direkt nach der Schutzfrist: spätestens 8 Wochen nach der Geburt.", WORK),
        Task("fzb", "Familienzeitbonus beantragen", "B+121",
            "Spätestens 121 Tage ab dem Tag der Geburt.", MONEY + "Seite.080623"),
        Task("kbg2", "Nachweise der Kindesuntersuchungen 2–5 an die Kasse schicken", "B+430",
            "Gleich nach der Kindesuntersuchung 5, spätestens bis zum 15. Lebensmonat. Fehlt ein Nachweis, werden 1.300 € abgezogen.",
            MONEY + "3/2/Seite.080625"),
    )

    private const val HINT = "Der Termin ist ein Vorschlag, keine Frist."
    private val early = listOf(
        Task("klinik", "Geburtsklinik aussuchen und anmelden", "E-196", HINT, ""),
        Task("hebamme", "Hebamme für das Wochenbett suchen", "E-189", HINT, ""),
        Task("influenza", "Influenza-Impfung mit der Ordination besprechen", "",
            "In der Grippesaison für Schwangere im 2. oder 3. Trimenon empfohlen.", ""),
        Task("kurs", "Geburtsvorbereitungskurs buchen", "E-140", HINT, ""),
        Task("betreuung", "Betreuungsplatz erkundigen und vormerken", "E-84", HINT, ""),
        Task("kinderarzt", "Kinderärztin oder Kinderarzt suchen", "E-70", HINT, ""),
    )

    private val bag = listOf(
        "Eltern-Kind-Pass", "Ausweis und E-Card", "Dokumente für die Geburtsurkunde", "Bequeme Kleidung",
        "Stilltops oder weite Shirts", "Hausschuhe und warme Socken", "Kulturbeutel", "Handy-Ladekabel",
        "Snacks und Getränke", "Kleidung fürs Baby zum Heimfahren", "Babyschale fürs Auto",
    )

    // Neue Einträge nur hinten anfügen: Die Position ist Teil der ID.
    private val shopping = mapOf(
        "Schlafen" to listOf("Babybett oder Beistellbett", "Matratze", "Spannleintücher", "Schlafsäcke", "Babyphone", "Größerer Schlafsack"),
        "Kleidung" to listOf("Bodys 50/56 und 62/68", "Strampler", "Mützchen und Söckchen", "Jacke oder Overall", "Erste Schuhe"),
        "Wickeln & Pflege" to listOf("Wickelplatz", "Windeln", "Feuchttücher", "Babybadewanne", "Fieberthermometer", "Nagelschere", "Nasensauger"),
        "Füttern" to listOf("Stillkissen", "Fläschchen", "Spucktücher", "Hochstuhl", "Lätzchen", "Breischalen und Löffel"),
        "Unterwegs" to listOf("Kinderwagen", "Babyschale", "Tragehilfe", "Wickeltasche", "Größerer Kindersitz"),
        "Sicherheit" to listOf("Steckdosenschutz", "Treppenschutzgitter"),
    )

    private val phases = mapOf(
        Phase.WEEKS to setOf("Babyphone", "Tragehilfe", "Nagelschere", "Nasensauger"),
        Phase.SOLIDS to setOf("Hochstuhl", "Lätzchen", "Breischalen und Löffel", "Steckdosenschutz", "Treppenschutzgitter"),
        Phase.MOBILE to setOf("Größerer Schlafsack", "Erste Schuhe", "Größerer Kindersitz"),
    )
    private fun phase(title: String) = phases.entries.firstOrNull { title in it.value }?.key ?: Phase.BEFORE

    private fun rec(id: String, type: String, vararg f: Pair<String, String>) =
        Record(id, type, f.filter { it.second.isNotEmpty() }.associate { (k, v) -> k to Field(v, 0) })

    /** Vorgaben mit fester ID, damit beide Handys dieselben Einträge meinen. */
    val base: Map<String, Record> = buildList {
        exams.forEach { add(rec(it.id, Types.EXAM, K.TITLE to it.title)) }
        vaccines.forEach { add(rec(it.id, Types.EXAM, K.TITLE to it.title, K.ACTIVE to if (it.optional) "" else "1")) }
        (early.map { it to GROUP_EARLY } + office.map { it to GROUP_OFFICE }).forEach { (it, group) ->
            add(rec("task:${it.id}", Types.TASK, K.TITLE to it.title, K.GROUP to group, K.DUE to it.due,
                K.NOTE to it.note, K.LINK to it.link))
        }
        bag.forEachIndexed { i, t -> add(rec("bag:$i", Types.TASK, K.TITLE to t, K.GROUP to GROUP_BAG)) }
        shopping.entries.forEachIndexed { g, (group, items) ->
            items.forEachIndexed { i, t -> add(rec("shop:$g-$i", Types.SHOPPING, K.TITLE to t, K.GROUP to group, K.PHASE to phase(t).key)) }
        }
    }.associateBy { it.id }

    /** Vorgaben plus eigene Änderungen: das, was die App anzeigt. */
    fun effective(store: Store): Map<String, Record> =
        Merge.stores(Store(records = base), store).records
}
