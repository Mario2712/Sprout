package at.sprout.app

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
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
private fun ScreenList(content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize().testTag("list"),
    contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

@Composable
private fun RowCard(title: String, sub: String, onClick: () -> Unit, highlight: Boolean = false, leading: (@Composable () -> Unit)? = null, done: Boolean = false) {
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

private fun eventText(r: Record) = listOfNotNull(
    r.date()?.let { "${it.format(weekday)} ${it.de()}" }, r[K.TIME].ifBlank { null }, r[K.PLACE].ifBlank { null },
).joinToString(" · ")

fun examText(r: Record, t: Timeline): String {
    val status = ExamStatus.of(r[K.STATUS])
    val def = Catalog.exam(r.id) ?: return status.label
    val w = t.resolve(def.span)
    val window = "${def.span.label}: ${w.start.de()} – ${w.end.de()}" + if (w.estimated) " (geschätzt)" else ""
    val booked = if (status == ExamStatus.BOOKED) eventText(r) else ""
    return listOf(window, if (booked.isEmpty()) status.label else "${status.label}: $booked").joinToString("\n")
}

// ---------- Start ----------

@Composable
fun HomeScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, go: (Tab) -> Unit) {
    val today = rememberToday()
    val next = items.filter { it.isEvent && (it.date() ?: LocalDate.MIN) >= today && it[K.DONE] != "1" }
        .filter { it.type != Types.EXAM || ExamStatus.of(it[K.STATUS]) <= ExamStatus.BOOKED }
        .sortedBy { it[K.DATE] + it[K.TIME] }.take(3)
    val deadlines = openExams(items, t, today).take(4)
    val tasks = items.filter { it.type == Types.TASK && it[K.DONE] != "1" }
        .mapNotNull { r -> taskDue(r, t)?.let { r to it } }.sortedBy { it.second }.take(3)

    ScreenList {
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(20.dp)) {
                    val birth = t.birth
                    if (birth == null) {
                        Text("${t.week(today)}. SSW", Modifier.testTag("ssw"), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        val left = t.daysToGo(today)
                        Text("Heute ${t.weekPlusDay(today)} · " + if (left >= 0) "noch $left Tage" else "${-left} Tage über dem Termin")
                        LinearProgressIndicator({ (t.gestationDays(today) / 280f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
                        Text("Errechneter Termin: ${t.edd.de()}")
                    } else {
                        val days = ChronoUnit.DAYS.between(birth, today)
                        Text(if (days < 84) "${days / 7 + 1}. Lebenswoche" else "${ChronoUnit.MONTHS.between(birth, today) + 1}. Lebensmonat",
                            style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text("Geboren am ${birth.de()}")
                    }
                }
            }
        }
        item { Header("Nächste Termine") }
        if (next.isEmpty()) item { RowCard("Noch kein Termin eingetragen", "Zum Kalender", { go(Tab.CALENDAR) }) }
        items(next, { "n" + it.id }) { RowCard(it[K.TITLE], eventText(it), { open(it) }) }
        item { Header("Offene Untersuchungen") }
        items(deadlines, { "d" + it.id }) { r ->
            RowCard(r[K.TITLE], examText(r, t), { open(r) }, highlight = t.resolve(Catalog.exam(r.id)!!.span).contains(today))
        }
        if (tasks.isNotEmpty()) {
            item { Header("Behörden & Aufgaben") }
            items(tasks, { "t" + it.first.id }) { (r, d) -> RowCard(r[K.TITLE], "Bis ${d.de()}", { open(r) }) }
        }
    }
}

private fun openExams(items: List<Record>, t: Timeline, today: LocalDate) = items
    .filter { it.type == Types.EXAM && ExamStatus.of(it[K.STATUS]) == ExamStatus.OPEN && Catalog.isActive(it) && Catalog.exam(it.id) != null }
    .filter { t.resolve(Catalog.exam(it.id)!!.span).end >= today }
    .sortedBy { t.resolve(Catalog.exam(it.id)!!.span).end }

fun taskDue(r: Record, t: Timeline): LocalDate? = r[K.DUE].takeIf { it.isNotBlank() }?.let(t::due)

// ---------- Vorsorge ----------

@Composable
fun ExamsScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit) {
    val byId = items.associateBy { it.id }
    val today = rememberToday()
    val groups = listOf(
        "Schwangerschaft" to Catalog.exams.filter { !it.child && !it.optional },
        "Optional (Selbstzahler)" to Catalog.exams.filter { it.optional },
        "Kind" to Catalog.exams.filter { it.child },
    )
    val own = items.filter { it.type == Types.EXAM && Catalog.exam(it.id) == null }
    ScreenList {
        item {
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
                    if (off) "Nicht eingeplant · ${def.span.label}" else examText(r, t),
                    { open(r) },
                    highlight = !off && status == ExamStatus.OPEN && t.resolve(def.span).contains(today),
                    done = status >= ExamStatus.DONE,
                )
            }
        }
        if (own.isNotEmpty()) {
            item { Header("Eigene") }
            items(own, { it.id }) { RowCard(it[K.TITLE], eventText(it), { open(it) }) }
        }
        item { Text("€ = Voraussetzung für das Kinderbetreuungsgeld in voller Höhe. Verbindlich ist, was eure Ordination und die Krankenkasse sagen.", style = MaterialTheme.typography.bodySmall) }
    }
}

