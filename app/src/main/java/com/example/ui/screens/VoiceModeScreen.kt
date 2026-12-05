package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.HanaMood
import com.example.data.PreferredLanguage
import com.example.ui.HanaViewModel
import com.example.ui.components.AudioWaveformBars
import com.example.ui.components.HanaAvatarView
import com.example.ui.theme.StatusListening
import com.example.ui.theme.StatusSpeaking

@Composable
fun VoiceModeScreen(
    viewModel: HanaViewModel,
    onBack: () -> Unit
) {
    BackHandler {
        viewModel.voiceManager.stopListening()
        viewModel.voiceManager.stopSpeaking()
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.voiceManager.stopListening()
        }
    }

    val context = LocalContext.current
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val mood by viewModel.currentMood.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()

    val currentLang = PreferredLanguage.fromCode(profile?.preferredLanguage)
    val speed = (profile?.voiceSpeed ?: 1.0).toFloat()
    val volume = (profile?.voiceVolume ?: 0.95).toFloat()

    var handsFreeLoop by remember { mutableStateOf(true) }
    var micPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    fun beginListeningCycle() {
        viewModel.voiceManager.startListening(currentLang) { spokenText ->
            viewModel.sendMessage(
                rawText = spokenText,
                isVoiceOrCallMode = true,
                speakReply = true,
                onVoiceReplyFinished = {
                    if (handsFreeLoop && micPermissionGranted) {
                        beginListeningCycle()
                    }
                }
            )
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionGranted = granted
        if (granted) {
            beginListeningCycle()
        } else {
            viewModel.showToast("Microphone permission is needed for voice conversation.")
        }
    }

    val lastHanaText = remember(messages, streamingState) {
        when {
            streamingState.isStreaming && streamingState.text.isNotBlank() -> streamingState.text
            streamingState.isThinking -> "Hana is thinking..."
            else -> messages.lastOrNull { it.role == "hana" }?.content
                ?: "Tap the mic and say hi in Indonesian or English."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        viewModel.voiceManager.stopListening()
                        viewModel.voiceManager.stopSpeaking()
                        onBack()
                    },
                    modifier = Modifier.testTag("voice_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to chat"
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.voice_mode_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = voiceState.activeVoiceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Language quick cycle chip
                FilterChip(
                    selected = true,
                    onClick = {
                        val next = when (currentLang) {
                            PreferredLanguage.BILINGUAL -> PreferredLanguage.INDONESIAN
                            PreferredLanguage.INDONESIAN -> PreferredLanguage.ENGLISH
                            PreferredLanguage.ENGLISH -> PreferredLanguage.BILINGUAL
                        }
                        viewModel.updatePreferences(preferredLanguage = next)
                    },
                    label = {
                        Text(
                            text = when (currentLang) {
                                PreferredLanguage.BILINGUAL -> "ID / EN"
                                PreferredLanguage.INDONESIAN -> "ID"
                                PreferredLanguage.ENGLISH -> "EN"
                            }
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // HANA Avatar Stage
            HanaAvatarView(
                mood = mood,
                size = 200.dp,
                micLevel = voiceState.micLevel,
                showMoodBadge = true
            )

            Spacer(modifier = Modifier.height(14.dp))

            AudioWaveformBars(
                isActive = voiceState.isListening || voiceState.isSpeaking,
                color = if (voiceState.isListening) StatusListening else StatusSpeaking
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Transcript / Response Display
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (voiceState.isListening) {
                        Text(
                            text = voiceState.partialTranscript.ifBlank { "Listening to you..." },
                            style = MaterialTheme.typography.bodyLarge,
                            color = StatusListening,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Text(
                            text = lastHanaText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    voiceState.voiceError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Speed, Volume & Hands-free quick controls
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hands-free auto-listen",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Switch(
                            checked = handsFreeLoop,
                            onCheckedChange = { handsFreeLoop = it }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = "Speech speed",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${"%.2f".format(speed)}x",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.widthIn(min = 40.dp)
                        )
                        Slider(
                            value = speed,
                            onValueChange = {
                                viewModel.updatePreferences(voiceSpeed = it.toDouble())
                            },
                            valueRange = 0.7f..1.5f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeUp,
                            contentDescription = "Voice volume",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${(volume * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.widthIn(min = 40.dp)
                        )
                        Slider(
                            value = volume,
                            onValueChange = {
                                viewModel.updatePreferences(voiceVolume = it.toDouble())
                            },
                            valueRange = 0.1f..1.0f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Primary Mic & Interrupt Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Interrupt button
                FilledTonalButton(
                    onClick = { viewModel.voiceManager.stopSpeaking() },
                    enabled = voiceState.isSpeaking,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("interrupt_speech_button"),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Interrupt")
                }

                // Big Mic Orb
                Surface(
                    onClick = {
                        if (voiceState.isListening) {
                            viewModel.voiceManager.stopListening()
                        } else if (micPermissionGranted) {
                            beginListeningCycle()
                        } else {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .testTag("voice_mic_orb"),
                    shape = CircleShape,
                    color = if (voiceState.isListening) StatusListening else MaterialTheme.colorScheme.primary,
                    tonalElevation = 8.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (voiceState.isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (voiceState.isListening) "Stop listening" else "Speak to Hana",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
        }
    }
}
