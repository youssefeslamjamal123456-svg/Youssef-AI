package com.example.ui

import android.graphics.Bitmap
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AiChatService
import com.example.model.AssistantPersona
import com.example.model.ChatMessage
import com.example.model.ModelMode
import com.example.model.UiState
import com.example.ui.components.ChatSidebarContent
import com.example.ui.components.GameArtifactCard
import com.example.ui.components.MarkdownMessageText
import com.example.ui.components.ModelPersonaSheet
import com.example.util.GameHtmlExtractor
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch
import java.util.Locale

private data class StarterPrompt(
    val title: String,
    val prompt: String
)

private val DEFAULT_STARTERS = listOf(
    StarterPrompt("اصنع لعبة الآن 🎮", "اصنع لي لعبة حرب فضاء نيون جاهزة للعب بتحكم لمس ومؤثرات صوتية."),
    StarterPrompt("اشرح لي مفهوماً معقداً", "اشرح لي كيف تعمل الشبكات العصبية والذكاء الاصطناعي بأسلوب مبسط مع مثال واقعي."),
    StarterPrompt("اكتب كود برمجي نظيف", "اكتب لي دالة Kotlin نظيفة لقراءة قائمة عناصر وتصفيتها مع شرح مبسط للخطوات."),
    StarterPrompt("صياغة بريد احترافي", "ساعدني في كتابة بريد إلكتروني احترافي لطلب اجتماع عمل لعرض فكرة مشروع جديد.")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    user: FirebaseUser?,
    viewModel: ChatViewModel,
    aiService: AiChatService,
    isDarkTheme: Boolean,
    savedGamesCount: Int = 0,
    onOpenGameStudio: () -> Unit = {},
    onPlayGameArtifact: (title: String, prompt: String, htmlCode: String, modelUsed: String?) -> Unit = { _, _, _, _ -> },
    onSaveGameArtifact: (title: String, prompt: String, htmlCode: String, modelUsed: String?) -> Unit = { _, _, _, _ -> },
    onToggleTheme: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val selectedModelMode by viewModel.selectedModelMode.collectAsStateWithLifecycle()
    val selectedPersona by viewModel.selectedPersona.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val mutationError by viewModel.mutationError.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var attachedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showModelSheet by remember { mutableStateOf(false) }

    // Text-to-Speech state
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        lateinit var instance: TextToSpeech
        instance = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
            }
        }
        instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                speakingMessageId = null
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speakingMessageId = null
            }
        })
        instance
    }

    DisposableEffect(tts) {
        onDispose {
            tts.stop()
            tts.shutdown()
        }
    }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = aiService.decodeResizedBitmap(context, uri)
                if (bmp != null) {
                    attachedBitmap = bmp
                } else {
                    snackbarHostState.showSnackbar("تعذر تحميل الصورة المختارة")
                }
            }
        }
    }

    LaunchedEffect(mutationError) {
        mutationError?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissMutationError()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    val isGenerating = streamingState is StreamingUiState.Thinking ||
        streamingState is StreamingUiState.Streaming

    val handleSend: (String) -> Unit = { rawText ->
        val bmp = attachedBitmap
        attachedBitmap = null
        inputText = ""
        viewModel.sendMessage(rawText, bmp)
    }

    val handleSpeakToggle: (ChatMessage) -> Unit = { msg ->
        if (speakingMessageId == msg.id) {
            tts.stop()
            speakingMessageId = null
        } else if (ttsReady) {
            val hasArabic = msg.text.any { it in '\u0600'..'\u06FF' }
            tts.language = if (hasArabic) Locale("ar") else Locale.US
            speakingMessageId = msg.id
            tts.speak(msg.text, TextToSpeech.QUEUE_FLUSH, null, msg.id)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedScreen = maxWidth >= 840.dp

        val sidebarContent: @Composable () -> Unit = {
            ChatSidebarContent(
                user = user,
                conversationsState = conversationsState,
                activeConversationId = activeConversationId,
                isDarkTheme = isDarkTheme,
                isGameStudioActive = false,
                savedGamesCount = savedGamesCount,
                onOpenChat = {
                    if (!isExpandedScreen) scope.launch { drawerState.close() }
                },
                onOpenGameStudio = {
                    if (!isExpandedScreen) scope.launch { drawerState.close() }
                    onOpenGameStudio()
                },
                onNewChat = {
                    viewModel.startNewChat()
                    if (!isExpandedScreen) scope.launch { drawerState.close() }
                },
                onSelectConversation = { conv ->
                    viewModel.selectConversation(conv)
                    if (!isExpandedScreen) scope.launch { drawerState.close() }
                },
                onRenameConversation = viewModel::renameConversation,
                onTogglePin = viewModel::togglePinConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onToggleTheme = onToggleTheme,
                onSignOut = {
                    tts.stop()
                    viewModel.stopGeneration()
                    onSignOut()
                }
            )
        }

        val mainChatScaffold: @Composable () -> Unit = {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
                        ),
                        navigationIcon = {
                            if (!isExpandedScreen) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = stringResource(R.string.open_menu)
                                    )
                                }
                            }
                        },
                        title = {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable { showModelSheet = true }
                                    .minimumInteractiveComponentSize()
                                    .testTag("model_selector_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${selectedModelMode.titleAr} • ${selectedPersona.titleAr}",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = onOpenGameStudio,
                                modifier = Modifier.testTag("top_game_studio_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SportsEsports,
                                    contentDescription = stringResource(R.string.open_game_studio),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { viewModel.startNewChat() },
                                modifier = Modifier.testTag("top_new_chat_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EditNote,
                                    contentDescription = stringResource(R.string.new_chat)
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    ComposerBar(
                        inputText = inputText,
                        onInputChange = { inputText = it },
                        attachedBitmap = attachedBitmap,
                        onRemoveAttachment = { attachedBitmap = null },
                        onAttachImage = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        isGenerating = isGenerating,
                        onSend = { handleSend(inputText) },
                        onStop = { viewModel.stopGeneration() }
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
                    val listState = rememberLazyListState()

                    LaunchedEffect(messages.size, streamingState) {
                        if (messages.isNotEmpty() || streamingState !is StreamingUiState.Idle) {
                            val targetIndex = messages.size
                            listState.animateScrollToItem(targetIndex.coerceAtLeast(0))
                        }
                    }

                    when {
                        messagesState is UiState.Loading -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }

                        messagesState is UiState.Error -> {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ErrorBannerCard(
                                    message = (messagesState as UiState.Error).message,
                                    onRetry = null
                                )
                            }
                        }

                        messages.isEmpty() && streamingState is StreamingUiState.Idle -> {
                            EmptyChatWelcomeCanvas(
                                userName = user?.displayName,
                                persona = selectedPersona,
                                onStarterClick = { starterPrompt -> handleSend(starterPrompt) },
                                modifier = Modifier.widthIn(max = 760.dp)
                            )
                        }

                        else -> {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 12.dp,
                                    bottom = 16.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier
                                    .widthIn(max = 760.dp)
                                    .fillMaxSize()
                            ) {
                                itemsIndexed(messages, key = { _, msg -> msg.id }) { idx, msg ->
                                    if (msg.isFromUser) {
                                        UserMessageBubble(message = msg)
                                    } else {
                                        val isLastModelMsg = idx == messages.lastIndex && !isGenerating
                                        val precedingPrompt = remember(messages, idx) {
                                            messages.take(idx).lastOrNull { it.isFromUser }?.text.orEmpty()
                                        }
                                        AssistantMessageBlock(
                                            message = msg,
                                            precedingPrompt = precedingPrompt,
                                            isSpeaking = speakingMessageId == msg.id,
                                            showRegenerate = isLastModelMsg,
                                            onToggleSpeak = { handleSpeakToggle(msg) },
                                            onRegenerate = { viewModel.regenerateLastReply() },
                                            onPlayGameArtifact = { title, html ->
                                                onPlayGameArtifact(title, precedingPrompt, html, msg.modelUsed)
                                            },
                                            onSaveGameArtifact = { title, html ->
                                                onSaveGameArtifact(title, precedingPrompt, html, msg.modelUsed)
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("تم إرسال اللعبة إلى مكتبة الألعاب")
                                                }
                                            },
                                            onCopied = {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("تم النسخ إلى الحافظة")
                                                }
                                            }
                                        )
                                    }
                                }

                                item(key = "streaming_footer") {
                                    when (val state = streamingState) {
                                        is StreamingUiState.Thinking -> {
                                            ThinkingIndicatorRow()
                                        }
                                        is StreamingUiState.Streaming -> {
                                            StreamingAssistantBlock(text = state.text)
                                        }
                                        is StreamingUiState.Error -> {
                                            ErrorBannerCard(
                                                message = state.message,
                                                onRetry = state.failedPrompt?.let { failed ->
                                                    {
                                                        viewModel.dismissStreamingError()
                                                        viewModel.sendMessage(failed, null)
                                                    }
                                                }
                                            )
                                        }
                                        is StreamingUiState.Idle -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isExpandedScreen) {
            PermanentNavigationDrawer(
                drawerContent = sidebarContent,
                content = mainChatScaffold
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = sidebarContent,
                content = mainChatScaffold
            )
        }
    }

    if (showModelSheet) {
        ModelPersonaSheet(
            selectedModelMode = selectedModelMode,
            selectedPersona = selectedPersona,
            onSelectModelMode = {
                viewModel.setModelMode(it)
                showModelSheet = false
            },
            onSelectPersona = {
                viewModel.setPersona(it)
                showModelSheet = false
            },
            onDismiss = { showModelSheet = false }
        )
    }
}

@Composable
private fun EmptyChatWelcomeCanvas(
    userName: String?,
    persona: AssistantPersona,
    onStarterClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val firstName = userName?.trim()?.split(" ")?.firstOrNull().orEmpty()
    val greeting = if (firstName.isNotBlank()) "أهلاً $firstName، كيف أساعدك اليوم؟" else "مرحباً بك في نوفا AI"

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            modifier = Modifier.size(84.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.nova_ai_orb_1797960000690),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = greeting,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(6.dp))

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        ) {
            Text(
                text = "الوضع النشط: ${persona.titleAr} — ${persona.subtitleAr}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DEFAULT_STARTERS.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { starter ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onStarterClick(starter.prompt) }
                                .minimumInteractiveComponentSize()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = starter.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = starter.prompt,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserMessageBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 6.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp
            ),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (message.hasImage) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.image_attached_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
private fun AssistantMessageBlock(
    message: ChatMessage,
    precedingPrompt: String,
    isSpeaking: Boolean,
    showRegenerate: Boolean,
    onToggleSpeak: () -> Unit,
    onRegenerate: () -> Unit,
    onPlayGameArtifact: (title: String, htmlCode: String) -> Unit,
    onSaveGameArtifact: (title: String, htmlCode: String) -> Unit,
    onCopied: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val extractedGame = remember(message.id, message.text) {
        GameHtmlExtractor.extract(
            rawOutput = message.text,
            fallbackTitle = precedingPrompt.take(40).ifBlank { "لعبة ذكاء اصطناعي" }
        )
    }
    val displayMarkdown = remember(message.id, message.text, extractedGame) {
        if (extractedGame != null) {
            GameHtmlExtractor.stripHtmlFenceForDisplay(message.text)
        } else {
            message.text
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            MarkdownMessageText(
                markdown = displayMarkdown,
                textColor = MaterialTheme.colorScheme.onBackground
            )

            if (extractedGame != null) {
                Spacer(modifier = Modifier.height(10.dp))
                GameArtifactCard(
                    title = extractedGame.title,
                    htmlCode = extractedGame.htmlCode,
                    onPlayClick = { onPlayGameArtifact(extractedGame.title, extractedGame.htmlCode) },
                    onSaveClick = { onSaveGameArtifact(extractedGame.title, extractedGame.htmlCode) },
                    onCopied = onCopied
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(message.text))
                        onCopied()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.copy_text),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(onClick = onToggleSpeak) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                        contentDescription = stringResource(
                            if (isSpeaking) R.string.stop_speaking else R.string.speak_text
                        ),
                        tint = if (isSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (showRegenerate) {
                    IconButton(onClick = onRegenerate) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.regenerate),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (!message.modelUsed.isNullOrBlank()) {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (message.modelUsed.contains("lite")) "Fast" else "Smart",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThinkingIndicatorRow() {
    val transition = rememberInfiniteTransition(label = "thinking_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier
                .size(32.dp)
                .alpha(alpha)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.thinking_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.alpha(alpha)
        )
    }
}

@Composable
private fun StreamingAssistantBlock(text: String) {
    val isBuildingGameHtml = remember(text) {
        text.contains("```html", ignoreCase = true) ||
            text.contains("<!doctype html", ignoreCase = true)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isBuildingGameHtml) Icons.Rounded.SportsEsports else Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (isBuildingGameHtml) {
                val intro = remember(text) {
                    val idx = listOf(
                        text.indexOf("```html", ignoreCase = true),
                        text.indexOf("<!doctype html", ignoreCase = true)
                    ).filter { it >= 0 }.minOrNull() ?: 0
                    text.substring(0, idx).trim()
                }
                if (intro.isNotEmpty()) {
                    MarkdownMessageText(
                        markdown = intro,
                        textColor = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                val lines = remember(text) { text.lines().size }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "جارٍ برمجة وتجهيز لعبتك...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "تمت كتابة نحو $lines سطراً برمجياً • ستظهر جاهزة للعب فور الانتهاء",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            } else {
                MarkdownMessageText(
                    markdown = "$text ▍",
                    textColor = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    onRetry: (() -> Unit)?
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.retry),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ComposerBar(
    inputText: String,
    onInputChange: (String) -> Unit,
    attachedBitmap: Bitmap?,
    onRemoveAttachment: () -> Unit,
    onAttachImage: () -> Unit,
    isGenerating: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(modifier = Modifier.widthIn(max = 760.dp)) {
                AnimatedVisibility(visible = attachedBitmap != null) {
                    if (attachedBitmap != null) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 8.dp, start = 4.dp)
                                .size(76.dp)
                        ) {
                            Image(
                                bitmap = attachedBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.image_attached_badge),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(14.dp))
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onRemoveAttachment)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.remove_image),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        IconButton(
                            onClick = onAttachImage,
                            enabled = !isGenerating,
                            modifier = Modifier
                                .padding(bottom = 2.dp)
                                .testTag("attach_image_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = stringResource(R.string.attach_image),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        TextField(
                            value = inputText,
                            onValueChange = onInputChange,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.prompt_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (!isGenerating && (inputText.isNotBlank() || attachedBitmap != null)) {
                                        onSend()
                                    }
                                }
                            ),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent
                            ),
                            textStyle = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("prompt_input")
                        )

                        val canSend = inputText.isNotBlank() || attachedBitmap != null
                        Surface(
                            shape = CircleShape,
                            color = when {
                                isGenerating -> MaterialTheme.colorScheme.errorContainer
                                canSend -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .padding(bottom = 4.dp, end = 2.dp)
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(enabled = isGenerating || canSend) {
                                    if (isGenerating) onStop() else onSend()
                                }
                                .minimumInteractiveComponentSize()
                                .testTag("send_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isGenerating) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = stringResource(
                                        if (isGenerating) R.string.stop_generation else R.string.send_message
                                    ),
                                    tint = when {
                                        isGenerating -> MaterialTheme.colorScheme.error
                                        canSend -> MaterialTheme.colorScheme.onPrimary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
