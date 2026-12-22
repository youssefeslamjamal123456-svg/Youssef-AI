package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiChatService
import com.example.data.GameRepository
import com.example.model.GameGenre
import com.example.model.ModelMode
import com.example.model.SavedGame
import com.example.model.UiState
import com.example.util.GameHtmlExtractor
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "GameStudioVM"

sealed interface GameGenerationState {
    data object Idle : GameGenerationState
    data class Generating(
        val prompt: String,
        val approxLines: Int,
        val charsGenerated: Int,
        val modelName: String,
        val isRemix: Boolean = false
    ) : GameGenerationState
    data class Ready(val game: SavedGame) : GameGenerationState
    data class Error(val message: String, val failedPrompt: String? = null) : GameGenerationState
}

class GameStudioViewModel(
    private val repository: GameRepository,
    private val aiService: AiChatService,
    private val currentUserId: String
) : ViewModel() {

    private val _generationState = MutableStateFlow<GameGenerationState>(GameGenerationState.Idle)
    val generationState: StateFlow<GameGenerationState> = _generationState.asStateFlow()

    private val _activePlayingGame = MutableStateFlow<SavedGame?>(null)
    val activePlayingGame: StateFlow<SavedGame?> = _activePlayingGame.asStateFlow()

    private val _studioMessage = MutableStateFlow<String?>(null)
    val studioMessage: StateFlow<String?> = _studioMessage.asStateFlow()

    private val _selectedModelMode = MutableStateFlow(ModelMode.SMART)
    val selectedModelMode: StateFlow<ModelMode> = _selectedModelMode.asStateFlow()

    private var generationJob: Job? = null

    val gamesState: StateFlow<UiState<List<SavedGame>>> =
        repository.observeGames(currentUserId)
            .map<List<SavedGame>, UiState<List<SavedGame>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing games", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل مكتبة الألعاب"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    fun setModelMode(mode: ModelMode) {
        _selectedModelMode.value = mode
    }

    fun dismissMessage() {
        _studioMessage.value = null
    }

    fun dismissGenerationState() {
        if (_generationState.value !is GameGenerationState.Generating) {
            _generationState.value = GameGenerationState.Idle
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
        _generationState.value = GameGenerationState.Idle
    }

    fun openGame(game: SavedGame) {
        _activePlayingGame.value = game
        if (game.id.isNotBlank()) {
            viewModelScope.launch {
                repository.incrementPlayCount(game.id)
            }
        }
    }

    fun closePlayer() {
        _activePlayingGame.value = null
    }

    fun createGame(prompt: String, openImmediately: Boolean = true) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        if (_generationState.value is GameGenerationState.Generating) return

        val mode = _selectedModelMode.value
        val genre = GameGenre.detectFromPrompt(trimmed)
        val fallbackTitle = trimmed.take(40)

        generationJob = viewModelScope.launch {
            _generationState.value = GameGenerationState.Generating(
                prompt = trimmed,
                approxLines = 0,
                charsGenerated = 0,
                modelName = mode.modelName,
                isRemix = false
            )
            try {
                val result = aiService.streamGameGeneration(
                    gamePrompt = trimmed,
                    modelMode = mode,
                    onProgress = { chars, lines, activeModel ->
                        _generationState.value = GameGenerationState.Generating(
                            prompt = trimmed,
                            approxLines = lines,
                            charsGenerated = chars,
                            modelName = activeModel,
                            isRemix = false
                        )
                    }
                )

                val artifact = GameHtmlExtractor.extract(result.text, fallbackTitle)
                if (artifact == null) {
                    _generationState.value = GameGenerationState.Error(
                        message = "لم يكتمل كود اللعبة بالشكل الصحيح. حاول وصف الفكرة ببساطة وجرّب مجدداً.",
                        failedPrompt = trimmed
                    )
                    return@launch
                }

                val saveResult = repository.saveNewGame(
                    title = artifact.title,
                    prompt = trimmed,
                    genre = genre,
                    htmlCode = artifact.htmlCode,
                    modelUsed = result.modelUsed
                )

                saveResult.onSuccess { savedGame ->
                    _generationState.value = GameGenerationState.Ready(savedGame)
                    _studioMessage.value = "تم حفظ «${savedGame.title}» في مكتبتك!"
                    if (openImmediately) {
                        _activePlayingGame.value = savedGame
                    }
                }.onFailure { err ->
                    // Still let the user play the generated game even if cloud save fails
                    val localGame = SavedGame(
                        id = "",
                        userId = currentUserId,
                        title = artifact.title,
                        prompt = trimmed,
                        genre = genre.id,
                        htmlCode = artifact.htmlCode,
                        favorite = false,
                        playCount = 0L,
                        modelUsed = result.modelUsed
                    )
                    _generationState.value = GameGenerationState.Ready(localGame)
                    _studioMessage.value = err.localizedMessage ?: "تم إنشاء اللعبة (تعذر الحفظ السحابي)"
                    if (openImmediately) {
                        _activePlayingGame.value = localGame
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Game generation timed out", e)
                _generationState.value = GameGenerationState.Error(
                    message = "استغرق إنشاء اللعبة وقتاً أطول من المتوقع. جرّب النموذج السريع أو أعد المحاولة.",
                    failedPrompt = trimmed
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Game generation failed", e)
                _generationState.value = GameGenerationState.Error(
                    message = e.localizedMessage ?: "حدث خطأ أثناء تصميم اللعبة.",
                    failedPrompt = trimmed
                )
            }
        }
    }

    fun remixGame(
        targetGame: SavedGame,
        modificationRequest: String,
        onUpdated: (SavedGame) -> Unit = {}
    ) {
        val mod = modificationRequest.trim()
        if (mod.isEmpty()) return
        if (_generationState.value is GameGenerationState.Generating) return

        val mode = _selectedModelMode.value
        val genre = GameGenre.fromId(targetGame.genre)

        generationJob = viewModelScope.launch {
            _generationState.value = GameGenerationState.Generating(
                prompt = mod,
                approxLines = 0,
                charsGenerated = 0,
                modelName = mode.modelName,
                isRemix = true
            )
            try {
                val result = aiService.streamGameRemix(
                    existingHtml = targetGame.htmlCode,
                    modificationRequest = mod,
                    modelMode = mode,
                    onProgress = { chars, lines, activeModel ->
                        _generationState.value = GameGenerationState.Generating(
                            prompt = mod,
                            approxLines = lines,
                            charsGenerated = chars,
                            modelName = activeModel,
                            isRemix = true
                        )
                    }
                )

                val artifact = GameHtmlExtractor.extract(result.text, targetGame.title)
                if (artifact == null) {
                    _generationState.value = GameGenerationState.Error(
                        message = "تعذر تطبيق التعديل على كود اللعبة. حاول صياغة الطلب بشكل أوضح.",
                        failedPrompt = null
                    )
                    return@launch
                }

                val updatedGame = targetGame.copy(
                    title = artifact.title.ifBlank { targetGame.title },
                    prompt = mod.take(1000),
                    htmlCode = artifact.htmlCode,
                    modelUsed = result.modelUsed
                )

                if (targetGame.id.isNotBlank()) {
                    repository.updateGameCode(
                        gameId = targetGame.id,
                        title = updatedGame.title,
                        prompt = updatedGame.prompt,
                        genre = genre,
                        htmlCode = updatedGame.htmlCode,
                        modelUsed = updatedGame.modelUsed
                    ).onFailure { err ->
                        _studioMessage.value = err.localizedMessage ?: "تم التحديث محلياً (تعذر الحفظ السحابي)"
                    }
                }

                if (_activePlayingGame.value?.id == targetGame.id) {
                    _activePlayingGame.value = updatedGame
                }
                _generationState.value = GameGenerationState.Ready(updatedGame)
                _studioMessage.value = "تم تحديث اللعبة بالذكاء الاصطناعي!"
                onUpdated(updatedGame)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Game remix timed out", e)
                _generationState.value = GameGenerationState.Error(
                    message = "انتهت مهلة التعديل. حاول مرة أخرى أو استخدم النموذج السريع."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Game remix failed", e)
                _generationState.value = GameGenerationState.Error(
                    message = e.localizedMessage ?: "حدث خطأ أثناء تطوير اللعبة."
                )
            }
        }
    }

    fun saveGameFromChat(
        title: String,
        prompt: String,
        htmlCode: String,
        modelUsed: String?,
        openAfterSave: Boolean = false
    ) {
        viewModelScope.launch {
            val genre = GameGenre.detectFromPrompt("$title $prompt")
            repository.saveNewGame(
                title = title,
                prompt = prompt.ifBlank { title },
                genre = genre,
                htmlCode = htmlCode,
                modelUsed = modelUsed
            ).onSuccess { saved ->
                _studioMessage.value = "تم حفظ «${saved.title}» في مكتبة الألعاب!"
                if (openAfterSave) {
                    _activePlayingGame.value = saved
                }
            }.onFailure { err ->
                _studioMessage.value = err.localizedMessage ?: "تعذر حفظ اللعبة في مكتبتك"
            }
        }
    }

    fun previewTemporaryGame(title: String, prompt: String, htmlCode: String, modelUsed: String?) {
        val tempGame = SavedGame(
            id = "",
            userId = currentUserId,
            title = title,
            prompt = prompt,
            genre = GameGenre.detectFromPrompt("$title $prompt").id,
            htmlCode = htmlCode,
            modelUsed = modelUsed
        )
        _activePlayingGame.value = tempGame
    }

    fun toggleFavorite(game: SavedGame) {
        if (game.id.isBlank()) return
        val newFav = !game.favorite
        if (_activePlayingGame.value?.id == game.id) {
            _activePlayingGame.value = _activePlayingGame.value?.copy(favorite = newFav)
        }
        viewModelScope.launch {
            repository.renameOrFavoriteGame(game.id, game.title, newFav)
                .onFailure { err ->
                    _studioMessage.value = err.localizedMessage ?: "تعذر تحديث المفضلة"
                }
        }
    }

    fun renameGame(game: SavedGame, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty() || game.id.isBlank()) return
        if (_activePlayingGame.value?.id == game.id) {
            _activePlayingGame.value = _activePlayingGame.value?.copy(title = trimmed)
        }
        viewModelScope.launch {
            repository.renameOrFavoriteGame(game.id, trimmed, game.favorite)
                .onFailure { err ->
                    _studioMessage.value = err.localizedMessage ?: "تعذر إعادة تسمية اللعبة"
                }
        }
    }

    fun deleteGame(gameId: String) {
        if (gameId.isBlank()) return
        viewModelScope.launch {
            repository.deleteGame(gameId)
                .onSuccess {
                    if (_activePlayingGame.value?.id == gameId) {
                        _activePlayingGame.value = null
                    }
                    _studioMessage.value = "تم حذف اللعبة"
                }
                .onFailure { err ->
                    _studioMessage.value = err.localizedMessage ?: "تعذر حذف اللعبة"
                }
        }
    }
}
