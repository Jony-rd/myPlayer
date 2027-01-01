package one.only.player.feature.player.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import one.only.player.core.data.repository.PreferencesRepository
import one.only.player.core.model.PlayerPreferences
import one.only.player.core.ui.R
import one.only.player.core.ui.designsystem.AppIcons
import one.only.player.core.ui.designsystem.crystalGlass
import one.only.player.feature.player.PlayerActivity
import one.only.player.feature.player.utils.PlayerApi
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon

/**
 * Normal real WebView browser wrapped in crystal-glass controls:
 * - Zero scraping / zero spam requests: looks identical to browsing in mobile Chrome.
 * - Fast built-in domain + popup AdBlock shield (toggleable).
 * - Passively captures HLS/DASH/MP4 video qualities + ALL English/CC/SDH `.vtt`/`.srt` subtitles.
 * - Hands streams, cookies, headers, and English subtitles straight into PlayerActivity.
 */
private data class SavedWebSite(
    val title: String,
    val url: String,
)

@AndroidEntryPoint
class WebPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_URL = "one.only.player.extra.WEB_INITIAL_URL"
        private const val ADBLOCK_PREFS_NAME = "web_player_adblock"
        private const val ADBLOCK_CUSTOM_DOMAINS_KEY = "blocked_domains"
        private const val BOOKMARKS_PREFS_NAME = "web_player_bookmarks"
        private const val BOOKMARKS_LIST_KEY = "saved_sites_json"
    }

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    private var activeWebView: WebView? = null
    private val detectedStreams = mutableStateListOf<DetectedWebStream>()
    private val detectedSubtitles = mutableStateListOf<DetectedWebSubtitle>()
    private var currentUrl by mutableStateOf("")
    @Volatile
    private var latestPageUrl: String = ""
    private var currentPageTitle by mutableStateOf("")
    private var lastUserAgent by mutableStateOf("")
    private var blockedAdsCount by mutableIntStateOf(0)
    private var isAdBlockEnabled by mutableStateOf(true)
    @Volatile
    private var latestAdBlockEnabled: Boolean = true
    private var pageProgress by mutableIntStateOf(0)
    private var pageLoadError by mutableStateOf<String?>(null)
    private var canGoBack by mutableStateOf(false)
    private var canGoForward by mutableStateOf(false)
    private var showStreamSheet by mutableStateOf(false)
    private var showBookmarksSheet by mutableStateOf(false)
    private val savedSites = mutableStateListOf<SavedWebSite>()
    private val customBlockedList = mutableStateListOf<String>()
    private var fullscreenVideoView by mutableStateOf<View?>(null)
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var selectedDefaultSubUrl by mutableStateOf<String?>(null)
    private var pendingRedirectUrl by mutableStateOf<String?>(null)
    private var initialSafeUrl: String = ""
    @Volatile
    private var userInitiatedUrl: String? = null
    private val sessionAllowedRoots = java.util.Collections.synchronizedSet(hashSetOf<String>())
    private val customBlockedDomains = java.util.Collections.synchronizedSet(hashSetOf<String>())
    @Volatile
    private var lastBlockedToastAtMs: Long = 0L
    private var lastBackPressAtMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialUrl = intent.getStringExtra(EXTRA_INITIAL_URL)
            ?.takeIf { it.isNotBlank() }
            ?: preferencesRepository.playerPreferences.value.lastWebPlayerUrl
                .takeIf { it.isNotBlank() }
            ?: PlayerPreferences.DEFAULT_WEB_PLAYER_URL
        loadCustomBlockedDomains()
        loadSavedSites()
        val safeInitialUrl = if (
            WebAdBlocker.shouldBlock(runCatching { Uri.parse(initialUrl) }.getOrNull(), customBlockedDomains) ||
            WebAdBlocker.looksLikeAdRedirectUrl(initialUrl)
        ) {
            PlayerPreferences.DEFAULT_WEB_PLAYER_URL
        } else {
            initialUrl
        }
        initialSafeUrl = safeInitialUrl
        WebAdBlocker.getRootDomain(runCatching { Uri.parse(safeInitialUrl).host }.getOrNull())
            ?.let(sessionAllowedRoots::add)
        currentUrl = safeInitialUrl
        latestPageUrl = safeInitialUrl
        if (safeInitialUrl != initialUrl) {
            saveLastPage(safeInitialUrl, null)
        }

        setContent {
            val focusManager = LocalFocusManager.current
            var addressText by remember(currentUrl) { mutableStateOf(currentUrl) }

            BackHandler(enabled = true) {
                handleSafeBackPress()
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF121218)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    // Solid elevated toolbar (zIndex + shadow guarantees it always draws above WebView on HyperOS/Android)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(20f)
                            .shadow(elevation = 8.dp)
                            .background(Color(0xFF181820))
                            .statusBarsPadding()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val canReturnHome = initialSafeUrl.isNotBlank() &&
                            WebAdBlocker.isCrossSite(runCatching { Uri.parse(currentUrl) }.getOrNull(), initialSafeUrl)
                        GlassToolbarButton(
                            onClick = {
                                when {
                                    activeWebView?.canGoBack() == true -> activeWebView?.goBack()
                                    canReturnHome -> navigateTo(initialSafeUrl)
                                }
                            },
                            enabled = canGoBack || canReturnHome,
                        ) {
                            MiuixIcon(
                                imageVector = AppIcons.ArrowBack,
                                contentDescription = stringResource(R.string.web_player_back),
                                tint = if (canGoBack || canReturnHome) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        val isCurrentSaved = savedSites.any { it.url == currentUrl }
                        GlassToolbarButton(
                            onClick = { showBookmarksSheet = true },
                        ) {
                            MiuixIcon(
                                imageVector = if (isCurrentSaved) AppIcons.FavoritesFilled else AppIcons.Bookmark,
                                contentDescription = stringResource(R.string.web_player_saved_sites),
                                tint = if (isCurrentSaved) Color(0xFFFFD180) else Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(Color(0xFF282834))
                                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(17.dp))
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 12.sp,
                                ),
                                cursorBrush = SolidColor(Color.White),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        focusManager.clearFocus()
                                        navigateTo(addressText)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { innerTextField ->
                                    if (addressText.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.web_player_url_hint),
                                            color = Color.White.copy(alpha = 0.5f),
                                            fontSize = 12.sp,
                                        )
                                    }
                                    innerTextField()
                                },
                            )
                        }
                        Row(
                            modifier = Modifier
                                .height(32.dp)
                                .crystalGlass(
                                    shape = CircleShape,
                                    tintAlpha = if (isAdBlockEnabled) 0.42f else 0.25f,
                                    highlightAlpha = if (isAdBlockEnabled) 0.24f else 0.10f,
                                    rimTopAlpha = if (isAdBlockEnabled) 0.72f else 0.30f,
                                    rimBottomAlpha = 0.18f,
                                    elevation = 4.dp,
                                )
                                .clickable {
                                    val next = !isAdBlockEnabled
                                    isAdBlockEnabled = next
                                    latestAdBlockEnabled = next
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            MiuixIcon(
                                imageVector = if (isAdBlockEnabled) AppIcons.Lock else AppIcons.Unlock,
                                contentDescription = if (isAdBlockEnabled) {
                                    stringResource(R.string.web_player_adblock_on)
                                } else {
                                    stringResource(R.string.web_player_adblock_off)
                                },
                                tint = if (isAdBlockEnabled) Color(0xFF7CF2A5) else Color.White.copy(alpha = 0.5f),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = if (isAdBlockEnabled) "$blockedAdsCount" else "OFF",
                                color = if (isAdBlockEnabled) Color(0xFF7CF2A5) else Color.White.copy(alpha = 0.6f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        GlassToolbarButton(
                            onClick = { activeWebView?.reload() },
                        ) {
                            MiuixIcon(
                                imageVector = AppIcons.Replay,
                                contentDescription = stringResource(R.string.web_player_refresh),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        GlassToolbarButton(
                            onClick = { finish() },
                        ) {
                            MiuixIcon(
                                imageVector = AppIcons.Close,
                                contentDescription = stringResource(R.string.web_player_close),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    if (pageProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { pageProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = Color.White.copy(alpha = 0.85f),
                            trackColor = Color.Transparent,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                            .zIndex(0f),
                    ) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds(),
                            factory = { ctx ->
                                val wv = createConfiguredWebView(ctx, safeInitialUrl).also {
                                    activeWebView = it
                                }
                                FrameLayout(ctx).apply {
                                    clipChildren = true
                                    clipToPadding = true
                                    setBackgroundColor(android.graphics.Color.parseColor("#121218"))
                                    addView(
                                        wv,
                                        FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                        ),
                                    )
                                }
                            },
                        )

                        pageLoadError?.let { errText ->
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 24.dp)
                                    .zIndex(12f)
                                    .crystalGlass(
                                        shape = RoundedCornerShape(20.dp),
                                        tintAlpha = 0.78f,
                                        highlightAlpha = 0.22f,
                                        elevation = 10.dp,
                                    )
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = errText,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.White.copy(alpha = 0.14f))
                                            .clickable {
                                                pageLoadError = null
                                                activeWebView?.reload()
                                            }
                                            .padding(horizontal = 16.dp, vertical = 9.dp),
                                    ) {
                                        Text(text = stringResource(R.string.web_player_refresh), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFF39D98A).copy(alpha = 0.25f))
                                            .clickable {
                                                pageLoadError = null
                                                navigateTo(PlayerPreferences.DEFAULT_WEB_PLAYER_URL)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 9.dp),
                                    ) {
                                        Text(text = "fli.cx", color = Color(0xFF9DF7BD), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        val streamCount = detectedStreams.size
                        val subCount = detectedSubtitles.size
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .zIndex(15f)
                                .padding(end = 16.dp, bottom = 18.dp)
                                .crystalGlass(
                                    shape = CircleShape,
                                    tintAlpha = if (streamCount > 0) 0.55f else 0.34f,
                                    highlightAlpha = if (streamCount > 0) 0.32f else 0.16f,
                                    rimTopAlpha = if (streamCount > 0) 0.82f else 0.45f,
                                    rimBottomAlpha = 0.22f,
                                    borderWidth = 1.25.dp,
                                    elevation = 12.dp,
                                )
                                .clickable {
                                    if (streamCount == 0) {
                                        Toast.makeText(
                                            this@WebPlayerActivity,
                                            getString(R.string.web_player_no_stream_yet),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } else {
                                        showStreamSheet = true
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (streamCount > 0) Color(0xFF39D98A).copy(alpha = 0.28f)
                                        else Color.White.copy(alpha = 0.12f),
                                    )
                                    .border(
                                        1.dp,
                                        if (streamCount > 0) Color(0xFF7CF2A5).copy(alpha = 0.72f)
                                        else Color.White.copy(alpha = 0.32f),
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                MiuixIcon(
                                    imageVector = AppIcons.Play,
                                    contentDescription = stringResource(R.string.web_player_play_in_player),
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.web_player_play_in_player),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = when {
                                        streamCount == 0 -> "Waiting..."
                                        subCount > 0 -> "${streamCount}Q · ${subCount} EN"
                                        else -> "${streamCount}Q"
                                    },
                                    color = if (streamCount > 0) Color(0xFF9DF7BD) else Color.White.copy(alpha = 0.55f),
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    modifier = Modifier.zIndex(50f),
                    visible = showStreamSheet,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.58f))
                            .clickable { showStreamSheet = false },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 22.dp)
                                .crystalGlass(
                                    shape = RoundedCornerShape(24.dp),
                                    tintAlpha = 0.78f,
                                    highlightAlpha = 0.22f,
                                    rimTopAlpha = 0.68f,
                                    rimBottomAlpha = 0.20f,
                                    borderWidth = 1.25.dp,
                                    elevation = 16.dp,
                                )
                                .clickable(enabled = false) {}
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.web_player_streams_title),
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { showStreamSheet = false },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MiuixIcon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = stringResource(R.string.web_player_close),
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            if (detectedSubtitles.isNotEmpty()) {
                                Text(
                                    text = stringResource(
                                        R.string.web_player_english_subs_count,
                                        detectedSubtitles.size,
                                    ),
                                    color = Color(0xFF9DF7BD),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.web_player_subtitle_default_hint),
                                    color = Color.White.copy(alpha = 0.6f),
                                    fontSize = 11.sp,
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 120.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    detectedSubtitles.forEach { sub ->
                                        val isDefault = (selectedDefaultSubUrl ?: detectedSubtitles.first().url) == sub.url
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (isDefault) Color.White.copy(alpha = 0.18f)
                                                    else Color.White.copy(alpha = 0.06f),
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = if (isDefault) Color(0xFF7CF2A5).copy(alpha = 0.7f)
                                                    else Color.White.copy(alpha = 0.14f),
                                                    shape = RoundedCornerShape(12.dp),
                                                )
                                                .clickable { selectedDefaultSubUrl = sub.url }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = sub.displayLabel,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (isDefault) {
                                                MiuixIcon(
                                                    imageVector = AppIcons.Check,
                                                    contentDescription = null,
                                                    tint = Color(0xFF7CF2A5),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.web_player_no_subs),
                                    color = Color.White.copy(alpha = 0.58f),
                                    fontSize = 12.sp,
                                )
                            }

                            Spacer(modifier = Modifier.height(2.dp))

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                detectedStreams.forEach { stream ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .crystalGlass(
                                                shape = RoundedCornerShape(14.dp),
                                                tintAlpha = 0.36f,
                                                highlightAlpha = 0.18f,
                                                rimTopAlpha = 0.58f,
                                                rimBottomAlpha = 0.18f,
                                                elevation = 4.dp,
                                            )
                                            .clickable {
                                                showStreamSheet = false
                                                launchInPlayer(stream)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stream.qualityLabel,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = Uri.parse(stream.url).host.orEmpty(),
                                                color = Color.White.copy(alpha = 0.55f),
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        MiuixIcon(
                                            imageVector = AppIcons.Play,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    modifier = Modifier.zIndex(60f),
                    visible = pendingRedirectUrl != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    val destUrl = pendingRedirectUrl.orEmpty()
                    val destHost = runCatching { Uri.parse(destUrl).host.orEmpty() }.getOrDefault(destUrl)
                    val destRoot = WebAdBlocker.getRootDomain(destHost) ?: destHost
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.62f))
                            .clickable {
                                blockedAdsCount++
                                pendingRedirectUrl = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .crystalGlass(
                                    shape = RoundedCornerShape(24.dp),
                                    tintAlpha = 0.80f,
                                    highlightAlpha = 0.24f,
                                    rimTopAlpha = 0.72f,
                                    rimBottomAlpha = 0.22f,
                                    borderWidth = 1.25.dp,
                                    elevation = 18.dp,
                                )
                                .clickable(enabled = false) {}
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.web_player_redirect_title),
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.web_player_redirect_message),
                                color = Color.White.copy(alpha = 0.74f),
                                fontSize = 12.sp,
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = destHost,
                                    color = Color(0xFFFFD180),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = destUrl,
                                    color = Color.White.copy(alpha = 0.58f),
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFF39D98A).copy(alpha = 0.24f))
                                        .border(1.dp, Color(0xFF7CF2A5).copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            blockedAdsCount++
                                            pendingRedirectUrl = null
                                        }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.web_player_block),
                                        color = Color(0xFF9DF7BD),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            blockedAdsCount++
                                            addCustomBlockedDomain(destRoot)
                                            pendingRedirectUrl = null
                                        }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.web_player_always_block),
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val approved = destUrl
                                        pendingRedirectUrl = null
                                        sessionAllowedRoots.add(destRoot)
                                        userInitiatedUrl = approved
                                        activeWebView?.loadUrl(approved)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.web_player_allow_once),
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    modifier = Modifier.zIndex(50f),
                    visible = showBookmarksSheet,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.58f))
                            .clickable { showBookmarksSheet = false },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 22.dp)
                                .crystalGlass(
                                    shape = RoundedCornerShape(24.dp),
                                    tintAlpha = 0.80f,
                                    highlightAlpha = 0.22f,
                                    rimTopAlpha = 0.68f,
                                    rimBottomAlpha = 0.20f,
                                    borderWidth = 1.25.dp,
                                    elevation = 16.dp,
                                )
                                .clickable(enabled = false) {}
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.web_player_saved_sites),
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { showBookmarksSheet = false },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MiuixIcon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = stringResource(R.string.web_player_close),
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            val isSavedNow = savedSites.any { it.url == currentUrl }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isSavedNow) Color(0xFFFFD180).copy(alpha = 0.18f)
                                            else Color(0xFF39D98A).copy(alpha = 0.22f),
                                        )
                                        .border(
                                            1.dp,
                                            if (isSavedNow) Color(0xFFFFD180).copy(alpha = 0.65f)
                                            else Color(0xFF7CF2A5).copy(alpha = 0.65f),
                                            RoundedCornerShape(14.dp),
                                        )
                                        .clickable {
                                            toggleSaveCurrentSite()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    MiuixIcon(
                                        imageVector = if (isSavedNow) AppIcons.FavoritesFilled else AppIcons.Add,
                                        contentDescription = null,
                                        tint = if (isSavedNow) Color(0xFFFFD180) else Color(0xFF9DF7BD),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = if (isSavedNow) {
                                            stringResource(R.string.web_player_already_saved)
                                        } else {
                                            stringResource(R.string.web_player_save_current)
                                        },
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            showBookmarksSheet = false
                                            navigateTo(PlayerPreferences.DEFAULT_WEB_PLAYER_URL)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    MiuixIcon(
                                        imageVector = AppIcons.HomeLine,
                                        contentDescription = stringResource(R.string.web_player_home),
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "fli.cx",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (savedSites.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.web_player_no_saved_sites),
                                        color = Color.White.copy(alpha = 0.58f),
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(vertical = 8.dp),
                                    )
                                } else {
                                    savedSites.forEach { site ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                                .clickable {
                                                    showBookmarksSheet = false
                                                    navigateTo(site.url)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = site.title,
                                                    color = Color.White,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = site.url,
                                                    color = Color.White.copy(alpha = 0.52f),
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(30.dp)
                                                    .clip(CircleShape)
                                                    .clickable { removeSavedSite(site.url) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                MiuixIcon(
                                                    imageVector = AppIcons.Delete,
                                                    contentDescription = stringResource(R.string.web_player_remove),
                                                    tint = Color.White.copy(alpha = 0.68f),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                if (customBlockedList.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = stringResource(R.string.web_player_blocked_sites_title),
                                        color = Color(0xFFFFD180),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    customBlockedList.forEach { domain ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = domain,
                                                color = Color.White.copy(alpha = 0.78f),
                                                fontSize = 12.sp,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = stringResource(R.string.web_player_unblock),
                                                color = Color(0xFF9DF7BD),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.clickable { removeCustomBlockedDomain(domain) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                fullscreenVideoView?.let { fsView ->
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                        factory = { fsView },
                    )
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        activeWebView?.onPause()
    }

    override fun onResume() {
        super.onResume()
        activeWebView?.onResume()
    }

    override fun onDestroy() {
        activeWebView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        activeWebView = null
        super.onDestroy()
    }

    private fun navigateTo(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val normalized = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
        WebAdBlocker.getRootDomain(runCatching { Uri.parse(normalized).host }.getOrNull())
            ?.let(sessionAllowedRoots::add)
        userInitiatedUrl = normalized
        saveLastPage(normalized, null)
        pendingRedirectUrl = null
        pageLoadError = null
        detectedStreams.clear()
        detectedSubtitles.clear()
        selectedDefaultSubUrl = null
        activeWebView?.loadUrl(normalized)
    }

    private fun saveLastPage(url: String?, title: String?) {
        val safeUrl = url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
        val uri = runCatching { Uri.parse(safeUrl) }.getOrNull() ?: return
        val root = WebAdBlocker.getRootDomain(uri.host) ?: return
        if (WebAdBlocker.shouldBlock(uri, customBlockedDomains)) return
        if (root !in sessionAllowedRoots) return
        lifecycleScope.launch {
            preferencesRepository.updatePlayerPreferences { prefs ->
                prefs.copy(
                    lastWebPlayerUrl = safeUrl,
                    lastWebPlayerTitle = title?.takeIf { it.isNotBlank() } ?: prefs.lastWebPlayerTitle,
                )
            }
        }
    }

    private fun recordDetectedStream(
        url: String,
        qualityHint: String = "",
        referer: String? = null,
    ) {
        val origin = referer?.let { ref ->
            runCatching {
                val u = Uri.parse(ref)
                if (u.scheme != null && u.host != null) "${u.scheme}://${u.host}" else null
            }.getOrNull()
        }
        val candidate = WebStreamDetector.classifyStream(
            url = url,
            qualityHint = qualityHint,
            referer = referer,
            origin = origin,
        ) ?: return
        runOnUiThread {
            if (detectedStreams.none { it.url == candidate.url }) {
                detectedStreams.add(candidate)
                detectedStreams.sortByDescending { it.sortScore }
            }
        }
    }

    private fun recordDetectedSubtitle(
        url: String,
        label: String = "",
        srclang: String = "",
    ) {
        val candidate = WebStreamDetector.classifySubtitle(
            url = url,
            rawLabel = label,
            srclang = srclang,
        ) ?: return
        runOnUiThread {
            val existingIndex = detectedSubtitles.indexOfFirst { it.url == candidate.url }
            if (existingIndex >= 0) {
                val existing = detectedSubtitles[existingIndex]
                if (existing.rawLabel.isBlank() && candidate.rawLabel.isNotBlank()) {
                    detectedSubtitles[existingIndex] = candidate
                }
            } else {
                detectedSubtitles.add(candidate)
                detectedSubtitles.sortBy { it.tier.ordinal }
                if (selectedDefaultSubUrl == null && candidate.tier != SubtitleMatchTier.POSSIBLE_UNLABELED_ENGLISH) {
                    selectedDefaultSubUrl = candidate.url
                }
            }
        }
    }

    private fun launchInPlayer(stream: DetectedWebStream) {
        val pageUrl = stream.referer?.takeIf { it.startsWith("http") } ?: currentUrl.takeIf { it.startsWith("http") }
        val origin = stream.origin ?: pageUrl?.let { ref ->
            runCatching {
                val u = Uri.parse(ref)
                if (u.scheme != null && u.host != null) "${u.scheme}://${u.host}" else null
            }.getOrNull()
        }
        val cookies = runCatching {
            val streamCookie = CookieManager.getInstance().getCookie(stream.url).orEmpty()
            val pageCookie = pageUrl?.let { CookieManager.getInstance().getCookie(it) }.orEmpty()
            if (streamCookie.isNotBlank()) streamCookie else pageCookie
        }.getOrDefault("")

        val headersBundle = Bundle().apply {
            if (lastUserAgent.isNotBlank()) putString("User-Agent", lastUserAgent)
            if (!pageUrl.isNullOrBlank()) putString("Referer", pageUrl)
            if (!origin.isNullOrBlank()) putString("Origin", origin)
            if (cookies.isNotBlank()) putString("Cookie", cookies)
        }

        val playerIntent = Intent(this, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(stream.url)
            putExtra(
                PlayerApi.API_TITLE,
                currentPageTitle.takeIf { it.isNotBlank() } ?: stream.qualityLabel,
            )
            putExtra("headers", headersBundle)
            if (detectedSubtitles.isNotEmpty()) {
                val subUris = ArrayList<Uri>(detectedSubtitles.map { Uri.parse(it.url) })
                val subNames = detectedSubtitles.map { it.displayLabel }.toTypedArray()
                val defaultUrl = selectedDefaultSubUrl ?: detectedSubtitles.first().url
                putParcelableArrayListExtra(PlayerApi.API_SUBS, subUris)
                putExtra(PlayerApi.API_SUBS_NAME, subNames)
                putParcelableArrayListExtra(PlayerApi.API_SUBS_ENABLE, arrayListOf(Uri.parse(defaultUrl)))
            }
        }
        startActivity(playerIntent)
    }

    private fun handleSafeBackPress() {
        when {
            fullscreenVideoView != null -> {
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
                fullscreenVideoView = null
            }
            pendingRedirectUrl != null -> {
                blockedAdsCount++
                pendingRedirectUrl = null
            }
            showBookmarksSheet -> showBookmarksSheet = false
            showStreamSheet -> showStreamSheet = false
            activeWebView?.canGoBack() == true -> activeWebView?.goBack()
            initialSafeUrl.isNotBlank() &&
                WebAdBlocker.isCrossSite(runCatching { Uri.parse(currentUrl) }.getOrNull(), initialSafeUrl) -> {
                navigateTo(initialSafeUrl)
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressAtMs < 2_000L) {
                    finish()
                } else {
                    lastBackPressAtMs = now
                    Toast.makeText(
                        this,
                        getString(R.string.web_player_back_again_exit),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private fun handleCrossSiteNavigation(targetUrl: String, isPopup: Boolean): Boolean {
        val targetUri = runCatching { Uri.parse(targetUrl) }.getOrNull() ?: return true
        val scheme = targetUri.scheme?.lowercase() ?: return true
        if (scheme != "http" && scheme != "https") {
            if (isAdBlockEnabled) blockedAdsCount++
            return true
        }
        val host = targetUri.host?.lowercase()?.trimEnd('.').orEmpty()
        val targetRoot = WebAdBlocker.getRootDomain(host)
        val currentHost = latestPageUrl.let { runCatching { Uri.parse(it).host }.getOrNull() }

        // User explicitly typed this URL or already tapped Allow in this session
        if (userInitiatedUrl == targetUrl) {
            userInitiatedUrl = null
            return false
        }
        if (isAdBlockEnabled && WebAdBlocker.isBlockedPopupHost(targetUri, currentHost, customBlockedDomains)) {
            blockedAdsCount++
            showBlockedToast(host)
            return true
        }
        if (targetRoot != null && targetRoot in sessionAllowedRoots && !isPopup) {
            return false
        }
        // Always ask the user before letting ANY popup / new tab / cross-site redirect take over!
        if (isPopup || WebAdBlocker.isCrossSite(targetUri, latestPageUrl)) {
            if (targetRoot != null && targetRoot in sessionAllowedRoots && isPopup) {
                return false
            }
            pendingRedirectUrl = targetUrl
            return true
        }
        return false
    }

    private fun showBlockedToast(host: String) {
        val now = System.currentTimeMillis()
        if (host.isBlank() || now - lastBlockedToastAtMs < 1_800L) return
        lastBlockedToastAtMs = now
        runOnUiThread {
            Toast.makeText(
                this,
                getString(R.string.web_player_blocked_popup, host),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun loadCustomBlockedDomains() {
        val prefs = getSharedPreferences(ADBLOCK_PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getStringSet(ADBLOCK_CUSTOM_DOMAINS_KEY, emptySet()).orEmpty()
        customBlockedDomains.clear()
        customBlockedDomains.addAll(saved)
        customBlockedList.clear()
        customBlockedList.addAll(saved.sorted())
    }

    private fun addCustomBlockedDomain(domain: String) {
        val normalized = domain.trim().lowercase().trimEnd('.')
        if (normalized.isEmpty()) return
        customBlockedDomains.add(normalized)
        if (normalized !in customBlockedList) {
            customBlockedList.add(normalized)
            customBlockedList.sort()
        }
        val prefs = getSharedPreferences(ADBLOCK_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(ADBLOCK_CUSTOM_DOMAINS_KEY, HashSet(customBlockedDomains)).apply()
    }

    private fun removeCustomBlockedDomain(domain: String) {
        customBlockedDomains.remove(domain)
        customBlockedList.remove(domain)
        val prefs = getSharedPreferences(ADBLOCK_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(ADBLOCK_CUSTOM_DOMAINS_KEY, HashSet(customBlockedDomains)).apply()
    }

    private fun loadSavedSites() {
        val prefs = getSharedPreferences(BOOKMARKS_PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(BOOKMARKS_LIST_KEY, null).orEmpty()
        savedSites.clear()
        if (raw.isBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: continue
                val title = obj.optString("title").ifBlank { Uri.parse(url).host.orEmpty() }
                savedSites.add(SavedWebSite(title = title, url = url))
            }
        }
    }

    private fun persistSavedSites() {
        val arr = JSONArray()
        savedSites.forEach { site ->
            arr.put(
                JSONObject()
                    .put("title", site.title)
                    .put("url", site.url),
            )
        }
        val prefs = getSharedPreferences(BOOKMARKS_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(BOOKMARKS_LIST_KEY, arr.toString()).apply()
    }

    private fun toggleSaveCurrentSite() {
        val url = currentUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
        val existingIdx = savedSites.indexOfFirst { it.url == url }
        if (existingIdx >= 0) {
            savedSites.removeAt(existingIdx)
            persistSavedSites()
            return
        }
        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault(url)
        val title = currentPageTitle.takeIf { it.isNotBlank() } ?: host
        savedSites.add(0, SavedWebSite(title = title, url = url))
        persistSavedSites()
        Toast.makeText(this, getString(R.string.web_player_site_saved), Toast.LENGTH_SHORT).show()
    }

    private fun removeSavedSite(url: String) {
        savedSites.removeAll { it.url == url }
        persistSavedSites()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        context: android.content.Context,
        initialUrl: String,
    ): WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setBackgroundColor(android.graphics.Color.parseColor("#121218"))

        val defaultUa = settings.userAgentString.orEmpty()
        val chromeLikeUa = defaultUa.replace("; wv)", ")").replace("Version/4.0 ", "")
        lastUserAgent = chromeLikeUa

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = chromeLikeUa
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, true)

        addJavascriptInterface(PassiveStreamBridge(), "MyPlayerBridge")

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                pageProgress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    currentPageTitle = title
                    saveLastPage(view?.url, title)
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: run {
                    if (isAdBlockEnabled) blockedAdsCount++
                    return false
                }
                val tempWebView = WebView(context)
                tempWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        popupView: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString()
                        if (!url.isNullOrBlank()) {
                            runOnUiThread { handleCrossSiteNavigation(url, isPopup = true) }
                        }
                        popupView?.post { runCatching { popupView.destroy() } }
                        return true
                    }

                    override fun onPageStarted(popupView: WebView?, url: String?, favicon: Bitmap?) {
                        if (!url.isNullOrBlank() && url != "about:blank") {
                            runOnUiThread { handleCrossSiteNavigation(url, isPopup = true) }
                        }
                        popupView?.stopLoading()
                        popupView?.post { runCatching { popupView.destroy() } }
                    }
                }
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }

            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?,
            ): Boolean {
                if (isAdBlockEnabled) {
                    blockedAdsCount++
                    result?.cancel()
                    Toast.makeText(this@WebPlayerActivity, getString(R.string.web_player_blocked_dialog), Toast.LENGTH_SHORT).show()
                    return true
                }
                return super.onJsAlert(view, url, message, result)
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?,
            ): Boolean {
                if (isAdBlockEnabled) {
                    blockedAdsCount++
                    result?.cancel()
                    return true
                }
                return super.onJsConfirm(view, url, message, result)
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?,
            ): Boolean {
                if (isAdBlockEnabled) {
                    blockedAdsCount++
                    result?.cancel()
                    return true
                }
                return super.onJsPrompt(view, url, message, defaultValue, result)
            }

            override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
                if (fullscreenVideoView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenVideoView = view
                fullscreenCallback = callback
            }

            override fun onHideCustomView() {
                fullscreenVideoView = null
                fullscreenCallback = null
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val targetUri = request?.url ?: return false
                val scheme = targetUri.scheme?.lowercase() ?: return true
                if (scheme != "http" && scheme != "https") {
                    if (isAdBlockEnabled) blockedAdsCount++
                    return true
                }
                // Only guard top-level page redirects; allow normal embedded video iframes
                if (request.isForMainFrame) {
                    return handleCrossSiteNavigation(targetUri.toString(), isPopup = false)
                }
                val currentHost = view?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                if (isAdBlockEnabled && WebAdBlocker.isBlockedPopupHost(targetUri, currentHost, customBlockedDomains)) {
                    blockedAdsCount++
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (latestAdBlockEnabled && WebAdBlocker.shouldBlock(uri, customBlockedDomains)) {
                    runOnUiThread { blockedAdsCount++ }
                    return WebAdBlocker.emptyResponse()
                }
                val urlStr = uri.toString()
                val referer = request.requestHeaders?.get("Referer")
                    ?: request.requestHeaders?.get("referer")
                    ?: latestPageUrl
                recordDetectedStream(url = urlStr, referer = referer)
                recordDetectedSubtitle(url = urlStr)
                return super.shouldInterceptRequest(view, request)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (!url.isNullOrBlank() && url != currentUrl && (url.startsWith("http://") || url.startsWith("https://"))) {
                    val prevBase = currentUrl.substringBefore('#').substringBefore('?')
                    val nextBase = url.substringBefore('#').substringBefore('?')
                    if (prevBase != nextBase) {
                        detectedStreams.clear()
                        detectedSubtitles.clear()
                        selectedDefaultSubUrl = null
                    }
                    currentUrl = url
                    latestPageUrl = url
                    saveLastPage(url, view?.title)
                }
                canGoBack = view?.canGoBack() == true
                canGoForward = view?.canGoForward() == true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                pageLoadError = null
                if (!url.isNullOrBlank()) {
                    currentUrl = url
                    latestPageUrl = url
                }
                canGoBack = view?.canGoBack() == true
                canGoForward = view?.canGoForward() == true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                canGoBack = view?.canGoBack() == true
                canGoForward = view?.canGoForward() == true
                saveLastPage(url, view?.title)
                view?.evaluateJavascript(PASSIVE_OBSERVER_JS, null)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    pageLoadError = error?.description?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Page failed to load"
                }
            }
        }

        loadUrl(initialUrl)
    }

    private inner class PassiveStreamBridge {
        @JavascriptInterface
        fun onStream(url: String?, qualityHint: String?) {
            if (url.isNullOrBlank()) return
            recordDetectedStream(
                url = url,
                qualityHint = qualityHint.orEmpty(),
                referer = latestPageUrl,
            )
        }

        @JavascriptInterface
        fun onMasterPlaylist(masterUrl: String?, manifestText: String?) {
            if (masterUrl.isNullOrBlank() || manifestText.isNullOrBlank()) return
            val pageRef = latestPageUrl
            val origin = runCatching {
                val u = Uri.parse(pageRef)
                if (u.scheme != null && u.host != null) "${u.scheme}://${u.host}" else null
            }.getOrNull()
            val variants = WebStreamDetector.parseHlsMasterVariants(
                masterUrl = masterUrl,
                manifestText = manifestText,
                referer = pageRef,
                origin = origin,
            )
            runOnUiThread {
                variants.forEach { candidate ->
                    if (detectedStreams.none { it.url == candidate.url }) {
                        detectedStreams.add(candidate)
                    }
                }
                detectedStreams.sortByDescending { it.sortScore }
            }
        }

        @JavascriptInterface
        fun onSubtitle(url: String?, label: String?, srclang: String?) {
            if (url.isNullOrBlank()) return
            recordDetectedSubtitle(
                url = url,
                label = label.orEmpty(),
                srclang = srclang.orEmpty(),
            )
        }
        @JavascriptInterface
        fun onNewWindowRequest(url: String?) {
            if (url.isNullOrBlank()) return
            runOnUiThread {
                handleCrossSiteNavigation(url, isPopup = true)
            }
        }
    }
}

@Composable
private fun GlassToolbarButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .crystalGlass(
                shape = CircleShape,
                tintAlpha = 0.36f,
                highlightAlpha = 0.20f,
                elevation = 4.dp,
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private const val PASSIVE_OBSERVER_JS = """
(function() {
    if (window.__myPlayerObserverInstalled) return;
    window.__myPlayerObserverInstalled = true;

    function absUrl(u) {
        try { return new URL(u, window.location.href).href; } catch (e) { return u || ''; }
    }

    function scanMedia() {
        try {
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
                var v = videos[i];
                var s = v.currentSrc || v.src;
                if (s && s.indexOf('http') === 0) {
                    var q = (v.videoWidth && v.videoHeight) ? (v.videoWidth + 'x' + v.videoHeight) : '';
                    window.MyPlayerBridge.onStream(absUrl(s), q);
                }
                var sources = v.querySelectorAll('source');
                for (var j = 0; j < sources.length; j++) {
                    if (sources[j].src) {
                        window.MyPlayerBridge.onStream(absUrl(sources[j].src), sources[j].getAttribute('size') || sources[j].getAttribute('label') || '');
                    }
                }
                var tracks = v.querySelectorAll('track');
                for (var k = 0; k < tracks.length; k++) {
                    var t = tracks[k];
                    if (t.src) {
                        window.MyPlayerBridge.onSubtitle(absUrl(t.src), t.label || '', t.srclang || '');
                    }
                }
            }
            var allTracks = document.querySelectorAll('track[src]');
            for (var m = 0; m < allTracks.length; m++) {
                var tr = allTracks[m];
                window.MyPlayerBridge.onSubtitle(absUrl(tr.src), tr.label || '', tr.srclang || '');
            }
        } catch (e) {}
    }

    try {
        var origFetch = window.fetch;
        if (origFetch) {
            window.fetch = function() {
                var reqUrl = (arguments[0] && arguments[0].url) ? arguments[0].url : String(arguments[0] || '');
                return origFetch.apply(this, arguments).then(function(resp) {
                    try {
                        var full = absUrl(reqUrl);
                        if (full.indexOf('.m3u8') !== -1) {
                            window.MyPlayerBridge.onStream(full, '');
                            resp.clone().text().then(function(txt) {
                                if (txt && txt.indexOf('#EXT-X-STREAM-INF') !== -1) {
                                    window.MyPlayerBridge.onMasterPlaylist(full, txt);
                                }
                            }).catch(function(){});
                        } else if (full.indexOf('.vtt') !== -1 || full.indexOf('.srt') !== -1) {
                            window.MyPlayerBridge.onSubtitle(full, '', '');
                        }
                    } catch (e) {}
                    return resp;
                });
            };
        }
    } catch (e) {}

    try {
        var origOpen = XMLHttpRequest.prototype.open;
        XMLHttpRequest.prototype.open = function(method, url) {
            this.__mpUrl = url ? absUrl(String(url)) : '';
            this.addEventListener('load', function() {
                try {
                    var u = this.__mpUrl || '';
                    if (u.indexOf('.m3u8') !== -1) {
                        window.MyPlayerBridge.onStream(u, '');
                        if (this.responseType === '' || this.responseType === 'text') {
                            var txt = this.responseText || '';
                            if (txt.indexOf('#EXT-X-STREAM-INF') !== -1) {
                                window.MyPlayerBridge.onMasterPlaylist(u, txt);
                            }
                        }
                    } else if (u.indexOf('.vtt') !== -1 || u.indexOf('.srt') !== -1) {
                        window.MyPlayerBridge.onSubtitle(u, '', '');
                    }
                } catch (e) {}
            });
            return origOpen.apply(this, arguments);
        };
    } catch (e) {}

    try {
        window.open = function(url) {
            try {
                if (url && typeof url === 'string' && url !== 'about:blank') {
                    window.MyPlayerBridge.onNewWindowRequest(absUrl(url));
                }
            } catch (e) {}
            return null;
        };
    } catch (e) {}

    scanMedia();
    setInterval(scanMedia, 1500);
})();
"""
