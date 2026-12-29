
package com.jarvis.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Composable
fun ElevenLabsApiKeyEntryView(
    maskedApiKey: String,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    var apiKey by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(24.dp)
    ) {
        Text(
            text = "elevenlabs api key",
            style = JarvisTypography.bodyLight,
            color = palette.primary
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "saved key: $maskedApiKey",
            style = JarvisTypography.statusMono,
            color = palette.secondary
        )

        Spacer(modifier = Modifier.height(20.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.divider)
                .padding(16.dp)
        ) {
            if (apiKey.isEmpty()) {
                Text(
                    text = "paste elevenlabs api key here",
                    color = palette.secondary,
                    style = JarvisTypography.bodyLight
                )
            }

            BasicTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    message = ""
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                textStyle = JarvisTypography.bodyLight.copy(
                    color = palette.primary
                ),
                cursorBrush = SolidColor(palette.primary)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = "clear key",
            color = palette.primary,
            modifier = Modifier
                .clickable {
                    apiKey = ""
                    message = ""
                    onClear()
                }
                .padding(8.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (message.isNotBlank()) {
            Text(
                text = message,
                color = palette.secondary,
                style = JarvisTypography.statusMono
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = if (testing) "testing..." else "test & save",
            color = palette.primary,
            style = JarvisTypography.statusMono,
            modifier = Modifier
                .clickable(enabled = !testing) {
                    val key = apiKey.trim()

                    if (key.isBlank()) {
                        message = "please enter api key"
                    } else {
                        testing = true
                        message = "connecting..."

                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                try {
                                    val client = OkHttpClient.Builder()
                                        .connectTimeout(15, TimeUnit.SECONDS)
                                        .readTimeout(15, TimeUnit.SECONDS)
                                        .build()

                                    val request = Request.Builder()
                                        .url("https://api.elevenlabs.io/v1/user")
                                        .header("xi-api-key", key)
                                        .get()
                                        .build()

                                    client.newCall(request).execute().use {
                                        if (it.isSuccessful) {
                                            "success"
                                        } else {
                                            "failed: HTTP ${it.code}"
                                        }
                                    }
                                } catch (e: Exception) {
                                    "connection failed"
                                }
                            }

                            testing = false
                            message = result

                            if (result == "success") {
                                onSave(key)
                                apiKey = ""
                            }
                        }
                    }
                }
                .padding(12.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "back",
                color = palette.secondary,
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(8.dp)
            )

            Text(
                text = "clear saved key",
                color = palette.secondary,
                modifier = Modifier
                    .clickable {
                        apiKey = ""
                        message = ""
                        onClear()
                    }
                    .padding(8.dp)
            )
        }
    }
}
