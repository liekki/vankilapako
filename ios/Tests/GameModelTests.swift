import XCTest
@testable import Vankilapako

@MainActor
final class GameModelTests: XCTestCase {
    private let api = FakeApi()
    private let tokens = FakeTokens("token")
    private let stage = FakeStage()
    private lazy var model = GameModel(api: api, tokens: tokens, stage: stage)

    private func startGame() async throws {
        api.todayAnswers.append(.success(try example("today-new")))
        await model.load()
        XCTAssertEqual(model.phase, .ready)
        stage.calls = []
    }

    func testFirstLaunchCreatesAPlayerAndPlaysTheIntro() async throws {
        tokens.token = nil
        try await startGame()
        XCTAssertEqual(api.playersCreated, 1)
        XCTAssertEqual(tokens.token, "new-token")
        XCTAssertEqual(model.state?.cardsLeft, 52)
    }

    func testCorrectGuess() async throws {
        try await startGame()
        api.guessAnswers = [.success(try example("guess-correct"))]
        await model.choose(.red)
        XCTAssertEqual(api.guesses, [Guess(date: "2026-12-30", index: 0, color: .red)])
        XCTAssertEqual(stage.calls, ["hang red", "flip Q", "settle true"])
        XCTAssertEqual(model.message, .correct)
        XCTAssertEqual(model.state?.streak, 1)
        XCTAssertEqual(model.phase, .ready)
    }

    func testWrongGuess() async throws {
        try await startGame()
        api.guessAnswers = [.success(try example("guess-wrong"))]
        await model.choose(.red)
        XCTAssertEqual(model.message, .wrong)
        XCTAssertEqual(model.state?.streak, 0)
    }

    func testEscapeEndsTheDay() async throws {
        try await startGame()
        api.guessAnswers = [.success(try example("guess-escaped"))]
        await model.choose(.red)
        XCTAssertEqual(stage.calls.last, "ending escaped")
        XCTAssertEqual(model.phase, .finished)
        XCTAssertEqual(model.state?.escapes, 1)
        await model.choose(.red)
        XCTAssertEqual(api.guesses.count, 1)
    }

    func testRetrySendsTheIdenticalGuess() async throws {
        try await startGame()
        api.guessAnswers = [.failure(.unavailable), .success(try example("guess-correct"))]
        await model.choose(.black)
        XCTAssertEqual(stage.calls, ["hang black", "springBack"])
        XCTAssertEqual(model.phase, .retry(api.guesses[0]))
        await model.choose(.red)
        await model.refresh()
        XCTAssertEqual(api.guesses.count, 1, "The guess can't be changed while its result is unknown")
        await model.retry()
        XCTAssertEqual(api.guesses.count, 2)
        XCTAssertEqual(api.guesses[0], api.guesses[1])
        XCTAssertEqual(model.phase, .ready)
    }

    func testNewDayConflictStartsTheNewDeck() async throws {
        try await startGame()
        api.guessAnswers = [.failure(.conflict(try example("error-new-day")))]
        await model.choose(.red)
        XCTAssertEqual(model.message, .newDay)
        XCTAssertEqual(stage.calls, ["hang red", "setUp", "intro"])
        XCTAssertEqual(model.phase, .ready)
    }

    func testDayOverConflictShowsTheEnding() async throws {
        try await startGame()
        api.guessAnswers = [.failure(.conflict(try example("error-day-over")))]
        await model.choose(.red)
        XCTAssertEqual(model.phase, .finished)
    }

    func testUnknownPlayerIsReplaced() async throws {
        api.todayAnswers = [.failure(.unauthorized), .success(try example("today-new"))]
        await model.load()
        XCTAssertEqual(api.playersCreated, 1)
        XCTAssertEqual(tokens.token, "new-token")
        XCTAssertEqual(model.phase, .ready)
    }

    func testUnreadableTokenNeverReplacesThePlayer() async throws {
        tokens.unreadable = true
        await model.load()
        XCTAssertEqual(model.phase, .loadFailed)
        XCTAssertEqual(api.playersCreated, 0)
    }

    func testLoadingCanBeRetried() async throws {
        api.todayAnswers = [.failure(.unavailable), .success(try example("today-playing"))]
        await model.load()
        XCTAssertEqual(model.phase, .loadFailed)
        await model.retry()
        XCTAssertEqual(model.phase, .ready)
    }

    func testFinishedDaySkipsTheIntro() async throws {
        api.todayAnswers = [.success(try example("today-out"))]
        await model.load()
        XCTAssertEqual(model.phase, .finished)
        XCTAssertEqual(stage.calls, ["setUp"])
    }

    func testRefreshPicksUpProgressButLeavesAnUnchangedGameAlone() async throws {
        try await startGame()
        api.todayAnswers = [.success(try example("today-new")), .success(try example("today-playing"))]
        await model.refresh()
        XCTAssertEqual(stage.calls, [])
        await model.refresh()
        XCTAssertEqual(stage.calls, ["setUp", "intro"])
    }

    func testShortDragSpringsBack() async throws {
        try await startGame()
        model.drag(0.2)
        XCTAssertEqual(model.dragOffset, 0.2)
        await model.release(offset: 0.2, velocity: 0)
        XCTAssertEqual(model.dragOffset, 0)
        XCTAssertEqual(stage.calls, ["drag", "springBack"])
    }

    func testInterruptedDragIsNeverAGuess() async throws {
        try await startGame()
        model.drag(0.9)
        model.cancelDrag()
        XCTAssertEqual(model.dragOffset, 0)
        XCTAssertEqual(stage.calls, ["drag", "springBack"])
        XCTAssertEqual(api.guesses, [])
        XCTAssertEqual(model.phase, .ready)
    }

    func testCancellingAfterAGuessLeavesTheCardAlone() async throws {
        try await startGame()
        api.guessAnswers = [.success(try example("guess-escaped"))]
        await model.release(offset: -0.9, velocity: 0)
        stage.calls = []
        model.cancelDrag()
        XCTAssertEqual(stage.calls, [])
    }

    func testResetStartsAsANewPlayer() async throws {
        api.todayAnswers = [.success(try example("today-out")), .success(try example("today-new"))]
        await model.load()
        XCTAssertEqual(model.phase, .finished)
        await model.reset()
        XCTAssertEqual(model.phase, .ready)
        XCTAssertEqual(api.playersCreated, 1)
        XCTAssertEqual(tokens.token, "new-token")
    }
}
