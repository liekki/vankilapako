package net.muhku.vankilapako.scene

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    constructor(values: List<Float>) : this(values[0], values[1], values[2])

    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length get() = sqrt(dot(this))
    fun normalized() = this * (1 / length)

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val X = Vec3(1f, 0f, 0f)
        val Y = Vec3(0f, 1f, 0f)
        val Z = Vec3(0f, 0f, 1f)
        fun mix(a: Vec3, b: Vec3, t: Float) = a + (b - a) * t
    }
}

data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(o: Quat) = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    )

    fun rotate(v: Vec3): Vec3 {
        val axis = Vec3(x, y, z)
        val t = axis.cross(v) * 2f
        return v + t * w + axis.cross(t)
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        /** The angle is in radians. */
        fun turn(angle: Float, axis: Vec3): Quat {
            val s = sin(angle / 2)
            return Quat(axis.x * s, axis.y * s, axis.z * s, cos(angle / 2))
        }

        fun between(from: Vec3, to: Vec3): Quat =
            turn(acos(from.dot(to).coerceIn(-1f, 1f)), from.cross(to).normalized())

        fun slerp(a: Quat, b: Quat, t: Float): Quat {
            val dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            val sign = if (dot < 0) -1f else 1f
            val angle = acos((dot * sign).coerceAtMost(1f))
            val (p, q) = if (angle < 0.001f) {
                (1 - t) to t * sign
            } else {
                sin((1 - t) * angle) / sin(angle) to sin(t * angle) / sin(angle) * sign
            }
            return Quat(a.x * p + b.x * q, a.y * p + b.y * q, a.z * p + b.z * q, a.w * p + b.w * q)
        }
    }
}

data class Pose(val position: Vec3 = Vec3.ZERO, val rotation: Quat = Quat.IDENTITY) {
    companion object {
        fun mix(a: Pose, b: Pose, t: Float) =
            Pose(Vec3.mix(a.position, b.position, t), Quat.slerp(a.rotation, b.rotation, t.coerceIn(0f, 1f)))
    }
}

/** Something placed in the scene, relative to its parent. */
class Node(val entity: Int? = null) {
    var pose = Pose()
    var scale = Vec3(1f, 1f, 1f)
    var enabled = true
    val children = mutableListOf<Node>()

    fun add(child: Node) = child.also { children += it }

    /** Column-major, as Filament expects. */
    fun matrix(parent: FloatArray?): FloatArray {
        val (x, y, z) = Triple(pose.rotation.rotate(Vec3.X * scale.x), pose.rotation.rotate(Vec3.Y * scale.y), pose.rotation.rotate(Vec3.Z * scale.z))
        val p = pose.position
        val local = floatArrayOf(x.x, x.y, x.z, 0f, y.x, y.y, y.z, 0f, z.x, z.y, z.z, 0f, p.x, p.y, p.z, 1f)
        if (parent == null) return local
        return FloatArray(16) { i ->
            val (column, row) = i / 4 to i % 4
            (0..3).sumOf { k -> (parent[k * 4 + row] * local[column * 4 + k]).toDouble() }.toFloat()
        }
    }
}
