package at.sprout.app

import android.Manifest
import android.app.NotificationManager
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.getOrNull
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
    /** Nur Sichtbares: Beim Wischen hält die App die Nachbarseite schon unsichtbar bereit. */
    private fun shown(m: SemanticsMatcher): List<SemanticsNodeInteraction> {
        val all = ui.onAllNodes(m)
        return all.fetchSemanticsNodes().indices.map { all[it] }.filter { it.isDisplayed() }
    }
    private fun scrollTo(m: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(15_000) { ui.onAllNodesWithTag("snackbar").fetchSemanticsNodes().isEmpty() } // liegt sonst über den Zeilen
        // Zwei sichtbare Seiten hießen, dass das Wischen nicht eingerastet ist
        runCatching { ui.waitUntil(10_000) { shown(hasTestTag("list")).size == 1 } }
        assertEquals("Sichtbare Listen", 1, shown(hasTestTag("list")).size)
        shown(hasTestTag("list")).single().performScrollToNode(m)
        return shown(m).singleOrNull() ?: ui.onNode(m)
    }

    @Test fun vonDerEinrichtungBisZumPapierkorb() {
        // Einrichtung: vorausgewählt ist heute, also 40+0
        ui.onNodeWithTag("start").assertIsNotEnabled()
        ui.onNodeWithTag("login").assertDoesNotExist()
        ui.onNodeWithTag("name").performTextInput("Test")
        // Zweites Handy: mit Key erscheint die Dropbox-Anmeldung, ohne Key ein Hinweis
        ui.onNodeWithTag(if (BuildConfig.DROPBOX_APP_KEY.isEmpty()) "no-dropbox" else "login").performScrollTo().assertExists()
        ui.onNodeWithTag("edd").performScrollTo().performClick()
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithTag("start").performScrollTo().performClick()
        waitFor(hasTestTag("headline"))
        ui.onNodeWithTag("headline").assertTextEquals("SSW 41")

        // Die Erklärung erscheint einmal je Bereich
        ui.onNodeWithTag("hint-ok").performClick()
        ui.onNodeWithTag("hint-ok").assertDoesNotExist()

        // Besorgung anlegen, abhaken, löschen, wiederherstellen
        ui.onNodeWithTag("tab-LISTS").performClick()
        ui.onNodeWithTag("add").performClick()
        ui.onNodeWithTag("save").performClick()
        ui.onNodeWithText("Bitte einen Titel eingeben.").assertExists()
        ui.onNodeWithTag("field-title").performTextInput("AAA Testwagen")
        ui.onNodeWithTag("optional").assertExists()
        ui.onNodeWithTag("field-price").performScrollTo().performTextInput("99,90")
        ui.onNodeWithTag("save").performClick()
        ui.onNodeWithTag("budget").assertTextContains("99,90 €", substring = true)
        val id = context.repo.store.value.records.values.single { it.type == Types.SHOPPING }.id
        scrollTo(hasTestTag("check-$id")).performClick()
        assertEquals("1", context.repo.store.value.records[id]!![K.DONE])
        scrollTo(hasTestTag("sec-Erledigt")).performClick()
        scrollTo(hasText("AAA Testwagen")).performClick()
        ui.onNodeWithContentDescription("In den Papierkorb").performClick()
        assertTrue(context.repo.store.value.records[id]!!.deleted)
        // Versehentlich gelöscht: „Rückgängig“ holt den Eintrag sofort zurück
        waitFor(hasTestTag("snackbar"))
        ui.onNodeWithText("Rückgängig").performClick()
        assertFalse(context.repo.store.value.records[id]!!.deleted)
        scrollTo(hasText("AAA Testwagen")).performClick()
        ui.onNodeWithContentDescription("In den Papierkorb").performClick()
        ui.onNodeWithTag("tab-FILE").performClick()
        ui.onNodeWithTag("settings").performClick()
        scrollTo(hasTestTag("trash")).performClick()
        scrollTo(hasText("Wiederherstellen")).performClick()
        assertFalse(context.repo.store.value.records[id]!!.deleted)
        // Endgültig löschen fragt nach und leert den Eintrag
        context.repo.edit("muell", Types.NOTE, mapOf(K.TITLE to "Müll", K.NOTE to "geheim"))
        context.repo.edit("muell", Types.NOTE, mapOf(K.DELETED to "1"))
        waitFor(hasTestTag("purge-muell"))
        scrollTo(hasTestTag("purge-muell")).performClick()
        ui.onNodeWithText("Abbrechen").performClick()
        assertEquals("Müll", context.repo.store.value.records["muell"]!![K.TITLE])
        scrollTo(hasTestTag("empty-trash")).performClick()
        ui.onNodeWithTag("purge-ok").performClick()
        assertEquals("", context.repo.store.value.records["muell"]!![K.NOTE])
        assertTrue(context.repo.store.value.records["muell"]!!.deleted)
        ui.onNodeWithTag("purge-muell").assertDoesNotExist()
        ui.onNodeWithContentDescription("Zurück").performClick()

        // Suche öffnet den gefundenen Eintrag
        ui.onNodeWithTag("search").performClick()
        ui.onNodeWithTag("query").performTextInput("testwagen aaa")
        scrollTo(hasText("AAA Testwagen")).performClick()
        ui.onNodeWithTag("field-price").assertTextContains("99,90")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("query").assertTextContains("testwagen aaa")
        ui.onNodeWithContentDescription("Zurück").performClick()

        // Untersuchung: Datum eintragen setzt den Status auf „Vereinbart“
        ui.onNodeWithTag("tab-PLAN").performClick()
        ui.onNodeWithTag("plan-CARE").performClick()
        ui.onNodeWithTag("kbg").assertTextContains("0 von 10", substring = true)
        scrollTo(hasText("Schwangerenuntersuchung 5", substring = true)).performClick()
        ui.onNodeWithTag("field-date").performScrollTo().performClick()
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithTag("save").performClick()
        assertEquals("booked", context.repo.store.value.records["exam:su5"]!![K.STATUS])
        // Heute ist 40+0, vorgesehen ist SSW 35–38: Hinweis beim Eintrag und auf „Heute“
        scrollTo(hasText("Schwangerenuntersuchung 5", substring = true)).performClick()
        ui.onNodeWithText("liegt nach dem vorgesehenen Zeitraum", substring = true).performScrollTo().assertExists()
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("tab-HOME").performClick()
        scrollTo(hasTestTag("hints")).performClick()
        ui.onAllNodesWithTag("resolve")[0].performClick()
        assertEquals(1, context.repo.store.value.records[SETTINGS_ID]!!.fields.keys.count { it.startsWith("ok:") })
        ui.onNodeWithContentDescription("Zurück").performClick()

        ui.onNodeWithTag("tab-PLAN").performClick()

        // Monat und Balkenplan zeigen sie an; ein Monat lässt sich vergrößern, eine Gruppe zuklappen
        ui.onNodeWithTag("plan-MONTH").performClick()
        scrollTo(hasText("Schwangerenuntersuchung 5")).assertExists()
        // Wischen blättert, „Heute“ führt zurück
        val title = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.GERMAN)
        val thisMonth = java.time.YearMonth.now()
        ui.onNodeWithTag("pager").performTouchInput { swipeLeft() }
        waitFor(hasTestTag("month-title") and hasText(thisMonth.plusMonths(1).format(title)))
        ui.onNodeWithTag("pager").performTouchInput { swipeRight() }
        waitFor(hasTestTag("month-title") and hasText(thisMonth.format(title)))
        ui.onNodeWithTag("pager").performTouchInput { swipeRight() }
        waitFor(hasTestTag("month-title") and hasText(thisMonth.minusMonths(1).format(title)))
        ui.onNode(hasText("Heute") and hasClickAction() and !hasTestTag("tab-HOME")).performClick()
        waitFor(hasTestTag("month-title") and hasText(thisMonth.format(title)))
        // Zwei Termine zur selben Zeit am selben Ort sind ein Besuch
        for (n in listOf("Doppel A", "Doppel B")) context.repo.edit(n.last().toString(), Types.APPOINTMENT, mapOf(K.TITLE to n, K.DATE to "${LocalDate.now()}", K.TIME to "09:15", K.PLACE to "Dort"))
        scrollTo(hasText("Doppel A, Doppel B")).performClick()
        ui.onNodeWithTag("visit").assertExists()
        ui.onNodeWithText("Doppel B").performClick()
        ui.onNodeWithTag("field-title").assertTextContains("Doppel B")
        ui.onNodeWithContentDescription("Zurück").performClick()
        for (n in listOf("A", "B")) context.repo.edit(n, Types.APPOINTMENT, mapOf(K.DELETED to "1"))
        // Zusätzlicher Arztbesuch für den gewählten Tag
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-appointment").performClick()
        ui.onNodeWithTag("field-title").performTextInput("Zuckertest")
        ui.onNodeWithTag("field-medical").performScrollTo().performClick()
        ui.onNodeWithTag("save").performClick()
        val visit = context.repo.store.value.records.values.single { it[K.TITLE] == "Zuckertest" }
        assertEquals(listOf(Types.APPOINTMENT, "${LocalDate.now()}", "1"), listOf(visit.type, visit[K.DATE], visit[K.MEDICAL]))
        ui.onNodeWithTag("plan-CARE").performClick()
        scrollTo(hasText("Zuckertest")).performClick()
        ui.onNodeWithContentDescription("In den Papierkorb").performClick()
        ui.onNodeWithTag("plan-PATH").performClick()
        // Schieben verändert nur die Zeit: Die Zeile bleibt auf gleicher Höhe
        val before = scrollTo(hasTestTag("bar-exam:su5")).fetchSemanticsNode().boundsInRoot.top
        val range = ui.onNodeWithTag("range").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString()
        ui.onNodeWithTag("gantt").performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(width * 0.2f, 0f), 1500) }
        ui.waitForIdle()
        ui.onNodeWithTag("range").assert(hasText(range).not())
        assertEquals(before, shown(hasTestTag("bar-exam:su5")).single().fetchSemanticsNode().boundsInRoot.top, 1f)
        repeat(4) { ui.onNodeWithTag("gantt").performTouchInput { swipeLeft() } }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("bar-exam:su5").fetchSemanticsNodes().isEmpty() }
        ui.onNode(hasText("Heute") and hasClickAction() and !hasTestTag("tab-HOME")).performClick()
        // Wieder beim heutigen Monat und ganz oben in der Liste
        ui.waitUntil(10_000) { shown(hasTestTag("month-$thisMonth")).size == 1 && shown(hasText("Untersuchungen und Termine")).size == 1 }
        ui.waitForIdle()
        scrollTo(hasTestTag("bar-exam:su5")).assertExists()
        // Zurück geht es nur bis 0+0
        val start = java.time.YearMonth.from(LocalDate.now().minusDays(280))
        repeat(5) { ui.onNodeWithTag("gantt").performTouchInput { swipeRight() } }
        waitFor(hasTestTag("month-$start"))
        ui.onNodeWithTag("month-${start.minusMonths(1)}").assertDoesNotExist()
        ui.onNode(hasText("Heute") and hasClickAction() and !hasTestTag("tab-HOME")).performClick()
        // Wieder beim heutigen Monat und ganz oben in der Liste
        ui.waitUntil(10_000) { shown(hasTestTag("month-$thisMonth")).size == 1 && shown(hasText("Untersuchungen und Termine")).size == 1 }
        ui.waitForIdle()
        scrollTo(hasTestTag("bar-exam:su5")).assertExists()
        scrollTo(hasTestTag("bar-exam:su5")).assertExists()
        ui.onNodeWithTag("month-${java.time.YearMonth.now()}").performClick()
        scrollTo(hasTestTag("bar-exam:su5")).assertExists()
        ui.onNodeWithTag("zoom-out").performClick()
        scrollTo(hasText("Untersuchungen und Termine")).performClick()
        ui.onNodeWithTag("bar-exam:su5").assertDoesNotExist()
        scrollTo(hasText("Untersuchungen und Termine", substring = true)).performClick()
        scrollTo(hasTestTag("bar-exam:su5")).performClick()
        ui.onNodeWithTag("field-status").assertExists()
        ui.onNodeWithContentDescription("Zurück").performClick()

        // Impfungen: selbst zu zahlende lassen sich ausplanen
        ui.onNodeWithTag("plan-CARE").performClick()
        ui.onNodeWithTag("vaccines").performClick()
        scrollTo(hasTestTag("care-FIRST_YEAR")).performClick()
        scrollTo(hasText("6-fach-Impfung, 1. Dosis")).assertExists()
        scrollTo(hasTestTag("care-CHILD")).performClick()
        scrollTo(hasText("FSME (Zecken)")).performClick()
        ui.onNodeWithTag("field-active").performClick()
        ui.onNodeWithTag("save").performClick()
        assertFalse(Catalog.isActive(Catalog.effective(context.repo.store.value)["vac:fsme"]!!))
        scrollTo(hasTestTag("care-OFF")).performClick()
        scrollTo(hasText("FSME (Zecken)")).assertExists() // weiterhin bei den Impfungen

        // Notfallnummern
        ui.onNodeWithTag("tab-HOME").performClick()
        ui.onNodeWithTag("emergency").performClick()
        ui.onNodeWithText("144").assertExists()
        scrollTo(hasTestTag("add")).performClick()
        ui.onNodeWithTag("field-title").performTextInput("Hebamme Muster")
        ui.onNodeWithTag("field-phone").performScrollTo().performTextInput("0123456")
        ui.onNodeWithTag("save").performClick()
        scrollTo(hasText("0123456")).assertExists()
        ui.onNodeWithContentDescription("Zurück").performClick()

        // Startseite: Eintrag anlegen, zuteilen und abhaken
        ui.onNodeWithTag("tab-HOME").performClick()
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-task").performClick()
        ui.onNodeWithTag("field-title").performTextInput("BBB Aufgabe")
        // Kategorie: vorhandene auswählen, dann eine neue eintippen
        ui.onNodeWithTag("field-group").performScrollTo().performClick()
        ui.onNodeWithTag("group-Kliniktasche").performScrollTo().performClick()
        ui.onNodeWithTag("field-group").assertTextContains("Kliniktasche")
        ui.onNodeWithTag("field-group").performTextReplacement("Ausflüge")
        ui.onNodeWithTag("new-group").performClick()
        ui.onNodeWithTag("field-due").performScrollTo().performClick()
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithTag("field-assignee").performScrollTo().performClick()
        ui.onNodeWithText("Beide").performClick()
        ui.onNodeWithTag("save").performClick()
        val task = context.repo.store.value.records.values.single { it[K.TITLE] == "BBB Aufgabe" }
        assertEquals("Beide", task[K.ASSIGNEE])
        assertEquals("Ausflüge", task[K.GROUP])
        // Mehr als vier offene Aufgaben: erst nach „Alle ansehen“ steht jede da
        scrollTo(hasTestTag("show-all")).performClick()
        scrollTo(hasTestTag("todo-${task.id}")).performClick()
        assertEquals("1", context.repo.store.value.records[task.id]!![K.DONE])
        scrollTo(hasTestTag("todo-${task.id}")).assertIsOn()
        scrollTo(hasTestTag("next")).assert(hasText("Schwangerenuntersuchung 5"))

        // Aufgabe mit Datum: im Monat sichtbar, als Termin umwandelbar; Arzt samt Ort wird später vorgeschlagen
        val day = LocalDate.now()
        context.repo.edit("ziel", Types.TASK, mapOf(K.TITLE to "CCB Beratung", K.DUE to "$day", K.ASSIGNEE to "Beide"))
        ui.onNodeWithTag("tab-PLAN").performClick()
        ui.onNodeWithTag("plan-MONTH").performClick()
        scrollTo(hasText("CCB Beratung")).performClick()
        ui.onNodeWithTag("to-appointment").performScrollTo().performClick()
        ui.onNodeWithTag("field-title").assertTextContains("CCB Beratung")
        ui.onNodeWithTag("field-place").performScrollTo().performTextInput("Hauptplatz")
        ui.onNodeWithTag("field-doctor").performScrollTo().performTextInput("Dr. Test")
        ui.onNodeWithTag("save").performClick()
        assertTrue(context.repo.store.value.records["ziel"]!!.deleted)
        val moved = context.repo.store.value.records.values.single { it[K.TITLE] == "CCB Beratung" && !it.deleted }
        assertEquals(listOf(Types.APPOINTMENT, "$day", "Beide", "Hauptplatz"), listOf(moved.type, moved[K.DATE], moved[K.COMPANION], moved[K.PLACE]))
        ui.onNodeWithTag("plan-CARE").performClick()
        ui.onNodeWithTag("exams").performClick()
        scrollTo(hasTestTag("care-FIRST_YEAR")).performClick()
        scrollTo(hasText("Kindesuntersuchung 1", substring = true)).performClick()
        ui.onNode(hasTestTag("suggest-doctor") and hasText("Dr. Test")).performScrollTo().performClick()
        ui.onNodeWithTag("field-doctor").assertTextContains("Dr. Test")
        ui.onNodeWithTag("field-place").assertTextContains("Hauptplatz")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithText("Verwerfen").performClick()
        ui.onNodeWithTag("tab-HOME").performClick()

        // Neue Notiz speichern und gleich anhängen; Drehen verliert den offenen Eintrag nicht
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-note").performClick()
        // Leer speichern: Die Meldung muss sichtbar sein, auch wenn man unten steht
        ui.onNodeWithText("Kamera").performScrollTo().assertIsEnabled()
        ui.onNodeWithTag("save").performClick()
        ui.waitUntil(5_000) { shown(hasText("Bitte einen Titel oder Text eingeben.")).size == 1 }
        ui.onNodeWithTag("field-note").performScrollTo().performTextInput("CCC Notiz")
        // Datei schon vor dem Speichern
        val png = java.io.File(context.cacheDir, "vorher.png").apply { outputStream().use { android.graphics.Bitmap.createBitmap(20, 20, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
        fun openId() = ui.onNode(SemanticsMatcher("Anhänge") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("attach-") == true })
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.TestTag].removePrefix("attach-")
        val note = openId()
        FileImport.add(context, note, "", android.net.Uri.fromFile(png))
        waitFor(hasText("Fotos und PDFs (1 von 10)"))
        ui.activityRule.scenario.recreate()
        waitFor(hasText("Fotos und PDFs (1 von 10)"))
        ui.onNodeWithTag("save").performClick()
        assertEquals("CCC Notiz", context.repo.store.value.records[note]!![K.TITLE])
        assertEquals(1, Files.of(context.repo.store.value.records, note).size)
        // Verwerfen lässt keine Datei liegen
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-note").performClick()
        val other = java.io.File(context.cacheDir, "anders.png").apply { writeBytes(png.readBytes() + 1) }
        val dropped = FileImport.add(context, openId(), "", android.net.Uri.fromFile(other))
        waitFor(hasText("Fotos und PDFs (1 von 10)"))
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithText("Verwerfen").performClick()
        assertTrue(context.repo.store.value.records[dropped]!!.deleted)
        assertFalse(context.repo.box.outbox(dropped).exists())

        // Dieselbe Datei an einer zweiten Notiz: auswählen statt hochladen, entfernen nur dort
        val first = Files.of(context.repo.store.value.records, note).single().id
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-note").performClick()
        ui.onNodeWithTag("field-title").performTextInput("CCD Notiz")
        val second = openId()
        ui.onNodeWithTag("existing").performScrollTo().performClick()
        ui.onNodeWithTag("use-$first").performClick()
        waitFor(hasText("Fotos und PDFs (1 von 10)"))
        ui.onNodeWithTag("save").performClick()
        assertEquals(listOf(note, second), Files.parents(context.repo.store.value.records[first]!!))
        // Hängt schon alles hier, bleibt der Knopf da und erklärt es, auch bei Erledigtem
        context.repo.edit("fertig", Types.SHOPPING, mapOf(K.TITLE to "CCF Fertig", K.DONE to "1") )
        context.repo.edit(first, Types.FILE, Files.link("fertig"))
        ui.onNodeWithTag("search").performClick()
        ui.onNodeWithTag("query").performTextInput("ccf")
        scrollTo(hasText("CCF Fertig")).performClick()
        ui.onNodeWithTag("existing").performScrollTo().performClick()
        ui.onNodeWithText("Keine weitere Datei").assertExists()
        ui.onNodeWithText("Schließen").performClick()
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithContentDescription("Zurück").performClick()
        context.repo.edit("fertig", Types.SHOPPING, mapOf(K.DELETED to "1"))
        context.repo.detach(context.repo.store.value.records[first]!!, "fertig")
        // Nochmals hochladen verknüpft ebenfalls nur
        context.repo.edit("dritte", Types.NOTE, mapOf(K.TITLE to "CCE Notiz"))
        assertEquals(first, FileImport.add(context, "dritte", "", android.net.Uri.fromFile(png)))
        assertThrows(java.io.IOException::class.java) { FileImport.add(context, "dritte", "", android.net.Uri.fromFile(png)) }
        ui.onNodeWithTag("search").performClick()
        ui.onNodeWithTag("query").performTextInput("ccd")
        scrollTo(hasText("CCD Notiz")).performClick()
        ui.onNodeWithTag("file").performScrollTo().performClick()
        ui.onNodeWithTag("uses").assertTextContains("CCC Notiz, CCD Notiz, CCE Notiz", substring = true)
        ui.onNodeWithContentDescription("Datei löschen").performClick()
        ui.onNodeWithTag("detach").performClick()
        assertEquals(listOf(note, "dritte"), Files.parents(context.repo.store.value.records[first]!!))
        assertFalse(context.repo.store.value.records[first]!!.deleted)
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithContentDescription("Zurück").performClick()

        // Fragen erscheinen beim Termin, Zeiträume brauchen Beginn und Ende
        ui.onNodeWithTag("new").performClick()
        ui.onNodeWithTag("new-question").performClick()
        ui.onNodeWithTag("field-title").performTextInput("DDD Frage")
        ui.onNodeWithTag("save").performClick()
        val question = context.repo.store.value.records.values.single { it.type == Types.QUESTION }.id
        ui.onNodeWithTag("tab-PLAN").performClick()
        ui.onNodeWithTag("exams").performClick()
        scrollTo(hasText("Schwangerenuntersuchung 4", substring = true)).performClick()
        ui.onNodeWithTag("question-$question").performScrollTo().performClick()
        ui.onNodeWithTag("question-$question").assertIsOn()
        assertEquals("1", context.repo.store.value.records[question]!![K.DONE])
        ui.onNodeWithTag("new-event-question").performScrollTo().performTextInput("EEE Frage")
        ui.onNodeWithTag("save").performClick()
        assertEquals("exam:su4", context.repo.store.value.records.values.single { it[K.TITLE] == "EEE Frage" }[K.EVENT])
        ui.onNodeWithTag("tab-LISTS").performClick()
        ui.onNodeWithTag("list-QUESTIONS").performClick()
        scrollTo(hasText("EEE Frage")).assertExists()
        ui.onNodeWithTag("tab-FILE").performClick()
        scrollTo(hasTestTag("open-LEAVE")).performClick()
        ui.onNodeWithTag("add").performClick()
        ui.onNodeWithTag("field-title").performTextInput("Papamonat")
        ui.onNodeWithTag("save").performClick()
        ui.onNodeWithText("Bitte Beginn und Ende wählen.").assertExists()
        for (f in listOf("date", "end")) { ui.onNodeWithTag("field-$f").performScrollTo().performClick(); ui.onNodeWithText("OK").performClick() }
        // Die Prüfung erscheint schon vor dem Speichern
        ui.onNodeWithTag("live-checks").performScrollTo().assertExists()
        ui.onNodeWithText("Tag nach der Geburt", substring = true).assertExists()
        ui.onNodeWithTag("save").performClick()
        scrollTo(hasText("Papamonat")).assertExists()
        scrollTo(hasText("Tag nach der Geburt", substring = true)).assertExists()

        scrollTo(hasTestTag("set-${Leave.YEAR_PLAN}")).performClick()
        assertEquals("1", context.repo.store.value.records[SETTINGS_ID]!![Leave.YEAR_PLAN])
        scrollTo(hasTestTag("set-${Leave.YEAR_PLAN}")).performClick()

        // Mit dem Geburtsdatum schlägt die App neue Zeiträume vor; geändert wird erst nach „Übernehmen“
        val period = context.repo.store.value.records.values.single { it.type == Types.PERIOD }.id
        context.repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.BIRTH to "${LocalDate.now()}"))
        waitFor(hasTestTag("list"))
        assertEquals("${LocalDate.now()}", context.repo.store.value.records[period]!![K.DATE])
        scrollTo(hasTestTag("adjust")).performClick()
        assertEquals("${LocalDate.now().plusDays(1)}", context.repo.store.value.records[period]!![K.DATE])
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("tab-HOME").performClick()

        // Drehen und Neustart der Ansicht verlieren nichts
        ui.activityRule.scenario.recreate()
        waitFor(hasTestTag("tab-HOME"))
        ui.onNodeWithTag("tab-HOME").performClick()
        ui.onNodeWithTag("headline").assertTextEquals("Heute geboren")
        scrollTo(hasText("Fürs Baby")).assertExists()
    }
}

