import Foundation

/// Decides what a released drag means. Distances are fractions of the screen width.
enum SwipeRule {
    static let distance = 0.30
    static let flickDistance = 0.08
    static let flickSpeed = 1.5 // screen widths per second

    static func decide(offset: Double, velocity: Double) -> CardColor? {
        let flicked = abs(offset) >= flickDistance && abs(velocity) >= flickSpeed && (offset > 0) == (velocity > 0)
        guard abs(offset) >= distance || flicked else { return nil }
        return offset < 0 ? .red : .black
    }
}
