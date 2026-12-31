import XCTest

/// Drives a realistic playthrough at normal speed for recording the README GIF. Run via ios/record-clip.sh.
@MainActor
final class ClipTests: XCTestCase {
    private let app = XCUIApplication()
    private let apiURL = ProcessInfo.processInfo.environment["PLAYTHROUGH_API"] ?? "http://127.0.0.1:5055"
    private let controlURL = ProcessInfo.processInfo.environment["PLAYTHROUGH_CONTROL"]

    private struct Failure: Error, CustomStringConvertible { let description: String }

    override func setUp() {
        continueAfterFailure = false
    }

    /// 3 right, 1 wrong, 5 right, 1 wrong -> out of cards (starting with 19 cards left in a 52-card deck).
    func testReadmeClip() async throws {
        if app.state != .notRunning { app.terminate() }
        app.launchEnvironment = [
            "API_URL": apiURL,
            "PLAYTHROUGH_HIDE_RESET": "1",
        ]
        app.launch()

        // Mark recording start as soon as the intro scene is visible (past the loading spinner).
        try waitUntil("intro visible", timeout: 15) { app.buttons["Ohita"].exists }
        try await mark("start")

        let guesses: [(side: String, expectedStreak: Int)] = [
            ("red", 1),
            ("red", 2),
            ("black", 3),
            ("black", 0),
            ("black", 1),
            ("red", 2),
            ("black", 3),
            ("black", 4),
            ("red", 5),
            ("red", 0),
        ]

        for (index, step) in guesses.enumerated() {
            try waitForTurn(timeout: 15)
            // Small natural beat before swiping (slightly longer on the first card and after a wrong guess).
            let beat: UInt64 = index == 0 ? 350 : (index == 4 ? 380 : 160)
            try await Task.sleep(for: .milliseconds(beat))
            swipe(step.side)

            if index < guesses.count - 1 {
                let expected = "Putki \(step.expectedStreak)/10"
                try waitUntil("streak \(expected)", timeout: 15) {
                    app.staticTexts["streak"].label == expected
                }
            }
        }

        try waitUntil("out ending", timeout: 20) {
            app.descendants(matching: .any)["ending"].exists
        }
        try await Task.sleep(for: .milliseconds(400))
        try await mark("end")
    }

    private func swipe(_ side: String) {
        let start = app.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.55))
        let end = app.coordinate(withNormalizedOffset: .init(dx: side == "red" ? 0.12 : 0.88, dy: 0.51))
        start.press(forDuration: 0.03, thenDragTo: end, withVelocity: .init(rawValue: 900), thenHoldForDuration: 0)
    }

    private func waitForTurn(timeout: TimeInterval = 15) throws {
        let red = app.buttons["red"]
        try waitUntil("player's turn", timeout: timeout) { red.exists && red.isEnabled }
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

    private func mark(_ event: String) async throws {
        guard let controlURL else { return }
        var request = URLRequest(url: URL(string: "\(controlURL)/mark")!)
        request.httpMethod = "POST"
        request.httpBody = try JSONSerialization.data(withJSONObject: ["event": event])
        let (_, response) = try await URLSession(configuration: .ephemeral).data(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200, "Mark \(event) failed")
    }
}
