package net.muhku.vankilapako.game

import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CardColor {
    @SerialName("red") RED,
    @SerialName("black") BLACK,
}

@Serializable
enum class GameStatus {
    @SerialName("playing") PLAYING,
    @SerialName("escaped") ESCAPED,
    @SerialName("out") OUT,
}

@Serializable
enum class Suit(val key: String) {
    @SerialName("hearts") HEARTS("hearts"),
    @SerialName("diamonds") DIAMONDS("diamonds"),
    @SerialName("spades") SPADES("spades"),
    @SerialName("clubs") CLUBS("clubs"),
}

@Serializable
data class Card(val rank: String, val suit: Suit) {
    val color get() = if (suit == Suit.HEARTS || suit == Suit.DIAMONDS) CardColor.RED else CardColor.BLACK
}

@Serializable
data class GameState(
    val date: String,
    val status: GameStatus,
    val streak: Int,
    val goal: Int,
    val cardsLeft: Int,
    val nextIndex: Int,
    val lastCard: Card?,
    val escapes: Int,
    val serverTime: String,
    val nextDeckAt: String,
) {
    val millisUntilNextDeck
        get() = Instant.parse(nextDeckAt).toEpochMilli() - Instant.parse(serverTime).toEpochMilli()
}

@Serializable
data class Guess(val date: String, val index: Int, val color: CardColor)

@Serializable
data class GuessResult(val card: Card, val correct: Boolean, val state: GameState)

@Serializable
enum class ConflictReason {
    @SerialName("new_day") NEW_DAY,
    @SerialName("day_over") DAY_OVER,
    @SerialName("out_of_sync") OUT_OF_SYNC,
}

@Serializable
data class Conflict(val error: ConflictReason, val state: GameState)

sealed class ApiException : Exception() {
    class Conflicted(val conflict: Conflict) : ApiException()
    class Unauthorized : ApiException()

    /** No answer, or one that is worth asking for again. */
    class Unavailable : ApiException()
}
