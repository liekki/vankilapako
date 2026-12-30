package net.muhku.vankilapako.scene

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * How the top card moves while the player holds it: it follows the finger on a spring, lifts off the deck,
 * and its leading edge curls towards the player. Distances are fractions of the screen width.
 * iOS's CardMotion.swift uses the same numbers.
 */
class CardMotion {
    enum class Goal(val stiffness: Float, val damping: Float, val lift: Float) {
        REST(15f, 0.6f, 0f), HELD(32f, 0.8f, 1f), WAITING(18f, 0.7f, 1.6f)
    }

    /** With reduced motion, the card follows the finger exactly and hardly bends. */
    var calm = false
    var goal = Goal.REST
        private set

    /** From its place on the deck: right and up. */
    var x = 0f
        private set
    var y = 0f
        private set

    /** 0 on the deck, 1 clear of it, more while waiting for the answer. */
    var lift = 0f
        private set

    /** How far the leading edge curls, in radians. Positive when the right edge curls. */
    var bend = 0f
        private set
    private var velocityX = 0f
    private var velocityY = 0f
    private var bendVelocity = 0f
    private var targetX = 0f
    private var targetY = 0f

    /** The side the card is turned over: 1 = the right edge comes first, -1 = the left. */
    val side get() = if ((if (goal == Goal.REST) x else targetX) < 0) -1f else 1f

    /** Turns the card clockwise. */
    val lean get() = x * 0.6f + if (calm) 0f else (velocityX * 0.06f).within(0.15f)
    val isSettled
        get() = goal == Goal.REST && hypot(x, y) < 0.002f && hypot(velocityX, velocityY) < 0.02f &&
            lift < 0.02f && abs(bend) < 0.02f

    fun hold(x: Float, y: Float) {
        goal = Goal.HELD
        targetX = x
        // Up and down it only gives a little, so it stays clear of the fingers.
        targetY = (y * 0.35f).within(0.05f)
    }

    fun letGo() {
        goal = Goal.REST
        targetX = 0f
        targetY = 0f
    }

    fun wait(side: Float) {
        goal = Goal.WAITING
        targetX = side * 0.3f
        targetY = 0.05f
    }

    fun reset() {
        letGo()
        x = 0f
        y = 0f
        lift = 0f
        bend = 0f
        velocityX = 0f
        velocityY = 0f
        bendVelocity = 0f
    }

    fun tick(delta: Float) {
        // Short steps keep the springs stable when frames are slow.
        val steps = max(1, ceil(delta * 120).toInt())
        repeat(steps) { step(delta / steps) }
    }

    private fun step(delta: Float) {
        if (calm && goal == Goal.HELD) {
            x = targetX
            y = targetY
            velocityX = 0f
            velocityY = 0f
        } else {
            val damping = if (calm) 1f else goal.damping
            velocityX += spring(targetX - x, velocityX, goal.stiffness, damping) * delta
            velocityY += spring(targetY - y, velocityY, goal.stiffness, damping) * delta
            x += velocityX * delta
            y += velocityY * delta
        }

        lift += (goal.lift - lift) * min(1f, delta * 14)
        // However fast it is pulled, it is clear of the deck before it reaches the side of the hand.
        lift = max(lift, min(1f, hypot(x, y) * 12))

        val curl = (x / 0.3f).within(1.3f) * 0.65f
        val bendGoal = (if (calm) curl * 0.4f else curl + (velocityX * 0.1f).within(0.25f)) * min(1f, lift)
        bendVelocity += spring(bendGoal - bend, bendVelocity, 22f, if (calm) 1f else 0.45f) * delta
        bend += bendVelocity * delta
    }

    private fun spring(distance: Float, velocity: Float, stiffness: Float, damping: Float) =
        distance * stiffness * stiffness - velocity * 2 * stiffness * damping
}

private fun Float.within(limit: Float) = coerceIn(-limit, limit)
