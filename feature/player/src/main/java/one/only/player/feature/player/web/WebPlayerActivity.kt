package one.only.player.feature.player.web

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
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
@AndroidEntryPoint
class WebPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_URL = "one.only.player.extra.WEB_INITIAL_URL"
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
    private var canGoBack by mutableStateOf(false)
    private var canGoForward by mutableStateOf(false)
    private var showStreamSheet by mutableStateOf(false)
    private var selectedDefaultSubUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialUrl = intent.getStringExtra(EXTRA_INITIAL_URL)
            ?.takeIf { it.isNotBlank() }
            ?: preferencesRepository.playerPreferences.value.lastWebPlayerUrl
                .takeIf { it.isNotBlank() }
            ?: PlayerPreferences.DEFAULT_WEB_PLAYER_URL
        currentUrl = initialUrl
        latestPageUrl = initialUrl

        setContent {
            val focusManager = LocalFocusManager.current
            var addressText by remember(currentUrl) { mutableStateOf(currentUrl) }

            BackHandler(enabled = showStreamSheet || canGoBack) {
                if (showStreamSheet) {
                    showStreamSheet = false
                } else {
                    activeWebView?.goBack()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0A0D)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(WindowInsets.systemBars.asPaddingValues()),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GlassToolbarButton(
                            onClick = { finish() },
                        ) {
                            MiuixIcon(
                                imageVector = AppIcons.Close,
                                contentDescription = stringResource(R.string.web_player_close),
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        GlassToolbarButton(
                            onClick = { activeWebView?.goBack() },
                            enabled = canGoBack,
                        ) {
                            MiuixIcon(
                                imageVector = AppIcons.ArrowBack,
                                contentDescription = stringResource(R.string.web_player_back),
                                tint = if (canGoBack) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .crystalGlass(
                                    shape = RoundedCornerShape(19.dp),
                                    tintAlpha = 0.45f,
                                    highlightAlpha = 0.14f,
                                    rimTopAlpha = 0.48f,
                                    rimBottomAlpha = 0.14f,
                                    elevation = 4.dp,
                                )
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 13.sp,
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
                                            fontSize = 13.sp,
                                        )
                                    }
                                    innerTextField()
                                },
                            )
                        }
                        Row(
                            modifier = Modifier
                                .height(36.dp)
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
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            MiuixIcon(
                                imageVector = if (isAdBlockEnabled) AppIcons.Lock else AppIcons.Unlock,
                                contentDescription = if (isAdBlockEnabled) {
                                    stringResource(R.string.web_player_adblock_on)
                                } else {
                                    stringResource(R.string.web_player_adblock_off)
                                },
                                tint = if (isAdBlockEnabled) Color(0xFF7CF2A5) else Color.White.copy(alpha = 0.5f),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (isAdBlockEnabled) "$blockedAdsCount" else "OFF",
                                color = if (isAdBlockEnabled) Color(0xFF7CF2A5) else Color.White.copy(alpha = 0.6f),
                                fontSize = 11.sp,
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
                                modifier = Modifier.size(18.dp),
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

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                createConfiguredWebView(ctx, initialUrl).also {
                                    activeWebView = it
                                }
                            },
                        )

                        val streamCount = detectedStreams.size
                        val subCount = detectedSubtitles.size
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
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
        detectedStreams.clear()
        detectedSubtitles.clear()
        selectedDefaultSubUrl = null
        activeWebView?.loadUrl(normalized)
    }

    private fun saveLastPage(url: String?, title: String?) {
        val safeUrl = url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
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
        val pageUrl = currentUrl.takeIf { it.startsWith("http") } ?: stream.referer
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

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        context: android.content.Context,
        initialUrl: String,
    ): WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setBackgroundColor(android.graphics.Color.BLACK)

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
                if (isAdBlockEnabled) blockedAdsCount++
                return false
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
                val currentHost = view?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                if (isAdBlockEnabled && WebAdBlocker.isBlockedPopupHost(targetUri, currentHost)) {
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
                if (latestAdBlockEnabled && WebAdBlocker.shouldBlock(uri)) {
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
            .size(36.dp)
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

    scanMedia();
    setInterval(scanMedia, 1500);
})();
"""
