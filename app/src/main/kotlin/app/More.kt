package at.sprout.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun Onboarding() {
    val repo = LocalContext.current.repo
    var name by rememberSaveable { mutableStateOf(repo.prefs.myName) }
    var edd by rememberSaveable { mutableStateOf("") }
    val ready = name.isNotBlank()
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Willkommen bei ${appName()}", style = MaterialTheme.typography.headlineMedium)
        Text("Dein Name erscheint bei Änderungen, damit ihr seht, wer was eingetragen hat.")
        OutlinedTextField(name, { name = it; repo.prefs.myName = it }, Modifier.fillMaxWidth().testTag("name"), label = { Text("Dein Name") }, singleLine = true)
        Header("Neu beginnen")
        PickerField("Geburtstermin", runCatching { LocalDate.parse(edd).de() }.getOrDefault(""), { edd = "" }, Modifier.testTag("edd")) { dismiss ->
            DateDialog(edd, dismiss) { edd = it; dismiss() }
        }
        Text("Der errechnete Termin steht im Eltern-Kind-Pass.", style = MaterialTheme.typography.bodySmall)
        Button({
            repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to edd))
        }, Modifier.fillMaxWidth().testTag("start"), enabled = ready && edd.isNotEmpty()) { Text("Los geht's") }
        Header("Mit vorhandenen Daten verbinden")
        Text("Für das zweite Handy: Geburtstermin und Einträge kommen aus dem gemeinsamen Dropbox-Ordner. Melde dich mit deinem eigenen Dropbox-Konto an.")
        if (ready) DropboxSection(joining = true) else Text("Bitte zuerst deinen Namen eingeben.")
    }
}

@Composable
fun MoreScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit, light: Boolean, setLight: (Boolean) -> Unit, files: () -> Unit) {
    val context = LocalContext.current
    val repo = context.repo
    val prefs = repo.prefs
    val visible = items.values.filter { !it.deleted }
    val trash = items.values.filter { it.deleted && it[K.TITLE].isNotBlank() && System.currentTimeMillis() - (it.fields[K.DELETED]?.t ?: 0) < Merge.TRASH_MILLIS }
    LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        section("Kontakte", visible.filter { it.type == Types.CONTACT }, { it[K.GROUP] }, open) { add(Editing(newId(), Types.CONTACT)) }
        section("Notizen", visible.filter { it.type == Types.NOTE }, { it[K.NOTE].take(80) }, open) { add(Editing(newId(), Types.NOTE)) }
        item { Header("Fotos und PDFs") }
        item {
            Column {
                OutlinedButton(files, Modifier.fillMaxWidth().testTag("all-files")) { Text("Alle ansehen (${Files.all(items).size})") }
                Text("${megabytes(Files.used(items))} von 1 GB belegt", style = MaterialTheme.typography.bodyMedium)
                if (Files.nearlyFull(items)) Text("Der Speicher ist fast voll. Lösche nicht mehr benötigte Dateien; ihr Platz wird nach 30 Tagen frei.",
                    color = MaterialTheme.colorScheme.error)
            }
        }
        item { Header("Einträge importieren") }
        item { ImportSection() }
        item { Header("Geburtstermin") }
        item {
            OutlinedButton({ open(Record(SETTINGS_ID, Types.SETTINGS)) }, Modifier.fillMaxWidth().testTag("birth")) {
                Text(t.birth?.let { "Geboren am ${it.de()}" } ?: "Termin ${t.edd.de()} · Geburt eintragen")
            }
        }
        item { Header("Dropbox") }
        item { DropboxSection() }
        item { Header("Benachrichtigungen") }
        item {
            Column {
                Toggle("Termine", Prefs.APPOINTMENTS, true)
                Toggle("Fristen", Prefs.DEADLINES, true)
                Toggle("Änderungen vom anderen Handy", Prefs.PARTNER, true)
                QuietTime("Ruhe ab", Prefs.QUIET_FROM, "21:00")
                QuietTime("Ruhe bis", Prefs.QUIET_TO, "08:00")
            }
        }
        item { Header("Darstellung") }
        item { SwitchRow("Helles Design", light, setLight) }
        item { Header("App-Version") }
        item { UpdateSection() }
        if (trash.isNotEmpty()) {
            item { Header("Papierkorb (30 Tage)") }
            items(trash, { "trash" + it.id }) { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r[K.TITLE], Modifier.weight(1f))
                    TextButton({ repo.edit(r.id, r.type, mapOf(K.DELETED to "")) }) { Text("Wiederherstellen") }
                }
            }
        }
        item { Text("Du bist „${prefs.myName}“.", style = MaterialTheme.typography.bodySmall) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, rows: List<Record>, sub: (Record) -> String, open: (Record) -> Unit, add: () -> Unit) {
    item(title) {
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { Header(title) }
            TextButton(add, Modifier.testTag("add-$title")) { Text("Hinzufügen") }
        }
    }
    items(rows.sortedBy { it[K.TITLE] }, { it.id }) { r ->
        Card({ open(r) }, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(r[K.TITLE])
                if (sub(r).isNotBlank()) Text(sub(r), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    Switch(value, set, Modifier.testTag("switch-$label"))
}

@Composable
private fun Toggle(label: String, key: String, default: Boolean) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(context.repo.prefs.flag(key, default)) }
    SwitchRow(label, on) { on = it; context.repo.prefs.setFlag(key, it); ReminderScheduler.run(context) }
}

