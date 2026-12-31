package net.muhku.vankilapako.game

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the game asks of the 3D scene. Suspending calls return when the animation is done. */
interface Stage {
    /** Puts everything in place for the state, without animating. */
    fun setUp(state: GameState)
    suspend fun playIntro()
    fun skipIntro()
    /** Moves the card with the finger, right and up. Distances are fractions of the screen width. */
    fun drag(offset: Float, rise: Float)
    fun springBack()
    fun hang(color: CardColor)
    suspend fun flip(shown: Card)
    suspend fun settle(correct: Boolean, state: GameState)
    suspend fun playEnding(status: GameStatus)
}

sealed interface Phase {
    data object Loading : Phase
    data object LoadFailed : Phase
    data object Intro : Phase
    data object Ready : Phase
    data class Waiting(val guess: Guess) : Phase
    data class Retry(val guess: Guess) : Phase
    data object Revealing : Phase
    data object Finished : Phase
}

/** Not during a guess or an animation, which would carry on into the new game. */
val Phase.canReset get() = this == Phase.Ready || this == Phase.Finished || this is Phase.Retry || this == Phase.LoadFailed

enum class Message { CORRECT, WRONG, NEW_DAY }

data class GameUi(
    val phase: Phase = Phase.Loading,
    val state: GameState? = null,
    val countdown: Countdown? = null,
    val message: Message? = null,
    val dragOffset: Float = 0f,
)

/** Runs one game. All calls must come from the main thread. */
class GameModel(
    private val api: Api,
    private val tokens: TokenStore,
    private val stage: Stage,
    /** Called at the moment the card is shown. */
    private val onResult: (GuessResult) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutableUi = MutableStateFlow(GameUi())
    val ui: StateFlow<GameUi> = mutableUi.asStateFlow()

    /** While true, the server isn't asked for the game, so that a deleted player isn't replaced by a new one. */
    var paused = false

    private var phase
        get() = ui.value.phase
        set(value) = mutableUi.update { it.copy(phase = value) }

    suspend fun load() {
        phase = Phase.Loading
        val state = attempt { fetchToday() }.getOrNull()
        if (state == null) phase = Phase.LoadFailed else begin(state, null)
    }

    /** Checks for changes when the app comes back or a new deck is due. */
    suspend fun refresh() {
        if (phase == Phase.LoadFailed) return load()
        if (phase != Phase.Ready && phase != Phase.Finished) return
        val before = ui.value
        val latest = attempt { fetchToday() }.getOrNull() ?: return
        val current = ui.value
        if (current.phase != before.phase || current.state != before.state) return
        when {
            latest.date != current.state?.date -> begin(latest, Message.NEW_DAY)
            latest.nextIndex != current.state.nextIndex -> begin(latest, null)
            else -> accept(latest)
        }
    }

    fun skipIntro() {
        if (phase == Phase.Intro) stage.skipIntro()
    }

    fun drag(offset: Float, rise: Float = 0f) {
        if (phase != Phase.Ready) return
        mutableUi.update { it.copy(dragOffset = offset, message = null) }
        stage.drag(offset, rise)
    }

    suspend fun release(offset: Float, velocity: Float) {
        if (phase != Phase.Ready) return
        val color = SwipeRule.decide(offset, velocity)
        if (color != null) choose(color) else cancelDrag()
    }

    /** The drag ended without a choice, or something interrupted it. */
    fun cancelDrag() {
        if (phase != Phase.Ready) return
        mutableUi.update { it.copy(dragOffset = 0f) }
        stage.springBack()
    }

    suspend fun choose(color: CardColor) {
        val state = ui.value.state
        if (phase != Phase.Ready || state == null) return
        send(Guess(state.date, state.nextIndex, color))
    }

    /** Sends the same guess again: the server may already have played it. */
    suspend fun retry() {
        when (val current = phase) {
            Phase.LoadFailed -> load()
            is Phase.Retry -> send(current.guess)
            else -> Unit
        }
    }

    /** For debug builds: starts over as a new player, who gets a new deck. */
    suspend fun reset() {
        if (!phase.canReset) return
        if (attempt { tokens.clear() }.isSuccess) load() else phase = Phase.LoadFailed
    }

    private suspend fun send(guess: Guess) {
        mutableUi.update { it.copy(phase = Phase.Waiting(guess), message = null, dragOffset = 0f) }
        stage.hang(guess.color)
        attempt { api.guess(guess, tokens.load() ?: throw ApiException.Unauthorized()) }
            .onSuccess { reveal(it) }
            .onFailure { error ->
                when (error) {
                    is ApiException.Conflicted -> begin(
                        error.conflict.state,
                        Message.NEW_DAY.takeIf { error.conflict.error == ConflictReason.NEW_DAY },
                    )
                    is ApiException.Unauthorized -> load()
                    else -> {
                        stage.springBack()
                        phase = Phase.Retry(guess)
                    }
                }
            }
    }

    private suspend fun reveal(result: GuessResult) {
        phase = Phase.Revealing
        stage.flip(result.card)
        accept(result.state)
        mutableUi.update { it.copy(message = if (result.correct) Message.CORRECT else Message.WRONG) }
        onResult(result)
        stage.settle(result.correct, result.state)
        if (result.state.status == GameStatus.PLAYING) {
            phase = Phase.Ready
        } else {
            mutableUi.update { it.copy(message = null) }
            stage.playEnding(result.state.status)
            phase = Phase.Finished
        }
    }

    private suspend fun begin(state: GameState, message: Message?) {
        accept(state)
        mutableUi.update { it.copy(message = message, dragOffset = 0f) }
        stage.setUp(state)
        if (state.status == GameStatus.PLAYING) {
            phase = Phase.Intro
            stage.playIntro()
            phase = Phase.Ready
        } else {
            phase = Phase.Finished
        }
    }

    private fun accept(state: GameState) =
        mutableUi.update { it.copy(state = state, countdown = Countdown(state, now())) }

    private suspend fun fetchToday(): GameState {
        check(!paused)
        tokens.load()?.let { token ->
            try {
                return api.today(token)
            } catch (_: ApiException.Unauthorized) {
                check(!paused)
                tokens.clear() // The server doesn't know this player, so start as a new one.
            }
        }
        val token = api.createPlayer()
        tokens.save(token)
        return api.today(token)
    }

    private suspend fun <T> attempt(work: suspend () -> T): Result<T> =
        try {
            Result.success(work())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
}
