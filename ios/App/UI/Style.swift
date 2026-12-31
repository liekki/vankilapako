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
