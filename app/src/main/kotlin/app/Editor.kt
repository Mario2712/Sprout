package at.sprout.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

private enum class Kind { TEXT, LONG, DATE, TIME, MONEY, PHONE, LINK, CHOICE, SWITCH, PERSON, GROUP, EVENT }

private class Spec(val key: String, val label: String, val kind: Kind = Kind.TEXT, val options: List<Pair<String, String>> = emptyList(), val hint: String = "")

private fun options(vararg s: String) = listOf("" to "–") + s.map { it to it }

private fun newTitle(type: String) = when (type) {
    Types.APPOINTMENT -> "Neuer Termin"
    Types.TASK -> "Neue Aufgabe"
    Types.SHOPPING -> "Neue Besorgung"
    Types.QUESTION -> "Neue Frage"
    Types.NOTE -> "Neue Notiz"
    Types.CONTACT -> "Neuer Kontakt"
    Types.PERIOD -> "Neuer Zeitraum"
    else -> "Neu"
}

/** Ohne diese Angaben lässt sich nicht speichern; alles danach steht unter „Optional“. */
private fun required(type: String, id: String): Set<String> = when (type) {
    Types.EXAM -> if (Catalog.exam(id) == null) setOf(K.TITLE) else emptySet()
    Types.APPOINTMENT -> setOf(K.TITLE, K.DATE)
    Types.PERIOD -> setOf(K.GROUP, K.TITLE, K.DATE, K.END)
    Types.SETTINGS -> setOf(K.EDD)
    Types.NOTE -> emptySet()
    else -> setOf(K.TITLE)
}

private val eventSpecs = listOf(
    Spec(K.DATE, "Datum", Kind.DATE), Spec(K.TIME, "Uhrzeit", Kind.TIME),
    Spec(K.DOCTOR, "Bei wem?", hint = "z. B. Ärztin, Hebamme, Klinik"), Spec(K.PLACE, "Ort"), Spec(K.COMPANION, "Wer geht mit?", Kind.PERSON),
    Spec(K.QUESTIONS, "Fragen für den Termin", Kind.LONG), Spec(K.NOTE, "Notiz", Kind.LONG),
)

