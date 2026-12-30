package net.muhku.vankilapako

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import net.muhku.vankilapako.scene.CardMotion
import net.muhku.vankilapako.scene.CardSheet
import net.muhku.vankilapako.scene.Quat
import net.muhku.vankilapako.scene.Vec3
import net.muhku.vankilapako.voxel.CardSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardMotionTest {
    private val motion = CardMotion()

    private fun run(seconds: Float, each: () -> Unit = {}) = repeat((seconds * 60).toInt()) {
        motion.tick(1 / 60f)
        each()
    }

    @Test fun `follows the finger with a lag`() {
        motion.hold(0.2f, 0f)
        motion.tick(1 / 60f)
        assertTrue(motion.x > 0 && motion.x < 0.1f)
        run(1f)
        assertEquals(0.2f, motion.x, 0.001f)
    }

    @Test fun `lifts before it moves far`() {
        motion.hold(-1f, 0f)
        run(0.5f) { assertTrue(motion.lift >= min(1f, abs(motion.x) * 12)) }
    }

    @Test fun `the leading edge curls`() {
        for (side in listOf(-1f, 1f)) {
            motion.reset()
            motion.hold(side * 0.1f, 0f)
            run(1f)
            val little = motion.bend * side
            motion.hold(side * 0.3f, 0f)
            run(1f)
            assertTrue(little > 0)
            assertTrue(motion.bend * side > little)
            assertEquals(side, motion.side)
        }
    }

    @Test fun `keeps its momentum, then settles`() {
        motion.hold(0.25f, 0.1f)
        run(0.05f)
        val released = motion.x
        motion.letGo()
        motion.tick(1 / 60f)
        assertTrue(motion.x > released)
        run(1.5f)
        assertTrue(motion.isSettled)
    }

    @Test fun `slow frames stay stable`() {
        motion.wait(1f)
        repeat(50) { motion.tick(0.1f) }
        assertEquals(0.3f, motion.x, 0.001f)
        assertFalse(motion.isSettled)
    }

    @Test fun `reduced motion follows exactly, without overshoot`() {
        motion.calm = true
        motion.hold(0.3f, 0f)
        motion.tick(1 / 60f)
        assertEquals(0.3f, motion.x)
        run(1f)
        assertTrue(motion.bend < 0.3f)
        motion.letGo()
        run(1.5f) { assertTrue(motion.x > -0.001f) }
    }

    @Test fun `bending keeps the card's width`() {
        for (bend in listOf(-0.9f, 0f, 0.9f)) {
            val line = CardSheet.curve(0.22f, bend)
            val length = line.zipWithNext { a, b -> hypot(b.x - a.x, b.z - a.z) }.sum()
            assertEquals(0.22f, length, 0.0001f)
            assertEquals(0f, line[CardSheet.COLUMNS / 2].x)
        }
        val (right, left) = CardSheet.curve(0.22f, 0.5f) to CardSheet.curve(0.22f, -0.5f)
        assertTrue(right.last().z > 0.01f)
        assertEquals(right.last().z, left.first().z, 0.0001f)
    }

    @Test fun `the sheet faces outwards`() {
        for (bend in listOf(-0.6f, 0f, 0.6f)) {
            val sheet = CardSheet(CardSize(0.22f, 0.31f, 0.0018f), bend)
            fun place(i: Int) = Vec3(sheet.positions[i * 3], sheet.positions[i * 3 + 1], sheet.positions[i * 3 + 2])
            for (triangle in CardSheet.INDICES.flatMap { it.asList() }.chunked(3)) {
                val (a, b, c) = triangle.map(::place)
                val t = sheet.tangents.copyOfRange(triangle[0] * 4, triangle[0] * 4 + 4)
                assertTrue((b - a).cross(c - a).dot(Quat(t[0], t[1], t[2], t[3]).rotate(Vec3.Z)) > 0)
            }
        }
    }
}
