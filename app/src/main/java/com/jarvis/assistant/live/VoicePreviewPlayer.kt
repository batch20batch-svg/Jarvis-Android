
package com.jarvis.assistant.live

import android.content.Context
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Previews Gemini and ElevenLabs voices.
 */
class VoicePreviewPlayer(
    private val context: Context,
    private val prefs: JarvisPreferences
) {

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO
    )

    private var currentClient: GeminiLiveClient? = null
    private var currentPlayer: PcmPlayer? = null
    private var currentRouter: AudioSessionRouter? = null
    private var timeoutJob: Job? = null
    private var previewJob: Job? = null

    private val generation = AtomicInteger(0)

    fun playPreview(
        voiceName: String,
        onState: (playingVoice: String?) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        prefs.setVoice(voiceName)

        onState(voiceName)

        val router = AudioSessionRouter(context).also {
            it.acquire()
        }

        val player = PcmPlayer(
            onLevel = {},
            onPlaybackStateChanged = {}
        ).also {
            it.start()
        }

        currentRouter = router
        currentPlayer = player

        val previewGeneration = generation.get()

        timeoutJob = scope.launch {
            delay(30_000L)

            if (generation.get() == previewGeneration) {
                stop()
                onState(null)
            }
        }

        if (isElevenLabsVoice(voiceName)) {
            playElevenLabsPreview(
                voiceName,
                player,
                previewGeneration,
                onState,
                onError
            )
        } else {
            playGeminiPreview(
                voiceName,
                player,
                previewGeneration,
                onState,
                onError
            )
        }
    }

    private fun playElevenLabsPreview(
        voiceId: String,
        player: PcmPlayer,
        previewGeneration: Int,
        onState: (String?) -> Unit,
        onError: (String) -> Unit
    ) {
        val apiKey = prefs.getElevenLabsApiKey()

        if (apiKey.isNullOrBlank()) {
            stop()
            onError("add your elevenlabs api key in settings")
            onState(null)
            return
        }

        previewJob = scope.launch {
            try {
                val audio = ElevenLabsTtsClient.synthesize(
                    apiKey = apiKey,
                    voiceId = voiceId,
                    text = "Hello. I am Jarvis, your personal assistant."
                )

                if (generation.get() != previewGeneration) {
                    return@launch
                }

                player.enqueue(audio)
                player.awaitDrain(25_000L)

                if (generation.get() == previewGeneration) {
                    stop()
                    onState(null)
                }

            } catch (e: Exception) {
                if (generation.get() == previewGeneration) {
                    stop()
                    onError(
                        e.message ?: "elevenlabs preview failed"
                    )
                    onState(null)
                }
            }
        }
    }

    private fun playGeminiPreview(
        voiceName: String,
        player: PcmPlayer,
        previewGeneration: Int,
        onState: (String?) -> Unit,
        onError: (String) -> Unit
    ) {
        val apiKey = prefs.getApiKey()

        if (apiKey.isNullOrBlank()) {
            stop()
            onError("add your api key in settings")
            onState(null)
            return
        }

        val client = GeminiLiveClient()
        currentClient = client

        client.connect(
            apiKey = apiKey,
            voiceName = voiceName,
            systemInstruction =
                "You are Jarvis. Speak concisely and naturally.",
            includeTools = false,
            listener = object : GeminiLiveClient.Listener {

                override fun onSetupComplete() {
                    if (generation.get() == previewGeneration) {
                        client.sendClientUserText(
                            "Say only: Hi, this is my new voice."
                        )
                    }
                }

                override fun onAudioChunk(pcmBytes: ByteArray) {
                    if (generation.get() == previewGeneration) {
                        player.enqueue(pcmBytes)
                    }
                }

                override fun onInterrupted() {
                    if (generation.get() == previewGeneration) {
                        player.interrupt()
                    }
                }

                override fun onTurnComplete() {
                    scope.launch {
                        player.awaitDrain(6_000L)

                        if (generation.get() == previewGeneration) {
                            stop()
                            onState(null)
                        }
                    }
                }

                override fun onInputTranscription(text: String) {}

                override fun onOutputTranscription(text: String) {}

                override fun onToolCalls(
                    calls: List<GeminiLiveClient.FunctionCallItem>
                ) {}

                override fun onGoAway() {}

                override fun onClosed(code: Int, reason: String) {
                    if (generation.get() == previewGeneration) {
                        stop()
                        onState(null)
                    }
                }

                override fun onFailure(
                    errorSummary: String,
                    isTransient: Boolean
                ) {
                    if (generation.get() == previewGeneration) {
                        stop()
                        onError(errorSummary)
                        onState(null)
                    }
                }
            }
        )
    }

    private fun isElevenLabsVoice(voiceName: String): Boolean {
        return JarvisConstants.ELEVENLABS_VOICES.any {
            it.second == voiceName
        }
    }

    fun stop() {
        generation.incrementAndGet()

        timeoutJob?.cancel()
        timeoutJob = null

        previewJob?.cancel()
        previewJob = null

        runCatching {
            currentClient?.close(1000, "preview_done")
        }

        currentClient = null

        runCatching {
            currentPlayer?.stop()
        }

        currentPlayer = null

        runCatching {
            currentRouter?.release()
        }

        currentRouter = null
    }
}
