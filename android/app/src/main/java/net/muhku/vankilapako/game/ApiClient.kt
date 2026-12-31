package net.muhku.vankilapako.game

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

interface Api {
    suspend fun createPlayer(): String
    suspend fun today(token: String): GameState
    suspend fun guess(guess: Guess, token: String): GuessResult
}

class ApiClient(private val baseUrl: String) : Api, BlockApi, PushApi {
    @Serializable
    private data class NewPlayer(val token: String)

    override suspend fun createPlayer() = send(NewPlayer.serializer(), "POST", "/v1/players").token

    override suspend fun today(token: String) = send(GameState.serializer(), "GET", "/v1/today", token)

    override suspend fun guess(guess: Guess, token: String) =
        send(GuessResult.serializer(), "POST", "/v1/guess", token, json.encodeToString(Guess.serializer(), guess))

    @Serializable
    private data class NewMember(val name: String, val code: String? = null)

    override suspend fun block(token: String) = send(BlockAnswer.serializer(), "GET", "/v1/block", token).block

    override suspend fun checkCode(code: String, token: String) =
        send(BlockCheck.serializer(), "GET", "/v1/blocks/$code", token)

    override suspend fun createBlock(name: String, token: String) = enter("/v1/blocks", NewMember(name), token)

    override suspend fun joinBlock(code: String, name: String, token: String) =
        enter("/v1/blocks/join", NewMember(name, code), token)

    override suspend fun leaveBlock(token: String) {
        send(BlockAnswer.serializer(), "POST", "/v1/block/leave", token)
    }

    @Serializable
    private data class Deletion(val deleted: Boolean)

    override suspend fun deletePlayer(token: String) {
        send(Deletion.serializer(), "DELETE", "/v1/player", token)
    }

    @Serializable
    private data class PushAddress(val platform: String, val token: String)

    override suspend fun turnPushOn(address: String, token: String) {
        val body = json.encodeToString(PushAddress.serializer(), PushAddress("android", address))
        send(PushAnswer.serializer(), "PUT", "/v1/push", token, body)
    }

    override suspend fun turnPushOff(token: String) {
        send(PushAnswer.serializer(), "DELETE", "/v1/push", token)
    }

    private suspend fun enter(path: String, member: NewMember, token: String): Block =
        send(BlockAnswer.serializer(), "POST", path, token, json.encodeToString(NewMember.serializer(), member)).block
            ?: throw ApiException.Unavailable()

    private suspend fun <T> send(
        type: KSerializer<T>,
        method: String,
        path: String,
        token: String? = null,
        body: String? = null,
    ): T {
        val (status, text) = withTimeoutOrNull(TIMEOUT_MS) {
            runInterruptible(Dispatchers.IO) { request(method, path, token, body) }
        } ?: throw ApiException.Unavailable()
        return decode(type, status, text)
    }

    private fun request(method: String, path: String, token: String?, body: String?): Pair<Int, String>? {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS.toInt()
            connection.readTimeout = TIMEOUT_MS.toInt()
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (method == "POST" || method == "PUT") {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write((body ?: "").toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            status to (stream?.use { it.readBytes().decodeToString() } ?: "")
        } catch (_: IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 10_000L
        val json = Json { ignoreUnknownKeys = true }

        fun <T> decode(type: KSerializer<T>, status: Int, text: String): T {
            if (status == 404 || status == 409) blockRefusal(text)?.let { throw BlockRefused(it) }
            try {
                when (status) {
                    in 200..299 -> return json.decodeFromString(type, text)
                    401 -> throw ApiException.Unauthorized()
                    409 -> throw ApiException.Conflicted(json.decodeFromString(Conflict.serializer(), text))
                }
            } catch (_: SerializationException) {
                // Not an answer from our server.
            }
            throw ApiException.Unavailable()
        }

        private fun blockRefusal(text: String): BlockRefusal? =
            try {
                json.decodeFromString(BlockFailure.serializer(), text).error
            } catch (_: SerializationException) {
                null // Another kind of answer, such as a guess that came too late.
            }
    }
}
