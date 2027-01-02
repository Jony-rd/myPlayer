package one.only.player.feature.player.web

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fast O(1) community ad, pop-up, tracker, and scam blocker powered by:
 * - HaGeZi Pop-Up Ads (stops streaming-site pop-ups & redirects)
 * - HaGeZi Fake / Scams (stops phishing, traps, and fake sites)
 * - HaGeZi Multi LIGHT (zero-breakage ads & trackers)
 * - OISD Small ("Block. Don't break.")
 *
 * Downloads once every 3 days into app storage (~2.5 MB), loads into memory in <100 ms,
 * and falls back cleanly to a built-in instant list while offline or on first launch.
 */
internal object WebAdBlocker {
    private const val CACHE_FILE_NAME = "web_adblock_domains.txt"
    private const val REFRESH_INTERVAL_MS = 3L * 24L * 60L * 60L * 1000L

    private val COMMUNITY_LIST_URLS = listOf(
        "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/popupads-onlydomains.txt",
        "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/fake-onlydomains.txt",
        "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt",
        "https://small.oisd.nl/domainswild",
    )

    // Domains that should never be falsely blocked by generic rules
    private val safeAllowDomains: Set<String> = hashSetOf(
        "fli.cx",
        "glowcrate.top",
        "jadewhisk.top",
        "markshopy.top",
        "lumenpod.top",
        "corkfalcon.top",
        "cinesrc.st",
        "ani.pm",
        "youtube-nocookie.com",
        "image.tmdb.org",
        "metahub.space",
        "anilist.co",
        "m.media-amazon.com",
        "google.com",
        "gstatic.com",
        "googleapis.com",
        "cloudflare.com",
    )

    // Instant built-in list active from millisecond zero before community lists finish caching
    private val builtInBlockedDomains: Set<String> = hashSetOf(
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
        "hotjar.com",
        "clarity.ms",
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
        ".click", ".rest", ".hair", ".quest", ".buzz", ".bid",
        ".gq", ".tk", ".ml", ".cf", ".ga", ".loan", ".win",
        ".monster", ".boats", ".cyou", ".bond", ".beauty",
    )

    private val multiPartTlds = setOf(
        "co.uk", "org.uk", "ac.uk", "com.au", "net.au",
        "com.br", "com.mx", "co.jp", "co.in", "co.nz",
        "com.tr", "co.za", "com.sg", "com.ph", "com.ar",
    )

    private val mediaSafeExtensions = listOf(
        ".m3u8", ".mpd", ".mp4", ".mkv", ".webm", ".vtt", ".srt", ".ts", ".m4s",
    )

    @Volatile
    private var communityDomains: Set<String> = emptySet()

    private val isLoadedFromDisk = AtomicBoolean(false)
    private val isUpdating = AtomicBoolean(false)
    private val hostDecisionCache = ConcurrentHashMap<String, Boolean>()

    fun loadedDomainCount(): Int = builtInBlockedDomains.size + communityDomains.size

    /** Loads cached community domains instantly on a background thread and refreshes if >3 days old. */
    fun ensureInitialized(
        context: Context,
        forceRefresh: Boolean = false,
        onUpdated: ((Int) -> Unit)? = null,
    ) {
        val appContext = context.applicationContext
        val cacheFile = File(appContext.filesDir, CACHE_FILE_NAME)

        if (!isLoadedFromDisk.getAndSet(true) && cacheFile.exists()) {
            Thread {
                val loaded = readCacheFile(cacheFile)
                if (loaded.isNotEmpty()) {
                    communityDomains = loaded
                    hostDecisionCache.clear()
                    onUpdated?.invoke(loadedDomainCount())
                }
                val isStale = System.currentTimeMillis() - cacheFile.lastModified() > REFRESH_INTERVAL_MS
                if (forceRefresh || isStale || loaded.isEmpty()) {
                    refreshFromNetwork(cacheFile, onUpdated)
                }
            }.start()
            return
        }

        val isStale = !cacheFile.exists() ||
            System.currentTimeMillis() - cacheFile.lastModified() > REFRESH_INTERVAL_MS
        if (forceRefresh || isStale) {
            Thread { refreshFromNetwork(cacheFile, onUpdated) }.start()
        } else {
            onUpdated?.invoke(loadedDomainCount())
        }
    }

