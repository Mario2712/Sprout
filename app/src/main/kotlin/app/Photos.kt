package at.sprout.app

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import at.sprout.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.Locale

/** Prüft eine ausgewählte Datei, macht die Vorschau und legt sie zum Hochladen bereit. */
object FileImport {
    private const val PREVIEW = 1600

    /** Langsam: nur im Hintergrund. Wirft IOException mit einer Meldung für die Anzeige. */
    @Synchronized
    fun add(context: Context, parent: String, title: String, uri: Uri): String {
        val repo = context.repo
        val tmp = File(context.cacheDir, "import").apply { mkdirs() }.let { File.createTempFile("neu", null, it) }
        try {
            // Höchstens ein Byte mehr als erlaubt lesen, damit ein riesiges Video nicht erst kopiert wird
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Die Datei lässt sich nicht öffnen.")
            input.use { i ->
                tmp.outputStream().use { o ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (total <= Files.MAX_SIZE) {
                        val n = i.read(buffer)
                        if (n < 0) break
                        o.write(buffer, 0, n)
                        total += n
                    }
                }
            }
            val kind = FileKind.sniff(tmp.inputStream().use { i -> ByteArray(16).let { it.copyOf(i.read(it).coerceAtLeast(0)) } })
            Files.refuse(repo.store.value.records, parent, kind, tmp.length())?.let { throw IOException(it) }
            kind!!
            val hash = Files.hash(tmp)
            repo.sameFile(hash, tmp.length(), kind)?.let { same ->
                if (parent in Files.parents(same)) throw IOException("Diese Datei hängt hier schon.")
                repo.edit(same.id, Types.FILE, Files.link(parent) + (K.HASH to hash))
                return same.id
            }
            val id = newId()
            val preview = runCatching { if (kind == FileKind.PDF) pdf(tmp) else photo(tmp) }
                .getOrElse { throw IOException("Die Datei ist beschädigt oder geschützt.", it) }
            repo.box.preview(id).apply { parentFile!!.mkdirs() }.outputStream().use { preview.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            preview.recycle()
            repo.box.outbox(id).also { it.parentFile!!.mkdirs(); tmp.copyTo(it) }
            val today = LocalDate.now()
            val name = if (kind == FileKind.PDF) displayName(context, uri) ?: "PDF ${today.de()}" else "Foto ${today.de()}"
            repo.edit(id, Types.FILE, mapOf(
                K.PARENT to parent, K.TITLE to name, K.SIZE to "${tmp.length()}", K.HASH to hash,
                K.PATH to Files.path(id, title.ifBlank { name }, kind, today),
            ))
            return id
        } catch (e: SecurityException) {
            throw IOException("Kein Zugriff auf die Datei.", e)
        } finally {
            tmp.delete()
        }
    }

    private fun displayName(c: Context, uri: Uri): String? = runCatching {
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Verkleinert schon beim Lesen und beachtet die Drehung aus der Kamera. */
    private fun photo(f: File): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = PREVIEW.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1) d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }

    private fun pdf(f: File): Bitmap = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { doc ->
            doc.openPage(0).use { page ->
                val scale = PREVIEW.toFloat() / maxOf(page.width, page.height)
                Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }
}

fun megabytes(bytes: Long): String = if (bytes in 1 until 1024 * 1024) "${(bytes + 1023) / 1024} KB" else String.format(Locale.GERMAN, "%.1f MB", bytes / 1024.0 / 1024.0)

private fun cameraFile(c: Context) = File(c.cacheDir, "camera/foto.jpg")
private fun shared(c: Context, f: File): Uri = FileProvider.getUriForFile(c, "${c.packageName}.files", f)

/** Gibt der Kamera-App ausdrücklich Schreibrecht für genau diese eine Datei. */
private class TakePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri("", input)
        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** Vorschaubild vom Handy; null, solange es noch lädt oder fehlt. */
@Composable
private fun rememberPreview(id: String, maxPixels: Int): ImageBitmap? {
    val repo = LocalContext.current.repo
    val revision by repo.filesRevision.collectAsState()
    return produceState<ImageBitmap?>(null, id, revision) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            val path = repo.box.preview(id).path
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(path, it) }
            val options = BitmapFactory.Options().apply { while (maxOf(size.outWidth, size.outHeight) / (inSampleSize.coerceAtLeast(1) * 2) >= maxPixels) inSampleSize = inSampleSize.coerceAtLeast(1) * 2 }
            BitmapFactory.decodeFile(path, options)?.asImageBitmap()
        }
    }.value
}

