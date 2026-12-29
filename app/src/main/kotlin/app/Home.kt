package at.sprout.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.saveable.rememberSaveable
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
fun People(who: String, all: List<String>) {
    if (who.isBlank()) return
    val both = who == BOTH
    Box(
        Modifier.padding(start = 8.dp).size(28.dp).clip(CircleShape).background(if (both) MaterialTheme.colorScheme.secondaryContainer else personColor(who, all))
            .clearAndSetSemantics { contentDescription = "Zuständig: $who" },
        Alignment.Center,
    ) {
        if (both) Icon(PeopleIcon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        else Text(who.take(1).uppercase(), color = Color(0xFF0F1512), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

fun personColor(who: String, all: List<String>): Color =
    personColors[all.indexOf(who).let { if (it < 0) personColors.lastIndex else it % personColors.size }]

/** Schmale Leiste: 40 Wochen, nach der Geburt 12 Monate. */
@Composable
private fun Progress(t: Timeline, today: LocalDate) {
    val birth = t.birth?.takeIf { it <= today }
    val (count, now) = if (birth == null) 40 to t.week(today) - 1 else 12 to ChronoUnit.MONTHS.between(birth, today).toInt()
    val done = MaterialTheme.colorScheme.primary
    val open = MaterialTheme.colorScheme.surfaceVariant
    val current = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics { contentDescription = "${now + 1} von $count" }) {
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (count - 1)) / count
        repeat(count) { i ->
            drawRoundRect(if (i < now) done else if (i == now) current else open, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(size.height / 2))
        }
    }
}

@Composable
private fun Pill(text: String) = Text(
    text, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f)).padding(12.dp, 6.dp),
    style = MaterialTheme.typography.labelLarge,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NextEvent(e: Entry, together: List<Entry>, questions: Int, onClick: () -> Unit) = Card(
    onClick, Modifier.fillMaxWidth().testTag("next"), shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
) {
    val all = listOf(e) + together
    Column(Modifier.padding(16.dp, 18.dp), Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.widthIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${e.date.dayOfMonth}", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(e.date.format(shortMonth), style = MaterialTheme.typography.labelLarge)
            }
            Column(Modifier.weight(1f)) {
                Text(all.joinToString(", ") { it.record[K.TITLE] }, style = MaterialTheme.typography.titleMedium)
                Text(eventText(e.record), style = MaterialTheme.typography.bodyMedium)
            }
        }
        val money = all.any { Catalog.exam(it.record.id)?.kbg == true }
        if (questions > 0 || money) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (questions > 0) Pill(if (questions == 1) "1 offene Frage" else "$questions offene Fragen")
            if (money) Pill("€ Zählt fürs Betreuungsgeld")
        }
    }
}

