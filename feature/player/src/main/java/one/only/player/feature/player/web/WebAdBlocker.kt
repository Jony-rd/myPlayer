package one.only.player.feature.player.web

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Lightweight, zero-bloat O(1) domain + pattern ad, tracker, and popup-redirect blocker
 * inspired by OISD / EasyList / AdGuard mobile rules. Runs inside shouldInterceptRequest
 * and shouldOverrideUrlLoading with microsecond overhead.
 */
internal object WebAdBlocker {
    private val blockedDomains: Set<String> = hashSetOf(
        // Major ad networks & tracking
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagmanager.com",
        "googletagservices.com",
        "google-analytics.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "criteo.com",
        "criteo.net",
        "casalemedia.com",
        "smartadserver.com",
        "adform.net",
        "amazon-adsystem.com",
        "scorecardresearch.com",
        "quantserve.com",
        "outbrain.com",
        "taboola.com",
        "mgid.com",
        "revcontent.com",
        "zedo.com",
        "moatads.com",
        "adsafeprotected.com",
        "adroll.com",
        "facebook.net",
        "hotjar.com",
        "clarity.ms",
        // Streaming-site popup, popunder & redirect networks
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "monetag.com",
        "adsterra.com",
        "highperformanceformat.com",
        "effectivegatecpm.com",
        "profitabledisplaynetwork.com",
        "topcreativeformat.com",
        "exoclick.com",
        "exosrv.com",
        "realsrv.com",
        "juicyads.com",
        "trafficjunky.com",
        "trafficjunky.net",
        "trafficfactory.biz",
        "clickadu.com",
        "onclickmax.com",
        "onclickalgo.com",
        "onclickperformance.com",
        "hilltopads.net",
        "a-ads.com",
        "ad-maven.com",
        "admaven.com",
        "adscore.com",
        "pushame.com",
        "pushwoosh.com",
        "pushnotifications.top",
        "notifpush.com",
        "alwingulla.com",
        "grookilteepsou.net",
        "nap5k.com",
        "whos.amung.us",
        "histats.com",
        "acint.net",
        "syndication.realsrv.com",
        "creative.xlviiirdr.com",
        "go.xlviiirdr.com",
        "s.pemsrv.com",
        "dolohen.com",
        "bidgear.com",
        "adspyglass.com",
        "clksite.com",
        "shorte.st",
        "adf.ly",
        "bc.vc",
        "linkvertise.com",
        "coinhive.com",
        "coin-hive.com",
        "jsecoin.com",
        "minero.cc",
        "cryptoloot.pro",
        "2mdn.net",
        "imasdk.googleapis.com",
        "serving-sys.com",
        "yieldmo.com",
        "media.net",
        "sharethrough.com",
        "indexww.com",
        "bidswitch.net",
        "teads.tv",
        "advertising.com",
        "adcolony.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "ironsrc.com",
        "chartboost.com",
        "branch.io",
        "appsflyer.com",
        "adjust.com",
        "amplitude.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "sentry.io",
        "bugsnag.com",
        "yandex.ru",
        "mc.yandex.ru",
        "an.yandex.ru",
    )

    private val blockedPathPatterns = listOf(
        "/popunder",
        "/popup.js",
        "/pop.js",
        "/ads.js",
        "/adserver",
        "/pagead/",
        "/vast.xml",
        "/vmap.xml",
        "/doubleclick",
        "/prebid",
        "ad_block",
        "banner_ad",
    )

    private val mediaSafeExtensions = listOf(
        ".m3u8",
        ".mpd",
        ".mp4",
        ".mkv",
        ".webm",
        ".vtt",
        ".srt",
        ".ts",
        ".m4s",
    )

    fun shouldBlock(uri: Uri?): Boolean {
        val target = uri ?: return false
        val scheme = target.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = target.host?.lowercase()?.trimEnd('.') ?: return false
        val urlLower = target.toString().lowercase()

        val isMediaFile = mediaSafeExtensions.any { ext ->
            val qIdx = urlLower.indexOf('?')
            val pathPart = if (qIdx >= 0) urlLower.substring(0, qIdx) else urlLower
            pathPart.endsWith(ext)
        }

        if (isBlockedHost(host)) return true
        if (isMediaFile) return false
        if (blockedPathPatterns.any { urlLower.contains(it) }) return true
        return false
    }

    fun isBlockedPopupHost(targetUri: Uri?, currentHost: String?): Boolean {
        val target = targetUri ?: return true
        val scheme = target.scheme?.lowercase() ?: return true
        if (scheme != "http" && scheme != "https") return true
        if (shouldBlock(target)) return true
        val host = target.host?.lowercase() ?: return true
        if (currentHost != null && host != currentHost.lowercase()) {
            if (host.endsWith(".xyz") || host.endsWith(".click") || host.endsWith(".cfd") ||
                host.endsWith(".rest") || host.endsWith(".hair") || host.endsWith(".quest")
            ) {
                return true
            }
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        ByteArrayInputStream(ByteArray(0)),
    )

    private fun isBlockedHost(host: String): Boolean {
        var candidate = host
        while (candidate.contains('.')) {
            if (candidate in blockedDomains) return true
            val dot = candidate.indexOf('.')
            if (dot < 0 || dot + 1 >= candidate.length) break
            candidate = candidate.substring(dot + 1)
        }
        return false
    }
}
