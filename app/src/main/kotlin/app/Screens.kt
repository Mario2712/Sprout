package at.sprout.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import at.sprout.core.*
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
fun ExamsScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit) {
    var vaccines by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            FilterChip(!vaccines, { vaccines = false }, { Text("Untersuchungen") }, Modifier.testTag("exams"))
            FilterChip(vaccines, { vaccines = true }, { Text("Impfungen") }, Modifier.testTag("vaccines"))
        }
        key(vaccines) { ExamList(items, t, vaccines, open) }
    }
}

@Composable
private fun ExamList(items: List<Record>, t: Timeline, vaccines: Boolean, open: (Record) -> Unit) {
    val byId = items.associateBy { it.id }
    val today = rememberToday()
    val groups = if (vaccines) listOf(
        "Vor der Geburt" to Catalog.vaccines.filter { !it.child },
        "Fürs Baby" to Catalog.vaccines.filter { it.child },
    ) else listOf(
        "Schwangerschaft" to Catalog.exams.filter { !it.child && !it.optional },
        "Optional (Selbstzahler)" to Catalog.exams.filter { it.optional },
        "Kind" to Catalog.exams.filter { it.child },
    )
    val own = if (vaccines) emptyList() else items.filter { it.type == Types.EXAM && Catalog.exam(it.id) == null }
    ScreenList {
        if (!vaccines) item {
            val kbg = Catalog.exams.filter { it.kbg }
            val done = kbg.count { ExamStatus.of(byId[it.id]?.get(K.STATUS).orEmpty()) >= ExamStatus.DONE }
            Text("Fürs Kinderbetreuungsgeld: $done von ${kbg.size} durchgeführt", Modifier.padding(vertical = 8.dp).testTag("kbg"))
        }
        groups.forEach { (name, defs) ->
            item(name) { Header(name) }
            items(defs.filter { it.id in byId }, { it.id }) { def ->
                val r = byId.getValue(def.id)
                val off = !Catalog.isActive(r)
                val status = ExamStatus.of(r[K.STATUS])
                RowCard(
                    r[K.TITLE] + if (def.kbg) "  €" else "",
                    if (off) "Nicht eingeplant · ${def.span.label}" else examText(r, t, byId) + when {
                        !def.vaccine -> ""
                        def.free == true -> " · kostenfrei"
                        def.free == false -> " · selbst zu zahlen"
                        else -> " · Kosten erfragen"
                    },
                    { open(r) },
                    highlight = !off && status == ExamStatus.OPEN && Catalog.window(def, t, byId).contains(today),
                    done = status >= ExamStatus.DONE,
                )
            }
        }
        if (own.isNotEmpty()) {
            item { Header("Eigene") }
            items(own, { it.id }) { RowCard(it[K.TITLE], eventText(it), { open(it) }) }
        }
        item { Text(if (vaccines) "Nach dem Impfplan Österreich 2026/2027. Was für euer Kind gilt, entscheidet die Ärztin oder der Arzt."
            else "€ = Voraussetzung für das Kinderbetreuungsgeld in voller Höhe. Verbindlich ist, was eure Ordination und die Krankenkasse sagen.", style = MaterialTheme.typography.bodySmall) }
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
    Box(Modifier.fillMaxSize()) {
        Column {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                PlanView.entries.forEach { v ->
                    SegmentedButton(view == v, { view = v }, SegmentedButtonDefaults.itemShape(v.ordinal, 3), Modifier.testTag("plan-${v.name}"), icon = {}) { Text(v.label) }
                }
            }
            views.SaveableStateProvider(view.name) {
                when (view) {
                    PlanView.PATH -> GanttView(items.associateBy { it.id }, t, today, open)
                    PlanView.MONTH -> MonthView(items, t, today, LocalDate.parse(selected), { selected = "$it" }, open)
                    PlanView.CARE -> ExamsScreen(items, t, open)
                }
            }
        }
        if (view != PlanView.CARE) AddButton { add(Editing(newId(), Types.APPOINTMENT, mapOf(K.DATE to if (view == PlanView.PATH) "$today" else selected))) }
    }
}

@Composable
fun BoxScope.AddButton(onClick: () -> Unit) = FloatingActionButton(
    onClick, Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add"),
) { Icon(Icons.Default.Add, "Hinzufügen") }

