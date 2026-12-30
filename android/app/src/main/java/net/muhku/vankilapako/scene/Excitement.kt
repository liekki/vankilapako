package net.muhku.vankilapako.scene

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import net.muhku.vankilapako.voxel.ExcitementLevel

/** Everything that builds up with the streak: sparks, embers, trembling, the heartbeat and lightning. */
class Excitement(
    renderer: Renderer,
    private val levels: List<ExcitementLevel>,
    /** Leaves out movement and flashes. */
    private val isCalm: () -> Boolean,
    private val build: (name: String, root: Node) -> Unit,
) {
    private class Particle(val node: Node) {
        var position = Vec3.ZERO
        var velocity = Vec3.ZERO
        var age = 0f
        var life = 0f // 0 = not in use
        var spin = 0f

        fun stop() {
            life = 0f
            node.enabled = false
        }
    }

    val root = Node()
    /** Belongs under the deck, flat on the palm. */
    val halo = Node()

    var level = 0
        private set
    var handOffset = Vec3.ZERO
        private set
    var cameraOffset = Vec3.ZERO
        private set
    var lampSway = 0f
        private set
    var lampBrightness = 1f
        private set
    /** How much of the light is lost, from 0 to 1. */
    var dim = 0f
        private set

    private fun make(name: String) = root.add(Node()).also {
        build(name, it)
        it.enabled = false
    }

    private val bolts = listOf("bolt1", "bolt2", "bolt3").map(::make)
    private val sparks = List(60) { Particle(make("spark")) }
    private val embers = List(40) { Particle(make("ember")) }
    private val flashLight = renderer.pointLight(Vec3(0f, 2.2f, -0.9f), Vec3(0.52f, 0.73f, 1f), 7f)
    private val glowLight = renderer.pointLight(Vec3(0f, 1.15f, 0.45f), Vec3(1f, 0.48f, 0.05f), 1.6f)

    private var calm = false
    private var time = 0f
    private var flash = 0f
    private var sinceFlash = 10f
    private var nextStrike = 1f
    private var nextStraySpark = 0f
    private var shake = 0f
    private var beatPhase = 0f

    init {
        build("halo", halo)
        halo.pose = Pose(Vec3(0f, 0f, 0.001f))
        halo.enabled = false
    }

    private val now get() = levels[level]
    val creep get() = if (isCalm()) 0f else now.creep
    val suspense get() = now.suspense

    fun set(level: Int) {
        this.level = level.coerceIn(levels.indices)
        nextStrike = 0.9f
    }

    /** Sparks from a correct card. */
    fun burst(from: Vec3, streak: Int) {
        if (!isCalm()) throwSparks(levels[streak.coerceIn(levels.indices)].sparks, from, 0.7f + 0.09f * streak)
    }

    /** Everything stops after a wrong guess, with a jolt that is harder the further the player had come. */
    fun collapse() {
        if (!isCalm() && level >= 5) shake = 0.007f * (level - 3)
        (sparks + embers).forEach { it.stop() }
        flash = 0f
    }

    fun finale(at: Vec3) {
        if (isCalm()) return
        throwSparks(60, at + Vec3(0f, 0f, 0.15f), 1.9f)
        strike(large = true)
        shake = 0.03f
    }

    fun tick(delta: Float) {
        calm = isCalm()
        time += delta
        sinceFlash += delta
        moveParticles(delta)
        emitEmbers()
        tremble(delta)
        beat(delta)
        lightning(delta)

        dim += (now.dim - dim) * (delta * 4).coerceAtMost(1f)
        val flicker = if (calm) 0f else now.sway * 0.16f * (sin(time * 9) * sin(time * 5.3f) * sin(time * 2.1f)).coerceAtLeast(0f)
        lampBrightness = (1 - dim) * (1 - flicker)
        lampSway = if (calm) 0f else now.sway * 0.13f * sin(time * 2.6f)
    }

    // --- Movement ---

    private fun tremble(delta: Float) {
        val size = if (calm) 0f else now.tremble
        handOffset = Vec3(sin(time * 47) + sin(time * 31), sin(time * 53) + sin(time * 29), 0f) * (size * 0.5f)
        shake = (shake - shake * delta * 6).coerceAtLeast(0f)
        cameraOffset = Vec3(sin(time * 61), sin(time * 73), 0f) * shake
    }

    private fun beat(delta: Float) {
        val glow = now.glow
        halo.enabled = glow > 0
        if (glow <= 0) return glowLight.setIntensity(0f)
        beatPhase = (beatPhase + delta * now.pulse) % 1
        // Two thumps, like a heart. When calm, a steady glow.
        val thump = exp(-9 * beatPhase) + if (beatPhase > 0.25f) 0.7f * exp(-9 * (beatPhase - 0.25f)) else 0f
        val strength = if (calm) 0.6f else thump.coerceAtMost(1f)
        halo.scale = Vec3(1.02f + 0.24f * glow * strength, 1.05f + 0.17f * glow * strength, 0.05f)
        glowLight.setIntensity(GLOW * glow * (0.35f + 0.65f * strength))
    }

    // --- Lightning ---

    private fun lightning(delta: Float) {
        flash = (flash - delta * 3.2f).coerceAtLeast(0f)
        flashLight.setIntensity(FLASH * flash * flash)
        if (flash < 0.35f) bolts.forEach { it.enabled = false }
        if (now.lightning <= 0 || calm) return
        nextStrike -= delta
        if (nextStrike <= 0) {
            strike(large = false)
            nextStrike = now.lightning * between(0.7f, 1.3f)
        }
        if (now.near) {
            nextStraySpark -= delta
            if (nextStraySpark <= 0) {
                nextStraySpark = between(0.12f, 0.35f)
                throwSparks(4, Vec3(side() * between(0.13f, 0.2f), between(0.95f, 1.3f), 0.85f), 0.6f)
            }
        }
    }

    private fun strike(large: Boolean) {
        if (sinceFlash < SHORTEST_FLASH_GAP) return
        sinceFlash = 0f
        flash = 1f
        val (first, second, third) = bolts.shuffled()
        val side = side()
        // Behind the jailor, beside the head.
        place(first, Vec3(side * between(0.43f, 0.48f), 0f, -0.95f), 0.9f)
        // In front of the jailor, beside the deck.
        if (large || now.near) place(second, Vec3(-side * between(0.16f, 0.2f), 0.8f, 0.6f), 0.34f)
        if (large) place(third, Vec3(side * 0.18f, 0.8f, 0.62f), 0.34f)
    }

    private fun place(bolt: Node, position: Vec3, size: Float) {
        bolt.pose = Pose(position)
        bolt.scale = Vec3(size, size, size)
        bolt.enabled = true
    }

    // --- Particles ---

    private fun throwSparks(count: Int, from: Vec3, speed: Float) {
        for (spark in sparks.filter { it.life == 0f }.take(count)) {
            val angle = between(0f, 2 * PI.toFloat())
            val push = speed * between(0.4f, 1f)
            spark.position = from + Vec3(cos(angle) * 0.06f, sin(angle) * 0.08f, 0.02f)
            spark.velocity = Vec3(cos(angle) * push, sin(angle) * push + 0.35f, between(-0.1f, 0.35f))
            spark.age = 0f
            spark.life = between(0.45f, 0.95f)
            spark.spin = between(-12f, 12f)
        }
    }

    private fun emitEmbers() {
        for (ember in embers.take(now.embers)) {
            // Spread over time, so that they don't all rise together.
            if (ember.life > 0 || Random.nextFloat() >= 0.03f) continue
            ember.position = Vec3(side() * between(0.06f, 0.27f), between(0.75f, 1f), between(0.7f, 0.95f))
            ember.velocity = Vec3(between(-0.03f, 0.03f), between(0.14f, 0.3f), 0f)
            ember.age = 0f
            ember.life = between(1.6f, 2.8f)
            ember.spin = between(-3f, 3f)
        }
    }

    private fun moveParticles(delta: Float) {
        for (spark in sparks) if (spark.life > 0) {
            spark.velocity -= Vec3.Y * (2.6f * delta)
            move(spark, delta, 1f)
        }
        for ((i, ember) in embers.withIndex()) if (ember.life > 0) {
            ember.velocity += Vec3.X * (0.25f * sin(time * 2 + i) * delta)
            move(ember, delta, 1.1f)
        }
    }

    private fun move(particle: Particle, delta: Float, size: Float) = particle.run {
        age += delta
        if (age >= life) return@run stop()
        position += velocity * delta
        val scale = size * (1 - age / life)
        node.enabled = true
        node.pose = Pose(position, Quat.turn(spin * age, SPIN_AXIS))
        node.scale = Vec3(scale, scale, scale)
    }

    private companion object {
        /** Fast flashing can trigger seizures. Flashes are never closer together than this, in seconds. */
        const val SHORTEST_FLASH_GAP = 0.6f
        const val FLASH = 34f
        const val GLOW = 1.6f
        val SPIN_AXIS = Vec3(0.4f, 0.5f, 1f).normalized()

        fun between(low: Float, high: Float) = low + Random.nextFloat() * (high - low)
        fun side() = if (Random.nextBoolean()) 1f else -1f
    }
}
