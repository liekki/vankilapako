import XCTest

/// Plays the real app against a local server. See ios/README.md for the decks each test needs.
@MainActor
final class PlaythroughTests: XCTestCase {
    private let app = XCUIApplication()

    private func snapshot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func waitForTurn(_ timeout: TimeInterval = 15) {
        let red = app.buttons["red"]
        XCTAssertTrue(red.waitForExistence(timeout: timeout))
        expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: red)
        waitForExpectations(timeout: timeout)
    }

    /// Deck: twelve red cards, then a new player.
    func testEscape() {
        app.launch()
        Thread.sleep(forTimeInterval: 0.7)
        snapshot("1-intro")
        waitForTurn()
        snapshot("2-ready")
        app.buttons["black"].tap()
        XCTAssertTrue(app.staticTexts["message"].waitForExistence(timeout: 5))
        snapshot("3-wrong")
        waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 0/10")

        // A real swipe.
        let middle = app.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.5))
        middle.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: .init(dx: 0.1, dy: 0.5)))
        XCTAssertTrue(app.staticTexts["message"].waitForExistence(timeout: 5))
        snapshot("4-correct")
        for turn in 2...10 {
            waitForTurn()
            XCTAssertEqual(app.staticTexts["streak"].label, "Putki \(turn - 1)/10")
            if turn == 9 { snapshot("5-sweating") }
            app.buttons["red"].tap()
        }
        XCTAssertTrue(app.descendants(matching: .any)["ending"].waitForExistence(timeout: 15))
        snapshot("6-escaped")
        app.terminate()
        app.launch()
        XCTAssertTrue(app.descendants(matching: .any)["ending"].waitForExistence(timeout: 15))
        snapshot("7-escaped-after-restart")
    }

    /// Deck: a red card, a black one, then nine more: too few to start again after the wrong guess.
    func testDeckRunsOut() {
        app.launch()
        for _ in 0..<2 {
            waitForTurn()
            app.buttons["red"].tap()
            XCTAssertTrue(app.staticTexts["message"].waitForExistence(timeout: 5))
        }
        XCTAssertTrue(app.descendants(matching: .any)["ending"].waitForExistence(timeout: 15))
        snapshot("8-out")
        app.buttons["reset"].tap()
        waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 0/10")
        XCTAssertEqual(app.staticTexts["cardsLeft"].label, "Kortteja jäljellä 11")
        snapshot("9-reset")
    }

    /// Deck: twelve red cards. The script stops the server during the game and later starts it again.
    func testConnectionLost() async throws {
        app.launch()
        waitForTurn()
        app.buttons["red"].tap()
        XCTAssertTrue(app.staticTexts["message"].waitForExistence(timeout: 5))
        waitForTurn()
        while await serverAnswers() { try await Task.sleep(for: .milliseconds(200)) }
        app.buttons["red"].tap()
        XCTAssertTrue(app.staticTexts["Ei yhteyttä"].waitForExistence(timeout: 15))
        try await Task.sleep(for: .seconds(1)) // The card drops back onto the deck.
        snapshot("10-connection-lost")
        XCTAssertFalse(app.buttons["black"].exists, "The guess can't be changed")
        while await !serverAnswers() { try await Task.sleep(for: .milliseconds(200)) }
        app.buttons["Yritä uudelleen"].tap()
        XCTAssertTrue(app.staticTexts["message"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 2/10")
        app.terminate()
        app.launch()
        waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 2/10", "Restarting keeps the game")
    }

    private func serverAnswers() async -> Bool {
        let url = URL(string: "http://127.0.0.1:5055/healthz")!
        return (try? await URLSession(configuration: .ephemeral).data(from: url)) != nil
    }

    /// No server running.
    func testOffline() {
        app.launch()
        XCTAssertTrue(app.staticTexts["Ei yhteyttä"].waitForExistence(timeout: 15))
        snapshot("9-offline")
    }
}
