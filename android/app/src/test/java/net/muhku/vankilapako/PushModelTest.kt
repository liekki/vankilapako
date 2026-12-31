package net.muhku.vankilapako

import kotlinx.coroutines.test.runTest
import net.muhku.vankilapako.game.ApiException
import net.muhku.vankilapako.game.PushApi
import net.muhku.vankilapako.game.PushChoice
import net.muhku.vankilapako.game.PushChoiceStore
import net.muhku.vankilapako.game.PushModel
import net.muhku.vankilapako.game.PushPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushModelTest {
    private val calls = mutableListOf<String>()
    private var serverDown = false
    private val api = object : PushApi {
        override suspend fun turnPushOn(address: String, token: String) = call("on $address $token")
        override suspend fun turnPushOff(token: String) = call("off $token")
        private fun call(what: String) {
            calls += what
            if (serverDown) throw ApiException.Unavailable()
        }
    }
    private val phone = object : PushPhone {
        override var available = true
        var allowed = true
        var address = "phone"
        override fun isAllowed() = allowed
        override suspend fun address() = address
    }
    private val store = object : PushChoiceStore { override var choice = PushChoice.UNASKED }
    private val tokens = FakeTokens("token")
    private fun model() = PushModel(api, tokens, phone, store)

    @Test fun `saying yes turns them on`() = runTest {
        val model = model()
        assertTrue(model.shouldAsk)
        model.answer(true)
        assertEquals(listOf("on phone token"), calls)
        assertTrue(model.ui.value.on)
        assertFalse(model.shouldAsk)
    }

    @Test fun `saying no is remembered`() = runTest {
        phone.allowed = false
        model().answer(false)
        assertFalse(model().shouldAsk)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `without a connection the question comes again`() = runTest {
        serverDown = true
        val model = model()
        model.answer(true)
        assertTrue(model.shouldAsk)
        assertTrue(model.ui.value.offline)
        assertFalse(model.ui.value.on)
        assertFalse(model.ui.value.busy)
    }

    @Test fun `the button turns off and on`() = runTest {
        store.choice = PushChoice.ON
        val model = model()
        assertTrue(model.toggle())
        assertFalse(model.ui.value.on)
        assertTrue(model.toggle())
        assertTrue(model.ui.value.on)
        assertEquals(listOf("off token", "on phone token"), calls)
        serverDown = true
        model.toggle()
        assertTrue("a failure keeps the old state", model.ui.value.on)
        assertTrue(model.ui.value.offline)
    }

    @Test fun `blocked by the phone, the settings open and then they turn on`() = runTest {
        store.choice = PushChoice.OFF
        phone.allowed = false
        val model = model()
        assertFalse(model.toggle())
        phone.allowed = true
        model.resumed()
        assertTrue(model.ui.value.on)
        assertEquals(listOf("on phone token"), calls)
    }

    @Test fun `blocking them in the settings shows as off`() = runTest {
        store.choice = PushChoice.ON
        val model = model()
        phone.allowed = false
        model.resumed()
        assertFalse(model.ui.value.on)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `registers at launch only when on`() = runTest {
        model().registerAgain()
        store.choice = PushChoice.OFF
        model().registerAgain()
        assertEquals(emptyList<String>(), calls)
        store.choice = PushChoice.ON
        phone.address = "new"
        tokens.token = "other"
        serverDown = true
        val model = model()
        model.registerAgain()
        assertEquals(listOf("on new other"), calls)
        assertTrue(model.ui.value.on)
        assertFalse("a quiet attempt shows no error", model.ui.value.offline)
    }

    @Test fun `hidden without Firebase`() = runTest {
        phone.available = false
        assertFalse(model().shouldAsk)
        assertFalse(model().ui.value.available)
    }
}
