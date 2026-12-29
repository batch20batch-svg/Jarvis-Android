
package com.jarvis.assistant.data

/**
 * Core app-wide constants for wake phrases, Gemini Live model/endpoint, and voices.
 */
object JarvisConstants {
    val WAKE_PHRASES: List<String> = listOf(
        "hey jarvis",
        "ok jarvis",
        "jarvis"
    )

    const val GEMINI_MODEL = "models/gemini-3.1-flash-live-preview"
    const val GEMINI_WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    const val DEFAULT_VOICE = "Kore"

    // Existing Gemini voices — all preserved.
    val FEMALE_VOICES: Set<String> = setOf(
        "Kore", "Aoede", "Leda", "Zephyr"
    )

    val ALL_VOICES: List<String> = listOf(
        "Aoede",
        "Charon",
        "Kore",
        "Fenrir",
        "Puck",
        "Leda",
        "Orus",
        "Zephyr"
    )

    // New ElevenLabs voices.
    const val ELEVENLABS_VOICE_1_ID = "novDCX4NufQSGiE4C0N7"
    const val ELEVENLABS_VOICE_2_ID = "k3O5mDJ2l3aMDiiNFVyu"

    val ELEVENLABS_VOICES: List<Pair<String, String>> = listOf(
        "ElevenLabs Voice 1" to ELEVENLABS_VOICE_1_ID,
        "ElevenLabs Voice 2" to ELEVENLABS_VOICE_2_ID
    )
}
