package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PreferredLanguage
import com.example.ui.HanaViewModel
import com.example.ui.components.AudioWaveformBars
import com.example.ui.components.HanaAvatarView
import com.example.ui.theme.StatusListening
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusSpeaking
import kotlinx.coroutines.delay

private const val TAG = "VideoCallScreen"

@Composable
fun VideoCallScreen(
    viewModel: HanaViewModel,
    onEndCall: () -> Unit
) {
    BackHandler {
        viewModel.voiceManager.stopListening()
        viewModel.voiceManager.stopSpeaking()
        onEndCall()
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.voiceManager.stopListening()
            viewModel.voiceManager.stopSpeaking()
        }
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val mood by viewModel.currentMood.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPerm = result[Manifest.permission.CAMERA] ?: hasCameraPerm
        hasMicPerm = result[Manifest.permission.RECORD_AUDIO] ?: hasMicPerm
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm || !hasMicPerm) {
            permLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    var callSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            callSeconds++
        }
    }

    var isCameraEnabled by remember { mutableStateOf(true) }
    var useFrontCamera by remember { mutableStateOf(true) }
    var isSpeakerMuted by remember { mutableStateOf(false) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    fun captureSnapshotAndAsk(promptText: String) {
        val lang = PreferredLanguage.fromCode(profile?.preferredLanguage)
        if (!hasCameraPerm || !isCameraEnabled) {
            viewModel.sendMessage(
                rawText = promptText,
                isVoiceOrCallMode = true,
                speakReply = !isSpeakerMuted
            )
            return
        }
        imageCapture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val bmp = imageProxyToScaledBitmap(image)
                    image.close()
                    viewModel.sendMessage(
                        rawText = promptText,
                        attachedBitmapOverride = bmp,
                        isVoiceOrCallMode = true,
                        speakReply = !isSpeakerMuted
                    )
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.w(TAG, "Frame capture skipped: ${exception.message}")
                    viewModel.sendMessage(
                        rawText = promptText,
                        isVoiceOrCallMode = true,
                        speakReply = !isSpeakerMuted
                    )
                }
            }
        )
    }

    val formattedTimer = remember(callSeconds) {
        val m = callSeconds / 60
        val s = callSeconds % 60
        "%02d:%02d".format(m, s)
    }

    val captionText = remember(voiceState, streamingState, messages) {
        when {
            voiceState.isListening -> voiceState.partialTranscript.ifBlank { "Listening..." }
            streamingState.isStreaming && streamingState.text.isNotBlank() -> streamingState.text
            streamingState.isThinking -> "Hana is looking & thinking..."
            else -> messages.lastOrNull { it.role == "hana" }?.content
                ?: "Tap the mic to talk with Hana. Tap the lens button to share your live camera view."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A070E),
                        Color(0xFF191022),
                        Color(0xFF0B0810)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Honest Call Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 14.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.08f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StatusOnline)
                    )
                    Text(
                        text = "HANA • AI Vision & Voice Call • $formattedTimer",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }

        // HANA Animated Avatar Stage
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .padding(bottom = 84.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HanaAvatarView(
                mood = mood,
                size = 220.dp,
                micLevel = voiceState.micLevel,
                showMoodBadge = true
            )

            Spacer(modifier = Modifier.height(14.dp))

            AudioWaveformBars(
                isActive = voiceState.isListening || voiceState.isSpeaking,
                color = if (voiceState.isListening) StatusListening else StatusSpeaking
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.09f)
            ) {
                Text(
                    text = captionText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.94f),
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }

        // Picture-in-Picture CameraX Preview
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 64.dp, end = 16.dp)
                .width(112.dp)
                .height(158.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                .background(Color(0xFF1F1629))
        ) {
            if (hasCameraPerm && isCameraEnabled) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }
                    },
                    update = { previewView ->
                        val providerFuture = ProcessCameraProvider.getInstance(context)
                        providerFuture.addListener({
                            runCatching {
                                val provider = providerFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val selector = if (useFrontCamera) {
                                    CameraSelector.DEFAULT_FRONT_CAMERA
                                } else {
                                    CameraSelector.DEFAULT_BACK_CAMERA
                                }
                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    preview,
                                    imageCapture
                                )
                            }.onFailure { e ->
                                Log.w(TAG, "Camera bind failed: ${e.message}")
                            }
                        }, ContextCompat.getMainExecutor(context))
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.VideocamOff,
                        contentDescription = "Camera off",
                        tint = Color.White.copy(alpha = 0.6f)
                    )
                }
            }
        }

        // Bottom Call Dock
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF1E1528).copy(alpha = 0.94f),
            tonalElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { isCameraEnabled = !isCameraEnabled },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isCameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                        contentDescription = "Toggle camera",
                        tint = Color.White
                    )
                }

                IconButton(
                    onClick = { useFrontCamera = !useFrontCamera },
                    enabled = isCameraEnabled && hasCameraPerm,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Cameraswitch,
                        contentDescription = "Switch camera",
                        tint = Color.White
                    )
                }

                // Speak / Interrupt Call Mic
                Surface(
                    onClick = {
                        if (voiceState.isSpeaking) {
                            viewModel.voiceManager.stopSpeaking()
                        } else if (voiceState.isListening) {
                            viewModel.voiceManager.stopListening()
                        } else if (hasMicPerm) {
                            val lang = PreferredLanguage.fromCode(profile?.preferredLanguage)
                            viewModel.voiceManager.startListening(lang) { transcript ->
                                captureSnapshotAndAsk(transcript)
                            }
                        } else {
                            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        }
                    },
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .testTag("call_mic_button"),
                    shape = CircleShape,
                    color = if (voiceState.isListening) StatusListening else MaterialTheme.colorScheme.primary
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (voiceState.isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Talk to Hana",
                            tint = Color.White
                        )
                    }
                }

                // Snap Camera & Ask Hana what she sees
                IconButton(
                    onClick = {
                        captureSnapshotAndAsk("Look at what I'm showing you right now and react naturally.")
                    },
                    enabled = isCameraEnabled && hasCameraPerm,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("call_vision_snap_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CenterFocusStrong,
                        contentDescription = "Show camera frame to Hana",
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }

                IconButton(
                    onClick = {
                        isSpeakerMuted = !isSpeakerMuted
                        if (isSpeakerMuted) viewModel.voiceManager.stopSpeaking()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isSpeakerMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = "Toggle speaker",
                        tint = Color.White
                    )
                }

                Surface(
                    onClick = {
                        viewModel.voiceManager.stopListening()
                        viewModel.voiceManager.stopSpeaking()
                        onEndCall()
                    },
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .testTag("end_call_button"),
                    shape = CircleShape,
                    color = Color(0xFFDC2626)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End call",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

private fun imageProxyToScaledBitmap(image: ImageProxy): Bitmap? {
    return runCatching {
        val rawBitmap = image.toBitmap()
        val rotation = image.imageInfo.rotationDegrees.toFloat()
        val matrix = Matrix().apply {
            if (rotation != 0f) postRotate(rotation)
        }
        val rotated = Bitmap.createBitmap(
            rawBitmap,
            0,
            0,
            rawBitmap.width,
            rawBitmap.height,
            matrix,
            true
        )
        val maxDim = 640
        val scale = minOf(
            maxDim.toFloat() / rotated.width,
            maxDim.toFloat() / rotated.height,
            1f
        )
        if (scale < 1f) {
            Bitmap.createScaledBitmap(
                rotated,
                (rotated.width * scale).toInt(),
                (rotated.height * scale).toInt(),
                true
            )
        } else {
            rotated
        }
    }.getOrNull()
}