@Composable
private fun QuietTime(label: String, key: String, default: String) {
    val context = LocalContext.current
    var v by remember { mutableStateOf(context.repo.prefs.time(key, default).toString()) }
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("$label $v") }
    if (open) TimeDialog(v, { open = false }) { v = it; open = false; context.repo.prefs.setTime(key, it); ReminderScheduler.run(context) }
}

/** Übernimmt vorbereitete Einträge aus einer Datei, erst nach Vorschau und Bestätigung. */
@Composable
private fun ImportSection() {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Import.Item>?>(null) }
    var message by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            message = ""
            withContext(Dispatchers.IO) { runCatching { Import.parse(readLimited(context, uri)) } }
                .onSuccess { items = it }
                .onFailure { message = (it as? IllegalArgumentException)?.message ?: "Die Datei lässt sich nicht lesen." }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ runCatching { pick.launch(arrayOf("*/*")) }.onFailure { message = "Keine passende App gefunden." } }, Modifier.fillMaxWidth().testTag("import")) { Text("Datei auswählen") }
        if (message.isNotEmpty()) Text(message)
    }
    items?.let { list -> ImportDialog(list, { items = null }) { chosen -> repo.import(chosen); items = null; message = "Einträge übernommen." } }
}

fun readLimited(context: android.content.Context, uri: Uri): String {
    val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Nicht lesbar")
    val out = java.io.ByteArrayOutputStream()
    input.use {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            require(out.size() <= Import.MAX_BYTES) { "Die Datei ist zu groß." }
        }
    }
    return out.toByteArray().decodeToString()
}

