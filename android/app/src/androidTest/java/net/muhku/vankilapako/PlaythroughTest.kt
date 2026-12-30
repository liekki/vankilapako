package net.muhku.vankilapako

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import net.muhku.vankilapako.game.KeystoreTokenStore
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
        device.takeScreenshot(File(context.getExternalFilesDir(null), "$name.png"))
    }

    private fun find(tag: String, seconds: Int = 15) =
        checkNotNull(device.wait(Until.findObject(By.res(tag)), seconds * 1000L)) { "No $tag on screen" }

    private fun waitForTurn() {
        assertTrue(device.wait(Until.hasObject(By.res("red").enabled(true)), 30_000))
    }

    @Test fun escape() {
        launch()
        device.wait(Until.hasObject(By.text("Ohita")), 30_000)
        snapshot("1-intro")
        waitForTurn()
        snapshot("2-ready")
        find("black").click()
        find("message")
        snapshot("3-wrong")
        waitForTurn()
        assertEquals("Putki 0/10", find("streak").text)

        // A real swipe.
        val (width, height) = device.displayWidth to device.displayHeight
        device.swipe(width / 2, height / 2, width / 10, height / 2, 20)
        assertTrue("The swipe should count as red", device.wait(Until.hasObject(By.text("Putki 1/10")), 10_000))
        snapshot("4-correct")
        for (turn in 2..10) {
            waitForTurn()
            assertEquals("Putki ${turn - 1}/10", find("streak").text)
            if (turn == 9) snapshot("5-sweating")
            find("red").click()
            device.wait(Until.hasObject(By.res("red").enabled(false)), 2_000)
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
            find("red").click()
            find("message")
            device.wait(Until.hasObject(By.res("red").enabled(false)), 2_000)
        }
        find("ending", 20)
        snapshot("8-out")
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
