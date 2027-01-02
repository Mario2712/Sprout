package at.sprout.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import at.sprout.core.*

/** Ansichten, die sich über die vier Bereiche legen. */
enum class Screen { SEARCH, SETTINGS, EMERGENCY, FILES, CARE, LEAVE, NOTES, CHECKS, HELP, TRASH }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Overlay(title: String, close: () -> Unit, content: @Composable () -> Unit) {
    BackHandler { close() }
    Scaffold(topBar = {
        TopAppBar({ Text(title) }, navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } })
    }) { pad -> Box(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize()) { content() } }
}

@Composable
private fun AkteRow(icon: ImageVector, title: String, sub: String, tag: Screen, go: (Screen) -> Unit) = Column {
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    Row(Modifier.fillMaxWidth().clickable { go(tag) }.testTag("open-${tag.name}").padding(4.dp, 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AkteScreen(items: Map<String, Record>, open: (Record) -> Unit, go: (Screen) -> Unit) {
    fun count(type: String) = items.values.count { it.type == type && !it.deleted }.let { if (it == 1) "1 Eintrag" else "$it Einträge" }
    LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        item {
            val kbg = Catalog.exams.filter { it.kbg }
            val done = kbg.count { d -> items[d.id]?.let(Agenda::isDone) == true }
            Card({ go(Screen.CARE) }, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Row {
                        Text("Nachweise fürs Kinderbetreuungsgeld", Modifier.weight(1f))
                        Text("$done von ${kbg.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator({ done / kbg.size.toFloat() }, Modifier.fillMaxWidth())
                }
            }
        }
        item { Header("Fotos und Befunde") }
        item { RecentFiles(items, { go(Screen.TRASH) }) { go(Screen.FILES) } }
        item { AkteRow(Icons.Default.Favorite, "Untersuchungen und Impfungen", "Alle, auch die erledigten", Screen.CARE, go) }
        item { AkteRow(Icons.Default.DateRange, "Karenz und Geld", "Mutterschutz, Papamonat, Karenz, Behörden", Screen.LEAVE, go) }
        item { AkteRow(Icons.Default.Call, "Kontakte und Notfall", "Ordination, Hebamme, Klinik, Notrufe", Screen.EMERGENCY, go) }
        item { AkteRow(Icons.AutoMirrored.Filled.List, "Notizen und Dokumente", "Geburtsplan, Versicherung, Kopien – mit Fotos und PDFs", Screen.NOTES, go) }
        item { AkteRow(Icons.Default.Info, "Hilfe", "So funktioniert Sprout", Screen.HELP, go) }
    }
}

@Composable
fun NotesScreen(items: Map<String, Record>, open: (Record) -> Unit, add: (Editing) -> Unit) = Box(Modifier.fillMaxSize()) {
    val groups = remember(items) {
        items.values.filter { it.type == Types.NOTE && !it.deleted }.sortedBy { it[K.TITLE].lowercase() }
            .groupBy { it[K.GROUP].trim() }.toList().sortedBy { Search.plain(it.first).ifEmpty { "\uFFFF" } }
    }
    ScreenList {
        item("help") {
            Text("Für alles, was zu keinem Termin und keiner Aufgabe gehört, z. B. Geburtsplan, Versicherung oder eine Kopie des Eltern-Kind-Passes. Mit Text, Fotos und PDFs.",
                Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (groups.isEmpty()) Text("Noch nichts abgelegt. Tippt auf das Plus.", Modifier.padding(top = 8.dp))
        }
        groups.forEach { (g, rows) ->
            if (groups.size > 1 || g.isNotEmpty()) item("g-$g") { Header(g.ifEmpty { "Ohne Kategorie" }) }
            items(rows, { it.id }) { r ->
                val files = Files.of(items, r.id)
                val first = files.firstOrNull()
                val count = if (files.isEmpty()) "" else if (files.size == 1) "1 Datei" else "${files.size} Dateien"
                RowCard(r[K.TITLE], listOf(r[K.NOTE].take(120), count).filter { it.isNotBlank() }.joinToString("\n"), { open(r) },
                    leading = if (first == null) null else ({ Thumb(first, Modifier.padding(end = 8.dp).size(56.dp)) { open(r) } }))
            }
        }
    }
    AddButton { add(Editing(newId(), Types.NOTE)) }
}

fun typeLabel(r: Record) = when (r.type) {
    Types.EXAM -> if (Catalog.exam(r.id)?.vaccine == true) "Impfung" else "Untersuchung"
    Types.APPOINTMENT -> "Termin"
    Types.SHOPPING -> "Besorgung"
    Types.TASK -> "Aufgabe"
    Types.CONTACT -> "Kontakt"
    Types.NOTE -> "Notiz"
    Types.PERIOD -> "Zeitraum"
    Types.QUESTION -> "Frage"
    Types.FILE -> "Datei"
    else -> ""
}

@Composable
fun SearchScreen(items: Map<String, Record>, open: (Record) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val hits = remember(items, query) { Search.find(items, query) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Column {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp, 4.dp).focusRequester(focus).testTag("query"),
            placeholder = { Text("Einträge, Notizen, Dateien …") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Clear, "Suche leeren") } })
        ScreenList {
            if (query.isNotBlank() && hits.isEmpty()) item { Text("Nichts gefunden.", Modifier.padding(top = 16.dp)) }
            items(hits, { it.id }) { r ->
                // Dateien öffnen den Eintrag, an dem sie hängen.
                val target = if (r.type == Types.FILE) Files.usedBy(items, r).firstOrNull() ?: r else r
                val sub = if (r.type == Types.FILE) "Datei bei: ${target[K.TITLE]}" else listOf(typeLabel(r), r.date()?.de().orEmpty(), r[K.NOTE].lineSequence().first().take(80)).filter { it.isNotBlank() }.joinToString(" · ")
                RowCard(r[K.TITLE], sub, { open(target) })
            }
        }
    }
}

/** Alle offenen Hinweise. „Geklärt“ gilt für beide Handys, bis sich an der Lage etwas ändert. */
@Composable
fun ChecksScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, leave: () -> Unit) {
    val repo = LocalContext.current.repo
    val hints = remember(items) { Checks.open(items, t, java.time.LocalDate.now()) }
    ScreenList {
        if (hints.isEmpty()) item { Text("Alles in Ordnung, keine offenen Hinweise.", Modifier.padding(top = 16.dp)) }
        items(hints, { it.key }) { h ->
            Card({ h.record?.let(open) ?: leave() }, Modifier.fillMaxWidth().testTag("hint"), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp)) {
                    Text(h.title, style = MaterialTheme.typography.titleMedium)
                    Text(h.text, color = if (h.severe) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    TextButton({ repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(h.key to "1")) }, Modifier.align(Alignment.End).testTag("resolve")) { Text("Geklärt") }
                }
            }
        }
        item { Text("Geprüft werden Zeitfenster, Impfabstände, Fristen und der Karenzplan. Die Prüfung ersetzt keine Auskunft von Ordination, Krankenkasse oder Arbeitgeber.", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun Setting(label: String, key: String, items: Map<String, Record>) {
    val repo = LocalContext.current.repo
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp))
        Switch(items[SETTINGS_ID]?.get(key) == "1", { repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(key to if (it) "1" else "")) }, Modifier.testTag("set-$key"))
    }
}

