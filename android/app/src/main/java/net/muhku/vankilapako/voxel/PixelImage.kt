package net.muhku.vankilapako.voxel

import kotlin.math.roundToInt
import net.muhku.vankilapako.game.Card

/** A small image drawn pixel by pixel. Pixels are 0xRRGGBB, top row first. */
class PixelImage(val width: Int, val height: Int, hex: String) {
    val pixels = IntArray(width * height) { rgb(hex) }

    operator fun get(x: Int, y: Int) = pixels[y * width + x]
    operator fun set(x: Int, y: Int, color: Int) { pixels[y * width + x] = color }

    /** Draws "#" pixels. A rotated drawing is placed point-symmetrically in the image. */
    fun draw(rows: List<String>, x: Int, y: Int, hex: String, rotated: Boolean = false) {
        val color = rgb(hex)
        for ((dy, row) in rows.withIndex()) for ((dx, character) in row.withIndex()) {
            if (character != '#') continue
            if (rotated) this[width - 1 - x - dx, height - 1 - y - dy] = color else this[x + dx, y + dy] = color
        }
    }

    companion object {
        fun rgb(hex: String) = hex.drop(1).toInt(16)

        fun palette(colors: List<PaletteColor>): PixelImage {
            val shades = VoxelMesh.SHADES
            val image = PixelImage(colors.size * shades.size, 1, "#000000")
            for ((i, color) in colors.withIndex()) for ((j, shade) in shades.withIndex()) {
                val scaled = listOf(16, 8, 0).fold(0) { result, shift ->
                    val channel = ((rgb(color.hex) shr shift and 255) * shade).roundToInt().coerceAtMost(255)
                    result or (channel shl shift)
                }
                image[i * shades.size + j, 0] = scaled
            }
            return image
        }

        fun cardFace(card: Card, art: CardArt): PixelImage {
            val image = PixelImage(art.width, art.height, art.colors.getValue("paper"))
            val ink = art.colors.getValue(card.color.name.lowercase())
            val rank = art.ranks[card.rank].orEmpty()
            for (rotated in listOf(false, true)) {
                image.draw(rank, 2, 2, ink, rotated)
                // Beside the rank, so that the large suit has the middle to itself.
                image.draw(art.suitsSmall.getValue(card.suit.key), (rank.firstOrNull()?.length ?: 0) + 3, 3, ink, rotated)
            }
            image.draw(art.suitsLarge.getValue(card.suit.key), (art.width - 13) / 2, (art.height - 12) / 2, ink)
            return image
        }

        fun cardBack(art: CardArt): PixelImage {
            val image = PixelImage(art.width, art.height, "#000000")
            for ((y, row) in art.back.withIndex()) for ((x, character) in row.withIndex()) {
                image[x, y] = rgb(art.backColors.getValue(character.toString()))
            }
            return image
        }
    }
}
