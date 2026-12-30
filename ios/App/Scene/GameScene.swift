import RealityKit
import SwiftUI

/// The prison: builds the 3D scene and plays the animations the game asks for.
@MainActor
final class GameScene: Stage {
    enum Mood { case neutral, smug, sweating, shocked }

    let root = Entity()
    /// With reduced motion, camera moves become fades through this callback (0 = clear, 1 = black).
    var setVeil: (Double) -> Void = { _ in }
    var reduceMotion = false {
        didSet { excitement.calm = reduceMotion }
    }

    private let animator = Animator()
    private let layout: SceneLayout
    private let art: CardArt
    private let camera = PerspectiveCamera()
    private let jailor: Entity
    private let jailorParts: [String: Entity]
    private let reach = Entity() // the arm, hand and deck, which move together
    private let fingers: Entity
    private let grip = Entity() // tilted so that cards face the player
    private let deck: CardEntity
    private let card: CardEntity
    private let pile: CardEntity
    private let door: Entity
    private let exitDoor: Entity
    private let lamp: Entity
    private let bulb: Entity
    private let lampLight = SpotLight()
    private let lampGlow = PointLight()
    private let fill = SpotLight()
    private let daylight = SpotLight()
    private let excitement: Excitement
    private let gripPosition: SIMD3<Float>

    private var cameraPose: (position: SIMD3<Float>, target: SIMD3<Float>)
    private var time: Float = 0
    private var lampLevel: Float = 1
    private var daylightLevel: Float = 0
    /// How far the camera has moved from "play" to "close".
    private var creep: Float = 0
    private var cardAtRest = true
    private var hanging = false
    private var hangPose = Transform.identity
    private var mood = Mood.neutral
    private var deckCount = 0
    private var nextBlink: Float = 2

    private enum Light {
        static let lamp: Float = 42_000, glow: Float = 22_000, fill: Float = 26_000, daylight: Float = 90_000
    }

    init() throws {
        let assets = try VoxelAssets()
        layout = assets.layout
        art = assets.cards
        let build = try VoxelEntities(assets: assets)
        excitement = try Excitement(build: build, levels: assets.layout.excitement)
        gripPosition = SIMD3(assets.layout.hand.position)

        func place(_ name: String) throws -> (root: Entity, parts: [String: Entity]) {
            let model = try build.model(name)
            model.root.position = SIMD3(assets.layout.placements[name] ?? [0, 0, 0])
            return model
        }
        let jailorModel = try place("jailor")
        jailor = jailorModel.root
        jailorParts = jailorModel.parts
        door = try place("door").root
        exitDoor = try place("exitDoor").root
        let lampModel = try place("lamp")
        lamp = lampModel.root
        bulb = lampModel.parts["bulb"]!
        for entity in [jailor, door, exitDoor, lamp] { root.addChild(entity) }
        for name in ["bars", "backWall", "room", "outside"] { root.addChild(try place(name).root) }

        // The arm points from the shoulder to the hand.
        let arm = try build.model("arm").root
        let shoulder = SIMD3<Float>(layout.shoulder)
        let handPosition = SIMD3<Float>(layout.hand.position)
        arm.position = shoulder
        arm.orientation = simd_quatf(from: [0, 0, 1], to: normalize(handPosition - shoulder))
        reach.addChild(arm)
        let handModel = try build.model("hand")
        fingers = handModel.parts["fingers"]!
        grip.position = handPosition
        grip.orientation = simd_quatf(angle: layout.hand.tilt * .pi / 180, axis: [1, 0, 0])
        grip.addChild(handModel.root)
        grip.addChild(excitement.halo)
        reach.addChild(grip)
        root.addChild(excitement.root)
        root.addChild(reach)

        let back = try VoxelEntities.texture(.cardBack(art))
        deck = try CardEntity(size: layout.card, art: art, back: back)
        card = try CardEntity(size: layout.card, art: art, back: back)
        pile = try CardEntity(size: layout.card, art: art, back: back)
        grip.addChild(deck.root)
        root.addChild(card.root)
        root.addChild(pile.root)
        // The pile lies face up on the hatch, with the card tops pointing away from the player.
        pile.root.orientation = Self.faceUp

        let intro = layout.cameras["intro"]!
        cameraPose = (SIMD3(intro.position), SIMD3(intro.target))
        camera.camera.fieldOfViewInDegrees = layout.fieldOfView
        camera.camera.fieldOfViewOrientation = .vertical
        camera.camera.near = 0.05
        camera.camera.far = 30
        root.addChild(camera)
        addLights()
        aimCamera()
        setDeck(52)
        pile.setCount(0)
    }

