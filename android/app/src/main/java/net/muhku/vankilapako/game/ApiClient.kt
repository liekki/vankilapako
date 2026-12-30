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

class ApiClient(private val baseUrl: String) : Api {
    @Serializable
    private data class NewPlayer(val token: String)

    override suspend fun createPlayer() = send(NewPlayer.serializer(), "POST", "/v1/players").token

    override suspend fun today(token: String) = send(GameState.serializer(), "GET", "/v1/today", token)

    override suspend fun guess(guess: Guess, token: String) =
        send(GuessResult.serializer(), "POST", "/v1/guess", token, json.encodeToString(Guess.serializer(), guess))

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
            if (method == "POST") {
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
    }
}
