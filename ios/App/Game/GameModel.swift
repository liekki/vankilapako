import Foundation
import Observation

/// What the game asks of the 3D scene. Async calls return when the animation is done.
@MainActor
protocol Stage: AnyObject {
    /// Puts everything in place for the state, without animating.
    func setUp(_ state: GameState)
    func playIntro() async
    func skipIntro()
    /// Moves the card with the finger, right and up. Distances are fractions of the screen width.
    func drag(_ offset: Double, rise: Double)
    func springBack()
    func hang(_ color: CardColor)
    func flip(_ card: Card) async
    func settle(correct: Bool, state: GameState) async
    func playEnding(_ status: GameStatus) async
}

@MainActor
@Observable
final class GameModel {
    enum Phase: Equatable {
        case loading, loadFailed, intro, ready
        case waiting(Guess)
        case retry(Guess)
        case revealing
        case finished
    }

    enum Message: Equatable { case correct, wrong, newDay }

    private(set) var phase = Phase.loading
    private(set) var state: GameState?
    private(set) var countdown: Countdown?
    private(set) var message: Message?
    private(set) var dragOffset = 0.0

    @ObservationIgnored private let api: Api
    @ObservationIgnored private let tokens: TokenStore
    @ObservationIgnored private let stage: Stage
    @ObservationIgnored private let now: () -> Date
    /// Called with whether the guess was right, at the moment the card is shown.
    @ObservationIgnored var onResult: (GuessResult) -> Void = { _ in }

    init(api: Api, tokens: TokenStore, stage: Stage, now: @escaping () -> Date = Date.init) {
        self.api = api
        self.tokens = tokens
        self.stage = stage
        self.now = now
    }

    func load() async {
        phase = .loading
        do {
            await begin(try await fetchToday(), message: nil)
        } catch {
            phase = .loadFailed
        }
    }

    /// Checks for changes when the app comes back or a new deck is due.
    func refresh() async {
        guard phase == .ready || phase == .finished else {
            if phase == .loadFailed { await load() }
            return
        }
        let before = (phase, state)
        guard let latest = try? await fetchToday(), before == (phase, state), let current = state else { return }
        if latest.date != current.date {
            await begin(latest, message: .newDay)
        } else if latest.nextIndex != current.nextIndex {
            await begin(latest, message: nil)
        } else {
            accept(latest)
        }
    }

    func skipIntro() {
        if phase == .intro { stage.skipIntro() }
    }

    func drag(_ offset: Double, rise: Double = 0) {
        guard phase == .ready else { return }
        dragOffset = offset
        message = nil
        stage.drag(offset, rise: rise)
    }

    func release(offset: Double, velocity: Double) async {
        guard phase == .ready else { return }
        if let color = SwipeRule.decide(offset: offset, velocity: velocity) {
            await choose(color)
        } else {
            cancelDrag()
        }
    }

    /// The drag ended without a choice, or something interrupted it.
    func cancelDrag() {
        guard phase == .ready else { return }
        dragOffset = 0
        stage.springBack()
    }

    func choose(_ color: CardColor) async {
        guard phase == .ready, let state else { return }
        await send(Guess(date: state.date, index: state.nextIndex, color: color))
    }

    /// Sends the same guess again: the server may already have played it.
    func retry() async {
        switch phase {
        case .loadFailed: await load()
        case .retry(let guess): await send(guess)
        default: break
        }
    }

    #if DEBUG
    /// Not during a guess or an animation, which would carry on into the new game.
    var canReset: Bool {
        switch phase {
        case .ready, .finished, .retry, .loadFailed: true
        default: false
        }
    }

    /// Starts over as a new player, who gets a new deck.
    func reset() async {
        guard canReset else { return }
        do {
            try tokens.clear()
            await load()
        } catch {
            phase = .loadFailed
        }
    }
    #endif

    private func send(_ guess: Guess) async {
        phase = .waiting(guess)
        message = nil
        dragOffset = 0
        stage.hang(guess.color)
        do {
            guard let token = try tokens.load() else { throw ApiError.unauthorized }
            await reveal(try await api.guess(guess, token: token))
        } catch ApiError.conflict(let conflict) {
            await begin(conflict.state, message: conflict.error == .newDay ? .newDay : nil)
        } catch ApiError.unauthorized {
            await load()
        } catch {
            stage.springBack()
            phase = .retry(guess)
        }
    }

    private func reveal(_ result: GuessResult) async {
        phase = .revealing
        await stage.flip(result.card)
        accept(result.state)
        message = result.correct ? .correct : .wrong
        onResult(result)
        await stage.settle(correct: result.correct, state: result.state)
        if result.state.status == .playing {
            phase = .ready
        } else {
            message = nil
            await stage.playEnding(result.state.status)
            phase = .finished
        }
    }

    private func begin(_ newState: GameState, message: Message?) async {
        accept(newState)
        self.message = message
        dragOffset = 0
        stage.setUp(newState)
        if newState.status == .playing {
            phase = .intro
            await stage.playIntro()
            phase = .ready
        } else {
            phase = .finished
        }
    }

    private func accept(_ newState: GameState) {
        state = newState
        countdown = Countdown(state: newState, receivedAt: now())
    }

    private func fetchToday() async throws -> GameState {
        if let token = try tokens.load() {
            do {
                return try await api.today(token: token)
            } catch ApiError.unauthorized {
                try tokens.clear() // The server doesn't know this player, so start as a new one.
            }
        }
        let token = try await api.createPlayer()
        try tokens.save(token)
        return try await api.today(token: token)
    }
}
