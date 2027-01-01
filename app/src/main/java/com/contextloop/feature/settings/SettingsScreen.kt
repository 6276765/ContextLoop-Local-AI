package com.contextloop.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.contextloop.core.model.AudioSettings
import com.contextloop.core.model.ContentPolicy
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onSaveAi: (String, String, String, Boolean) -> Unit,
    onTestAi: (String, String, String, Boolean) -> Unit,
    onDownloadLocalModel: () -> Unit,
    onUpdateAudio: (AudioSettings) -> Unit,
    onPreviewVoice: () -> Unit,
    onUpdateContent: (ContentPolicy) -> Unit,
    onConsumeSnack: () -> Unit
) {
    val snackHost = remember { SnackbarHostState() }
    var baseUrl by remember(state.settings.ai.baseUrl) { mutableStateOf(state.settings.ai.baseUrl) }
    var apiKey by remember(state.settings.ai.apiKey) { mutableStateOf(state.settings.ai.apiKey) }
    var model by remember(state.settings.ai.model) { mutableStateOf(state.settings.ai.model) }
    var useLocalModel by remember(state.settings.ai.useLocalModel) { mutableStateOf(state.settings.ai.useLocalModel) }

    LaunchedEffect(state.snackMessage) {
        val msg = state.snackMessage ?: return@LaunchedEffect
        snackHost.showSnackbar(msg)
        onConsumeSnack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackHost) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("AI Sentence Generator", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "Choose on-device AI to generate sentences without an API key, subscription, or per-request fee. Cloud API is optional.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("On-device AI (recommended)", fontWeight = FontWeight.SemiBold)
                            Text("Runs locally after a one-time model download", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = useLocalModel,
                            onCheckedChange = { enabled ->
                                useLocalModel = enabled
                                onSaveAi(baseUrl, apiKey, model, enabled)
                            }
                        )
                    }

                    if (useLocalModel) {
                        Text("Model: Qwen3 0.6B · Apache 2.0 · ${com.contextloop.core.ai.LocalModelManager.MODEL_SIZE_LABEL}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Download once while connected to Wi-Fi. Sentence generation then works offline. The model is stored on your phone, not inside the APK.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.localModel.isDownloading) {
                            LinearProgressIndicator(
                                progress = state.localModel.progressPercent / 100f,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("${state.localModel.progressPercent}% · ${state.localModel.message}", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text(state.localModel.message, style = MaterialTheme.typography.bodySmall, color = if (state.localModel.isDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onDownloadLocalModel,
                                enabled = !state.localModel.isDownloading && !state.localModel.isDownloaded,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(when {
                                    state.localModel.isDownloading -> "Downloading…"
                                    state.localModel.isDownloaded -> "Model installed"
                                    else -> "Download offline AI"
                                })
                            }
                            OutlinedButton(
                                onClick = { onTestAi(baseUrl, apiKey, model, true) },
                                enabled = state.localModel.isDownloaded && !state.isTestingAi
                            ) { Text(if (state.isTestingAi) "Checking…" else "Test") }
                        }
                    } else {
                        Text("Cloud AI (API key required)", fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("API Key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text("Model") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSaveAi(baseUrl, apiKey, model, false) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Save") }
                            OutlinedButton(
                                onClick = { onTestAi(baseUrl, apiKey, model, false) },
                                enabled = !state.isTestingAi,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.CloudDone, null)
                                Spacer(Modifier.width(4.dp))
                                Text(if (state.isTestingAi) "Testing…" else "Test API")
                            }
                        }
                    }
                    state.aiTestStatus?.let { status ->
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.startsWith("Success")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VolumeUp, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Audio & Text-to-Speech", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    val audio = state.settings.audio
                    LabeledSlider(
                        label = "Speech rate",
                        valueText = String.format(Locale.US, "%.2fx", audio.speechRate),
                        value = audio.speechRate,
                        range = 0.5f..1.8f,
                        onValueChange = { onUpdateAudio(audio.copy(speechRate = it)) }
                    )
                    LabeledSlider(
                        label = "Pitch",
                        valueText = String.format(Locale.US, "%.2f", audio.pitch),
                        value = audio.pitch,
                        range = 0.6f..1.5f,
                        onValueChange = { onUpdateAudio(audio.copy(pitch = it)) }
                    )
                    LabeledSlider(
                        label = "Pause between sentences",
                        valueText = String.format(Locale.US, "%.1fs", audio.pauseBetweenSentencesMs / 1000f),
                        value = audio.pauseBetweenSentencesMs.toFloat(),
                        range = 300f..8000f,
                        onValueChange = { onUpdateAudio(audio.copy(pauseBetweenSentencesMs = it.toLong())) }
                    )
                    if (state.availableVoices.isNotEmpty()) {
                        Text(
                            "Detected English voices: ${state.availableVoices.size} (default system voice used if unselected)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onPreviewVoice) {
                        Icon(Icons.Rounded.VolumeUp, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Test Voice")
                    }
                }
            }

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Content & Auto-Replenish Policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val policy = state.settings.content
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-replenish in background", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = policy.autoReplenishEnabled,
                            onCheckedChange = { onUpdateContent(policy.copy(autoReplenishEnabled = it)) }
                        )
                    }
                    LabeledSlider(
                        label = "Initial sentences per word",
                        valueText = policy.initialSentencesPerWord.toString(),
                        value = policy.initialSentencesPerWord.toFloat(),
                        range = 10f..50f,
                        onValueChange = { onUpdateContent(policy.copy(initialSentencesPerWord = it.toInt())) }
                    )
                    LabeledSlider(
                        label = "Replenish when unused ≤",
                        valueText = policy.replenishThreshold.toString(),
                        value = policy.replenishThreshold.toFloat(),
                        range = 2f..15f,
                        onValueChange = { onUpdateContent(policy.copy(replenishThreshold = it.toInt())) }
                    )
                    LabeledSlider(
                        label = "Replenish batch size",
                        valueText = policy.replenishBatchSize.toString(),
                        value = policy.replenishBatchSize.toFloat(),
                        range = 5f..30f,
                        onValueChange = { onUpdateContent(policy.copy(replenishBatchSize = it.toInt())) }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
