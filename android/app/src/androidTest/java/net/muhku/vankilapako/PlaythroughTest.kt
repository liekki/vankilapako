package net.muhku.vankilapako

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import net.muhku.vankilapako.game.KeystoreTokenStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Plays the real app against a local server. Run it with android/playthrough.sh, which deals the right decks. */
@RunWith(AndroidJUnit4::class)
class PlaythroughTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun launch() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun snapshot(name: String) {
        // Taking one can fail while the screen is busy.
        repeat(5) {
            if (device.takeScreenshot(File(context.getExternalFilesDir(null), "$name.png"))) return
            SystemClock.sleep(200)
        }
        throw AssertionError("No screenshot $name")
    }

    private fun find(tag: String, seconds: Int = 15) =
        checkNotNull(device.wait(Until.findObject(By.res(tag)), seconds * 1000L)) { "No $tag on screen" }

    /**
     * Waits for a condition on a live element. Searching by text or enabled state isn't reliable here,
     * because UiAutomator can keep searching an outdated copy of the screen; an element's own
     * properties are always read afresh.
     */
    private fun waitFor(what: String, tag: String, seconds: Int = 15, condition: (UiObject2) -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (SystemClock.uptimeMillis() < end) {
            try {
                if (device.findObject(By.res(tag))?.let(condition) == true) return
            } catch (_: StaleObjectException) {
                // It was replaced while being read, so look again.
            }
            SystemClock.sleep(50)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    private fun waitForTurn() = waitFor("the player's turn", "red", 30) { it.isEnabled }

    private fun waitForStreak(streak: Int) = waitFor("streak $streak", "streak") { it.text == "Putki $streak/10" }

    /** Taps a colour and waits until the app has taken the guess. */
    private fun guess(tag: String) {
        find(tag).click()
        waitFor("the guess to be taken", tag, 5) { !it.isEnabled }
    }

    @Test fun escape() {
        launch()
        device.wait(Until.hasObject(By.text("Ohita")), 30_000)
        snapshot("1-intro")
        waitForTurn()
        snapshot("2-ready")
        guess("black")
        find("message")
        snapshot("3-wrong")
        waitForTurn()
        waitForStreak(0)

        // A real swipe.
        val (width, height) = device.displayWidth to device.displayHeight
        device.swipe(width / 2, height / 2, width / 10, height / 2, 20)
        waitForStreak(1)
        snapshot("4-correct")
        for (turn in 2..10) {
            waitForTurn()
            waitForStreak(turn - 1)
            if (turn == 9) snapshot("5-sweating")
            guess("red")
        }
        find("ending", 20)
        snapshot("6-escaped")
        launch()
        find("ending")
        snapshot("7-escaped-after-restart")
    }

    @Test fun deckRunsOut() {
        launch()
        repeat(2) {
            waitForTurn()
            guess("red")
        }
        find("ending", 20)
        snapshot("8-out")
        find("reset").click()
        waitForTurn()
        waitForStreak(0)
        waitFor("a full deck", "cardsLeft") { it.text == "Kortteja jäljellä 11" }
        snapshot("10-reset")
    }

    private fun post(path: String, token: String?, body: String = ""): JSONObject {
        val connection = URL(BuildConfig.BASE_URL + path).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        connection.outputStream.use { it.write(body.toByteArray()) }
        return JSONObject(connection.inputStream.use { it.readBytes().decodeToString() })
    }

    private fun tapText(text: String) =
        checkNotNull(device.wait(Until.findObject(By.text(text)), 10_000)) { "No $text on screen" }.click()

    private fun see(text: String) = assertTrue("No $text on screen", device.wait(Until.hasObject(By.text(text)), 10_000))

    @Test fun cellBlock() {
        launch()
        waitForTurn()
        find("openBlock").click()
        see("Perusta oma selliosasto")
        snapshot("11-join-or-create")
        tapText("Perusta oma selliosasto")
        find("name").text = "aino"
        snapshot("12-name")
        tapText("Valmis")
        see("Aino (sinä)")
        val code = find("blockCode").text

        val mate = post("/v1/players", null).getString("token")
        post("/v1/blocks/join", mate, """{"code":"$code","name":"Väinö"}""")
        tapText("Sulje")
        find("openBlock").click()
        see("Väinö")
        snapshot("13-cell-block")

        find("settings").click()
        see("Poistu selliosastosta")
        snapshot("20-settings")
        tapText("Poistu selliosastosta")
        see("Haluatko varmasti poistua?")
        snapshot("14-leave")
        tapText("Poistu")
        see("Liity selliosastoon")

        find("openBlock").click()
        find("code").text = "222222"
        tapText("Jatka")
        see("Koodilla ei löydy selliosastoa")
        find("code").text = code.lowercase()
        tapText("Jatka")
        see("Mikä on nimesi?")
        find("name").text = "väinö"
        tapText("Valmis")
        see("Nimi on jo käytössä")
        snapshot("15-name-taken")
        find("name").text = "Aino"
        tapText("Valmis")
        see("Aino (sinä)")
        tapText("Sulje")
        guess("red")
        waitForStreak(1)
        launch()
        waitForTurn()
        waitFor("the block after a restart", "openBlock") { it.text.startsWith("SELLIOSASTO ") }
        snapshot("16-in-a-block")
    }

    @Test fun deletion() {
        launch()
        waitForTurn()
        guess("red")
        waitForStreak(1)
        waitForTurn()
        val before = KeystoreTokenStore(context).load()
        find("openBlock").click()
        find("settings").click()
        see("Lue tietosuojaseloste")
        snapshot("17-privacy")
        tapText("Poista tietoni")
        see("Peruuta")
        snapshot("18-delete")
        tapText("Poista")
        see("Sulje peli")
        assertNull(KeystoreTokenStore(context).load())
        snapshot("19-deleted")
        tapText("Sulje peli")
        assertTrue(device.wait(Until.gone(By.pkg(context.packageName)), 10_000))
        launch()
        waitForTurn()
        waitForStreak(0)
        assertTrue(KeystoreTokenStore(context).load() != before)
    }

    @Test fun offline() {
        launch()
        assertTrue(device.wait(Until.hasObject(By.text("Ei yhteyttä")), 20_000))
        snapshot("9-offline")
    }

    @Test fun tokenIsStored() {
        val store = KeystoreTokenStore(context)
        store.save("one")
        store.save("two")
        assertEquals("two", KeystoreTokenStore(context).load())
        store.clear()
        assertNull(store.load())
    }
}
