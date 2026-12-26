package at.sprout.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("name"), label = { Text("Dein Name") }, singleLine = true)
        Header("Erstes Handy")
        PickerField("Geburtstermin", runCatching { LocalDate.parse(edd).de() }.getOrDefault(""), { edd = "" }, Modifier.testTag("edd")) { dismiss ->
            DateDialog(edd, dismiss) { edd = it; dismiss() }
        }
        Text("Der errechnete Termin steht im Eltern-Kind-Pass.", style = MaterialTheme.typography.bodySmall)
        Button({
            repo.prefs.myName = name
            repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to edd))
        }, Modifier.fillMaxWidth().testTag("start"), enabled = ready && edd.isNotEmpty()) { Text("Los geht's") }
        Header("Zweites Handy")
        Text("Auf dem ersten Handy „Mehr“ → „Zweites Handy verbinden“ öffnen und den Code scannen.")
        ScanButton(ready) { repo.prefs.myName = name }
    }
}

@Composable
private fun ScanButton(enabled: Boolean, before: () -> Unit = {}) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@rememberLauncherForActivityResult
        val access = Pairing.decode(text, BuildConfig.DROPBOX_APP_KEY)
        if (access == null) {
            message = "Dieser Code passt nicht. Beide Handys brauchen dieselbe App in der neuesten Version."
        } else {
            repo.prefs.folder = access.folder
            repo.prefs.refreshToken = access.refreshToken
            before()
            message = "Verbunden. Daten werden geladen …"
            scope.launch {
                message = withContext(Dispatchers.IO) { runCatching { repo.sync() } }
                    .fold({ "Verbunden." }, { repo.syncError.value })
            }
        }
    }
    OutlinedButton({
        scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false).setPrompt("QR-Code vom anderen Handy scannen"))
    }, Modifier.fillMaxWidth(), enabled = enabled) { Text("QR-Code scannen") }
    if (message.isNotEmpty()) Text(message)
}

@Composable
fun MoreScreen(items: Map<String, Record>, t: Timeline, open: (Record) -> Unit, add: (Editing) -> Unit, light: Boolean, setLight: (Boolean) -> Unit) {
    val context = LocalContext.current
    val repo = context.repo
    val prefs = repo.prefs
    val visible = items.values.filter { !it.deleted }
    val trash = items.values.filter { it.deleted && it[K.TITLE].isNotBlank() && System.currentTimeMillis() - (it.fields[K.DELETED]?.t ?: 0) < Merge.TRASH_MILLIS }
    LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        section("Kontakte", visible.filter { it.type == Types.CONTACT }, { it[K.GROUP] }, open) { add(Editing(newId(), Types.CONTACT)) }
        section("Notizen", visible.filter { it.type == Types.NOTE }, { it[K.NOTE].take(80) }, open) { add(Editing(newId(), Types.NOTE)) }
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

@Composable
private fun DropboxSection() {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(repo.prefs.refreshToken != null) }
    var verifier by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf(repo.prefs.folder) }
    var qr by remember { mutableStateOf(false) }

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
            supportingText = { Text("Muss schon existieren, z. B. Familie/Baby. Leer lassen, wenn die Dropbox-App nur ihren eigenen App-Ordner sieht.") })
        if (connected) {
            if (dropboxFolder(folder) != repo.prefs.folder) {
                Button({ background("Ordner übernommen. Das zweite Handy bitte neu verbinden.") { repo.prefs.folder = folder; repo.sync() } }, enabled = !busy) { Text("Ordner übernehmen") }
            }
            Text(if (repo.prefs.lastSync == 0L) "Verbunden" else "Verbunden · zuletzt synchronisiert ${repo.prefs.lastSync.asLocal().let { "${it.toLocalDate().de()} %02d:%02d".format(it.hour, it.minute) }}")
            Button({ background("Synchronisiert.") { repo.sync() } }, enabled = !busy) { Text("Jetzt synchronisieren") }
            OutlinedButton({ qr = true }, enabled = dropboxFolder(folder) == repo.prefs.folder) { Text("Zweites Handy verbinden") }
            TextButton({ repo.prefs.refreshToken = null; connected = false; message = "" }) { Text("Auf diesem Handy trennen") }
        } else {
            Button({
                val pkce = Pkce()
                verifier = pkce.verifier
                context.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(pkce.authorizeUrl(BuildConfig.DROPBOX_APP_KEY))))
            }) { Text("1. Bei Dropbox anmelden") }
            if (verifier.isNotEmpty()) {
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("2. Code von Dropbox einfügen") }, singleLine = true)
                Button({
                    background("Verbunden.") {
                        repo.prefs.folder = folder
                        repo.prefs.refreshToken = DropboxClient.exchangeCode(BuildConfig.DROPBOX_APP_KEY, code, Pkce(verifier))
                        repo.sync()
                    }
                    code = ""
                }, enabled = code.isNotBlank() && !busy) { Text("Verbinden") }
            }
            ScanButton(!busy) { connected = true; folder = repo.prefs.folder }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
    if (qr) PairingDialog(Pairing.Access(repo.prefs.refreshToken.orEmpty(), repo.prefs.folder)) { qr = false }
}

/** Der Code enthält den Dropbox-Zugang: kein Screenshot, schließt nach einer Minute. */
@Composable
private fun PairingDialog(access: Pairing.Access, close: () -> Unit) {
    val window = LocalActivity.current?.window
    DisposableEffect(Unit) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(Unit) { delay(60_000); close() }
    val image = remember(access) { qrCode(Pairing.encode(BuildConfig.DROPBOX_APP_KEY, access)).asImageBitmap() }
    AlertDialog(
        close, confirmButton = { TextButton(close) { Text("Fertig") } }, title = { Text("Zweites Handy verbinden") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Diesen Code nur mit dem zweiten Handy scannen. Er enthält den Zugang zu deiner Dropbox.")
                Image(image, "QR-Code", Modifier.fillMaxWidth().aspectRatio(1f).padding(top = 12.dp))
            }
        },
    )
}

fun qrCode(text: String, size: Int = 600): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { if (m[it % size, it / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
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
