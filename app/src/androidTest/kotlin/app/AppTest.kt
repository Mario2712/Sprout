package at.sprout.app

import android.Manifest
import android.app.NotificationManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import at.sprout.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

/** Bedient die App wie ein Mensch. Das Testskript leert vorher die App-Daten. */
class UiTest {
    @get:Rule(order = 0) val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private fun waitFor(m: SemanticsMatcher) = ui.waitUntil(10_000) { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
    private fun scrollTo(m: SemanticsMatcher): SemanticsNodeInteraction {
        ui.onNodeWithTag("list").performScrollToNode(m)
        return ui.onNode(m)
    }

    @Test fun vonDerEinrichtungBisZumPapierkorb() {
        // Einrichtung: vorausgewählt ist heute, also 40+0
        ui.onNodeWithTag("start").assertIsNotEnabled()
        ui.onNodeWithTag("folder").assertDoesNotExist()
        ui.onNodeWithTag("name").performTextInput("Test")
        // Zweites Handy: mit Key erscheint die Dropbox-Anmeldung, ohne Key ein Hinweis
        ui.onNodeWithTag(if (BuildConfig.DROPBOX_APP_KEY.isEmpty()) "no-dropbox" else "folder").performScrollTo().assertExists()
        ui.onNodeWithTag("edd").performScrollTo().performClick()
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithTag("start").performScrollTo().performClick()
        waitFor(hasTestTag("ssw"))
        ui.onNodeWithTag("ssw").assertTextEquals("41. SSW")

        // Besorgung anlegen, abhaken, löschen, wiederherstellen
        ui.onNodeWithTag("tab-LISTS").performClick()
        ui.onNodeWithTag("add").performClick()
        ui.onNodeWithTag("save").performClick()
        ui.onNodeWithText("Bitte einen Titel eingeben.").assertExists()
        ui.onNodeWithTag("field-title").performTextInput("AAA Testwagen")
        ui.onNodeWithTag("field-price").performTextInput("99,90")
        ui.onNodeWithTag("save").performClick()
        ui.onNodeWithTag("budget").assertTextContains("99,90 €", substring = true)
        val id = context.repo.store.value.records.values.single { it.type == Types.SHOPPING }.id
        scrollTo(hasTestTag("check-$id")).performClick()
        assertEquals("1", context.repo.store.value.records[id]!![K.DONE])
        scrollTo(hasText("AAA Testwagen")).performClick()
        ui.onNodeWithContentDescription("In den Papierkorb").performClick()
        assertTrue(context.repo.store.value.records[id]!!.deleted)
        ui.onNodeWithTag("tab-MORE").performClick()
        scrollTo(hasText("Wiederherstellen")).performClick()
        assertFalse(context.repo.store.value.records[id]!!.deleted)

        // Untersuchung: Datum eintragen setzt den Status auf „Vereinbart“
        ui.onNodeWithTag("tab-EXAMS").performClick()
        ui.onNodeWithTag("kbg").assertTextContains("0 von 10", substring = true)
        scrollTo(hasText("Schwangerenuntersuchung 5", substring = true)).performClick()
        ui.onNodeWithTag("field-date").performScrollTo().performClick()
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithTag("save").performClick()
        assertEquals("booked", context.repo.store.value.records["exam:su5"]!![K.STATUS])

        // Kalender und Zeitleiste zeigen sie an
        ui.onNodeWithTag("tab-CALENDAR").performClick()
        scrollTo(hasText("Schwangerenuntersuchung 5")).assertExists()
        ui.onNodeWithText("Zeitstrahl").performClick()
        scrollTo(hasText("Schwangerenuntersuchung 5")).assertExists()
        scrollTo(hasTestTag("today")).assertExists()
        ui.onNodeWithText("Aufgaben").performScrollTo().performClick()
        scrollTo(hasText("Papamonat beim Arbeitgeber ankündigen")).assertExists()

        // Impfungen: selbst zu zahlende lassen sich ausplanen
        ui.onNodeWithTag("tab-EXAMS").performClick()
        ui.onNodeWithTag("vaccines").performClick()
        scrollTo(hasText("6-fach-Impfung, 1. Dosis")).assertExists()
        scrollTo(hasText("FSME (Zecken)")).performClick()
        ui.onNodeWithTag("field-active").performClick()
        ui.onNodeWithTag("save").performClick()
        assertFalse(Catalog.isActive(Catalog.effective(context.repo.store.value)["vac:fsme"]!!))
        scrollTo(hasText("FSME (Zecken)")).assertExists() // weiterhin bei den Impfungen

        // Notfallnummern
        ui.onNodeWithTag("emergency").performClick()
        ui.onNodeWithText("144").assertExists()
        scrollTo(hasText("Hebamme eintragen")).performClick()
        ui.onNodeWithTag("field-phone").performScrollTo().performTextInput("0123456")
        ui.onNodeWithTag("save").performClick()
        scrollTo(hasText("0123456")).assertExists()
        ui.onNodeWithContentDescription("Zurück").performClick()

        // Startseite: Eintrag anlegen, zuteilen und abhaken
        ui.onNodeWithTag("tab-HOME").performClick()
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-task").performClick()
        ui.onNodeWithTag("field-title").performTextInput("BBB Aufgabe")
        ui.onNodeWithTag("field-due").performClick()
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithTag("field-assignee").performScrollTo().performClick()
        ui.onNodeWithText("Beide").performClick()
        ui.onNodeWithTag("save").performClick()
        val task = context.repo.store.value.records.values.single { it[K.TITLE] == "BBB Aufgabe" }
        assertEquals("Beide", task[K.ASSIGNEE])
        scrollTo(hasTestTag("todo-${task.id}")).performClick()
        assertEquals("1", context.repo.store.value.records[task.id]!![K.DONE])
        scrollTo(hasTestTag("todo-${task.id}")).assertIsOn()
        scrollTo(hasTestTag("todo-exam:su5")).performClick()
        assertEquals("done", context.repo.store.value.records["exam:su5"]!![K.STATUS])

        // Drehen und Neustart der Ansicht verlieren nichts
        ui.activityRule.scenario.recreate()
        waitFor(hasTestTag("tab-HOME"))
        ui.onNodeWithTag("tab-HOME").performClick()
        scrollTo(hasTestTag("ssw")).assertExists()
    }
}

/** Anmeldung bei der Einrichtung; Browser und Dropbox-Antwort sind ersetzt. */
class LoginTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun codeKommtBeiDropboxAn() {
        org.junit.Assume.assumeTrue(BuildConfig.DROPBOX_APP_KEY.isNotEmpty())
        val (browser, exchange) = DropboxLogin.openBrowser to DropboxLogin.exchange
        var url = ""
        val sent = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
        DropboxLogin.openBrowser = { _, u -> url = u }
        DropboxLogin.exchange = { code, pkce -> sent += code to pkce.authorizeUrl(BuildConfig.DROPBOX_APP_KEY); throw DropboxAuthException("Abgelehnt im Test") }
        try {
            ui.onNodeWithTag("name").performTextInput("Test")
            ui.onNodeWithTag("folder").performScrollTo().performTextInput("Familie/Baby")
            ui.onNodeWithText("1. Bei Dropbox anmelden").performScrollTo().performClick()
            ui.onNodeWithTag("code").performScrollTo().performTextInput("abc123")
            ui.onNodeWithText("Verbinden").performScrollTo().performClick()
            ui.waitUntil(10_000) { ui.onAllNodes(hasText("Abgelehnt im Test")).fetchSemanticsNodes().isNotEmpty() }
            // Der Code gehört zur geöffneten Seite und bleibt nach einem Fehler stehen
            assertEquals(listOf("abc123" to url), sent.toList())
            ui.onNodeWithTag("code").assertTextContains("abc123")
            assertNull(context.repo.prefs.refreshToken)
        } finally {
            DropboxLogin.openBrowser = browser
            DropboxLogin.exchange = exchange
        }
    }
}

