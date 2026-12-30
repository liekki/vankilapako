package net.muhku.vankilapako.game

import java.util.Locale

/** Counts down to the next deck using the server's clock, in case the phone's is wrong. */
class Countdown(state: GameState, receivedAt: Long) {
    private val localEnd = receivedAt + state.millisUntilNextDeck

    fun remaining(now: Long): Long = (localEnd - now).coerceAtLeast(0)

    fun text(now: Long): String {
        val seconds = (remaining(now) + 999) / 1000
        return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    }
}
