package net.muhku.vankilapako

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import net.muhku.vankilapako.game.ApiClient
import net.muhku.vankilapako.game.ApiException
import net.muhku.vankilapako.game.Block
import net.muhku.vankilapako.game.BlockAnswer
import net.muhku.vankilapako.game.BlockApi
import net.muhku.vankilapako.game.BlockCheck
import net.muhku.vankilapako.game.BlockInput
import net.muhku.vankilapako.game.BlockModel
import net.muhku.vankilapako.game.BlockProblem
import net.muhku.vankilapako.game.BlockRefusal
import net.muhku.vankilapako.game.BlockRefused
import net.muhku.vankilapako.game.BlockStep
import net.muhku.vankilapako.game.GuessResult
import net.muhku.vankilapako.game.MemberStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private class FakeBlockApi : BlockApi {
    val calls = mutableListOf<String>()
    val answers = ArrayDeque<Result<Any?>>()
    var gate: CompletableDeferred<Unit>? = null

    private suspend fun answer(call: String): Any? {
        calls += call
        val answer = answers.removeFirst()
        gate?.await()
        return answer.getOrThrow()
    }

    override suspend fun block(token: String) = answer("get") as Block?
    override suspend fun checkCode(code: String, token: String) = answer("check $code") as BlockCheck
    override suspend fun createBlock(name: String, token: String) = answer("create $name") as Block
    override suspend fun joinBlock(code: String, name: String, token: String) = answer("join $code $name") as Block
    override suspend fun leaveBlock(token: String) { answer("leave") }
    override suspend fun deletePlayer(token: String) { answer("delete") }
}

class BlockModelTest {
    private val api = FakeBlockApi()
    private var entered = 0
    private val tokens = FakeTokens("token")
    private val events = mutableListOf<String>()
    private val model = BlockModel(
        api, tokens, { entered++ }, { events += "deleting $it" }, { events += "deleted" }, { events += "exit" },
    )
    private val ui get() = model.ui.value
    private val block = example<BlockAnswer>("block").block!!

    private fun answer(vararg values: Any?) = values.forEach {
        api.answers += if (it is Exception) Result.failure(it) else Result.success(it)
    }

    private suspend fun openWith(current: Block?) {
        answer(current, current)
        model.refresh()
        model.open()
        api.calls.clear()
    }

    @Test fun `the button stays hidden until the server answers`() = runTest {
        answer(ApiException.Unavailable(), null)
        model.refresh()
        assertFalse(ui.known)
        model.open()
        assertNull(ui.step)
        model.refresh()
        assertEquals(true, ui.known)
    }

    @Test fun `joins with a code`() = runTest {
        openWith(null)
        assertEquals(BlockStep.Start, ui.step)
        model.typeCode(" k7m-4xp")
        answer(BlockCheck("H1B"), block)
        model.submitCode()
        assertEquals(BlockStep.Name(BlockStep.Target("K7M4XP", "H1B")), ui.step)
        model.typeName("Aino ")
        model.submitName()
        assertEquals(listOf("check K7M4XP", "join K7M4XP Aino"), api.calls)
        assertEquals(BlockStep.Members, ui.step)
        assertEquals(block, ui.block)
        assertEquals(1, entered)
    }

    @Test fun `creates a block`() = runTest {
        openWith(null)
        model.startCreating()
        model.typeName("Aino")
        answer(block)
        model.submitName()
        assertEquals(listOf("create Aino"), api.calls)
        assertEquals(BlockStep.Members, ui.step)
    }

    @Test fun `problems are shown and typing clears them`() = runTest {
        openWith(null)
        model.typeCode("222222")
        answer(BlockRefused(BlockRefusal.UNKNOWN_CODE), ApiException.Unavailable(), BlockRefused(BlockRefusal.BLOCK_FULL))
        for (problem in listOf(BlockProblem.UNKNOWN_CODE, BlockProblem.OFFLINE, BlockProblem.BLOCK_FULL)) {
            model.submitCode()
            assertEquals(problem, ui.problem)
            assertEquals(BlockStep.Start, ui.step)
            assertFalse(ui.busy)
        }
        model.typeCode("22222")
        assertNull(ui.problem)
        model.submitCode()
        assertEquals(3, api.calls.size)
    }

    @Test fun `a taken name keeps the text`() = runTest {
        openWith(null)
        model.startCreating()
        model.typeName("Aino")
        answer(BlockRefused(BlockRefusal.NAME_TAKEN))
        model.submitName()
        assertEquals(BlockProblem.NAME_TAKEN, ui.problem)
        assertEquals("Aino", ui.name)
        assertEquals(0, entered)
    }

    @Test fun `an earlier request that got through shows the block`() = runTest {
        openWith(null)
        model.startCreating()
        model.typeName("Aino")
        answer(BlockRefused(BlockRefusal.ALREADY_IN_BLOCK), block)
        model.submitName()
        assertEquals(BlockStep.Members, ui.step)
        assertNull(ui.problem)
        assertEquals(1, entered)
    }

