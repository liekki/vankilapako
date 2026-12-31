import XCTest
@testable import Vankilapako

private final class FakePushApi: PushApi {
    var calls: [String] = []
    var down = false
    func turnPushOn(address: String, token: String) async throws { try call("on \(address) \(token)") }
    func turnPushOff(token: String) async throws { try call("off \(token)") }
    private func call(_ what: String) throws {
        calls.append(what)
        if down { throw ApiError.unavailable }
    }
}

@MainActor
private final class FakePhone: PushPhone {
    var available = true
    var allowed = true
    var asked = 0
    var addressNow: String? = "phone"
    func isAllowed() async -> Bool { allowed }
    func ask() async -> Bool {
        asked += 1
        return allowed
    }
    func address() async throws -> String {
        guard let addressNow else { throw ApiError.unavailable }
        return addressNow
    }
}

private final class FakeChoice: PushChoiceStore { var choice = PushChoice.unasked }

@MainActor
final class PushModelTests: XCTestCase {
    private let api = FakePushApi()
    private let phone = FakePhone()
    private let store = FakeChoice()
    private let tokens = FakeTokens("token")
    private func model() -> PushModel { PushModel(api: api, tokens: tokens, phone: phone, store: store) }

    func testSayingYesTurnsThemOn() async {
        let model = model()
        await model.askOnce()
        XCTAssertEqual(api.calls, ["on phone token"])
        XCTAssertTrue(model.on)
        await model.askOnce()
        XCTAssertEqual(phone.asked, 1)
    }

    func testSayingNoIsRemembered() async {
        phone.allowed = false
        await model().askOnce()
        await model().askOnce()
        XCTAssertEqual(phone.asked, 1)
        XCTAssertEqual(store.choice, .off)
        XCTAssertEqual(api.calls, [])
    }

    func testWithoutAConnectionTheQuestionComesAgain() async {
        api.down = true
        let model = model()
        await model.askOnce()
        XCTAssertTrue(model.offline)
        XCTAssertFalse(model.on)
        XCTAssertFalse(model.busy)
        api.down = false
        phone.addressNow = nil // Now Apple can't be reached.
        await model.askOnce()
        XCTAssertTrue(model.offline)
        XCTAssertEqual(store.choice, .unasked)
        XCTAssertEqual(phone.asked, 2)
    }

    func testTheButtonTurnsOffAndOn() async {
        store.choice = .on
        let model = model()
        await model.resumed()
        XCTAssertTrue(model.on)
        var handled = await model.toggle()
        XCTAssertTrue(handled)
        XCTAssertFalse(model.on)
        handled = await model.toggle()
        XCTAssertTrue(handled)
        XCTAssertTrue(model.on)
        XCTAssertEqual(api.calls, ["off token", "on phone token"])
        api.down = true
        _ = await model.toggle()
        XCTAssertTrue(model.on, "A failure keeps the old state")
        XCTAssertTrue(model.offline)
    }

    func testBlockedByThePhoneTheSettingsOpenAndThenTheyTurnOn() async {
        store.choice = .off
        phone.allowed = false
        let model = model()
        let handled = await model.toggle()
        XCTAssertFalse(handled)
        phone.allowed = true
        await model.resumed()
        XCTAssertTrue(model.on)
        XCTAssertEqual(api.calls, ["on phone token"])
    }

    func testBlockingThemInTheSettingsShowsAsOff() async {
        store.choice = .on
        let model = model()
        await model.resumed()
        phone.allowed = false
        await model.resumed()
        XCTAssertFalse(model.on)
        XCTAssertEqual(api.calls, [])
    }

    func testRegistersAtLaunchOnlyWhenOn() async {
        await model().registerAgain()
        store.choice = .off
        await model().registerAgain()
        XCTAssertEqual(api.calls, [])
        store.choice = .on
        phone.addressNow = "new"
        tokens.token = "other"
        api.down = true
        let model = model()
        await model.registerAgain()
        XCTAssertEqual(api.calls, ["on new other"])
        XCTAssertTrue(model.on)
        XCTAssertFalse(model.offline, "A quiet attempt shows no error")
    }

    func testNothingHappensInABuildWithoutPush() async {
        phone.available = false
        store.choice = .on
        let model = model()
        await model.registerAgain()
        store.choice = .unasked
        await model.askOnce()
        XCTAssertFalse(model.available)
        XCTAssertEqual(phone.asked, 0)
        XCTAssertEqual(api.calls, [])
    }
}