@Composable
fun LeaveScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit) = Box(Modifier.fillMaxSize()) {
    val repo = LocalContext.current.repo
    val rows = items.values.filter { it.type == Types.PERIOD && !it.deleted }.sortedWith(compareBy({ it[K.DATE] }, { it[K.ASSIGNEE] }))
    val result = remember(items) { Leave.check(items, t) }
    val changes = remember(items) { Leave.adjust(items, t) }
    val today = java.time.LocalDate.now()
    ScreenList {
        if (rows.isEmpty()) item { Text("Noch keine Zeiträume. Tragt hier Mutterschutz, Papamonat und Karenz ein.", Modifier.padding(top = 16.dp)) }
        items(rows, { it.id }) { r ->
            val from = r.date()
            RowCard(r[K.TITLE], listOf(periodText(r), r[K.NOTE]).filter { it.isNotBlank() }.joinToString("\n"), { open(r) },
                highlight = from != null && today >= from && today <= (Agenda.end(r) ?: from))
        }
        if (changes.isNotEmpty()) item("adjust") {
            Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    Text(if (t.birth == null) "An den Geburtstermin anpassen?" else "An das Geburtsdatum anpassen?", style = MaterialTheme.typography.titleMedium)
                    changes.forEach { c ->
                        Text("${c.record[K.TITLE]}${c.record[K.ASSIGNEE].let { if (it.isBlank()) "" else ", $it" }}: ${c.start.de()} – ${c.end.de()}\n${c.reason}")
                    }
                    Button({ changes.forEach { repo.edit(it.record.id, Types.PERIOD, mapOf(K.DATE to "${it.start}", K.END to "${it.end}")) } }, Modifier.testTag("adjust")) { Text("Übernehmen") }
                }
            }
        }
        if (rows.isNotEmpty()) item("check") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Header("Prüfung")
                Text("Gerechnet ab ${if (t.birth == null) "dem errechneten Termin" else "der Geburt"} am ${(t.birth ?: t.edd).de()}.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Setting("Zeiten vorschlagen: Mutter ein Jahr zu Hause, danach zwei Monate Karenz des anderen Elternteils. Aus = ihr tragt alles selbst ein.", Leave.YEAR_PLAN, items)
                Setting("Einkommensabhängiges Kinderbetreuungsgeld", Leave.INCOME_BASED, items)
                Setting("Kaiserschnitt, Früh- oder Mehrlingsgeburt (12 Wochen Schutzfrist)", Leave.TWELVE_WEEKS, items)
                result.warnings.forEach { Text("Achtung: $it", Modifier.testTag("warning"), color = MaterialTheme.colorScheme.error) }
                if (result.warnings.isEmpty()) Text("Keine Widersprüche gefunden.")
                result.info.forEach { Text(it) }
                Text("Ohne Gewähr. Verbindlich ist die Auskunft von Krankenkasse und Arbeitgeber.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item("office") { Header(Catalog.GROUP_OFFICE) }
        items(items.values.filter { it.type == Types.TASK && !it.deleted && it[K.GROUP] == Catalog.GROUP_OFFICE }
            .sortedWith(compareBy({ Agenda.isDone(it) }, { taskDue(it, t) ?: java.time.LocalDate.MAX })), { it.id }) { r ->
            RowCard(r[K.TITLE], listOf(taskDue(r, t)?.let { "Bis ${it.de()}" }.orEmpty(), r[K.ASSIGNEE]).filter { it.isNotBlank() }.joinToString(" · "), { open(r) }, done = Agenda.isDone(r))
        }
    }
    AddButton { add(Editing(newId(), Types.PERIOD)) }
}

