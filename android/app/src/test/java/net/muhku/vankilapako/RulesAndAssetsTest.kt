package net.muhku.vankilapako

import kotlinx.serialization.json.Json
import net.muhku.vankilapako.game.ApiClient
import net.muhku.vankilapako.game.ApiException
import net.muhku.vankilapako.game.Card
import net.muhku.vankilapako.game.CardColor
import net.muhku.vankilapako.game.Conflict
import net.muhku.vankilapako.game.ConflictReason
import net.muhku.vankilapako.game.Countdown
import net.muhku.vankilapako.game.GameState
import net.muhku.vankilapako.game.GuessResult
import net.muhku.vankilapako.game.Suit
import net.muhku.vankilapako.game.SwipeRule
import net.muhku.vankilapako.voxel.PixelImage
import net.muhku.vankilapako.voxel.VoxelAssets
import net.muhku.vankilapako.voxel.VoxelMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesAndAssetsTest {
    private val assets = VoxelAssets { sharedFile(it.removeSuffix(".json")) }

    @Test fun swipes() {
        assertEquals(CardColor.RED, SwipeRule.decide(-0.3f, 0f))
        assertEquals(CardColor.BLACK, SwipeRule.decide(0.3f, 0f))
        assertNull(SwipeRule.decide(0.29f, 0f))
        assertEquals(CardColor.RED, SwipeRule.decide(-0.1f, -2f))
        assertNull("A flick back is not a guess", SwipeRule.decide(-0.1f, 2f))
        assertNull(SwipeRule.decide(0.02f, 5f))
    }

    @Test fun `countdown uses the server clock`() {
        val countdown = Countdown(example<GameState>("today-new"), receivedAt = 0) // four hours before the next deck
        assertEquals("04:00:00", countdown.text(0))
        assertEquals("03:58:59", countdown.text(61_000))
        assertEquals("00:00:00", countdown.text(99_999_000))
    }

    @Test fun `examples decode`() {
        for (name in listOf("today-new", "today-playing", "today-out")) example<GameState>(name)
        for (name in listOf("guess-correct", "guess-wrong", "guess-escaped")) example<GuessResult>(name)
        assertEquals(ConflictReason.OUT_OF_SYNC, example<Conflict>("error-out-of-sync").error)
        assertEquals(ConflictReason.NEW_DAY, example<Conflict>("error-new-day").error)
        assertEquals(ConflictReason.DAY_OVER, example<Conflict>("error-day-over").error)
    }

    @Test fun `status codes become errors`() {
        fun error(status: Int) = runCatching { ApiClient.decode(GameState.serializer(), status, "{}") }.exceptionOrNull()
        assertTrue(error(401) is ApiException.Unauthorized)
        for (status in listOf(200, 409, 429, 500, 502)) assertTrue(error(status) is ApiException.Unavailable)
    }

    @Test fun `meshes have the expected faces`() {
        val palette = assets.palette.withIndex().associate { (i, color) -> color.name to i }
        val actual = assets.models.flatMap { (name, model) ->
            model.parts.map { "$name.${it.name}" to VoxelMesh(it, model.unit, palette).faceCount }
        }.toMap()
        assertEquals(Json.decodeFromString<Map<String, Int>>(sharedFile("expected-faces")), actual)
    }

    @Test fun `card faces use their colour`() {
        for (rank in listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")) {
            for (suit in Suit.entries) {
                val card = Card(rank, suit)
                assertNotNull(assets.cards.ranks[rank])
                val ink = assets.cards.colors.getValue(card.color.name.lowercase())
                val face = PixelImage.cardFace(card, assets.cards)
                assertEquals(PixelImage.rgb(ink), face[12, 17])
                val paper = PixelImage.rgb(assets.cards.colors.getValue("paper"))
                for (y in listOf(9, 10, 23, 24)) for (x in 0 until face.width) {
                    assertEquals("The corners must not touch the middle", paper, face[x, y])
                }
            }
        }
    }
}
