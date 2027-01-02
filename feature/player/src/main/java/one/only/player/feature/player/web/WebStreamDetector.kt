package one.only.player.feature.player.web

import android.net.Uri

internal data class DetectedWebStream(
    val url: String,
    val qualityLabel: String,
    val width: Int = 0,
    val height: Int = 0,
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val isMasterPlaylist: Boolean = false,
    val referer: String? = null,
    val origin: String? = null,
) {
    val sortScore: Int
        get() = when {
            width > 0 || height > 0 -> maxOf(width, height * 16 / 9)
            isMasterPlaylist -> 10_000
            isHls || isDash -> 500
            else -> 100
        }
}

internal enum class SubtitleMatchTier {
    EXPLICIT_ENGLISH,
    ENGLISH_CC_SDH,
    POSSIBLE_UNLABELED_ENGLISH,
}

internal data class DetectedWebSubtitle(
    val url: String,
    val displayLabel: String,
    val rawLabel: String = "",
    val srclang: String = "",
    val tier: SubtitleMatchTier,
)

/**
 * Passively classifies detected video streams and subtitle files from real browser traffic
 * (ZERO extra requests to websites). Uses a careful English subtitle safety net so NO English
 * or English CC/SDH subtitle track can ever accidentally disappear even if unlabeled.
 */
internal object WebStreamDetector {
    private val RESOLUTION_REGEX = Regex("""(\d{3,4})\s*[xX×]\s*(\d{3,4})""")
    private val P_QUALITY_REGEX = Regex("""(?:^|[/_.\-])(2160|1440|1080|720|540|480|360)p(?:$|[/_.\-])""", RegexOption.IGNORE_CASE)
    private val FOUR_K_REGEX = Regex("""(?:^|[/_.\-])(4k|uhd)(?:$|[/_.\-])""", RegexOption.IGNORE_CASE)
    private val SAMPLE_IGNORE_REGEX = Regex("""/sample\.(mp4|m3u8|webm|vtt|srt)|/media/sample\.""", RegexOption.IGNORE_CASE)
    private val SEGMENT_NOISE_REGEX = Regex("""(seg[-_]?\d+|chunk[-_]?\d+|fragment[-_]?\d+|init\.mp4)""", RegexOption.IGNORE_CASE)

    private val EXPLICIT_ENGLISH_CODES = setOf(
        "en", "eng", "en-us", "en-gb", "en-uk", "en-ca", "en-au", "en-in", "en-ie", "en-nz", "en-za",
        "en_us", "en_gb", "en_uk", "en_ca", "en_au", "english",
    )

    private val NON_ENGLISH_CODES = setOf(
        "ar", "ara", "arabic",
        "az", "aze", "azerbaijani",
        "be", "bel", "belarusian",
        "bg", "bul", "bulgarian",
        "bn", "ben", "bengali",
        "bs", "bos", "bosnian",
        "ca", "cat", "catalan",
        "cs", "ces", "cze", "czech",
        "cy", "cym", "welsh",
        "da", "dan", "danish",
        "de", "deu", "ger", "german",
        "el", "ell", "gre", "greek",
        "es", "spa", "spanish", "espanol", "es-419", "es-es", "es-mx", "es_419", "es_es", "es_mx", "latam",
        "et", "est", "estonian",
        "eu", "eus", "baq", "basque",
        "fa", "fas", "per", "persian", "farsi",
        "fi", "fin", "finnish",
        "fil", "tl", "tgl", "tagalog", "filipino",
        "fr", "fra", "fre", "french", "francais", "fr-fr", "fr-ca", "fr_fr", "fr_ca",
        "ga", "gle", "irish",
        "gl", "glg", "galician",
        "he", "heb", "iw", "hebrew",
        "hi", "hin", "hindi",
        "hr", "hrv", "croatian",
        "hu", "hun", "hungarian",
        "hy", "hye", "arm", "armenian",
        "id", "ind", "indonesian",
        "is", "isl", "ice", "icelandic",
        "it", "ita", "italian", "italiano",
        "ja", "jp", "jpn", "japanese",
        "ka", "kat", "geo", "georgian",
        "kk", "kaz", "kazakh",
        "km", "khm", "khmer",
        "ko", "kor", "korean",
        "lo", "lao",
        "lt", "lit", "lithuanian",
        "lv", "lav", "latvian",
        "mk", "mkd", "mac", "macedonian",
        "ml", "mal", "malayalam",
        "mn", "mon", "mongolian",
        "ms", "msa", "may", "malay",
        "my", "mya", "bur", "burmese",
        "nb", "nn", "no", "nor", "norwegian",
        "ne", "nep", "nepali",
        "nl", "nld", "dut", "dutch",
        "pl", "pol", "polish",
        "pt", "por", "portuguese", "pt-br", "pt-pt", "pt_br", "pt_pt", "brazilian", "portugues",
        "ro", "ron", "rum", "romanian",
        "ru", "rus", "russian",
        "si", "sin", "sinhala",
        "sk", "slk", "slo", "slovak",
        "sl", "slv", "slovenian",
        "sq", "sqi", "alb", "albanian",
        "sr", "srp", "serbian",
        "sv", "swe", "swedish",
        "sw", "swa", "swahili",
        "ta", "tam", "tamil",
        "te", "tel", "telugu",
        "th", "tha", "thai",
        "tr", "tur", "turkish",
        "uk", "ukr", "ukrainian",
        "ur", "urd", "urdu",
        "uz", "uzb", "uzbek",
        "vi", "vie", "vietnamese",
        "zh", "zho", "chi", "cmn", "chinese", "mandarin", "cantonese",
        "zh-cn", "zh-tw", "zh-hk", "zh-hans", "zh-hant", "zh_cn", "zh_tw", "zh_hk",
        "zh-sg", "chs", "cht", "simplified", "traditional",
    )

