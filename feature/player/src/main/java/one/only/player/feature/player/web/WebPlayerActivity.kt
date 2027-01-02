package one.only.player.feature.player.web

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import java.util.Collections
import javax.inject.Inject
import kotlinx.coroutines.launch
import one.only.player.core.data.repository.PreferencesRepository
import one.only.player.core.model.PlayerPreferences
import one.only.player.feature.player.PlayerActivity
import one.only.player.feature.player.utils.PlayerApi
import org.json.JSONArray
import org.json.JSONObject

private data class SavedWebSite(
    val title: String,
    val url: String,
)

/**
 * Simple, rock-solid native Android WebView browser:
 * - Pure native LinearLayout + WebView hierarchy (guaranteed visible toolbar on every device).
 * - Powered by 172k+ cached open-source ad, pop-up & scam domains (HaGeZi + OISD Small).
 * - Clean 1DM+-style bottom banner ("Open site.com? [Open] [X]") for non-ad new tabs/redirects.
 * - Passively detects HLS/DASH/MP4 qualities & ALL English/CC/SDH subtitles with zero extra requests.
 * - Built-in Saved Sites bookmarks & smart last-visited site recall.
 */
@AndroidEntryPoint
class WebPlayerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_URL = "one.only.player.extra.WEB_INITIAL_URL"
        private const val ADBLOCK_PREFS_NAME = "web_player_adblock"
        private const val ADBLOCK_CUSTOM_DOMAINS_KEY = "blocked_domains"
        private const val BOOKMARKS_PREFS_NAME = "web_player_bookmarks"
        private const val BOOKMARKS_LIST_KEY = "saved_sites_json"
    }

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    private lateinit var rootContainer: LinearLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var backButton: TextView
    private lateinit var addressInput: EditText
    private lateinit var bookmarkButton: TextView
    private lateinit var adBlockBadge: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var webContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var playPill: LinearLayout
    private lateinit var playSubtitleText: TextView
    private lateinit var tabPromptBanner: LinearLayout
    private lateinit var tabPromptText: TextView
    private lateinit var errorCard: LinearLayout
    private lateinit var errorTextView: TextView
    private lateinit var fullscreenContainer: FrameLayout

    private val detectedStreams = Collections.synchronizedList(mutableListOf<DetectedWebStream>())
    private val detectedSubtitles = Collections.synchronizedList(mutableListOf<DetectedWebSubtitle>())
    private val savedSites = mutableListOf<SavedWebSite>()
    private val sessionAllowedRoots = Collections.synchronizedSet(hashSetOf<String>())
    private val customBlockedDomains = Collections.synchronizedSet(hashSetOf<String>())

    @Volatile
    private var currentUrl: String = ""
    @Volatile
    private var currentPageTitle: String = ""
    @Volatile
    private var lastUserAgent: String = ""
    @Volatile
    private var isAdBlockEnabled: Boolean = true
    @Volatile
    private var userInitiatedUrl: String? = null
    @Volatile
    private var lastBlockedToastAtMs: Long = 0L

    private var initialSafeUrl: String = ""
    private var blockedAdsCount: Int = 0
    private var selectedDefaultSubUrl: String? = null
    private var pendingTabUrl: String? = null
    private var lastBackPressAtMs: Long = 0L
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var activeDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        loadCustomBlockedDomains()
        loadSavedSites()

        val rawInitial = intent.getStringExtra(EXTRA_INITIAL_URL)
            ?.takeIf { it.isNotBlank() }
            ?: preferencesRepository.playerPreferences.value.lastWebPlayerUrl
                .takeIf { it.isNotBlank() }
            ?: PlayerPreferences.DEFAULT_WEB_PLAYER_URL

        val safeInitial = if (
            WebAdBlocker.shouldBlock(runCatching { Uri.parse(rawInitial) }.getOrNull(), customBlockedDomains) ||
            WebAdBlocker.looksLikeAdRedirectUrl(rawInitial)
        ) {
            PlayerPreferences.DEFAULT_WEB_PLAYER_URL
        } else {
            rawInitial
        }

        initialSafeUrl = safeInitial
        currentUrl = safeInitial
        WebAdBlocker.getRootDomain(runCatching { Uri.parse(safeInitial).host }.getOrNull())
            ?.let(sessionAllowedRoots::add)
        if (safeInitial != rawInitial) {
            saveLastPage(safeInitial, null)
        }

        @Suppress("DEPRECATION")
        window.statusBarColor = Color.parseColor("#181820")
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.parseColor("#121218")
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        buildUi()
        setContentView(rootContainer)
        configureInsets()
        configureWebView(safeInitial)

        WebAdBlocker.ensureInitialized(this) { _ ->
            runOnUiThread { updateAdBlockBadge() }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleSafeBackPress()
            }
        })
    }

    private fun buildUi() {
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121218"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        // Fixed solid top toolbar — physically above WebView, never hidden or overlapped
        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#181820"))
            setPadding(dp(6), dp(8), dp(6), dp(8))
            elevation = dp(6).toFloat()
        }

        backButton = makeToolbarIconButton("‹", 22f) {
            when {
                webView.canGoBack() -> webView.goBack()
                isAwayFromSafeHome() -> navigateTo(initialSafeUrl)
            }
        }
        toolbar.addView(backButton, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
            marginEnd = dp(4)
        })

        addressInput = EditText(this).apply {
            setText(currentUrl)
            hint = "Search or enter website URL"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#88FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundRect(
                fill = Color.parseColor("#2A2A36"),
                stroke = Color.parseColor("#38FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(17).toFloat(),
            )
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    hideKeyboard()
                    clearFocus()
                    navigateTo(text.toString())
                    true
                } else {
                    false
                }
            }
        }
        toolbar.addView(
            addressInput,
            LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                marginEnd = dp(4)
            },
        )

        bookmarkButton = makeToolbarIconButton("☆", 17f) {
            showSavedSitesDialog()
        }
        toolbar.addView(bookmarkButton, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
            marginEnd = dp(4)
        })

        adBlockBadge = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener {
                isAdBlockEnabled = !isAdBlockEnabled
                updateAdBlockBadge()
            }
            setOnLongClickListener {
                showSavedSitesDialog()
                true
            }
        }
        updateAdBlockBadge()
        toolbar.addView(adBlockBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)).apply {
            marginEnd = dp(4)
        })

        val refreshButton = makeToolbarIconButton("↻", 17f) {
            errorCard.visibility = View.GONE
            webView.reload()
        }
        toolbar.addView(refreshButton, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
            marginEnd = dp(4)
        })

        val closeButton = makeToolbarIconButton("✕", 15f) {
            finish()
        }
        toolbar.addView(closeButton, LinearLayout.LayoutParams(dp(34), dp(34)))

        rootContainer.addView(
            toolbar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Subtle 2dp loading progress bar
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#181820"))
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#7CF2A5"))
        }
        rootContainer.addView(
            progressBar,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(2)),
        )

        // Main web container
        webContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#121218"))
            clipChildren = true
            clipToPadding = true
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#121218"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        webContainer.addView(webView)

        // Centered error fallback (only shown if a main page fails to load)
        errorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(dp(20), dp(18), dp(20), dp(18))
            elevation = dp(8).toFloat()
            background = roundRect(
                fill = Color.parseColor("#E61C1C26"),
                stroke = Color.parseColor("#44FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(18).toFloat(),
            )
        }
        errorTextView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        errorCard.addView(errorTextView)
        val errBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        val retryBtn = makeActionChip("Retry", Color.parseColor("#2AFFFFFF"), Color.WHITE) {
            errorCard.visibility = View.GONE
            webView.reload()
        }
        val homeBtn = makeActionChip("fli.cx", Color.parseColor("#4039D98A"), Color.parseColor("#9DF7BD")) {
            errorCard.visibility = View.GONE
            navigateTo(PlayerPreferences.DEFAULT_WEB_PLAYER_URL)
        }
        errBtns.addView(retryBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
        errBtns.addView(homeBtn)
        errorCard.addView(errBtns)
        webContainer.addView(
            errorCard,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ).apply {
                marginStart = dp(24)
                marginEnd = dp(24)
            },
        )

        // Compact 1DM+-style bottom banner for non-ad new tabs / redirects (non-blocking, has X close button!)
        tabPromptBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(8), dp(8), dp(8))
            elevation = dp(10).toFloat()
            background = roundRect(
                fill = Color.parseColor("#F01E202A"),
                stroke = Color.parseColor("#66FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(16).toFloat(),
            )
        }
        tabPromptText = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        tabPromptBanner.addView(tabPromptText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })
        val openTabBtn = makeActionChip("Open", Color.parseColor("#4D39D98A"), Color.parseColor("#B9FFD0")) {
            val url = pendingTabUrl
            dismissTabBanner()
            if (!url.isNullOrBlank()) {
                WebAdBlocker.getRootDomain(runCatching { Uri.parse(url).host }.getOrNull())
                    ?.let(sessionAllowedRoots::add)
                userInitiatedUrl = url
                webView.loadUrl(url)
            }
        }
        tabPromptBanner.addView(openTabBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(4)
        })
        val dismissBannerBtn = makeToolbarIconButton("✕", 13f) {
            blockedAdsCount++
            updateAdBlockBadge()
            dismissTabBanner()
        }
        tabPromptBanner.addView(dismissBannerBtn, LinearLayout.LayoutParams(dp(30), dp(30)))

        webContainer.addView(
            tabPromptBanner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                marginStart = dp(12)
                marginEnd = dp(12)
                bottomMargin = dp(74)
            },
        )

        // Bottom-right crystal-glass Play pill
        playPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(14), dp(8))
            elevation = dp(10).toFloat()
            setOnClickListener {
                if (detectedStreams.isEmpty()) {
                    Toast.makeText(
                        this@WebPlayerActivity,
                        "Press play on the video first",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    showStreamPickerDialog()
                }
            }
        }
        val playIcon = TextView(this).apply {
            text = "▶"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            background = roundRect(
                fill = Color.parseColor("#33FFFFFF"),
                stroke = Color.parseColor("#88FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(13).toFloat(),
            )
        }
        playPill.addView(playIcon, LinearLayout.LayoutParams(dp(26), dp(26)).apply {
            marginEnd = dp(8)
        })
        val playTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val playTitle = TextView(this).apply {
            text = "Play"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }
        playSubtitleText = TextView(this).apply {
            text = "Waiting..."
            setTextColor(Color.parseColor("#B8FFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        }
        playTextCol.addView(playTitle)
        playTextCol.addView(playSubtitleText)
        playPill.addView(playTextCol)
        updatePlayPill()

        webContainer.addView(
            playPill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ).apply {
                marginEnd = dp(14)
                bottomMargin = dp(16)
            },
        )

        // HTML5 fullscreen video container
        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            elevation = dp(30).toFloat()
        }
        webContainer.addView(
            fullscreenContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        rootContainer.addView(
            webContainer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
    }

    private fun configureInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            toolbar.setPadding(dp(6), sysBars.top + dp(8), dp(6), dp(8))
            rootContainer.setPadding(0, 0, 0, maxOf(sysBars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(rootContainer)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(initialUrl: String) {
        val defaultUa = webView.settings.userAgentString.orEmpty()
        val chromeLikeUa = defaultUa.replace("; wv)", ")").replace("Version/4.0 ", "")
        lastUserAgent = chromeLikeUa

        webView.settings.apply {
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

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(PassiveStreamBridge(), "MyPlayerBridge")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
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
                    if (isAdBlockEnabled) {
                        blockedAdsCount++
                        updateAdBlockBadge()
                    }
                    return false
                }
                val tempWebView = WebView(this@WebPlayerActivity)
                tempWebView.webViewClient = object : WebViewClient() {
                    private var handled = false

                    override fun shouldOverrideUrlLoading(
                        popupView: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString()
                        if (!handled && !url.isNullOrBlank()) {
                            handled = true
                            runOnUiThread { handleCrossSiteNavigation(url, isPopup = true) }
                        }
                        popupView?.post { runCatching { popupView.destroy() } }
                        return true
                    }

                    override fun onPageStarted(popupView: WebView?, url: String?, favicon: Bitmap?) {
                        if (!handled && !url.isNullOrBlank() && url != "about:blank") {
                            handled = true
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

            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (isAdBlockEnabled) {
                    blockedAdsCount++
                    updateAdBlockBadge()
                    result?.cancel()
                    return true
                }
                return super.onJsAlert(view, url, message, result)
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (isAdBlockEnabled) {
                    blockedAdsCount++
                    updateAdBlockBadge()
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
                    updateAdBlockBadge()
                    result?.cancel()
                    return true
                }
                return super.onJsPrompt(view, url, message, defaultValue, result)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || fullscreenContainer.childCount > 0) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenCallback = callback
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                fullscreenContainer.visibility = View.VISIBLE
                toolbar.visibility = View.GONE
            }

            override fun onHideCustomView() {
                fullscreenContainer.removeAllViews()
                fullscreenContainer.visibility = View.GONE
                toolbar.visibility = View.VISIBLE
                fullscreenCallback = null
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val targetUri = request?.url ?: return false
                val scheme = targetUri.scheme?.lowercase() ?: return true
                if (scheme != "http" && scheme != "https") {
                    if (isAdBlockEnabled) {
                        blockedAdsCount++
                        updateAdBlockBadge()
                    }
                    return true
                }
                if (request.isForMainFrame) {
                    return handleCrossSiteNavigation(targetUri.toString(), isPopup = false)
                }
                val currentHost = view?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                if (isAdBlockEnabled && WebAdBlocker.isBlockedPopupHost(targetUri, currentHost, customBlockedDomains, strictPopupTldCheck = false)) {
                    blockedAdsCount++
                    updateAdBlockBadge()
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (isAdBlockEnabled && WebAdBlocker.shouldBlock(uri, customBlockedDomains)) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            blockedAdsCount++
                            updateAdBlockBadge()
                        }
                    }
                    return WebAdBlocker.emptyResponse()
                }
                val urlStr = uri.toString()
                val referer = request.requestHeaders?.get("Referer")
                    ?: request.requestHeaders?.get("referer")
                    ?: currentUrl
                val origin = request.requestHeaders?.get("Origin")
                    ?: request.requestHeaders?.get("origin")
                recordDetectedStream(url = urlStr, referer = referer, originOverride = origin)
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
                        updatePlayPill()
                    }
                    currentUrl = url
                    if (!addressInput.hasFocus()) {
                        addressInput.setText(url)
                    }
                    updateBookmarkIcon()
                    saveLastPage(url, view?.title)
                }
                updateBackButton()
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                errorCard.visibility = View.GONE
                if (!url.isNullOrBlank() && url.startsWith("http")) {
                    if (userInitiatedUrl == url) userInitiatedUrl = null
                    currentUrl = url
                    if (!addressInput.hasFocus()) {
                        addressInput.setText(url)
                    }
                    updateBookmarkIcon()
                }
                updateBackButton()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                updateBackButton()
                updateBookmarkIcon()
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
                    val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Couldn't load this page"
                    errorTextView.text = "$desc\nCheck your internet or try Retry."
                    errorCard.visibility = View.VISIBLE
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this@WebPlayerActivity,
                        "Browser tab crashed — reloading page",
                        Toast.LENGTH_SHORT,
                    ).show()
                    recreate()
                }
                return true
            }
        }

        webView.setDownloadListener { _, _, _, _, _ ->
            Toast.makeText(
                this,
                "Downloads aren't supported here — tap Play to stream",
                Toast.LENGTH_SHORT,
            ).show()
        }

        updateBookmarkIcon()
        updateBackButton()
        webView.loadUrl(initialUrl)
    }

    private fun handleCrossSiteNavigation(targetUrl: String, isPopup: Boolean): Boolean {
        val targetUri = runCatching { Uri.parse(targetUrl) }.getOrNull() ?: return true
        val scheme = targetUri.scheme?.lowercase() ?: return true
        if (scheme != "http" && scheme != "https") {
            if (isAdBlockEnabled) {
                blockedAdsCount++
                updateAdBlockBadge()
            }
            return true
        }
        val host = targetUri.host?.lowercase()?.trimEnd('.').orEmpty()
        val targetRoot = WebAdBlocker.getRootDomain(host)
        val currentHost = runCatching { Uri.parse(currentUrl).host }.getOrNull()

        if (userInitiatedUrl == targetUrl) {
            userInitiatedUrl = null
            return false
        }
        if (isAdBlockEnabled && WebAdBlocker.isBlockedPopupHost(targetUri, currentHost, customBlockedDomains)) {
            blockedAdsCount++
            updateAdBlockBadge()
            showBlockedToast(host)
            return true
        }
        if (!isPopup && targetRoot != null && targetRoot in sessionAllowedRoots) {
            return false
        }
        if (isPopup || WebAdBlocker.isCrossSite(targetUri, currentUrl)) {
            if (isPopup && targetRoot != null && targetRoot in sessionAllowedRoots) {
                userInitiatedUrl = targetUrl
                webView.loadUrl(targetUrl)
                return true
            }
            showTabBanner(targetUrl, host.ifBlank { targetUrl })
            return true
        }
        return false
    }

    private fun showTabBanner(url: String, host: String) {
        pendingTabUrl = url
        tabPromptText.text = "Open $host?"
        tabPromptBanner.visibility = View.VISIBLE
    }

    private fun dismissTabBanner() {
        pendingTabUrl = null
        tabPromptBanner.visibility = View.GONE
    }

    private fun showBlockedToast(host: String) {
        val now = System.currentTimeMillis()
        if (host.isBlank() || now - lastBlockedToastAtMs < 2_000L) return
        lastBlockedToastAtMs = now
        Toast.makeText(this, "Blocked: $host", Toast.LENGTH_SHORT).show()
    }

    private fun handleSafeBackPress() {
        when {
            activeDialog?.isShowing == true -> {
                activeDialog?.dismiss()
                activeDialog = null
            }
            fullscreenContainer.visibility == View.VISIBLE -> {
                fullscreenCallback?.onCustomViewHidden()
                fullscreenContainer.removeAllViews()
                fullscreenContainer.visibility = View.GONE
                toolbar.visibility = View.VISIBLE
                fullscreenCallback = null
            }
            tabPromptBanner.visibility == View.VISIBLE -> {
                blockedAdsCount++
                updateAdBlockBadge()
                dismissTabBanner()
            }
            webView.canGoBack() -> webView.goBack()
            isAwayFromSafeHome() -> navigateTo(initialSafeUrl)
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressAtMs < 2_000L) {
                    finish()
                } else {
                    lastBackPressAtMs = now
                    Toast.makeText(this, "Press Back again to close browser", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun isAwayFromSafeHome(): Boolean =
        initialSafeUrl.isNotBlank() &&
            WebAdBlocker.isCrossSite(runCatching { Uri.parse(currentUrl) }.getOrNull(), initialSafeUrl)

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
        dismissTabBanner()
        errorCard.visibility = View.GONE
        detectedStreams.clear()
        detectedSubtitles.clear()
        selectedDefaultSubUrl = null
        updatePlayPill()
        addressInput.setText(normalized)
        webView.loadUrl(normalized)
    }

    private fun saveLastPage(url: String?, title: String?) {
        val safeUrl = url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
        val uri = runCatching { Uri.parse(safeUrl) }.getOrNull() ?: return
        val root = WebAdBlocker.getRootDomain(uri.host) ?: return
        if (WebAdBlocker.shouldBlock(uri, customBlockedDomains)) return
        if (WebAdBlocker.looksLikeAdRedirectUrl(safeUrl)) return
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
        originOverride: String? = null,
    ) {
        val origin = originOverride?.takeIf { it.startsWith("http") } ?: referer?.let { ref ->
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
            if (isFinishing || isDestroyed) return@runOnUiThread
            synchronized(detectedStreams) {
                if (detectedStreams.none { it.url == candidate.url }) {
                    detectedStreams.add(candidate)
                    detectedStreams.sortByDescending { it.sortScore }
                }
            }
            updatePlayPill()
        }
    }

    private fun recordDetectedSubtitle(url: String, label: String = "", srclang: String = "") {
        val candidate = WebStreamDetector.classifySubtitle(
            url = url,
            rawLabel = label,
            srclang = srclang,
        ) ?: return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            synchronized(detectedSubtitles) {
                val idx = detectedSubtitles.indexOfFirst { it.url == candidate.url }
                if (idx >= 0) {
                    val existing = detectedSubtitles[idx]
                    if (existing.rawLabel.isBlank() && candidate.rawLabel.isNotBlank()) {
                        detectedSubtitles[idx] = candidate
                    }
                } else {
                    detectedSubtitles.add(candidate)
                    detectedSubtitles.sortBy { it.tier.ordinal }
                    if (selectedDefaultSubUrl == null && candidate.tier != SubtitleMatchTier.POSSIBLE_UNLABELED_ENGLISH) {
                        selectedDefaultSubUrl = candidate.url
                    }
                }
            }
            updatePlayPill()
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

        val subsCopy = synchronized(detectedSubtitles) { detectedSubtitles.toList() }
        val playerIntent = Intent(this, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(stream.url)
            putExtra(
                PlayerApi.API_TITLE,
                currentPageTitle.takeIf { it.isNotBlank() } ?: stream.qualityLabel,
            )
            putExtra("headers", headersBundle)
            if (subsCopy.isNotEmpty()) {
                val subUris = ArrayList<Uri>(subsCopy.map { Uri.parse(it.url) })
                val subNames = subsCopy.map { it.displayLabel }.toTypedArray()
                val defaultUrl = selectedDefaultSubUrl ?: subsCopy.first().url
                putParcelableArrayListExtra(PlayerApi.API_SUBS, subUris)
                putExtra(PlayerApi.API_SUBS_NAME, subNames)
                putParcelableArrayListExtra(PlayerApi.API_SUBS_ENABLE, arrayListOf(Uri.parse(defaultUrl)))
            }
        }
        startActivity(playerIntent)
    }

    private fun showStreamPickerDialog() {
        val streams = synchronized(detectedStreams) { detectedStreams.toList() }
        val subs = synchronized(detectedSubtitles) { detectedSubtitles.toList() }
        val (dialog, content) = makeGlassDialog("Select quality")

        if (subs.isNotEmpty()) {
            val subHeader = TextView(this).apply {
                text = "${subs.size} English subtitle(s) ready — tap one as default"
                setTextColor(Color.parseColor("#9DF7BD"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, 0, 0, dp(6))
            }
            content.addView(subHeader)
            subs.forEach { sub ->
                val isSelected = (selectedDefaultSubUrl ?: subs.first().url) == sub.url
                val subRow = TextView(this).apply {
                    text = (if (isSelected) "✓  " else "    ") + sub.displayLabel
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                    background = roundRect(
                        fill = if (isSelected) Color.parseColor("#337CF2A5") else Color.parseColor("#18FFFFFF"),
                        stroke = if (isSelected) Color.parseColor("#AA7CF2A5") else Color.parseColor("#28FFFFFF"),
                        strokeWidthPx = dp(1),
                        radiusPx = dp(12).toFloat(),
                    )
                    setOnClickListener {
                        selectedDefaultSubUrl = sub.url
                        dialog.dismiss()
                        showStreamPickerDialog()
                    }
                }
                content.addView(subRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                })
            }
        } else {
            val noSub = TextView(this).apply {
                text = "No English subtitles detected yet"
                setTextColor(Color.parseColor("#99FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, 0, 0, dp(8))
            }
            content.addView(noSub)
        }

        val streamSpacer = View(this)
        content.addView(streamSpacer, LinearLayout.LayoutParams(1, dp(6)))

        streams.forEach { stream ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = roundRect(
                    fill = Color.parseColor("#26FFFFFF"),
                    stroke = Color.parseColor("#44FFFFFF"),
                    strokeWidthPx = dp(1),
                    radiusPx = dp(14).toFloat(),
                )
                setOnClickListener {
                    dialog.dismiss()
                    launchInPlayer(stream)
                }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = stream.qualityLabel
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
            })
            col.addView(TextView(this).apply {
                text = runCatching { Uri.parse(stream.url).host.orEmpty() }.getOrDefault("")
                setTextColor(Color.parseColor("#99FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "▶"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            })
            content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }

        activeDialog = dialog
        dialog.show()
    }

    private fun showSavedSitesDialog() {
        val (dialog, content) = makeGlassDialog("Saved sites & blocker")

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val isSaved = savedSites.any { it.url == currentUrl }
        val saveBtn = makeActionChip(
            text = if (isSaved) "★ Saved" else "+ Save this page",
            bgColor = if (isSaved) Color.parseColor("#33FFD180") else Color.parseColor("#3839D98A"),
            textColor = if (isSaved) Color.parseColor("#FFD180") else Color.parseColor("#9DF7BD"),
        ) {
            toggleSaveCurrentSite()
            dialog.dismiss()
            showSavedSitesDialog()
        }
        val fliBtn = makeActionChip("fli.cx", Color.parseColor("#24FFFFFF"), Color.WHITE) {
            dialog.dismiss()
            navigateTo(PlayerPreferences.DEFAULT_WEB_PLAYER_URL)
        }
        actionRow.addView(saveBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })
        actionRow.addView(fliBtn)
        content.addView(actionRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        // Community blocklist status + Update button
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            background = roundRect(
                fill = Color.parseColor("#1AFFFFFF"),
                stroke = Color.parseColor("#28FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(12).toFloat(),
            )
        }
        val ruleText = TextView(this).apply {
            val count = WebAdBlocker.loadedDomainCount()
            text = "Blocker: ${"%,d".format(count)} rules (HaGeZi + OISD)"
            setTextColor(Color.parseColor("#9DF7BD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        }
        val updateBtn = makeActionChip("Update", Color.parseColor("#26FFFFFF"), Color.WHITE) {
            Toast.makeText(this, "Updating blocklists...", Toast.LENGTH_SHORT).show()
            WebAdBlocker.ensureInitialized(this, forceRefresh = true) { total ->
                runOnUiThread {
                    Toast.makeText(this, "Updated: ${"%,d".format(total)} rules active", Toast.LENGTH_SHORT).show()
                    ruleText.text = "Blocker: ${"%,d".format(total)} rules (HaGeZi + OISD)"
                }
            }
        }
        filterRow.addView(ruleText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        filterRow.addView(updateBtn)
        content.addView(filterRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        if (savedSites.isEmpty()) {
            content.addView(TextView(this).apply {
                text = "No saved sites yet. Tap \"+ Save this page\" to keep sites for later."
                setTextColor(Color.parseColor("#99FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(4), 0, dp(8))
            })
        } else {
            savedSites.toList().forEach { site ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(8), dp(10))
                    background = roundRect(
                        fill = Color.parseColor("#18FFFFFF"),
                        stroke = Color.parseColor("#24FFFFFF"),
                        strokeWidthPx = dp(1),
                        radiusPx = dp(12).toFloat(),
                    )
                    setOnClickListener {
                        dialog.dismiss()
                        navigateTo(site.url)
                    }
                }
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                col.addView(TextView(this).apply {
                    text = site.title
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                col.addView(TextView(this).apply {
                    text = site.url
                    setTextColor(Color.parseColor("#88FFFFFF"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                val delBtn = makeToolbarIconButton("✕", 13f) {
                    removeSavedSite(site.url)
                    dialog.dismiss()
                    showSavedSitesDialog()
                }
                row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(delBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
                content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        }

        activeDialog = dialog
        dialog.show()
    }

    private fun makeGlassDialog(titleText: String): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setCanceledOnTouchOutside(true)
            setOnDismissListener {
                if (activeDialog === this) activeDialog = null
            }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = roundRect(
                fill = Color.parseColor("#F21A1B24"),
                stroke = Color.parseColor("#55FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(22).toFloat(),
            )
        }

        // Always has a crystal-clear X close button!
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val title = TextView(this).apply {
            text = titleText
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val closeBtn = makeToolbarIconButton("✕", 15f) {
            dialog.dismiss()
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(32), dp(32)))
        card.addView(header)

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(body)
        card.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(card)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        return dialog to body
    }

    private fun makeToolbarIconButton(symbol: String, sizeSp: Float, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = symbol
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            gravity = Gravity.CENTER
            background = roundRect(
                fill = Color.parseColor("#2AFFFFFF"),
                stroke = Color.parseColor("#44FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(17).toFloat(),
            )
            setOnClickListener { onClick() }
        }

    private fun makeActionChip(text: String, bgColor: Int, textColor: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundRect(
                fill = bgColor,
                stroke = Color.parseColor("#44FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(12).toFloat(),
            )
            setOnClickListener { onClick() }
        }

    private fun roundRect(fill: Int, stroke: Int, strokeWidthPx: Int, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            setStroke(strokeWidthPx, stroke)
        }

    private fun updateAdBlockBadge() {
        if (isAdBlockEnabled) {
            adBlockBadge.text = "🛡 $blockedAdsCount"
            adBlockBadge.setTextColor(Color.parseColor("#7CF2A5"))
            adBlockBadge.background = roundRect(
                fill = Color.parseColor("#2639D98A"),
                stroke = Color.parseColor("#887CF2A5"),
                strokeWidthPx = dp(1),
                radiusPx = dp(17).toFloat(),
            )
        } else {
            adBlockBadge.text = "OFF"
            adBlockBadge.setTextColor(Color.parseColor("#99FFFFFF"))
            adBlockBadge.background = roundRect(
                fill = Color.parseColor("#18FFFFFF"),
                stroke = Color.parseColor("#33FFFFFF"),
                strokeWidthPx = dp(1),
                radiusPx = dp(17).toFloat(),
            )
        }
    }

    private fun updatePlayPill() {
        val streamCount = detectedStreams.size
        val subCount = detectedSubtitles.size
        playSubtitleText.text = when {
            streamCount == 0 -> "Waiting..."
            subCount > 0 -> "${streamCount}Q · ${subCount} EN"
            else -> "${streamCount}Q"
        }
        playSubtitleText.setTextColor(
            if (streamCount > 0) Color.parseColor("#9DF7BD") else Color.parseColor("#99FFFFFF"),
        )
        playPill.background = roundRect(
            fill = if (streamCount > 0) Color.parseColor("#CC1B2B24") else Color.parseColor("#B31A1B24"),
            stroke = if (streamCount > 0) Color.parseColor("#BB7CF2A5") else Color.parseColor("#66FFFFFF"),
            strokeWidthPx = dp(1),
            radiusPx = dp(26).toFloat(),
        )
    }

    private fun updateBackButton() {
        val enabled = webView.canGoBack() || isAwayFromSafeHome()
        backButton.alpha = if (enabled) 1f else 0.4f
    }

    private fun updateBookmarkIcon() {
        val isSaved = savedSites.any { it.url == currentUrl }
        bookmarkButton.text = if (isSaved) "★" else "☆"
        bookmarkButton.setTextColor(if (isSaved) Color.parseColor("#FFD180") else Color.WHITE)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(addressInput.windowToken, 0)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

    private fun loadCustomBlockedDomains() {
        val prefs = getSharedPreferences(ADBLOCK_PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getStringSet(ADBLOCK_CUSTOM_DOMAINS_KEY, emptySet()).orEmpty()
        customBlockedDomains.clear()
        customBlockedDomains.addAll(saved)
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
            arr.put(JSONObject().put("title", site.title).put("url", site.url))
        }
        getSharedPreferences(BOOKMARKS_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(BOOKMARKS_LIST_KEY, arr.toString())
            .apply()
    }

    private fun toggleSaveCurrentSite() {
        val url = currentUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
        val existing = savedSites.indexOfFirst { it.url == url }
        if (existing >= 0) {
            savedSites.removeAt(existing)
            persistSavedSites()
            updateBookmarkIcon()
            return
        }
        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault(url)
        val title = currentPageTitle.takeIf { it.isNotBlank() } ?: host
        savedSites.add(0, SavedWebSite(title = title, url = url))
        persistSavedSites()
        updateBookmarkIcon()
        Toast.makeText(this, "Saved for later", Toast.LENGTH_SHORT).show()
    }

    private fun removeSavedSite(url: String) {
        savedSites.removeAll { it.url == url }
        persistSavedSites()
        updateBookmarkIcon()
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private inner class PassiveStreamBridge {
        @JavascriptInterface
        fun onStream(url: String?, qualityHint: String?) {
            if (url.isNullOrBlank()) return
            recordDetectedStream(url = url, qualityHint = qualityHint.orEmpty(), referer = currentUrl)
        }

        @JavascriptInterface
        fun onMasterPlaylist(masterUrl: String?, manifestText: String?) {
            if (masterUrl.isNullOrBlank() || manifestText.isNullOrBlank()) return
            val pageRef = currentUrl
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
                if (isFinishing || isDestroyed) return@runOnUiThread
                synchronized(detectedStreams) {
                    variants.forEach { candidate ->
                        if (detectedStreams.none { it.url == candidate.url }) {
                            detectedStreams.add(candidate)
                        }
                    }
                    detectedStreams.sortByDescending { it.sortScore }
                }
                updatePlayPill()
            }
        }

        @JavascriptInterface
        fun onSubtitle(url: String?, label: String?, srclang: String?) {
            if (url.isNullOrBlank()) return
            recordDetectedSubtitle(url = url, label = label.orEmpty(), srclang = srclang.orEmpty())
        }

        @JavascriptInterface
        fun onNewWindowRequest(url: String?) {
            if (url.isNullOrBlank()) return
            runOnUiThread { handleCrossSiteNavigation(url, isPopup = true) }
        }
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
                        } else if (full.indexOf('.mpd') !== -1 || full.indexOf('.mp4') !== -1) {
                            window.MyPlayerBridge.onStream(full, '');
                        } else if (full.indexOf('.vtt') !== -1 || full.indexOf('.webvtt') !== -1 || full.indexOf('.srt') !== -1 || full.indexOf('.ass') !== -1 || full.indexOf('.ssa') !== -1) {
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
                    } else if (u.indexOf('.mpd') !== -1 || u.indexOf('.mp4') !== -1) {
                        window.MyPlayerBridge.onStream(u, '');
                    } else if (u.indexOf('.vtt') !== -1 || u.indexOf('.webvtt') !== -1 || u.indexOf('.srt') !== -1 || u.indexOf('.ass') !== -1 || u.indexOf('.ssa') !== -1) {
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
