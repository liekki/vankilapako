import Foundation
import Observation

protocol PushApi {
    func turnPushOn(address: String, token: String) async throws
    func turnPushOff(token: String) async throws
}

/// What the phone knows about notifications.
@MainActor
protocol PushPhone {
    /// False in builds without push.
    var available: Bool { get }
    /// Whether the player lets this app show notifications.
    func isAllowed() async -> Bool
    /// Asks the player, unless they have already answered. Returns whether notifications are allowed.
    func ask() async -> Bool
    /// Where the server can reach this phone. Throws when Apple can't be reached.
    func address() async throws -> String
}

enum PushChoice: String { case unasked, on, off }

protocol PushChoiceStore: AnyObject {
    var choice: PushChoice { get set }
}

final class DefaultsPushChoice: PushChoiceStore {
    var choice: PushChoice {
        get { UserDefaults.standard.string(forKey: "push").flatMap(PushChoice.init) ?? .unasked }
        set { UserDefaults.standard.set(newValue.rawValue, forKey: "push") }
    }
}

/// Whether the player gets notifications.
@MainActor
@Observable
final class PushModel {
    private(set) var on = false
    private(set) var busy = false
    private(set) var offline = false
    var available: Bool { phone.available }

    @ObservationIgnored private let api: PushApi
    @ObservationIgnored private let tokens: TokenStore
    @ObservationIgnored private let phone: PushPhone
    @ObservationIgnored private let store: PushChoiceStore
    /// The player went to the phone's settings to allow notifications.
    @ObservationIgnored private var wanted = false
    @ObservationIgnored private var asking = false

    init(api: PushApi, tokens: TokenStore, phone: PushPhone, store: PushChoiceStore) {
        self.api = api
        self.tokens = tokens
        self.phone = phone
        self.store = store
    }

    /// Asks once. If the server can't be reached after a yes, it is asked again later.
    func askOnce() async {
        guard phone.available, store.choice == .unasked, !asking else { return }
        asking = true
        defer { asking = false }
        if await phone.ask() { await turnOn() } else { await choose(.off) }
    }

    /// After the game has loaded: the address or the player may have changed since the last launch.
    func registerAgain() async {
        await update()
        if phone.available, on { try? await register() }
    }

    /// Returns false when the phone blocks notifications, and its settings should be opened.
    func toggle() async -> Bool {
        if await isOn() {
            await request(.off) { try await self.api.turnPushOff(token: self.token()) }
        } else if await phone.isAllowed() {
            await turnOn()
        } else {
            wanted = true
            return false
        }
        return true
    }

    /// The app came back, perhaps from the phone's settings.
    func resumed() async {
        let returning = wanted
        wanted = false
        if returning, await phone.isAllowed() { await turnOn() }
        await update()
    }

    private func turnOn() async {
        await request(.on) { try await self.register() }
    }

    private func register() async throws {
        try await api.turnPushOn(address: phone.address(), token: token())
    }

    private func request(_ choice: PushChoice, _ work: () async throws -> Void) async {
        guard !busy else { return }
        busy = true
        offline = false
        defer { busy = false }
        do {
            try await work()
            await choose(choice)
        } catch {
            offline = true
        }
    }

    private func choose(_ choice: PushChoice) async {
        store.choice = choice
        await update()
    }

    private func update() async { on = await isOn() }

    private func isOn() async -> Bool {
        guard store.choice == .on else { return false }
        return await phone.isAllowed()
    }

    private func token() throws -> String {
        guard let token = try tokens.load() else { throw ApiError.unauthorized }
        return token
    }
}