    // MARK: - Setup

    private static let faceUp = simd_quatf(angle: -.pi / 2, axis: [1, 0, 0]) * simd_quatf(angle: .pi, axis: [0, 1, 0])

    private func addLights() {
        let warm = UIColor(red: 1, green: 0.8, blue: 0.55, alpha: 1)
        lampLight.light.color = warm
        lampLight.light.innerAngleInDegrees = 50
        lampLight.light.outerAngleInDegrees = 85
        lampLight.light.attenuationRadius = 8
        lampLight.shadow = .init()
        lampLight.look(at: [0, 0.9, 0.1], from: [0.55, 2.28, 0.3], relativeTo: nil)
        lampGlow.light.color = warm
        lampGlow.light.attenuationRadius = 5
        lampGlow.position = [0.3, 2.2, 0.35]
        fill.light.color = UIColor(red: 1, green: 0.88, blue: 0.94, alpha: 1)
        fill.light.innerAngleInDegrees = 20
        fill.light.outerAngleInDegrees = 60
        fill.light.attenuationRadius = 8
        fill.look(at: [0, 1.1, 0.5], from: [-0.5, 1.9, 2.6], relativeTo: nil)
        daylight.light.color = UIColor(red: 1, green: 0.96, blue: 0.82, alpha: 1)
        daylight.light.innerAngleInDegrees = 40
        daylight.light.outerAngleInDegrees = 70
        daylight.light.attenuationRadius = 14
        daylight.look(at: [0, 0.6, 0.6], from: [0, 2.6, -3.8], relativeTo: nil)
        for light in [lampLight, lampGlow, fill, daylight] as [Entity] { root.addChild(light) }
    }

    private func setLights(lamp: Float, daylight: Float) {
        lampLevel = lamp
        daylightLevel = daylight
    }

    private func applyLights() {
        let lamp = lampLevel * excitement.lampBrightness
        let day = daylightLevel
        lampLight.light.intensity = Light.lamp * lamp
        lampGlow.light.intensity = Light.glow * lamp
        fill.light.intensity = Light.fill * (0.25 + 0.75 * lampLevel) * (1 - 0.8 * excitement.dim)
        daylight.light.intensity = Light.daylight * day
        bulb.isEnabled = lampLevel > 0.3
    }

    // MARK: - Every frame

    func tick(_ delta: Float) {
        let delta = min(delta, 0.1)
        time += delta
        animator.tick(delta)
        excitement.tick(delta)
        applyLights()
        grip.position = gripPosition + excitement.handOffset

        jailorParts["body"]?.scale.y = 1 + 0.008 * sin(time * 2)
        jailorParts["keys"]?.orientation = simd_quatf(angle: 0.12 * sin(time * 1.7), axis: [0, 0, 1])
        lamp.orientation = simd_quatf(angle: reduceMotion ? 0 : 0.03 * sin(time * 1.1) + excitement.lampSway, axis: [0, 0, 1])
        if time > nextBlink { nextBlink = time + .random(in: 2...5) }
        jailorParts["eyelids"]?.isEnabled = nextBlink - time < 0.12
        if mood == .sweating || mood == .shocked, let sweat = jailorParts["sweat"] {
            sweat.position.y = (9 - 3 * (time * 0.7).truncatingRemainder(dividingBy: 1)) * 0.045
        }
        if cardAtRest { card.root.transform = deckTop }
        if hanging {
            var pose = hangPose
            pose.translation.y += 0.006 * sin(time * 5)
            card.root.transform = pose
        }
        aimCamera()
    }

