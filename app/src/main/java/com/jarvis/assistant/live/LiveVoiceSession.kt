
package com.jarvis.assistant.live

import android.content.Context
import android.os.SystemClock
import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manages Gemini Live conversation and optional ElevenLabs speech output.
 */
class LiveVoiceSession(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val toolDispatcher: ToolDispatcher,
    private val onStateChanged: (OrbState) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onPhoneTaskRunning: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onSessionFinished: () -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioRouter = AudioSessionRouter(context)
    private val micRecorder = MicRecorder()

    private val pcmPlayer = PcmPlayer(
        onLevel = { level ->
            if (currentState == OrbState.SPEAKING) {
                onAudioLevel(level)
            }
        },
        onPlaybackStateChanged = { playing ->
            if (playing) {
                markActivity()
                updateState(OrbState.SPEAKING)
            } else if (
                currentState == OrbState.SPEAKING &&
                !toolRunning.get()
            ) {
                markActivity()
                updateState(OrbState.LISTENING)
            }
        }
    )

    private val active = AtomicBoolean(false)
    private val toolRunning = AtomicBoolean(false)
    private val pendingVoiceReconnect = AtomicBoolean(false)
    private val ttsGeneration = AtomicInteger(0)

    private val outputTextLock = Any()
    private val outputTextBuffer = StringBuilder()

    @Volatile
    private var currentState: OrbState = OrbState.LISTENING

    @Volatile
    private var lastActivityMs: Long = SystemClock.elapsedRealtime()

    @Volatile
    private var reconnectCount = 0

    @Volatile
    private var setupCompleted = false

    @Volatile
    private var ttsJob: Job? = null

    private var client: GeminiLiveClient? = null
    private var silenceWatchJob: Job? = null

    fun start() {
        if (!active.compareAndSet(false, true)) return

        val apiKey = prefs.getApiKey()

        if (apiKey.isNullOrBlank()) {
            onError("add your api key in settings")
            stopInternal(notify = true)
            return
        }

        val selectedVoice = prefs.getVoice()

        if (isElevenLabsVoice(selectedVoice)) {
            if (prefs.getElevenLabsApiKey().isNullOrBlank()) {
                onError("add your elevenlabs api key in settings")
                stopInternal(notify = true)
                return
            }
        }

        toolDispatcher.resetTaskState()
        audioRouter.acquire()
        ChimePlayer.playConnectChime()
        pcmPlayer.start()

        updateState(OrbState.LISTENING)
        markActivity()

        val micStarted = micRecorder.start(
            onChunk = { pcm ->
                if (active.get() && setupCompleted) {
                    client?.sendAudioChunk(pcm)
                }
            },
            onLevel = { level ->
                if (level > SPEECH_ACTIVITY_THRESHOLD) {
                    markActivity()
                }

                if (currentState == OrbState.LISTENING) {
                    onAudioLevel(level)
                }
            },
            onError = { err ->
                onError(err)
                stopInternal(notify = true)
            }
        )

        if (!micStarted) {
            stopInternal(notify = true)
            return
        }

        connectSocket(apiKey)
        startSilenceWatchdog()
    }

    fun stop() {
        toolDispatcher.cancel()
        stopInternal(notify = true)
    }

    fun requestVoiceReconnect() {
        pendingVoiceReconnect.set(true)
    }

    private fun connectSocket(apiKey: String) {
        if (!active.get()) return

        setupCompleted = false

        val selectedVoice = prefs.getVoice()

        // Gemini must receive a Gemini voice name, never an ElevenLabs ID.
        val geminiVoice = if (isElevenLabsVoice(selectedVoice)) {
            JarvisConstants.DEFAULT_VOICE
        } else {
            selectedVoice
        }

        val newClient = GeminiLiveClient()
        client = newClient

        val prompt = PromptBuilder.build(
            userName = prefs.getUserName(),
            language = prefs.getLanguage()
        )

        newClient.connect(
            apiKey = apiKey,
            voiceName = geminiVoice,
            systemInstruction = prompt,
            includeTools = true,
            listener = object : GeminiLiveClient.Listener {

                override fun onSetupComplete() {
                    setupCompleted = true
                    reconnectCount = 0
                    markActivity()

                    if (!pcmPlayer.isPlaying() && !toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                }

                override fun onAudioChunk(pcmBytes: ByteArray) {
                    if (!active.get()) return

                    markActivity()

                    // Gemini audio is used only for Gemini voice selections.
                    if (!isElevenLabsVoice(prefs.getVoice())) {
                        pcmPlayer.enqueue(pcmBytes)
                    }
                }

                override fun onInterrupted() {
                    markActivity()

                    // Discard pending ElevenLabs speech after interruption.
                    cancelElevenLabsSpeech()

                    pcmPlayer.interrupt()

                    if (pendingVoiceReconnect.getAndSet(false)) {
                        reconnectQuietly()
                        return
                    }

                    if (!toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                }

                override fun onTurnComplete() {
                    markActivity()

                    if (isElevenLabsVoice(prefs.getVoice())) {
                        speakWithElevenLabs()
                    }

                    if (pendingVoiceReconnect.getAndSet(false)) {
                        scope.launch {
                            pcmPlayer.awaitDrain(6_000L)

                            if (active.get()) {
                                reconnectQuietly()
                            }
                        }
                    }
                }

                override fun onInputTranscription(text: String) {
                    markActivity()
                }

                override fun onOutputTranscription(text: String) {
                    if (!active.get()) return

                    if (isElevenLabsVoice(prefs.getVoice())) {
                        synchronized(outputTextLock) {
                            outputTextBuffer.append(text)
                        }

                        markActivity()
                    }
                }

                override fun onToolCalls(
                    calls: List<GeminiLiveClient.FunctionCallItem>
                ) {
                    handleToolCalls(calls)
                }

                override fun onGoAway() {
                    if (active.get()) {
                        reconnectQuietly()
                    }
                }

                override fun onClosed(code: Int, reason: String) {
                    if (!active.get()) return

                    if (code != 1000 && code != 1001) {
                        val note = if (reason.isNotBlank()) {
                            "ws $code ${reason.take(20)}"
                        } else {
                            "ws $code"
                        }

                        onError(note.lowercase())
                    }

                    stopInternal(notify = true)
                }

                override fun onFailure(
                    errorSummary: String,
                    isTransient: Boolean
                ) {
                    if (!active.get()) return

                    if (
                        isTransient &&
                        reconnectCount < MAX_RECONNECTS
                    ) {
                        reconnectCount++

                        scope.launch {
                            delay(350L)

                            if (active.get()) {
                                reconnectQuietly()
                            }
                        }
                    } else {
                        onError(errorSummary)
                        stopInternal(notify = true)
                    }
                }
            }
        )
    }

    private fun speakWithElevenLabs() {
        val text = synchronized(outputTextLock) {
            val result = outputTextBuffer.toString().trim()
            outputTextBuffer.clear()
            result
        }

        if (text.isBlank() || !active.get()) return

        val apiKey = prefs.getElevenLabsApiKey()

        if (apiKey.isNullOrBlank()) {
            onError("elevenlabs api key is missing")
            return
        }

        val voiceId = prefs.getVoice()
        val generation = ttsGeneration.incrementAndGet()

        ttsJob?.cancel()

        ttsJob = scope.launch {
            try {
                markActivity()

                val audioBytes = ElevenLabsTtsClient.synthesize(
                    apiKey = apiKey,
                    voiceId = voiceId,
                    text = text
                )

                // Ignore old audio if the user interrupted or changed voice.
                if (
                    !active.get() ||
                    generation != ttsGeneration.get()
                ) {
                    return@launch
                }

                pcmPlayer.enqueue(audioBytes)
                markActivity()

            } catch (e: Exception) {
                if (
                    active.get() &&
                    generation == ttsGeneration.get()
                ) {
                    onError(
                        e.message?.take(100)
                            ?: "elevenlabs speech failed"
                    )
                }
            }
        }
    }

    private fun cancelElevenLabsSpeech() {
        ttsGeneration.incrementAndGet()
        ttsJob?.cancel()
        ttsJob = null

        synchronized(outputTextLock) {
            outputTextBuffer.clear()
        }
    }

    private fun isElevenLabsVoice(voiceName: String): Boolean {
        return JarvisConstants.ELEVENLABS_VOICES.any {
            it.second == voiceName
        }
    }

    private fun handleToolCalls(
        calls: List<GeminiLiveClient.FunctionCallItem>
    ) {
        scope.launch {
            toolRunning.set(true)
            markActivity()
            updateState(OrbState.THINKING)

            val hasPhoneTask = calls.any {
                toolDispatcher.isPhoneTaskTool(it.name)
            }

            if (hasPhoneTask) {
                onPhoneTaskRunning(true)
            }

            val responses = ArrayList<
                Pair<GeminiLiveClient.FunctionCallItem, JsonObject>
            >(calls.size)

            try {
                for (call in calls) {
                    if (!active.get()) break

                    val result = toolDispatcher.dispatch(
                        call.name,
                        call.args
                    )

                    responses.add(call to result)
                    markActivity()
                }
            } finally {
                toolRunning.set(false)

                if (hasPhoneTask) {
                    onPhoneTaskRunning(false)
                }
            }

            if (active.get() && responses.isNotEmpty()) {
                client?.sendToolResponses(responses)

                if (!pcmPlayer.isPlaying()) {
                    updateState(OrbState.LISTENING)
                }
            }
        }
    }

    private fun reconnectQuietly() {
        val apiKey = prefs.getApiKey() ?: return

        if (isElevenLabsVoice(prefs.getVoice())) {
            if (prefs.getElevenLabsApiKey().isNullOrBlank()) {
                onError("elevenlabs api key is missing")
                stopInternal(notify = true)
                return
            }
        }

        client?.close(1000, "reconnect")
        client = null

        if (active.get()) {
            connectSocket(apiKey)
        }
    }

    private fun startSilenceWatchdog() {
        silenceWatchJob?.cancel()

        silenceWatchJob = scope.launch {
            while (isActive && active.get()) {
                delay(500L)

                val idleMs =
                    SystemClock.elapsedRealtime() - lastActivityMs

                val busy =
                    pcmPlayer.isPlaying() ||
                    toolRunning.get() ||
                    ttsJob?.isActive == true

                if (!busy && idleMs >= SILENCE_TIMEOUT_MS) {
                    stopInternal(notify = true)
                    break
                }
            }
        }
    }

    private fun stopInternal(notify: Boolean) {
        if (!active.getAndSet(false)) return

        silenceWatchJob?.cancel()
        silenceWatchJob = null

        cancelElevenLabsSpeech()

        runCatching {
            client?.close(1000, "session_end")
        }

        client = null
        micRecorder.stop()
        pcmPlayer.stop()
        audioRouter.release()

        onPhoneTaskRunning(false)
        onAudioLevel(0f)

        if (notify) {
            onSessionFinished()
        }
    }

    private fun markActivity() {
        lastActivityMs = SystemClock.elapsedRealtime()
    }

    private fun updateState(newState: OrbState) {
        currentState = newState
        onStateChanged(newState)
    }

    companion object {
        private const val SILENCE_TIMEOUT_MS = 10_000L
        private const val SPEECH_ACTIVITY_THRESHOLD = 0.06f
        private const val MAX_RECONNECTS = 2
    }
}