class ImportTest {
    @get:Rule(order = 0) val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    @Test fun vorschauUndPersonenzuordnung() {
        context.repo.prefs.myName = "Anna"
        val file = java.io.File(context.cacheDir, "import.json").apply {
            writeText("""{"sproutImport":1,"entries":[{"id":"t1","type":"task","fields":{"title":"Testaufgabe","assignee":"Mama"}}]}""")
        }
        val items = Import.parse(readLimited(context, android.net.Uri.fromFile(file)))
        var result = emptyList<Import.Item>()
        ui.activity.runOnUiThread { ui.activity.setContent { ImportDialog(items, {}) { result = it } } }
        ui.waitUntil(5_000) { ui.onAllNodesWithText("1 Eintrag übernehmen?").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("• Testaufgabe").assertExists()
        ui.onNodeWithTag("person-Mama").performClick()
        ui.onNodeWithText("Anna").performClick()
        ui.onNodeWithTag("import-ok").performClick()
        ui.runOnIdle { assertEquals("Anna", result.single().fields[K.ASSIGNEE]) }
        context.repo.import(result)
        assertEquals("Testaufgabe", context.repo.store.value.records["t1"]!![K.TITLE])
        file.writeBytes(ByteArray(Import.MAX_BYTES + 1))
        assertThrows(IllegalArgumentException::class.java) { readLimited(context, android.net.Uri.fromFile(file)) }
    }
}

/** Export aus der einen, Übernahme bei der Einrichtung der anderen App. */
class BackupTest {
    @get:Rule(order = 0) val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    @Test fun exportUndUebernahme() {
        // Fremder Stand: nur in Dateien gebaut, die App selbst ist noch leer
        val edd = LocalDate.now().plusDays(123)
        val source = java.io.File(context.cacheDir, "quelle.jpg")
        source.outputStream().use { android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        var s = Merge.edit(Store(), SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to "$edd"), 1, "Anna|x")
        s = Merge.edit(s, "n", Types.NOTE, mapOf(K.TITLE to "Aus dem Export"), 1, "Anna|x")
        s = Merge.edit(s, "f1", Types.FILE, mapOf(K.PARENT to "n", K.TITLE to "Bild", K.SIZE to "${source.length()}", K.PATH to "Fotos/bild.jpg", K.UPLOADED to "1"), 1, "Anna|x")
        val zip = java.io.File(context.cacheDir, "export.zip")
        assertEquals(0, zip.outputStream().use { o -> Backup.write(o, s, { source }, { source }) })

        val c = zip.inputStream().use(context.repo::readBackup)
        ui.onNodeWithText("Export übernehmen").performScrollTo().assertExists()
        context.repo.importBackup(c)
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("headline")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("headline").assertTextEquals("SSW 23")
        assertTrue(context.repo.box.outbox("f1").exists() && context.repo.box.preview("f1").exists())
        assertEquals("", context.repo.store.value.records["f1"]!![K.UPLOADED])

        // Export aus der echten Ablage enthält dasselbe
        val again = java.io.File(context.cacheDir, "nochmal.zip")
        assertEquals(0, again.outputStream().use(context.repo::export))
        val r = again.inputStream().use(context.repo::readBackup)
        assertEquals("Aus dem Export", r.store.records["n"]!![K.TITLE])
        assertArrayEquals(source.readBytes(), r.file("f1").readBytes())
        ui.onNodeWithTag("settings").performClick()
        ui.onNodeWithTag("list").performScrollToNode(hasTestTag("export"))
        ui.onNodeWithTag("export").assertIsEnabled()

        var ok = false
        ui.activity.runOnUiThread { ui.activity.setContent { BackupDialog(r, {}) { ok = true } } }
        ui.waitUntil(5_000) { ui.onAllNodes(hasText("1 Eintrag und 1 Datei", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("backup-ok").performClick()
        ui.runOnIdle { assertTrue(ok) }

        // Früheren Stand zurückholen: erst wählen, dann bestätigen
        val old = AutoBackup.decode(AutoBackup.encode(context.repo.store.value, LocalDate.now().minusDays(7)))
        context.repo.edit("n", Types.NOTE, mapOf(K.TITLE to "Verändert"))
        ui.activity.runOnUiThread { ui.activity.setContent { RestoreDialog(listOf(old), {}) { context.repo.restore(it) } } }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("snapshot-0").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("snapshot-0").assertTextContains("1 anders als jetzt", substring = true).performClick()
        ui.onNodeWithTag("restore-ok").performClick()
        ui.runOnIdle { assertEquals("Aus dem Export", context.repo.store.value.records["n"]!![K.TITLE]) }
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
        val share = DropboxLogin.share
        var shared = ""
        DropboxLogin.openBrowser = { _, u -> url = u }
        DropboxLogin.share = { _, u -> shared = u }
        DropboxLogin.exchange = { code, pkce -> sent += code to pkce.authorizeUrl(BuildConfig.DROPBOX_APP_KEY); throw DropboxAuthException("Abgelehnt im Test") }
        try {
            ui.onNodeWithTag("name").performTextInput("Test")
            ui.onNodeWithText("1. Bei Dropbox anmelden").performScrollTo().performClick()
            // Der geteilte Link gehört zum selben Vorgang, sein Code passt also auch hier
            ui.onNodeWithTag("other-device").performScrollTo().performClick()
            assertEquals(url, shared)
            ui.onNodeWithTag("code").performScrollTo().performTextInput("abc123")
            ui.onNodeWithText("Verbinden").performScrollTo().performClick()
            ui.waitUntil(10_000) { ui.onAllNodes(hasText("Abgelehnt im Test")).fetchSemanticsNodes().isNotEmpty() }
            // Der Code gehört zur geöffneten Seite und bleibt nach einem Fehler stehen
            assertEquals(listOf("abc123" to url), sent.toList())
            ui.onNodeWithTag("code").assertTextContains("abc123")
            assertNull(context.repo.prefs.refreshToken)
        } finally {
            DropboxLogin.openBrowser = browser
            DropboxLogin.share = share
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
        add("z", Types.TASK, K.TITLE to "Kurs ansehen", K.DUE to "${today.minusDays(200)}", K.ASSIGNEE to BOTH)
        context.repo.prefs.myName = "Ben"
        add(SETTINGS_ID, Types.SETTINGS, K.EDD to "${today.plusDays(123)}")
        add("exam:su2", Types.EXAM, K.STATUS to "done", K.DATE to "${today.minusDays(20)}")
        add("exam:su3", Types.EXAM, K.STATUS to "booked", K.DATE to "${today.plusDays(4)}", K.TIME to "10:30", K.PLACE to "Ordination", K.DOCTOR to "Dr. Muster", K.COMPANION to "Beide")
        for (id in listOf("exam:combined", "exam:nipt", "exam:ets")) add(id, Types.EXAM, K.ACTIVE to "1", K.STATUS to "booked", K.DATE to "${today.plusDays(12)}", K.TIME to "11:40", K.PLACE to "Institut")
        add("y", Types.TASK, K.TITLE to "Hebamme anrufen", K.DUE to "$today", K.ASSIGNEE to "Ben")
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("headline")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("headline").assertTextEquals("SSW 23")
        shot("erklaerung")
        for (t in Tab.entries) context.repo.prefs.setFlag("hint_${t.name}", true)
        ui.onNodeWithTag("hint-ok").performClick(); shot("start")
        ui.onNodeWithTag("list").performScrollToNode(hasTestTag("hints")); ui.onNodeWithTag("hints").performClick(); shot("hinweise")
        ui.onNodeWithContentDescription("Zurück").performClick()
        // Eintrag mit erfundenem Bild: in der Untersuchung, im Vollbild und in der Übersicht
        val picture = android.graphics.Bitmap.createBitmap(1200, 900, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(picture).apply {
            drawColor(0xFF202020.toInt())
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB0B0B0.toInt(); textSize = 120f }
            drawCircle(420f, 450f, 220f, paint); drawText("TESTBILD", 560f, 800f, paint)
        }
        val source = java.io.File(context.cacheDir, "test.jpg").apply { outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } }
        val source2 = java.io.File(context.cacheDir, "test2.jpg").apply { writeBytes(source.readBytes() + 0) }
        for (f in listOf(source, source2)) FileImport.add(context, "exam:su3", "Test", android.net.Uri.fromFile(f))
        ui.onNodeWithTag("tab-PLAN").performClick(); ui.onNodeWithTag("plan-CARE").performClick(); shot("vorsorge")
        ui.onNodeWithTag("list").performScrollToNode(hasText("Schwangerenuntersuchung 3", substring = true))
        ui.onNode(hasText("Schwangerenuntersuchung 3", substring = true)).performClick()
        ui.onAllNodesWithTag("file")[0].performScrollTo(); shot("anhang")
        ui.onAllNodesWithTag("file")[0].performClick(); ui.onNodeWithTag("viewer").assertExists(); shot("bild")
        ui.onNodeWithContentDescription("Datei löschen").performClick(); ui.onNodeWithText("Löschen").performClick()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("file").fetchSemanticsNodes().size == 1 }
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("tab-FILE").performClick(); shot("akte")
        ui.onNodeWithTag("list").performScrollToNode(hasTestTag("all-files")); ui.onNodeWithTag("all-files").performClick()
        ui.onAllNodesWithTag("file").assertCountEquals(1)
        // Das Bild selbst muss erscheinen, nicht nur der Platzhalter
        ui.waitUntil(10_000) { ui.onAllNodes(hasContentDescription("Foto ", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("dateien")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("tab-PLAN").performClick(); ui.onNodeWithTag("vaccines").performClick(); shot("impfungen")
        ui.onNodeWithTag("tab-LISTS").performClick(); shot("listen"); ui.onNodeWithTag("list-TASKS").performClick(); shot("aufgaben")
        ui.onNodeWithTag("add").performClick(); ui.onNodeWithTag("field-group").performClick(); shot("kategorie")
        ui.onNodeWithTag("group-Kliniktasche").performClick()
        ui.onNodeWithContentDescription("Zurück").performClick(); ui.onNodeWithText("Verwerfen").performClick()
        val file = """{"sproutImport":1,"entries":[
            {"id":"p1","type":"period","fields":{"title":"Karenz","assignee":"Mama","date":"${today.minusDays(5)}","end":"${today.plusDays(200)}","note":"Notiz dazu"}},
            {"id":"p2","type":"period","fields":{"title":"Papamonat","assignee":"Papa","date":"${today.plusDays(30)}","end":"${today.plusDays(60)}"}},
            {"id":"q1","type":"question","fields":{"title":"Testfrage?","group":"Frauenärztin"}}]}"""
        context.repo.import(Import.rename(Import.parse(file), mapOf("Mama" to "Anna", "Papa" to "Ben")))
        ui.onNodeWithTag("tab-PLAN").performClick(); ui.onNodeWithTag("plan-MONTH").performClick(); ui.onNodeWithTag("new").performClick(); shot("plus")
        ui.onNodeWithTag("new-appointment").performClick(); shot("formular"); ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("plan-PATH").performClick(); shot("zeitstrahl")
        ui.onNodeWithTag("month-${java.time.YearMonth.from(today.plusMonths(1))}").performClick(); shot("monat")
        ui.onNodeWithTag("search").performClick(); ui.onNodeWithTag("query").performTextInput("untersuchung"); shot("suche")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("tab-FILE").performClick(); ui.onNodeWithTag("list").performScrollToNode(hasTestTag("open-LEAVE"))
        ui.onNodeWithTag("open-LEAVE").performClick(); shot("karenz")
        ui.onNodeWithContentDescription("Zurück").performClick()
        add("n1", Types.NOTE, K.TITLE to "Geburtsplan", K.NOTE to "Wünsche für die Klinik", K.GROUP to "Geburt")
        FileImport.add(context, "n1", "Plan", android.net.Uri.fromFile(source))
        ui.onNodeWithTag("list").performScrollToNode(hasTestTag("open-NOTES")); ui.onNodeWithTag("open-NOTES").performClick(); shot("notizen")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("list").performScrollToNode(hasTestTag("open-HELP")); ui.onNodeWithTag("open-HELP").performClick(); shot("hilfe")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("tab-HOME").performClick()
        ui.onNodeWithTag("settings").performClick(); shot("einstellungen")
        ui.onNodeWithTag("list").performScrollToNode(hasTestTag("trash")); ui.onNodeWithTag("trash").performClick(); shot("papierkorb")
        ui.onNodeWithContentDescription("Zurück").performClick()
        ui.onNodeWithTag("emergency").performClick(); shot("notfall")
        ui.onNodeWithContentDescription("Zurück").performClick()
        add(SETTINGS_ID, Types.SETTINGS, K.BIRTH to "${today.minusDays(40)}")
        ui.waitUntil(5_000) { ui.onAllNodes(hasText("5 Wochen alt")).fetchSemanticsNodes().isNotEmpty() }
        shot("baby")
    }
}

class DeviceTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    /** Die Tests geben eine künstliche Uhrzeit vor; eine Hintergrundaufgabe würde sie auf die echte zurücksetzen. */
    @org.junit.Before fun ohneHintergrundaufgaben() {
        val work = androidx.work.WorkManager.getInstance(context)
        work.cancelAllWork().result.get()
        waitUntil { listOf("sync", "update", "sync-now", "files").none { n -> work.getWorkInfosForUniqueWork(n).get().any { !it.state.isFinished } } }
        Thread.sleep(500) // ein schon laufender Aufruf kommt noch zu Ende
    }

    @Test fun erinnerungErscheintEinmalUndNeutralAmSperrbildschirm() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val start = LocalDate.now().plusDays(5).atTime(14, 0)
        context.repo.edit("t", Types.APPOINTMENT, mapOf(K.TITLE to "Geheimer Termin", K.DATE to "${start.toLocalDate()}", K.TIME to "14:00"))
        context.repo.flush()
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

    @Test fun neuerHinweisWirdEinmalGemeldet() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val noon = LocalDate.now().atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun active() = manager.activeNotifications.filter { it.tag == "hints" }
        val before = context.repo.store.value.records[SETTINGS_ID]
        MainActivity.visible = true // der Aufruf in edit soll hier noch nichts melden
        context.repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to "${LocalDate.now().plusDays(123)}", K.BIRTH to ""))
        context.repo.flush()
        context.repo.prefs.knownHints = emptySet()
        MainActivity.visible = false
        ReminderScheduler.run(context, noon)
        waitUntil { active().size == 1 }
        assertEquals("Neuer Hinweis", active().single().notification.publicVersion.extras.getString("android.title"))
        manager.cancelAll(); waitUntil { active().isEmpty() }
        ReminderScheduler.run(context, noon)
        Thread.sleep(1000)
        assertTrue(active().isEmpty())
        before?.let { context.repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to it[K.EDD], K.BIRTH to it[K.BIRTH])) }
    }