@Composable
fun ImportDialog(items: List<Import.Item>, close: () -> Unit, apply: (List<Import.Item>) -> Unit) {
    val repo = LocalContext.current.repo
    val store by repo.store.collectAsState()
    val titles = remember(store, items) { Import.preview(store, items) }
    val known = remember { (people(repo.store.value.records.values) + repo.prefs.myName).filter { it.isNotBlank() }.distinct() }
    val unknown = remember(items) { Import.people(items).filter { it !in known } }
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    AlertDialog(
        close,
        confirmButton = { TextButton({ apply(Import.rename(items, names)) }, Modifier.testTag("import-ok"), enabled = titles.isNotEmpty()) { Text("Übernehmen") } },
        dismissButton = { TextButton(close) { Text("Abbrechen") } },
        title = { Text(when (titles.size) { 0 -> "Nichts Neues"; 1 -> "1 Eintrag übernehmen?"; else -> "${titles.size} Einträge übernehmen?" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text("Was ihr selbst schon eingetragen oder gelöscht habt, bleibt unverändert.")
                if (titles.isNotEmpty()) unknown.forEach { n ->
                    ChoiceField("Wer ist „$n“?", listOf(n to "$n (so lassen)") + known.map { it to it }, names[n] ?: n, Modifier.fillMaxWidth().testTag("person-$n")) { names = names + (n to it) }
                }
                titles.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        },
    )
}

/** Die zwei Schritte nach außen, im Test austauschbar. */
object DropboxLogin {
    var openBrowser: (android.content.Context, String) -> Unit = { c, url -> c.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    var exchange: (String, Pkce) -> String = { code, pkce -> DropboxClient.exchangeCode(BuildConfig.DROPBOX_APP_KEY, code, pkce) }
}

@Composable
private fun DropboxSection(joining: Boolean = false) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(repo.prefs.refreshToken != null) }
    var verifier by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf(repo.prefs.folder) }

    fun sync() {
        repo.sync()
        if (joining && repo.store.value.records[SETTINGS_ID]?.get(K.EDD).isNullOrEmpty()) {
            error("Verbunden, aber in diesem Ordner liegen noch keine Sprout-Daten. Bitte den Ordner prüfen und zuerst das andere Handy synchronisieren.")
        }
    }

    fun background(ok: String, f: () -> Unit) {
        busy = true
        scope.launch {
            message = withContext(Dispatchers.IO) { runCatching(f) }.fold({ ok }, { it.message ?: "Das hat nicht geklappt." })
            connected = repo.prefs.refreshToken != null
            busy = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (BuildConfig.DROPBOX_APP_KEY.isEmpty()) {
            Text("In dieser App-Version ist noch keine Dropbox-App hinterlegt.", Modifier.testTag("no-dropbox"))
            return@Column
        }
        OutlinedTextField(folder, { folder = it }, Modifier.fillMaxWidth().testTag("folder"), label = { Text("Ordner in der Dropbox") },
            supportingText = { Text("So, wie er in deiner Dropbox heißt, z. B. Familie/Baby. Er muss schon existieren. Den Unterordner ${if (BuildConfig.DEBUG) "Debug" else "Release"} legt die App selbst an.") })
        if (connected) {
            if (dropboxFolder(folder) != repo.prefs.folder) {
                Button({ background("Ordner übernommen.") { repo.prefs.folder = folder; sync() } }, enabled = !busy) { Text("Ordner übernehmen") }
            }
            Text(if (repo.prefs.lastSync == 0L) "Verbunden" else "Verbunden · zuletzt synchronisiert ${repo.prefs.lastSync.asLocal().let { "${it.toLocalDate().de()} %02d:%02d".format(it.hour, it.minute) }}")
            Button({ background("Synchronisiert.") { sync() } }, enabled = !busy) { Text("Jetzt synchronisieren") }
            TextButton({ background("Getrennt. Der Zugang dieses Handys gilt nicht mehr.") { repo.disconnect() } }, enabled = !busy) { Text("Auf diesem Handy trennen") }
        } else {
            Button({
                val pkce = Pkce()
                verifier = pkce.verifier
                DropboxLogin.openBrowser(context, pkce.authorizeUrl(BuildConfig.DROPBOX_APP_KEY))
            }) { Text("1. Bei Dropbox anmelden") }
            if (verifier.isNotEmpty()) {
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth().testTag("code"), label = { Text("2. Code von Dropbox einfügen") }, singleLine = true)
                Button({
                    // Jetzt festhalten: Der Hintergrundteil läuft erst später.
                    val (enteredCode, enteredFolder, pkce) = Triple(code, folder, Pkce(verifier))
                    background("Verbunden.") {
                        val token = DropboxLogin.exchange(enteredCode, pkce)
                        repo.prefs.folder = enteredFolder
                        repo.prefs.refreshToken = token
                        // Der Code gilt nur einmal.
                        code = ""; verifier = ""
                        sync()
                    }
                }, enabled = code.isNotBlank() && !busy) { Text("Verbinden") }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
}

@Composable
private fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    fun check(quiet: Boolean) {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { AppUpdater.check() } }
                .onSuccess { update = it; if (it == null && !quiet) message = "Du hast die neueste Version." }
                .onFailure { if (!quiet) message = "Prüfung nicht möglich. Bitte später erneut versuchen." }
            busy = false
        }
    }
    LaunchedEffect(Unit) { check(true) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${appName()} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.testTag("version"))
        val u = update
        if (u == null) {
            OutlinedButton({ check(false) }, enabled = !busy) { Text("Nach Updates suchen") }
        } else {
            Text("Neue Version ${u.versionName}")
            Button({
                busy = true; message = "Wird geladen …"
                scope.launch {
                    message = withContext(Dispatchers.IO) { runCatching { AppUpdater.download(context, u) } }
                        .fold({ context.tryStart(it); "" }, { it.message ?: "Download fehlgeschlagen." })
                    busy = false
                }
            }, enabled = !busy) { Text("Herunterladen und installieren") }
        }
        if (message.isNotEmpty()) Text(message)
    }
}