@Composable
private fun HelpItem(icon: ImageVector, title: String, text: String) = Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Kurz und ohne Fachwörter: was wo steht und was die Zeichen bedeuten. */
@Composable
fun HelpScreen() = LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
    item {
        Header("Wo finde ich was?")
        HelpItem(Tab.HOME.icon, "Heute", "Der nächste Termin und was gerade zu tun ist. Kästchen antippen hakt ab, die Zeile antippen öffnet sie.")
        HelpItem(Tab.PLAN.icon, "Plan", "Alles mit Datum: als Zeitstrahl, als Monat und unter „Vorsorge“ alle Untersuchungen und Impfungen mit ihrem Zeitraum.")
        HelpItem(Tab.LISTS.icon, "Listen", "Besorgungen, Aufgaben und Fragen. Abschnitte klappen beim Antippen auf und zu.")
        HelpItem(Tab.FILE.icon, "Akte", "Zum Nachschlagen: Fotos und Befunde, Karenz und Geld, Kontakte, Notizen und Dokumente.")
        Header("Etwas eintragen")
        HelpItem(Icons.Default.Add, "Plus", "Termin: hat einen festen Tag. Aufgabe: bis zu einem Tag zu erledigen. Besorgung: etwas zum Kaufen oder Ausleihen.")
        HelpItem(Icons.Default.Edit, "Ändern", "Eintrag antippen, ändern, speichern. Alles unter „Optional“ könnt ihr leer lassen.")
        HelpItem(Icons.Default.Delete, "Löschen", "Gelöschtes liegt 30 Tage im Papierkorb, ganz unten in den Einstellungen. Dort könnt ihr es zurückholen oder sofort endgültig löschen.")
        Header("Was bedeuten die Zeichen?")
        HelpItem(PeopleIcon, "Zuständig", "Ein Buchstabe steht für eine Person, zwei Figuren für euch beide.")
        HelpItem(Icons.Default.DateRange, "Im Zeitstrahl", "Balken = möglicher Zeitraum, Punkt = vereinbarter Termin, Raute = Frist einer Aufgabe. Einen Monat oben antippen vergrößert ihn.")
        HelpItem(Icons.Default.Info, "€", "Diese Untersuchung braucht ihr als Nachweis für das volle Kinderbetreuungsgeld.")
        HelpItem(Icons.Default.Warning, "Hinweise prüfen", "Erscheint auf „Heute“, wenn ein Datum nicht zum Zeitraum oder zu einer Frist passt. „Geklärt“ blendet den Hinweis aus.")
        Header("Zu zweit")
        HelpItem(Icons.Default.Refresh, "Gemeinsam nutzen", "Änderungen gleichen sich über eure Dropbox von selbst ab, meist nach wenigen Minuten. Ohne Internet geht alles weiter und wird später nachgeholt.")
    }
}
