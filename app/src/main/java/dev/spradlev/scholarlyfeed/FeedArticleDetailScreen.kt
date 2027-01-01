// SPDX-License-Identifier: AGPL-3.0-or-later

package dev.spradlev.scholarlyfeed

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale
import java.util.UUID

@Composable
internal fun FeedArticleDetailScreen(
    article: FeedArticle,
    onOpenOriginalArticle: (String) -> Boolean,
    onVote: suspend (Int) -> Boolean,
    publisherPageLoader: PublisherPageLoader,
    relatedArticles: List<FeedArticle>,
    onOpenRelatedArticle: (FeedArticle) -> Unit,
    readingScale: Float,
    onReadingScaleChange: (Float) -> Unit,
    onSpeechPlayerChanged: (ArticleSpeechPlayerUiState, ArticleSpeechPlayerActions) -> Unit,
) {
    var linkError by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    var userVote by remember(article.id, article.sourceUrl) { mutableStateOf(article.userVote) }
    var voteError by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    var isSavingVote by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val articleLink = article.link?.takeIf(::isSupportedArticleLink)
    val feedExcerpt = article.excerpt?.let(::cleanArticleText)?.takeIf(String::isNotEmpty)
    val context = LocalContext.current
    var speechEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var isSpeechReady by remember { mutableStateOf(false) }
    var isSpeaking by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    var isSpeechPaused by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    var speechUnavailable by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    var speechSessionId by remember(article.id, article.sourceUrl) {
        mutableStateOf(UUID.randomUUID().toString())
    }
    var activeSpeechChunkIndex by remember(article.id, article.sourceUrl) { mutableStateOf(0) }
    var activeSpeechOffset by remember(article.id, article.sourceUrl) { mutableStateOf(0) }
    var activeSpeechParagraphIndex by remember(article.id, article.sourceUrl) {
        mutableStateOf<Int?>(null)
    }
    var speechScrollRequest by remember(article.id, article.sourceUrl) { mutableStateOf(0) }
    val speechHandler = remember { Handler(Looper.getMainLooper()) }
    val scrollState = rememberScrollState()
    var showingFullArticle by remember(article.id, article.sourceUrl) { mutableStateOf(false) }
    var publisherPageContent by remember(article.id, article.sourceUrl) {
        mutableStateOf<PublisherPageContent?>(null)
    }
    var isLoadingPublisherPage by remember(article.id, article.sourceUrl) {
        mutableStateOf(false)
    }
    var publisherPageLoadFailed by remember(article.id, article.sourceUrl) {
        mutableStateOf(false)
    }
    var publisherPageRequestStarted by remember(article.id, article.sourceUrl) {
        mutableStateOf(false)
    }
    val fullArticleParagraphs = publisherPageContent?.articleText?.text
        ?.split(ARTICLE_PARAGRAPH_SEPARATOR)
        ?.filter(String::isNotBlank)
        .orEmpty()
    val summaryText = feedExcerpt ?: publisherPageContent?.summary
    val speechText = if (showingFullArticle) {
        publisherPageContent?.articleText?.text
    } else {
        summaryText
    }
    val speechParagraphs = if (showingFullArticle) {
        fullArticleParagraphs
    } else {
        listOfNotNull(summaryText)
    }
    val speechChunks = remember(article.title, speechText, showingFullArticle) {
        if (speechText == null) {
            emptyList()
        } else {
            articleSpeechChunks(article.title, speechParagraphs)
        }
    }
    val latestSpeechChunks = rememberUpdatedState(speechChunks)
    val summaryScrollRequester = remember(article.id, article.sourceUrl) {
        BringIntoViewRequester()
    }
    val fullArticleScrollRequesters = remember(fullArticleParagraphs) {
        List(fullArticleParagraphs.size) { BringIntoViewRequester() }
    }

    val requestPublisherPage: (Boolean) -> Unit = { retry ->
        if (articleLink != null && (!publisherPageRequestStarted || retry)) {
            publisherPageRequestStarted = true
            publisherPageLoadFailed = false
            scope.launch {
                isLoadingPublisherPage = true
                try {
                    publisherPageContent = publisherPageLoader.loadContent(articleLink)
                } catch (_: IOException) {
                    publisherPageLoadFailed = true
                } finally {
                    isLoadingPublisherPage = false
                }
            }
        }
    }

    LaunchedEffect(article.id, article.sourceUrl, articleLink, feedExcerpt) {
        if (feedExcerpt == null) requestPublisherPage(false)
    }
    LaunchedEffect(article.id, article.sourceUrl) {
        scrollState.scrollTo(0)
    }
    LaunchedEffect(speechScrollRequest, activeSpeechParagraphIndex, showingFullArticle) {
        val paragraphIndex = activeSpeechParagraphIndex ?: return@LaunchedEffect
        if (showingFullArticle) {
            fullArticleScrollRequesters.getOrNull(paragraphIndex)?.bringIntoView()
        } else {
            summaryScrollRequester.bringIntoView()
        }
    }

    fun finishSpeech(sessionId: String) {
        if (speechSessionId != sessionId) return
        speechSessionId = UUID.randomUUID().toString()
        isSpeaking = false
        isSpeechPaused = false
        activeSpeechChunkIndex = 0
        activeSpeechOffset = 0
        activeSpeechParagraphIndex = null
    }

    fun failSpeech(utteranceId: String?) {
        val position = parseSpeechUtterancePosition(utteranceId) ?: return
        speechHandler.post {
            if (speechSessionId == position.sessionId) {
                finishSpeech(position.sessionId)
                isSpeechReady = false
                speechUnavailable = true
            }
        }
    }

    fun speakChunk(sessionId: String, chunkIndex: Int, offset: Int) {
        if (speechSessionId != sessionId) return
        val chunk = latestSpeechChunks.value.getOrNull(chunkIndex)
        if (chunk == null) {
            finishSpeech(sessionId)
            return
        }
        val safeOffset = offset.coerceIn(0, chunk.text.length)
        if (safeOffset == chunk.text.length) {
            speakChunk(sessionId, chunkIndex + 1, 0)
            return
        }

        activeSpeechChunkIndex = chunkIndex
        activeSpeechOffset = safeOffset
        activeSpeechParagraphIndex = chunk.paragraphIndex
        speechScrollRequest += 1
        val utteranceId = "$sessionId|$chunkIndex|$safeOffset"
        val result = speechEngine?.speak(
            chunk.text.substring(safeOffset),
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId,
        )
        if (result != TextToSpeech.SUCCESS) failSpeech(utteranceId)
    }

    fun stopSpeech() {
        speechSessionId = UUID.randomUUID().toString()
        speechEngine?.stop()
        isSpeaking = false
        isSpeechPaused = false
        activeSpeechChunkIndex = 0
        activeSpeechOffset = 0
        activeSpeechParagraphIndex = null
    }

    fun pauseSpeech() {
        isSpeechPaused = true
        isSpeaking = false
        speechSessionId = UUID.randomUUID().toString()
        speechEngine?.stop()
    }

    fun startSpeech() {
        val engine = speechEngine ?: return
        val languageStatus = engine.setLanguage(Locale.getDefault())
        if (
            languageStatus == TextToSpeech.LANG_MISSING_DATA ||
            languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            isSpeechReady = false
            speechUnavailable = true
            return
        }

        val sessionId = UUID.randomUUID().toString()
        speechSessionId = sessionId
        isSpeaking = true
        isSpeechPaused = false
        speechUnavailable = false
        activeSpeechChunkIndex = 0
        activeSpeechOffset = 0
        speakChunk(sessionId, 0, 0)
    }

    fun resumeSpeech() {
        val sessionId = UUID.randomUUID().toString()
        speechSessionId = sessionId
        isSpeaking = true
        isSpeechPaused = false
        speakChunk(sessionId, activeSpeechChunkIndex, activeSpeechOffset)
    }

    val latestSpeechPlayerChanged = rememberUpdatedState(onSpeechPlayerChanged)
    val latestSpeechToggle = rememberUpdatedState(newValue = {
        when {
            isSpeaking -> pauseSpeech()
            isSpeechPaused -> resumeSpeech()
            else -> startSpeech()
        }
    })
    val latestSpeechStop = rememberUpdatedState(newValue = ::stopSpeech)
    val speechToggleAction = remember { { latestSpeechToggle.value() } }
    val speechStopAction = remember { { latestSpeechStop.value() } }

    LaunchedEffect(isSpeechReady, isSpeaking, isSpeechPaused, speechChunks.size) {
        latestSpeechPlayerChanged.value(
            ArticleSpeechPlayerUiState(
                canPlay = isSpeechReady && speechChunks.isNotEmpty(),
                isPlaying = isSpeaking,
                isPaused = isSpeechPaused,
            ),
            ArticleSpeechPlayerActions(
                toggle = speechToggleAction,
                stop = speechStopAction,
            ),
        )
    }

    DisposableEffect(context, article.id, article.sourceUrl) {
        var isActive = true
        val engine = TextToSpeech(context.applicationContext) { status ->
            speechHandler.post {
                if (isActive) {
                    isSpeechReady = status == TextToSpeech.SUCCESS
                    speechUnavailable = status != TextToSpeech.SUCCESS
                }
            }
        }
        speechEngine = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val position = parseSpeechUtterancePosition(utteranceId) ?: return
                speechHandler.post {
                    if (isActive && speechSessionId == position.sessionId) {
                        isSpeaking = true
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                val position = parseSpeechUtterancePosition(utteranceId) ?: return
                speechHandler.post {
                    if (isActive && speechSessionId == position.sessionId) {
                        speakChunk(position.sessionId, position.chunkIndex + 1, 0)
                    }
                }
            }

            override fun onRangeStart(
                utteranceId: String?,
                start: Int,
                end: Int,
                frame: Int,
            ) {
                val position = parseSpeechUtterancePosition(utteranceId) ?: return
                speechHandler.post {
                    if (
                        isActive &&
                        speechSessionId == position.sessionId &&
                        activeSpeechChunkIndex == position.chunkIndex
                    ) {
                        activeSpeechOffset = maxOf(
                            activeSpeechOffset,
                            position.baseOffset + start,
                        ).coerceAtMost(
                            latestSpeechChunks.value.getOrNull(position.chunkIndex)?.text?.length ?: 0,
                        )
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                failSpeech(utteranceId)
            }
        })
        onDispose {
            isActive = false
            speechSessionId = UUID.randomUUID().toString()
            engine.stop()
            engine.shutdown()
            speechEngine = null
            isSpeaking = false
            isSpeechPaused = false
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .widthIn(max = READABLE_CONTENT_MAX_WIDTH)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .align(Alignment.TopCenter)
                    .verticalScroll(scrollState)
                    .pinchToZoom { factor ->
                        onReadingScaleChange(
                            (readingScale * factor).coerceIn(
                                MIN_READING_SCALE,
                                MAX_READING_SCALE,
                            ),
                        )
                    }
                    .keyboardFocusTraversal(scrollState)
                    .padding(24.dp)
                    .semantics { paneTitle = "Article: ${article.title}" }
                    .testTag("articleReadingContainer"),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = article.title,
                    style = scaleReadingStyle(
                        MaterialTheme.typography.headlineSmall,
                        readingScale,
                    ),
                    modifier = Modifier
                        .semantics { heading() }
                        .testTag("articleTitle"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = article.sourceTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    formatArticleDate(article.publishedAtMillis)?.let { date ->
                        Text(
                            date,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (speechUnavailable) {
                    Text(
                        "Read aloud isn't available on this device. The article text remains available to read.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                AppArticleSurface(modifier = Modifier.fillMaxWidth()) {
                    PrimaryTabRow(
                        selectedTabIndex = if (showingFullArticle) 1 else 0,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Tab(
                            selected = !showingFullArticle,
                            onClick = {
                                stopSpeech()
                                showingFullArticle = false
                            },
                            text = { Text("Summary") },
                            modifier = Modifier.testTag("articleSummaryMode"),
                        )
                        Tab(
                            selected = showingFullArticle,
                            onClick = {
                                stopSpeech()
                                showingFullArticle = true
                                requestPublisherPage(false)
                            },
                            enabled = articleLink != null,
                            text = { Text("Full article") },
                            modifier = Modifier.testTag("fullArticleMode"),
                        )
                    }
                }
                if (showingFullArticle) {
                    AppArticleSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                "Full article text",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            when {
                                publisherPageContent?.articleText != null -> {
                                    val articleText = requireNotNull(publisherPageContent?.articleText)
                                    fullArticleParagraphs.forEachIndexed { index, paragraph ->
                                        SelectionContainer(
                                            modifier = Modifier.testTag(
                                                "publisherArticleParagraph_$index",
                                            ),
                                        ) {
                                            Text(
                                                text = paragraph,
                                                style = scaleReadingStyle(
                                                    MaterialTheme.typography.bodyLarge,
                                                    readingScale,
                                                ),
                                                modifier = Modifier.bringIntoViewRequester(
                                                    fullArticleScrollRequesters[index],
                                                ),
                                            )
                                        }
                                    }
                                    Text(
                                        if (articleText.isTruncated) {
                                            "Reader text was shortened to keep reading responsive."
                                        } else {
                                            "Text extracted from the publisher page. Some sites may omit " +
                                                "parts of an article or restrict access."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                isLoadingPublisherPage ->
                                    Text(
                                        "Loading text from the publisher page…",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                publisherPageLoadFailed -> {
                                    Text(
                                        "Couldn't load the publisher's article text. The page may be " +
                                            "unavailable or restrict access.",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    TextButton(
                                        onClick = {
                                            requestPublisherPage(true)
                                        },
                                    ) {
                                        Text("Try loading again")
                                    }
                                }
                                else ->
                                    Text(
                                        "No readable article text was found on the publisher's page.",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                            }
                        }
                    }
                } else {
                    val summaryLabel = when {
                        feedExcerpt != null -> "Feed excerpt"
                        publisherPageContent?.summary != null -> "Publisher summary"
                        else -> "Article summary"
                    }
                    AppArticleSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                summaryLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            when {
                                feedExcerpt != null ->
                                    SelectionContainer {
                                        Text(
                                            feedExcerpt,
                                            style = scaleReadingStyle(
                                                MaterialTheme.typography.bodyLarge,
                                                readingScale,
                                            ),
                                            modifier = Modifier
                                                .bringIntoViewRequester(summaryScrollRequester)
                                                .testTag("articleSummaryText"),
                                        )
                                    }
                                publisherPageContent?.summary != null ->
                                    SelectionContainer {
                                        Text(
                                            requireNotNull(publisherPageContent?.summary),
                                            style = scaleReadingStyle(
                                                MaterialTheme.typography.bodyLarge,
                                                readingScale,
                                            ),
                                            modifier = Modifier
                                                .bringIntoViewRequester(summaryScrollRequester)
                                                .testTag("articleSummaryText"),
                                        )
                                    }
                                isLoadingPublisherPage ->
                                    Text(
                                        "Checking the publisher page for a summary…",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                publisherPageLoadFailed ->
                                    Text(
                                        "Couldn't load a publisher summary. You can still open the article.",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                else ->
                                    Text(
                                        "No summary was available from the feed or publisher page.",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                            }
                        }
                    }
                }
                if (feedExcerpt == null && articleLink == null) {
                    Text(
                        "This feed did not include a summary or article link.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                if (articleLink != null) {
                    Button(
                        onClick = {
                            linkError = !onOpenOriginalArticle(articleLink)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("openOriginalArticleButton"),
                        shape = RoundedCornerShape(percent = 50),
                    ) {
                        Text("Open publisher article")
                    }
                } else {
                    Text("No article link was provided by the feed.")
                }
                if (linkError) {
                    Text(
                        text = "No app is available to open this article link.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                HorizontalDivider()
                Text(
                    "Was this useful?",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "Your feedback is saved on this device. It won't change your feed yet.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val nextVote = if (userVote == 1) 0 else 1
                            scope.launch {
                                isSavingVote = true
                                voteError = false
                                try {
                                    if (onVote(nextVote)) {
                                        userVote = nextVote
                                    } else {
                                        voteError = true
                                    }
                                } catch (_: android.database.sqlite.SQLiteException) {
                                    voteError = true
                                } finally {
                                    isSavingVote = false
                                }
                            }
                        },
                        enabled = !isSavingVote,
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (userVote == 1) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (userVote == 1) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        ),
                        modifier = Modifier
                            .testTag("upvoteArticleButton")
                            .semantics {
                                stateDescription = if (userVote == 1) "Selected" else "Not selected"
                            },
                    ) {
                        Text(if (userVote == 1) "Upvoted" else "Upvote")
                    }
                    FilledTonalButton(
                        onClick = {
                            val nextVote = if (userVote == -1) 0 else -1
                            scope.launch {
                                isSavingVote = true
                                voteError = false
                                try {
                                    if (onVote(nextVote)) {
                                        userVote = nextVote
                                    } else {
                                        voteError = true
                                    }
                                } catch (_: android.database.sqlite.SQLiteException) {
                                    voteError = true
                                } finally {
                                    isSavingVote = false
                                }
                            }
                        },
                        enabled = !isSavingVote,
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (userVote == -1) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (userVote == -1) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        ),
                        modifier = Modifier
                            .testTag("downvoteArticleButton")
                            .semantics {
                                stateDescription = if (userVote == -1) "Selected" else "Not selected"
                            },
                    ) {
                        Text(if (userVote == -1) "Downvoted" else "Downvote")
                    }
                }
                if (voteError) {
                    Text(
                        text = "Couldn't save your feedback. Please try again.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (relatedArticles.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        "Similar articles",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    relatedArticles.forEach { relatedArticle ->
                        FeedArticleListItem(
                            article = relatedArticle,
                            onClick = { onOpenRelatedArticle(relatedArticle) },
                            testTag = "relatedArticle_${relatedArticle.id}",
                        )
                    }
                }
            }
        }
    }
}

private fun isSupportedArticleLink(value: String): Boolean {
    val uri = Uri.parse(value)
    return (uri.scheme.equals("https", ignoreCase = true) ||
        uri.scheme.equals("http", ignoreCase = true)) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null
}

private val ARTICLE_PARAGRAPH_SEPARATOR = Regex("\\n\\s*\\n")
