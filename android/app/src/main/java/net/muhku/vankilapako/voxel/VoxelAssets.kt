package net.muhku.vankilapako.voxel

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class PaletteColor(val name: String, val hex: String)

@Serializable data class VoxelBox(val color: String, val from: List<Int>, val size: List<Int>)

@Serializable
data class VoxelPart(
    val name: String,
    val pivot: List<Float>,
    val boxes: List<VoxelBox>,
    val parent: String? = null,
    val glow: Boolean = false,
    val hidden: Boolean = false,
)

@Serializable data class VoxelModel(val unit: Float, val parts: List<VoxelPart>)

@Serializable
data class CardArt(
    val width: Int,
    val height: Int,
    val colors: Map<String, String>,
    val backColors: Map<String, String>,
    val ranks: Map<String, List<String>>,
    val suitsSmall: Map<String, List<String>>,
    val suitsLarge: Map<String, List<String>>,
    val back: List<String>,
)

@Serializable
data class SceneLayout(
    val fieldOfView: Float,
    val cameras: Map<String, CameraPlace>,
    val placements: Map<String, List<Float>>,
    val elbow: List<Float>,
    val hand: HandPlace,
    val discard: List<Float>,
    val card: CardSize,
    /** By streak, from 0 to the goal. See shared/tools/build-assets.mjs for what each value means. */
    val excitement: List<ExcitementLevel>,
)

@Serializable
data class ExcitementLevel(
    val creep: Float,
    val sparks: Int,
    val sway: Float,
    val dim: Float,
    val embers: Int,
    val tremble: Float,
    val glow: Float,
    val pulse: Float,
    val lightning: Float,
    val near: Boolean,
    val suspense: Float,
)

@Serializable data class CameraPlace(val position: List<Float>, val target: List<Float>)

@Serializable data class HandPlace(
    val position: List<Float>, val tilt: Float, val revealTilt: Float, val wrist: List<Float>,
)

@Serializable data class CardSize(val width: Float, val height: Float, val thickness: Float)

/** The files in shared/assets, which both apps use. `read` returns a file's text. */
class VoxelAssets(read: (String) -> String) {
    val palette: List<PaletteColor> = Json.decodeFromString(read("palette.json"))
    val models: Map<String, VoxelModel> = Json.decodeFromString(read("models.json"))
    val cards: CardArt = Json.decodeFromString(read("cards.json"))
    val layout: SceneLayout = Json.decodeFromString(read("scene.json"))
}
