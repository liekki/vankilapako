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

    /// Deck: twelve cards, the first one red.
    func testCellBlock() async throws {
        app.launch()
        waitForTurn()
        app.buttons["openBlock"].tap()
        XCTAssertTrue(app.buttons["Perusta oma selliosasto"].waitForExistence(timeout: 5))
        snapshot("11-join-or-create")
        app.buttons["Perusta oma selliosasto"].tap()
        type("aino", into: "name")
        snapshot("12-name")
        app.buttons["Valmis"].tap()
        see("Aino (sinä)")
        let code = app.staticTexts["blockCode"].label

        let mate = try await post("players", nil, [:])["token"] as! String
        _ = try await post("blocks/join", mate, ["code": code, "name": "Väinö"])
        app.buttons["Sulje"].tap()
        app.buttons["openBlock"].tap()
        see("Väinö")
        snapshot("13-cell-block")

        app.buttons["Poistu selliosastosta"].tap()
        see("Haluatko varmasti poistua?")
        snapshot("14-leave")
        app.buttons["Poistu"].tap()
        XCTAssertTrue(app.buttons["Liity selliosastoon"].waitForExistence(timeout: 5))

        app.buttons["openBlock"].tap()
        type("222222", into: "code")
        app.buttons["Jatka"].tap()
        see("Koodilla ei löydy selliosastoa")
        type(code.lowercased(), into: "code")
        app.buttons["Jatka"].tap()
        see("Mikä on nimesi?")
        type("väinö", into: "name")
        app.buttons["Valmis"].tap()
        see("Nimi on jo käytössä")
        snapshot("15-name-taken")
        type("Aino", into: "name")
        app.buttons["Valmis"].tap()
        see("Aino (sinä)")
        app.buttons["Sulje"].tap()
        waitForTurn()
        app.buttons["red"].tap()
        XCTAssertTrue(app.staticTexts["message"].waitForExistence(timeout: 5))
        app.terminate()
        app.launch()
        waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 1/10")
        let named = NSPredicate(format: "label BEGINSWITH 'SELLIOSASTO '")
        await fulfillment(of: [XCTNSPredicateExpectation(predicate: named, object: app.buttons["openBlock"])], timeout: 5)
        snapshot("16-in-a-block")
    }

    private func see(_ text: String) {
        let match = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        XCTAssertTrue(match.waitForExistence(timeout: 10), "No \(text) on screen")
    }

    /// Replaces what the field holds.
    private func type(_ text: String, into id: String) {
        let field = app.textFields[id]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        let old = field.value as? String ?? ""
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count) + text)
    }

    private func post(_ path: String, _ token: String?, _ body: [String: String]) async throws -> [String: Any] {
        var request = URLRequest(url: URL(string: "http://127.0.0.1:5055/v1/\(path)")!)
        request.httpMethod = "POST"
        request.httpBody = try JSONEncoder().encode(body)
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (data, _) = try await URLSession(configuration: .ephemeral).data(for: request)
        return try JSONSerialization.jsonObject(with: data) as! [String: Any]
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