    @Test fun `leaving asks first`() = runTest {
        openWith(block)
        model.openSettings()
        model.askToLeave()
        model.back()
        assertEquals(BlockStep.Settings(), ui.step)
        model.back()
        assertEquals(BlockStep.Members, ui.step)
        model.askToLeave()
        answer(ApiException.Unavailable(), Unit)
        model.leave()
        assertEquals(BlockProblem.OFFLINE, ui.problem)
        assertEquals(block, ui.block)
        model.leave()
        assertNull(ui.block)
        assertNull(ui.step)
        assertEquals(true, ui.known)
    }

    @Test fun `being out of the block already ends the question about leaving`() = runTest {
        openWith(block)
        model.askToLeave()
        answer(null)
        model.refresh()
        assertEquals(BlockStep.Settings(), ui.step)
        model.back()
        assertEquals(BlockStep.Start, ui.step)
    }

    @Test fun `deleting asks first and then closes the game`() = runTest {
        openWith(block)
        model.openSettings()
        model.askToDelete()
        model.back()
        assertEquals(BlockStep.Settings(), ui.step)
        model.back()
        assertEquals(BlockStep.Members, ui.step)
        model.openSettings()
        model.askToDelete()
        answer(ApiException.Unavailable(), Unit)
        model.deletePlayer()
        assertEquals(BlockProblem.OFFLINE, ui.problem)
        assertEquals("token", tokens.token)
        assertEquals(listOf("deleting true", "deleting false"), events)
        events.clear()
        model.deletePlayer()
        assertNull(tokens.token)
        assertNull(ui.block)
        assertEquals(BlockStep.Deleted, ui.step)
        model.refresh()
        assertEquals(BlockStep.Deleted, ui.step)
        model.back()
        assertEquals(listOf("deleting true", "deleted", "exit"), events)
    }

    @Test fun `deleting a player who is already gone succeeds`() = runTest {
        openWith(null)
        model.openSettings()
        answer(ApiException.Unauthorized())
        model.deletePlayer()
        assertEquals(BlockStep.Deleted, ui.step)
        assertNull(tokens.token)
    }

    @Test fun `a late answer doesn't close the settings`() = runTest {
        openWith(null)
        model.openSettings()
        answer(block)
        model.refresh()
        assertEquals(BlockStep.Settings(), ui.step)
    }

    @Test fun `an answer from before a change is ignored`() = runTest {
        openWith(block)
        val gate = CompletableDeferred<Unit>()
        api.gate = gate
        answer(block)
        val refresh = launch { model.refresh() }
        runCurrent()
        api.gate = null
        answer(Unit)
        model.leave()
        gate.complete(Unit)
        refresh.join()
        assertNull(ui.block)
    }

    @Test fun `closing while waiting stays closed`() = runTest {
        openWith(null)
        model.startCreating()
        model.typeName("Aino")
        val gate = CompletableDeferred<Unit>()
        api.gate = gate
        answer(block)
        val submit = launch { model.submitName() }
        runCurrent()
        assertEquals(true, ui.busy)
        model.close()
        gate.complete(Unit)
        submit.join()
        assertNull(ui.step)
        assertEquals(block, ui.block)
    }

    @Test fun `input is tidied`() {
        assertEquals("Väinö", BlockInput.name(" Va\u0308ino\u0308 "))
        for (bad in listOf("A", "Yhdeksäns", "Eka Toka", "Aku1", "")) assertNull(BlockInput.name(bad))
        for (bad in listOf("K7M4X", "K7M4XPP", "K7M4XÄ")) assertNull(BlockInput.code(bad))
    }

    @Test fun `examples decode`() {
        assertEquals(
            listOf(MemberStatus.OUT, MemberStatus.NOT_STARTED, MemberStatus.PLAYING, MemberStatus.ESCAPED),
            block.members.map { it.status },
        )
        assertNull(example<BlockAnswer>("block-none").block)
        assertEquals("H1B", example<BlockCheck>("block-check").name)
        fun refusal(status: Int, name: String) =
            assertThrows(BlockRefused::class.java) { decode(BlockCheck.serializer(), status, name) }.reason
        assertEquals(BlockRefusal.UNKNOWN_CODE, refusal(404, "error-unknown-code"))
        assertEquals(BlockRefusal.NAME_TAKEN, refusal(409, "error-name-taken"))
        assertEquals(BlockRefusal.BLOCK_FULL, refusal(409, "error-block-full"))
        assertEquals(BlockRefusal.ALREADY_IN_BLOCK, refusal(409, "error-already-in-block"))
        assertThrows(ApiException.Conflicted::class.java) { decode(GuessResult.serializer(), 409, "error-new-day") }
        assertThrows(ApiException.Unavailable::class.java) {
            ApiClient.decode(BlockAnswer.serializer(), 404, """{"error":"not_found"}""")
        }
    }

    private fun <T> decode(type: KSerializer<T>, status: Int, name: String) = ApiClient.decode(type, status, sharedFile(name))
}
