package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.ai.HanaAiRepository
import com.example.data.ChatMessage
import com.example.data.ChatSession
import com.example.data.HanaFirestoreRepository
import com.example.data.HanaMood
import com.example.data.MemoryFact
import com.example.data.PreferredLanguage
import com.example.data.ThemeMode
import com.example.data.UserProfile
import com.example.util.ImageStorageHelper
import com.example.voice.HanaVoiceManager
import com.example.voice.VoiceUiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "HanaViewModel"

data class StreamingUiState(
    val isStreaming: Boolean = false,
    val isThinking: Boolean = false,
    val text: String = "",
    val mood: HanaMood = HanaMood.IDLE
)

data class ImageGenState(
    val isGenerating: Boolean = false,
    val lastGeneratedPath: String? = null,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class HanaViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val firestoreRepo: HanaFirestoreRepository,
    private val aiRepo: HanaAiRepository,
    val voiceManager: HanaVoiceManager
) : ViewModel() {

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _streamingState = MutableStateFlow(StreamingUiState())
    val streamingState: StateFlow<StreamingUiState> = _streamingState.asStateFlow()

    private val _imageGenState = MutableStateFlow(ImageGenState())
    val imageGenState: StateFlow<ImageGenState> = _imageGenState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private val _pendingAttachmentBitmap = MutableStateFlow<Bitmap?>(null)
    val pendingAttachmentBitmap: StateFlow<Bitmap?> = _pendingAttachmentBitmap.asStateFlow()

    private var activeGenerationJob: Job? = null

    val voiceState: StateFlow<VoiceUiState> = voiceManager.state

    val userProfile: StateFlow<UserProfile?> = firestoreRepo.observeProfile(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing profile", fsErr ?: error)
            _errorMessage.value = (fsErr ?: error).localizedMessage ?: "Failed to load profile."
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val sessions: StateFlow<List<ChatSession>> = firestoreRepo.observeSessions(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing sessions", fsErr ?: error)
            _errorMessage.value = (fsErr ?: error).localizedMessage ?: "Failed to load sessions."
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val filteredSessions: StateFlow<List<ChatSession>> = combine(sessions, _searchQuery) { list, q ->
        val trimmed = q.trim()
        if (trimmed.isEmpty()) list
        else list.filter {
            it.title.contains(trimmed, ignoreCase = true) ||
                it.lastMessagePreview.contains(trimmed, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val memories: StateFlow<List<MemoryFact>> = firestoreRepo.observeMemories(currentUserId)
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing memories", fsErr ?: error)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val messages: StateFlow<List<ChatMessage>> = _activeSessionId
        .flatMapLatest { sessionId ->
            if (sessionId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                firestoreRepo.observeMessages(currentUserId, sessionId)
                    .catch { error ->
                        val fsErr = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fsErr == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing messages", fsErr ?: error)
                        _errorMessage.value = (fsErr ?: error).localizedMessage ?: "Failed to load messages."
                        emit(emptyList())
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val currentMood: StateFlow<HanaMood> = combine(
        voiceState,
        _streamingState,
        messages
    ) { vState, stream, msgList ->
        when {
            vState.isListening -> HanaMood.LISTENING
            vState.isSpeaking -> HanaMood.SPEAKING
            stream.isThinking -> HanaMood.THINKING
            stream.isStreaming -> stream.mood
            else -> {
                val lastHana = msgList.lastOrNull { it.role == "hana" }
                HanaMood.fromRaw(lastHana?.mood)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), HanaMood.IDLE)

    init {
        viewModelScope.launch {
            val displayName = Firebase.auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: "Friend"
            firestoreRepo.ensureUserProfile(currentUserId, displayName)
        }
        viewModelScope.launch {
            userProfile.collect { profile ->
                if (profile != null) {
                    voiceManager.updateSettings(
                        language = PreferredLanguage.fromCode(profile.preferredLanguage),
                        speed = profile.voiceSpeed.toFloat(),
                        volume = profile.voiceVolume.toFloat()
                    )
                }
            }
        }
        viewModelScope.launch {
            sessions.collect { list ->
                if (_activeSessionId.value == null && list.isNotEmpty()) {
                    _activeSessionId.value = list.first().id
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearError() {
        _errorMessage.value = null
        voiceManager.clearError()
    }

    fun clearToast() {
        _statusToast.value = null
    }

    fun showToast(msg: String) {
        _statusToast.value = msg
    }

    fun attachImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val bmp = ImageStorageHelper.decodeSampledBitmapFromUri(appContext, uri)
            if (bmp != null) {
                _pendingAttachmentBitmap.value = bmp
            } else {
                _errorMessage.value = "Could not load selected image."
            }
        }
    }

    fun clearPendingAttachment() {
        _pendingAttachmentBitmap.value = null
    }

    fun selectSession(sessionId: String) {
        if (_activeSessionId.value != sessionId) {
            activeGenerationJob?.cancel()
            _streamingState.value = StreamingUiState()
            voiceManager.stopSpeaking()
            _activeSessionId.value = sessionId
        }
    }

    fun createNewSession(withHanaGreeting: Boolean = false) {
        viewModelScope.launch {
            activeGenerationJob?.cancel()
            _streamingState.value = StreamingUiState()
            voiceManager.stopSpeaking()
            val result = firestoreRepo.createSession(currentUserId, "New Chat")
            result.onSuccess { newId ->
                _activeSessionId.value = newId
                if (withHanaGreeting) {
                    initiateConversationInSession(newId)
                }
            }.onFailure { e ->
                _errorMessage.value = e.localizedMessage ?: "Failed to create chat session."
            }
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            firestoreRepo.renameSession(currentUserId, sessionId, newTitle)
                .onFailure { e ->
                    _errorMessage.value = e.localizedMessage ?: "Failed to rename chat."
                }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) {
                _activeSessionId.value = sessions.value.firstOrNull { it.id != sessionId }?.id
            }
            firestoreRepo.deleteSession(currentUserId, sessionId)
                .onFailure { e ->
                    _errorMessage.value = e.localizedMessage ?: "Failed to delete chat."
                }
        }
    }

    fun initiateConversation() {
        viewModelScope.launch {
            val sessionId = ensureActiveSessionId() ?: return@launch
            initiateConversationInSession(sessionId)
        }
    }

    private suspend fun initiateConversationInSession(sessionId: String) {
        _streamingState.value = StreamingUiState(isThinking = true, mood = HanaMood.THINKING)
        try {
            val profile = userProfile.value
            val userName = profile?.displayName ?: "Friend"
            val lang = PreferredLanguage.fromCode(profile?.preferredLanguage)
            val (mood, text) = aiRepo.generateConversationStarter(userName, lang, memories.value)
            val titleSnippet = text.take(42).trim()
            firestoreRepo.addMessage(
                userId = currentUserId,
                sessionId = sessionId,
                role = "hana",
                content = text,
                mood = mood,
                sessionTitleOverride = if (messages.value.isEmpty()) titleSnippet else null
            )
            if (profile?.autoSpeakReplies == true) {
                voiceManager.speak(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Starter failed", e)
            _errorMessage.value = e.localizedMessage ?: "HANA couldn't start the conversation."
        } finally {
            _streamingState.value = StreamingUiState()
        }
    }

    fun sendMessage(
        rawText: String,
        attachedBitmapOverride: Bitmap? = null,
        isVoiceOrCallMode: Boolean = false,
        speakReply: Boolean = false,
        onVoiceReplyFinished: (() -> Unit)? = null
    ) {
        val trimmed = rawText.trim()
        val bitmapToUse = attachedBitmapOverride ?: _pendingAttachmentBitmap.value
        if (trimmed.isEmpty() && bitmapToUse == null) return

        // Support /imagine shortcut in chat!
        if (!isVoiceOrCallMode && trimmed.startsWith("/imagine ", ignoreCase = true)) {
            val prompt = trimmed.removeRange(0, 9).trim()
            if (prompt.isNotEmpty()) {
                generateImageInChat(prompt, "1:1")
                return
            }
        }

        _pendingAttachmentBitmap.value = null
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val sessionId = ensureActiveSessionId() ?: return@launch
            val existingHistory = messages.value
            val isFirstTurn = existingHistory.isEmpty()

            val savedAttachPath = if (bitmapToUse != null && !isVoiceOrCallMode) {
                ImageStorageHelper.saveBitmapLocally(appContext, bitmapToUse)
            } else null

            val userDisplayContent = trimmed.ifBlank { "Look at this photo." }
            val titleHint = if (isFirstTurn) userDisplayContent.take(44) else null

            val userAddResult = firestoreRepo.addMessage(
                userId = currentUserId,
                sessionId = sessionId,
                role = "user",
                content = userDisplayContent,
                mood = HanaMood.LISTENING,
                hasImageAttachment = bitmapToUse != null,
                localImagePath = savedAttachPath,
                sessionTitleOverride = titleHint
            )
            if (userAddResult.isFailure) {
                _errorMessage.value = userAddResult.exceptionOrNull()?.localizedMessage ?: "Failed to save message."
                return@launch
            }

            streamHanaResponse(
                sessionId = sessionId,
                history = existingHistory,
                userPrompt = userDisplayContent,
                attachedBitmap = bitmapToUse,
                isVoiceOrCallMode = isVoiceOrCallMode,
                speakReply = speakReply || (userProfile.value?.autoSpeakReplies == true),
                onVoiceReplyFinished = onVoiceReplyFinished
            )
        }
    }

    fun regenerateLastResponse() {
        val currentList = messages.value
        val sessionId = _activeSessionId.value ?: return
        val lastHana = currentList.lastOrNull { it.role == "hana" && !it.hasGeneratedImage } ?: return
        val lastUserIndex = currentList.indexOfLast { it.role == "user" }
        if (lastUserIndex < 0) return
        val lastUser = currentList[lastUserIndex]
        val historyBeforeTurn = currentList.take(lastUserIndex)

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            firestoreRepo.deleteMessage(currentUserId, sessionId, lastHana.id)
            streamHanaResponse(
                sessionId = sessionId,
                history = historyBeforeTurn,
                userPrompt = lastUser.content,
                attachedBitmap = null,
                isVoiceOrCallMode = false,
                speakReply = userProfile.value?.autoSpeakReplies == true,
                onVoiceReplyFinished = null
            )
        }
    }

    private suspend fun streamHanaResponse(
        sessionId: String,
        history: List<ChatMessage>,
        userPrompt: String,
        attachedBitmap: Bitmap?,
        isVoiceOrCallMode: Boolean,
        speakReply: Boolean,
        onVoiceReplyFinished: (() -> Unit)?
    ) {
        val profile = userProfile.value
        val userName = profile?.displayName ?: "Friend"
        val lang = PreferredLanguage.fromCode(profile?.preferredLanguage)

        _streamingState.value = StreamingUiState(
            isStreaming = true,
            isThinking = true,
            text = "",
            mood = HanaMood.THINKING
        )

        var finalReplyText = ""
        var finalMood = HanaMood.SPEAKING

        try {
            aiRepo.streamChatReply(
                userName = userName,
                preferredLanguage = lang,
                memories = memories.value,
                historyMessages = history,
                userText = userPrompt,
                attachedBitmap = attachedBitmap,
                isVoiceOrCallMode = isVoiceOrCallMode
            ).collect { chunk ->
                finalReplyText = chunk.displayText
                finalMood = chunk.detectedMood
                _streamingState.value = StreamingUiState(
                    isStreaming = true,
                    isThinking = false,
                    text = chunk.displayText,
                    mood = chunk.detectedMood
                )
            }

            if (finalReplyText.isNotBlank()) {
                firestoreRepo.addMessage(
                    userId = currentUserId,
                    sessionId = sessionId,
                    role = "hana",
                    content = finalReplyText,
                    mood = finalMood
                )
                if (speakReply) {
                    voiceManager.speak(finalReplyText, onFinished = onVoiceReplyFinished)
                }
                // Background memory extraction
                viewModelScope.launch {
                    val extracted = aiRepo.extractMemoryIfRelevant(userPrompt, finalReplyText)
                    if (extracted != null && extracted.shouldSave) {
                        val duplicate = memories.value.any {
                            it.fact.equals(extracted.fact, ignoreCase = true)
                        }
                        if (!duplicate) {
                            firestoreRepo.addMemory(currentUserId, extracted.fact, extracted.category)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Streaming failed", e)
            _errorMessage.value = e.localizedMessage ?: "HANA encountered an error responding."
        } finally {
            _streamingState.value = StreamingUiState()
        }
    }

    fun generateImageInChat(prompt: String, aspectRatio: String = "1:1") {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) return

        viewModelScope.launch {
            val sessionId = ensureActiveSessionId() ?: return@launch
            _imageGenState.value = ImageGenState(isGenerating = true)
            _streamingState.value = StreamingUiState(isThinking = true, mood = HanaMood.THINKING)

            val isFirstTurn = messages.value.isEmpty()
            firestoreRepo.addMessage(
                userId = currentUserId,
                sessionId = sessionId,
                role = "user",
                content = "Create an image: $cleanPrompt",
                mood = HanaMood.LISTENING,
                sessionTitleOverride = if (isFirstTurn) cleanPrompt.take(44) else null
            )

            try {
                val bitmap = aiRepo.generateImage(cleanPrompt, aspectRatio)
                val savedPath = ImageStorageHelper.saveBitmapLocally(appContext, bitmap)
                firestoreRepo.addMessage(
                    userId = currentUserId,
                    sessionId = sessionId,
                    role = "hana",
                    content = "Here is what I created for \"$cleanPrompt\".",
                    mood = HanaMood.HAPPY,
                    hasGeneratedImage = true,
                    localImagePath = savedPath
                )
                _imageGenState.value = ImageGenState(isGenerating = false, lastGeneratedPath = savedPath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                val msg = e.localizedMessage ?: "Image generation failed."
                _imageGenState.value = ImageGenState(isGenerating = false, error = msg)
                _errorMessage.value = msg
            } finally {
                _streamingState.value = StreamingUiState()
            }
        }
    }

    fun saveImageToGallery(localPath: String?) {
        viewModelScope.launch {
            val res = ImageStorageHelper.saveImageToGallery(appContext, localPath)
            res.onSuccess {
                _statusToast.value = "Saved to Pictures/HanaAI"
            }.onFailure { e ->
                _errorMessage.value = e.localizedMessage ?: "Could not save image."
            }
        }
    }

    fun addManualMemory(fact: String, category: String = "personal") {
        viewModelScope.launch {
            firestoreRepo.addMemory(currentUserId, fact, category)
                .onSuccess { _statusToast.value = "Memory saved" }
                .onFailure { e -> _errorMessage.value = e.localizedMessage ?: "Failed to save memory." }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            firestoreRepo.deleteMemory(currentUserId, memoryId)
                .onFailure { e -> _errorMessage.value = e.localizedMessage ?: "Failed to delete memory." }
        }
    }

    fun updatePreferences(
        displayName: String? = null,
        preferredLanguage: PreferredLanguage? = null,
        themeMode: ThemeMode? = null,
        voiceSpeed: Double? = null,
        voiceVolume: Double? = null,
        autoSpeakReplies: Boolean? = null
    ) {
        viewModelScope.launch {
            firestoreRepo.updateProfilePreferences(
                userId = currentUserId,
                displayName = displayName,
                preferredLanguage = preferredLanguage,
                themeMode = themeMode,
                voiceSpeed = voiceSpeed,
                voiceVolume = voiceVolume,
                autoSpeakReplies = autoSpeakReplies
            ).onFailure { e ->
                _errorMessage.value = e.localizedMessage ?: "Failed to update settings."
            }
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        _streamingState.value = StreamingUiState()
    }

    private suspend fun ensureActiveSessionId(): String? {
        val current = _activeSessionId.value
        if (!current.isNullOrBlank()) return current
        val created = firestoreRepo.createSession(currentUserId, "New Chat")
        return created.fold(
            onSuccess = { newId ->
                _activeSessionId.value = newId
                newId
            },
            onFailure = { e ->
                _errorMessage.value = e.localizedMessage ?: "Failed to create session."
                null
            }
        )
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }

    companion object {
        fun provideFactory(
            application: Application,
            currentUserId: String
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val dbId = application.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                HanaViewModel(
                    appContext = application.applicationContext,
                    currentUserId = currentUserId,
                    firestoreRepo = HanaFirestoreRepository(db),
                    aiRepo = HanaAiRepository(),
                    voiceManager = HanaVoiceManager(application.applicationContext)
                )
            }
        }
    }
}
