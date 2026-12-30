import RealityKit
import UIKit

/// Everything that builds up with the streak: sparks, embers, trembling, the heartbeat and lightning.
@MainActor
final class Excitement {
    private struct Particle {
        let entity: Entity
        var position = SIMD3<Float>.zero
        var velocity = SIMD3<Float>.zero
        var age: Float = 0
        var life: Float = 0 // 0 = not in use
        var spin: Float = 0
    }

    /// Fast flashing can trigger seizures. Flashes are never closer together than this, in seconds.
    static let shortestFlashGap: Float = 0.6

    let root = Entity()
    /// Belongs under the deck, flat on the palm.
    let halo: Entity
    /// Leaves out movement and flashes.
    var calm = false

    private(set) var level = 0
    private(set) var handOffset = SIMD3<Float>.zero
    private(set) var cameraOffset = SIMD3<Float>.zero
    private(set) var lampSway: Float = 0
    private(set) var lampBrightness: Float = 1

    private let levels: [ExcitementLevel]
    private var sparks: [Particle] = []
    private var embers: [Particle] = []
    private let bolts: [Entity]
    private let flashLight = PointLight()
    private let glowLight = PointLight()

    private var time: Float = 0
    private var flash: Float = 0
    private var sinceFlash: Float = 10
    private var nextStrike: Float = 1
    private var nextStraySpark: Float = 0
    private var shake: Float = 0
    /// How much of the light is lost, from 0 to 1.
    private(set) var dim: Float = 0
    private var beatPhase: Float = 0

    private static let flashBrightness: Float = 120_000
    private static let glowBrightness: Float = 9_000

    init(build: VoxelEntities, levels: [ExcitementLevel]) throws {
        self.levels = levels
        halo = try build.model("halo").root
        halo.position.z = 0.001
        halo.isEnabled = false
        bolts = try ["bolt1", "bolt2", "bolt3"].map { try build.model($0).root }
        let spark = try build.model("spark").root
        let ember = try build.model("ember").root
        sparks = (0..<60).map { _ in Particle(entity: spark.clone(recursive: true)) }
        embers = (0..<40).map { _ in Particle(entity: ember.clone(recursive: true)) }
        for entity in bolts + (sparks + embers).map(\.entity) {
            entity.isEnabled = false
            root.addChild(entity)
        }
        flashLight.light.color = UIColor(red: 0.75, green: 0.87, blue: 1, alpha: 1)
        flashLight.light.attenuationRadius = 7
        flashLight.position = [0, 2.2, -0.9]
        glowLight.light.color = UIColor(red: 1, green: 0.72, blue: 0.25, alpha: 1)
        glowLight.light.attenuationRadius = 1.6
        glowLight.position = [0, 1.15, 0.45]
        flashLight.light.intensity = 0
        glowLight.light.intensity = 0
        root.addChild(flashLight)
        root.addChild(glowLight)
    }

    private var now: ExcitementLevel { levels[level] }
    var creep: Float { calm ? 0 : now.creep }
    var suspense: Float { now.suspense }

    func set(_ level: Int) {
        self.level = min(max(level, 0), levels.count - 1)
        nextStrike = 0.9
    }

    /// Sparks from a correct card.
    func burst(from position: SIMD3<Float>, streak: Int) {
        guard !calm else { return }
        throwSparks(levels[min(streak, levels.count - 1)].sparks, from: position, speed: 0.7 + 0.09 * Float(streak))
    }

    /// Everything stops after a wrong guess, with a jolt that is harder the further the player had come.
    func collapse() {
        if !calm, level >= 5 { shake = 0.007 * Float(level - 3) }
        for i in sparks.indices { stop(&sparks[i]) }
        for i in embers.indices { stop(&embers[i]) }
        flash = 0
    }

    func finale(at position: SIMD3<Float>) {
        guard !calm else { return }
        throwSparks(60, from: position + [0, 0, 0.15], speed: 1.9)
        strike(large: true)
        shake = 0.03
    }

    func tick(_ delta: Float) {
        time += delta
        sinceFlash += delta
        moveParticles(delta)
        emitEmbers()
        tremble(delta)
        beat(delta)
        lightning(delta)

        dim += (now.dim - dim) * min(1, delta * 4)
        let flicker = calm ? 0 : now.sway * 0.16 * max(0, sin(time * 9) * sin(time * 5.3) * sin(time * 2.1))
        lampBrightness = (1 - dim) * (1 - flicker)
        lampSway = calm ? 0 : now.sway * 0.13 * sin(time * 2.6)
    }

    // MARK: - Movement

    private func tremble(_ delta: Float) {
        let size = calm ? 0 : now.tremble
        handOffset = SIMD3(sin(time * 47) + sin(time * 31), sin(time * 53) + sin(time * 29), 0) * size * 0.5
        shake = max(0, shake - shake * delta * 6)
        cameraOffset = SIMD3(sin(time * 61), sin(time * 73), 0) * shake
    }

