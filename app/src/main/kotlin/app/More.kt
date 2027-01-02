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
        Header("Export übernehmen")
        Text("Übernimmt alle Daten aus einem Sprout-Export, z. B. aus Sprout Debug.")
        if (ready) ImportSection(backupOnly = true) else Text("Bitte zuerst deinen Namen eingeben.")
        Header("Mit vorhandenen Daten verbinden")
        Text("Für das zweite Handy: Geburtstermin und Einträge kommen aus der gemeinsamen Dropbox.")
        if (ready) DropboxSection(joining = true) else Text("Bitte zuerst deinen Namen eingeben.")
    }
}

@Composable
fun SettingsScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, light: Boolean, setLight: (Boolean) -> Unit, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val repo = context.repo
    val prefs = repo.prefs
    LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Header("Geburtstermin") }
        item {
            OutlinedButton({ open(Record(SETTINGS_ID, Types.SETTINGS)) }, Modifier.fillMaxWidth().testTag("birth")) {
                Text(t.birth?.let { "Geboren am ${it.de()}" } ?: "Termin ${t.edd.de()} · Geburt eintragen")
            }
        }
        item { Header("Gemeinsam nutzen (Dropbox)") }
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
        item { Header("Automatische Sicherung") }
        item { AutoBackupSection(items[SETTINGS_ID]) }
        item { Header("Sichern und umziehen") }
        item { ExportSection() }
        item { Header("Sicherung oder Datei einlesen") }
        item { ImportSection() }
        item { Header("App-Version") }
        item { UpdateSection() }
        item { Header("Papierkorb") }
        item {
            val n = trash(items).size
            OutlinedButton({ go(Screen.TRASH) }, Modifier.fillMaxWidth().testTag("trash")) { Text(if (n == 0) "Papierkorb ist leer" else if (n == 1) "1 Eintrag ansehen" else "$n Einträge ansehen") }
        }
        item { Text("Du bist „${prefs.myName}“.", style = MaterialTheme.typography.bodySmall) }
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
/** Was sich noch zurückholen lässt, zuletzt Gelöschtes zuerst. */
fun trash(items: Map<String, Record>): List<Record> {
    val now = System.currentTimeMillis()
    return items.values.filter { it.deleted && it[K.TITLE].isNotBlank() && !Merge.isPurged(it, now) && (it.type != Types.FILE || Files.parents(it).any { p -> p in items } && it[K.REMOVED] != "1") }
        .sortedByDescending { it.fields[K.DELETED]?.t }
}

@Composable
fun TrashScreen(items: Map<String, Record>) {
    val repo = LocalContext.current.repo
    val rows = trash(items)
    // Nichts ausgewählt = Frage ist zu
    var asking by remember { mutableStateOf<List<Record>>(emptyList()) }
    ScreenList {
        item("info") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (rows.isEmpty()) "Der Papierkorb ist leer." else "Wird nach 30 Tagen von selbst geleert.", Modifier.weight(1f).padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (rows.isNotEmpty()) TextButton({ asking = rows }, Modifier.testTag("empty-trash")) { Text("Alles löschen") }
            }
        }
        items(rows, { it.id }) { r ->
            val parent = if (r.type == Types.FILE) Files.parents(r).mapNotNull { items[it]?.get(K.TITLE) }.joinToString() else ""
            val sub = listOf(
                if (parent.isEmpty()) typeLabel(r) else "Datei bei: $parent",
                if (r.type == Types.FILE) megabytes(Files.size(r)) else "",
                r.fields[K.DELETED]?.let { "gelöscht am ${it.t.asLocal().toLocalDate().de()}" }.orEmpty(),
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 8.dp, 4.dp)) {
                    Text(r[K.TITLE], style = MaterialTheme.typography.bodyLarge)
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.align(Alignment.End)) {
                        TextButton({ asking = listOf(r) }, Modifier.testTag("purge-${r.id}")) { Text("Endgültig löschen", color = MaterialTheme.colorScheme.error) }
                        TextButton({ repo.edit(r.id, r.type, mapOf(K.DELETED to "")) }) { Text("Wiederherstellen") }
                    }
                }
            }
        }
    }
    if (asking.isNotEmpty()) AlertDialog(
        { asking = emptyList() },
        confirmButton = { TextButton({ repo.purge(asking); asking = emptyList() }, Modifier.testTag("purge-ok")) { Text("Endgültig löschen", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ asking = emptyList() }) { Text("Abbrechen") } },
        title = { Text(if (asking.size == 1) "„${asking.single()[K.TITLE]}“ endgültig löschen?" else "${asking.size} Einträge endgültig löschen?") },
        text = { Text("Das gilt für beide Handys und lässt sich hier nicht rückgängig machen. Zugehörige Fotos und PDFs werden auch aus der Dropbox entfernt. In den automatischen Sicherungen steht der Text noch bis zu vier Wochen.") },
    )
}

