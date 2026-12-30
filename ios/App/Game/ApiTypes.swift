import Foundation

enum CardColor: String, Codable { case red, black }
enum GameStatus: String, Codable { case playing, escaped, out }
enum Suit: String, Codable { case hearts, diamonds, spades, clubs }

struct Card: Codable, Equatable {
    let rank: String
    let suit: Suit

    var color: CardColor { suit == .hearts || suit == .diamonds ? .red : .black }
}

struct GameState: Codable, Equatable {
    let date: String
    let status: GameStatus
    let streak: Int
    let goal: Int
    let cardsLeft: Int
    let nextIndex: Int
    let lastCard: Card?
    let escapes: Int
    let serverTime: Date
    let nextDeckAt: Date
}

struct Guess: Codable, Equatable {
    let date: String
    let index: Int
    let color: CardColor
}

struct GuessResult: Codable, Equatable {
    let card: Card
    let correct: Bool
    let state: GameState
}

enum ConflictReason: String, Codable {
    case newDay = "new_day"
    case dayOver = "day_over"
    case outOfSync = "out_of_sync"
}

struct Conflict: Codable, Equatable {
    let error: ConflictReason
    let state: GameState
}

enum ApiError: Error, Equatable {
    case conflict(Conflict)
    case unauthorized
    /// No answer, or one that is worth asking for again.
    case unavailable
}