/** Bilder mit erfundenen Daten, damit man das Aussehen nach jedem Build prüfen kann. */
class ScreenshotTest {
    @get:Rule(order = 0) val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        ui.waitForIdle()
        Thread.sleep(2500) // bis der Emulator das Bild wirklich gezeichnet hat
        val full = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val small = android.graphics.Bitmap.createScaledBitmap(full, 420, full.height * 420 / full.width, true)
        java.io.File(context.filesDir, "shot-$name.jpg").outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
    }

    @Test fun bilder() {
        val today = LocalDate.now()
        fun add(id: String, type: String, vararg f: Pair<String, String>) = context.repo.edit(id, type, mapOf(*f))
        context.repo.prefs.myName = "Anna"
        add("x", Types.TASK, K.TITLE to "Kinderwagen ansehen", K.DUE to "${today.plusDays(3)}", K.ASSIGNEE to "Anna")
        context.repo.prefs.myName = "Ben"
        add(SETTINGS_ID, Types.SETTINGS, K.EDD to "${today.plusDays(123)}")
        add("exam:su2", Types.EXAM, K.STATUS to "done", K.DATE to "${today.minusDays(20)}")
        add("exam:su3", Types.EXAM, K.STATUS to "booked", K.DATE to "${today.plusDays(4)}", K.TIME to "10:30", K.PLACE to "Ordination", K.COMPANION to "Beide")
        add("y", Types.TASK, K.TITLE to "Hebamme anrufen", K.DUE to "$today", K.ASSIGNEE to "Ben")
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("ssw")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("ssw").assertTextEquals("23. SSW")
        shot("start")
        ui.onNodeWithTag("tab-EXAMS").performClick(); ui.onNodeWithTag("vaccines").performClick(); shot("impfungen")
        ui.onNodeWithTag("tab-CALENDAR").performClick(); ui.onNodeWithText("Zeitstrahl").performClick(); shot("zeitstrahl")
        ui.onNodeWithTag("tab-LISTS").performClick(); shot("listen")
        ui.onNodeWithTag("emergency").performClick(); shot("notfall")
    }
}

class DeviceTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    @Test fun erinnerungErscheintEinmalUndNeutralAmSperrbildschirm() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val start = LocalDate.now().plusDays(5).atTime(14, 0)
        context.repo.edit("t", Types.APPOINTMENT, mapOf(K.TITLE to "Geheimer Termin", K.DATE to "${start.toLocalDate()}", K.TIME to "14:00"))
        fun LocalDateTime.ms() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun active() = manager.activeNotifications.filter { it.notification.extras.getString("android.title") == "Geheimer Termin" }

        ReminderScheduler.run(context, start.minusHours(3).ms())
        manager.cancelAll(); waitUntil { active().isEmpty() }
        ReminderScheduler.run(context, start.minusHours(1).ms())
        waitUntil { active().size == 1 }
        assertEquals("Erinnerung", active().single().notification.publicVersion.extras.getString("android.title"))
        manager.cancelAll(); waitUntil { active().isEmpty() }
        ReminderScheduler.run(context, start.minusMinutes(50).ms())
        Thread.sleep(1000)
        assertTrue(active().isEmpty())
    }

    @Test fun zugangWirdVerschluesseltGespeichert() {
        val prefs = Prefs(context)
        prefs.refreshToken = "sehr-geheim"
        assertEquals("sehr-geheim", Prefs(context).refreshToken)
        val raw = context.getSharedPreferences("sprout", 0).all.values.joinToString()
        assertFalse("sehr-geheim" in raw)
        prefs.refreshToken = null
        assertNull(Prefs(context).refreshToken)
    }

    private fun waitUntil(f: () -> Boolean) {
        repeat(50) { if (f()) return; Thread.sleep(100) }
        fail("Zeit abgelaufen")
    }
}

/** Läuft vor dem Update mit der alten APK … */
class BeforeUpdate {
    @Test fun datenAnlegen() {
        context.repo.edit("bleibt", Types.NOTE, mapOf(K.TITLE to "Bleibt erhalten"))
        context.repo.prefs.refreshToken = "token-bleibt"
    }
}

/** … und danach mit der darüber installierten neuen. */
class AfterUpdate {
    @Test fun datenSindNochDa() {
        val expected = InstrumentationRegistry.getArguments().getString("versionCode")!!.toInt()
        assertEquals(expected, context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt())
        assertEquals("Bleibt erhalten", context.repo.store.value.records["bleibt"]!![K.TITLE])
        assertTrue("Zugang nicht gespeichert", context.getSharedPreferences("sprout", 0).contains("token"))
        assertEquals("Zugang nicht entschlüsselbar", "token-bleibt", context.repo.prefs.refreshToken)
    }
}
