import Foundation
import Observation

/// The player's cell block and its dialog.
@MainActor
@Observable
final class BlockModel {
    struct Target: Equatable {
        let code: String
        let blockName: String
    }

    /// What the dialog is showing.
    enum Step: Equatable {
        /// Join with a code or create a block.
        case start
        /// Asks for a name. Without a target, a new block is created.
        case name(Target?)
        case members
        /// For now only leaving the block.
        case settings(confirmingLeave: Bool)
    }

    enum Problem { case offline, unknownCode, nameTaken, blockFull }

    /// False until the server has said whether the player is in a block.
    private(set) var known = false
    private(set) var block: CellBlock?
    /// Nil when the dialog is closed.
    private(set) var step: Step?
    private(set) var busy = false
    private(set) var problem: Problem?
    var code = "" { didSet { if code != oldValue { problem = nil } } }
    var name = "" { didSet { if name != oldValue { problem = nil } } }

    @ObservationIgnored private let api: BlockApi
    @ObservationIgnored private let tokens: TokenStore
    /// Called after joining or creating a block, which may have changed today's deck.
    @ObservationIgnored private let onEntered: () async -> Void
    /// Grows with every change, so that an answer from before one is ignored.
    @ObservationIgnored private var version = 0

    init(api: BlockApi, tokens: TokenStore, onEntered: @escaping () async -> Void = {}) {
        self.api = api
        self.tokens = tokens
        self.onEntered = onEntered
    }

    /// Fetches the block quietly: a failure leaves what is already shown.
    func refresh() async {
        guard !busy else { return }
        version += 1
        let started = version
        // Not `try?`, which would turn "not in a block" into a failure.
        do {
            let latest = try await api.block(token: token())
            if version == started { show(latest) }
        } catch {}
    }

    func open() async {
        guard known, step == nil else { return }
        code = ""
        name = ""
        problem = nil
        step = block == nil ? .start : .members
        await refresh()
    }

    func close() {
        step = nil
        problem = nil
    }

    func back() {
        problem = nil
        switch step {
        case .name: step = .start
        case .settings(let confirming): step = confirming ? .settings(confirmingLeave: false) : .members
        default: step = nil
        }
    }

    func submitCode() async {
        guard let code = BlockInput.code(code) else { return }
        let from = step
        guard let found = await request({ try await self.api.checkCode(code, token: $0) }) else { return }
        // The dialog may have been closed while waiting.
        if step == from { step = .name(Target(code: code, blockName: found.name)) }
    }

    func startCreating() {
        problem = nil
        step = .name(nil)
    }

    func submitName() async {
        guard let name = BlockInput.name(name), case .name(let target) = step else { return }
        let entered = await request { token in
            if let target {
                try await self.api.joinBlock(code: target.code, name: name, token: token)
            } else {
                try await self.api.createBlock(name: name, token: token)
            }
        }
        guard let entered else { return }
        show(entered)
        await onEntered()
    }

    func openSettings() {
        problem = nil
        step = .settings(confirmingLeave: false)
    }

    func askToLeave() {
        problem = nil
        step = .settings(confirmingLeave: true)
    }

    func leave() async {
        guard await request({ try await self.api.leaveBlock(token: $0) }) != nil else { return }
        block = nil
        step = nil
    }

    private func show(_ latest: CellBlock?) {
        known = true
        block = latest
        switch step {
        case nil: break
        case .members, .settings: if latest == nil { step = .start }
        default: if latest != nil { step = .members }
        }
    }

    /// Makes one request for the dialog. Nil means it failed and the problem is on screen.
    private func request<T>(_ work: (String) async throws -> T) async -> T? {
        guard !busy else { return nil }
        version += 1
        busy = true
        problem = nil
        do {
            let answer = try await work(token())
            busy = false
            return answer
        } catch {
            busy = false
            switch error as? BlockRefusal {
            case .unknownCode: problem = .unknownCode
            case .nameTaken: problem = .nameTaken
            case .blockFull: problem = .blockFull
            case .alreadyInBlock:
                await refresh() // An earlier request got through after all.
                if block == nil { problem = .offline } else { await onEntered() }
            case nil: problem = .offline
            }
            return nil
        }
    }

    private func token() throws -> String {
        guard let token = try tokens.load() else { throw ApiError.unauthorized }
        return token
    }
}
