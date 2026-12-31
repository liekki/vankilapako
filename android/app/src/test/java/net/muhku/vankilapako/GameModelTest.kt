package net.muhku.vankilapako

import kotlinx.coroutines.test.runTest
import net.muhku.vankilapako.game.ApiException
import net.muhku.vankilapako.game.CardColor
import net.muhku.vankilapako.game.GameModel
import net.muhku.vankilapako.game.Guess
import net.muhku.vankilapako.game.Message
import net.muhku.vankilapako.game.Phase
import org.junit.Assert.assertEquals
import org.junit.Test

class GameModelTest {
    private val api = FakeApi()
    private val tokens = FakeTokens("token")
    private val stage = FakeStage()
    private val model = GameModel(api, tokens, stage)
    private val ui get() = model.ui.value

    private suspend fun startGame() {
        api.todayAnswers += Result.success(example("today-new"))
        model.load()
        assertEquals(Phase.Ready, ui.phase)
        stage.calls.clear()
    }

    @Test fun `first launch creates a player and plays the intro`() = runTest {
        tokens.token = null
        startGame()
        assertEquals(1, api.playersCreated)
        assertEquals("new-token", tokens.token)
        assertEquals(52, ui.state?.cardsLeft)
    }

    @Test fun `a deleted player isn't replaced while paused`() = runTest {
        startGame()
        tokens.token = null
        model.paused = true
        model.refresh()
        assertEquals(0, api.playersCreated)
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `correct guess`() = runTest {
        startGame()
        api.guessAnswers += Result.success(example("guess-correct"))
        model.choose(CardColor.RED)
        assertEquals(listOf(Guess("2026-12-30", 0, CardColor.RED)), api.guesses)
        assertEquals(listOf("hang RED", "flip Q", "settle true"), stage.calls)
        assertEquals(Message.CORRECT, ui.message)
        assertEquals(1, ui.state?.streak)
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `wrong guess`() = runTest {
        startGame()
        api.guessAnswers += Result.success(example("guess-wrong"))
        model.choose(CardColor.RED)
        assertEquals(Message.WRONG, ui.message)
        assertEquals(0, ui.state?.streak)
    }

    @Test fun `escape ends the day`() = runTest {
        startGame()
        api.guessAnswers += Result.success(example("guess-escaped"))
        model.choose(CardColor.RED)
        assertEquals("ending ESCAPED", stage.calls.last())
        assertEquals(Phase.Finished, ui.phase)
        assertEquals(1, ui.state?.escapes)
        model.choose(CardColor.RED)
        assertEquals(1, api.guesses.size)
    }

    @Test fun `retry sends the identical guess`() = runTest {
        startGame()
        api.guessAnswers += Result.failure(ApiException.Unavailable())
        api.guessAnswers += Result.success(example("guess-correct"))
        model.choose(CardColor.BLACK)
        assertEquals(listOf("hang BLACK", "springBack"), stage.calls)
        assertEquals(Phase.Retry(api.guesses[0]), ui.phase)
        model.choose(CardColor.RED)
        model.refresh()
        assertEquals("The guess can't be changed while its result is unknown", 1, api.guesses.size)
        model.retry()
        assertEquals(2, api.guesses.size)
        assertEquals(api.guesses[0], api.guesses[1])
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `new day conflict starts the new deck`() = runTest {
        startGame()
        api.guessAnswers += Result.failure(ApiException.Conflicted(example("error-new-day")))
        model.choose(CardColor.RED)
        assertEquals(Message.NEW_DAY, ui.message)
        assertEquals(listOf("hang RED", "setUp", "intro"), stage.calls)
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `day over conflict shows the ending`() = runTest {
        startGame()
        api.guessAnswers += Result.failure(ApiException.Conflicted(example("error-day-over")))
        model.choose(CardColor.RED)
        assertEquals(Phase.Finished, ui.phase)
    }

    @Test fun `unknown player is replaced`() = runTest {
        api.todayAnswers += Result.failure(ApiException.Unauthorized())
        api.todayAnswers += Result.success(example("today-new"))
        model.load()
        assertEquals(1, api.playersCreated)
        assertEquals("new-token", tokens.token)
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `unreadable token never replaces the player`() = runTest {
        tokens.unreadable = true
        model.load()
        assertEquals(Phase.LoadFailed, ui.phase)
        assertEquals(0, api.playersCreated)
    }

    @Test fun `loading can be retried`() = runTest {
        api.todayAnswers += Result.failure(ApiException.Unavailable())
        api.todayAnswers += Result.success(example("today-playing"))
        model.load()
        assertEquals(Phase.LoadFailed, ui.phase)
        model.retry()
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `finished day skips the intro`() = runTest {
        api.todayAnswers += Result.success(example("today-out"))
        model.load()
        assertEquals(Phase.Finished, ui.phase)
        assertEquals(listOf("setUp"), stage.calls)
    }

    @Test fun `refresh picks up progress but leaves an unchanged game alone`() = runTest {
        startGame()
        api.todayAnswers += Result.success(example("today-new"))
        api.todayAnswers += Result.success(example("today-playing"))
        model.refresh()
        assertEquals(emptyList<String>(), stage.calls)
        model.refresh()
        assertEquals(listOf("setUp", "intro"), stage.calls)
    }

    @Test fun `reset starts as a new player`() = runTest {
        api.todayAnswers += Result.success(example("today-out"))
        api.todayAnswers += Result.success(example("today-new"))
        model.load()
        assertEquals(Phase.Finished, ui.phase)
        model.reset()
        assertEquals(Phase.Ready, ui.phase)
        assertEquals(1, api.playersCreated)
        assertEquals("new-token", tokens.token)
    }

    @Test fun `interrupted drag is never a guess`() = runTest {
        startGame()
        model.drag(0.9f)
        model.cancelDrag()
        assertEquals(0f, ui.dragOffset)
        assertEquals(listOf("drag", "springBack"), stage.calls)
        assertEquals(0, api.guesses.size)
        assertEquals(Phase.Ready, ui.phase)
    }

    @Test fun `short drag springs back`() = runTest {
        startGame()
        model.drag(0.2f)
        assertEquals(0.2f, ui.dragOffset)
        model.release(0.2f, 0f)
        assertEquals(0f, ui.dragOffset)
        assertEquals(listOf("drag", "springBack"), stage.calls)
    }
}
