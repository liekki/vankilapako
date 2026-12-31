import CoreGraphics
import Foundation

/// A small image drawn pixel by pixel.
struct PixelImage {
    let width: Int
    let height: Int
    private(set) var bytes: [UInt8]

    init(width: Int, height: Int, hex: String) {
        self.width = width
        self.height = height
        let color = Self.rgb(hex)
        bytes = (0..<width * height).flatMap { _ in [color.0, color.1, color.2, 255] }
    }

    static func rgb(_ hex: String) -> (UInt8, UInt8, UInt8) {
        let value = Int(hex.dropFirst(), radix: 16) ?? 0
        return (UInt8(value >> 16 & 255), UInt8(value >> 8 & 255), UInt8(value & 255))
    }

    func pixel(_ x: Int, _ y: Int) -> [UInt8] { Array(bytes[(y * width + x) * 4..<(y * width + x) * 4 + 3]) }

    mutating func set(_ x: Int, _ y: Int, _ color: (UInt8, UInt8, UInt8)) {
        let i = (y * width + x) * 4
        (bytes[i], bytes[i + 1], bytes[i + 2]) = color
    }

    /// Draws "#" pixels. A rotated drawing is placed point-symmetrically in the image.
    mutating func draw(_ rows: [String], x: Int, y: Int, hex: String, rotated: Bool = false) {
        let color = Self.rgb(hex)
        for (dy, row) in rows.enumerated() {
            for (dx, character) in row.enumerated() where character == "#" {
                if rotated { set(width - 1 - x - dx, height - 1 - y - dy, color) } else { set(x + dx, y + dy, color) }
            }
        }
    }

    var cgImage: CGImage {
        CGImage(
            width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!,
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue),
            provider: CGDataProvider(data: Data(bytes) as CFData)!,
            decode: nil, shouldInterpolate: false, intent: .defaultIntent
        )!
    }

    static func palette(_ colors: [PaletteColor]) -> PixelImage {
        var image = PixelImage(width: colors.count * VoxelMesh.shades.count, height: 1, hex: "#000000")
        for (i, color) in colors.enumerated() {
            let (r, g, b) = rgb(color.hex)
            for (j, shade) in VoxelMesh.shades.enumerated() {
                let scale = { (value: UInt8) in UInt8(min(255, (Float(value) * shade).rounded())) }
                image.set(i * VoxelMesh.shades.count + j, 0, (scale(r), scale(g), scale(b)))
            }
        }
        return image
    }

    static func cardFace(_ card: Card, art: CardArt) -> PixelImage {
        var image = PixelImage(width: art.width, height: art.height, hex: art.colors["paper"]!)
        let ink = art.colors[card.color.rawValue]!
        let rank = art.ranks[card.rank] ?? []
        let small = art.suitsSmall[card.suit.rawValue]!
        let large = art.suitsLarge[card.suit.rawValue]!
        for rotated in [false, true] {
            image.draw(rank, x: 2, y: 2, hex: ink, rotated: rotated)
            // Beside the rank, so that the large suit has the middle to itself.
            image.draw(small, x: (rank.first?.count ?? 0) + 3, y: 3, hex: ink, rotated: rotated)
        }
        image.draw(large, x: (art.width - 13) / 2, y: (art.height - 12) / 2, hex: ink)
        return image
    }

    static func cardBack(_ art: CardArt) -> PixelImage {
        var image = PixelImage(width: art.width, height: art.height, hex: "#000000")
        for (y, row) in art.back.enumerated() {
            for (x, character) in row.enumerated() { image.set(x, y, rgb(art.backColors[String(character)]!)) }
        }
        return image
    }
}
