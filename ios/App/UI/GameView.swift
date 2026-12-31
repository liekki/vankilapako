import RealityKit
import SwiftUI

struct GameView: View {
    @State private var scene: GameScene
    @State private var model: GameModel
    @State private var blocks: BlockModel
    @State private var push: PushModel
    @State private var enteredBlock = false
    @State private var veil = 0.0
    @State private var updates: EventSubscription?
    /// Resets also when the system interrupts the drag, and then `onEnded` isn't called.
    @GestureState private var dragging = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init() {
        // The scene only fails to load if the app was built without its art.
        let scene = try! GameScene()
        _scene = State(initialValue: scene)
        let api = ApiClient(), tokens = KeychainTokenStore()
        let model = GameModel(api: api, tokens: tokens, stage: scene)
        _model = State(initialValue: model)
        _blocks = State(initialValue: BlockModel(api: api, tokens: tokens, onEntered: { await model.refresh() }))
        _push = State(initialValue: PushModel(api: api, tokens: tokens, phone: ApplePhone.shared, store: DefaultsPushChoice()))
    }

    var body: some View {
        GeometryReader { geometry in
            ZStack {
                Color.black
                RealityView { content in
                    content.camera = .virtual
                    if let ambient = Self.ambientLight { content.environment = .skybox(ambient) }
                    content.add(scene.root)
                    updates = content.subscribe(to: SceneEvents.Update.self) { event in
                        MainActor.assumeIsolated { scene.tick(Float(event.deltaTime)) }
                    }
                }
                .accessibilityHidden(true)
                Color.black.opacity(veil).allowsHitTesting(false)
                Color.clear
                    .contentShape(Rectangle())
                    .gesture(swipe(width: geometry.size.width))
                    .onTapGesture { model.skipIntro() }
                    .accessibilityHidden(true)
                GameOverlay(model: model, blocks: blocks, push: push)
                    .padding(.top, geometry.safeAreaInsets.top)
                    .padding(.bottom, geometry.safeAreaInsets.bottom)
            }
            .ignoresSafeArea()
            .onAppear {
                let height = geometry.size.height + geometry.safeAreaInsets.top + geometry.safeAreaInsets.bottom
                scene.aspectRatio = Float(geometry.size.width / height)
            }
        }
        .ignoresSafeArea(.keyboard) // The dialog's keyboard mustn't move the game behind it.
        .fullScreenCover(isPresented: Binding(get: { blocks.step != nil }, set: { if !$0 { blocks.close() } })) {
            BlockDialog(blocks: blocks)
                .presentationBackground(.black.opacity(0.5))
                .statusBarHidden()
        }
        .statusBarHidden()
        .persistentSystemOverlays(.hidden)
        .task {
            scene.reduceMotion = reduceMotion
            scene.setVeil = { veil = $0 }
            model.onResult = Self.announce
            await model.load()
        }
        .task(id: model.countdown) {
            // Fetch the new deck when the countdown ends.
            guard let countdown = model.countdown else { return }
            var delay = countdown.remaining(at: .now) + 1
            while (try? await Task.sleep(for: .seconds(delay))) != nil {
                await model.refresh()
                delay = 10
            }
        }
        .task(id: loadedDate) {
            // After the game has loaded, which may be as a new player, and when the day changes.
            guard loadedDate != nil else { return }
            await blocks.refresh()
            await push.registerAgain()
        }
        .onChange(of: blocks.step) { old, new in
            if case .name = old, case .members = new { enteredBlock = true }
        }
        .onChange(of: mayAskAboutPush) { _, now in
            if now { Task { await push.askOnce() } }
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            ApplePhone.shared.clearNotifications()
            Task { await model.refresh() }
            Task { await push.resumed() }
            if blocks.known { Task { await blocks.refresh() } }
        }
        .onChange(of: dragging) { _, dragging in
            // In a task, so that a finished drag's release comes first. After a guess this does nothing.
            if !dragging { Task { model.cancelDrag() } }
        }
        .onChange(of: reduceMotion) { _, value in scene.reduceMotion = value }
    }

    private var loadedDate: String? {
        model.phase == .loading || model.phase == .loadFailed ? nil : model.state?.date
    }

    /// Only in a block, as only cell mates bring notifications: after joining, or when a deck ends.
    private var mayAskAboutPush: Bool {
        blocks.step == nil && blocks.block != nil && (model.phase == .finished || enteredBlock)
    }

    private func swipe(width: Double) -> some Gesture {
        DragGesture(minimumDistance: 8)
            .updating($dragging) { _, dragging, _ in dragging = true }
            .onChanged { model.drag($0.translation.width / width, rise: -$0.translation.height / width) }
            .onEnded { value in
                Task { await model.release(offset: value.translation.width / width, velocity: value.velocity.width / width) }
            }
    }

    private static func announce(_ result: GuessResult) {
        // Correct guesses feel stronger as the streak grows.
        let style: UIImpactFeedbackGenerator.FeedbackStyle = switch result.state.streak {
        case 1...3: .light
        case 4...6: .medium
        default: .heavy
        }
        UIImpactFeedbackGenerator(style: style).impactOccurred()
        let outcome = result.correct ? String(localized: "Oikein!") : String(localized: "Väärin! Takaisin alkuun.")
        AccessibilityNotification.Announcement(
            String(localized: "\(result.card.suit.spoken) \(result.card.spokenRank). \(outcome) Putki \(result.state.streak).")
        ).post()
    }

    /// Weak, even light so that shadows are dark but not black.
    private static let ambientLight: EnvironmentResource? = {
        var image = PixelImage(width: 64, height: 32, hex: "#50525e")
        for y in 0..<12 { for x in 0..<64 { image.set(x, y, (104, 102, 112)) } }
        return try? EnvironmentResource(equirectangular: image.cgImage)
    }()
}

private extension Suit {
    var spoken: String {
        switch self {
        case .hearts: String(localized: "hertta")
        case .diamonds: String(localized: "ruutu")
        case .spades: String(localized: "pata")
        case .clubs: String(localized: "risti")
        }
    }
}

private extension Card {
    var spokenRank: String {
        switch rank {
        case "A": String(localized: "ässä")
        case "J": String(localized: "jätkä")
        case "Q": String(localized: "rouva")
        case "K": String(localized: "kuningas")
        default: rank
        }
    }
}