@Composable
private fun AutoBackupSection(settings: Record?) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()
    val connected = repo.prefs.refreshToken != null
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<AutoBackup.Snapshot>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Einmal pro Woche sichert die App alle Einträge in eurer Dropbox und behält die letzten vier Stände. Fotos und PDFs liegen dort schon einzeln.")
        Text(if (!connected) "Beginnt, sobald die Dropbox verbunden ist." else AutoBackup.last(settings)?.let { "Letzte Sicherung: ${it.de()}" } ?: "Noch keine Sicherung. Sie entsteht beim nächsten Abgleich.",
            Modifier.testTag("last-backup"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (connected) OutlinedButton({
            busy = true; message = ""
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { repo.backups() } }
                    .onSuccess { if (it.isEmpty()) message = "Noch keine Sicherung gefunden." else found = it }
                    .onFailure { message = "Die Sicherungen lassen sich gerade nicht laden. Gibt es Internet?" }
                busy = false
            }
        }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Früheren Stand zurückholen") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
    found?.let { list -> RestoreDialog(list, { found = null }) { repo.restore(it); found = null; message = "Stand vom ${LocalDate.parse(it.date).de()} zurückgeholt." } }
}

/** Zuerst den Tag wählen, dann bestätigen. */
@Composable
fun RestoreDialog(list: List<AutoBackup.Snapshot>, close: () -> Unit, apply: (AutoBackup.Snapshot) -> Unit) {
    val store by LocalContext.current.repo.store.collectAsState()
    val differences = remember(store, list) { list.map { AutoBackup.differences(store, it.store) } }
    var chosen by remember { mutableStateOf<Int?>(null) }
    val n = chosen
    AlertDialog(
        close,
        confirmButton = { if (n != null) TextButton({ apply(list[n]) }, Modifier.testTag("restore-ok"), enabled = differences[n] > 0) { Text("Zurückholen") } },
        dismissButton = { TextButton({ if (n != null) chosen = null else close() }) { Text(if (n != null) "Zurück" else "Abbrechen") } },
        title = { Text(if (n == null) "Welcher Stand?" else "Stand vom ${LocalDate.parse(list[n].date).de()} zurückholen?") },
        text = {
            if (n == null) Column {
                list.forEachIndexed { i, s ->
                    TextButton({ chosen = i }, Modifier.fillMaxWidth().testTag("snapshot-$i")) {
                        Text("${LocalDate.parse(s.date).de()} · " + if (differences[i] == 0) "wie jetzt" else "${differences[i]} anders als jetzt")
                    }
                }
            } else Text(if (differences[n] == 0) "Dieser Stand ist derselbe wie jetzt."
                else (if (differences[n] == 1) "1 Eintrag wird" else "${differences[n]} Einträge werden") + " auf beiden Handys auf diesen Stand gesetzt, auch seither Geändertes und Gelöschtes. Was seither neu dazukam, bleibt.")
        },
    )
}

@Composable
private fun ExportSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = true; message = "Wird exportiert. Bitte diese Seite offen lassen …"
            message = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt").let { it ?: throw java.io.IOException() }.use(context.repo::export)
                }.onFailure {
                    // Keine halbe Datei liegen lassen
                    runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
                }
            }.fold({ if (it == 0) "Export gespeichert." else "Export gespeichert. Nicht enthalten, weil das Original nicht auffindbar ist: $it." },
                { "Der Export hat nicht geklappt. Für Fotos und PDFs, die nur in der Dropbox liegen, braucht es Internet." })
            busy = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Alle Einträge, Einstellungen zur Schwangerschaft, Fotos und PDFs in einer Datei, z. B. als Sicherung oder für die andere Sprout-App. Die Datei ist nicht verschlüsselt.")
        OutlinedButton({ runCatching { create.launch("sprout-export-${LocalDate.now()}.zip") }.onFailure { message = "Keine passende App gefunden." } },
            Modifier.fillMaxWidth().testTag("export"), enabled = !busy) { Text("Alles exportieren") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
}

