package at.sprout.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

const val BOTH = "Beide"
private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.GERMAN)
private val personColors = listOf(Color(0xFF8FD6A8), Color(0xFFF0B48A), Color(0xFF9CC4F0), Color(0xFFE3B5E0))

/** Wurde der Eintrag heute abgehakt? Dann bleibt er bis zum Abend sichtbar. */
private fun doneOn(r: Record, day: LocalDate): Boolean {
    val field = r.fields[if (r.type == Types.EXAM) K.STATUS else K.DONE] ?: return false
    return field.t > 0 && field.t.asLocal().toLocalDate() == day
}

/** Untertitel einer Zeile: Termin, Frist oder Zeitfenster. */
fun entryText(e: Entry, today: LocalDate): String {
    val r = e.record
    val until = e.until
    val note = if (e.estimated) " (geschätzt)" else ""
    return when {
        e.done -> "Erledigt"
        e.kind == Entry.Kind.PERIOD -> periodText(r)
        e.kind == Entry.Kind.EVENT && e.date < today -> "War am ${e.date.de()}. Erledigt?"
        e.kind == Entry.Kind.EVENT -> eventText(r)
        until != null && e.date <= today -> "Noch zu vereinbaren, bis ${until.de()}$note"
        until != null -> "Möglich ${e.date.de()} – ${until.de()}$note"
        e.date < today -> "Überfällig seit ${e.date.de()}"
        else -> "Bis ${e.date.de()}$note"
    }
}

