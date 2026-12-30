import RealityKit
import simd

/// The shape of one card that can bend. The back faces +z and the face -z, as in CardEntity.
struct CardSheet {
    struct Vertex {
        var x, y, z: Float
        var normalX, normalY, normalZ: Float
        var u, v: Float
    }

    static let columns = 14
    static let vertexCount = 8 * (columns + 1) + 8
    /// Triangles for the back, the face and the edges.
    static let indices: [[UInt32]] = {
        func quad(_ corners: [Int], flipped: Bool = false) -> [UInt32] {
            let c = (flipped ? corners.reversed() : corners).map(UInt32.init)
            return [c[0], c[1], c[2], c[0], c[2], c[3]]
        }
        func strip(_ surface: Int, flipped: Bool) -> [UInt32] {
            (0..<columns).flatMap { column in
                let i = surface * 2 * (columns + 1) + column * 2
                return quad([i, i + 2, i + 3, i + 1], flipped: flipped)
            }
        }
        let ends = 8 * (columns + 1)
        return [
            strip(0, flipped: false), strip(1, flipped: true),
            strip(2, flipped: false) + strip(3, flipped: true)
                + quad([ends, ends + 1, ends + 2, ends + 3], flipped: true)
                + quad([ends + 4, ends + 5, ends + 6, ends + 7]),
        ]
    }()

    /// The sheet's middle line: where each column is, and its slope. The middle column stays at the origin.
    static func curve(width: Float, bend: Float) -> [(x: Float, z: Float, angle: Float)] {
        let step = width / Float(columns)
        // Flat at the trailing edge, and steeper towards the leading one.
        func angle(_ column: Float) -> Float {
            let along = column / Float(columns)
            let fromTrailing = bend < 0 ? 1 - along : along
            return bend * fromTrailing * fromTrailing
        }
        var line = [(x: Float(0), z: Float(0), angle: angle(0))]
        for column in 1...columns {
            let slope = angle(Float(column) - 0.5)
            let last = line[column - 1]
            line.append((last.x + cos(slope) * step, last.z + sin(slope) * step, angle(Float(column))))
        }
        let middle = line[columns / 2]
        return line.map { ($0.x - middle.x, $0.z - middle.z, $0.angle) }
    }

    static func vertices(size: SceneLayout.CardSize, bend: Float) -> [Vertex] {
        let line = curve(width: size.width, bend: bend)
        let half = size.height / 2
        func vertex(_ column: Int, _ y: Float, back: Bool, _ normal: SIMD3<Float>, u: Float = 0) -> Vertex {
            let (x, z, angle) = line[column]
            let depth = back ? size.thickness : 0
            return Vertex(
                x: x - sin(angle) * depth, y: y, z: z + cos(angle) * depth,
                normalX: normal.x, normalY: normal.y, normalZ: normal.z, u: u, v: y < 0 ? 0 : 1
            )
        }
        var vertices: [Vertex] = []
        vertices.reserveCapacity(vertexCount)
        for back in [true, false] {
            for column in 0...columns {
                let angle = line[column].angle
                let normal = SIMD3(-sin(angle), 0, cos(angle)) * (back ? 1 : -1)
                let along = Float(column) / Float(columns)
                for y in [-half, half] { vertices.append(vertex(column, y, back: back, normal, u: back ? along : 1 - along)) }
            }
        }
        for y in [half, -half] {
            for column in 0...columns {
                for back in [true, false] { vertices.append(vertex(column, y, back: back, [0, y < 0 ? -1 : 1, 0])) }
            }
        }
        for column in [0, columns] {
            let angle = line[column].angle
            let normal = SIMD3(cos(angle), 0, sin(angle)) * (column == 0 ? -1 : 1)
            for (y, back) in [(-half, true), (-half, false), (half, false), (half, true)] {
                vertices.append(vertex(column, y, back: back, normal))
            }
        }
        return vertices
    }
}

/// The card the player holds. Unlike CardEntity it is always a single card.
@MainActor
final class FlexibleCard {
    let root: ModelEntity
    var bend: Float = 0 {
        didSet { if bend != oldValue { shape() } }
    }
    private let size: SceneLayout.CardSize
    private let mesh: LowLevelMesh
    private let paper: PhysicallyBasedMaterial

    init(size: SceneLayout.CardSize, art: CardArt, back: MaterialParameters.Texture) throws {
        self.size = size
        paper = try VoxelEntities.paper(art)
        let indices = CardSheet.indices
        var descriptor = LowLevelMesh.Descriptor()
        descriptor.vertexCapacity = CardSheet.vertexCount
        descriptor.indexCapacity = indices.joined().count
        descriptor.vertexAttributes = [
            .init(semantic: .position, format: .float3, offset: 0),
            .init(semantic: .normal, format: .float3, offset: 12),
            .init(semantic: .uv0, format: .float2, offset: 24),
        ]
        descriptor.vertexLayouts = [.init(bufferIndex: 0, bufferStride: MemoryLayout<CardSheet.Vertex>.stride)]
        mesh = try LowLevelMesh(descriptor: descriptor)
        mesh.withUnsafeMutableIndices { $0.copyBytes(from: indices.flatMap { $0 }.withUnsafeBytes(Array.init)) }
        // Large enough for any bend.
        let reach = SIMD3(size.width, size.height, size.width)
        var start = 0
        for (material, triangles) in indices.enumerated() {
            mesh.parts.append(.init(
                indexOffset: start * MemoryLayout<UInt32>.stride, indexCount: triangles.count, topology: .triangle,
                materialIndex: material, bounds: BoundingBox(min: -reach, max: reach)
            ))
            start += triangles.count
        }
        root = ModelEntity(mesh: try MeshResource(from: mesh), materials: [VoxelEntities.litMaterial(back), paper, paper])
        shape()
    }

    func setFace(_ texture: MaterialParameters.Texture?) {
        root.model?.materials[1] = texture.map(VoxelEntities.litMaterial) ?? paper
    }

    private func shape() {
        let vertices = CardSheet.vertices(size: size, bend: bend)
        mesh.withUnsafeMutableBytes(bufferIndex: 0) { buffer in
            vertices.withUnsafeBytes { buffer.copyMemory(from: $0) }
        }
    }
}
