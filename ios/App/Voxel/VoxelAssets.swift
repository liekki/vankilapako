import Foundation
import simd

typealias Triple = [Float]
extension SIMD3 where Scalar == Float {
    init(_ values: Triple) { self.init(values[0], values[1], values[2]) }
}

struct PaletteColor: Decodable { let name: String; let hex: String }

struct VoxelBox: Decodable { let color: String; let from: [Int]; let size: [Int] }

struct VoxelPart: Decodable {
    let name: String
    let pivot: Triple
    let boxes: [VoxelBox]
    let parent: String?
    let glow: Bool?
    let hidden: Bool?
}

struct VoxelModel: Decodable { let unit: Float; let parts: [VoxelPart] }

struct CardArt: Decodable {
    let width: Int
    let height: Int
    let colors: [String: String]
    let backColors: [String: String]
    let ranks: [String: [String]]
    let suitsSmall: [String: [String]]
    let suitsLarge: [String: [String]]
    let back: [String]
}

struct SceneLayout: Decodable {
    struct Camera: Decodable { let position: Triple; let target: Triple }
    struct Hand: Decodable { let position: Triple; let tilt: Float; let revealTilt: Float; let wrist: Triple }
    struct CardSize: Decodable { let width: Float; let height: Float; let thickness: Float }
    let fieldOfView: Float
    let cameras: [String: Camera]
    let placements: [String: Triple]
    let elbow: Triple
    let hand: Hand
    let discard: Triple
    let card: CardSize
    /// By streak, from 0 to the goal. See shared/tools/build-assets.mjs for what each value means.
    let excitement: [ExcitementLevel]
}

struct ExcitementLevel: Decodable {
    let creep: Float
    let sparks: Int
    let sway: Float
    let dim: Float
    let embers: Int
    let tremble: Float
    let glow: Float
    let pulse: Float
    let lightning: Float
    let near: Bool
    let suspense: Float
}

/// The files in shared/assets, which both apps use.
struct VoxelAssets {
    let palette: [PaletteColor]
    let models: [String: VoxelModel]
    let cards: CardArt
    let layout: SceneLayout

    init(bundle: Bundle = .main) throws {
        palette = try Self.load("palette", bundle)
        models = try Self.load("models", bundle)
        cards = try Self.load("cards", bundle)
        layout = try Self.load("scene", bundle)
    }

    static func load<T: Decodable>(_ name: String, _ bundle: Bundle) throws -> T {
        guard let url = bundle.url(forResource: name, withExtension: "json") else {
            throw CocoaError(.fileNoSuchFile)
        }
        return try JSONDecoder().decode(T.self, from: Data(contentsOf: url))
    }
}
