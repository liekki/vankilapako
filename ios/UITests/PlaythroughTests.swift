import XCTest

/// Plays the real app against a local server. Run via ios/playthrough.sh.
@MainActor
final class PlaythroughTests: XCTestCase {
    private static let escapeDeck = ["QH", "7D", "KH", "2D", "10H", "AD", "9H", "4D", "JH", "5H", "3D", "8H"]
    private static let outDeck = ["QH", "2S", "7D", "KH", "2D", "10H", "AD", "9H", "4D", "JH", "5H"]

    private let app = XCUIApplication()
    private let apiURL = ProcessInfo.processInfo.environment["PLAYTHROUGH_API"] ?? "http://127.0.0.1:5055"
    private let controlURL = ProcessInfo.processInfo.environment["PLAYTHROUGH_CONTROL"]
    private let screenshotDir = ProcessInfo.processInfo.environment["PLAYTHROUGH_SCREENSHOTS"]

    private struct Failure: Error, CustomStringConvertible { let description: String }

    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(holdIntro: Bool = false, hold: Double? = nil) {
        if app.state != .notRunning { app.terminate() }
        var env = [
            "API_URL": apiURL,
            "PLAYTHROUGH_SPEED": "25",
            "PLAYTHROUGH_SKIP_INTRO": holdIntro ? "0" : "1",
            "PLAYTHROUGH_HOLD_INTRO": holdIntro ? "1" : "0",
        ]
        if let hold { env["PLAYTHROUGH_HOLD"] = String(hold) }
        app.launchEnvironment = env
        app.launch()
    }

