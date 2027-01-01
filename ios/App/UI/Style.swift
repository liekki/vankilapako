import SwiftUI

/// A flat panel with a hard shadow, like a block.
struct Block: View {
    let color: Color
    var lit = false

    var body: some View {
        Rectangle().fill(color)
            .overlay(Rectangle().strokeBorder(lit ? Color.gold : Color.paper.opacity(0.25), lineWidth: lit ? 4 : 2))
            .background(Rectangle().fill(.black.opacity(0.6)).offset(x: 4, y: 4))
    }
}

struct BlockButton: ButtonStyle {
    let color: Color
    var lit = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.pixel(26))
            .lineLimit(1).minimumScaleFactor(0.6)
            .padding(.horizontal, 12)
            .frame(minHeight: 58)
            .background(Block(color: color, lit: lit || configuration.isPressed))
            .offset(y: configuration.isPressed ? 3 : 0)
    }
}

/// Drawn in pixels, as the font has no gear.
struct Gear: Shape {
    private static let rows = [
        "...###...",
        ".#.###.#.",
        "..#####..",
        "###...###",
        "###...###",
        "###...###",
        "..#####..",
        ".#.###.#.",
        "...###...",
    ]

    func path(in rect: CGRect) -> Path {
        let pixel = rect.width / CGFloat(Self.rows.count)
        return Path { path in
            for (y, row) in Self.rows.enumerated() {
                for (x, c) in row.enumerated() where c == "#" {
                    // A little overlap hides the seams between pixels.
                    path.addRect(CGRect(x: rect.minX + CGFloat(x) * pixel, y: rect.minY + CGFloat(y) * pixel, width: pixel + 0.3, height: pixel + 0.3))
                }
            }
        }
    }
}

extension Font {
    static func pixel(_ size: CGFloat) -> Font {
        .custom("Jersey 10", size: size, relativeTo: .body)
    }
}

extension Color {
    static let paper = Color(red: 0.97, green: 0.94, blue: 0.86)
    static let night = Color(red: 0.09, green: 0.09, blue: 0.14).opacity(0.88)
    static let gold = Color(red: 0.94, green: 0.73, blue: 0.23)
    static let steel = Color(red: 0.32, green: 0.36, blue: 0.43)
    static let correct = Color(red: 0.20, green: 0.48, blue: 0.25)
    static let cardRed = Color(red: 0.75, green: 0.15, blue: 0.20)
    static let caught = Color(red: 1, green: 0.54, blue: 0.50)
    static let cardBlack = Color(red: 0.12, green: 0.12, blue: 0.16)
}