@Composable
private fun People(who: String, all: List<String>) {
    if (who.isBlank()) return
    val names = if (who == BOTH && all.size >= 2) all.take(2) else listOf(who)
    Row(
        Modifier.padding(start = 8.dp).clearAndSetSemantics { contentDescription = "Zuständig: $who" },
        Arrangement.spacedBy(4.dp),
    ) {
        names.forEach { n ->
            val color = personColors[all.indexOf(n).let { if (it < 0) personColors.lastIndex else it % personColors.size }]
            Box(Modifier.size(28.dp).clip(CircleShape).background(color), Alignment.Center) {
                Text(n.take(1).uppercase(), color = Color(0xFF0F1512), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Ring(progress: Float, big: String, small: String) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val bar = MaterialTheme.colorScheme.primary
    Box(Modifier.size(132.dp), Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = Stroke(12.dp.toPx(), cap = StrokeCap.Round)
            val inset = stroke.width / 2
            val box = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), box, style = stroke)
            if (progress > 0f) drawArc(bar, -90f, 360f * progress.coerceAtMost(1f), false, Offset(inset, inset), box, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(big, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(small, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Status(t: Timeline, today: LocalDate) = Row(
    Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically,
) {
    val birth = t.birth
    if (birth == null) {
        val left = t.daysToGo(today)
        Ring(t.gestationDays(today) / 280f, t.weekPlusDay(today), "Woche + Tag")
        Column(Modifier.weight(1f)) {
            Text("${t.week(today)}. SSW", Modifier.testTag("ssw"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(if (left >= 0) "Noch $left Tage" else "${-left} Tage über dem Termin", style = MaterialTheme.typography.bodyLarge)
            Text("Termin ${t.edd.de()}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        val days = ChronoUnit.DAYS.between(birth, today)
        val months = ChronoUnit.MONTHS.between(birth, today)
        val weeks = days < 84
        Ring(days / 365f, if (weeks) "${days / 7}" else "$months", if (weeks) "Wochen alt" else "Monate alt")
        Column(Modifier.weight(1f)) {
            Text(if (weeks) "${days / 7 + 1}. Lebenswoche" else "${months + 1}. Lebensmonat",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Geboren am ${birth.de()}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NextEvent(e: Entry, together: List<Entry>, questions: Int, onClick: () -> Unit) = Card(
    onClick, Modifier.fillMaxWidth().testTag("next"), shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
) {
    Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${e.date.dayOfMonth}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(e.date.format(shortMonth), style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.weight(1f)) {
            Text("Nächster Termin", style = MaterialTheme.typography.labelMedium)
            Text((listOf(e) + together).joinToString(", ") { it.record[K.TITLE] }, style = MaterialTheme.typography.titleMedium)
            Text(eventText(e.record), style = MaterialTheme.typography.bodyMedium)
            if (questions > 0) Text(if (questions == 1) "1 offene Frage" else "$questions offene Fragen", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EntryRow(e: Entry, today: LocalDate, people: List<String>, open: (Record) -> Unit) {
    val repo = LocalContext.current.repo
    val r = e.record
    Card(
        { open(r) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(end = 12.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(e.done, { repo.edit(r.id, r.type, Agenda.toggle(r, it, today)) }, Modifier.testTag("todo-${r.id}"))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(r[K.TITLE].ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (e.done) TextDecoration.LineThrough else null)
                Text(entryText(e, today), style = MaterialTheme.typography.bodyMedium,
                    color = if (!e.done && e.kind == Entry.Kind.TASK && e.date < today) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            People(r[K.ASSIGNEE].ifBlank { r[K.COMPANION] }, people)
        }
    }
}

private fun LazyListScope.entries(title: String, rows: List<Entry>, today: LocalDate, people: List<String>, open: (Record) -> Unit) {
    item(title) { Header(title) }
    items(rows, { it.record.id }) { EntryRow(it, today, people, open) }
}

@Composable
fun HomeScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit, go: (Tab) -> Unit) {
    val today = LocalDate.now()
    val home = remember(items, today) { Agenda.home(items, t, today) { doneOn(it, today) } }
    val shopping = remember(items, today) { Agenda.shopping(items, t, today) }
    val names = remember(items) { people(items.values) }
    val questions = remember(items) { Agenda.questions(items.values).size }
    var showAll by remember { mutableStateOf(false) }
    val soon = if (showAll) home.soon else home.soon.take(6)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("list"),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Status(t, today) }
            home.next?.let { e -> item { NextEvent(e, home.together, questions) { open(e.record) } } }
            entries("Diese Woche", home.week, today, names, open)
            if (home.week.isEmpty()) item { Text("Nichts zu tun. Genießt die Woche!", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (soon.isNotEmpty()) entries("Bald", soon, today, names, open)
            if (soon.size < home.soon.size) item {
                TextButton({ showAll = true }) { Text("${home.soon.size - soon.size} weitere anzeigen") }
            }
            if (shopping.isNotEmpty()) item("shopping") { Header("Besorgungen") }
            shopping.forEach { (phase, rows) ->
                item("phase-${phase.key}") {
                    Card({ go(Tab.LISTS) }, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.padding(16.dp, 12.dp)) {
                            Text("${phase.label}: ${rows.size} offen", style = MaterialTheme.typography.bodyLarge)
                            Text(rows.take(3).joinToString { it[K.TITLE] } + if (rows.size > 3) " …" else "",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item("money") {
                val kbg = Catalog.exams.filter { it.kbg }
                val done = kbg.count { d -> items[d.id]?.let(Agenda::isDone) == true }
                Column(Modifier.fillMaxWidth().clickable { go(Tab.EXAMS) }.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Fürs Kinderbetreuungsgeld: $done von ${kbg.size}")
                    LinearProgressIndicator({ done / kbg.size.toFloat() }, Modifier.fillMaxWidth())
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            var menu by remember { mutableStateOf(false) }
            ExtendedFloatingActionButton({ menu = true }, Modifier.testTag("new")) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("Neuer Eintrag")
            }
            DropdownMenu(menu, { menu = false }) {
                listOf("Termin" to Types.APPOINTMENT, "Aufgabe" to Types.TASK, "Besorgung" to Types.SHOPPING, "Frage" to Types.QUESTION, "Notiz" to Types.NOTE).forEach { (label, type) ->
                    DropdownMenuItem({ Text(label) }, { menu = false; add(Editing(newId(), type)) }, Modifier.testTag("new-$type"))
                }
            }
        }
    }
}

// ---------- Notfall ----------

private val emergencyNumbers = listOf(
    Triple("Rettung", "144", "Bei Lebensgefahr sofort"),
    Triple("Vergiftungszentrale", "01/406 43 43", "Rund um die Uhr"),
    Triple("Gesundheitsnummer", "1450", "Wenn du unsicher bist"),
    Triple("Ärztefunkdienst", "141", "Nachts und am Wochenende"),
    Triple("Euronotruf", "112", "Auch im EU-Ausland"),
)

/** Funktioniert ohne Internet: feste Nummern und die am Handy gespeicherten Kontakte. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyScreen(items: Map<String, Record>, add: (Editing) -> Unit, close: () -> Unit) {
    BackHandler { close() }
    val contacts = items.values.filter { it.type == Types.CONTACT && !it.deleted && it[K.PHONE].isNotBlank() }.sortedBy { it[K.TITLE] }
    val missing = listOf("Geburtsklinik", "Hebamme", "Kinderarzt/-ärztin").filter { role -> contacts.none { it[K.GROUP] == role } }
    Scaffold(topBar = {
        TopAppBar({ Text("Notfallnummern") }, navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } })
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize().testTag("list"),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(emergencyNumbers, { it.second }) { (name, number, hint) -> CallCard(name, number, hint, name == "Rettung") }
            item { Header("Eure Kontakte") }
            items(contacts, { it.id }) { CallCard(it[K.TITLE], it[K.PHONE], it[K.GROUP], false) }
            items(missing, { "add-$it" }) { role ->
                OutlinedButton({ add(Editing(newId(), Types.CONTACT, mapOf(K.TITLE to role, K.GROUP to role))) }, Modifier.fillMaxWidth()) {
                    Text("$role eintragen")
                }
            }
        }
    }
}

@Composable
private fun CallCard(name: String, number: String, hint: String, urgent: Boolean) {
    val context = LocalContext.current
    val colors = if (urgent) CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
    else CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)
    // Öffnet nur die Telefon-App mit der Nummer; angerufen wird erst mit dem grünen Knopf dort.
    Card({ context.tryStart(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number.filter { it.isDigit() || it == '+' }, null))) },
        Modifier.fillMaxWidth(), colors = colors) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(Icons.Default.Call, null)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodyMedium)
            }
            Text(number, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}
