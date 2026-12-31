package net.muhku.vankilapako.game

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the cell block dialog is showing. */
sealed interface BlockStep {
    /** Join with a code or create a block. */
    data object Start : BlockStep

    /** Asks for a name. Without a target, a new block is created. */
    data class Name(val target: Target?) : BlockStep
    data class Members(val confirmingLeave: Boolean = false) : BlockStep

    data class Target(val code: String, val blockName: String)
}

enum class BlockProblem { OFFLINE, UNKNOWN_CODE, NAME_TAKEN, BLOCK_FULL }

data class BlockUi(
    /** False until the server has said whether the player is in a block. */
    val known: Boolean = false,
    val block: Block? = null,
    /** Null when the dialog is closed. */
    val step: BlockStep? = null,
    val code: String = "",
    val name: String = "",
    val busy: Boolean = false,
    val problem: BlockProblem? = null,
)

/** The player's cell block and its dialog. All calls must come from the main thread. */
class BlockModel(
    private val api: BlockApi,
    private val tokens: TokenStore,
    /** Called after joining or creating a block, which may have changed today's deck. */
    private val onEntered: suspend () -> Unit = {},
) {
    private val mutableUi = MutableStateFlow(BlockUi())
    val ui: StateFlow<BlockUi> = mutableUi.asStateFlow()

    /** Grows with every change, so that an answer from before one is ignored. */
    private var version = 0

    /** Fetches the block quietly: a failure leaves what is already shown. */
    suspend fun refresh() {
        if (ui.value.busy) return
        val started = ++version
        val block = attempt { api.block(token()) }.getOrElse { return }
        if (version == started) show(block)
    }

    suspend fun open() {
        val current = ui.value
        if (!current.known || current.step != null) return
        val step = if (current.block == null) BlockStep.Start else BlockStep.Members()
        mutableUi.update { it.copy(step = step, code = "", name = "", problem = null) }
        refresh()
    }

    fun close() = mutableUi.update { it.copy(step = null, problem = null) }

    fun back() {
        val previous = when (val step = ui.value.step) {
            is BlockStep.Name -> BlockStep.Start
            is BlockStep.Members -> if (step.confirmingLeave) BlockStep.Members() else null
            else -> null
        }
        mutableUi.update { it.copy(step = previous, problem = null) }
    }

    fun typeCode(text: String) = mutableUi.update { it.copy(code = text, problem = null) }

    fun typeName(text: String) = mutableUi.update { it.copy(name = text, problem = null) }

    suspend fun submitCode() {
        val code = BlockInput.code(ui.value.code) ?: return
        val from = ui.value.step
        val found = request { api.checkCode(code, it) } ?: return
        // The dialog may have been closed while waiting.
        if (ui.value.step == from) {
            mutableUi.update { it.copy(step = BlockStep.Name(BlockStep.Target(code, found.name))) }
        }
    }

    fun startCreating() = mutableUi.update { it.copy(step = BlockStep.Name(null), problem = null) }

    suspend fun submitName() {
        val name = BlockInput.name(ui.value.name) ?: return
        val step = ui.value.step as? BlockStep.Name ?: return
        val block = request { token ->
            step.target?.let { api.joinBlock(it.code, name, token) } ?: api.createBlock(name, token)
        } ?: return
        show(block)
        onEntered()
    }

    fun askToLeave() = mutableUi.update { it.copy(step = BlockStep.Members(confirmingLeave = true), problem = null) }

    suspend fun leave() {
        request { api.leaveBlock(it) } ?: return
        mutableUi.update { it.copy(block = null, step = null) }
    }

    private fun show(block: Block?) = mutableUi.update { ui ->
        val step = when (ui.step) {
            null -> null
            is BlockStep.Members -> if (block == null) BlockStep.Start else ui.step
            else -> if (block == null) ui.step else BlockStep.Members()
        }
        ui.copy(known = true, block = block, step = step)
    }

    /** Makes one request for the dialog. Null means it failed and the problem is on screen. */
    private suspend fun <T : Any> request(work: suspend (String) -> T): T? {
        if (ui.value.busy) return null
        version++
        mutableUi.update { it.copy(busy = true, problem = null) }
        val result = try {
            attempt { work(token()) }
        } finally {
            mutableUi.update { it.copy(busy = false) }
        }
        val error = result.exceptionOrNull() ?: return result.getOrThrow()
        val problem = when ((error as? BlockRefused)?.reason) {
            BlockRefusal.UNKNOWN_CODE -> BlockProblem.UNKNOWN_CODE
            BlockRefusal.NAME_TAKEN -> BlockProblem.NAME_TAKEN
            BlockRefusal.BLOCK_FULL -> BlockProblem.BLOCK_FULL
            BlockRefusal.ALREADY_IN_BLOCK -> {
                refresh() // An earlier request got through after all.
                if (ui.value.block == null) BlockProblem.OFFLINE else null.also { onEntered() }
            }
            null -> BlockProblem.OFFLINE
        }
        mutableUi.update { it.copy(problem = problem) }
        return null
    }

    private fun token() = tokens.load() ?: throw ApiException.Unauthorized()

    private suspend fun <T> attempt(work: suspend () -> T): Result<T> =
        try {
            Result.success(work())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
}
