package at.sprout.core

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
)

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

    private val examById = exams.associateBy { it.id }
    fun exam(id: String): ExamDef? = examById[id]

    fun isActive(r: Record): Boolean = exam(r.id)?.optional != true || r[K.ACTIVE] == "1"

    const val GROUP_OFFICE = "Behörden & Arbeit"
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

    private val bag = listOf(
        "Eltern-Kind-Pass", "Ausweis und E-Card", "Dokumente für die Geburtsurkunde", "Bequeme Kleidung",
        "Stilltops oder weite Shirts", "Hausschuhe und warme Socken", "Kulturbeutel", "Handy-Ladekabel",
        "Snacks und Getränke", "Kleidung fürs Baby zum Heimfahren", "Babyschale fürs Auto",
    )

    private val shopping = mapOf(
        "Schlafen" to listOf("Babybett oder Beistellbett", "Matratze", "Spannleintücher", "Schlafsäcke"),
        "Kleidung" to listOf("Bodys 50/56 und 62/68", "Strampler", "Mützchen und Söckchen", "Jacke oder Overall"),
        "Wickeln & Pflege" to listOf("Wickelplatz", "Windeln", "Feuchttücher", "Babybadewanne", "Fieberthermometer"),
        "Füttern" to listOf("Stillkissen", "Fläschchen", "Spucktücher"),
        "Unterwegs" to listOf("Kinderwagen", "Babyschale", "Tragehilfe", "Wickeltasche"),
    )

    private fun rec(id: String, type: String, vararg f: Pair<String, String>) =
        Record(id, type, f.filter { it.second.isNotEmpty() }.associate { (k, v) -> k to Field(v, 0) })

    /** Vorgaben mit fester ID, damit beide Handys dieselben Einträge meinen. */
    val base: Map<String, Record> = buildList {
        exams.forEach { add(rec(it.id, Types.EXAM, K.TITLE to it.title)) }
        office.forEach {
            add(rec("task:${it.id}", Types.TASK, K.TITLE to it.title, K.GROUP to GROUP_OFFICE, K.DUE to it.due,
                K.NOTE to it.note, K.LINK to it.link))
        }
        bag.forEachIndexed { i, t -> add(rec("bag:$i", Types.TASK, K.TITLE to t, K.GROUP to GROUP_BAG)) }
        shopping.entries.forEachIndexed { g, (group, items) ->
            items.forEachIndexed { i, t -> add(rec("shop:$g-$i", Types.SHOPPING, K.TITLE to t, K.GROUP to group)) }
        }
    }.associateBy { it.id }

    /** Vorgaben plus eigene Änderungen: das, was die App anzeigt. */
    fun effective(store: Store): Map<String, Record> =
        Merge.stores(Store(records = base), store).records
}
