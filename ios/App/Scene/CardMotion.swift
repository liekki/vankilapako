import simd

/// How the top card moves while the player holds it: it follows the finger on a spring, lifts off the deck,
/// and its leading edge curls towards the player. Distances are fractions of the screen width.
/// Android's CardMotion.kt uses the same numbers.
struct CardMotion {
    enum Goal { case rest, held, waiting }

    /// With reduced motion, the card follows the finger exactly and hardly bends.
    var calm = false
    private(set) var goal = Goal.rest
    /// From its place on the deck: right and up.
    private(set) var position = SIMD2<Float>.zero
    private(set) var velocity = SIMD2<Float>.zero
    /// 0 on the deck, 1 clear of it, more while waiting for the answer.
    private(set) var lift: Float = 0
    /// How far the leading edge curls, in radians. Positive when the right edge curls.
    private(set) var bend: Float = 0
    private var bendVelocity: Float = 0
    private var target = SIMD2<Float>.zero

    /// The side the card is turned over: 1 = the right edge comes first, -1 = the left.
    var side: Float { (goal == .rest ? position.x : target.x) < 0 ? -1 : 1 }
    /// Turns the card clockwise.
    var lean: Float { position.x * 0.6 + (calm ? 0 : clamp(velocity.x * 0.06, 0.15)) }
    var isSettled: Bool {
        goal == .rest && length(position) < 0.002 && length(velocity) < 0.02 && lift < 0.02 && abs(bend) < 0.02
    }

    mutating func hold(x: Float, y: Float) {
        goal = .held
        // Up and down it only gives a little, so it stays clear of the fingers.
        target = [x, clamp(y * 0.35, 0.05)]
    }

    mutating func letGo() {
        goal = .rest
        target = .zero
    }

    mutating func wait(side: Float) {
        goal = .waiting
        target = [side * 0.3, 0.05]
    }

    mutating func reset() { self = CardMotion(calm: calm) }

    mutating func tick(_ delta: Float) {
        // Short steps keep the springs stable when frames are slow.
        let steps = max(1, Int((delta * 120).rounded(.up)))
        for _ in 0..<steps { step(delta / Float(steps)) }
    }

    private mutating func step(_ delta: Float) {
        let (stiffness, damping): (Float, Float) = switch goal {
        case .held: (32, 0.8)
        case .waiting: (18, 0.7)
        case .rest: (15, 0.6)
        }
        if calm, goal == .held {
            position = target
            velocity = .zero
        } else {
            let pull = (target - position) * (stiffness * stiffness)
            let drag = velocity * (2 * stiffness * (calm ? 1 : damping))
            velocity += (pull - drag) * delta
            position += velocity * delta
        }

        let liftGoal: Float = switch goal {
        case .held: 1
        case .waiting: 1.6
        case .rest: 0
        }
        lift += (liftGoal - lift) * min(1, delta * 14)
        // However fast it is pulled, it is clear of the deck before it reaches the side of the hand.
        lift = max(lift, min(1, length(position) * 12))

        let curl = clamp(position.x / 0.3, 1.3) * 0.65
        let bendGoal = (calm ? curl * 0.4 : curl + clamp(velocity.x * 0.1, 0.25)) * min(1, lift)
        let bendStiffness: Float = 22
        let bendDrag = bendVelocity * (2 * bendStiffness * (calm ? 1 : 0.45))
        bendVelocity += ((bendGoal - bend) * bendStiffness * bendStiffness - bendDrag) * delta
        bend += bendVelocity * delta
    }
}

private func clamp(_ value: Float, _ limit: Float) -> Float { min(limit, max(-limit, value)) }
