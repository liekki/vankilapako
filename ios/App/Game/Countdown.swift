import Foundation

/// Counts down to the next deck using the server's clock, in case the phone's is wrong.
struct Countdown: Equatable {
    private let localEnd: Date

    init(state: GameState, receivedAt: Date) {
        localEnd = receivedAt.addingTimeInterval(state.nextDeckAt.timeIntervalSince(state.serverTime))
    }

    func remaining(at now: Date) -> TimeInterval { max(0, localEnd.timeIntervalSince(now)) }

    func text(at now: Date) -> String {
        let seconds = Int(remaining(at: now).rounded(.up))
        return String(format: "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    }
}
