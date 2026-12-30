package net.muhku.vankilapako.scene

import android.content.res.AssetManager
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.RenderableManager.PrimitiveType
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.VertexBuffer.AttributeType
import com.google.android.filament.VertexBuffer.VertexAttribute
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CompletableDeferred
import net.muhku.vankilapako.voxel.PixelImage
import net.muhku.vankilapako.voxel.VoxelMesh

/** A lamp whose brightness can change. Intensity is in candela, with exposure fixed at 1. */
class Light(private val manager: LightManager, private val entity: Int) {
    fun setIntensity(candela: Float) = manager.setIntensityCandela(manager.getInstance(entity), candela)
}

/** Everything that talks to Filament: meshes, textures, lights and drawing to the screen. */
class Renderer(assets: AssetManager, surfaceView: SurfaceView, private val fieldOfView: Float) {
    private val engine = Engine.Builder().backend(Engine.Backend.OPENGL).build()
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val camera = engine.createCamera(engine.entityManager.create())
    private val displayHelper = DisplayHelper(surfaceView.context)
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var swapChain: SwapChain? = null
    private val lit = material(assets, "lit")
    private val glow = material(assets, "glow")
    private val visible = HashMap<Int, Boolean>()
    private val meshes = mutableListOf<Int>()
    private val materials = mutableListOf<MaterialInstance>()

    private var framesDrawn = 0

    /** Completes once the scene is really on screen: compiling shaders can delay the first frame by seconds. */
    val ready = CompletableDeferred<Unit>()

    val root = Node()
    var aspectRatio = 0.46f
        private set

    init {
        view.scene = scene
        view.camera = camera
        view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply { enabled = true }
        camera.setExposure(1f)
        scene.skybox = null
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let(engine::destroySwapChain)
                swapChain = engine.createSwapChain(surface)
                displayHelper.attach(renderer, surfaceView.display)
            }

