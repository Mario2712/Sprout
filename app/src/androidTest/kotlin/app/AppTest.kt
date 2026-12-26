package at.sprout.app

import android.Manifest
import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import at.sprout.core.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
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
        ui.onNodeWithTag("name").performTextInput("Test")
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
        ui.onNodeWithText("Zeitleiste").performClick()
        scrollTo(hasText("Schwangerenuntersuchung 5")).assertExists()

        // Drehen und Neustart der Ansicht verlieren nichts
        ui.activityRule.scenario.recreate()
        waitFor(hasTestTag("tab-HOME"))
        ui.onNodeWithTag("tab-HOME").performClick()
        ui.onNodeWithTag("ssw").assertExists()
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

    @Test fun qrCodeIstLesbar() {
        val text = Pairing.encode("appkey", Pairing.Access("x".repeat(80), "/Beispiel/Größe"))
        val b: Bitmap = qrCode(text)
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val read = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))))
        assertEquals(text, read.text)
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
