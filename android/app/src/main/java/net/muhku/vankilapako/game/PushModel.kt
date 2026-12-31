package net.muhku.vankilapako.game

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
data class PushAnswer(val on: Boolean)

interface PushApi {
    suspend fun turnPushOn(address: String, token: String)
    suspend fun turnPushOff(token: String)
}

/** What the phone knows about notifications. */
interface PushPhone {
    /** False in builds without the Firebase values. */
    val available: Boolean

    /** Whether the player lets this app show notifications. */
    fun isAllowed(): Boolean

    /** Where the server can reach this phone. Throws when Google can't be reached. */
    suspend fun address(): String
}

enum class PushChoice { UNASKED, ON, OFF }

interface PushChoiceStore {
    var choice: PushChoice
}

data class PushUi(val available: Boolean, val on: Boolean, val busy: Boolean = false, val offline: Boolean = false)

/** Whether the player gets notifications. All calls must come from the main thread. */
class PushModel(
    private val api: PushApi,
    private val tokens: TokenStore,
    private val phone: PushPhone,
    private val store: PushChoiceStore,
) {
    private val mutableUi = MutableStateFlow(PushUi(phone.available, isOn()))
    val ui: StateFlow<PushUi> = mutableUi.asStateFlow()

    /** The player went to the phone's settings to allow notifications. */
    private var wanted = false

    val shouldAsk get() = phone.available && store.choice == PushChoice.UNASKED

    /** After the game has loaded: the address or the player may have changed since the last launch. */
    suspend fun registerAgain() {
        if (!phone.available || !isOn()) return
        attempt { register() }
    }

    /** The player's answer to the phone's question. If the server can't be reached, it is asked again later. */
    suspend fun answer(allowed: Boolean) {
        if (allowed) turnOn() else choose(PushChoice.OFF)
    }

    /** Returns false when the phone blocks notifications, and its settings should be opened. */
    suspend fun toggle(): Boolean {
        if (isOn()) {
            request(PushChoice.OFF) { api.turnPushOff(token()) }
        } else if (phone.isAllowed()) {
            turnOn()
        } else {
            wanted = true
            return false
        }
        return true
    }

    /** The app came back, perhaps from the phone's settings. */
    suspend fun resumed() {
        if (wanted && phone.isAllowed()) turnOn()
        wanted = false
        mutableUi.update { it.copy(on = isOn()) }
    }

    /** The player was deleted, so the next one is asked again. */
    fun forget() = choose(PushChoice.UNASKED)

    private suspend fun turnOn() = request(PushChoice.ON) { register() }

    private suspend fun register() = api.turnPushOn(phone.address(), token())

    private suspend fun request(choice: PushChoice, work: suspend () -> Unit) {
        if (ui.value.busy) return
        mutableUi.update { it.copy(busy = true, offline = false) }
        val done = try {
            attempt(work)
        } finally {
            mutableUi.update { it.copy(busy = false) }
        }
        if (done) choose(choice) else mutableUi.update { it.copy(offline = true) }
    }

    private fun choose(choice: PushChoice) {
        store.choice = choice
        mutableUi.update { it.copy(on = isOn()) }
    }

    private fun isOn() = store.choice == PushChoice.ON && phone.isAllowed()

    private fun token() = tokens.load() ?: throw ApiException.Unauthorized()

    private suspend fun attempt(work: suspend () -> Unit): Boolean =
        try {
            work()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
}
