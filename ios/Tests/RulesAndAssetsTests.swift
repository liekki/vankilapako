import simd
import XCTest
@testable import Vankilapako

final class RulesAndAssetsTests: XCTestCase {
    func testSwipes() {
        XCTAssertEqual(SwipeRule.decide(offset: -0.3, velocity: 0), .red)
        XCTAssertEqual(SwipeRule.decide(offset: 0.3, velocity: 0), .black)
        XCTAssertNil(SwipeRule.decide(offset: 0.29, velocity: 0))
        XCTAssertEqual(SwipeRule.decide(offset: -0.1, velocity: -2), .red)
        XCTAssertNil(SwipeRule.decide(offset: -0.1, velocity: 2), "A flick back is not a guess")
        XCTAssertNil(SwipeRule.decide(offset: 0.02, velocity: 5))
    }

    func testCountdownUsesTheServerClock() throws {
        let state: GameState = try example("today-new") // four hours before the next deck
        let wrongClock = Date(timeIntervalSince1970: 0)
        let countdown = Countdown(state: state, receivedAt: wrongClock)
        XCTAssertEqual(countdown.text(at: wrongClock), "04:00:00")
        XCTAssertEqual(countdown.text(at: wrongClock.addingTimeInterval(61)), "03:58:59")
        XCTAssertEqual(countdown.text(at: wrongClock.addingTimeInterval(99_999)), "00:00:00")
    }

    func testExamplesDecode() throws {
        for name in ["today-new", "today-playing", "today-out"] { _ = try example(name, as: GameState.self) }
        for name in ["guess-correct", "guess-wrong", "guess-escaped"] { _ = try example(name, as: GuessResult.self) }
        XCTAssertEqual(try example("error-out-of-sync", as: Conflict.self).error, .outOfSync)
        XCTAssertEqual(try example("error-new-day", as: Conflict.self).error, .newDay)
        XCTAssertEqual(try example("error-day-over", as: Conflict.self).error, .dayOver)
    }

    func testStatusCodesBecomeErrors() {
        func error(_ status: Int) -> ApiError? {
            do { let _: GameState = try ApiClient.decode(status: status, data: Data("{}".utf8)); return nil }
            catch { return error as? ApiError }
        }
        XCTAssertEqual(error(401), .unauthorized)
        for status in [200, 409, 429, 500, 502] { XCTAssertEqual(error(status), .unavailable) }
    }

    func testMeshesHaveTheExpectedFaces() throws {
        let assets = try VoxelAssets()
        let expected: [String: Int] = try VoxelAssets.load("expected-faces", .main)
        let palette = Dictionary(uniqueKeysWithValues: assets.palette.enumerated().map { ($1.name, $0) })
        var actual: [String: Int] = [:]
        for (name, model) in assets.models {
            for part in model.parts {
                let mesh = VoxelMesh(part: part, unit: model.unit, palette: palette)
                actual["\(name).\(part.name)"] = mesh.faceCount
                let (a, b, c) = (mesh.positions[0], mesh.positions[1], mesh.positions[2])
                XCTAssertGreaterThan(dot(cross(b - a, c - a), mesh.normals[0]), 0, "Faces must point outwards")
            }
        }
        XCTAssertEqual(actual, expected)
    }

    func testCardFacesUseTheirColour() throws {
        let art = try VoxelAssets().cards
        for rank in ["A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"] {
            for suit in [Suit.hearts, .diamonds, .spades, .clubs] {
                let card = Card(rank: rank, suit: suit)
                let face = PixelImage.cardFace(card, art: art)
                let ink = PixelImage.rgb(art.colors[card.color.rawValue]!)
                XCTAssertNotNil(art.ranks[rank])
                XCTAssertEqual(face.pixel(12, 17), [ink.0, ink.1, ink.2])
                let paper = PixelImage.rgb(art.colors["paper"]!)
                for y in [9, 10, 23, 24] {
                    for x in 0..<face.width {
                        XCTAssertEqual(face.pixel(x, y), [paper.0, paper.1, paper.2], "The corners must not touch the middle")
                    }
                }
            }
        }
    }

    func testTokensAreStoredInTheKeychain() throws {
        let store = KeychainTokenStore()
        let original = try store.load()
        defer { if let original { try? store.save(original) } else { try? store.clear() } }
        try store.save("one")
        try store.save("two")
        XCTAssertEqual(try store.load(), "two")
        try store.clear()
        XCTAssertNil(try store.load())
    }
}
