package com.jarvis.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    var apiKey by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "ElevenLabs API Key",
            style = MaterialTheme.typography.headlineSmall
        )

        Text(
            text = if (maskedApiKey.isNotBlank()) {
                "Saved key: $maskedApiKey"
            } else {
                "No API key saved"
            }
        )

        BasicTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                message = ""
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            singleLine = true,
            decorationBox = { innerTextField ->
                if (apiKey.isEmpty()) {
                    Text("Paste your ElevenLabs API key")
                }
                innerTextField()
            }
        )

        Button(
            onClick = {
                val key = apiKey.trim()

                if (key.isBlank()) {
                    message = "Please enter your API key."
                    return@Button
                }

                testing = true
                message = "Testing API key..."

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

                            client.newCall(request).execute().use { response ->
                                if (response.isSuccessful) {
                                    "API key verified successfully."
                                } else {
                                    "API key test failed: HTTP ${response.code}"
                                }
                            }
                        } catch (e: Exception) {
                            "Connection failed: ${e.message ?: "Unknown error"}"
                        }
                    }

                    message = result
                    testing = false

                    if (result == "API key verified successfully.") {
                        onSave(key)
                        apiKey = ""
                    }
                }
            },
            enabled = !testing
        ) {
            Text(if (testing) "Testing..." else "Test & Save")
        }

        if (message.isNotBlank()) {
            Text(message)
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(onClick = onClear) {
                Text("Clear Key")
            }

            OutlinedButton(onClick = onBack) {
                Text("Back")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
