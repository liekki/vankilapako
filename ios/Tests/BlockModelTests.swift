import XCTest
@testable import Vankilapako

@MainActor
private final class FakeBlockApi: BlockApi {
    var calls: [String] = []
    var answers: [Result<Any?, Error>] = []
    /// Runs while the next request is waiting for its answer.
    var meanwhile: (() async -> Void)?

    private func answer(_ call: String) async throws -> Any? {
        calls.append(call)
        let answer = answers.removeFirst()
        let work = meanwhile
        meanwhile = nil
        await work?()
        return try answer.get()
    }

    func block(token: String) async throws -> CellBlock? { try await answer("get") as? CellBlock }
    func checkCode(_ code: String, token: String) async throws -> BlockCheck { try await answer("check \(code)") as! BlockCheck }
    func createBlock(name: String, token: String) async throws -> CellBlock { try await answer("create \(name)") as! CellBlock }
    func joinBlock(code: String, name: String, token: String) async throws -> CellBlock {
        try await answer("join \(code) \(name)") as! CellBlock
    }
    func leaveBlock(token: String) async throws { _ = try await answer("leave") }
}

@MainActor
final class BlockModelTests: XCTestCase {
    private let api = FakeBlockApi()
    private var entered = 0
    private lazy var model = BlockModel(api: api, tokens: FakeTokens("token")) { [unowned self] in entered += 1 }
    private let block = try! example("block", as: BlockAnswer.self).block!

    private func openWith(_ current: CellBlock?) async {
        api.answers = [.success(current), .success(current)]
        await model.refresh()
        await model.open()
        api.calls = []
    }

    func testTheButtonStaysHiddenUntilTheServerAnswers() async {
        api.answers = [.failure(ApiError.unavailable), .success(nil)]
        await model.refresh()
        XCTAssertFalse(model.known)
        await model.open()
        XCTAssertNil(model.step)
        await model.refresh()
        XCTAssertTrue(model.known)
    }

    func testJoinsWithACode() async {
        await openWith(nil)
        XCTAssertEqual(model.step, .start)
        model.code = " k7m-4xp"
        api.answers = [.success(BlockCheck(name: "H1B")), .success(block)]
        await model.submitCode()
        XCTAssertEqual(model.step, .name(.init(code: "K7M4XP", blockName: "H1B")))
        model.name = "Aino "
        await model.submitName()
        XCTAssertEqual(api.calls, ["check K7M4XP", "join K7M4XP Aino"])
        XCTAssertEqual(model.step, .members)
        XCTAssertEqual(model.block, block)
        XCTAssertEqual(entered, 1)
    }

    func testCreatesABlock() async {
        await openWith(nil)
        model.startCreating()
        model.name = "Aino"
        api.answers = [.success(block)]
        await model.submitName()
        XCTAssertEqual(api.calls, ["create Aino"])
        XCTAssertEqual(model.step, .members)
    }

    func testProblemsAreShownAndTypingClearsThem() async {
        await openWith(nil)
        model.code = "222222"
        api.answers = [.failure(BlockRefusal.unknownCode), .failure(ApiError.unavailable), .failure(BlockRefusal.blockFull)]
        for problem in [BlockModel.Problem.unknownCode, .offline, .blockFull] {
            await model.submitCode()
            XCTAssertEqual(model.problem, problem)
            XCTAssertEqual(model.step, .start)
            XCTAssertFalse(model.busy)
        }
        model.code = "22222"
        XCTAssertNil(model.problem)
        await model.submitCode()
        XCTAssertEqual(api.calls.count, 3)
    }

    func testATakenNameKeepsTheText() async {
        await openWith(nil)
        model.startCreating()
        model.name = "Aino"
        api.answers = [.failure(BlockRefusal.nameTaken)]
        await model.submitName()
        XCTAssertEqual(model.problem, .nameTaken)
        XCTAssertEqual(model.name, "Aino")
        XCTAssertEqual(entered, 0)
    }

    func testAnEarlierRequestThatGotThroughShowsTheBlock() async {
        await openWith(nil)
        model.startCreating()
        model.name = "Aino"
        api.answers = [.failure(BlockRefusal.alreadyInBlock), .success(block)]
        await model.submitName()
        XCTAssertEqual(model.step, .members)
        XCTAssertNil(model.problem)
        XCTAssertEqual(entered, 1)
    }

    func testLeavingAsksFirst() async {
        await openWith(block)
        model.openSettings()
        model.askToLeave()
        model.back()
        XCTAssertEqual(model.step, .settings(confirmingLeave: false))
        model.back()
        XCTAssertEqual(model.step, .members)
        model.askToLeave()
        api.answers = [.failure(ApiError.unavailable), .success(nil)]
        await model.leave()
        XCTAssertEqual(model.problem, .offline)
        XCTAssertEqual(model.block, block)
        await model.leave()
        XCTAssertNil(model.block)
        XCTAssertNil(model.step)
        XCTAssertTrue(model.known)
    }

    func testAnAnswerFromBeforeAChangeIsIgnored() async {
        await openWith(block)
        api.answers = [.success(block), .success(nil)]
        api.meanwhile = { [model] in await model.leave() }
        await model.refresh()
        XCTAssertEqual(api.calls, ["get", "leave"])
        XCTAssertNil(model.block)
    }

    func testClosingWhileWaitingStaysClosed() async {
        await openWith(nil)
        model.startCreating()
        model.name = "Aino"
        api.answers = [.success(block)]
        api.meanwhile = { [model] in
            XCTAssertTrue(model.busy)
            model.close()
        }
        await model.submitName()
        XCTAssertNil(model.step)
        XCTAssertEqual(model.block, block)
    }

    func testInputIsTidied() {
        XCTAssertEqual(BlockInput.name(" Va\u{308}ino\u{308} "), "Väinö")
        for bad in ["A", "Yhdeksäns", "Eka Toka", "Aku1", ""] { XCTAssertNil(BlockInput.name(bad), bad) }
        for bad in ["K7M4X", "K7M4XPP", "K7M4XÄ"] { XCTAssertNil(BlockInput.code(bad), bad) }
    }

    func testExamplesDecode() throws {
        XCTAssertEqual(block.members.map(\.status), [.out, .notStarted, .playing, .escaped])
        XCTAssertNil(try example("block-none", as: BlockAnswer.self).block)
        XCTAssertEqual(try example("block-check", as: BlockCheck.self).name, "H1B")
        let refusals: [(Int, String, BlockRefusal)] = [
            (404, "error-unknown-code", .unknownCode), (409, "error-name-taken", .nameTaken),
            (409, "error-block-full", .blockFull), (409, "error-already-in-block", .alreadyInBlock),
        ]
        for (status, name, refusal) in refusals {
            XCTAssertThrowsError(try decode(status, name, as: BlockCheck.self)) { XCTAssertEqual($0 as? BlockRefusal, refusal) }
        }
        XCTAssertThrowsError(try decode(409, "error-new-day", as: GuessResult.self)) {
            guard case ApiError.conflict = $0 else { return XCTFail("\($0)") }
        }
        XCTAssertThrowsError(try ApiClient.decode(status: 404, data: Data(#"{"error":"not_found"}"#.utf8)) as BlockAnswer) {
            XCTAssertEqual($0 as? ApiError, .unavailable)
        }
    }

    private func decode<T: Decodable>(_ status: Int, _ name: String, as type: T.Type) throws -> T {
        try ApiClient.decode(status: status, data: exampleData(name))
    }
}