// ---------- Kalender ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) {
    var timelineView by rememberSaveable { mutableStateOf(false) }
    val today = rememberToday()
    var selected by rememberSaveable { mutableStateOf(today.toString()) }
    Box(Modifier.fillMaxSize()) {
        Column {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SegmentedButton(!timelineView, { timelineView = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Monat") }
                SegmentedButton(timelineView, { timelineView = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Zeitleiste") }
            }
            if (timelineView) TimelineView(items, t, today, open)
            else MonthView(items, today, LocalDate.parse(selected), { selected = "$it" }, open)
        }
        AddButton { add(Editing(newId(), Types.APPOINTMENT, mapOf(K.DATE to if (timelineView) "$today" else selected))) }
    }
}

@Composable
private fun BoxScope.AddButton(onClick: () -> Unit) = FloatingActionButton(
    onClick, Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add"),
) { Icon(Icons.Default.Add, "Hinzufügen") }

@Composable
private fun MonthView(items: List<Record>, today: LocalDate, selected: LocalDate, select: (LocalDate) -> Unit, open: (Record) -> Unit) {
    val month = YearMonth.from(selected)
    val events = items.filter { it.isEvent }.mapNotNull { r -> r.date()?.let { it to r } }.groupBy({ it.first }, { it.second })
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
                                .semantics(mergeDescendants = true) { if (d in events) contentDescription = "${d.de()}, ${events[d]!!.size} Termine" },
                            Arrangement.Center, Alignment.CenterHorizontally,
                        ) {
                            Text("${d.dayOfMonth}", fontWeight = if (d == today) FontWeight.Bold else null, color = when {
                                d == today -> MaterialTheme.colorScheme.primary
                                YearMonth.from(d) != month -> MaterialTheme.colorScheme.outline
                                else -> MaterialTheme.colorScheme.onSurface
                            })
                            Box(Modifier.size(6.dp).clip(CircleShape).background(if (d in events) MaterialTheme.colorScheme.primary else color))
                        }
                    }
                }
            }
        }
        item { Header(selected.de()) }
        val list = events[selected].orEmpty().sortedBy { it[K.TIME] }
        if (list.isEmpty()) item { Text("Keine Termine") }
        items(list, { it.id }) { RowCard(it[K.TITLE], eventText(it), { open(it) }) }
    }
}

