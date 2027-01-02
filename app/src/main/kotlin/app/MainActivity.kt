package at.sprout.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import at.sprout.core.*
import kotlinx.coroutines.flow.collectLatest

/** Material-Symbole, die im kleinen Satz nicht enthalten sind. */
private fun icon(name: String, path: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black)).build()

private val FolderIcon = icon("Folder", "M10,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8z")
val PeopleIcon = icon("People", "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3z" +
    "M8,13c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z")

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Heute", Icons.Default.Home),
    PLAN("Plan", Icons.Default.DateRange),
    LISTS("Listen", Icons.Default.CheckCircle),
    FILE("Akte", FolderIcon),
}

class MainActivity : ComponentActivity() {
    private val requested = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readTarget(intent)
        setContent {
            var light by remember { mutableStateOf(repo.prefs.flag(Prefs.LIGHT, false)) }
            LaunchedEffect(light) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (light) SystemBarStyle.light(clear, clear) else SystemBarStyle.dark(clear)
                enableEdgeToEdge(style, style)
            }
            MaterialTheme(colorScheme = if (light) lightColors else darkColors) {
                Surface(Modifier.fillMaxSize()) {
                    App(requested, light) { light = it; repo.prefs.setFlag(Prefs.LIGHT, it) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readTarget(intent)
    }

    private fun readTarget(i: Intent?) {
        i?.getStringExtra(Notify.EXTRA_TARGET)?.let { requested.value = it }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        repo.cleanUp()
        ReminderScheduler.run(this)
        if (repo.prefs.refreshToken != null) Work.syncSoon(this, 0)
    }

    override fun onStop() {
        visible = false
        repo.flush()
        super.onStop()
    }

    companion object {
        @Volatile var visible = false
    }
}

// Debug ist orange statt grün, damit man beide Apps nicht verwechselt.
private val darkAccent = if (BuildConfig.DEBUG) Color(0xFFFFB07A) else Color(0xFF8FD6A8)
private val lightAccent = if (BuildConfig.DEBUG) Color(0xFFA5480A) else Color(0xFF1E6B41)

private val darkColors = darkColorScheme(
    primary = darkAccent, onPrimary = Color(0xFF10261A),
    primaryContainer = Color(0xFF234A34), onPrimaryContainer = Color(0xFFCDEFD8),
    secondary = Color(0xFFB4CCBB), secondaryContainer = Color(0xFF2B4034), onSecondaryContainer = Color(0xFFD3E8DA),
    background = Color(0xFF0F1512), onBackground = Color(0xFFDFE5E0),
    surface = Color(0xFF0F1512), onSurface = Color(0xFFDFE5E0),
    surfaceVariant = Color(0xFF2A332D), onSurfaceVariant = Color(0xFFBCC8BF),
    surfaceContainerLow = Color(0xFF161E19), surfaceContainer = Color(0xFF1A231D),
    surfaceContainerHigh = Color(0xFF222C25), surfaceContainerHighest = Color(0xFF2A352E),
    tertiary = Color(0xFFF0B48A), onTertiary = Color(0xFF3A1E08),
    outline = Color(0xFF87938A), outlineVariant = Color(0xFF38443B),
)
private val lightColors = lightColorScheme(
    primary = lightAccent, onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFD8), onPrimaryContainer = Color(0xFF0B2A19),
    secondary = Color(0xFF4A6353), secondaryContainer = Color(0xFFD3E8DA), onSecondaryContainer = Color(0xFF0B1F13),
    tertiary = Color(0xFFA5480A), onTertiary = Color.White,
    background = Color(0xFFF7FBF7), surface = Color(0xFFF7FBF7),
    surfaceContainerLow = Color(0xFFF0F5F1), surfaceContainer = Color(0xFFEAF1EC),
    surfaceContainerHigh = Color(0xFFE4ECE6), surfaceContainerHighest = Color(0xFFDEE7E0),
)

/** Was gerade bearbeitet wird. */
data class Editing(val id: String, val type: String, val preset: Map<String, String> = emptyMap(), /** Wird beim Speichern durch diesen Eintrag ersetzt */ val replaces: String = "") : java.io.Serializable {
    private companion object { const val serialVersionUID = 1L }
}

/** Alles, darüber kurz die Meldung mit „Rückgängig“. */
@Composable
private fun App(requested: MutableState<String?>, light: Boolean, setLight: (Boolean) -> Unit) = Box(Modifier.fillMaxSize()) {
    val repo = LocalContext.current.repo
    val host = remember { SnackbarHostState() }
    LaunchedEffect(repo) {
        repo.undo.collectLatest { if (host.showSnackbar(it.text, "Rückgängig", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) it.run() }
    }
    AppContent(requested, light, setLight)
    // Über Leiste und Plus-Knopf, damit nichts verdeckt wird.
    SnackbarHost(host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 168.dp)) { Snackbar(it, Modifier.testTag("snackbar")) }
}

private val hints = mapOf(
    Tab.HOME to "Hier steht, was als Nächstes ansteht. Kästchen antippen hakt ab, die Zeile antippen öffnet sie. Mit dem Plus tragt ihr Neues ein.",
    Tab.PLAN to "Alles mit Datum. Den Zeitstrahl könnt ihr nach links und rechts schieben. Unter „Vorsorge“ stehen alle Untersuchungen und Impfungen.",
    Tab.LISTS to "Einen Abschnitt antippen klappt ihn auf oder zu. Die Zahl zeigt, wie viel darin steht.",
    Tab.FILE to "Zum Nachschlagen: Befunde, Karenz, Kontakte und Dokumente. Ganz unten findet ihr die Hilfe.",
)

/** Kurze Erklärung beim ersten Besuch eines Bereichs, danach nie wieder. */
@Composable
private fun HintCard(tab: Tab) {
    val prefs = LocalContext.current.repo.prefs
    var seen by remember(tab) { mutableStateOf(prefs.flag("hint_${tab.name}", false)) }
    if (!seen) Card(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 12.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp, 12.dp, 8.dp, 4.dp)) {
            Text(hints.getValue(tab), Modifier.padding(end = 8.dp))
            TextButton({ prefs.setFlag("hint_${tab.name}", true); seen = true }, Modifier.align(Alignment.End).testTag("hint-ok")) { Text("Verstanden") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppContent(requested: MutableState<String?>, light: Boolean, setLight: (Boolean) -> Unit) {
    val repo = LocalContext.current.repo
    val store by repo.store.collectAsState()
    val syncError by repo.syncError.collectAsState()
    val fileError by repo.fileError.collectAsState()
    val diskError by repo.diskError.collectAsState()
    val items = remember(store) { Catalog.effective(store) }
    val timeline = Timeline.of(items[SETTINGS_ID])

    if (timeline == null) {
        Onboarding()
        return
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // Merkt sich je Bereich Ansicht und Position, auch während ein Eintrag bearbeitet wird.
    val views = rememberSaveableStateHolder()
    var screen by rememberSaveable { mutableStateOf<Screen?>(null) }
    var editing by rememberSaveable { mutableStateOf<Editing?>(null) }
    LaunchedEffect(requested.value) {
        requested.value?.let { name ->
            editing = null
            screen = Screen.entries.find { it.name == name }
            Tab.entries.find { it.name == name }?.let { tab = it }
            requested.value = null
        }
    }

    editing?.let { e ->
        RecordEditor(e, items, timeline, { editing = it }) { editing = null }
        return
    }
    val open: (Record) -> Unit = { editing = Editing(it.id, it.type) }
    val add: (Editing) -> Unit = { editing = it }
    val visible = remember(items) { items.values.filter { !it.deleted } }
    screen?.let { s ->
        val close = { screen = null }
        views.SaveableStateProvider("screen-${s.name}") {
            when (s) {
                Screen.SEARCH -> Overlay("Suche", close) { SearchScreen(items, open) }
                Screen.SETTINGS -> Overlay("Einstellungen", close) { SettingsScreen(items, timeline, open, light, setLight) { screen = it } }
                Screen.EMERGENCY -> EmergencyScreen(items, add, open, close)
                Screen.FILES -> FilesScreen(items, close)
                Screen.CARE -> Overlay("Untersuchungen und Impfungen", close) { ExamsScreen(visible, timeline, open, add) }
                Screen.LEAVE -> Overlay("Karenz und Geld", close) { LeaveScreen(items, timeline, open, add) }
                Screen.CHECKS -> Overlay("Hinweise", close) { ChecksScreen(items, timeline, open) { screen = Screen.LEAVE } }
                Screen.NOTES -> Overlay("Notizen und Dokumente", close) { NotesScreen(items, open, add) }
                Screen.TRASH -> Overlay("Papierkorb", close) { TrashScreen(items) }
                Screen.HELP -> Overlay("Hilfe", close) { HelpScreen() }
            }
        }
        return
    }

    val today = java.time.LocalDate.now()
    val (headline, sub) = Agenda.headline(timeline, today)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (tab != Tab.HOME) Text(tab.label)
                    else Column {
                        Text(headline, Modifier.testTag("headline"), fontWeight = FontWeight.Bold)
                        Text(if (timeline.birth == null) "${timeline.weekPlusDay(today)} · $sub" else sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton({ views.removeState("screen-SEARCH"); screen = Screen.SEARCH }, Modifier.testTag("search")) { Icon(Icons.Default.Search, "Suchen") }
                    if (tab == Tab.HOME) IconButton({ screen = Screen.EMERGENCY }, Modifier.testTag("emergency")) { Icon(Icons.Default.Call, "Notfallnummern") }
                    if (tab == Tab.HOME || tab == Tab.FILE) IconButton({ screen = Screen.SETTINGS }, Modifier.testTag("settings")) { Icon(Icons.Default.Settings, "Einstellungen") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab, onClick = { tab = t }, modifier = Modifier.testTag("tab-${t.name}"),
                        icon = { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad)) {
            (diskError.ifEmpty { syncError.ifEmpty { fileError } }).let { if (it.isNotEmpty()) Banner(it) }
            HintCard(tab)
            views.SaveableStateProvider(tab.name) { when (tab) {
                Tab.HOME -> HomeScreen(items, timeline, open, add, { screen = Screen.CHECKS }) { tab = it }
                Tab.PLAN -> PlanScreen(visible, timeline, open, add)
                Tab.LISTS -> ListsScreen(visible, timeline, open, add)
                Tab.FILE -> AkteScreen(items, open) { screen = it }
            } }
        }
    }
}

@Composable
fun appName() = LocalContext.current.getString(R.string.app_name)
