package net.muhku.vankilapako.scene

import com.google.android.filament.Texture
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import net.muhku.vankilapako.voxel.CardArt
import net.muhku.vankilapako.voxel.CardSize
import net.muhku.vankilapako.voxel.PixelImage

/** The shape of one card that can bend. The back faces +z and the face -z, as in CardNode. */
class CardSheet(size: CardSize, bend: Float) {
    val positions = FloatArray(VERTICES * 3)
    /** Which way each corner faces, as the rotation that takes +z there. */
    val tangents = FloatArray(VERTICES * 4)
    val uvs = FloatArray(VERTICES * 2)

    class Point(val x: Float, val z: Float, val angle: Float)

    init {
        val line = curve(size.width, bend)
        val half = size.height / 2
        var next = 0
        fun corner(column: Int, y: Float, back: Boolean, facing: Quat, u: Float = 0f) {
            val point = line[column]
            val depth = if (back) size.thickness else 0f
            val i = next++
            positions[i * 3] = point.x - sin(point.angle) * depth
            positions[i * 3 + 1] = y
            positions[i * 3 + 2] = point.z + cos(point.angle) * depth
            tangents[i * 4] = facing.x
            tangents[i * 4 + 1] = facing.y
            tangents[i * 4 + 2] = facing.z
            tangents[i * 4 + 3] = facing.w
            uvs[i * 2] = u
            uvs[i * 2 + 1] = if (y < 0) 0f else 1f
        }
        for (back in listOf(true, false)) for (column in 0..COLUMNS) {
            val facing = Quat.turn((if (back) 0f else HALF_TURN) - line[column].angle, Vec3.Y)
            val along = column.toFloat() / COLUMNS
            for (y in listOf(-half, half)) corner(column, y, back, facing, if (back) along else 1 - along)
        }
        for (y in listOf(half, -half)) {
            val facing = Quat.turn(if (y > 0) -HALF_TURN / 2 else HALF_TURN / 2, Vec3.X)
            for (column in 0..COLUMNS) for (back in listOf(true, false)) corner(column, y, back, facing)
        }
        for (column in listOf(0, COLUMNS)) {
            val facing = Quat.turn((if (column == 0) -HALF_TURN / 2 else HALF_TURN / 2) - line[column].angle, Vec3.Y)
            corner(column, -half, true, facing)
            corner(column, -half, false, facing)
            corner(column, half, false, facing)
            corner(column, half, true, facing)
        }
    }

    companion object {
        const val COLUMNS = 14
        const val VERTICES = 8 * (COLUMNS + 1) + 8
        private const val HALF_TURN = PI.toFloat()

        /** Triangles for the back, the face and the edges. */
        val INDICES: List<IntArray> = run {
            fun quad(a: Int, b: Int, c: Int, d: Int, flipped: Boolean) =
                if (flipped) listOf(d, c, b, d, b, a) else listOf(a, b, c, a, c, d)
            fun strip(surface: Int, flipped: Boolean) = (0 until COLUMNS).flatMap { column ->
                val i = surface * 2 * (COLUMNS + 1) + column * 2
                quad(i, i + 2, i + 3, i + 1, flipped)
            }
            val ends = 8 * (COLUMNS + 1)
            val edges = strip(2, false) + strip(3, true) +
                quad(ends, ends + 1, ends + 2, ends + 3, true) + quad(ends + 4, ends + 5, ends + 6, ends + 7, false)
            listOf(strip(0, false), strip(1, true), edges).map { it.toIntArray() }
        }

        /** The sheet's middle line: where each column is, and its slope. The middle column stays at the origin. */
        fun curve(width: Float, bend: Float): List<Point> {
            val step = width / COLUMNS
            // Flat at the trailing edge, and steeper towards the leading one.
            fun angle(column: Float): Float {
                val along = column / COLUMNS
                val fromTrailing = if (bend < 0) 1 - along else along
                return bend * fromTrailing * fromTrailing
            }
            val line = mutableListOf(Point(0f, 0f, angle(0f)))
            for (column in 1..COLUMNS) {
                val slope = angle(column - 0.5f)
                val last = line.last()
                line += Point(last.x + cos(slope) * step, last.z + sin(slope) * step, angle(column.toFloat()))
            }
            val middle = line[COLUMNS / 2]
            return line.map { Point(it.x - middle.x, it.z - middle.z, it.angle) }
        }
    }
}

/** The card the player holds. Unlike CardNode it is always a single card. */
class FlexibleCard(private val renderer: Renderer, private val size: CardSize, art: CardArt, backTexture: Texture) {
    private val paper = renderer.texture(PixelImage(1, 1, art.colors.getValue("edge")))
    private val faceMaterial = renderer.litMaterial(paper)
    private val sheet = renderer.sheet(
        CardSheet(size, 0f), Vec3(size.width, size.height, size.width),
        listOf(renderer.litMaterial(backTexture), faceMaterial, renderer.litMaterial(paper)),
    )
    val root = sheet.node

    var bend = 0f
        set(value) {
            if (value == field) return
            field = value
            sheet.update(CardSheet(size, value))
        }

    fun setFace(texture: Texture?) = renderer.setTexture(faceMaterial, texture ?: paper)
}
