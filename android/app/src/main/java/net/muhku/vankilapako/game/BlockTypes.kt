package net.muhku.vankilapako.game

import java.text.Normalizer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class MemberStatus {
    @SerialName("not_started") NOT_STARTED,
    @SerialName("playing") PLAYING,
    @SerialName("escaped") ESCAPED,
    @SerialName("out") OUT,
}

@Serializable
data class Member(val name: String, val you: Boolean, val status: MemberStatus, val bestStreak: Int)

@Serializable
data class Block(val name: String, val code: String, val goal: Int, val members: List<Member>)

@Serializable
data class BlockAnswer(val block: Block?)

/** What a join code leads to. */
@Serializable
data class BlockCheck(val name: String)

@Serializable
enum class BlockRefusal {
    @SerialName("unknown_code") UNKNOWN_CODE,
    @SerialName("name_taken") NAME_TAKEN,
    @SerialName("block_full") BLOCK_FULL,
    @SerialName("already_in_block") ALREADY_IN_BLOCK,
}

@Serializable
data class BlockFailure(val error: BlockRefusal)

class BlockRefused(val reason: BlockRefusal) : Exception()

interface BlockApi {
    suspend fun block(token: String): Block?
    suspend fun checkCode(code: String, token: String): BlockCheck
    suspend fun createBlock(name: String, token: String): Block
    suspend fun joinBlock(code: String, name: String, token: String): Block
    suspend fun leaveBlock(token: String)
    suspend fun deletePlayer(token: String)
}

/** What was typed, tidied up for the server, or null if it can't be right. */
object BlockInput {
    private val codePattern = Regex("[A-Z0-9]{6}")
    private val namePattern = Regex("[A-Za-zÅÄÖåäö]{2,8}")

    fun code(typed: String): String? =
        typed.filterNot { it.isWhitespace() || it == '-' }.uppercase().takeIf(codePattern::matches)

    fun name(typed: String): String? =
        Normalizer.normalize(typed.trim(), Normalizer.Form.NFC).takeIf(namePattern::matches)
}