    private val CC_SDH_REGEX = Regex("""(?:^|[\s._\-\(\[])(cc|sdh|closed[\s_-]?captions?|hearing[\s_-]?impaired|hi)(?:$|[\s._\-\)\]])""", RegexOption.IGNORE_CASE)
    private val ENGLISH_TOKEN_REGEX = Regex("""(?:^|[/_.\-\s\(\[])(en|eng|english|en[-_](?:us|gb|uk|ca|au|in|ie|nz|za)|american|british)(?:$|[/_.\-\s\)\]])""", RegexOption.IGNORE_CASE)
    private val LANG_WORD_TOKEN_REGEX = Regex("""(?:^|[\s._\-/\(\[])([a-z]{2,12}(?:[-_][a-z0-9]{2,4})?)(?:$|[\s._\-/\)\]])""", RegexOption.IGNORE_CASE)

    fun isSampleOrJunk(url: String): Boolean {
        if (url.isBlank()) return true
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return true
        if (SAMPLE_IGNORE_REGEX.containsMatchIn(lower)) return true
        return false
    }

    fun classifyStream(
        url: String,
        qualityHint: String = "",
        referer: String? = null,
        origin: String? = null,
    ): DetectedWebStream? {
        if (isSampleOrJunk(url)) return null
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val isHls = path.endsWith(".m3u8") || url.lowercase().contains(".m3u8")
        val isDash = path.endsWith(".mpd") || url.lowercase().contains(".mpd")
        val isDirectVideo = path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".webm")
        if (!isHls && !isDash && !isDirectVideo) return null

        val fileName = path.substringAfterLast('/')
        if (isDirectVideo && SEGMENT_NOISE_REGEX.containsMatchIn(fileName)) return null

        val searchText = "$qualityHint $url"
        val resMatch = RESOLUTION_REGEX.find(searchText)
        val width = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        val pMatch = P_QUALITY_REGEX.find(searchText)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val isMaster = isHls && (
            path.contains("master") ||
                path.contains("index.m3u8") ||
                path.contains("playlist.m3u8") ||
                qualityHint.contains("master", ignoreCase = true)
            ) && width == 0 && height == 0 && pMatch == null

        val qualityLabel = when {
            width > 0 && height > 0 -> {
                val tier = when {
                    width >= 3200 || height >= 1800 -> "4K"
                    width >= 2000 || height >= 1000 -> "1080p"
                    width >= 1200 || height >= 680 -> "720p"
                    width >= 800 || height >= 450 -> "480p"
                    else -> "${height}p"
                }
                "$tier ($width×$height)"
            }
            pMatch != null -> "${pMatch}p"
            FOUR_K_REGEX.containsMatchIn(searchText) -> "4K"
            qualityHint.isNotBlank() -> qualityHint.trim()
            isMaster -> "Auto (Master stream)"
            isHls -> "HLS Stream"
            isDash -> "DASH Stream"
            else -> "Video Stream"
        }