    @Test fun zugangGiltNurFuerDieEigeneDropboxApp() {
        val prefs = Prefs(context)
        val raw = context.getSharedPreferences("sprout", 0)
        prefs.refreshToken = "zugang"
        assertEquals("zugang", prefs.refreshToken); assertFalse(prefs.loginOutdated)
        // Zugang aus einer Version mit anderem Key
        raw.edit().putString("tokenKey", "andere-app").commit()
        assertNull(prefs.refreshToken); assertTrue(prefs.loginOutdated)
        prefs.refreshToken = null
        assertFalse(prefs.loginOutdated); assertFalse(raw.contains("token"))
    }

    @Test fun aenderungenKommenAufDiePlatte() {
        val file = java.io.File(context.filesDir, "sprout.json")
        repeat(200) { context.repo.edit("viele", Types.NOTE, mapOf(K.TITLE to "Stand $it")) }
        context.repo.flush()
        assertEquals("Stand 199", StoreCodec.decode(file.readText()).records["viele"]!![K.TITLE])
        assertEquals("", context.repo.diskError.value)
        context.repo.edit("viele", Types.NOTE, mapOf(K.DELETED to "1"))
    }

    @Test fun widgetZeigtWocheUndTermin() {
        val before = context.repo.store.value.records[SETTINGS_ID]
        context.repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to "${LocalDate.now().plusDays(123)}", K.BIRTH to ""))
        context.repo.edit("w", Types.APPOINTMENT, mapOf(K.TITLE to "Widgettermin", K.DATE to "${LocalDate.now()}"))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = SproutWidget.views(context).apply(context, android.widget.FrameLayout(context))
            fun text(id: Int) = view.findViewById<android.widget.TextView>(id).text.toString()
            assertEquals("SSW 23 · noch 123 Tage", text(R.id.widget_title))
            assertTrue(text(R.id.widget_next).startsWith("Widgettermin"))
        }
        context.repo.edit("w", Types.APPOINTMENT, mapOf(K.DELETED to "1"))
        before?.let { context.repo.edit(SETTINGS_ID, Types.SETTINGS, mapOf(K.EDD to it[K.EDD], K.BIRTH to it[K.BIRTH])) }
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

    private fun source(name: String, bytes: ByteArray) = android.net.Uri.fromFile(java.io.File(context.cacheDir, name).apply { writeBytes(bytes) })
    private fun rejects(message: String, name: String, bytes: ByteArray) {
        val e = assertThrows(java.io.IOException::class.java) { FileImport.add(context, "p", "", source(name, bytes)) }
        assertTrue(e.message, e.message!!.contains(message))
    }

    @Test fun fotosUndPdfsWerdenGeprueftUndVerkleinert() {
        // Quer aufgenommen, laut Kamera um 90° gedreht: Die Vorschau muss hochkant sein
        val photo = java.io.File(context.cacheDir, "foto.jpg")
        photo.outputStream().use {
            android.graphics.Bitmap.createBitmap(3000, 1500, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
        }
        android.media.ExifInterface(photo).apply { setAttribute("Orientation", "6"); saveAttributes() }
        val id = FileImport.add(context, "p", "Größe/Test", android.net.Uri.fromFile(photo))
        val r = context.repo.store.value.records[id]!!
        assertTrue(r[K.PATH], Files.isValid(r) && r[K.PATH].startsWith("Fotos/"))
        assertArrayEquals(photo.readBytes(), context.repo.box.outbox(id).readBytes())
        val preview = android.graphics.BitmapFactory.decodeFile(context.repo.box.preview(id).path)
        assertEquals(800 to 1600, preview.width to preview.height)
        assertArrayEquals(photo.readBytes(), context.repo.original(r)!!.readBytes())

        val doc = android.graphics.pdf.PdfDocument()
        doc.finishPage(doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create()).apply { canvas.drawText("Befund", 50f, 50f, android.graphics.Paint()) })
        val pdf = java.io.ByteArrayOutputStream().also(doc::writeTo).toByteArray()
        val pdfId = FileImport.add(context, "p", "Befund", source("a.pdf", pdf))
        assertTrue(context.repo.store.value.records[pdfId]!![K.PATH].startsWith("Dokumente/"))
        assertTrue(context.repo.box.preview(pdfId).length() > 0)

        rejects("Nur Fotos und PDFs", "video.jpg", "0000ftypmp42 kein Bild".toByteArray())
        rejects("beschädigt", "kaputt.pdf", "%PDF-1.7 kaputt".toByteArray())
        rejects("20 MB", "gross.jpg", photo.readBytes() + ByteArray(Files.MAX_SIZE.toInt()))
        repeat(Files.MAX_PER_ENTRY - 2) { FileImport.add(context, "p", "x", source("a.pdf", pdf + it.toByte())) }
        rejects("Mehr als 10", "a.pdf", pdf)
        assertEquals(10, Files.of(context.repo.store.value.records, "p").size)
        assertEquals(0, java.io.File(context.cacheDir, "import").list()!!.size)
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
        context.repo.flush() // macht die App sonst beim Verlassen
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