@Composable
private fun MonthView(items: List<Record>, t: Timeline, today: LocalDate, selected: LocalDate, select: (LocalDate) -> Unit, open: (Record) -> Unit) {
    val month = YearMonth.from(selected)
    val events = items.filter { it.isEvent }.mapNotNull { r -> r.date()?.let { it to r } }.groupBy({ it.first }, { it.second })
    // Auch Aufgaben und Besorgungen mit Datum
    val due = items.filter { it.type == Types.TASK || it.type == Types.SHOPPING }.mapNotNull { r -> taskDue(r, t)?.let { it to r } }.groupBy({ it.first }, { it.second })
    val first = month.atDay(1).let { it.minusDays(it.dayOfWeek.value - 1L) }
    ScreenList {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ select(month.minusMonths(1).atDay(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Voriger Monat") }
                Text(month.format(monthFormat), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton({ select(month.plusMonths(1).atDay(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Nächster Monat") }
            }
            Row { (0L..6L).forEach { Text(first.plusDays(it).format(weekday), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium) } }
            (0L..5L).map { first.plusWeeks(it) }.filter { YearMonth.from(it) <= month }.forEach { week ->
                Row {
                    (0L..6L).map { week.plusDays(it) }.forEach { d ->
                        val color = if (d == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        Column(
                            Modifier.weight(1f).height(48.dp).padding(2.dp).clip(RoundedCornerShape(12.dp)).background(color)
                                .clickable { select(d) }
                                .semantics(mergeDescendants = true) { val n = events[d].orEmpty().size + due[d].orEmpty().size; if (n > 0) contentDescription = "${d.de()}, " + if (n == 1) "1 Eintrag" else "$n Einträge" },
                            Arrangement.Center, Alignment.CenterHorizontally,
                        ) {
                            Text("${d.dayOfMonth}", fontWeight = if (d == today) FontWeight.Bold else null, color = when {
                                d == today -> MaterialTheme.colorScheme.primary
                                YearMonth.from(d) != month -> MaterialTheme.colorScheme.outline
                                else -> MaterialTheme.colorScheme.onSurface
                            })
                            Box(Modifier.size(6.dp).clip(CircleShape).background(if (d in events) MaterialTheme.colorScheme.primary else if (d in due) MaterialTheme.colorScheme.tertiary else color))
                        }
                    }
                }
            }
        }
        item { Header(selected.de()) }
        val list = events[selected].orEmpty().sortedBy { it[K.TIME] }
        val periods = items.filter { r -> r.type == Types.PERIOD && r.date()?.let { selected >= it && selected <= (Agenda.end(r) ?: it) } == true }
        val tasks = due[selected].orEmpty().sortedBy { it[K.TITLE] }
        if (list.isEmpty() && periods.isEmpty() && tasks.isEmpty()) item { Text("Nichts eingetragen") }
        items(list, { it.id }) { RowCard(it[K.TITLE], listOf(eventText(it), it[K.GROUP]).filter(String::isNotBlank).joinToString(" · "), { open(it) }) }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(ListTab.SHOPPING) }
    val repo = LocalContext.current.repo
    var mine by rememberMine()
    val rows = items.filter { it.type == tab.type && (!mine || tab == ListTab.QUESTIONS || Agenda.isMine(it, repo.prefs.myName)) }
    Box(Modifier.fillMaxSize()) {
        Column {
            PrimaryTabRow(tab.ordinal) {
                ListTab.entries.forEach { l -> Tab(l == tab, { tab = l }, Modifier.testTag("list-${l.name}"), text = { Text(l.label) }) }
            }
            ScreenList {
                if (tab == ListTab.SHOPPING) item {
                    val all = rows.sumOf { price(it[K.PRICE]) }
                    val done = rows.filter { it[K.DONE] == "1" }.sumOf { price(it[K.PRICE]) }
                    Text("${rows.count { it[K.DONE] == "1" }} von ${rows.size} erledigt · Budget ${euro(all)}, davon ausgegeben ${euro(done)}",
                        Modifier.padding(top = 12.dp).testTag("budget"))
                }
                if (tab == ListTab.QUESTIONS && rows.isEmpty()) item {
                    Text("Sammelt hier Fragen für die nächste Untersuchung. Beim Termin erscheinen sie zum Abhaken.", Modifier.padding(top = 16.dp))
                }
                if (tab != ListTab.QUESTIONS) item { MineChip(mine) { mine = it } }
                val groups = if (tab == ListTab.TASKS) Agenda.tasks(rows, t, LocalDate.now()).toMap()
                else if (tab == ListTab.SHOPPING) {
                    // Nach Zeitpunkt; Eigenes ohne Angabe steht oben.
                    rows.groupBy { Phase.of(it[K.PHASE]) }.toList().sortedBy { it.first?.ordinal ?: -1 }
                        .associate { (p, list) -> (p?.label ?: "Ohne Zeitpunkt") to list }
                } else rows.groupBy { it[K.GROUP].ifBlank { "Allgemein" } }
                groups.forEach { (g, list) ->
                    if (g.isNotEmpty()) item("g$g") { Header(g) }
                    items(if (tab == ListTab.TASKS) list else list.sortedWith(compareBy({ it[K.DONE] == "1" }, { it[K.PRIORITY] != "Hoch" }, { taskDue(it, t) ?: LocalDate.MAX }, { it[K.TITLE] })), { it.id }) { r ->
                        val done = r[K.DONE] == "1"
                        RowCard(
                            r[K.TITLE],
                            listOfNotNull(
                                "Wichtig".takeIf { r[K.PRIORITY] == "Hoch" },
                                taskDue(r, t)?.let { "Bis ${it.de()}" },
                                r[K.ASSIGNEE].ifBlank { null },
                                r[K.GROUP].takeIf { it.isNotBlank() && it != g && tab != ListTab.QUESTIONS },
                                r[K.NOTE].takeIf { tab == ListTab.QUESTIONS && it.isNotBlank() },
                                r[K.ORIGIN].ifBlank { null },
                                price(r[K.PRICE]).takeIf { it > 0 }?.let(::euro),
                            ).joinToString(" · "),
                            { open(r) }, done = done,
                            leading = {
                                Checkbox(done, { repo.edit(r.id, r.type, mapOf(K.DONE to if (it) "1" else "")) }, Modifier.testTag("check-${r.id}"))
                            },
                        )
                    }
                }
            }
        }
        AddButton { add(Editing(newId(), tab.type)) }
    }
}

fun price(s: String): Double = s.replace(',', '.').toDoubleOrNull() ?: 0.0
fun euro(d: Double): String = String.format(Locale.GERMAN, "%,.2f €", d)
