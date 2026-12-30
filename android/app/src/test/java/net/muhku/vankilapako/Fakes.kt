package net.muhku.vankilapako

import kotlinx.serialization.json.Json
import net.muhku.vankilapako.game.Api
import net.muhku.vankilapako.game.Card
import net.muhku.vankilapako.game.CardColor
import net.muhku.vankilapako.game.GameState
import net.muhku.vankilapako.game.GameStatus
import net.muhku.vankilapako.game.Guess
import net.muhku.vankilapako.game.GuessResult
import net.muhku.vankilapako.game.Stage
import net.muhku.vankilapako.game.TokenStore

fun sharedFile(name: String): String =
    Thread.currentThread().contextClassLoader!!.getResource("$name.json")!!.readText()

inline fun <reified T> example(name: String): T = Json.decodeFromString(sharedFile(name))

class FakeApi : Api {
    var playersCreated = 0
    val guesses = mutableListOf<Guess>()
    val todayAnswers = ArrayDeque<Result<GameState>>()
    val guessAnswers = ArrayDeque<Result<GuessResult>>()

    override suspend fun createPlayer(): String {
        playersCreated++
        return "new-token"
    }

    override suspend fun today(token: String) = todayAnswers.removeFirst().getOrThrow()

    override suspend fun guess(guess: Guess, token: String): GuessResult {
        guesses += guess
        return guessAnswers.removeFirst().getOrThrow()
    }
}

class FakeTokens(var token: String?) : TokenStore {
    var unreadable = false
    override fun load() = if (unreadable) error("Unreadable") else token
    override fun save(token: String) { this.token = token }
    override fun clear() { token = null }
}

class FakeStage : Stage {
    val calls = mutableListOf<String>()
    override fun setUp(state: GameState) { calls += "setUp" }
    override suspend fun playIntro() { calls += "intro" }
    override fun skipIntro() = Unit
    override fun drag(offset: Float, rise: Float) { calls += "drag" }
    override fun springBack() { calls += "springBack" }
    override fun hang(color: CardColor) { calls += "hang $color" }
    override suspend fun flip(shown: Card) { calls += "flip ${shown.rank}" }
    override suspend fun settle(correct: Boolean, state: GameState) { calls += "settle $correct" }
    override suspend fun playEnding(status: GameStatus) { calls += "ending $status" }
}
