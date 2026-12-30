package net.muhku.vankilapako.scene

import android.content.res.AssetManager
import android.view.SurfaceView
import com.google.android.filament.Texture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.muhku.vankilapako.game.Card
import net.muhku.vankilapako.game.CardColor
import net.muhku.vankilapako.game.GameState
import net.muhku.vankilapako.game.GameStatus
import net.muhku.vankilapako.game.Stage
import net.muhku.vankilapako.voxel.PixelImage
import net.muhku.vankilapako.voxel.VoxelAssets
import net.muhku.vankilapako.voxel.VoxelMesh

/** The prison: builds the 3D scene and plays the animations the game asks for. */
class GameScene private constructor(
    private val renderer: Renderer,
    assets: VoxelAssets,
    meshes: Map<String, Map<String, VoxelMesh>>,
    private val reduceMotion: () -> Boolean,
    /** With reduced motion, camera moves become fades through this callback (0 = clear, 1 = black). */
    private val setVeil: (Float) -> Unit,
) : Stage {
    private enum class Mood { NEUTRAL, SMUG, SWEATING, SHOCKED }

    private val layout = assets.layout
    private val art = assets.cards
    private val animator = Animator()
    private val faceTextures = HashMap<Card, Texture>()

    private val jailor = Node()
    private val jailorParts: Map<String, Node>
    private val reach = Node() // the arm, hand and deck, which move together
    private val fingers: Node
    private val grip = Node() // tilted so that cards face the player
    private val deck: CardNode
    private val card: CardNode
    private val pile: CardNode
    private val door = Node()
    private val exitDoor = Node()
    private val lamp = Node()
    private val bulb: Node

    private val lampLight: Light
    private val lampGlow: Light
    private val fill: Light
    private val daylight: Light
    private val excitement: Excitement
    private val gripPosition = Vec3(layout.hand.position)

    private var cameraPosition = Vec3(layout.cameras.getValue("intro").position)
    private var cameraTarget = Vec3(layout.cameras.getValue("intro").target)
    private var time = 0f
    private var lampLevel = 1f
    private var daylightLevel = 0f
    /** How far the camera has moved from "play" to "close". */
    private var creep = 0f
    private var cardAtRest = true
    private var hanging = false
    private var hangPose = Pose()
    private var mood = Mood.NEUTRAL
    private var deckCount = 0
    private var nextBlink = 2f

    init {
        val palette = renderer.texture(PixelImage.palette(assets.palette))
        val lit = renderer.litMaterial(palette)
        val glow = renderer.glowMaterial(palette)

        fun build(name: String, root: Node): Map<String, Node> {
            val model = assets.models.getValue(name)
            val parts = HashMap<String, Node>()
            for (part in model.parts) {
                val node = renderer.node(meshes.getValue(name).getValue(part.name), if (part.glow) glow else lit)
                node.pose = Pose(Vec3(part.pivot) * model.unit)
                node.enabled = !part.hidden
                (part.parent?.let(parts::get) ?: root).add(node)
                parts[part.name] = node
            }
            layout.placements[name]?.let { root.pose = Pose(Vec3(it)) }
            return parts
        }

        jailorParts = build("jailor", jailor)
        build("door", door)
        build("exitDoor", exitDoor)
        bulb = build("lamp", lamp).getValue("bulb")
        for (node in listOf(jailor, door, exitDoor, lamp)) renderer.root.add(node)
        for (name in listOf("bars", "backWall", "room", "outside")) build(name, renderer.root.add(Node()))

        // The arm points from the shoulder to the hand.
        val shoulder = Vec3(layout.shoulder)
        val handPosition = Vec3(layout.hand.position)
        val arm = reach.add(Node())
        build("arm", arm)
        arm.pose = Pose(shoulder, Quat.between(Vec3.Z, (handPosition - shoulder).normalized()))
        grip.pose = Pose(handPosition, Quat.turn(radians(layout.hand.tilt), Vec3.X))
        fingers = build("hand", grip.add(Node())).getValue("fingers")
        reach.add(grip)
        renderer.root.add(reach)

        val back = renderer.texture(PixelImage.cardBack(art))
        deck = CardNode(renderer, layout.card, art, back)
        card = CardNode(renderer, layout.card, art, back)
        pile = CardNode(renderer, layout.card, art, back)
        grip.add(deck.root)
        renderer.root.add(card.root)
        renderer.root.add(pile.root)

        val warm = Vec3(1f, 0.6f, 0.27f)
        renderer.ambientLight(Vec3(0.16f, 0.16f, 0.2f))
        lampLight = renderer.spotLight(Vec3(0.55f, 2.28f, 0.3f), Vec3(0f, 0.9f, 0.1f), warm, 50f, 85f, 8f, shadows = true)
        lampGlow = renderer.pointLight(Vec3(0.3f, 2.2f, 0.35f), warm, 5f)
        fill = renderer.spotLight(Vec3(-0.5f, 1.9f, 2.6f), Vec3(0f, 1.1f, 0.5f), Vec3(1f, 0.75f, 0.87f), 20f, 60f, 8f)
        daylight = renderer.spotLight(Vec3(0f, 2.6f, -3.8f), Vec3(0f, 0.6f, 0.6f), Vec3(1f, 0.91f, 0.64f), 40f, 70f, 14f)
        excitement = Excitement(renderer, layout.excitement, reduceMotion) { name, root -> build(name, root) }
        grip.add(excitement.halo)
        renderer.root.add(excitement.root)
        setDeck(52)
        pile.setCount(0)
    }

    private fun setLights(lamp: Float, daylight: Float) {
        lampLevel = lamp
        daylightLevel = daylight
    }

    private fun applyLights() {
        val lamp = lampLevel * excitement.lampBrightness
        lampLight.setIntensity(LAMP * lamp)
        lampGlow.setIntensity(GLOW * lamp)
        fill.setIntensity(FILL * (0.25f + 0.75f * lampLevel) * (1 - 0.8f * excitement.dim))
        daylight.setIntensity(DAYLIGHT * daylightLevel)
        bulb.enabled = lampLevel > 0.3f
    }

    // --- Every frame ---

    fun tick(seconds: Float, frameTimeNanos: Long) {
        val delta = seconds.coerceAtMost(0.1f)
        time += delta
        animator.tick(delta)
        excitement.tick(delta)
        applyLights()
        grip.pose = grip.pose.copy(position = gripPosition + excitement.handOffset)

        part("body").scale = Vec3(1f, 1 + 0.008f * sin(time * 2), 1f)
        part("keys").turn(0.12f * sin(time * 1.7f), Vec3.Z)
        lamp.turn(if (reduceMotion()) 0f else 0.03f * sin(time * 1.1f) + excitement.lampSway, Vec3.Z)
        if (time > nextBlink) nextBlink = time + 2 + Random.nextFloat() * 3
        part("eyelids").enabled = nextBlink - time < 0.12f
        if (mood == Mood.SWEATING || mood == Mood.SHOCKED) {
            val sweat = part("sweat")
            val position = sweat.pose.position
            sweat.pose = Pose(position.copy(y = (9 - 3 * (time * 0.7f % 1)) * JAILOR_UNIT))
        }
        if (cardAtRest) card.root.pose = deckTop
        if (hanging) {
            card.root.pose = hangPose.copy(position = hangPose.position + Vec3.Y * (0.006f * sin(time * 5)))
        }
        val shake = excitement.cameraOffset
        val creepTarget = (cameraTarget("close") - cameraTarget("play")) * creep
        renderer.aimCamera(eye + shake, cameraTarget + creepTarget + shake * 0.5f)
        renderer.draw(frameTimeNanos)
    }

    private fun cameraPlace(name: String) = Vec3(layout.cameras.getValue(name).position)
    private fun cameraTarget(name: String) = Vec3(layout.cameras.getValue(name).target)
    private val eye get() = cameraPosition + (cameraPlace("close") - cameraPlace("play")) * creep

    private fun setExcitement(level: Int, duration: Float) {
        excitement.set(level)
        val (from, to) = creep to excitement.creep
        animator.start("creep", duration) { creep = from + (to - from) * it }
    }

    suspend fun awaitReady() = renderer.ready.await()

    fun destroy() = renderer.destroy()

    // --- Stage ---

    override fun setUp(state: GameState) {
        animator.cancelAll()
        hanging = false
        creep = 0f
        excitement.set(if (state.status == GameStatus.PLAYING) state.streak else 0)
        setVeil(0f)
        jailor.pose = Pose(Vec3(layout.placements.getValue("jailor")))
        reach.pose = Pose()
        reach.enabled = true
        door.turn(0f, Vec3.Y)
        exitDoor.turn(0f, Vec3.Y)
        setLights(1f, 0f)
        setDeck(state.cardsLeft)
        setPile(state)
        setMood(restingMood(state))
        when (state.status) {
            GameStatus.PLAYING -> moveCamera("intro")
            GameStatus.ESCAPED -> { showEscaped(1f); moveCamera("escaped"); setMood(Mood.SHOCKED) }
            GameStatus.OUT -> { showOut(1f); moveCamera("out"); setMood(Mood.SMUG) }
        }
    }

    override suspend fun playIntro() {
        animator.wait("introPause", if (reduceMotion()) 0.6f else 1.3f)
        glideCamera("play", 1.6f)
        setExcitement(excitement.level, 0.8f)
    }

    override fun skipIntro() {
        animator.finish("introPause")
        animator.finish("camera")
    }

    override fun drag(offset: Float) {
        animator.cancel("card")
        cardAtRest = false
        card.root.pose = dragPose(offset)
    }

    override fun springBack() {
        animator.cancel("card") // Ends an unfinished hang, which would otherwise start hovering.
        hanging = false
        val from = card.root.pose
        animator.start("card", 0.3f, Ease.OVERSHOOT, { cardAtRest = !hanging }) { card.root.pose = Pose.mix(from, deckTop, it) }
    }

    override fun hang(color: CardColor) {
        cardAtRest = false
        val from = card.root.pose
        val dragged = dragPose(if (color == CardColor.RED) -0.3f else 0.3f)
        val pose = dragged.copy(position = dragged.position + Vec3(0f, 0.03f, 0.05f))
        hangPose = pose
        animator.start("card", 0.18f, Ease.DECELERATE, { hanging = true }) { card.root.pose = Pose.mix(from, pose, it) }
    }

    override suspend fun flip(shown: Card) {
        animator.finish("card")
        cardAtRest = false
        // The card hovers a little longer when there is more to lose.
        if (excitement.suspense > 0) animator.wait("suspense", excitement.suspense)
        hanging = false
        card.setFace(faceTexture(shown))
        val from = card.root.pose
        val grip = grip.pose.rotation
        val middle = Pose(deckTop.position + Vec3(0f, 0.05f, 0.22f), grip * Quat.turn(HALF_TURN, Vec3.Y))
        // Turn in two halves so the card always rotates the same way.
        val half = grip * Quat.turn(HALF_TURN / 2, Vec3.Y)
        animator.run("card", 0.42f) { t ->
            val rotation = if (t < 0.5f) {
                Quat.slerp(from.rotation, half, t * 2)
            } else {
                Quat.slerp(half, middle.rotation, t * 2 - 1)
            }
            card.root.pose = Pose(Vec3.mix(from.position, middle.position, t), rotation)
        }
    }

    override suspend fun settle(correct: Boolean, state: GameState) {
        setMood(if (correct) restingMood(state) else Mood.SMUG)
        react(correct)
        if (correct) {
            excitement.burst(card.root.pose.position, state.streak)
            setExcitement(state.streak, 0.9f)
        } else {
            excitement.collapse()
            setExcitement(0, 0.25f)
        }
        animator.wait("hold", 0.65f)
        val from = card.root.pose
        val target = Pose(pileTop(state.nextIndex), FACE_UP)
        animator.run("card", 0.32f) { t ->
            val pose = Pose.mix(from, target, t)
            card.root.pose = pose.copy(position = pose.position + Vec3(0f, 0.05f, 0.12f) * sin(t * HALF_TURN))
        }
        setPile(state)
        setDeck(state.cardsLeft)
    }

    override suspend fun playEnding(status: GameStatus) {
        when (status) {
            GameStatus.PLAYING -> return
            GameStatus.ESCAPED -> {
                setMood(Mood.SHOCKED)
                excitement.finale(gripPosition)
                animator.wait("finale", 0.7f)
                setExcitement(0, 1.8f)
                animator.run("ending", 1.8f) { showEscaped(it) }
                glideCamera("escaped", 1.4f)
            }
            GameStatus.OUT -> {
                setMood(Mood.SMUG)
                animator.run("ending", 1.4f, Ease.LINEAR) { showOut(it) }
                glideCamera("out", 1f)
            }
        }
    }

    // --- Endings ---

    /** The jailor backs away, then both doors swing open and daylight floods in. */
    private fun showEscaped(t: Float) {
        val retreat = phase(t, 0f, 0.4f)
        jailor.pose = Pose(Vec3(layout.placements.getValue("jailor")) + Vec3(1.05f, 0f, -0.35f) * retreat)
        reach.pose = Pose(Vec3(0.9f, 0f, -1.2f) * retreat)
        reach.enabled = retreat < 0.95f
        card.root.enabled = false
        door.turn(1.75f * phase(t, 0.35f, 0.8f), Vec3.Y)
        exitDoor.turn(1.9f * phase(t, 0.55f, 1f), Vec3.Y)
        setLights(1 - 0.4f * t, phase(t, 0.55f, 1f))
    }

    /** The jailor pockets the deck and the lamp flickers out. */
    private fun showOut(t: Float) {
        val retreat = phase(t, 0f, 0.5f)
        reach.pose = Pose(Vec3(0f, -0.15f, -0.9f) * retreat)
        reach.enabled = retreat < 0.95f
        card.root.enabled = false
        val flicker = t > 0.6f && t < 0.9f && (t * 40).toInt() % 3 == 0
        setLights(if (t >= 0.9f || flicker) 0.05f else 1f, 0f)
    }

    private fun phase(t: Float, start: Float, end: Float) =
        Ease.SMOOTH.apply(((t - start) / (end - start)).coerceIn(0f, 1f))

    // --- Jailor ---

    private fun part(name: String) = jailorParts.getValue(name)

    private fun restingMood(state: GameState) = if (state.streak >= 7) Mood.SWEATING else Mood.NEUTRAL

    private fun setMood(mood: Mood) {
        this.mood = mood
        val worried = mood == Mood.SWEATING || mood == Mood.SHOCKED
        part("mouthNeutral").enabled = mood == Mood.NEUTRAL
        part("mouthSmug").enabled = mood == Mood.SMUG
        part("mouthWorried").enabled = worried
        part("sweat").enabled = worried
        val browAngle = if (mood == Mood.SMUG) -0.3f else if (worried) 0.35f else 0f
        part("browLeft").turn(browAngle, Vec3.Z)
        part("browRight").turn(-browAngle, Vec3.Z)
    }

    /** A laugh when the player is wrong, a small jerk of the head when they are right. */
    private fun react(correct: Boolean) {
        val head = part("head")
        val rest = 12 * JAILOR_UNIT
        animator.start("head", if (correct) 0.35f else 0.9f, Ease.LINEAR) { t ->
            val hop = if (correct) 0f else 0.03f * abs(sin(t * HALF_TURN * 5)) * (1 - t)
            val nod = (if (correct) 0.1f else -0.12f) * sin(t * HALF_TURN)
            head.pose = Pose(Vec3(0f, rest + hop, 0f), Quat.turn(nod, Vec3.X))
        }
    }

    // --- Cards and camera ---

    private val deckTop: Pose
        get() {
            val lift = Vec3.Z * (maxOf(deckCount - 1, 0) * layout.card.thickness)
            return Pose(grip.pose.position + grip.pose.rotation.rotate(lift), grip.pose.rotation)
        }

    private fun setDeck(count: Int) {
        deckCount = count
        deck.setCount(count - 1)
        fingers.pose = Pose(Vec3.Z * ((count - 52) * layout.card.thickness))
        card.setFace(null)
        card.setCount(1)
        card.root.enabled = count > 0
        card.root.pose = deckTop
        cardAtRest = true
    }

    /** Turned face up, a stack grows downwards, so it is raised to stand on the hatch. */
    private fun pileTop(count: Int) = Vec3(layout.discard) + Vec3.Y * (count * layout.card.thickness)

    private fun setPile(state: GameState) {
        pile.setCount(state.nextIndex)
        pile.setFace(state.lastCard?.let(::faceTexture))
        pile.root.pose = Pose(pileTop(state.nextIndex), FACE_UP)
    }

    /** Where the card is when dragged by a fraction of the screen's width. */
    private fun dragPose(offset: Float): Pose {
        val top = deckTop
        val toCamera = eye - top.position
        val screenWidth = 2 * toCamera.length * tan(radians(layout.fieldOfView) / 2) * renderer.aspectRatio
        val lift = (abs(offset) * 12).coerceAtMost(1f)
        return Pose(
            top.position + Vec3.X * (offset * screenWidth) + toCamera.normalized() * (0.07f * lift),
            grip.pose.rotation * Quat.turn(-offset * 0.6f, Vec3.Z),
        )
    }

    private fun faceTexture(card: Card) = faceTextures.getOrPut(card) { renderer.texture(PixelImage.cardFace(card, art)) }

    private fun moveCamera(name: String) {
        val place = layout.cameras.getValue(name)
        cameraPosition = Vec3(place.position)
        cameraTarget = Vec3(place.target)
    }

    private suspend fun glideCamera(name: String, duration: Float) {
        val (fromPosition, fromTarget) = cameraPosition to cameraTarget
        val place = layout.cameras.getValue(name)
        val fade = reduceMotion()
        animator.run("camera", if (fade) 0.5f else duration, if (fade) Ease.LINEAR else Ease.SMOOTH) { t ->
            if (fade) setVeil(if (t < 1) 1 - abs(2 * t - 1) else 0f)
            val progress = if (!fade) t else if (t < 0.5f) 0f else 1f
            cameraPosition = Vec3.mix(fromPosition, Vec3(place.position), progress)
            cameraTarget = Vec3.mix(fromTarget, Vec3(place.target), progress)
        }
    }

    companion object {
        private const val HALF_TURN = PI.toFloat()
        private const val JAILOR_UNIT = 0.045f
        private const val LAMP = 9f
        private const val GLOW = 3f
        private const val FILL = 4.5f
        private const val DAYLIGHT = 40f
        private val FACE_UP = Quat.turn(-HALF_TURN / 2, Vec3.X) * Quat.turn(HALF_TURN, Vec3.Y)

        private fun radians(degrees: Float) = degrees * HALF_TURN / 180

        private fun Node.turn(angle: Float, axis: Vec3) { pose = pose.copy(rotation = Quat.turn(angle, axis)) }

        /** Prepares the meshes in the background, then builds the scene on the main thread. */
        suspend fun create(
            files: AssetManager,
            surface: SurfaceView,
            reduceMotion: () -> Boolean,
            setVeil: (Float) -> Unit,
        ): GameScene {
            val (assets, meshes) = withContext(Dispatchers.Default) {
                val assets = VoxelAssets { name -> files.open(name).use { it.readBytes().decodeToString() } }
                val palette = assets.palette.withIndex().associate { (i, color) -> color.name to i }
                assets to assets.models.mapValues { (_, model) ->
                    model.parts.associate { it.name to VoxelMesh(it, model.unit, palette) }
                }
            }
            return GameScene(Renderer(files, surface, assets.layout.fieldOfView), assets, meshes, reduceMotion, setVeil)
        }
    }
}
