package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiChatService
import com.example.data.ChatRepository
import com.example.model.AssistantPersona
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.ModelMode
import com.example.model.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "ChatViewModel"

sealed interface StreamingUiState {
    data object Idle : StreamingUiState
    data class Thinking(val modelName: String) : StreamingUiState
    data class Streaming(val text: String, val modelName: String) : StreamingUiState
    data class Error(val message: String, val failedPrompt: String? = null) : StreamingUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: ChatRepository,
    private val aiService: AiChatService,
    private val currentUserId: String
) : ViewModel() {

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _selectedModelMode = MutableStateFlow(ModelMode.SMART)
    val selectedModelMode: StateFlow<ModelMode> = _selectedModelMode.asStateFlow()

    private val _selectedPersona = MutableStateFlow(AssistantPersona.GENERAL)
    val selectedPersona: StateFlow<AssistantPersona> = _selectedPersona.asStateFlow()

    private val _streamingState = MutableStateFlow<StreamingUiState>(StreamingUiState.Idle)
    val streamingState: StateFlow<StreamingUiState> = _streamingState.asStateFlow()

    private val _mutationError = MutableStateFlow<String?>(null)
    val mutationError: StateFlow<String?> = _mutationError.asStateFlow()

    private var activeGenerationJob: Job? = null

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing conversations", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل المحادثات"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        _activeConversationId
            .flatMapLatest { convId ->
                if (convId == null) {
                    flowOf(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(currentUserId, convId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing messages", rootError)
                            emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل الرسائل"))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Success(emptyList())
            )

    fun startNewChat() {
        stopGeneration()
        _activeConversationId.value = null
        _streamingState.value = StreamingUiState.Idle
        _mutationError.value = null
    }

    fun selectConversation(conversation: Conversation) {
        if (conversation.id == _activeConversationId.value) return
        stopGeneration()
        _activeConversationId.value = conversation.id
        _selectedModelMode.value = ModelMode.fromId(conversation.modelMode)
        _selectedPersona.value = AssistantPersona.fromId(conversation.personaId)
        _streamingState.value = StreamingUiState.Idle
        _mutationError.value = null
    }

    fun setModelMode(mode: ModelMode) {
        _selectedModelMode.value = mode
    }

    fun setPersona(persona: AssistantPersona) {
        _selectedPersona.value = persona
    }

    fun dismissMutationError() {
        _mutationError.value = null
    }

    fun dismissStreamingError() {
        if (_streamingState.value is StreamingUiState.Error) {
            _streamingState.value = StreamingUiState.Idle
        }
    }

    fun stopGeneration() {
        val currentStreaming = (_streamingState.value as? StreamingUiState.Streaming)?.text
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        if (!currentStreaming.isNullOrBlank()) {
            val convId = _activeConversationId.value
            val mode = _selectedModelMode.value
            val persona = _selectedPersona.value
            val existingMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()
            val convTitle = (conversationsState.value as? UiState.Success)?.data
                ?.firstOrNull { it.id == convId }?.title ?: "محادثة جديدة"
            if (convId != null) {
                viewModelScope.launch {
                    repository.addMessage(
                        conversationId = convId,
                        role = "model",
                        text = currentStreaming,
                        hasImage = false,
                        modelUsed = mode.modelName
                    )
                    repository.updateConversationMeta(
                        conversationId = convId,
                        title = convTitle,
                        modelMode = mode,
                        persona = persona,
                        lastMessagePreview = currentStreaming,
                        messageCount = (existingMessages.size + 1).toLong()
                    )
                }
            }
        }
        _streamingState.value = StreamingUiState.Idle
    }

    fun sendMessage(prompt: String, attachedBitmap: Bitmap? = null) {
        val trimmedPrompt = prompt.trim()
        if (trimmedPrompt.isEmpty() && attachedBitmap == null) return
        if (_streamingState.value is StreamingUiState.Thinking ||
            _streamingState.value is StreamingUiState.Streaming
        ) {
            return
        }

        val effectivePrompt = trimmedPrompt.ifEmpty { "حلل هذه الصورة واشرح محتواها بالتفصيل." }
        val mode = _selectedModelMode.value
        val persona = _selectedPersona.value
        val priorMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()

        activeGenerationJob = viewModelScope.launch {
            _streamingState.value = StreamingUiState.Thinking(mode.modelName)
            try {
                var convId = _activeConversationId.value
                var convTitle: String
                if (convId == null) {
                    convTitle = deriveTitle(effectivePrompt)
                    val createResult = repository.createConversation(
                        title = convTitle,
                        modelMode = mode,
                        persona = persona
                    )
                    convId = createResult.getOrElse { err ->
                        _streamingState.value = StreamingUiState.Error(
                            message = err.localizedMessage ?: "تعذر إنشاء المحادثة",
                            failedPrompt = effectivePrompt
                        )
                        return@launch
                    }
                    _activeConversationId.value = convId
                } else {
                    convTitle = (conversationsState.value as? UiState.Success)?.data
                        ?.firstOrNull { it.id == convId }?.title
                        ?.takeIf { it.isNotBlank() && it != "محادثة جديدة" }
                        ?: deriveTitle(effectivePrompt)
                }

                // Persist user turn before calling Gemini
                val userSave = repository.addMessage(
                    conversationId = convId,
                    role = "user",
                    text = effectivePrompt,
                    hasImage = attachedBitmap != null,
                    modelUsed = null
                )
                if (userSave.isFailure) {
                    val err = userSave.exceptionOrNull()
                    _streamingState.value = StreamingUiState.Error(
                        message = err?.localizedMessage ?: "تعذر حفظ رسالتك",
                        failedPrompt = effectivePrompt
                    )
                    return@launch
                }

                repository.updateConversationMeta(
                    conversationId = convId,
                    title = convTitle,
                    modelMode = mode,
                    persona = persona,
                    lastMessagePreview = effectivePrompt,
                    messageCount = (priorMessages.size + 1).toLong()
                )

                val result = aiService.streamChatReply(
                    history = priorMessages,
                    userPrompt = effectivePrompt,
                    attachedBitmap = attachedBitmap,
                    modelMode = mode,
                    persona = persona,
                    onStreamChunk = { accumulated, activeModel ->
                        _streamingState.value = StreamingUiState.Streaming(accumulated, activeModel)
                    }
                )

                if (result.text.isNotBlank()) {
                    repository.addMessage(
                        conversationId = convId,
                        role = "model",
                        text = result.text,
                        hasImage = false,
                        modelUsed = result.modelUsed
                    )
                    repository.updateConversationMeta(
                        conversationId = convId,
                        title = convTitle,
                        modelMode = mode,
                        persona = persona,
                        lastMessagePreview = result.text,
                        messageCount = (priorMessages.size + 2).toLong()
                    )
                    _streamingState.value = StreamingUiState.Idle
                } else {
                    _streamingState.value = StreamingUiState.Error(
                        message = "لم يرجع النموذج أي نص. يرجى المحاولة مرة أخرى.",
                        failedPrompt = effectivePrompt
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                _streamingState.value = StreamingUiState.Error(
                    message = "انتهت مهلة الاتصال بالذكاء الاصطناعي. حاول مرة أخرى.",
                    failedPrompt = effectivePrompt
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI chat error", e)
                _streamingState.value = StreamingUiState.Error(
                    message = e.localizedMessage ?: "حدث خطأ أثناء توليد الرد.",
                    failedPrompt = effectivePrompt
                )
            }
        }
    }

    fun regenerateLastReply() {
        val msgs = (messagesState.value as? UiState.Success)?.data.orEmpty()
        val lastUserMsg = msgs.lastOrNull { it.isFromUser } ?: return
        val historyBeforeLast = msgs.dropLastWhile { !it.isFromUser }.dropLast(1)
        val convId = _activeConversationId.value ?: return
        val mode = _selectedModelMode.value
        val persona = _selectedPersona.value
        val convTitle = (conversationsState.value as? UiState.Success)?.data
            ?.firstOrNull { it.id == convId }?.title ?: deriveTitle(lastUserMsg.text)

        if (_streamingState.value is StreamingUiState.Thinking ||
            _streamingState.value is StreamingUiState.Streaming
        ) {
            return
        }

        activeGenerationJob = viewModelScope.launch {
            _streamingState.value = StreamingUiState.Thinking(mode.modelName)
            try {
                val result = aiService.streamChatReply(
                    history = historyBeforeLast,
                    userPrompt = lastUserMsg.text,
                    attachedBitmap = null,
                    modelMode = mode,
                    persona = persona,
                    onStreamChunk = { accumulated, activeModel ->
                        _streamingState.value = StreamingUiState.Streaming(accumulated, activeModel)
                    }
                )
                if (result.text.isNotBlank()) {
                    repository.addMessage(
                        conversationId = convId,
                        role = "model",
                        text = result.text,
                        hasImage = false,
                        modelUsed = result.modelUsed
                    )
                    repository.updateConversationMeta(
                        conversationId = convId,
                        title = convTitle,
                        modelMode = mode,
                        persona = persona,
                        lastMessagePreview = result.text,
                        messageCount = (msgs.size + 1).toLong()
                    )
                    _streamingState.value = StreamingUiState.Idle
                } else {
                    _streamingState.value = StreamingUiState.Error("لم يرجع النموذج رداً.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Regenerate timed out", e)
                _streamingState.value = StreamingUiState.Error("انتهت مهلة التوليد. حاول مجدداً.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Regenerate failed", e)
                _streamingState.value = StreamingUiState.Error(e.localizedMessage ?: "فشلت إعادة التوليد.")
            }
        }
    }

    fun renameConversation(conversation: Conversation, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renameOrPinConversation(
                conversationId = conversation.id,
                title = trimmed,
                pinned = conversation.pinned
            ).onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "تعذر تعديل عنوان المحادثة"
            }
        }
    }

    fun togglePinConversation(conversation: Conversation) {
        viewModelScope.launch {
            repository.renameOrPinConversation(
                conversationId = conversation.id,
                title = conversation.title,
                pinned = !conversation.pinned
            ).onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "تعذر تحديث التثبيت"
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteConversation(conversationId).onSuccess {
                if (_activeConversationId.value == conversationId) {
                    _activeConversationId.value = null
                    _streamingState.value = StreamingUiState.Idle
                }
            }.onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "تعذر حذف المحادثة"
            }
        }
    }

    private fun deriveTitle(prompt: String): String {
        val clean = prompt.trim().replace("\n", " ")
        return if (clean.length <= 44) clean else clean.take(41) + "..."
    }
}