    private func aimCamera() {
        let play = pose("play"), close = pose("close")
        let shake = excitement.cameraOffset
        camera.look(
            at: cameraPose.target + (close.target - play.target) * creep + shake * 0.5,
            from: eye + shake, relativeTo: nil
        )
    }

    private var eye: SIMD3<Float> {
        cameraPose.position + (pose("close").position - pose("play").position) * creep
    }

    private func setExcitement(_ level: Int, over duration: Float) {
        excitement.set(level)
        let from = creep
        let to = excitement.creep
        animator.start("creep", duration) { [self] t in creep = from + (to - from) * t }
    }

    // MARK: - Stage

    func setUp(_ state: GameState) {
        animator.cancelAll()
        hanging = false
        creep = 0
        excitement.set(state.status == .playing ? state.streak : 0)
        setVeil(0)
        jailor.position = SIMD3(layout.placements["jailor"]!)
        reach.position = .zero
        reach.isEnabled = true
        door.orientation = .init(angle: 0, axis: [0, 1, 0])
        exitDoor.orientation = .init(angle: 0, axis: [0, 1, 0])
        setLights(lamp: 1, daylight: 0)
        setDeck(state.cardsLeft)
        pile.root.position = SIMD3(layout.discard)
        pile.setCount(state.nextIndex)
        pile.setFace(state.lastCard.flatMap(faceTexture))
        liftPile(state.nextIndex)
        setMood(restingMood(state))
        switch state.status {
        case .playing: moveCamera("intro")
        case .escaped: showEscaped(1); moveCamera("escaped"); setMood(.shocked)
        case .out: showOut(1); moveCamera("out"); setMood(.smug)
        }
    }

    func playIntro() async {
        await animator.wait("introPause", reduceMotion ? 0.6 : 1.3)
        await glideCamera("play", 1.6)
        setExcitement(excitement.level, over: 0.8)
    }

    func skipIntro() {
        animator.finish("introPause")
        animator.finish("camera")
    }

    func drag(_ offset: Double) {
        animator.cancel("card")
        cardAtRest = false
        card.root.transform = dragPose(Float(offset))
    }

    func springBack() {
        animator.cancel("card") // Ends an unfinished hang, which would otherwise start hovering.
        hanging = false
        let from = card.root.transform
        animator.start("card", 0.3, .overshoot, done: { [self] in cardAtRest = !hanging }) { [self] t in
            card.root.transform = mix(from, deckTop, t)
        }
    }

    func hang(_ color: CardColor) {
        cardAtRest = false
        let from = card.root.transform
        var pose = dragPose(color == .red ? -0.3 : 0.3)
        pose.translation += SIMD3(0, 0.03, 0.05)
        hangPose = pose
        animator.start("card", 0.18, .decelerate, done: { [self] in hanging = true }) { [self] t in
            card.root.transform = mix(from, pose, t)
        }
    }

    func flip(_ shown: Card) async {
        animator.finish("card")
        cardAtRest = false
        // The card hovers a little longer when there is more to lose.
        if excitement.suspense > 0 { await animator.wait("suspense", excitement.suspense) }
        hanging = false
        card.setFace(faceTexture(shown))
        let from = card.root.transform
        var middle = deckTop
        middle.translation += SIMD3(0, 0.05, 0.22)
        let turn = simd_quatf(angle: .pi, axis: [0, 1, 0])
        middle.rotation = grip.orientation * turn
        // Turn in two halves so the card always rotates the same way.
        let half = grip.orientation * simd_quatf(angle: .pi / 2, axis: [0, 1, 0])
        await animator.run("card", 0.42) { [self] t in
            var pose = mix(from, middle, t)
            pose.rotation = t < 0.5
                ? simd_slerp(from.rotation, half, t * 2)
                : simd_slerp(half, middle.rotation, t * 2 - 1)
            card.root.transform = pose
        }
    }