@Composable
private fun EntryRow(e: Entry, today: LocalDate, people: List<String>, open: (Record) -> Unit) {
    val repo = LocalContext.current.repo
    val r = e.record
    Column {
        Row(Modifier.fillMaxWidth().clickable { open(r) }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(e.done, { repo.editWithUndo(r, Agenda.toggle(r, it, today), if (it) "Erledigt" else "Wieder offen") }, Modifier.testTag("todo-${r.id}"))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(r[K.TITLE].ifBlank { "Ohne Titel" }, style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (e.done) TextDecoration.LineThrough else null)
                Text(entryText(e, today), style = MaterialTheme.typography.bodyMedium,
                    color = if (!e.done && e.kind == Entry.Kind.TASK && e.date < today) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            People(r[K.ASSIGNEE].ifBlank { r[K.COMPANION] }, people)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    }
}

/** Filter „Meine“, gilt gemeinsam für Heute und Listen und bleibt am Handy gespeichert. */
@Composable
fun MineChip(mine: Boolean, set: (Boolean) -> Unit) {
    val prefs = LocalContext.current.repo.prefs
    FilterChip(mine, { prefs.setFlag(Prefs.MINE, !mine); set(!mine) }, { Text("Nur meine") }, Modifier.testTag("mine"))
}

@Composable
fun rememberMine(): MutableState<Boolean> {
    val prefs = LocalContext.current.repo.prefs
    return remember { mutableStateOf(prefs.flag(Prefs.MINE, false)) }
}

@Composable
fun HomeScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit, checks: () -> Unit, go: (Tab) -> Unit) {
    val today = LocalDate.now()
    val me = LocalContext.current.repo.prefs.myName
    var mine by rememberMine()
    var showAll by rememberSaveable { mutableStateOf(false) }
    val home = remember(items, today) { Agenda.home(items, t, today) { doneOn(it, today) } }
    val focus = remember(home, mine) { Agenda.focus(home).filter { !mine || Agenda.isMine(it.record, me) } }
    val done = remember(home, mine) { home.week.filter { it.done && (!mine || Agenda.isMine(it.record, me)) } }
    val child = remember(items, today) { Agenda.child(items, t, today).filter { it.record != home.next?.record }.take(4) }
    val shopping = remember(items, today) { Agenda.shopping(items, t, today).values.sumOf { it.size } }
    val names = remember(items) { people(items.values) }
    val questions = remember(items, home) { home.next?.let { e -> Agenda.questionsFor(items, e.record).count { !Agenda.isDone(it) } } ?: 0 }
    val hints = remember(items, today) { Checks.open(items, t, today) }
    val openVisit = rememberVisit(items, open)
    val rows = if (showAll) focus else focus.take(4)
    // Nach der Geburt stehen die Termine des Kindes in einem eigenen Abschnitt.
    val childIds = child.map { it.record.id }.toSet()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("list"),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp),
        ) {
            item { Progress(t, today); Spacer(Modifier.height(16.dp)) }
            home.next?.let { e -> item("next") { NextEvent(e, home.together, questions) { openVisit((listOf(e) + home.together).map { it.record }) } } }
            if (hints.isNotEmpty()) item("hints") {
                val severe = hints.any { it.severe }
                Card(checks, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("hints"),
                    colors = CardDefaults.cardColors(if (severe) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp, 12.dp)) {
                        Text(if (hints.size == 1) "1 Hinweis prüfen" else "${hints.size} Hinweise prüfen", style = MaterialTheme.typography.titleMedium)
                        Text(hints.map { it.title }.distinct().take(3).joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (child.isNotEmpty()) {
                item("child") { Header("Fürs Baby") }
                items(child, { "child-" + it.record.id }) { EntryRow(it, today, names, open) }
            }
            item("todo") {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Als Nächstes zu tun", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    MineChip(mine) { mine = it }
                }
            }
            if (focus.isEmpty()) item("empty") {
                Text(if (mine) "Für dich steht gerade nichts an." else "Nichts zu tun. Genießt die Woche!", Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(rows.filter { it.record.id !in childIds }, { it.record.id }) { EntryRow(it, today, names, open) }
            if (focus.size > 4) item("all") {
                TextButton({ showAll = !showAll }, Modifier.testTag("show-all")) { Text(if (showAll) "Weniger anzeigen" else "Alle ${focus.size} ansehen") }
            }
            if (done.isNotEmpty()) {
                item("done") { Header("Heute erledigt") }
                items(done, { it.record.id }) { EntryRow(it, today, names, open) }
            }
            if (shopping > 0) item("shopping") {
                TextButton({ go(Tab.LISTS) }) { Text("$shopping Besorgungen jetzt offen") }
            }
            item("latest") { LatestFile(items, me, open) }
        }
        AddMenu(NewEntry.entries, "", add)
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
fun EmergencyScreen(items: Map<String, Record>, add: (Editing) -> Unit, open: (Record) -> Unit, close: () -> Unit) {
    BackHandler { close() }
    val contacts = items.values.filter { it.type == Types.CONTACT && !it.deleted }.sortedBy { it[K.TITLE] }
    // Bei wem ihr schon Termine habt, aber noch keine Nummer
    val known = remember(items) { Suggest.values(items, Record("", Types.APPOINTMENT), K.DOCTOR) }.filter { n -> contacts.none { it[K.TITLE].trim().equals(n, true) } }
    Scaffold(topBar = {
        TopAppBar({ Text("Kontakte und Notfall") }, navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } })
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize().testTag("list"),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(emergencyNumbers, { it.second }) { (name, number, hint) -> CallCard(name, number, hint, name == "Rettung") }
            item { Header("Eure Kontakte") }
            items(contacts, { it.id }) { c -> CallCard(c[K.TITLE], c[K.PHONE], c[K.GROUP], false) { open(c) } }
            if (contacts.isEmpty()) item("hint") { Text("Ordination, Hebamme, Geburtsklinik oder wen ihr sonst braucht. Kontakte mit Adresse füllen bei Terminen auch den Ort aus.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item("add") { OutlinedButton({ add(Editing(newId(), Types.CONTACT)) }, Modifier.fillMaxWidth().testTag("add")) { Text("Kontakt hinzufügen") } }
            if (known.isNotEmpty()) item("known") { Header("Aus euren Terminen, noch ohne Nummer") }
            items(known, { "add-$it" }) { n ->
                RowCard(n, "Antippen, um die Nummer einzutragen", {
                    add(Editing(newId(), Types.CONTACT, mapOf(K.TITLE to n) + listOfNotNull(Suggest.place(items, Record("", Types.APPOINTMENT, mapOf(K.DOCTOR to Field(n, 0))))?.let { K.PLACE to it })))
                })
            }
        }
    }
}

@Composable
private fun CallCard(name: String, number: String, hint: String, urgent: Boolean, edit: (() -> Unit)? = null) {
    val context = LocalContext.current
    val colors = if (urgent) CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
    else CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)
    // Öffnet nur die Telefon-App mit der Nummer; angerufen wird erst mit dem grünen Knopf dort.
    Card({ if (number.isBlank()) edit?.invoke() else context.tryStart(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number.filter { it.isDigit() || it == '+' }, null))) },
        Modifier.fillMaxWidth(), colors = colors) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(Icons.Default.Call, null)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodyMedium)
            }
            Text(number.ifBlank { "Nummer fehlt" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (edit != null) IconButton(edit) { Icon(Icons.Default.Edit, "$name bearbeiten") }
        }
    }
}