@Composable
private fun ImportSection(backupOnly: Boolean = false) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Import.Item>?>(null) }
    var backup by remember { mutableStateOf<Backup.Content?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            message = ""; busy = true
            withContext(Dispatchers.IO) {
                runCatching {
                    if (isZip(context, uri)) backup = context.contentResolver.openInputStream(uri)!!.use(repo::readBackup)
                    else {
                        require(!backupOnly) { "Das ist kein Sprout-Export." }
                        items = Import.parse(readLimited(context, uri))
                    }
                }
            }.onFailure { message = if (it is IllegalArgumentException || it is NewerDataException) it.message.orEmpty() else "Die Datei lässt sich nicht lesen." }
            busy = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ runCatching { pick.launch(arrayOf("*/*")) }.onFailure { message = "Keine passende App gefunden." } }, Modifier.fillMaxWidth().testTag("import"), enabled = !busy) { Text("Datei auswählen") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
    items?.let { list -> ImportDialog(list, { items = null }) { chosen -> repo.import(chosen); items = null; message = "Einträge übernommen." } }
    backup?.let { c ->
        BackupDialog(c, { backup = null; repo.discardBackup() }) {
            backup = null; busy = true
            scope.launch {
                message = withContext(Dispatchers.IO) { runCatching { repo.importBackup(c) } }.fold({ "Export übernommen." }, { it.message ?: "Das hat nicht geklappt." })
                busy = false
            }
        }
    }
}

private fun isZip(context: android.content.Context, uri: Uri): Boolean =
    context.contentResolver.openInputStream(uri)?.use { it.read() == 'P'.code && it.read() == 'K'.code } == true

@Composable
fun BackupDialog(c: Backup.Content, close: () -> Unit, apply: () -> Unit) = AlertDialog(
    close,
    confirmButton = { TextButton(apply, Modifier.testTag("backup-ok")) { Text("Übernehmen") } },
    dismissButton = { TextButton(close) { Text("Abbrechen") } },
    title = { Text("Export übernehmen?") },
    text = { Text("${if (c.entries == 1) "1 Eintrag" else "${c.entries} Einträge"} und ${if (c.files.size == 1) "1 Datei" else "${c.files.size} Dateien"}. Hast du hier etwas später geändert als im Export, bleibt deine Änderung.") },
)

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
    var share: (android.content.Context, String) -> Unit = { c, url ->
        c.tryStart(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
    }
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

    fun sync() {
        repo.sync()
        if (joining && repo.store.value.records[SETTINGS_ID]?.get(K.EDD).isNullOrEmpty()) {
            error("Verbunden, aber in dieser Dropbox liegen noch keine Sprout-Daten. Bitte zuerst das andere Handy synchronisieren und prüfen, ob es dasselbe Dropbox-Konto ist.")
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
        if (connected) {
            Text(if (repo.prefs.lastSync == 0L) "Verbunden" else "Verbunden · zuletzt synchronisiert ${repo.prefs.lastSync.asLocal().let { "${it.toLocalDate().de()} %02d:%02d".format(it.hour, it.minute) }}")
            Button({ background("Synchronisiert.") { sync() } }, enabled = !busy) { Text("Jetzt synchronisieren") }
            TextButton({ background("Getrennt. Der Zugang dieses Handys gilt nicht mehr.") { repo.disconnect() } }, enabled = !busy) { Text("Auf diesem Handy trennen") }
        } else {
            Text("Beide Handys melden sich mit demselben Dropbox-Konto an. Sprout erreicht dort nur seinen eigenen Ordner unter „Apps“, sonst nichts.")
            // Beide Wege benutzen denselben Vorgang, der Code passt also immer.
            fun url(): String {
                if (verifier.isEmpty()) verifier = Pkce().verifier
                return Pkce(verifier).authorizeUrl(BuildConfig.DROPBOX_APP_KEY)
            }
            Button({ DropboxLogin.openBrowser(context, url()) }, Modifier.testTag("login")) { Text("1. Bei Dropbox anmelden") }
            Text("Gehört das Konto jemand anderem? Dann schick den Link dorthin. Dort wird der Zugriff erlaubt und du bekommst nur den Code zurück. Das Passwort ist auf diesem Handy nicht nötig.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ DropboxLogin.share(context, url()) }, Modifier.testTag("other-device")) { Text("Oder: Link an ein anderes Gerät schicken") }
            if (verifier.isNotEmpty()) {
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth().testTag("code"), label = { Text("2. Code von Dropbox einfügen") }, singleLine = true)
                Button({
                    // Jetzt festhalten: Der Hintergrundteil läuft erst später.
                    val (enteredCode, pkce) = code to Pkce(verifier)
                    background("Verbunden.") {
                        val token = DropboxLogin.exchange(enteredCode, pkce)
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
