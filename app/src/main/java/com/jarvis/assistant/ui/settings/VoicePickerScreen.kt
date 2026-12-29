
package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.live.VoicePreviewPlayer
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/**
 * Voice picker for Gemini and ElevenLabs voices.
 */
@Composable
fun VoicePickerScreen(
    prefs: JarvisPreferences,
    selectedVoice: String,
    onSelectVoice: (String) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    val previewPlayer = remember { VoicePreviewPlayer(context, prefs) }

    var playingVoice by remember { mutableStateOf<String?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }

    val voices = remember {
        JarvisConstants.ALL_VOICES.map { voice ->
            voice to voice
        } + JarvisConstants.ELEVENLABS_VOICES.map { voice ->
            voice.first to voice.second
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewPlayer.stop()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp)
    ) {
        SettingsTopBar(
            title = "voice",
            backLabel = "back",
            onBack = onBack
        )

        if (!previewError.isNullOrBlank()) {
            Text(
                text = previewError.orEmpty(),
                style = JarvisTypography.statusMono,
                color = palette.secondary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        } else {
            Spacer(modifier = Modifier.height(12.dp))
        }

        HairlineDivider()

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(voices) { voiceItem ->

                val voiceLabel = voiceItem.first
                val voiceId = voiceItem.second

                val isSelected = voiceId == selectedVoice
                val isPlaying = playingVoice == voiceId

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = null
                        ) {
                            onSelectVoice(voiceId)
                        }
                        .padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = voiceLabel.lowercase(),
                            style = JarvisTypography.bodyLight,
                            color = if (isSelected) {
                                palette.primary
                            } else {
                                palette.secondary
                            }
                        )

                        if (isSelected) {
                            Text(
                                text = "selected",
                                style = JarvisTypography.statusMono,
                                color = palette.secondary
                            )
                        }
                    }

                    Text(
                        text = if (isPlaying) "stop" else "play",
                        style = JarvisTypography.statusMono,
                        color = palette.primary,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember {
                                    MutableInteractionSource()
                                },
                                indication = null
                            ) {
                                previewError = null

                                if (isPlaying) {
                                    previewPlayer.stop()
                                    playingVoice = null
                                } else {
                                    onSelectVoice(voiceId)

                                    previewPlayer.playPreview(
                                        voiceName = voiceId,
                                        onState = {
                                            playingVoice = it
                                        },
                                        onError = {
                                            previewError = it
                                        }
                                    )
                                }
                            }
                            .padding(
                                horizontal = 6.dp,
                                vertical = 4.dp
                            )
                    )
                }

                HairlineDivider()
            }
        }
    }
}
