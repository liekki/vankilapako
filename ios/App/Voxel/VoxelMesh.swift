import simd

/// Triangles for one voxel part, leaving out faces hidden between voxels.
struct VoxelMesh {
    /// Each palette colour has slightly different shades, so flat areas still look like blocks.
    static let shades: [Float] = [0.92, 0.97, 1.0, 1.05]

    private(set) var positions: [SIMD3<Float>] = []
    private(set) var normals: [SIMD3<Float>] = []
    private(set) var textureCoordinates: [SIMD2<Float>] = []
    private(set) var indices: [UInt32] = []
    var faceCount: Int { indices.count / 6 }

    init(part: VoxelPart, unit: Float, palette: [String: Int]) {
        var voxels: [SIMD3<Int32>: Int] = [:]
        for box in part.boxes {
            let color = palette[box.color] ?? 0
            for x in 0..<box.size[0] {
                for y in 0..<box.size[1] {
                    for z in 0..<box.size[2] {
                        voxels[SIMD3(Int32(box.from[0] + x), Int32(box.from[1] + y), Int32(box.from[2] + z))] = color
                    }
                }
            }
        }
        let columns = Float(palette.count * Self.shades.count)
        for (voxel, color) in voxels {
            let u = (Float(color * Self.shades.count + Self.shade(voxel)) + 0.5) / columns
            for face in Self.faces where voxels[voxel &+ face.normal] == nil {
                let first = UInt32(positions.count)
                for corner in face.corners {
                    positions.append((SIMD3<Float>(voxel) + corner) * unit)
                    normals.append(SIMD3<Float>(face.normal))
                    textureCoordinates.append(SIMD2(u, 0.5))
                }
                indices += [first, first + 1, first + 2, first, first + 2, first + 3]
            }
        }
    }

    private static func shade(_ v: SIMD3<Int32>) -> Int {
        let hash = (v.x &* 73_856_093) ^ (v.y &* 19_349_663) ^ (v.z &* 83_492_791)
        return Int((UInt32(bitPattern: hash) >> 13) & 3)
    }

    /// Corners run anticlockwise seen from outside.
    private static let faces: [(normal: SIMD3<Int32>, corners: [SIMD3<Float>])] = [
        (SIMD3(1, 0, 0), [SIMD3(1, 0, 1), SIMD3(1, 0, 0), SIMD3(1, 1, 0), SIMD3(1, 1, 1)]),
        (SIMD3(-1, 0, 0), [SIMD3(0, 0, 0), SIMD3(0, 0, 1), SIMD3(0, 1, 1), SIMD3(0, 1, 0)]),
        (SIMD3(0, 1, 0), [SIMD3(0, 1, 1), SIMD3(1, 1, 1), SIMD3(1, 1, 0), SIMD3(0, 1, 0)]),
        (SIMD3(0, -1, 0), [SIMD3(0, 0, 0), SIMD3(1, 0, 0), SIMD3(1, 0, 1), SIMD3(0, 0, 1)]),
        (SIMD3(0, 0, 1), [SIMD3(0, 0, 1), SIMD3(1, 0, 1), SIMD3(1, 1, 1), SIMD3(0, 1, 1)]),
        (SIMD3(0, 0, -1), [SIMD3(1, 0, 0), SIMD3(0, 0, 0), SIMD3(0, 1, 0), SIMD3(1, 1, 0)]),
    ]
}
