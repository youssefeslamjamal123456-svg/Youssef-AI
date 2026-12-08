package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.AiChatService
import com.example.data.ChatRepository
import com.example.data.UserPreferencesRepository
import com.example.data.attemptAutoSignIn
import com.example.data.authStateFlow
import com.example.data.signOutUser
import com.example.ui.AuthScreen
import com.example.ui.ChatScreen
import com.example.ui.ChatViewModel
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
                        key = uid,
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

                    ChatScreen(
                        user = user,
                        viewModel = chatViewModel,
                        aiService = aiService,
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = {
                            scope.launch { prefsRepo.setDarkMode(!isDarkTheme) }
                        },
                        onSignOut = {
                            signOutUser(credentialManager = credentialManager, scope = scope)
                        }
                    )
                }
            }
        }
    }
}