            override fun onDetachedFromSurface() {
                displayHelper.detach()
                swapChain?.let(engine::destroySwapChain)
                engine.flushAndWait()
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                aspectRatio = width.toFloat() / height
                view.viewport = Viewport(0, 0, width, height)
                camera.setProjection(fieldOfView.toDouble(), aspectRatio.toDouble(), 0.05, 30.0, Camera.Fov.VERTICAL)
            }
        }
        uiHelper.attachTo(surfaceView)
    }

    fun aimCamera(position: Vec3, target: Vec3) = camera.lookAt(
        position.x.toDouble(), position.y.toDouble(), position.z.toDouble(),
        target.x.toDouble(), target.y.toDouble(), target.z.toDouble(), 0.0, 1.0, 0.0,
    )

    fun draw(frameTimeNanos: Long) {
        place(root, null, true)
        val target = swapChain ?: return
        if (uiHelper.isReadyToRender && renderer.beginFrame(target, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
            // Filament skips frames while the graphics driver is behind, so a few drawn ones mean it has caught up.
            if (++framesDrawn == 4) ready.complete(Unit)
        }
    }

    /** Meshes must go before their materials. Destroying the engine then frees everything else. */
    fun destroy() {
        uiHelper.detach()
        meshes.forEach(engine::destroyEntity)
        materials.forEach(engine::destroyMaterialInstance)
        engine.destroyMaterial(lit)
        engine.destroyMaterial(glow)
        engine.destroy()
    }

    private fun place(node: Node, parent: FloatArray?, parentVisible: Boolean) {
        val shown = parentVisible && node.enabled
        val matrix = node.matrix(parent)
        node.entity?.let { entity ->
            if (visible[entity] != shown) {
                visible[entity] = shown
                if (shown) scene.addEntity(entity) else scene.remove(entity)
            }
            if (shown) engine.transformManager.run { setTransform(getInstance(entity), matrix) }
        }
        for (child in node.children) place(child, matrix, shown)
    }

    // --- Materials and textures ---

    private fun material(assets: AssetManager, name: String): Material {
        val bytes = assets.open("materials/$name.filamat").use { it.readBytes() }
        return Material.Builder().payload(directBuffer(bytes.size).apply { put(bytes); flip() }, bytes.size).build(engine)
    }

    fun litMaterial(texture: Texture) = instance(lit, texture)
    fun glowMaterial(texture: Texture) = instance(glow, texture)

    private fun instance(material: Material, texture: Texture) = material.createInstance().also {
        materials += it
        setTexture(it, texture)
    }

    fun setTexture(material: MaterialInstance, texture: Texture) = material.setParameter(
        "colors",
        texture,
        TextureSampler(TextureSampler.MinFilter.NEAREST, TextureSampler.MagFilter.NEAREST, TextureSampler.WrapMode.CLAMP_TO_EDGE),
    )

    fun texture(image: PixelImage): Texture {
        val data = directBuffer(image.pixels.size * 4)
        for (color in image.pixels) {
            data.put((color shr 16).toByte()).put((color shr 8).toByte()).put(color.toByte()).put(-1)
        }
        data.flip()
        return Texture.Builder().width(image.width).height(image.height).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8).build(engine)
            .apply { setImage(engine, 0, Texture.PixelBufferDescriptor(data, Texture.Format.RGBA, Texture.Type.UBYTE)) }
    }

    // --- Meshes ---

    fun node(mesh: VoxelMesh, material: MaterialInstance) =
        node(mesh.positions, mesh.textureCoordinates, mesh.directions, material)

    /** A width x height rectangle facing +z, centred on the origin. */
    fun rectangle(width: Float, height: Float, material: MaterialInstance): Node {
        val (x, y) = width / 2 to height / 2
        val positions = floatArrayOf(-x, -y, 0f, x, -y, 0f, x, y, 0f, -x, y, 0f)
        return node(positions, floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), intArrayOf(4), material)
    }

    private fun node(positions: FloatArray, uvs: FloatArray, directions: IntArray, material: MaterialInstance): Node {
        val corners = directions.size * 4
        val tangentData = directBuffer(corners * 16)
        for (direction in directions) {
            repeat(4) { for (value in TANGENTS[direction]) tangentData.putFloat(value) }
        }
        tangentData.flip()
        val vertices = vertexBuffer(corners)
        vertices.setBufferAt(engine, 0, floats(positions))
        vertices.setBufferAt(engine, 1, tangentData)
        vertices.setBufferAt(engine, 2, floats(uvs))

        val count = directions.size * 6
        val indexData = directBuffer(count * 4)
        for (face in directions.indices) for (corner in FACE_CORNERS) indexData.putInt(face * 4 + corner)
        indexData.flip()
        val indices = IndexBuffer.Builder().indexCount(count).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        indices.setBuffer(engine, indexData)

        val entity = engine.entityManager.create()
        engine.transformManager.create(entity)
        RenderableManager.Builder(1)
            .boundingBox(bounds(positions))
            .geometry(0, PrimitiveType.TRIANGLES, vertices, indices)
            .material(0, material)
            .castShadows(true).receiveShadows(true)
            .build(engine, entity)
        meshes += entity
        return Node(entity)
    }

    /** A bending card. [update] gives it a new shape. */
    inner class Sheet(val node: Node, private val vertices: VertexBuffer) {
        fun update(sheet: CardSheet) {
            // Filament reads the buffers later, so each change needs new ones.
            vertices.setBufferAt(engine, 0, floats(sheet.positions))
            vertices.setBufferAt(engine, 1, floats(sheet.tangents))
        }
    }

    /** One material each for the back, the face and the edges. [reach] is how far it can extend from its middle. */
    fun sheet(shape: CardSheet, reach: Vec3, surfaces: List<MaterialInstance>): Sheet {
        val vertices = vertexBuffer(CardSheet.VERTICES)
        vertices.setBufferAt(engine, 2, floats(shape.uvs))
        val all = CardSheet.INDICES.flatMap { it.asList() }
        val indices = IndexBuffer.Builder().indexCount(all.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        indices.setBuffer(engine, directBuffer(all.size * 4).apply { asIntBuffer().put(all.toIntArray()) })

        val entity = engine.entityManager.create()
        engine.transformManager.create(entity)
        val builder = RenderableManager.Builder(surfaces.size)
            .boundingBox(Box(floatArrayOf(0f, 0f, 0f), floatArrayOf(reach.x, reach.y, reach.z)))
            .castShadows(true).receiveShadows(true)
        var start = 0
        for ((i, material) in surfaces.withIndex()) {
            val count = CardSheet.INDICES[i].size
            builder.geometry(i, PrimitiveType.TRIANGLES, vertices, indices, start, count).material(i, material)
            start += count
        }
        builder.build(engine, entity)
        meshes += entity
        return Sheet(Node(entity), vertices).apply { update(shape) }
    }

    private fun vertexBuffer(corners: Int) = VertexBuffer.Builder().vertexCount(corners).bufferCount(3)
        .attribute(VertexAttribute.POSITION, 0, AttributeType.FLOAT3)
        .attribute(VertexAttribute.TANGENTS, 1, AttributeType.FLOAT4)
        .attribute(VertexAttribute.UV0, 2, AttributeType.FLOAT2)
        .build(engine)

    private fun bounds(positions: FloatArray): Box {
        val low = FloatArray(3) { Float.MAX_VALUE }
        val high = FloatArray(3) { -Float.MAX_VALUE }
        for (i in positions.indices) {
            low[i % 3] = minOf(low[i % 3], positions[i])
            high[i % 3] = maxOf(high[i % 3], positions[i])
        }
        val center = FloatArray(3) { (low[it] + high[it]) / 2 }
        return Box(center, FloatArray(3) { maxOf((high[it] - low[it]) / 2, 0.001f) })
    }

    // --- Lights ---

    fun ambientLight(brightness: Vec3) {
        scene.indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(brightness.x, brightness.y, brightness.z)).intensity(1f).build(engine)
    }

    fun spotLight(from: Vec3, at: Vec3, color: Vec3, inner: Float, outer: Float, radius: Float, shadows: Boolean = false): Light {
        val direction = (at - from).normalized()
        return light(
            LightManager.Builder(LightManager.Type.FOCUSED_SPOT)
                .direction(direction.x, direction.y, direction.z)
                .spotLightCone(Math.toRadians(inner.toDouble()).toFloat(), Math.toRadians(outer.toDouble()).toFloat())
                .castShadows(shadows),
            from, color, radius,
        )
    }

    fun pointLight(from: Vec3, color: Vec3, radius: Float) =
        light(LightManager.Builder(LightManager.Type.POINT), from, color, radius)

    private fun light(builder: LightManager.Builder, from: Vec3, color: Vec3, radius: Float): Light {
        val entity = engine.entityManager.create()
        builder.position(from.x, from.y, from.z).color(color.x, color.y, color.z).falloff(radius).intensityCandela(0f)
            .build(engine, entity)
        scene.addEntity(entity)
        return Light(engine.lightManager, entity)
    }

    companion object {
        init { Filament.init() }

        private val FACE_CORNERS = intArrayOf(0, 1, 2, 0, 2, 3)

        /** Filament stores a normal as the rotation that takes +z to it. */
        private val TANGENTS = VoxelMesh.NORMALS.map { (x, y, z) ->
            val turn = when {
                z == 1 -> Quat.IDENTITY
                z == -1 -> Quat(0f, 1f, 0f, 0f)
                else -> Quat.between(Vec3.Z, Vec3(x.toFloat(), y.toFloat(), 0f))
            }
            floatArrayOf(turn.x, turn.y, turn.z, turn.w)
        }

        private fun floats(values: FloatArray) = directBuffer(values.size * 4).apply { asFloatBuffer().put(values) }

        private fun directBuffer(bytes: Int) = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
    }
}
