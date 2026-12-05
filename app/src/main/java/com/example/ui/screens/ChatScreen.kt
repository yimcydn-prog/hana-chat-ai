package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.PreferredLanguage
import com.example.ui.HanaViewModel
import com.example.ui.components.ChatMessageBubble
import com.example.ui.components.HanaAvatarView
import com.example.ui.components.ImagePreviewDialog
import com.example.ui.components.MarkdownText
import com.example.ui.components.SessionDrawerContent
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: HanaViewModel,
    onOpenVoiceMode: () -> Unit,
    onOpenVideoCall: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val sessions by viewModel.filteredSessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val imageGenState by viewModel.imageGenState.collectAsStateWithLifecycle()
    val mood by viewModel.currentMood.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val pendingBitmap by viewModel.pendingAttachmentBitmap.collectAsStateWithLifecycle()
    val errorMsg by viewModel.errorMessage.collectAsStateWithLifecycle()
    val toastMsg by viewModel.statusToast.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var showImageStudio by remember { mutableStateOf(false) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachImageFromUri(uri)
        }
    }

    var micPermGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermGranted = granted
        if (granted) {
            val lang = PreferredLanguage.fromCode(profile?.preferredLanguage)
            viewModel.voiceManager.startListening(lang) { transcript ->
                inputText = if (inputText.isBlank()) transcript else "$inputText $transcript"
            }
        }
    }

    LaunchedEffect(errorMsg) {
        if (!errorMsg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(errorMsg.orEmpty())
            viewModel.clearError()
        }
    }

    LaunchedEffect(toastMsg) {
        if (!toastMsg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(toastMsg.orEmpty())
            viewModel.clearToast()
        }
    }

    LaunchedEffect(messages.size, streamingState.text) {
        if (messages.isNotEmpty() || streamingState.isStreaming) {
            val targetIdx = messages.size
            if (targetIdx > 0) {
                listState.animateScrollToItem(targetIdx - 1)
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedScreen = maxWidth >= 840.dp

        val mainContent: @Composable (showDrawerButton: Boolean) -> Unit = { showMenu ->
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        navigationIcon = {
                            if (showMenu) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button")
                                ) {
                                    Icon(Icons.Default.Menu, contentDescription = "Chat history")
                                }
                            }
                        },
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_hana_idle),
                                    contentDescription = "Hana avatar",
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                                Column {
                                    Text(
                                        text = "HANA",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = mood.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = onOpenVoiceMode,
                                modifier = Modifier.testTag("open_voice_mode_button")
                            ) {
                                Icon(Icons.Default.GraphicEq, contentDescription = "Voice mode")
                            }
                            IconButton(
                                onClick = onOpenVideoCall,
                                modifier = Modifier.testTag("open_video_call_button")
                            ) {
                                Icon(Icons.Default.Videocam, contentDescription = "Video call")
                            }
                            IconButton(
                                onClick = { showImageStudio = true },
                                modifier = Modifier.testTag("open_image_studio_button")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = "Create image")
                            }
                            IconButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("open_settings_button")
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = "Settings")
                            }
                        }
                    )
                },
                bottomBar = {
                    Surface(
                        tonalElevation = 3.dp,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .imePadding()
                            .navigationBarsPadding()
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 760.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (pendingBitmap != null) {
                                Box(modifier = Modifier.size(72.dp)) {
                                    Image(
                                        bitmap = pendingBitmap!!.asImageBitmap(),
                                        contentDescription = "Pending attachment",
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(12.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Surface(
                                        onClick = { viewModel.clearPendingAttachment() },
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(22.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Remove image",
                                            tint = Color.White,
                                            modifier = Modifier.padding(3.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier.testTag("attach_image_button")
                                ) {
                                    Icon(
                                        Icons.Default.AddPhotoAlternate,
                                        contentDescription = "Attach image"
                                    )
                                }

                                OutlinedTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    placeholder = { Text("Ngobrol sama Hana... / Message Hana...") },
                                    maxLines = 5,
                                    shape = RoundedCornerShape(24.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("chat_message_input")
                                )

                                IconButton(
                                    onClick = {
                                        if (voiceState.isListening) {
                                            viewModel.voiceManager.stopListening()
                                        } else if (micPermGranted) {
                                            val lang = PreferredLanguage.fromCode(profile?.preferredLanguage)
                                            viewModel.voiceManager.startListening(lang) { transcript ->
                                                inputText = if (inputText.isBlank()) transcript else "$inputText $transcript"
                                            }
                                        } else {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier.testTag("chat_mic_button")
                                ) {
                                    Icon(
                                        imageVector = if (voiceState.isListening) Icons.Default.MicOff else Icons.Default.Mic,
                                        contentDescription = "Dictate message",
                                        tint = if (voiceState.isListening) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }

                                if (streamingState.isStreaming) {
                                    Surface(
                                        onClick = { viewModel.stopGeneration() },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Default.Stop,
                                                contentDescription = "Stop generating",
                                                tint = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                } else {
                                    Surface(
                                        onClick = {
                                            val outgoing = inputText
                                            inputText = ""
                                            viewModel.sendMessage(outgoing)
                                        },
                                        enabled = inputText.isNotBlank() || pendingBitmap != null,
                                        shape = CircleShape,
                                        color = if (inputText.isNotBlank() || pendingBitmap != null) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("send_message_button")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.Send,
                                                contentDescription = "Send message",
                                                tint = if (inputText.isNotBlank() || pendingBitmap != null) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxSize()
                    ) {
                        if (imageGenState.isGenerating) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Hana is creating your image (30-60s)...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }

                        if (messages.isEmpty() && !streamingState.isStreaming && !streamingState.isThinking) {
                            EmptyChatHero(
                                mood = mood,
                                userName = profile?.displayName ?: "Friend",
                                onQuickPrompt = { prompt -> viewModel.sendMessage(prompt) },
                                onLetHanaStart = { viewModel.initiateConversation() },
                                onOpenImageStudio = { showImageStudio = true }
                            )
                        } else {
                            val lastHanaIndex = remember(messages) {
                                messages.indexOfLast { it.role == "hana" && !it.hasGeneratedImage }
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(messages, key = { _, m -> m.id }) { index, msg ->
                                    ChatMessageBubble(
                                        message = msg,
                                        isLastHanaMessage = index == lastHanaIndex,
                                        isSpeakingThis = voiceState.isSpeaking && index == lastHanaIndex,
                                        onCopy = { txt ->
                                            clipboard.setText(AnnotatedString(txt))
                                            viewModel.showToast("Copied to clipboard")
                                        },
                                        onSpeakToggle = { txt ->
                                            if (voiceState.isSpeaking) {
                                                viewModel.voiceManager.stopSpeaking()
                                            } else {
                                                viewModel.voiceManager.speak(txt)
                                            }
                                        },
                                        onRegenerate = { viewModel.regenerateLastResponse() },
                                        onImageClick = { path -> previewImagePath = path },
                                        onSaveImage = { path -> viewModel.saveImageToGallery(path) }
                                    )
                                }

                                if (streamingState.isThinking || streamingState.isStreaming) {
                                    item(key = "streaming_bubble") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.Start
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.img_hana_thinking),
                                                contentDescription = "Hana thinking",
                                                modifier = Modifier
                                                    .padding(top = 4.dp, end = 10.dp)
                                                    .size(32.dp)
                                                    .clip(CircleShape),
                                                contentScale = ContentScale.Crop
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(
                                                    topStart = 20.dp,
                                                    topEnd = 20.dp,
                                                    bottomStart = 6.dp,
                                                    bottomEnd = 20.dp
                                                ),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow
                                            ) {
                                                Box(modifier = Modifier.padding(14.dp)) {
                                                    if (streamingState.text.isBlank()) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                        ) {
                                                            CircularProgressIndicator(
                                                                modifier = Modifier.size(16.dp),
                                                                strokeWidth = 2.dp
                                                            )
                                                            Text(
                                                                text = "Hana is thinking...",
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    } else {
                                                        MarkdownText(
                                                            markdown = streamingState.text,
                                                            textColor = MaterialTheme.colorScheme.onSurface
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isExpandedScreen) {
            Row(modifier = Modifier.fillMaxSize()) {
                SessionDrawerContent(
                    sessions = sessions,
                    activeSessionId = activeSessionId,
                    searchQuery = searchQuery,
                    onSearchQueryChange = viewModel::setSearchQuery,
                    onSelectSession = viewModel::selectSession,
                    onNewChat = { viewModel.createNewSession(withHanaGreeting = false) },
                    onLetHanaStart = { viewModel.createNewSession(withHanaGreeting = true) },
                    onRenameSession = viewModel::renameSession,
                    onDeleteSession = viewModel::deleteSession,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier
                        .width(300.dp)
                        .fillMaxHeight()
                )
                Box(modifier = Modifier.weight(1f)) {
                    mainContent(false)
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(modifier = Modifier.width(304.dp)) {
                        SessionDrawerContent(
                            sessions = sessions,
                            activeSessionId = activeSessionId,
                            searchQuery = searchQuery,
                            onSearchQueryChange = viewModel::setSearchQuery,
                            onSelectSession = {
                                viewModel.selectSession(it)
                                scope.launch { drawerState.close() }
                            },
                            onNewChat = {
                                viewModel.createNewSession(withHanaGreeting = false)
                                scope.launch { drawerState.close() }
                            },
                            onLetHanaStart = {
                                viewModel.createNewSession(withHanaGreeting = true)
                                scope.launch { drawerState.close() }
                            },
                            onRenameSession = viewModel::renameSession,
                            onDeleteSession = viewModel::deleteSession,
                            onOpenSettings = {
                                scope.launch { drawerState.close() }
                                onOpenSettings()
                            }
                        )
                    }
                }
            ) {
                mainContent(true)
            }
        }
    }

    if (showImageStudio) {
        ImageStudioSheet(
            isGenerating = imageGenState.isGenerating,
            onDismiss = { showImageStudio = false },
            onGenerate = { prompt, ratio ->
                viewModel.generateImageInChat(prompt, ratio)
            }
        )
    }

    previewImagePath?.let { path ->
        ImagePreviewDialog(
            imagePath = path,
            onDismiss = { previewImagePath = null },
            onSaveToGallery = { viewModel.saveImageToGallery(it) }
        )
    }
}

@Composable
private fun EmptyChatHero(
    mood: com.example.data.HanaMood,
    userName: String,
    onQuickPrompt: (String) -> Unit,
    onLetHanaStart: () -> Unit,
    onOpenImageStudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        HanaAvatarView(
            mood = mood,
            size = 152.dp,
            showMoodBadge = true
        )
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "Hey $userName, I'm Hana.",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Ngobrol santai, curhat tengah malam, brainstorm ide, atau bikin gambar — aku di sini.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SuggestionChip(
                onClick = onLetHanaStart,
                label = { Text("✨ Let Hana start the conversation") },
                modifier = Modifier.testTag("empty_hana_start_chip")
            )
            SuggestionChip(
                onClick = { onQuickPrompt("Ceritain dong malam ini kamu lagi mood apa?") },
                label = { Text("💬 \"Ceritain dong malam ini kamu lagi mood apa?\"") }
            )
            SuggestionChip(
                onClick = { onQuickPrompt("Tease me a little and tell me an unpopular opinion you secretly hold.") },
                label = { Text("😏 \"Tease me & share a bold opinion\"") }
            )
            SuggestionChip(
                onClick = onOpenImageStudio,
                label = { Text("🎨 Generate an image with Hana") }
            )
        }
    }
}
