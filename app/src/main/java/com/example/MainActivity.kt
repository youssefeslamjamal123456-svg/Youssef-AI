package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.AiChatService
import com.example.data.ChatRepository
import com.example.data.GameRepository
import com.example.data.UserPreferencesRepository
import com.example.data.attemptAutoSignIn
import com.example.data.authStateFlow
import com.example.data.signOutUser
import com.example.model.UiState
import com.example.ui.AuthScreen
import com.example.ui.ChatScreen
import com.example.ui.ChatViewModel
import com.example.ui.GamePlayerScreen
import com.example.ui.GameStudioScreen
import com.example.ui.GameStudioViewModel
import com.example.ui.components.ChatSidebarContent
import com.example.ui.theme.OfuqAiTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent BEFORE any UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            OfuqAppRoot()
        }
    }
}

@Composable
private fun OfuqAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember { Firebase.auth }
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val prefsRepo = remember(context) { UserPreferencesRepository(context.applicationContext) }

    val darkOverride by prefsRepo.darkModeOverride.collectAsStateWithLifecycle(initialValue = null)
    val isDarkTheme = darkOverride ?: isSystemInDarkTheme()

    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(
        initialValue = auth.currentUser
    )

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {},
            onUnauthenticated = {},
            scope = scope
        )
    }

    OfuqAiTheme(darkTheme = isDarkTheme) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            val user = currentUser
            if (user == null) {
                AuthScreen(onAuthSuccess = {})
            } else {
                val uid = user.uid
                key(uid) {
                    val aiService = remember { AiChatService() }
                    val chatViewModel: ChatViewModel = viewModel(
                        key = "chat_$uid",
                        factory = viewModelFactory {
                            initializer {
                                val appContext = context.applicationContext
                                val databaseId = appContext.getString(R.string.firestore_database_id)
                                val db = FirebaseFirestore.getInstance(databaseId)
                                val repo = ChatRepository(db = db, auth = auth)
                                ChatViewModel(
                                    repository = repo,
                                    aiService = aiService,
                                    currentUserId = uid
                                )
                            }
                        }
                    )
                    val gameStudioViewModel: GameStudioViewModel = viewModel(
                        key = "games_$uid",
                        factory = viewModelFactory {
                            initializer {
                                val appContext = context.applicationContext
                                val databaseId = appContext.getString(R.string.firestore_database_id)
                                val db = FirebaseFirestore.getInstance(databaseId)
                                val repo = GameRepository(db = db, auth = auth)
                                GameStudioViewModel(
                                    repository = repo,
                                    aiService = aiService,
                                    currentUserId = uid
                                )
                            }
                        }
                    )

                    val gamesState by gameStudioViewModel.gamesState.collectAsStateWithLifecycle()
                    val generationState by gameStudioViewModel.generationState.collectAsStateWithLifecycle()
                    val activePlayingGame by gameStudioViewModel.activePlayingGame.collectAsStateWithLifecycle()
                    val conversationsState by chatViewModel.conversationsState.collectAsStateWithLifecycle()
                    val activeConversationId by chatViewModel.activeConversationId.collectAsStateWithLifecycle()

                    val savedGamesCount = (gamesState as? UiState.Success)?.data?.size ?: 0
                    var currentSection by rememberSaveable { mutableStateOf("chat") }
                    val studioDrawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

                    val activeGame = activePlayingGame
                    when {
                        activeGame != null -> {
                            GamePlayerScreen(
                                game = activeGame,
                                generationState = generationState,
                                onBack = { gameStudioViewModel.closePlayer() },
                                onToggleFavorite = { gameStudioViewModel.toggleFavorite(activeGame) },
                                onRemixSubmit = { modRequest ->
                                    gameStudioViewModel.remixGame(activeGame, modRequest)
                                },
                                onStopGeneration = { gameStudioViewModel.stopGeneration() },
                                onSaveCopy = if (activeGame.id.isBlank()) {
                                    {
                                        gameStudioViewModel.saveGameFromChat(
                                            title = activeGame.title,
                                            prompt = activeGame.prompt,
                                            htmlCode = activeGame.htmlCode,
                                            modelUsed = activeGame.modelUsed,
                                            openAfterSave = true
                                        )
                                    }
                                } else null
                            )
                        }

                        currentSection == "studio" -> {
                            BackHandler(enabled = studioDrawerState.isOpen) {
                                scope.launch { studioDrawerState.close() }
                            }
                            BackHandler(enabled = !studioDrawerState.isOpen) {
                                currentSection = "chat"
                            }

                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val isExpandedScreen = maxWidth >= 840.dp
                                val sidebarContent: @Composable () -> Unit = {
                                    ChatSidebarContent(
                                        user = user,
                                        conversationsState = conversationsState,
                                        activeConversationId = activeConversationId,
                                        isDarkTheme = isDarkTheme,
                                        isGameStudioActive = true,
                                        savedGamesCount = savedGamesCount,
                                        onOpenChat = {
                                            if (!isExpandedScreen) scope.launch { studioDrawerState.close() }
                                            currentSection = "chat"
                                        },
                                        onOpenGameStudio = {
                                            if (!isExpandedScreen) scope.launch { studioDrawerState.close() }
                                        },
                                        onNewChat = {
                                            chatViewModel.startNewChat()
                                            if (!isExpandedScreen) scope.launch { studioDrawerState.close() }
                                            currentSection = "chat"
                                        },
                                        onSelectConversation = { conv ->
                                            chatViewModel.selectConversation(conv)
                                            if (!isExpandedScreen) scope.launch { studioDrawerState.close() }
                                            currentSection = "chat"
                                        },
                                        onRenameConversation = chatViewModel::renameConversation,
                                        onTogglePin = chatViewModel::togglePinConversation,
                                        onDeleteConversation = chatViewModel::deleteConversation,
                                        onToggleTheme = {
                                            scope.launch { prefsRepo.setDarkMode(!isDarkTheme) }
                                        },
                                        onSignOut = {
                                            gameStudioViewModel.stopGeneration()
                                            chatViewModel.stopGeneration()
                                            signOutUser(credentialManager = credentialManager, scope = scope)
                                        }
                                    )
                                }

                                val studioContent: @Composable () -> Unit = {
                                    GameStudioScreen(
                                        viewModel = gameStudioViewModel,
                                        showMenuButton = !isExpandedScreen,
                                        onOpenMenu = { scope.launch { studioDrawerState.open() } }
                                    )
                                }

                                if (isExpandedScreen) {
                                    PermanentNavigationDrawer(
                                        drawerContent = sidebarContent,
                                        content = studioContent
                                    )
                                } else {
                                    ModalNavigationDrawer(
                                        drawerState = studioDrawerState,
                                        drawerContent = sidebarContent,
                                        content = studioContent
                                    )
                                }
                            }
                        }

                        else -> {
                            ChatScreen(
                                user = user,
                                viewModel = chatViewModel,
                                aiService = aiService,
                                isDarkTheme = isDarkTheme,
                                savedGamesCount = savedGamesCount,
                                onOpenGameStudio = { currentSection = "studio" },
                                onPlayGameArtifact = { title, prompt, html, model ->
                                    gameStudioViewModel.previewTemporaryGame(title, prompt, html, model)
                                },
                                onSaveGameArtifact = { title, prompt, html, model ->
                                    gameStudioViewModel.saveGameFromChat(
                                        title = title,
                                        prompt = prompt,
                                        htmlCode = html,
                                        modelUsed = model,
                                        openAfterSave = false
                                    )
                                },
                                onToggleTheme = {
                                    scope.launch { prefsRepo.setDarkMode(!isDarkTheme) }
                                },
                                onSignOut = {
                                    gameStudioViewModel.stopGeneration()
                                    signOutUser(credentialManager = credentialManager, scope = scope)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
