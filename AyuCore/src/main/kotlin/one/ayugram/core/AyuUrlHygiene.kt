package one.ayugram.core

import java.io.ByteArrayOutputStream
import java.net.IDN
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.Locale
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

data class LinkPreviewRule(
    val match: String,
    val replacement: String,
    val isRegex: Boolean = false,
    val enabled: Boolean = true
)

data class LinkPreviewRulesParseResult(
    val valid: Boolean,
    val rules: List<LinkPreviewRule>,
    val errorLine: Int = 0
)

object AyuUrlHygiene {
    const val MAX_HOST_LENGTH = 253
    const val MAX_DNS_LABEL_LENGTH = 63
    const val MAX_REGEX_CACHE_ENTRIES = 64
    const val MAX_REWRITTEN_URL_LENGTH = 8192
    const val REGEX_TIME_LIMIT_STEPS = 2000

    private data class RegexCacheKey(val pattern: String, val flags: Int)

    private val regexCacheLock = Any()
    private val regexCache = object : LinkedHashMap<RegexCacheKey, Pattern?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RegexCacheKey, Pattern?>?): Boolean =
            size > MAX_REGEX_CACHE_ENTRIES
    }

    @JvmField
    val EXACT_TRACKING_PARAMS: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "dclid",
            "fbclid",
            "from_spmid",
            "gbraid",
            "gclid",
            "icid",
            "igsh",
            "igshid",
            "li_fat_id",
            "msclkid",
            "ref_src",
            "ref_url",
            "share_medium",
            "share_plat",
            "share_session_id",
            "share_source",
            "share_tag",
            "share_times",
            "si",
            "spm_id_from",
            "ttclid",
            "twclid",
            "vd_source",
            "wbraid",
            "yclid"
        )
    )

    @JvmField
    val TRACKING_PARAM_PREFIXES: List<String> = Collections.unmodifiableList(
        listOf(
            "utm_",
            "mc_",
            "_hs",
            "hsa_",
            "mtm_",
            "pk_",
            "oly_",
            "vero_",
            "icid_"
        )
    )

    @JvmField
    val AUTH_BYPASS_URL_SUBSTRINGS: List<String> = Collections.unmodifiableList(
        listOf(
            "autologin_token",
            "oauth",
            "redirect_uri",
            "code_challenge",
            "samlrequest",
            "samlresponse"
        )
    )

    @JvmField
    val AUTH_BYPASS_TOKENS: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "auth",
            "authorize",
            "callback",
            "login",
            "oauth",
            "oauth2",
            "oidc",
            "openid",
            "saml",
            "saml2",
            "sign-in",
            "sign_in",
            "signin",
            "sso"
        )
    )

    @JvmField
    val SIGNED_QUERY_PARAMS: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "hmac",
            "sig",
            "signature",
            "x-amz-signature",
            "x-cos-signature",
            "x-goog-signature",
            "x-oss-signature"
        )
    )

    @JvmField
    val EXTERNAL_BLOCKED_SCHEMES: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "file",
            "smb",
            "nfs",
            "afp",
            "cifs",
            "dav",
            "davs",
            "webdav",
            "search",
            "search-ms",
            "shell",
            "javascript",
            "vbscript",
            "jar",
            "jnlp",
            "jnlps",
            "mk",
            "its",
            "mhtml",
            "hcp",
            "res"
        )
    )

    @JvmField
    val REGEX_REPLACEMENT_UNSAFE_PREFIXES: List<String> = Collections.unmodifiableList(
        listOf(
            "javascript:",
            "vbscript:",
            "data:",
            "file:"
        )
    )

    @JvmField
    val COMMON_SUBDOMAINS_STRIPPED: List<String> = Collections.unmodifiableList(
        listOf(
            "www.",
            "mobile.",
            "m."
        )
    )

    @JvmField
    val PRESERVE_SUBDOMAIN_RULE_HOSTS: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "tiktok.com"
        )
    )

    @JvmField
    val DEFAULT_LINK_PREVIEW_RULES: List<LinkPreviewRule> = Collections.unmodifiableList(
        listOf(
            LinkPreviewRule(match = "twitter.com", replacement = "fixupx.com", isRegex = false, enabled = true),
            LinkPreviewRule(match = "x.com", replacement = "fixupx.com", isRegex = false, enabled = true),
            LinkPreviewRule(match = "tiktok.com", replacement = "kktiktok.com", isRegex = false, enabled = true),
            LinkPreviewRule(match = "reddit.com", replacement = "vxreddit.com", isRegex = false, enabled = true),
            LinkPreviewRule(match = "instagram.com", replacement = "kkclip.com", isRegex = false, enabled = true),
            LinkPreviewRule(match = "pixiv.net", replacement = "phixiv.net", isRegex = false, enabled = true)
        )
    )

    private val BILIBILI_HOSTS = setOf("bilibili.com", "b23.tv")
    private val BILIBILI_PARAMS = setOf("ts", "bbid")
    private val TWITTER_HOSTS = setOf("x.com", "twitter.com")

    private data class ParsedHttpUrl(
        val scheme: String,
        val userInfo: String,
        val host: String,
        val portSuffix: String,
        val path: String,
        val rawQuery: String?,
        val fragment: String?
    ) {
        fun rebuild(newHost: String = host, newQuery: String? = rawQuery): String {
            val sb = StringBuilder(64)
            sb.append(scheme).append("://")
            sb.append(userInfo)
            sb.append(newHost)
            sb.append(portSuffix)
            sb.append(path)
            if (newQuery != null) {
                sb.append('?').append(newQuery)
            }
            if (fragment != null) {
                sb.append('#').append(fragment)
            }
            return sb.toString()
        }
    }

    @JvmStatic
    fun stripTrackingParams(url: String): String {
        val parsed = parseHttpUrl(url) ?: return url
        val rawQuery = parsed.rawQuery
        if (rawQuery.isNullOrEmpty()) {
            return url
        }

        val normalizedHost = normalizeHost(parsed.host)
        if (normalizedHost.isEmpty()) {
            return url
        }

        if (isAuthBypassUrl(url, normalizedHost, parsed.path)) {
            return url
        }

        val rawSegments = rawQuery.split('&')
        val decodedKeys = arrayOfNulls<String>(rawSegments.size)
        val eqIndices = IntArray(rawSegments.size)
        for (idx in rawSegments.indices) {
            val segment = rawSegments[idx]
            if (segment.isEmpty()) {
                eqIndices[idx] = -1
                continue
            }
            val eqIdx = segment.indexOf('=')
            eqIndices[idx] = eqIdx
            val rawKey = if (eqIdx >= 0) segment.substring(0, eqIdx) else segment
            val decodedKey = percentDecode(rawKey, decodePlus = false).lowercase(Locale.ROOT)
            if (decodedKey in SIGNED_QUERY_PARAMS) {
                return url
            }
            decodedKeys[idx] = decodedKey
        }

        val isBilibili = matchesHostOrSubdomain(normalizedHost, BILIBILI_HOSTS)
        val isTwitter = matchesHostOrSubdomain(normalizedHost, TWITTER_HOSTS)

        val kept = ArrayList<String>(rawSegments.size)
        var removedAny = false
        for (idx in rawSegments.indices) {
            val segment = rawSegments[idx]
            val decodedKey = decodedKeys[idx]
            if (decodedKey == null) {
                kept.add(segment)
                continue
            }
            val eqIdx = eqIndices[idx]
            val rawValue = if (eqIdx >= 0) segment.substring(eqIdx + 1) else null

            if (shouldStripParam(decodedKey, rawValue, isBilibili, isTwitter)) {
                removedAny = true
            } else {
                kept.add(segment)
            }
        }

        if (!removedAny) {
            return url
        }

        var start = 0
        var end = kept.size
        while (start < end && kept[start].isEmpty()) {
            start++
        }
        while (end > start && kept[end - 1].isEmpty()) {
            end--
        }

        val newQuery = if (start >= end) {
            null
        } else {
            kept.subList(start, end).joinToString("&")
        }
        return parsed.rebuild(newQuery = newQuery)
    }

    @JvmStatic
    @JvmOverloads
    fun rewriteLinkPreviewUrl(
        url: String,
        rules: List<LinkPreviewRule> = DEFAULT_LINK_PREVIEW_RULES
    ): String {
        val parsed = parseHttpUrl(url) ?: return url
        val normalizedUrlHost = normalizeHost(parsed.host)
        if (normalizedUrlHost.isEmpty()) {
            return url
        }

        for (rule in rules) {
            if (!rule.enabled) continue
            val matchText = rule.match.trim()
            val replacementText = rule.replacement.trim()
            if (matchText.isEmpty() || replacementText.isEmpty()) continue

            val rewritten = if (!rule.isRegex) {
                applyHostRule(parsed, normalizedUrlHost, matchText, replacementText)
            } else {
                applyRegexRule(url, parsed, normalizedUrlHost, matchText, replacementText)
            }

            if (rewritten != null) {
                return rewritten
            }
        }

        return url
    }

    @JvmStatic
    fun parseLinkPreviewRules(text: String): LinkPreviewRulesParseResult {
        val rules = ArrayList<LinkPreviewRule>()
        val lines = text.split("\n")
        for (index in lines.indices) {
            val lineNumber = index + 1
            var line = lines[index].trimEnd('\r').trim()
            if (line.isEmpty()) continue

            var enabled = true
            if (line.startsWith("#")) {
                val uncommented = line.substring(1).trim()
                if (!uncommented.contains('=')) {
                    continue
                }
                enabled = false
                line = uncommented
            }

            var isRegex = false
            if (line.regionMatches(0, "regex:", 0, 6, ignoreCase = true)) {
                isRegex = true
                line = line.substring(6).trim()
            }

            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) {
                return LinkPreviewRulesParseResult(valid = false, rules = emptyList(), errorLine = lineNumber)
            }

            val match = line.substring(0, eqIdx).trim()
            val replacement = line.substring(eqIdx + 1).trim()
            if (match.isEmpty() || replacement.isEmpty()) {
                return LinkPreviewRulesParseResult(valid = false, rules = emptyList(), errorLine = lineNumber)
            }

            if (isRegex) {
                if (!isSafeRegexReplacement(replacement)) {
                    return LinkPreviewRulesParseResult(valid = false, rules = emptyList(), errorLine = lineNumber)
                }
                try {
                    Pattern.compile(match, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
                } catch (_: PatternSyntaxException) {
                    return LinkPreviewRulesParseResult(valid = false, rules = emptyList(), errorLine = lineNumber)
                }
            } else {
                val normalizedMatch = normalizeHost(match)
                val normalizedReplacement = normalizeHost(replacement)
                if (!isValidDnsHostname(normalizedMatch) || !isValidDnsHostname(normalizedReplacement)) {
                    return LinkPreviewRulesParseResult(valid = false, rules = emptyList(), errorLine = lineNumber)
                }
            }

            rules.add(
                LinkPreviewRule(
                    match = match,
                    replacement = replacement,
                    isRegex = isRegex,
                    enabled = enabled
                )
            )
        }

        return LinkPreviewRulesParseResult(valid = true, rules = rules, errorLine = 0)
    }

    @JvmStatic
    fun formatLinkPreviewRules(rules: List<LinkPreviewRule>): String =
        rules.joinToString("\n") { rule ->
            buildString {
                if (!rule.enabled) append('#')
                if (rule.isRegex) append("regex:")
                append(rule.match)
                append('=')
                append(rule.replacement)
            }
        }

    @JvmStatic
    fun isUnsafeExternalUrl(url: String): Boolean {
        val trimmed = url.trim()
        val scheme = extractScheme(trimmed)?.lowercase(Locale.ROOT) ?: ""
        if (scheme.length < 2) {
            return true
        }
        if (scheme in EXTERNAL_BLOCKED_SCHEMES) {
            return true
        }
        if (scheme.startsWith("ms-")) {
            return true
        }
        return false
    }

    @JvmStatic
    fun isSafeRegexReplacement(replacement: String): Boolean {
        val trimmed = replacement.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        for (unsafePrefix in REGEX_REPLACEMENT_UNSAFE_PREFIXES) {
            if (lower.startsWith(unsafePrefix)) {
                return false
            }
        }
        val schemeSep = lower.indexOf("://")
        if (schemeSep >= 0) {
            val scheme = lower.substring(0, schemeSep)
            if (scheme != "http" && scheme != "https" && !scheme.startsWith("$")) {
                return false
            }
        }
        return true
    }

    @JvmStatic
    fun isValidDnsHostname(rawHost: String): Boolean {
        val host = normalizeHost(rawHost)
        if (host.isEmpty() || host.length > MAX_HOST_LENGTH || !host.contains('.')) {
            return false
        }
        for (ch in host) {
            if (ch <= ' ' || ch == '/' || ch == '?' || ch == '#' || ch == '@' || ch == ':' || ch == '\\') {
                return false
            }
        }
        val asciiHost = try {
            IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (asciiHost.isEmpty() || asciiHost.length > MAX_HOST_LENGTH || !asciiHost.contains('.')) {
            return false
        }
        val labels = asciiHost.split('.')
        for (label in labels) {
            if (label.isEmpty() || label.length > MAX_DNS_LABEL_LENGTH) {
                return false
            }
            if (label.first() == '-' || label.last() == '-') {
                return false
            }
            for (ch in label) {
                val ok = (ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') || ch == '-'
                if (!ok) return false
            }
        }
        return true
    }

    private fun applyHostRule(
        parsed: ParsedHttpUrl,
        normalizedUrlHost: String,
        matchText: String,
        replacementText: String
    ): String? {
        val ruleHost = normalizeHost(matchText)
        val replacementHost = normalizeHost(replacementText)
        if (!isValidDnsHostname(ruleHost) || !isValidDnsHostname(replacementHost)) {
            return null
        }

        val newHost = when {
            normalizedUrlHost == ruleHost -> replacementHost
            !startsWithCommonSubdomain(ruleHost) && matchesCommonSubdomain(normalizedUrlHost, ruleHost) ->
                replacementHost
            ruleHost in PRESERVE_SUBDOMAIN_RULE_HOSTS && normalizedUrlHost.endsWith(".$ruleHost") -> {
                val prefix = normalizedUrlHost.removeSuffix(".$ruleHost")
                val candidate = "$prefix.$replacementHost"
                if (isValidDnsHostname(candidate)) candidate else null
            }
            else -> null
        } ?: return null

        val rebuilt = parsed.rebuild(newHost = newHost)
        if (rebuilt.length > MAX_REWRITTEN_URL_LENGTH) return null
        return if (parseHttpUrl(rebuilt) != null) rebuilt else null
    }

    private fun applyRegexRule(
        originalUrl: String,
        parsed: ParsedHttpUrl,
        normalizedUrlHost: String,
        matchPattern: String,
        replacement: String
    ): String? {
        if (!isSafeRegexReplacement(replacement)) {
            return null
        }
        val pattern = getOrCompileRegex(
            matchPattern,
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        ) ?: return null

        val isHostOnly = !containsUrlDelimiter(matchPattern) && !containsUrlDelimiter(replacement)
        return try {
            if (isHostOnly) {
                val boundedHost = BoundedCharSequence(normalizedUrlHost, REGEX_TIME_LIMIT_STEPS * 32)
                val matcher = pattern.matcher(boundedHost)
                if (!matcher.find()) return null
                val sb = StringBuffer()
                matcher.appendReplacement(sb, replacement)
                matcher.appendTail(sb)
                val candidateHost = normalizeHost(sb.toString())
                if (!isValidDnsHostname(candidateHost)) return null
                val rebuilt = parsed.rebuild(newHost = candidateHost)
                if (rebuilt.length > MAX_REWRITTEN_URL_LENGTH) return null
                val reparsed = parseHttpUrl(rebuilt) ?: return null
                if (reparsed.host.isEmpty()) null else rebuilt
            } else {
                val boundedUrl = BoundedCharSequence(originalUrl, REGEX_TIME_LIMIT_STEPS * 64)
                val matcher = pattern.matcher(boundedUrl)
                if (!matcher.find()) return null
                val sb = StringBuffer()
                matcher.appendReplacement(sb, replacement)
                matcher.appendTail(sb)
                val candidateUrl = sb.toString()
                if (candidateUrl.length > MAX_REWRITTEN_URL_LENGTH) return null
                val reparsed = parseHttpUrl(candidateUrl) ?: return null
                if (reparsed.host.isEmpty() || !isValidDnsHostname(reparsed.host)) null else candidateUrl
            }
        } catch (_: RegexStepLimitExceededException) {
            null
        } catch (_: StackOverflowError) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    internal fun getRegexCacheSizeForTesting(): Int = synchronized(regexCacheLock) { regexCache.size }

    private fun getOrCompileRegex(pattern: String, flags: Int): Pattern? {
        val key = RegexCacheKey(pattern, flags)
        synchronized(regexCacheLock) {
            if (regexCache.containsKey(key)) {
                return regexCache[key]
            }
        }
        val compiled = try {
            Pattern.compile(pattern, flags)
        } catch (_: PatternSyntaxException) {
            null
        }
        synchronized(regexCacheLock) {
            regexCache[key] = compiled
        }
        return compiled
    }

    private fun containsUrlDelimiter(value: String): Boolean =
        value.contains("://") || value.contains('/') || value.contains('?') || value.contains('#')

    private fun startsWithCommonSubdomain(host: String): Boolean =
        COMMON_SUBDOMAINS_STRIPPED.any { host.startsWith(it) }

    private fun matchesCommonSubdomain(urlHost: String, ruleHost: String): Boolean =
        COMMON_SUBDOMAINS_STRIPPED.any { prefix -> urlHost == "$prefix$ruleHost" }

    private fun isAuthBypassUrl(url: String, normalizedHost: String, path: String): Boolean {
        val lowerUrl = url.lowercase(Locale.ROOT)
        for (marker in AUTH_BYPASS_URL_SUBSTRINGS) {
            if (lowerUrl.contains(marker)) {
                return true
            }
        }

        val firstLabel = normalizedHost.substringBefore('.')
        if (firstLabel in AUTH_BYPASS_TOKENS) {
            return true
        }

        if (path.isNotEmpty()) {
            for (rawSegment in path.split('/')) {
                if (rawSegment.isEmpty()) continue
                val decoded = percentDecode(rawSegment, decodePlus = false).lowercase(Locale.ROOT)
                val stem = decoded.substringBefore('.')
                if (stem in AUTH_BYPASS_TOKENS) {
                    return true
                }
                for (subToken in stem.split('-', '_')) {
                    if (subToken in AUTH_BYPASS_TOKENS) {
                        return true
                    }
                }
            }
        }

        return false
    }

    private fun shouldStripParam(
        decodedKey: String,
        rawValue: String?,
        isBilibili: Boolean,
        isTwitter: Boolean
    ): Boolean {
        if (decodedKey in EXACT_TRACKING_PARAMS) {
            return true
        }
        for (prefix in TRACKING_PARAM_PREFIXES) {
            if (decodedKey.startsWith(prefix)) {
                return true
            }
        }
        if (isBilibili && decodedKey in BILIBILI_PARAMS) {
            return true
        }
        if (isTwitter) {
            if (decodedKey == "s") {
                return true
            }
            if (decodedKey == "t" && rawValue != null) {
                val decodedValue = percentDecode(rawValue, decodePlus = true)
                if (isShareTokenValue(decodedValue)) {
                    return true
                }
            }
        }
        return false
    }

    private fun isShareTokenValue(value: String): Boolean {
        if (value.isEmpty()) return false
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            val allowed = Character.isLetterOrDigit(cp) || cp == '_'.code || cp == '-'.code
            if (!allowed) {
                return false
            }
            i += Character.charCount(cp)
        }
        return true
    }

    private fun matchesHostOrSubdomain(normalizedHost: String, baseHosts: Set<String>): Boolean {
        for (base in baseHosts) {
            if (normalizedHost == base || normalizedHost.endsWith(".$base")) {
                return true
            }
        }
        return false
    }

    private fun normalizeHost(host: String): String {
        var h = host.trim().lowercase(Locale.ROOT)
        while (h.endsWith('.')) {
            h = h.substring(0, h.length - 1)
        }
        return h
    }

    private fun extractScheme(url: String): String? {
        val colonIdx = url.indexOf(':')
        if (colonIdx <= 0) return null
        val first = url[0]
        if (!((first in 'a'..'z') || (first in 'A'..'Z'))) {
            return null
        }
        for (i in 1 until colonIdx) {
            val c = url[i]
            val valid = (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '+' || c == '-' || c == '.'
            if (!valid) return null
        }
        return url.substring(0, colonIdx)
    }

    private fun parseHttpUrl(url: String): ParsedHttpUrl? {
        val sepIdx = url.indexOf("://")
        if (sepIdx <= 0) return null
        val scheme = url.substring(0, sepIdx)
        val lowerScheme = scheme.lowercase(Locale.ROOT)
        if (lowerScheme != "http" && lowerScheme != "https") {
            return null
        }

        val restStart = sepIdx + 3
        val hashIdx = url.indexOf('#', restStart)
        val withoutFragment = if (hashIdx >= 0) url.substring(restStart, hashIdx) else url.substring(restStart)
        val fragment = if (hashIdx >= 0) url.substring(hashIdx + 1) else null

        val queryIdx = withoutFragment.indexOf('?')
        val authorityAndPath = if (queryIdx >= 0) withoutFragment.substring(0, queryIdx) else withoutFragment
        val rawQuery = if (queryIdx >= 0) withoutFragment.substring(queryIdx + 1) else null

        val slashIdx = authorityAndPath.indexOf('/')
        val authority = if (slashIdx >= 0) authorityAndPath.substring(0, slashIdx) else authorityAndPath
        val path = if (slashIdx >= 0) authorityAndPath.substring(slashIdx) else ""
        if (authority.isEmpty()) return null

        val atIdx = authority.lastIndexOf('@')
        val userInfo = if (atIdx >= 0) authority.substring(0, atIdx + 1) else ""
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        if (hostPort.isEmpty()) return null

        val host: String
        val portSuffix: String
        if (hostPort.startsWith("[")) {
            val closeBracket = hostPort.indexOf(']')
            if (closeBracket < 0) return null
            host = hostPort.substring(0, closeBracket + 1)
            portSuffix = hostPort.substring(closeBracket + 1)
        } else {
            val colonIdx = hostPort.indexOf(':')
            if (colonIdx >= 0) {
                host = hostPort.substring(0, colonIdx)
                portSuffix = hostPort.substring(colonIdx)
                val portStr = portSuffix.substring(1)
                if (portStr.isNotEmpty() && !portStr.all { it in '0'..'9' }) {
                    return null
                }
            } else {
                host = hostPort
                portSuffix = ""
            }
        }

        if (host.isEmpty() || host.any { it <= ' ' }) {
            return null
        }

        return ParsedHttpUrl(
            scheme = scheme,
            userInfo = userInfo,
            host = host,
            portSuffix = portSuffix,
            path = path,
            rawQuery = rawQuery,
            fragment = fragment
        )
    }

    internal fun percentDecode(input: String, decodePlus: Boolean): String {
        if (!input.contains('%') && (!decodePlus || !input.contains('+'))) {
            return input
        }
        val len = input.length
        val out = ByteArrayOutputStream(len)
        var i = 0
        while (i < len) {
            val ch = input[i]
            if (ch == '%' && i + 2 < len) {
                val hi = hexDigit(input[i + 1])
                val lo = hexDigit(input[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            } else if (decodePlus && ch == '+') {
                out.write(' '.code)
                i++
                continue
            }
            if (ch.code < 0x80) {
                out.write(ch.code)
                i++
            } else {
                val cp = input.codePointAt(i)
                val count = Character.charCount(cp)
                val bytes = input.substring(i, i + count).toByteArray(StandardCharsets.UTF_8)
                out.write(bytes)
                i += count
            }
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
