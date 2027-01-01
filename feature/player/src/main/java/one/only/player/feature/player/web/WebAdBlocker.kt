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
        "web3shuld.blog",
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
        "/sweepstakes",
        "/claim-prize",
        "/lucky-winner",
        "/verify-phone",
        "/enter-number",
        "/captcha-verify",
        "/human-verify",
        "/go.php?",
        "/out.php?",
        "/click.php?",
        "/redirect.php?",
    )

    private val suspiciousRedirectTlds = setOf(
        ".xyz", ".click", ".cfd", ".rest", ".hair", ".quest",
        ".top", ".vip", ".icu", ".buzz", ".bid", ".gq", ".tk",
        ".ml", ".cf", ".ga", ".loan", ".win", ".monster",
        ".boats", ".sbs", ".shop", ".cam", ".cyou", ".lat",
        ".bond", ".beauty",
    )

    private val multiPartTlds = setOf(
        "co.uk", "org.uk", "ac.uk", "com.au", "net.au",
        "com.br", "com.mx", "co.jp", "co.in", "co.nz",
        "com.tr", "co.za", "com.sg", "com.ph", "com.ar",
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

    fun shouldBlock(uri: Uri?, customBlockedDomains: Set<String> = emptySet()): Boolean {
        val target = uri ?: return false
        val scheme = target.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = target.host?.lowercase()?.trimEnd('.') ?: return false
        val urlLower = target.toString().lowercase()
        val qIdx = urlLower.indexOf('?')
        val pathPart = if (qIdx >= 0) urlLower.substring(0, qIdx) else urlLower

        val isMediaFile = mediaSafeExtensions.any { pathPart.endsWith(it) }

        if (isBlockedHost(host) || isInDomainSet(host, customBlockedDomains)) return true
        if (isMediaFile) return false
        if (blockedPathPatterns.any { urlLower.contains(it) }) return true
        return false
    }

    fun isBlockedPopupHost(
        targetUri: Uri?,
        currentHost: String?,
        customBlockedDomains: Set<String> = emptySet(),
    ): Boolean {
        val target = targetUri ?: return true
        val scheme = target.scheme?.lowercase() ?: return true
        if (scheme != "http" && scheme != "https") return true
        if (shouldBlock(target, customBlockedDomains)) return true
        val host = target.host?.lowercase()?.trimEnd('.') ?: return true
        val targetRoot = getRootDomain(host)
        val currentRoot = getRootDomain(currentHost)
        if (currentRoot != null && targetRoot != null && targetRoot != currentRoot) {
            if (suspiciousRedirectTlds.any { host.endsWith(it) } || looksLikeAdRedirectUrl(target.toString())) {
                return true
            }
        }
        return false
    }

    fun isCrossSite(targetUri: Uri?, currentUrl: String?): Boolean {
        val targetHost = targetUri?.host?.lowercase()?.trimEnd('.') ?: return false
        val currentHost = currentUrl?.let { runCatching { Uri.parse(it).host }.getOrNull() }
            ?.lowercase()?.trimEnd('.') ?: return false
        val targetRoot = getRootDomain(targetHost) ?: return false
        val currentRoot = getRootDomain(currentHost) ?: return false
        return targetRoot != currentRoot
    }

    fun looksLikeAdRedirectUrl(rawUrl: String?): Boolean {
        val url = rawUrl?.lowercase() ?: return false
        return url.contains("click_id=") ||
            url.contains("clickid=") ||
            url.contains("zoneid=") ||
            url.contains("bannerid=") ||
            url.contains("subid=") ||
            url.contains("index.php?key=") ||
            url.contains("popunder") ||
            url.contains("/trk?")
    }

    fun getRootDomain(rawHost: String?): String? {
        val host = rawHost?.lowercase()?.trimEnd('.')?.takeIf { it.isNotBlank() } ?: return null
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in multiPartTlds && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun emptyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        ByteArrayInputStream(ByteArray(0)),
    )

    private fun isBlockedHost(host: String): Boolean = isInDomainSet(host, blockedDomains)

    private fun isInDomainSet(host: String, domains: Set<String>): Boolean {
        if (domains.isEmpty()) return false
        var candidate = host
        while (candidate.contains('.')) {
            if (candidate in domains) return true
            val dot = candidate.indexOf('.')
            if (dot < 0 || dot + 1 >= candidate.length) break
            candidate = candidate.substring(dot + 1)
        }
        return false
    }
}
