import RealityKit
import UIKit

/// Turns voxel models and pixel images into RealityKit entities.
@MainActor
struct VoxelEntities {
    let assets: VoxelAssets
    private let paletteIndex: [String: Int]
    private let lit: PhysicallyBasedMaterial
    private let glowing: UnlitMaterial

    init(assets: VoxelAssets) throws {
        self.assets = assets
        paletteIndex = Dictionary(uniqueKeysWithValues: assets.palette.enumerated().map { ($1.name, $0) })
        let texture = try Self.texture(.palette(assets.palette))
        lit = Self.litMaterial(texture)
        var glowing = UnlitMaterial()
        glowing.color = .init(texture: texture)
        self.glowing = glowing
    }

    /// Entities by part name. Parts without a parent are children of `root`.
    func model(_ name: String) throws -> (root: Entity, parts: [String: Entity]) {
        let model = assets.models[name]!
        let root = Entity()
        var parts: [String: Entity] = [:]
        for part in model.parts {
            let mesh = VoxelMesh(part: part, unit: model.unit, palette: paletteIndex)
            var descriptor = MeshDescriptor(name: part.name)
            descriptor.positions = .init(mesh.positions)
            descriptor.normals = .init(mesh.normals)
            descriptor.textureCoordinates = .init(mesh.textureCoordinates)
            descriptor.primitives = .triangles(mesh.indices)
            let material: any RealityKit.Material = part.glow == true ? glowing : lit
            let entity = ModelEntity(mesh: try .generate(from: [descriptor]), materials: [material])
            entity.position = SIMD3(part.pivot) * model.unit
            entity.isEnabled = part.hidden != true
            (part.parent.flatMap { parts[$0] } ?? root).addChild(entity)
            parts[part.name] = entity
        }
        return (root, parts)
    }

    static func texture(_ image: PixelImage) throws -> MaterialParameters.Texture {
        let resource = try TextureResource(image: image.cgImage, options: .init(semantic: .color, mipmapsMode: .none))
        let sampler = MTLSamplerDescriptor()
        sampler.minFilter = .nearest
        sampler.magFilter = .nearest
        return .init(resource, sampler: .init(sampler))
    }

    static func litMaterial(_ texture: MaterialParameters.Texture) -> PhysicallyBasedMaterial {
        var material = PhysicallyBasedMaterial()
        material.baseColor = .init(texture: texture)
        material.roughness = 1.0
        material.metallic = 0.0
        material.specular = 0.0
        return material
    }

    /// The edges of a card, and its face until it is known.
    static func paper(_ art: CardArt) throws -> PhysicallyBasedMaterial {
        litMaterial(try texture(PixelImage(width: 1, height: 1, hex: art.colors["edge"]!)))
    }
}

/// A stack of cards. The back faces +z and the face, once known, faces -z.
@MainActor
final class CardEntity {
    let root = Entity()
    private let size: SceneLayout.CardSize
    private let edges: ModelEntity
    private let back: ModelEntity
    private let face: ModelEntity
    private let paper: PhysicallyBasedMaterial

    init(size: SceneLayout.CardSize, art: CardArt, back backTexture: MaterialParameters.Texture) throws {
        self.size = size
        paper = try VoxelEntities.paper(art)
        edges = ModelEntity(mesh: .generateBox(width: size.width, height: size.height, depth: 1), materials: [paper])
        back = ModelEntity(mesh: .generatePlane(width: size.width, height: size.height), materials: [VoxelEntities.litMaterial(backTexture)])
        face = ModelEntity(mesh: .generatePlane(width: size.width, height: size.height), materials: [paper])
        face.orientation = simd_quatf(angle: .pi, axis: [0, 1, 0])
        root.addChild(edges)
        root.addChild(back)
        root.addChild(face)
        setCount(1)
    }

    /// Stacks grow from z = 0 towards +z.
    func setCount(_ count: Int) {
        root.isEnabled = count > 0
        let depth = Float(max(count, 1)) * size.thickness
        edges.scale.z = depth
        edges.position.z = depth / 2
        back.position.z = depth + 0.0004
        face.position.z = -0.0004
    }

    func setFace(_ texture: MaterialParameters.Texture?) {
        face.model?.materials = [texture.map(VoxelEntities.litMaterial) ?? paper]
    }
}
