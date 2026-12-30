package net.muhku.vankilapako.game

import kotlin.math.abs

/** Decides what a released drag means. Distances are fractions of the screen width. */
object SwipeRule {
    private const val DISTANCE = 0.30f
    private const val FLICK_DISTANCE = 0.08f
    private const val FLICK_SPEED = 1.5f // screen widths per second

    fun decide(offset: Float, velocity: Float): CardColor? {
        val flicked = abs(offset) >= FLICK_DISTANCE && abs(velocity) >= FLICK_SPEED && (offset > 0) == (velocity > 0)
        if (abs(offset) < DISTANCE && !flicked) return null
        return if (offset < 0) CardColor.RED else CardColor.BLACK
    }
}