@Composable
fun Thumb(r: Record, modifier: Modifier, onClick: (() -> Unit)?) {
    val image = rememberPreview(r.id, 300)
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Anzeigen", onClick = onClick).testTag("file") else Modifier),
        Alignment.Center,
    ) {
        if (image != null) Image(image, r[K.TITLE], Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else {
            // Kurz warten, sonst blitzt der Hinweis bei jedem Öffnen auf
            val late by produceState(false) { kotlinx.coroutines.delay(1000); value = true }
            if (late) Text(if (r[K.UPLOADED] == "1") "Lädt …" else "Noch nicht da", style = MaterialTheme.typography.labelMedium)
        }
        val label = listOfNotNull("PDF".takeIf { FileKind.ofPath(r[K.PATH]) == FileKind.PDF }, "wartet".takeIf { r[K.UPLOADED] != "1" }).joinToString(" · ")
        if (label.isNotEmpty()) Text(
            label, Modifier.align(Alignment.BottomStart).fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)).padding(6.dp, 2.dp),
            style = MaterialTheme.typography.labelMedium, maxLines = 1,
        )
    }
}

/** Fotos und PDFs eines Eintrags samt Knöpfen zum Hinzufügen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Attachments(parent: String, title: String) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    val store by repo.store.collectAsState()
    val files = remember(store, parent) { Files.of(store.records, parent) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<String?>(null) }
    val items = remember(store) { Catalog.effective(store) }
    val all = remember(items) { Files.all(items) }
    val others = remember(all, parent) { all.filter { parent !in Files.parents(it) } }

    fun addAll(uris: List<Uri>) {
        if (uris.isEmpty()) return
        busy = true
        message = ""
        scope.launch {
            val before = repo.store.value.records.keys
            val results = withContext(Dispatchers.IO) { uris.map { uri -> runCatching { FileImport.add(context, parent, title, uri) } } }
            note = if (results.any { it.getOrNull() in before }) "Schon vorhanden: verknüpft statt noch einmal hochgeladen." else ""
            message = results.mapNotNull { it.exceptionOrNull() }.map { if (it is IOException) it.message.orEmpty() else "Das hat nicht geklappt." }.distinct().joinToString("\n")
            busy = false
        }
    }

    val camera = rememberLauncherForActivityResult(TakePhoto()) { ok -> if (ok) addAll(listOf(Uri.fromFile(cameraFile(context)))) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Files.MAX_PER_ENTRY)) { addAll(it) }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addAll(it) }
    fun start(f: () -> Unit) { runCatching(f).onFailure { message = "Keine passende App gefunden." } }

    Column(Modifier.fillMaxWidth().testTag("attach-$parent"), Arrangement.spacedBy(8.dp)) {
        Text("Fotos und PDFs (${files.size} von ${Files.MAX_PER_ENTRY})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        if (files.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            files.forEach { r -> key(r.id) { Thumb(r, Modifier.size(104.dp)) { shown = r.id } } }
        }
        val free = !busy && files.size < Files.MAX_PER_ENTRY
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ start { camera.launch(shared(context, cameraFile(context).apply { parentFile!!.mkdirs(); delete() })) } }, enabled = free) { Text("Kamera") }
            OutlinedButton({ start { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }, enabled = free) { Text("Fotos") }
            OutlinedButton({ start { documents.launch(arrayOf("application/pdf")) } }, enabled = free) { Text("PDF") }
            // Immer an derselben Stelle, sobald es überhaupt Dateien gibt; sonst wirkt der Knopf wie verschwunden.
            if (all.isNotEmpty()) OutlinedButton({ choosing = true }, Modifier.testTag("existing"), enabled = free) { Text("Schon hochgeladen") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (note.isNotEmpty()) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (message.isNotEmpty()) Text(message, Modifier.testTag("file-message"), color = MaterialTheme.colorScheme.error)
    }
    shown?.let { id -> store.records[id]?.takeIf { !it.deleted }?.let { FileViewer(it, items, parent) { shown = null } } }
    if (choosing) AlertDialog(
        { choosing = false }, confirmButton = { TextButton({ choosing = false }) { Text("Schließen") } },
        title = { Text(if (others.isEmpty()) "Keine weitere Datei" else "Welche Datei gehört auch hierher?") },
        text = {
            if (others.isEmpty()) Text("Alle Dateien, die ihr schon hochgeladen habt, hängen bereits bei diesem Eintrag.")
            else androidx.compose.foundation.lazy.LazyColumn(Modifier.testTag("choose-file")) {
                items(others.size, { others[it].id }) { i ->
                    val r = others[i]
                    Row(Modifier.fillMaxWidth().clickable {
                        repo.edit(r.id, Types.FILE, Files.link(parent)); choosing = false; note = "Verknüpft. Die Datei liegt weiterhin nur einmal in der Dropbox."
                    }.testTag("use-${r.id}").padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Thumb(r, Modifier.size(56.dp), null)
                        Column(Modifier.weight(1f)) {
                            Text(r[K.TITLE], maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("Bei: " + Files.usedBy(items, r).joinToString { it[K.TITLE] }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
    )
}

/** Vollbild mit Zoom. Zeigt die Vorschau, das Original öffnet eine andere App. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileViewer(r: Record, items: Map<String, Record>, parent: String? = null, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val uses = remember(items, r) { Files.usedBy(items, r) }
    var askDelete by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize().testTag("viewer")) {
        Column {
            TopAppBar(
                { Text(r[K.TITLE], maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Schließen") } },
                actions = { IconButton({ askDelete = true }) { Icon(Icons.Default.Delete, "Datei löschen") } },
            )
            val image = rememberPreview(r.id, 1600)
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            Box(
                Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        val x = size.width * (scale - 1) / 2
                        val y = size.height * (scale - 1) / 2
                        offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                    }
                },
                Alignment.Center,
            ) {
                if (image == null) Text("Die Vorschau ist noch nicht auf diesem Handy.")
                else Image(image, r[K.TITLE], Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y))
            }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp)) {
                r.fields[K.PATH]?.let { Text("Von ${displayName(it.by)}, ${it.t.asLocal().toLocalDate().de()} · ${megabytes(Files.size(r))}") }
                if (uses.size > 1) Text("Verwendet bei: ${uses.joinToString { it[K.TITLE] }}", Modifier.testTag("uses"), style = MaterialTheme.typography.bodyMedium)
                if (r[K.UPLOADED] != "1") Text("Noch nicht in der Dropbox.", style = MaterialTheme.typography.bodyMedium)
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button({
                    busy = true
                    message = ""
                    scope.launch {
                        val file = withContext(Dispatchers.IO) { runCatching { repo.original(r) } }
                        busy = false
                        file.onSuccess { f ->
                            if (f == null) message = "Das Original ist auf dem anderen Handy und noch nicht hochgeladen."
                            else context.tryStart(Intent(Intent.ACTION_VIEW)
                                .setDataAndType(shared(context, f), FileKind.ofPath(r[K.PATH])?.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        }.onFailure { message = "Das Original ließ sich nicht laden. Bist du online?" }
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Original öffnen") }
            }
        }
    }
    val several = parent != null && uses.size > 1
    if (askDelete) AlertDialog(
        { askDelete = false },
        confirmButton = {
            if (several) TextButton({ repo.detach(r, parent!!); close() }, Modifier.testTag("detach")) { Text("Nur hier entfernen") }
            TextButton({ repo.editWithUndo(r, mapOf(K.DELETED to "1"), "In den Papierkorb verschoben"); close() }) { Text(if (uses.size > 1) "Überall löschen" else "Löschen") }
        },
        dismissButton = { TextButton({ askDelete = false }) { Text("Abbrechen") } },
        title = { Text(if (several) "Datei entfernen?" else "Datei löschen?") },
        text = { Text((if (uses.size > 1) "Sie wird bei ${uses.size} Einträgen verwendet: ${uses.joinToString { it[K.TITLE] }}. " else "") + "Gelöschte Dateien bleiben 30 Tage im Papierkorb und verschwinden dann auch aus der Dropbox.") },
    )
}

/** Die letzten Dateien, dahinter „Alle“. */
@Composable
fun RecentFiles(items: Map<String, Record>, trash: () -> Unit, all: () -> Unit) {
    val files = remember(items) { Files.all(items) }
    var shown by remember { mutableStateOf<String?>(null) }
    Column {
        if (files.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            files.take(3).forEach { r -> key(r.id) { Thumb(r, Modifier.weight(1f).aspectRatio(1f)) { shown = r.id } } }
            repeat(3 - files.size) { Spacer(Modifier.weight(1f)) }
        }
        if (files.isEmpty()) Text("Noch keine. Fotos und PDFs hängt ihr direkt an einen Termin, eine Aufgabe oder eine Notiz.", Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else TextButton(all, Modifier.testTag("all-files")) { Text("Alle ansehen (${files.size}) · ${megabytes(Files.used(items) - Files.inTrash(items))} von 1 GB") }
        val gone = Files.inTrash(items)
        if (gone > 0) TextButton(trash, Modifier.testTag("trash-size")) { Text("Papierkorb belegt noch ${megabytes(gone)}") }
        if (Files.nearlyFull(items)) Text("Der Speicher ist fast voll. Lösche nicht mehr benötigte Dateien und leere danach den Papierkorb.",
            color = MaterialTheme.colorScheme.error)
    }
    shown?.let { id -> items[id]?.takeIf { !it.deleted }?.let { FileViewer(it, items) { shown = null } } }
}

/** Was die andere Person in den letzten zwei Wochen hinzugefügt hat. */
@Composable
fun LatestFile(items: Map<String, Record>, me: String, open: (Record) -> Unit) {
    val since = System.currentTimeMillis() - 14L * 24 * 60 * 60 * 1000
    val r = remember(items) { Files.all(items).firstOrNull { f -> f.fields[K.PATH]?.let { it.t > since && displayName(it.by) != me } == true } } ?: return
    val parent = Files.usedBy(items, r).firstOrNull() ?: return
    Card({ open(parent) }, Modifier.fillMaxWidth().padding(top = 12.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Thumb(r, Modifier.size(64.dp)) { open(parent) }
            Column(Modifier.weight(1f)) {
                Text("Neu von ${displayName(r.fields.getValue(K.PATH).by)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(parent[K.TITLE], style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Alle Dateien auf einen Blick. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(items: Map<String, Record>, close: () -> Unit) {
    androidx.activity.compose.BackHandler { close() }
    val files = remember(items) { Files.all(items) }
    var shown by remember { mutableStateOf<String?>(null) }
    Scaffold(topBar = {
        TopAppBar({ Text("Fotos und PDFs") }, navigationIcon = { IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } })
    }) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).padding(horizontal = 16.dp)) {
            if (files.isEmpty()) Text("Noch keine Dateien. Öffne einen Termin, eine Untersuchung, eine Besorgung oder eine Notiz und füge dort Fotos oder PDFs hinzu.")
            val alike = remember(items) { Files.lookAlikes(items).sumOf { it.size - 1 } }
            var busy by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("") }
            val repo = LocalContext.current.repo
            val scope = rememberCoroutineScope()
            if (alike > 0 && message.isEmpty()) Card(Modifier.fillMaxWidth().padding(vertical = 8.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp, 12.dp, 8.dp, 4.dp)) {
                    Text(if (alike == 1) "1 Datei ist vermutlich doppelt." else "$alike Dateien sind vermutlich doppelt.")
                    Text("Beim Zusammenführen vergleicht die App den Inhalt. Die Datei bleibt dann einmal und hängt weiter bei allen Einträgen.", style = MaterialTheme.typography.bodyMedium)
                    TextButton({
                        busy = true
                        scope.launch {
                            message = withContext(Dispatchers.IO) { runCatching { repo.mergeDuplicates() } }.fold(
                                { if (it == 0) "Keine echten Doppelten gefunden." else if (it == 1) "1 doppelte Datei entfernt." else "$it doppelte Dateien entfernt." },
                                { "Das hat nicht geklappt. Zum Vergleichen müssen die Dateien geladen werden. Bist du online?" })
                            busy = false
                        }
                    }, Modifier.align(Alignment.End).testTag("merge"), enabled = !busy) { Text("Zusammenführen") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) Text(message, Modifier.padding(vertical = 8.dp).testTag("merge-result"))
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp), Modifier.testTag("files"), contentPadding = PaddingValues(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(files, { it.id }) { r ->
                    Column {
                        Thumb(r, Modifier.fillMaxWidth().aspectRatio(1f)) { shown = r.id }
                        Text(Files.usedBy(items, r).joinToString { it[K.TITLE] }, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        r.fields[K.PATH]?.let { Text(it.t.asLocal().toLocalDate().de(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
    shown?.let { id -> items[id]?.takeIf { !it.deleted }?.let { FileViewer(it, items) { shown = null } } }
}