    private func beat(_ delta: Float) {
        halo.isEnabled = now.glow > 0
        guard now.glow > 0 else {
            glowLight.light.intensity = 0
            return
        }
        beatPhase = (beatPhase + delta * now.pulse).truncatingRemainder(dividingBy: 1)
        // Two thumps, like a heart. When calm, a steady glow.
        let thump = exp(-9 * beatPhase) + (beatPhase > 0.25 ? 0.7 * exp(-9 * (beatPhase - 0.25)) : 0)
        let strength = calm ? 0.6 : min(1, thump)
        halo.scale = SIMD3(1.02 + 0.24 * now.glow * strength, 1.05 + 0.17 * now.glow * strength, 0.05)
        glowLight.light.intensity = Self.glowBrightness * now.glow * (0.35 + 0.65 * strength)
    }

    // MARK: - Lightning

    private func lightning(_ delta: Float) {
        flash = max(0, flash - delta * 3.2)
        flashLight.light.intensity = Self.flashBrightness * flash * flash
        if flash < 0.35 { for bolt in bolts { bolt.isEnabled = false } }
        guard now.lightning > 0, !calm else { return }
        nextStrike -= delta
        if nextStrike <= 0 {
            strike(large: false)
            nextStrike = now.lightning * .random(in: 0.7...1.3)
        }
        if now.near {
            nextStraySpark -= delta
            if nextStraySpark <= 0 {
                nextStraySpark = .random(in: 0.12...0.35)
                let side: Float = Bool.random() ? 1 : -1
                throwSparks(4, from: [side * .random(in: 0.13...0.2), .random(in: 0.95...1.3), 0.85], speed: 0.6)
            }
        }
    }

    private func strike(large: Bool) {
        guard sinceFlash >= Self.shortestFlashGap else { return }
        sinceFlash = 0
        flash = 1
        let shuffled = bolts.shuffled()
        let side: Float = Bool.random() ? 1 : -1
        // Behind the jailor, beside the head.
        place(shuffled[0], at: [side * .random(in: 0.43...0.48), 0, -0.95], size: 0.9)
        if large || now.near {
            // In front of the jailor, beside the deck.
            place(shuffled[1], at: [-side * .random(in: 0.16...0.2), 0.8, 0.6], size: 0.34)
        }
        if large { place(shuffled[2], at: [side * 0.18, 0.8, 0.62], size: 0.34) }
    }

    private func place(_ bolt: Entity, at position: SIMD3<Float>, size: Float) {
        bolt.position = position
        bolt.scale = SIMD3(repeating: size)
        bolt.isEnabled = true
    }

    // MARK: - Particles

    private func throwSparks(_ count: Int, from position: SIMD3<Float>, speed: Float) {
        var left = count
        for i in sparks.indices where left > 0 && sparks[i].life == 0 {
            left -= 1
            let angle = Float.random(in: 0...(2 * .pi))
            let push = speed * .random(in: 0.4...1)
            sparks[i].position = position + SIMD3(cos(angle) * 0.06, sin(angle) * 0.08, 0.02)
            sparks[i].velocity = SIMD3(cos(angle) * push, sin(angle) * push + 0.35, .random(in: -0.1...0.35))
            sparks[i].age = 0
            sparks[i].life = .random(in: 0.45...0.95)
            sparks[i].spin = .random(in: -12...12)
        }
    }

    private func emitEmbers() {
        for i in embers.indices.prefix(now.embers) where embers[i].life == 0 {
            // Spread over time, so that they don't all rise together.
            guard Float.random(in: 0...1) < 0.03 else { continue }
            let side: Float = Bool.random() ? 1 : -1
            embers[i].position = [side * .random(in: 0.06...0.27), .random(in: 0.75...1.0), .random(in: 0.7...0.95)]
            embers[i].velocity = [.random(in: -0.03...0.03), .random(in: 0.14...0.3), 0]
            embers[i].age = 0
            embers[i].life = .random(in: 1.6...2.8)
            embers[i].spin = .random(in: -3...3)
        }
    }

    private func moveParticles(_ delta: Float) {
        for i in sparks.indices where sparks[i].life > 0 {
            sparks[i].velocity.y -= 2.6 * delta
            move(&sparks[i], delta, size: 1)
        }
        for i in embers.indices where embers[i].life > 0 {
            embers[i].velocity.x += 0.25 * sin(time * 2 + Float(i)) * delta
            move(&embers[i], delta, size: 1.1)
        }
    }

    private func move(_ particle: inout Particle, _ delta: Float, size: Float) {
        particle.age += delta
        guard particle.age < particle.life else { return stop(&particle) }
        particle.position += particle.velocity * delta
        particle.entity.isEnabled = true
        particle.entity.transform = Transform(
            scale: SIMD3(repeating: size * (1 - particle.age / particle.life)),
            rotation: simd_quatf(angle: particle.spin * particle.age, axis: normalize([0.4, 0.5, 1])),
            translation: particle.position
        )
    }

    private func stop(_ particle: inout Particle) {
        particle.life = 0
        particle.entity.isEnabled = false
    }
}
