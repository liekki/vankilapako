package net.muhku.vankilapako.scene

import com.google.android.filament.Texture
import net.muhku.vankilapako.voxel.CardArt
import net.muhku.vankilapako.voxel.CardSize
import net.muhku.vankilapako.voxel.PixelImage
import net.muhku.vankilapako.voxel.VoxelBox
import net.muhku.vankilapako.voxel.VoxelMesh
import net.muhku.vankilapako.voxel.VoxelPart

/** A card, or a stack of them. The back faces +z and the face, once known, faces -z. */
class CardNode(private val renderer: Renderer, private val size: CardSize, art: CardArt, backTexture: Texture) {
    val root = Node()
    private val paper = renderer.texture(PixelImage(1, 1, art.colors.getValue("edge")))
    private val faceMaterial = renderer.litMaterial(paper)
    private val edges: Node
    private val back = renderer.rectangle(size.width, size.height, renderer.litMaterial(backTexture))
    private val face = renderer.rectangle(size.width, size.height, faceMaterial)

    init {
        // A one-voxel cube, stretched to the size of the stack.
        val cube = VoxelPart("edges", listOf(0f, 0f, 0f), listOf(VoxelBox("edge", listOf(0, 0, 0), listOf(1, 1, 1))))
        edges = renderer.node(VoxelMesh(cube, 1f, mapOf("edge" to 0)), renderer.litMaterial(paper))
        edges.pose = Pose(Vec3(-size.width / 2, -size.height / 2, 0f))
        face.pose = Pose(Vec3(0f, 0f, -0.0004f), Quat.turn(Math.PI.toFloat(), Vec3.Y))
        root.add(edges)
        root.add(back)
        root.add(face)
        setCount(1)
    }

    /** Stacks grow from z = 0 towards +z. */
    fun setCount(count: Int) {
        root.enabled = count > 0
        val depth = maxOf(count, 1) * size.thickness
        edges.scale = Vec3(size.width, size.height, depth)
        back.pose = Pose(Vec3(0f, 0f, depth + 0.0004f))
    }

    fun setFace(texture: Texture?) = renderer.setTexture(faceMaterial, texture ?: paper)
}