private fun specs(type: String, id: String): List<Spec> = when (type) {
    Types.EXAM -> buildList {
        if (Catalog.exam(id) == null) add(Spec(K.TITLE, "Was wird gemacht?"))
        if (Catalog.canSwitchOff(id)) add(Spec(K.ACTIVE, "Einplanen", Kind.SWITCH))
        val vaccine = Catalog.exam(id)?.vaccine == true
        val states = ExamStatus.entries.filter { !vaccine || it <= ExamStatus.DONE }
        add(Spec(K.STATUS, "Status", Kind.CHOICE, states.map { it.key to it.label }))
        if (vaccine) add(Spec(K.VACCINE, "Impfstoff"))
        addAll(eventSpecs)
    }
    Types.APPOINTMENT -> listOf(Spec(K.TITLE, "Titel"), eventSpecs[0], Spec(K.MEDICAL, "Arzttermin, auch unter „Vorsorge“ zeigen", Kind.SWITCH)) + eventSpecs.drop(1) + Spec(K.GROUP, "Kategorie", Kind.GROUP) + Spec(K.LINK, "Link", Kind.LINK) + Spec(K.DONE, "Erledigt", Kind.SWITCH)
    Types.SHOPPING -> listOf(
        Spec(K.TITLE, "Was?"), Spec(K.PHASE, "Gebraucht ab", Kind.CHOICE, listOf("" to "–") + Phase.entries.map { it.key to it.label }),
        Spec(K.GROUP, "Kategorie", Kind.GROUP), Spec(K.PRICE, "Preis in €", Kind.MONEY),
        Spec(K.PRIORITY, "Priorität", Kind.CHOICE, options("Hoch", "Normal", "Niedrig")), Spec(K.ASSIGNEE, "Wer kümmert sich?", Kind.PERSON),
        Spec(K.ORIGIN, "Herkunft", Kind.CHOICE, options("Neu", "Gebraucht", "Geliehen", "Geschenkt")),
        Spec(K.DUE, "Bis wann?", Kind.DATE), Spec(K.LINK, "Link", Kind.LINK), Spec(K.NOTE, "Notiz", Kind.LONG), Spec(K.DONE, "Erledigt", Kind.SWITCH),
    )
    Types.TASK -> listOf(
        Spec(K.TITLE, "Aufgabe"), Spec(K.GROUP, "Kategorie", Kind.GROUP), Spec(K.DUE, "Bis wann?", Kind.DATE), Spec(K.ASSIGNEE, "Wer kümmert sich?", Kind.PERSON),
        Spec(K.NOTE, "Notiz", Kind.LONG), Spec(K.LINK, "Link", Kind.LINK), Spec(K.DONE, "Erledigt", Kind.SWITCH),
    )
    Types.CONTACT -> listOf(
        Spec(K.TITLE, "Name"), Spec(K.GROUP, "Rolle", Kind.GROUP), Spec(K.PHONE, "Telefon", Kind.PHONE), Spec(K.PLACE, "Adresse"),
        Spec(K.LINK, "Website", Kind.LINK), Spec(K.NOTE, "Notiz", Kind.LONG),
    )
    Types.PERIOD -> listOf(
        Spec(K.GROUP, "Art", Kind.CHOICE, options(Leave.PROTECTION, Leave.DADDY_MONTH, Leave.LEAVE, Leave.PART_TIME, "Anderes")), Spec(K.TITLE, "Bezeichnung", hint = "Leer = wie die Art"),
        Spec(K.DATE, "Von", Kind.DATE), Spec(K.END, "Bis", Kind.DATE), Spec(K.ASSIGNEE, "Wer?", Kind.PERSON),
        Spec(K.NOTE, "Notiz", Kind.LONG),
    )
    Types.QUESTION -> listOf(
        Spec(K.TITLE, "Frage"), Spec(K.EVENT, "Für welchen Termin?", Kind.EVENT), Spec(K.GROUP, "Für wen?", Kind.GROUP), Spec(K.NOTE, "Antwort", Kind.LONG), Spec(K.DONE, "Geklärt", Kind.SWITCH),
    )
    Types.SETTINGS -> listOf(Spec(K.EDD, "Errechneter Geburtstermin", Kind.DATE), Spec(K.BIRTH, "Geburtsdatum (nach der Geburt)", Kind.DATE))
    else -> listOf(Spec(K.TITLE, "Titel", hint = "Leer = Beginn des Textes"), Spec(K.NOTE, "Text", Kind.LONG), Spec(K.GROUP, "Kategorie", Kind.GROUP))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordEditor(e: Editing, items: Map<String, Record>, t: Timeline, switch: (Editing) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val record = items[e.id]
    val specs = remember(e) { specs(e.type, e.id) }
    // Regeln wie „E-56“ als Datum zeigen; gespeichert wird nur, was sich gegenüber dieser Anzeige ändert.
    val initial = remember(e) {
        specs.associate { s ->
            val v = record?.get(s.key).orEmpty()
            s.key to if (s.key == K.DUE && v.isNotBlank()) t.due(v)?.toString().orEmpty() else v
        }
    }
    var values by rememberSaveable(e.id) { mutableStateOf(HashMap(initial + e.preset)) }
    var error by remember { mutableStateOf("") }
    var attempts by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    // Die Meldung steht oben: dorthin springen, sonst sieht es aus, als passiere nichts.
    LaunchedEffect(attempts) { if (error.isNotEmpty()) scrollState.animateScrollTo(0) }
    var question by rememberSaveable(e.id) { mutableStateOf("") }
    // Dateien lassen sich schon vor dem Speichern anhängen.
    val newFiles = if (record == null) Files.of(items, e.id) else emptyList()
    var askDiscard by remember { mutableStateOf(false) }
    val groups = remember(items, e.type) { Suggest.groups(items, e.type) }
    val changes = values.filter { (k, v) -> v != initial[k] }
    val back = { if (newFiles.isEmpty() && question.isBlank() && (changes.isEmpty() || record == null && changes == e.preset && !(e.type == Types.APPOINTMENT && K.TITLE in e.preset))) close() else askDiscard = true }
    BackHandler { back() }

    fun discard() {
        context.repo.purge(newFiles.filterNot { context.repo.detach(it, e.id) })
        close()
    }

    fun save() {
        attempts++
        val out = changes.toMutableMap()
        if (specs.any { it.kind == Kind.GROUP }) out[K.GROUP]?.let { out[K.GROUP] = Suggest.group(groups, it) }
        // Die Art reicht als Bezeichnung.
        if (e.type == Types.PERIOD && values[K.TITLE].isNullOrBlank() && !values[K.GROUP].isNullOrBlank()) out[K.TITLE] = values.getValue(K.GROUP)
        if (e.type == Types.NOTE && values[K.TITLE].isNullOrBlank()) {
            val text = values[K.NOTE].orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            if (text != null || newFiles.isNotEmpty() || record != null) out[K.TITLE] = text?.take(60) ?: "Notiz vom ${LocalDate.now().de()}"
        }
        if (specs.any { it.key == K.TITLE } && (out[K.TITLE] ?: values[K.TITLE]).isNullOrBlank()) { error = if (e.type == Types.NOTE) "Bitte einen Titel oder Text eingeben." else "Bitte einen Titel eingeben."; return }
        if (e.type == Types.APPOINTMENT && values[K.DATE].isNullOrBlank()) { error = "Bitte ein Datum wählen."; return }
        if (e.type == Types.PERIOD) {
            val (from, to) = values[K.DATE].orEmpty() to values[K.END].orEmpty()
            if (from.isEmpty() || to.isEmpty()) { error = "Bitte Beginn und Ende wählen."; return }
            if (to < from) { error = "Das Ende liegt vor dem Beginn."; return }
        }
        if (e.type == Types.SETTINGS && values[K.EDD].isNullOrBlank()) { error = "Der Geburtstermin wird für alle Fristen gebraucht."; return }
        // Wer ein Datum einträgt, hat den Termin vereinbart.
        if (e.type == Types.EXAM && K.DATE in out && out[K.DATE] != "" && values[K.STATUS] == "") out[K.STATUS] = ExamStatus.BOOKED.key
        if (e.type == Types.EXAM && Catalog.exam(e.id)?.optional == true && out[K.STATUS].orEmpty() != "") out[K.ACTIVE] = "1"
        if (out.isNotEmpty()) context.repo.edit(e.id, e.type, out)
        if (e.replaces.isNotEmpty()) context.repo.replace(e.replaces, e.id)
        if (question.isNotBlank()) context.repo.edit(newId(), Types.QUESTION, mapOf(K.TITLE to question.trim(), K.EVENT to e.id))
        close()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (record == null) newTitle(e.type) else if (e.type == Types.EXAM) record[K.TITLE] else "Bearbeiten", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = {
                    if (record != null && e.type != Types.SETTINGS && Catalog.exam(e.id) == null) {
                        IconButton({ context.repo.editWithUndo(record, mapOf(K.DELETED to "1"), "In den Papierkorb verschoben"); close() }) { Icon(Icons.Default.Delete, "In den Papierkorb") }
                    }
                    TextButton({ save() }, Modifier.testTag("save")) { Text("Speichern") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(scrollState).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Catalog.exam(e.id)?.let { def ->
                Text(examText(record ?: Record(e.id, e.type), t, items))
                if (def.kbg) Text("Voraussetzung für das Kinderbetreuungsgeld in voller Höhe.", color = MaterialTheme.colorScheme.primary)
                if (def.info.isNotEmpty()) Text(def.info)
            }
            // Das alte Textfeld für Fragen nur noch, wenn schon etwas drinsteht: Fragen sind jetzt eigene Einträge.
            val shown = specs.filter { (it.key != K.DONE || record != null) && (it.key != K.QUESTIONS || initial[it.key].orEmpty().isNotBlank()) }
            val required = remember(e) { required(e.type, e.id) }
            val current = Record(e.id, e.type, (record?.fields.orEmpty()) + values.mapValues { Field(it.value, 0) })
            shown.forEachIndexed { i, s -> key(s.key) {
                // Die Pflichtfelder stehen immer vorne.
                if (s.key !in required && (i == 0 || shown[i - 1].key in required)) OptionalHeader(if (i == 0) "Alle Angaben sind optional" else "Optional")
                FieldInput(s, values[s.key].orEmpty(), groups, items, t) { v ->
                    // Bekannter Name, noch kein Ort: gleich ausfüllen.
                    val place = if (s.key == K.DOCTOR && values[K.PLACE].isNullOrBlank()) Suggest.place(items, current.copy(fields = current.fields + (K.DOCTOR to Field(v, 0)))) else null
                    values = HashMap(values + (s.key to v) + listOfNotNull(place?.let { K.PLACE to it }))
                }
                if (s.key == K.DOCTOR) Suggestions(s.key, values[s.key].orEmpty(), remember(items, values) { Suggest.values(items, current, s.key) }) { v ->
                    // Der Ort wandert mit, außer er wurde von Hand gesetzt.
                    val own = values[K.PLACE].orEmpty()
                    val place = Suggest.place(items, current.copy(fields = current.fields + (K.DOCTOR to Field(v, 0))))
                    val auto = own.isBlank() || own == Suggest.place(items, current)
                    values = HashMap(values + (K.DOCTOR to v) + if (auto) mapOf(K.PLACE to place.orEmpty()) else emptyMap<String, String>())
                }
            } }
            LiveChecks(e, record, values, items, t)
            if (e.type == Types.APPOINTMENT || e.type == Types.EXAM) Questions(items, current, question) { question = it }
            if (e.type != Types.PERIOD && values[K.DATE].orEmpty().isNotEmpty()) {
                OutlinedButton({ addToCalendar(context, values[K.TITLE] ?: record?.get(K.TITLE).orEmpty(), values) }) { Text("In den Google Kalender übernehmen") }
            }
            if (e.type in WITH_FILES) Attachments(e.id, values[K.TITLE] ?: record?.get(K.TITLE).orEmpty())
            if (e.type == Types.TASK && record != null && Catalog.base[e.id] == null) TextButton({
                switch(Editing(newId(), Types.APPOINTMENT, Agenda.asAppointment(values), e.id))
            }, Modifier.testTag("to-appointment")) { Text("In einen Termin umwandeln") }
            Button(::save, Modifier.fillMaxWidth().testTag("save-bottom")) { Text("Speichern") }
            record?.lastChange?.let {
                Text("Zuletzt geändert von ${displayName(it.by)}, ${it.t.asLocal().toLocalDate().de()}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (askDiscard) AlertDialog(
        { askDiscard = false },
        confirmButton = { TextButton({ askDiscard = false; save() }) { Text("Speichern") } },
        dismissButton = { TextButton(::discard) { Text("Verwerfen") } },
        title = { Text("Änderungen speichern?") },
    )
}

@Composable
private fun OptionalHeader(text: String) = Row(Modifier.padding(top = 8.dp).testTag("optional"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}

/** Liste zum Auswählen, in die man auch einen neuen Namen tippen kann. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComboField(label: String, options: List<String>, value: String, modifier: Modifier, set: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val typed = Search.plain(value.trim())
    val known = options.any { it.equals(value.trim(), true) }
    // Ist schon etwas ausgewählt, zeigt die Liste wieder alles.
    val hits = if (known) options else options.filter { typed in Search.plain(it) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            value, { set(it); open = true }, modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable), singleLine = true,
            label = { Text(label) }, supportingText = { Text("Auswählen oder neuen Namen eintippen") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable).testTag("open-groups")) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            if (value.isNotBlank() && !known) DropdownMenuItem({ Text("Neu: „${value.trim()}“") }, { set(value.trim()); open = false }, Modifier.testTag("new-group"))
            hits.forEach { o -> DropdownMenuItem({ Text(o) }, { set(o); open = false }, Modifier.testTag("group-$o")) }
            if (value.isNotBlank()) DropdownMenuItem({ Text("Keine") }, { set(""); open = false })
        }
    }
}

/** Antippen übernimmt; beim Tippen bleiben nur passende Vorschläge stehen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(key: String, value: String, all: List<String>, set: (String) -> Unit) {
    if (all.any { it.equals(value.trim(), true) }) return
    val hits = all.filter { Search.plain(value.trim()) in Search.plain(it) }.take(4)
    if (hits.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        hits.forEach { v -> SuggestionChip({ set(v) }, { Text(v) }, Modifier.testTag("suggest-$key")) }
    }
}

/** Prüft schon beim Eingeben, als wäre der Eintrag gespeichert. */
@Composable
private fun LiveChecks(e: Editing, record: Record?, values: Map<String, String>, items: Map<String, Record>, t: Timeline) {
    val (warnings, info) = remember(values, items) {
        val entered = values.toMutableMap()
        if (e.type == Types.EXAM && values[K.STATUS].isNullOrEmpty() && !values[K.DATE].isNullOrEmpty()) entered[K.STATUS] = ExamStatus.BOOKED.key
        val r = Record(e.id, e.type, record?.fields.orEmpty() + entered.mapValues { Field(it.value, 0) })
        val all = items + (e.id to r)
        if (e.type == Types.PERIOD) {
            if (Agenda.end(r) == null || r.date() == null) emptyList<String>() to emptyList()
            else Leave.check(all, t).let { it.warnings to it.info }
        } else Checks.record(r, all, t, LocalDate.now()).map { it.text } to emptyList<String>()
    }
    if (warnings.isEmpty() && info.isEmpty()) return
    Column(Modifier.testTag("live-checks"), Arrangement.spacedBy(8.dp)) {
        warnings.forEach { Text("Achtung: $it", color = MaterialTheme.colorScheme.error) }
        info.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Fragen zu diesem Termin zum Abhaken. Eine neue gehört gleich zu ihm. */
@Composable
private fun Questions(items: Map<String, Record>, event: Record, draft: String, setDraft: (String) -> Unit) {
    val repo = LocalContext.current.repo
    // Eben Abgehaktes bleibt stehen, bis der Termin geschlossen wird.
    var seen by remember { mutableStateOf(emptyList<String>()) }
    val ids = (seen + Agenda.questionsFor(items, event).map { it.id }).distinct()
    SideEffect { if (ids != seen) seen = ids }
    Text("Fragen zum Termin", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    ids.mapNotNull { items[it] }.filter { !it.deleted }.forEach { q ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(q[K.DONE] == "1", { repo.edit(q.id, q.type, mapOf(K.DONE to if (it) "1" else "")) }, Modifier.testTag("question-${q.id}"))
            Text(listOf(q[K.GROUP], q[K.TITLE]).filter { it.isNotBlank() }.joinToString(": "))
        }
    }
    OutlinedTextField(draft, setDraft, Modifier.fillMaxWidth().testTag("new-event-question"), label = { Text("Frage hinzufügen") }, trailingIcon = {
        IconButton({ repo.edit(newId(), Types.QUESTION, mapOf(K.TITLE to draft.trim(), K.EVENT to event.id)); setDraft("") }, enabled = draft.isNotBlank()) { Icon(Icons.Default.Add, "Frage hinzufügen") }
    })
}

private val WITH_FILES = setOf(Types.EXAM, Types.APPOINTMENT, Types.SHOPPING, Types.TASK, Types.NOTE, Types.PERIOD)

private fun addToCalendar(c: Context, title: String, v: Map<String, String>) {
    val date = LocalDate.parse(v[K.DATE])
    val time = v[K.TIME]?.takeIf { it.isNotBlank() }?.let(LocalTime::parse)
    val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, title)
        .putExtra(CalendarContract.Events.EVENT_LOCATION, v[K.PLACE].orEmpty())
    if (time == null) {
        i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    } else {
        val start = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000)
    }
    c.tryStart(i)
}

fun Context.tryStart(i: Intent) {
    runCatching { startActivity(i) }.onFailure {
        android.widget.Toast.makeText(this, "Keine passende App gefunden.", android.widget.Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun FieldInput(s: Spec, value: String, groups: List<String>, items: Map<String, Record>, t: Timeline, set: (String) -> Unit) {
    val context = LocalContext.current
    val tag = Modifier.fillMaxWidth().testTag("field-${s.key}")
    when (s.kind) {
        Kind.SWITCH -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.label, Modifier.weight(1f))
            Switch(value == "1", { set(if (it) "1" else "") }, Modifier.testTag("field-${s.key}"))
        }
        Kind.DATE -> PickerField(s.label, runCatching { LocalDate.parse(value).de() }.getOrDefault(""), { set("") }, tag) { dismiss ->
            DateDialog(value, dismiss) { set(it); dismiss() }
        }
        Kind.TIME -> PickerField(s.label, value, { set("") }, tag) { dismiss -> TimeDialog(value, dismiss) { set(it); dismiss() } }
        Kind.EVENT -> {
            val events = remember(items) { Agenda.upcoming(items, t, LocalDate.now()) }
            val all = (events + listOfNotNull(items[value]?.takeIf { v -> !v.deleted && events.none { it.id == v.id } })).map { it.id to listOfNotNull(it.date()?.de(), it[K.TITLE]).joinToString(" · ") }
            ChoiceField(s.label, listOf("" to "Nächster Arzttermin") + all, if (all.any { it.first == value }) value else "", tag, set)
        }
        Kind.GROUP -> ComboField(s.label, groups, value, tag, set)
        Kind.CHOICE -> ChoiceField(s.label, s.options, value, tag, set)
        Kind.PERSON -> {
            val names = remember { (people(context.repo.store.value.records.values) + context.repo.prefs.myName).filter { it.isNotBlank() }.distinct() }
            ChoiceField(s.label, listOf("" to "–") + names.map { it to it } + (BOTH to BOTH), value, tag, set)
        }
        Kind.LINK -> Column {
            OutlinedTextField(value, set, tag, label = { Text(s.label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            if (value.isNotBlank()) TextButton({
                val url = if (value.startsWith("http")) value.trim() else "https://${value.trim()}"
                context.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }) { Text("Link öffnen") }
        }
        Kind.PHONE -> Column {
            OutlinedTextField(value, set, tag, label = { Text(s.label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            if (value.isNotBlank()) TextButton({ context.tryStart(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", value, null))) }) { Text("Anrufen") }
        }
        Kind.MONEY -> OutlinedTextField(value, { v -> if (Regex("\\d{0,6}([.,]\\d{0,2})?").matches(v)) set(v) }, tag, label = { Text(s.label) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Kind.LONG -> OutlinedTextField(value, set, tag, label = { Text(s.label) }, minLines = 3)
        Kind.TEXT -> OutlinedTextField(value, set, tag, label = { Text(s.label) }, singleLine = true, supportingText = if (s.hint.isEmpty()) null else ({ Text(s.hint) }))
    }
}

@Composable
fun PickerField(label: String, shown: String, clear: () -> Unit, modifier: Modifier = Modifier, dialog: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton({ open = true }, modifier.weight(1f)) { Text(if (shown.isEmpty()) (if (label.endsWith("?")) "$label Datum wählen" else "$label wählen") else if (label.endsWith("?")) "$label $shown" else "$label: $shown") }
        if (shown.isNotEmpty()) IconButton(clear) { Icon(Icons.Default.Clear, "$label löschen") }
    }
    if (open) dialog { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceField(label: String, options: List<Pair<String, String>>, value: String, modifier: Modifier, set: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            options.firstOrNull { it.first == value }?.second ?: value, {}, modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true, label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { (k, l) -> DropdownMenuItem({ Text(l) }, { set(k); open = false }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(value: String, dismiss: () -> Unit, set: (String) -> Unit) {
    val start = runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now())
    val state = rememberDatePickerState(start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(dismiss, {
        TextButton({ state.selectedDateMillis?.let { set(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) } }) { Text("OK") }
    }, dismissButton = { TextButton(dismiss) { Text("Abbrechen") } }) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(value: String, dismiss: () -> Unit, set: (String) -> Unit) {
    val start = runCatching { LocalTime.parse(value) }.getOrDefault(LocalTime.of(9, 0))
    val state = rememberTimePickerState(start.hour, start.minute, true)
    AlertDialog(
        dismiss, confirmButton = { TextButton({ set("%02d:%02d".format(state.hour, state.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(dismiss) { Text("Abbrechen") } }, text = { TimePicker(state) },
    )
}
