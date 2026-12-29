package at.sprout.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMAN)
private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.GERMAN)

fun Record.date(): LocalDate? = runCatching { LocalDate.parse(this[K.DATE]) }.getOrNull()
fun newId() = java.util.UUID.randomUUID().toString()

private val Record.isEvent get() = type == Types.EXAM || type == Types.APPOINTMENT

@Composable
private fun rememberToday(): LocalDate = LocalDate.now()

@Composable
fun Banner(text: String) = Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
    Text(text, Modifier.fillMaxWidth().padding(16.dp, 10.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun Header(text: String) = Text(
    text, Modifier.padding(top = 16.dp, bottom = 4.dp),
    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
)

@Composable
fun ScreenList(content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize().testTag("list"),
    contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

@Composable
fun RowCard(title: String, sub: String, onClick: () -> Unit, highlight: Boolean = false, leading: (@Composable () -> Unit)? = null, done: Boolean = false) {
    Card(
        onClick, Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(title.ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (done) TextDecoration.LineThrough else null)
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

fun eventText(r: Record) = listOfNotNull(
    r.date()?.let { "${it.format(weekday)} ${it.de()}" }, r[K.TIME].ifBlank { null }, r[K.DOCTOR].ifBlank { null }, r[K.PLACE].ifBlank { null },
).joinToString(" · ")

fun periodText(r: Record): String {
    val from = r.date() ?: return r[K.ASSIGNEE]
    val to = Agenda.end(r) ?: from
    val days = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1
    return listOf(r[K.ASSIGNEE], "${from.de()} – ${to.de()}", if (days == 1L) "1 Tag" else "$days Tage").filter { it.isNotBlank() }.joinToString(" · ")
}

fun examText(r: Record, t: Timeline, items: Map<String, Record>): String {
    val status = ExamStatus.of(r[K.STATUS])
    val def = Catalog.exam(r.id) ?: return status.label
    val w = Catalog.window(def, t, items)
    val window = "${def.span.label}: ${w.start.de()} – ${w.end.de()}" + if (w.estimated) " (geschätzt)" else ""
    val booked = if (status == ExamStatus.BOOKED) eventText(r) else ""
    return listOf(window, if (booked.isEmpty()) status.label else "${status.label}: $booked").joinToString("\n")
}

fun taskDue(r: Record, t: Timeline): LocalDate? = r[K.DUE].takeIf { it.isNotBlank() }?.let(t::due)

// ---------- Vorsorge ----------

@Composable
fun ExamsScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) = Box(Modifier.fillMaxSize()) {
    var vaccines by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            FilterChip(!vaccines, { vaccines = false }, { Text("Untersuchungen") }, Modifier.testTag("exams"))
            FilterChip(vaccines, { vaccines = true }, { Text("Impfungen") }, Modifier.testTag("vaccines"))
        }
        key(vaccines) { ExamList(items, t, vaccines, open) }
    }
    if (!vaccines) AddButton { add(Editing(newId(), Types.APPOINTMENT, mapOf(K.MEDICAL to "1"))) }
}

@Composable
private fun SectionHeader(label: String, count: Int, isOpen: Boolean, tag: String, toggle: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = if (isOpen) "Zuklappen" else "Aufklappen", onClick = toggle).testTag(tag).heightIn(min = 52.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Icon(if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, Modifier.padding(start = 8.dp))
}

@Composable
private fun ExamList(items: List<Record>, t: Timeline, vaccines: Boolean, open: (Record) -> Unit) {
    val byId = remember(items) { items.associateBy { it.id } }
    val today = rememberToday()
    val sections = remember(items, today) { Care.sections(byId, vaccines, t, today) }
    // Gemerkt wird, was vom Ausgangszustand abweicht.
    var toggled by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp)) {
        if (!vaccines) item {
            val kbg = Catalog.exams.filter { it.kbg }
            val done = kbg.count { ExamStatus.of(byId[it.id]?.get(K.STATUS).orEmpty()) >= ExamStatus.DONE }
            Text("Fürs Kinderbetreuungsgeld: $done von ${kbg.size} durchgeführt", Modifier.padding(vertical = 8.dp).testTag("kbg"))
        }
        sections.forEach { (s, rows) ->
            val isOpen = s.open != (s.name in toggled)
            item(s.name) {
                SectionHeader(s.label, rows.size, isOpen, "care-${s.name}") { toggled = if (s.name in toggled) toggled - s.name else toggled + s.name }
            }
            if (isOpen) items(rows, { it.id }) { CareRow(it, s, t, byId) { open(it) } }
            item("line-${s.name}") { HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant) }
        }
        item { Text(if (vaccines) "Nach dem Impfplan Österreich 2026/2027. Was für euer Kind gilt, entscheidet die Ärztin oder der Arzt."
            else "€ = Voraussetzung für das Kinderbetreuungsgeld in voller Höhe. Verbindlich ist, was eure Ordination und die Krankenkasse sagen.",
            Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun CareRow(r: Record, s: Care.Section, t: Timeline, items: Map<String, Record>, onClick: () -> Unit) {
    val def = Catalog.exam(r.id)
    val sub = when {
        s == Care.Section.DONE -> listOf(r.date()?.de().orEmpty(), if (r.type == Types.APPOINTMENT) "Erledigt" else ExamStatus.of(r[K.STATUS]).label, r[K.DOCTOR]).filter { it.isNotBlank() }.joinToString(" · ")
        s == Care.Section.BOOKED -> eventText(r).ifEmpty { "Datum fehlt" }
        def == null -> "Datum eintragen, sobald der Termin vereinbart ist"
        s == Care.Section.OFF -> def.span.label
        else -> Catalog.window(def, t, items).let { w -> (if (s == Care.Section.NOW) "Bis ${w.end.de()}" else "${w.start.de()} – ${w.end.de()}") + (if (w.estimated) " (geschätzt)" else "") } + " · ${def.span.label}"
    }
    val cost = if (def?.vaccine != true || s == Care.Section.DONE) "" else when (def.free) { true -> " · kostenfrei"; false -> " · selbst zu zahlen"; else -> " · Kosten erfragen" }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r[K.TITLE].ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.bodyLarge, color = if (s == Care.Section.DONE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            Text(sub + cost, style = MaterialTheme.typography.bodyMedium, color = if (s == Care.Section.MISSED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (def?.kbg == true) Text("€", Modifier.padding(horizontal = 8.dp).semantics { contentDescription = "Zählt fürs Kinderbetreuungsgeld" }, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

// ---------- Plan ----------

private enum class PlanView(val label: String) { PATH("Zeitstrahl"), MONTH("Monat"), CARE("Vorsorge") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) {
    var view by rememberSaveable { mutableStateOf(PlanView.PATH) }
    val today = rememberToday()
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    val views = rememberSaveableStateHolder()
    val byId = remember(items) { items.associateBy { it.id } }
    Box(Modifier.fillMaxSize()) {
        Column {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                PlanView.entries.forEach { v ->
                    SegmentedButton(view == v, { view = v }, SegmentedButtonDefaults.itemShape(v.ordinal, 3), Modifier.testTag("plan-${v.name}"), icon = {}) { Text(v.label) }
                }
            }
            views.SaveableStateProvider(view.name) {
                when (view) {
                    PlanView.PATH -> GanttView(byId, t, today, open)
                    PlanView.MONTH -> MonthView(items, t, today, LocalDate.parse(selected), { selected = "$it" }, open)
                    PlanView.CARE -> ExamsScreen(items, t, open, add)
                }
            }
        }
        if (view != PlanView.CARE) AddMenu(NewEntry.plan, if (view == PlanView.MONTH) selected else "", add)
    }
}

/** Öffnet einen Eintrag direkt; bei mehreren in einem Besuch zuerst die Liste zum Auswählen. */
@Composable
fun rememberVisit(items: Map<String, Record>, open: (Record) -> Unit): (List<Record>) -> Unit {
    var ids by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val rows = ids.mapNotNull { items[it] }.filter { !it.deleted }
    if (rows.isNotEmpty()) AlertDialog(
        { ids = emptyList() }, confirmButton = { TextButton({ ids = emptyList() }) { Text("Schließen") } },
        title = { Text("Ein Besuch, ${rows.size} Einträge") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("visit")) {
                Text(eventText(rows.first()), Modifier.padding(bottom = 8.dp))
                rows.forEach { r ->
                    HorizontalDivider()
                    Text(r[K.TITLE], Modifier.fillMaxWidth().clickable { ids = emptyList(); open(r) }.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
    )
    return { list -> if (list.size == 1) open(list.single()) else ids = list.map { it.id } }
}

/** Was man anlegen kann, mit einer Erklärung statt nur einem Wort. */
enum class NewEntry(val label: String, val hint: String, val type: String) {
    APPOINTMENT("Termin", "Fester Tag, z. B. Arzt, Beratung oder Kurs", Types.APPOINTMENT),
    TASK("Aufgabe", "Bis zu einem Tag zu erledigen", Types.TASK),
    SHOPPING("Besorgung", "Etwas zum Kaufen oder Ausleihen", Types.SHOPPING),
    QUESTION("Frage", "Für den nächsten Arzttermin", Types.QUESTION),
    NOTE("Notiz", "Freier Text", Types.NOTE);

    companion object {
        val plan = listOf(APPOINTMENT, TASK)
    }
}

/** Plus-Knopf mit Auswahl; [day] ist der im Kalender gewählte Tag oder leer. */
@Composable
fun BoxScope.AddMenu(kinds: List<NewEntry>, day: String, add: (Editing) -> Unit) = Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
    var menu by remember { mutableStateOf(false) }
    FloatingActionButton({ menu = true }, Modifier.testTag("new")) { Icon(Icons.Default.Add, "Neuer Eintrag") }
    DropdownMenu(menu, { menu = false }) {
        kinds.forEach { k ->
            DropdownMenuItem({
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(k.label, style = MaterialTheme.typography.bodyLarge)
                    Text(k.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }, {
                menu = false
                add(Editing(newId(), k.type, if (day.isEmpty()) emptyMap() else mapOf((if (k == NewEntry.TASK) K.DUE else K.DATE) to day)))
            }, Modifier.testTag("new-${k.type}"))
        }
    }
}

@Composable
fun BoxScope.AddButton(onClick: () -> Unit) = FloatingActionButton(
    onClick, Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add"),
) { Icon(Icons.Default.Add, "Hinzufügen") }

private const val PAGES = 1200 // hundert Jahre

private class MonthData(val events: Map<LocalDate, List<Record>>, val due: Map<LocalDate, List<Record>>, val periods: List<Record>)

/** Monate zum Wischen. Der gewählte Tag wandert mit. */
@Composable
private fun MonthView(items: List<Record>, t: Timeline, today: LocalDate, selected: LocalDate, select: (LocalDate) -> Unit, open: (Record) -> Unit) {
    val anchor = remember { YearMonth.from(today) }
    fun month(page: Int) = anchor.plusMonths(page - PAGES / 2L)
    fun page(d: LocalDate) = PAGES / 2 + java.time.temporal.ChronoUnit.MONTHS.between(anchor, YearMonth.from(d)).toInt()
    fun day(m: YearMonth) = if (YearMonth.from(selected) == m) selected else if (YearMonth.from(today) == m) today else m.atDay(1)
    // Einmal für alle Seiten sortiert, damit beim Wischen nichts gerechnet werden muss.
    val data = remember(items, t) {
        MonthData(
            items.filter { it.isEvent }.mapNotNull { r -> r.date()?.let { it to r } }.groupBy({ it.first }, { it.second }),
            // Auch Aufgaben und Besorgungen mit Datum
            items.filter { it.type == Types.TASK || it.type == Types.SHOPPING }.mapNotNull { r -> taskDue(r, t)?.let { it to r } }.groupBy({ it.first }, { it.second }),
            items.filter { it.type == Types.PERIOD },
        )
    }
    val openVisit = rememberVisit(remember(items) { items.associateBy { it.id } }, open)
    val pager = rememberPagerState(page(selected)) { PAGES }
    val pick by rememberUpdatedState { p: Int -> select(day(month(p))) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { pick(it) } }
    // Ein Tag des Nachbarmonats wurde angetippt.
    LaunchedEffect(selected) { if (!pager.isScrollInProgress && page(selected) != pager.currentPage) pager.animateScrollToPage(page(selected)) }
    Column {
        MonthHeader(pager, page(today), ::month) { select(today) }
        HorizontalPager(pager, Modifier.weight(1f).testTag("pager"), beyondViewportPageCount = 1) { p -> MonthPage(data, today, month(p), day(month(p)), select, open, openVisit) }
    }
}

@Composable
private fun MonthHeader(pager: PagerState, todayPage: Int, month: (Int) -> YearMonth, toToday: () -> Unit) {
    val scope = rememberCoroutineScope()
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Voriger Monat") }
        Text(month(pager.currentPage).format(monthFormat), Modifier.weight(1f).testTag("month-title"), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        if (todayPage != pager.currentPage) TextButton(toToday) { Text("Heute") }
        IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Nächster Monat") }
    }
}

/** Ein Tag: bewusst nur ein Text, Hintergrund und Punkt werden gezeichnet. */
@Composable
private fun DayCell(d: LocalDate, month: YearMonth, today: LocalDate, selected: Boolean, events: Int, due: Int, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dot = if (events > 0) scheme.primary else scheme.tertiary
    Text(
        "${d.dayOfMonth}",
        modifier.height(48.dp).clickable(onClick = onClick).drawBehind {
            val inset = 2.dp.toPx()
            if (selected) drawRoundRect(scheme.primaryContainer, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), CornerRadius(12.dp.toPx()))
            if (events + due > 0) drawCircle(dot, 3.dp.toPx(), Offset(size.width / 2, size.height - 9.dp.toPx()))
        }.semantics { val n = events + due; if (n > 0) contentDescription = "${d.de()}, " + if (n == 1) "1 Eintrag" else "$n Einträge" }
            .padding(top = 9.dp),
        textAlign = TextAlign.Center, fontWeight = if (d == today) FontWeight.Bold else null,
        color = if (d == today) scheme.primary else if (YearMonth.from(d) != month) scheme.outline else scheme.onSurface,
    )
}

@Composable
private fun MonthPage(
    data: MonthData, today: LocalDate, month: YearMonth, selected: LocalDate,
    select: (LocalDate) -> Unit, open: (Record) -> Unit, openVisit: (List<Record>) -> Unit,
) {
    val (events, due) = data.events to data.due
    val first = month.atDay(1).let { it.minusDays(it.dayOfWeek.value - 1L) }
    ScreenList {
        item {
            Column {
                Row { (0L..6L).forEach { Text(first.plusDays(it).format(weekday), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium) } }
                (0L..5L).forEach { w ->
                    Row { (0L..6L).forEach { i ->
                        val d = first.plusDays(w * 7 + i)
                        DayCell(d, month, today, d == selected, events[d].orEmpty().size, due[d].orEmpty().size, Modifier.weight(1f)) { select(d) }
                    } }
                }
            }
        }
        item { Header(selected.de()) }
        val list = events[selected].orEmpty().sortedBy { it[K.TIME] }
        val periods = data.periods.filter { r -> r.date()?.let { selected >= it && selected <= (Agenda.end(r) ?: it) } == true }
        val tasks = due[selected].orEmpty().sortedBy { it[K.TITLE] }
        if (list.isEmpty() && periods.isEmpty() && tasks.isEmpty()) item { Text("Nichts eingetragen") }
        items(Agenda.visits(list), { it.first().id }) { v ->
            val r = v.first()
            RowCard(v.joinToString(", ") { it[K.TITLE] }, listOf(if (r[K.MEDICAL] == "1") "Arzttermin" else "", eventText(r), r[K.GROUP]).filter(String::isNotBlank).joinToString(" · "), { openVisit(v) }, done = Agenda.isDone(r))
        }
        items(tasks, { it.id }) { r ->
            RowCard(r[K.TITLE], listOf(if (r.type == Types.TASK) "Aufgabe, fällig" else "Besorgung, fällig", r[K.ASSIGNEE]).filter { it.isNotBlank() }.joinToString(" · "), { open(r) }, done = Agenda.isDone(r))
        }
        items(periods, { it.id }) { RowCard(it[K.TITLE], periodText(it), { open(it) }) }
    }
}

// ---------- Listen ----------

private enum class ListTab(val label: String, val type: String) {
    SHOPPING("Besorgungen", Types.SHOPPING), TASKS("Aufgaben", Types.TASK), QUESTIONS("Fragen", Types.QUESTION)
}

@Composable
private fun ListRow(r: Record, sub: String, people: List<String>, open: (Record) -> Unit) {
    val repo = LocalContext.current.repo
    val done = Agenda.isDone(r)
    Row(Modifier.fillMaxWidth().clickable { open(r) }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(done, { repo.editWithUndo(r, mapOf(K.DONE to if (it) "1" else ""), if (it) "Erledigt" else "Wieder offen") }, Modifier.testTag("check-${r.id}"))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(r[K.TITLE].ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.bodyLarge, textDecoration = if (done) TextDecoration.LineThrough else null)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        People(r[K.ASSIGNEE], people)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(ListTab.SHOPPING) }
    val repo = LocalContext.current.repo
    var mine by rememberMine()
    val rows = items.filter { it.type == tab.type && (!mine || tab == ListTab.QUESTIONS || Agenda.isMine(it, repo.prefs.myName)) }
    val byId = remember(items) { items.associateBy { it.id } }
    val names = remember(items) { people(items) }
    val sections = when (tab) {
        ListTab.SHOPPING -> Lists.shopping(rows, t)
        ListTab.TASKS -> Lists.tasks(rows, t, LocalDate.now())
        ListTab.QUESTIONS -> Lists.questions(rows, byId)
    }
    // Gemerkt wird, was vom Ausgangszustand abweicht.
    var toggled by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Box(Modifier.fillMaxSize()) {
        Column {
            PrimaryTabRow(tab.ordinal) {
                ListTab.entries.forEach { l -> Tab(l == tab, { tab = l }, Modifier.testTag("list-${l.name}"), text = { Text(l.label) }) }
            }
            key(tab) { LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp)) {
                if (tab == ListTab.QUESTIONS) {
                    if (rows.isEmpty()) item { Text("Sammelt hier Fragen für eure Termine. Beim Termin erscheinen sie zum Abhaken.", Modifier.padding(top = 16.dp)) }
                } else item {
                    val total = rows.sumOf { price(it[K.PRICE]) }
                    val spent = rows.filter(Agenda::isDone).sumOf { price(it[K.PRICE]) }
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${rows.count(Agenda::isDone)} von ${rows.size} erledigt" + if (total > 0) "\nBudget ${euro(total)}, ausgegeben ${euro(spent)}" else "",
                            Modifier.weight(1f).testTag("budget"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MineChip(mine) { mine = it }
                    }
                }
                sections.forEachIndexed { n, s ->
                    val id = "${tab.name}-${s.label}"
                    val isOpen = s.open != (id in toggled)
                    item("head-$n") { SectionHeader(s.label, s.rows.size, isOpen, "sec-${s.label}") { toggled = if (id in toggled) toggled - id else toggled + id } }
                    if (isOpen) s.rows.forEachIndexed { i, r ->
                        val group = r[K.GROUP]
                        // Kategorien als kleine Zwischenzeile; bei Aufgaben stehen sie in der Zeile selbst.
                        if (tab == ListTab.SHOPPING && (i == 0 || !s.rows[i - 1][K.GROUP].equals(group, true))) item("group-$n-$i") {
                            Text(group.ifBlank { "Ohne Kategorie" }, Modifier.padding(start = 12.dp, top = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        item(r.id) {
                            val sub = listOfNotNull(
                                "Wichtig".takeIf { r[K.PRIORITY] == "Hoch" },
                                taskDue(r, t)?.let { "Bis ${it.de()}" },
                                group.takeIf { it.isNotBlank() && tab != ListTab.SHOPPING && it != s.label },
                                byId[r[K.EVENT]]?.takeIf { tab == ListTab.QUESTIONS && it[K.TITLE] != s.label }?.get(K.TITLE),
                                r[K.NOTE].lineSequence().first().take(80).takeIf { tab == ListTab.QUESTIONS && it.isNotBlank() },
                                r[K.ORIGIN].ifBlank { null },
                                price(r[K.PRICE]).takeIf { it > 0 }?.let(::euro),
                            ).joinToString(" · ")
                            ListRow(r, sub, names, open)
                        }
                    }
                    item("line-$n") { HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant) }
                }
            } }
        }
        AddButton { add(Editing(newId(), tab.type)) }
    }
}

fun price(s: String): Double = s.replace(',', '.').toDoubleOrNull() ?: 0.0
fun euro(d: Double): String = String.format(Locale.GERMAN, "%,.2f €", d)