    func settle(correct: Bool, state: GameState) async {
        setMood(correct ? restingMood(state) : .smug)
        react(correct: correct)
        if correct {
            excitement.burst(from: card.root.position, streak: state.streak)
            setExcitement(state.streak, over: 0.9)
        } else {
            excitement.collapse()
            setExcitement(0, over: 0.25)
        }
        await animator.wait("hold", 0.65)
        let from = card.root.transform
        var target = Transform(rotation: Self.faceUp, translation: SIMD3(layout.discard))
        target.translation.y += Float(state.nextIndex) * layout.card.thickness
        await animator.run("card", 0.32) { [self] t in
            var pose = mix(from, target, t)
            pose.translation += SIMD3(0, 0.05, 0.12) * sin(t * .pi)
            card.root.transform = pose
        }
        pile.setCount(state.nextIndex)
        liftPile(state.nextIndex)
        pile.setFace(state.lastCard.flatMap(faceTexture))
        setDeck(state.cardsLeft)
    }

    func playEnding(_ status: GameStatus) async {
        switch status {
        case .playing: return
        case .escaped:
            setMood(.shocked)
            excitement.finale(at: gripPosition)
            await animator.wait("finale", 0.7)
            setExcitement(0, over: 1.8)
            await animator.run("ending", 1.8) { [self] t in showEscaped(t) }
            await glideCamera("escaped", 1.4)
        case .out:
            setMood(.smug)
            await animator.run("ending", 1.4, .linear) { [self] t in showOut(t) }
            await glideCamera("out", 1.0)
        }
    }

    // MARK: - Endings

    /// The jailor backs away, then both doors swing open and daylight floods in.
    private func showEscaped(_ t: Float) {
        let retreat = phase(t, 0, 0.4)
        let start = SIMD3<Float>(layout.placements["jailor"]!)
        jailor.position = start + SIMD3(1.05, 0, -0.35) * retreat
        reach.position = SIMD3(0.9, 0, -1.2) * retreat
        reach.isEnabled = retreat < 0.95
        card.root.isEnabled = false
        door.orientation = simd_quatf(angle: 1.75 * phase(t, 0.35, 0.8), axis: [0, 1, 0])
        exitDoor.orientation = simd_quatf(angle: 1.9 * phase(t, 0.55, 1), axis: [0, 1, 0])
        setLights(lamp: 1 - 0.4 * t, daylight: phase(t, 0.55, 1))
    }

    /// The jailor pockets the deck and the lamp flickers out.
    private func showOut(_ t: Float) {
        let retreat = phase(t, 0, 0.5)
        reach.position = SIMD3(0, -0.15, -0.9) * retreat
        reach.isEnabled = retreat < 0.95
        card.root.isEnabled = false
        let flicker = t > 0.6 && t < 0.9 && Int(t * 40) % 3 == 0
        setLights(lamp: t >= 0.9 || flicker ? 0.05 : 1, daylight: 0)
    }

    private func phase(_ t: Float, _ start: Float, _ end: Float) -> Float {
        Animator.Ease.smooth.apply(min(1, max(0, (t - start) / (end - start))))
    }

    // MARK: - Jailor

    private func restingMood(_ state: GameState) -> Mood { state.streak >= 7 ? .sweating : .neutral }

