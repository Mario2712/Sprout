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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import at.sprout.core.*

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Start", Icons.Default.Home),
    EXAMS("Vorsorge", Icons.Default.Favorite),
    CALENDAR("Kalender", Icons.Default.DateRange),
    LISTS("Listen", Icons.Default.CheckCircle),
    MORE("Mehr", Icons.Default.Menu),
}

class MainActivity : ComponentActivity() {
    private val requestedTab = mutableStateOf<Tab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readTab(intent)
        setContent {
            var light by remember { mutableStateOf(repo.prefs.flag(Prefs.LIGHT, false)) }
            LaunchedEffect(light) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (light) SystemBarStyle.light(clear, clear) else SystemBarStyle.dark(clear)
                enableEdgeToEdge(style, style)
            }
            MaterialTheme(colorScheme = if (light) lightColors else darkColors) {
                Surface(Modifier.fillMaxSize()) {
                    App(requestedTab, light) { light = it; repo.prefs.setFlag(Prefs.LIGHT, it) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readTab(intent)
    }

    private fun readTab(i: Intent?) {
        i?.getStringExtra(Notify.EXTRA_TAB)?.let { name -> requestedTab.value = Tab.entries.find { it.name == name } }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        ReminderScheduler.run(this)
        if (repo.prefs.refreshToken != null) Work.syncSoon(this, 0)
    }

    override fun onStop() {
        visible = false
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
    outline = Color(0xFF87938A), outlineVariant = Color(0xFF38443B),
)
private val lightColors = lightColorScheme(
    primary = lightAccent, onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFD8), onPrimaryContainer = Color(0xFF0B2A19),
    secondary = Color(0xFF4A6353), secondaryContainer = Color(0xFFD3E8DA), onSecondaryContainer = Color(0xFF0B1F13),
    background = Color(0xFFF7FBF7), surface = Color(0xFFF7FBF7),
    surfaceContainerLow = Color(0xFFF0F5F1), surfaceContainer = Color(0xFFEAF1EC),
    surfaceContainerHigh = Color(0xFFE4ECE6), surfaceContainerHighest = Color(0xFFDEE7E0),
)

/** Was gerade bearbeitet wird. */
data class Editing(val id: String, val type: String, val preset: Map<String, String> = emptyMap()) : java.io.Serializable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(requestedTab: MutableState<Tab?>, light: Boolean, setLight: (Boolean) -> Unit) {
    val repo = LocalContext.current.repo
    val store by repo.store.collectAsState()
    val syncError by repo.syncError.collectAsState()
    val fileError by repo.fileError.collectAsState()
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
    var emergency by rememberSaveable { mutableStateOf(false) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Editing?>(null) }
    LaunchedEffect(requestedTab.value) {
        requestedTab.value?.let { tab = it; editing = null; emergency = false; showFiles = false; requestedTab.value = null }
    }

    editing?.let { e ->
        RecordEditor(e, items, timeline) { editing = null }
        return
    }
    val open: (Record) -> Unit = { editing = Editing(it.id, it.type) }
    val add: (Editing) -> Unit = { editing = it }
    if (emergency) {
        EmergencyScreen(items, add) { emergency = false }
        return
    }
    if (showFiles) {
        FilesScreen(items) { showFiles = false }
        return
    }
    val visible = remember(items) { items.values.filter { !it.deleted } }

    Scaffold(
        topBar = { TopAppBar(title = { Text(if (tab == Tab.HOME) appName() else tab.label) }, actions = {
            IconButton({ emergency = true }, Modifier.testTag("emergency")) { Icon(Icons.Default.Call, "Notfallnummern") }
        }) },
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
            (syncError.ifEmpty { fileError }).let { if (it.isNotEmpty()) Banner(it) }
            views.SaveableStateProvider(tab.name) { when (tab) {
                Tab.HOME -> HomeScreen(items, timeline, open, add) { tab = it }
                Tab.EXAMS -> ExamsScreen(visible, timeline, open)
                Tab.CALENDAR -> CalendarScreen(visible, timeline, open, add)
                Tab.LISTS -> ListsScreen(visible, timeline, open, add)
                Tab.MORE -> MoreScreen(items, timeline, open, add, light, setLight) { showFiles = true }
            } }
        }
    }
}

@Composable
fun appName() = LocalContext.current.getString(R.string.app_name)
