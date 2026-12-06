package one.ayugram.core

import java.util.Collections
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * Pure-JVM M3 polish & safety policies matching AyuGram Desktop semantics 1:1.
 */
object AyuPolishPolicy {
    const val PEER_ID_HIDDEN = 0
    const val PEER_ID_TELEGRAM_API = 1
    const val PEER_ID_BOT_API = 2
    const val BOT_API_CHANNEL_OFFSET = -1_000_000_000_000L
    const val MASKED_PHONE_PLACEHOLDER = "••• ••• ••••"

    private const val WORD_JOINER = '\u2060'

    private val ZALGO_PATTERN: Pattern = Pattern.compile(
        "\\p{Mn}{3,}|[\\u202A-\\u202E\\u2066-\\u2069\\u200E\\u200F\\u061C]"
    )

    @JvmField
    val DANGEROUS_AUTO_DOWNLOAD_EXTENSIONS: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            ".dmg",
            ".pkg",
            ".app",
            ".command",
            ".exe",
            ".msi",
            ".bat",
            ".cmd",
            ".com",
            ".lnk",
            ".ps1",
            ".vbs",
            ".vbe",
            ".js",
            ".jse",
            ".scr",
            ".pif",
            ".reg",
            ".sh",
            ".apk"
        )
    )

    @JvmField
    val DANGEROUS_AUTO_DOWNLOAD_MIMES: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "application/vnd.android.package-archive",
            "application/x-msdownload",
            "application/x-msdos-program",
            "application/x-dosexec",
            "application/x-sh",
            "application/x-shellscript"
        )
    )

    @JvmField
    val ANDROID_APP_ICON_KEYS: List<String> = Collections.unmodifiableList(
        listOf("default", "vintage", "aqua", "premium", "turbo", "nox")
    )

    @JvmStatic
    fun formatPeerId(mode: Int, bareId: Long, isUser: Boolean, isChannel: Boolean): String {
        if (mode == PEER_ID_HIDDEN || bareId <= 0L) {
            return ""
        }
        val absId = abs(bareId)
        return when (mode) {
            PEER_ID_TELEGRAM_API -> absId.toString()
            PEER_ID_BOT_API -> when {
                isUser -> absId.toString()
                isChannel -> (BOT_API_CHANNEL_OFFSET - absId).toString()
                else -> (-absId).toString()
            }
            else -> ""
        }
    }

    @JvmStatic
    fun formatTopicId(mode: Int, topicId: Long): String {
        if ((mode != PEER_ID_TELEGRAM_API && mode != PEER_ID_BOT_API) || topicId <= 0L) {
            return ""
        }
        return topicId.toString()
    }

    @JvmStatic
    fun containsZalgo(input: CharSequence?): Boolean {
        if (input.isNullOrEmpty()) {
            return false
        }
        return ZALGO_PATTERN.matcher(input).find()
    }

    @JvmStatic
    fun filterZalgo(input: String): String {
        if (input.isEmpty()) {
            return input
        }
        val matcher = ZALGO_PATTERN.matcher(input)
        if (!matcher.find()) {
            return input
        }
        val chars = input.toCharArray()
        do {
            val start = matcher.start()
            val end = matcher.end()
            for (i in start until end) {
                chars[i] = WORD_JOINER
            }
        } while (matcher.find())
        return String(chars)
    }

    @JvmStatic
    fun sanitizeFileNameForDangerCheck(rawName: String?): String {
        if (rawName.isNullOrEmpty()) {
            return ""
        }
        val trimmed = rawName.trim { isWhitespaceOrSpace(it) || it <= ' ' }
        var end = trimmed.length
        while (end > 0) {
            val ch = trimmed[end - 1]
            if (isWhitespaceOrSpace(ch) || ch == '.' || ch.code <= 0x1F || isBidiControl(ch)) {
                end--
            } else {
                break
            }
        }
        return if (end == trimmed.length) trimmed else trimmed.substring(0, end)
    }

    @JvmStatic
    @JvmOverloads
    fun isDangerousAutoDownload(fileName: String?, mimeType: String? = null): Boolean {
        val sanitized = sanitizeFileNameForDangerCheck(fileName)
        if (sanitized.isNotEmpty()) {
            val lowerName = sanitized.lowercase(Locale.ROOT)
            for (ext in DANGEROUS_AUTO_DOWNLOAD_EXTENSIONS) {
                if (lowerName.endsWith(ext)) {
                    return true
                }
            }
        }
        if (!mimeType.isNullOrBlank()) {
            val normalizedMime = mimeType.trim().lowercase(Locale.ROOT).substringBefore(';').trim()
            if (normalizedMime in DANGEROUS_AUTO_DOWNLOAD_MIMES) {
                return true
            }
        }
        return false
    }

    @JvmStatic
    fun maskPhoneNumber(formattedPhone: String?): String = MASKED_PHONE_PLACEHOLDER

    @JvmStatic
    fun normalizeAndroidAppIconKey(rawAppIcon: String?): String {
        val key = rawAppIcon?.trim()?.lowercase(Locale.ROOT) ?: return "default"
        return when (key) {
            "default", "defaulticon" -> "default"
            "vintage", "vintageicon" -> "vintage"
            "aqua", "aquaicon" -> "aqua"
            "premium", "premiumicon" -> "premium"
            "turbo", "turboicon" -> "turbo"
            "nox", "noxicon" -> "nox"
            else -> "default"
        }
    }

    private fun isWhitespaceOrSpace(ch: Char): Boolean =
        Character.isWhitespace(ch) || Character.isSpaceChar(ch)

    private fun isBidiControl(ch: Char): Boolean {
        val code = ch.code
        return code == 0x061C ||
            code == 0x200E ||
            code == 0x200F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069
    }
}