        return DetectedWebStream(
            url = url,
            qualityLabel = qualityLabel,
            width = width,
            height = height.takeIf { it > 0 } ?: (pMatch ?: 0),
            isHls = isHls,
            isDash = isDash,
            isMasterPlaylist = isMaster,
            referer = referer,
            origin = origin,
        )
    }

    fun parseHlsMasterVariants(
        masterUrl: String,
        manifestText: String,
        referer: String?,
        origin: String?,
    ): List<DetectedWebStream> {
        if (!manifestText.contains("#EXT-X-STREAM-INF")) return emptyList()
        val baseUri = runCatching { Uri.parse(masterUrl) }.getOrNull() ?: return emptyList()
        val lines = manifestText.lineSequence().map { it.trim() }.toList()
        val out = mutableListOf<DetectedWebStream>()
        var pendingInf: String? = null
        for (line in lines) {
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                pendingInf = line
            } else if (!line.startsWith("#") && pendingInf != null) {
                val resolved = resolveRelativeUrl(baseUri, line)
                val res = RESOLUTION_REGEX.find(pendingInf)?.value.orEmpty()
                classifyStream(
                    url = resolved,
                    qualityHint = res,
                    referer = referer,
                    origin = origin,
                )?.let(out::add)
                pendingInf = null
            }
        }
        return out
    }

    fun classifySubtitle(
        url: String,
        rawLabel: String = "",
        srclang: String = "",
    ): DetectedWebSubtitle? {
        if (isSampleOrJunk(url)) return null
        val path = url.substringBefore('?').substringBefore('#')
        val lowerPath = path.lowercase()
        val isSubFile = lowerPath.endsWith(".vtt") ||
            lowerPath.endsWith(".webvtt") ||
            lowerPath.endsWith(".srt") ||
            lowerPath.endsWith(".ass") ||
            lowerPath.endsWith(".ssa")
        if (!isSubFile) return null

        val normLang = srclang.trim().lowercase().replace('_', '-')
        val normLabel = rawLabel.trim().lowercase()
        val fileName = lowerPath.substringAfterLast('/')
        val baseName = fileName.substringBeforeLast('.')

        val isSdhOrCc = CC_SDH_REGEX.containsMatchIn(normLabel) ||
            CC_SDH_REGEX.containsMatchIn(baseName) ||
            normLabel.contains("sdh") ||
            normLabel.contains("hearing")

        val isExplicitEnglishLang = normLang in EXPLICIT_ENGLISH_CODES || normLang.startsWith("en-")
        val isExplicitEnglishLabel = ENGLISH_TOKEN_REGEX.containsMatchIn(normLabel)
        val isExplicitEnglishPath = ENGLISH_TOKEN_REGEX.containsMatchIn(baseName) ||
            baseName == "en" || baseName == "eng" ||
            baseName.startsWith("en.") || baseName.startsWith("en-") || baseName.startsWith("en_") ||
            baseName.endsWith(".en") || baseName.endsWith("-en") || baseName.endsWith("_en")

        val isExplicitEnglish = isExplicitEnglishLang || isExplicitEnglishLabel || isExplicitEnglishPath

        if (isExplicitEnglish) {
            val niceLabel = when {
                rawLabel.isNotBlank() -> rawLabel.trim()
                isSdhOrCc -> "English (CC / SDH)"
                normLang.contains("gb") || normLang.contains("uk") || baseName.contains("gb") || baseName.contains("uk") -> "English (UK)"
                normLang.contains("us") || baseName.contains("us") -> "English (US)"
                else -> "English"
            }
            return DetectedWebSubtitle(
                url = url,
                displayLabel = niceLabel,
                rawLabel = rawLabel.trim(),
                srclang = normLang,
                tier = if (isSdhOrCc) SubtitleMatchTier.ENGLISH_CC_SDH else SubtitleMatchTier.EXPLICIT_ENGLISH,
            )
        }

        val isNonEnglishLang = normLang.isNotEmpty() && (
            normLang in NON_ENGLISH_CODES ||
                normLang.substringBefore('-') in NON_ENGLISH_CODES
            )
        val labelTokens = LANG_WORD_TOKEN_REGEX.findAll(normLabel)
            .map { it.groupValues[1].lowercase().replace('_', '-') }
            .toList()
        val isNonEnglishLabel = normLabel.isNotEmpty() && (
            normLabel in NON_ENGLISH_CODES ||
                labelTokens.any { token ->
                    // Avoid treating the English word "no" (e.g. "Track no. 1", "No label") as Norwegian
                    if (token == "no") return@any false
                    token in NON_ENGLISH_CODES || token.substringBefore('-') in (NON_ENGLISH_CODES - "no")
                }
            )
        val normBase = baseName.replace('_', '-')
        val isNonEnglishFile = baseName in NON_ENGLISH_CODES ||
            normBase in NON_ENGLISH_CODES ||
            (normBase.substringBefore('-') in NON_ENGLISH_CODES && normBase.length <= 6) ||
            baseName.split('.', '_', '-').let { parts ->
                parts.any { part ->
                    val p = part.lowercase()
                    val ambiguousSlugWord = parts.size > 2 && p in setOf("id", "is", "it", "my", "be")
                    p.length in 2..3 && p in NON_ENGLISH_CODES && p != "hi" && p != "no" && !ambiguousSlugWord
                }
            } ||
            baseName.contains("pt-br") || baseName.contains("pt_br") ||
            baseName.contains("zh-cn") || baseName.contains("zh-tw")

        if (isNonEnglishLang || isNonEnglishLabel || isNonEnglishFile) {
            return null
        }

        val fallbackLabel = when {
            rawLabel.isNotBlank() -> rawLabel.trim()
            isSdhOrCc -> "English (CC / SDH)"
            baseName.isNotBlank() -> "English? ($baseName)"
            else -> "English (Auto)"
        }
        return DetectedWebSubtitle(
            url = url,
            displayLabel = fallbackLabel,
            rawLabel = rawLabel.trim(),
            srclang = normLang,
            tier = if (isSdhOrCc) SubtitleMatchTier.ENGLISH_CC_SDH else SubtitleMatchTier.POSSIBLE_UNLABELED_ENGLISH,
        )
    }

    private fun resolveRelativeUrl(baseUri: Uri, relative: String): String {
        if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
        return runCatching {
            java.net.URI(baseUri.toString()).resolve(relative).toString()
        }.getOrDefault(relative)
    }
}
