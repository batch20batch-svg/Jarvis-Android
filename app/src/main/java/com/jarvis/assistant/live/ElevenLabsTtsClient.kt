
package com.jarvis.assistant.live

import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

object ElevenLabsTtsClient {

    private val httpClient = OkHttpClient.Builder()
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun synthesize(
        apiKey: String,
        voiceId: String,
        text: String
    ): ByteArray = withContext(Dispatchers.IO) {

        require(apiKey.isNotBlank()) {
            "ElevenLabs API key is missing."
        }

        require(voiceId.isNotBlank()) {
            "ElevenLabs voice ID is missing."
        }

        require(text.isNotBlank()) {
            "Text is empty."
        }

        val json = JsonObject().apply {
            addProperty("text", text)
            addProperty("model_id", "eleven_multilingual_v2")
        }

        val requestBody = json.toString()
            .toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(
                "https://api.elevenlabs.io/v1/text-to-speech/" +
                    "$voiceId?output_format=pcm_24000"
            )
            .header("xi-api-key", apiKey)
            .header("Accept", "audio/pcm")
            .post(requestBody)
            .build()

        httpClient.newCall(request).execute().use { response ->

            val audioBytes = response.body?.bytes()
                ?: throw IOException("ElevenLabs returned an empty response.")

            if (!response.isSuccessful) {
                val errorText = audioBytes
                    .toString(Charsets.UTF_8)
                    .take(300)

                throw IOException(
                    "ElevenLabs error ${response.code}: $errorText"
                )
            }

            if (audioBytes.isEmpty()) {
                throw IOException("No audio was generated.")
            }

            audioBytes
        }
    }
}