    private func setMood(_ mood: Mood) {
        self.mood = mood
        let worried = mood == .sweating || mood == .shocked
        jailorParts["mouthNeutral"]?.isEnabled = mood == .neutral
        jailorParts["mouthSmug"]?.isEnabled = mood == .smug
        jailorParts["mouthWorried"]?.isEnabled = worried
        jailorParts["sweat"]?.isEnabled = worried
        let browAngle: Float = mood == .smug ? -0.3 : worried ? 0.35 : 0
        jailorParts["browLeft"]?.orientation = simd_quatf(angle: browAngle, axis: [0, 0, 1])
        jailorParts["browRight"]?.orientation = simd_quatf(angle: -browAngle, axis: [0, 0, 1])
    }

    /// A laugh when the player is wrong, a small jerk of the head when they are right.
    private func react(correct: Bool) {
        guard let head = jailorParts["head"] else { return }
        let rest = Float(12 * 0.045)
        animator.start("head", correct ? 0.35 : 0.9, .linear) { t in
            let fade = 1 - t
            head.position.y = rest + (correct ? 0 : 0.03 * abs(sin(t * .pi * 5)) * fade)
            head.orientation = simd_quatf(angle: (correct ? 0.1 : -0.12) * sin(t * .pi), axis: [1, 0, 0])
        }
    }

    // MARK: - Cards and camera

    private var deckTop: Transform {
        let lift = SIMD3<Float>(0, 0, Float(max(deckCount - 1, 0)) * layout.card.thickness)
        return Transform(rotation: grip.orientation, translation: grip.position + grip.orientation.act(lift))
    }

    private func setDeck(_ count: Int) {
        deckCount = count
        deck.setCount(count - 1)
        fingers.position.z = Float(count - 52) * layout.card.thickness
        card.setFace(nil)
        card.setCount(1)
        card.root.isEnabled = count > 0
        card.root.transform = deckTop
        cardAtRest = true
    }

    private func liftPile(_ count: Int) {
        // Turned face up, a stack grows downwards, so raise it to stand on the hatch.
        pile.root.position.y = layout.discard[1] + Float(count) * layout.card.thickness
    }

    /// Where the card is when dragged by a fraction of the screen's width.
    private func dragPose(_ offset: Float) -> Transform {
        let top = deckTop
        let lift = min(1, abs(offset) * 12)
        let toCamera = normalize(eye - top.translation)
        let distance = length(eye - top.translation)
        let screenWidth = 2 * distance * tan(layout.fieldOfView * .pi / 360) * aspectRatio
        return Transform(
            rotation: grip.orientation * simd_quatf(angle: -offset * 0.6, axis: [0, 0, 1]),
            translation: top.translation + SIMD3(offset * screenWidth, 0, 0) + toCamera * 0.07 * lift
        )
    }

    /// Screen width divided by height.
    var aspectRatio: Float = 0.46

    private func faceTexture(_ card: Card) -> MaterialParameters.Texture? {
        try? VoxelEntities.texture(.cardFace(card, art: art))
    }

    private func pose(_ name: String) -> (position: SIMD3<Float>, target: SIMD3<Float>) {
        let camera = layout.cameras[name]!
        return (SIMD3(camera.position), SIMD3(camera.target))
    }

    private func moveCamera(_ name: String) {
        cameraPose = pose(name)
        aimCamera()
    }

    private func glideCamera(_ name: String, _ duration: Float) async {
        let from = cameraPose
        let to = pose(name)
        await animator.run("camera", reduceMotion ? 0.5 : duration, reduceMotion ? .linear : .smooth) { [self] t in
            if reduceMotion {
                setVeil(Double(t < 1 ? 1 - abs(2 * t - 1) : 0))
                cameraPose = t < 0.5 ? from : to
            } else {
                cameraPose = (simd_mix(from.position, to.position, .init(repeating: t)),
                              simd_mix(from.target, to.target, .init(repeating: t)))
            }
        }
    }
}

private func mix(_ a: Transform, _ b: Transform, _ t: Float) -> Transform {
    Transform(
        rotation: simd_slerp(a.rotation, b.rotation, min(1, max(0, t))),
        translation: simd_mix(a.translation, b.translation, .init(repeating: t))
    )
}