    private func snapshot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        if let dir = screenshotDir {
            let url = URL(fileURLWithPath: dir).appendingPathComponent("\(name).png")
            try? image.pngRepresentation.write(to: url)
        } else {
            let attachment = XCTAttachment(screenshot: image)
            attachment.name = name
            attachment.lifetime = .keepAlways
            add(attachment)
        }
    }

    /// Checks immediately and polls every 25ms, avoiding XCTest's 1-second waitForExistence delay.
    private func waitFor(_ element: XCUIElement, _ what: String? = nil, timeout: TimeInterval = 15) throws {
        try waitUntil(what ?? element.description, timeout: timeout) { element.exists }
    }

    private func waitUntil(_ message: String, timeout: TimeInterval = 15, _ condition: () -> Bool) throws {
        let deadline = Date().addingTimeInterval(timeout)
        while true {
            guard app.state == .runningForeground else {
                throw Failure(description: "App is not running while waiting for: \(message)")
            }
            if condition() { return }
            if Date() >= deadline {
                throw Failure(description: "Timed out waiting for: \(message)")
            }
            Thread.sleep(forTimeInterval: 0.025)
        }
    }

    private func waitForTurn(_ timeout: TimeInterval = 15) throws {
        let red = app.buttons["red"]
        try waitUntil("the player's turn", timeout: timeout) { red.exists && red.isEnabled }
    }

    /// Deck: twelve red cards, then a new player.
    func testEscape() async throws {
        try await resetServer(deck: Self.escapeDeck)
        launch(holdIntro: true, hold: 0.25)
        let skip = app.buttons["Ohita"]
        try waitFor(skip, "Ohita", timeout: 15)
        snapshot("1-intro")
        skip.tap()
        try waitForTurn()
        snapshot("2-ready")
        app.buttons["black"].tap()
        try waitFor(app.staticTexts["message"], "message", timeout: 5)
        snapshot("3-wrong")
        try waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 0/10")

        // A real swipe.
        let middle = app.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.5))
        middle.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: .init(dx: 0.1, dy: 0.5)))
        try waitFor(app.staticTexts["message"], "message", timeout: 5)
        snapshot("4-correct")
        for turn in 2...10 {
            let expected = "Putki \(turn - 1)/10"
            try waitUntil("turn \(turn)", timeout: 15) {
                app.staticTexts["streak"].label == expected && app.buttons["red"].isEnabled
            }
            if turn == 9 { snapshot("5-sweating") }
            app.buttons["red"].tap()
        }
        try waitFor(app.descendants(matching: .any)["ending"], "ending", timeout: 15)
        snapshot("6-escaped")
        launch()
        try waitFor(app.descendants(matching: .any)["ending"], "ending after restart", timeout: 15)
        snapshot("7-escaped-after-restart")
    }

    /// Deck: a red card, a black one, then nine more: too few to start again after the wrong guess.
    func testDeckRunsOut() async throws {
        try await resetServer(deck: Self.outDeck)
        launch()
        try waitForTurn()
        app.buttons["red"].tap()
        try waitUntil("streak 1/10", timeout: 5) {
            app.staticTexts["streak"].label == "Putki 1/10" && app.buttons["red"].isEnabled
        }
        app.buttons["red"].tap()
        try waitFor(app.descendants(matching: .any)["ending"], "ending", timeout: 15)
        snapshot("8-out")
        app.buttons["reset"].tap()
        try waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 0/10")
        XCTAssertEqual(app.staticTexts["cardsLeft"].label, "Kortteja jäljellä 11")
        snapshot("9-reset")
    }

    /// Deck: twelve red cards. Stops the server during the game and later starts it again.
    func testConnectionLost() async throws {
        try await resetServer(deck: Self.escapeDeck)
        launch()
        try waitForTurn()
        app.buttons["red"].tap()
        try waitUntil("streak 1/10", timeout: 5) {
            app.staticTexts["streak"].label == "Putki 1/10" && app.buttons["red"].isEnabled
        }
        try await control("stop")
        app.buttons["red"].tap()
        try waitFor(app.staticTexts["Ei yhteyttä"], "Ei yhteyttä", timeout: 15)
        try await Task.sleep(for: .milliseconds(80)) // The card drops back onto the deck.
        snapshot("10-connection-lost")
        XCTAssertFalse(app.buttons["black"].exists, "The guess can't be changed")
        try await control("start")
        app.buttons["Yritä uudelleen"].tap()
        try waitFor(app.staticTexts["message"], "message", timeout: 10)
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 2/10")
        launch()
        try waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 2/10", "Restarting keeps the game")
    }

    /// Deck: twelve cards, the first one red.
    func testCellBlock() async throws {
        try await resetServer(deck: Self.escapeDeck)
        launch()
        try waitForTurn()
        app.buttons["openBlock"].tap()
        try waitFor(app.buttons["Perusta oma selliosasto"], "Perusta oma selliosasto", timeout: 5)
        snapshot("11-join-or-create")
        app.buttons["Perusta oma selliosasto"].tap()
        try type("aino", into: "name")
        snapshot("12-name")
        app.buttons["Valmis"].tap()
        try see("Aino (sinä)")
        let code = app.staticTexts["blockCode"].label

        let mate = try await post("players", nil, [:])["token"] as! String
        _ = try await post("blocks/join", mate, ["code": code, "name": "Väinö"])
        app.buttons["Sulje"].tap()
        app.buttons["openBlock"].tap()
        try see("Väinö")
        snapshot("13-cell-block")

        app.buttons["settings"].tap()
        try waitFor(app.buttons["Poistu selliosastosta"], "Poistu selliosastosta", timeout: 5)
        snapshot("20-settings")
        app.buttons["Poistu selliosastosta"].tap()
        try see("Haluatko varmasti poistua?")
        snapshot("14-leave")
        app.buttons["Poistu"].tap()
        try waitFor(app.buttons["Liity selliosastoon"], "Liity selliosastoon", timeout: 5)

        app.buttons["openBlock"].tap()
        try type("222222", into: "code")
        app.buttons["Jatka"].tap()
        try see("Koodilla ei löydy selliosastoa")
        try type(code.lowercased(), into: "code")
        app.buttons["Jatka"].tap()
        try see("Mikä on nimesi?")
        try type("väinö", into: "name")
        app.buttons["Valmis"].tap()
        try see("Nimi on jo käytössä")
        snapshot("15-name-taken")
        try type("Aino", into: "name")
        app.buttons["Valmis"].tap()
        try see("Aino (sinä)")
        app.buttons["Sulje"].tap()
        try waitForTurn()
        app.buttons["red"].tap()
        try waitFor(app.staticTexts["message"], "message", timeout: 5)
        launch()
        try waitForTurn()
        XCTAssertEqual(app.staticTexts["streak"].label, "Putki 1/10")
        let openBlock = app.buttons["openBlock"]
        try waitUntil("block button label", timeout: 5) { openBlock.label.hasPrefix("SELLIOSASTO ") }
        snapshot("16-in-a-block")
    }

    /// Deck: twelve red cards. Only for a freshly installed build with PUSH=YES.
    func testNotifications() async throws {
        try await resetServer(deck: Self.escapeDeck)
        launch()
        try waitForTurn()
        app.buttons["openBlock"].tap()
        try waitFor(app.buttons["Perusta oma selliosasto"], "Perusta oma selliosasto", timeout: 5)
        app.buttons["Perusta oma selliosasto"].tap()
        try type("Aino", into: "name")
        app.buttons["Valmis"].tap()
        try see("Aino (sinä)")
        let question = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch
        XCTAssertFalse(question.exists, "Not before the dialog closes")
        app.buttons["Sulje"].tap()
        XCTAssertTrue(question.waitForExistence(timeout: 10))
        snapshot("17-permission")
        question.buttons.element(boundBy: question.buttons.count - 1).tap()
        for turn in 1...10 {
            try waitUntil("turn \(turn)", timeout: 15) {
                app.staticTexts["streak"].label == "Putki \(turn - 1)/10" && app.buttons["red"].isEnabled
            }
            app.buttons["red"].tap()
        }
        let button = app.descendants(matching: .any)["push"]
        try waitFor(button, "push", timeout: 15)
        try waitUntil("notifications on") { button.label == "Ilmoitukset: päällä" }
        snapshot("18-notifications-on")
        button.tap()
        try waitUntil("notifications off") { button.label == "Ilmoitukset: pois" }
        snapshot("19-notifications-off")
        button.tap()
        try waitUntil("notifications on again") { button.label == "Ilmoitukset: päällä" }
        try await control("stop")
        button.tap()
        try waitFor(app.staticTexts["Ei yhteyttä"], "Ei yhteyttä")
        XCTAssertEqual(button.label, "Ilmoitukset: päällä")
        snapshot("20-notifications-offline")
        try await control("start")
        launch()
        try waitUntil("notifications on after a restart") { button.exists && button.label == "Ilmoitukset: päällä" }
    }

    private func see(_ text: String) throws {
        let match = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        try waitFor(match, "No \(text) on screen", timeout: 10)
    }

    /// Replaces what the field holds.
    private func type(_ text: String, into id: String) throws {
        let field = app.textFields[id]
        try waitFor(field, id, timeout: 5)
        if !(field.value(forKey: "hasKeyboardFocus") as? Bool ?? false) {
            field.tap()
        }
        let old = field.value as? String ?? ""
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count) + text)
    }

    private func resetServer(deck: [String]) async throws {
        try await control("reset", ["deck": deck])
    }

    private func control(_ action: String, _ body: [String: Any] = [:]) async throws {
        guard let controlURL else { return }
        var request = URLRequest(url: URL(string: "\(controlURL)/\(action)")!)
        request.httpMethod = "POST"
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let (_, response) = try await URLSession(configuration: .ephemeral).data(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200, "Control \(action) failed")
    }

    private func post(_ path: String, _ token: String?, _ body: [String: String]) async throws -> [String: Any] {
        var request = URLRequest(url: URL(string: "\(apiURL)/v1/\(path)")!)
        request.httpMethod = "POST"
        request.httpBody = try JSONEncoder().encode(body)
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (data, _) = try await URLSession(configuration: .ephemeral).data(for: request)
        return try JSONSerialization.jsonObject(with: data) as! [String: Any]
    }

    /// No server running.
    func testOffline() async throws {
        try await control("stop")
        launch()
        try waitFor(app.staticTexts["Ei yhteyttä"], "Ei yhteyttä", timeout: 15)
        snapshot("9-offline")
    }
}
