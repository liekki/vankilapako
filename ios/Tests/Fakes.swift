import Foundation
@testable import Vankilapako

private final class BundleMarker {}

func example<T: Decodable>(_ name: String, as type: T.Type = T.self) throws -> T {
    try ApiClient.decoder.decode(T.self, from: exampleData(name))
}

func exampleData(_ name: String) throws -> Data {
    try Data(contentsOf: Bundle(for: BundleMarker.self).url(forResource: name, withExtension: "json")!)
}

final class FakeApi: Api {
    var playersCreated = 0
    var guesses: [Guess] = []
    var todayAnswers: [Result<GameState, ApiError>] = []
    var guessAnswers: [Result<GuessResult, ApiError>] = []

    func createPlayer() async throws -> String {
        playersCreated += 1
        return "new-token"
    }

    func today(token: String) async throws -> GameState { try todayAnswers.removeFirst().get() }

    func guess(_ guess: Guess, token: String) async throws -> GuessResult {
        guesses.append(guess)
        return try guessAnswers.removeFirst().get()
    }
}

final class FakeTokens: TokenStore {
    struct Unreadable: Error {}
    var token: String?
    var unreadable = false

    init(_ token: String?) { self.token = token }
    func load() throws -> String? {
        if unreadable { throw Unreadable() }
        return token
    }
    func save(_ token: String) throws { self.token = token }
    func clear() throws { token = nil }
}

@MainActor
final class FakeStage: Stage {
    var calls: [String] = []
    func setUp(_ state: GameState) { calls.append("setUp") }
    func playIntro() async { calls.append("intro") }
    func skipIntro() {}
    func drag(_ offset: Double, rise: Double) { calls.append("drag") }
    func springBack() { calls.append("springBack") }
    func hang(_ color: CardColor) { calls.append("hang \(color)") }
    func flip(_ card: Card) async { calls.append("flip \(card.rank)") }
    func settle(correct: Bool, state: GameState) async { calls.append("settle \(correct)") }
    func playEnding(_ status: GameStatus) async { calls.append("ending \(status)") }
}