@Composable
private fun TimelineView(items: List<Record>, t: Timeline, today: LocalDate, open: (Record) -> Unit) {
    val byId = items.associateBy { it.id }
    val child = t.birth != null
    val rows = Catalog.exams.filter { it.child == child && it.span != Span.UntilFirstBirthday && it.id in byId && Catalog.isActive(byId.getValue(it.id)) }
        .map { byId.getValue(it.id) to t.resolve(it.span) }.sortedBy { it.second.start }
    val from = t.birth ?: t.lmp
    val total = if (child) ChronoUnit.DAYS.between(from, from.plusMonths(62)) else 280L
    fun pos(d: LocalDate) = (ChronoUnit.DAYS.between(from, d).toFloat() / total).coerceIn(0f, 1f)
    val bar = MaterialTheme.colorScheme.primary
    val doneBar = MaterialTheme.colorScheme.outline
    val track = MaterialTheme.colorScheme.surfaceVariant
    val now = MaterialTheme.colorScheme.onSurface
    ScreenList {
        item { Text(if (child) "Geburt bis 5. Geburtstag, Strich = heute" else "SSW 1 bis 40, Strich = heute", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall) }
        items(rows, { it.first.id }) { (r, w) ->
            Column(Modifier.fillMaxWidth().clickable { open(r) }.padding(vertical = 4.dp)) {
                Text(r[K.TITLE], style = MaterialTheme.typography.bodyMedium)
                Text("${w.start.de()} – ${w.end.de()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Canvas(Modifier.fillMaxWidth().height(14.dp).padding(top = 4.dp)) {
                    val r4 = CornerRadius(size.height / 2)
                    drawRoundRect(track, cornerRadius = r4)
                    val a = pos(w.start) * size.width
                    val b = pos(w.end.plusDays(1)) * size.width
                    drawRoundRect(if (ExamStatus.of(r[K.STATUS]) >= ExamStatus.DONE) doneBar else bar, Offset(a, 0f), Size(maxOf(b - a, size.height), size.height), r4)
                    val x = pos(today) * size.width
                    drawLine(now, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
            }
        }
    }
}

// ---------- Listen ----------

private enum class ListTab(val label: String, val type: String) {
    SHOPPING("Besorgungen", Types.SHOPPING), TASKS("Aufgaben", Types.TASK), NAMES("Namen", Types.NAME)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsScreen(items: List<Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(ListTab.SHOPPING) }
    val repo = LocalContext.current.repo
    val rows = items.filter { it.type == tab.type }
    Box(Modifier.fillMaxSize()) {
        Column {
            PrimaryTabRow(tab.ordinal) {
                ListTab.entries.forEach { l -> Tab(l == tab, { tab = l }, text = { Text(l.label) }) }
            }
            ScreenList {
                if (tab == ListTab.SHOPPING) item {
                    val all = rows.sumOf { price(it[K.PRICE]) }
                    val done = rows.filter { it[K.DONE] == "1" }.sumOf { price(it[K.PRICE]) }
                    Text("${rows.count { it[K.DONE] == "1" }} von ${rows.size} erledigt · Budget ${euro(all)}, davon ausgegeben ${euro(done)}",
                        Modifier.padding(top = 12.dp).testTag("budget"))
                }
                if (tab == ListTab.NAMES && rows.isEmpty()) item { Text("Noch keine Namen gesammelt.", Modifier.padding(top = 16.dp)) }
                rows.groupBy { it[K.GROUP].ifBlank { if (tab == ListTab.NAMES) "" else "Sonstiges" } }.forEach { (g, list) ->
                    if (g.isNotEmpty()) item("g$g") { Header(g) }
                    items(list.sortedWith(compareBy({ it[K.DONE] == "1" }, { it[K.PRIORITY] != "Hoch" }, { taskDue(it, t) ?: LocalDate.MAX }, { it[K.TITLE] })), { it.id }) { r ->
                        val done = r[K.DONE] == "1"
                        RowCard(
                            r[K.TITLE],
                            listOfNotNull(
                                "Wichtig".takeIf { r[K.PRIORITY] == "Hoch" },
                                taskDue(r, t)?.let { "Bis ${it.de()}" },
                                r[K.ASSIGNEE].ifBlank { null },
                                r[K.ORIGIN].ifBlank { null },
                                price(r[K.PRICE]).takeIf { it > 0 }?.let(::euro),
                            ).joinToString(" · "),
                            { open(r) }, done = done,
                            leading = if (tab == ListTab.NAMES) null else ({
                                Checkbox(done, { repo.edit(r.id, r.type, mapOf(K.DONE to if (it) "1" else "")) }, Modifier.testTag("check-${r.id}"))
                            }),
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
