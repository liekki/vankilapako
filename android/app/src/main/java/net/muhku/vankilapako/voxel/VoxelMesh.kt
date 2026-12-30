package net.muhku.vankilapako.voxel

/** Triangles for one voxel part, leaving out faces hidden between voxels. */
class VoxelMesh(part: VoxelPart, unit: Float, palette: Map<String, Int>) {
    val faceCount: Int
    /** Per corner: x, y, z. */
    val positions: FloatArray
    /** Per corner: u, v. */
    val textureCoordinates: FloatArray
    /** Per face: an index into [NORMALS]. */
    val directions: IntArray

    init {
        val voxels = HashMap<Int, Int>()
        for ((color, from, size) in part.boxes) {
            val index = palette.getValue(color)
            for (x in 0 until size[0]) for (y in 0 until size[1]) for (z in 0 until size[2]) {
                voxels[key(from[0] + x, from[1] + y, from[2] + z)] = index
            }
        }
        val visible = ArrayList<Int>() // voxel key and direction, in turn
        for (voxel in voxels.keys) {
            for ((direction, n) in NORMALS.withIndex()) {
                if (key(x(voxel) + n[0], y(voxel) + n[1], z(voxel) + n[2]) !in voxels) {
                    visible += voxel
                    visible += direction
                }
            }
        }
        faceCount = visible.size / 2
        positions = FloatArray(faceCount * 12)
        textureCoordinates = FloatArray(faceCount * 8)
        directions = IntArray(faceCount) { visible[it * 2 + 1] }
        val columns = palette.size * SHADES.size
        for (face in 0 until faceCount) {
            val voxel = visible[face * 2]
            val (x, y, z) = Triple(x(voxel), y(voxel), z(voxel))
            val u = (voxels.getValue(voxel) * SHADES.size + shade(x, y, z) + 0.5f) / columns
            for ((corner, offset) in CORNERS[directions[face]].withIndex()) {
                val at = face * 12 + corner * 3
                positions[at] = (x + offset[0]) * unit
                positions[at + 1] = (y + offset[1]) * unit
                positions[at + 2] = (z + offset[2]) * unit
                textureCoordinates[face * 8 + corner * 2] = u
                textureCoordinates[face * 8 + corner * 2 + 1] = 0.5f
            }
        }
    }

    companion object {
        /** Each palette colour has slightly different shades, so flat areas still look like blocks. */
        val SHADES = floatArrayOf(0.92f, 0.97f, 1.0f, 1.05f)

        val NORMALS = arrayOf(
            intArrayOf(1, 0, 0), intArrayOf(-1, 0, 0), intArrayOf(0, 1, 0),
            intArrayOf(0, -1, 0), intArrayOf(0, 0, 1), intArrayOf(0, 0, -1),
        )

        /** Corners run anticlockwise seen from outside. */
        private val CORNERS = arrayOf(
            corners("101 100 110 111"), corners("000 001 011 010"), corners("011 111 110 010"),
            corners("000 100 101 001"), corners("001 101 111 011"), corners("100 000 010 110"),
        )

        private fun corners(text: String) =
            text.split(" ").map { corner -> IntArray(3) { corner[it].digitToInt() } }

        private fun shade(x: Int, y: Int, z: Int): Int =
            (((x * 73_856_093) xor (y * 19_349_663) xor (z * 83_492_791)) ushr 13) and 3

        // Three coordinates from -512 to 511 packed into one Int.
        private fun key(x: Int, y: Int, z: Int) = (x + 512) or ((y + 512) shl 10) or ((z + 512) shl 20)
        private fun x(key: Int) = (key and 1023) - 512
        private fun y(key: Int) = ((key shr 10) and 1023) - 512
        private fun z(key: Int) = ((key shr 20) and 1023) - 512
    }
}