    private fun readCacheFile(file: File): Set<String> = runCatching {
        val set = HashSet<String>(180_000)
        file.bufferedReader().useLines { lines ->
            lines.forEach { raw ->
                val d = raw.trim()
                if (d.isNotEmpty()) set.add(d)
            }
        }
        set
    }.getOrDefault(emptySet())

    private fun refreshFromNetwork(cacheFile: File, onUpdated: ((Int) -> Unit)?) {
        if (!isUpdating.compareAndSet(false, true)) return
        try {
            val merged = HashSet<String>(200_000)
            for (listUrl in COMMUNITY_LIST_URLS) {
                runCatching {
                    val conn = (URL(listUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 20_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.bufferedReader().useLines { lines ->
                                lines.forEach { raw ->
                                    val line = raw.trim()
                                    if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) return@forEach
                                    val domain = line
                                        .removePrefix("*.")
                                        .removePrefix("||")
                                        .substringBefore('^')
                                        .lowercase()
                                        .trimEnd('.')
                                    if (domain.contains('.') && !domain.contains(' ') && !domain.contains('/')) {
                                        if (domain !in safeAllowDomains) {
                                            merged.add(domain)
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            }
            if (merged.size > 1_000) {
                val tempFile = File(cacheFile.parentFile, "${CACHE_FILE_NAME}.tmp")
                tempFile.bufferedWriter().use { writer ->
                    for (d in merged) {
                        writer.write(d)
                        writer.newLine()
                    }
                }
                tempFile.renameTo(cacheFile)
                communityDomains = merged
                hostDecisionCache.clear()
                onUpdated?.invoke(loadedDomainCount())
            }
        } finally {
            isUpdating.set(false)
        }
    }

    fun shouldBlock(uri: Uri?, customBlockedDomains: Set<String> = emptySet()): Boolean {
        val target = uri ?: return false
        val scheme = target.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = target.host?.lowercase()?.trimEnd('.') ?: return false
        val urlLower = target.toString().lowercase()
        val qIdx = urlLower.indexOf('?')
        val pathPart = if (qIdx >= 0) urlLower.substring(0, qIdx) else urlLower

        val isMediaFile = mediaSafeExtensions.any { pathPart.endsWith(it) }
        val isAllowlisted = isInDomainSet(host, safeAllowDomains)

        if (customBlockedDomains.isNotEmpty() && isInDomainSet(host, customBlockedDomains)) return true
        if (!isAllowlisted && isBlockedHostCached(host)) return true
        if (isMediaFile) return false
        if (blockedPathPatterns.any { urlLower.contains(it) }) return true
        return false
    }

    fun isBlockedPopupHost(
        targetUri: Uri?,
        currentHost: String?,
        customBlockedDomains: Set<String> = emptySet(),
        strictPopupTldCheck: Boolean = true,
    ): Boolean {
        val target = targetUri ?: return true
        val scheme = target.scheme?.lowercase() ?: return true
        if (scheme != "http" && scheme != "https") return true
        if (shouldBlock(target, customBlockedDomains)) return true
        val host = target.host?.lowercase()?.trimEnd('.') ?: return true
        val targetRoot = getRootDomain(host)
        val currentRoot = getRootDomain(currentHost)
        if (currentRoot != null && targetRoot != null && targetRoot != currentRoot) {
            if (isInDomainSet(host, safeAllowDomains)) return false
            if (looksLikeAdRedirectUrl(target.toString())) return true
            if (strictPopupTldCheck && suspiciousRedirectTlds.any { host.endsWith(it) }) return true
        }
        return false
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
            url.contains("/trk?") ||
            url.contains("utm_campaign=pop")
    }

    fun isCrossSite(targetUri: Uri?, currentUrl: String?): Boolean {
        val targetHost = targetUri?.host?.lowercase()?.trimEnd('.') ?: return false
        val currentHost = currentUrl?.let { runCatching { Uri.parse(it).host }.getOrNull() }
            ?.lowercase()?.trimEnd('.') ?: return false
        val targetRoot = getRootDomain(targetHost) ?: return false
        val currentRoot = getRootDomain(currentHost) ?: return false
        return targetRoot != currentRoot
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

    private fun isBlockedHostCached(host: String): Boolean {
        hostDecisionCache[host]?.let { return it }
        val blocked = isInDomainSet(host, builtInBlockedDomains) ||
            (communityDomains.isNotEmpty() && isInDomainSet(host, communityDomains))
        if (hostDecisionCache.size > 4_000) hostDecisionCache.clear()
        hostDecisionCache[host] = blocked
        return blocked
    }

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
