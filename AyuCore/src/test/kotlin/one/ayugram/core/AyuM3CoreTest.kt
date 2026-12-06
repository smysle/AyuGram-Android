package one.ayugram.core

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AyuM3CoreTest {

    // -------------------------------------------------------------------------
    // 1. Peer ID & Topic ID Formatting (Exact Desktop Arithmetic Parity)
    // -------------------------------------------------------------------------

    @Test
    fun formatPeerIdAndTopicIdExactDesktopParity() {
        assertEquals(0, AyuPolishPolicy.PEER_ID_HIDDEN)
        assertEquals(1, AyuPolishPolicy.PEER_ID_TELEGRAM_API)
        assertEquals(2, AyuPolishPolicy.PEER_ID_BOT_API)
        assertEquals(-1_000_000_000_000L, AyuPolishPolicy.BOT_API_CHANNEL_OFFSET)

        // Hidden mode returns empty string for all peer types and topics.
        assertEquals("", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_HIDDEN, 123456789L, isUser = true, isChannel = false))
        assertEquals("", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_HIDDEN, 123456789L, isUser = false, isChannel = false))
        assertEquals("", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_HIDDEN, 123456789L, isUser = false, isChannel = true))
        assertEquals("", AyuPolishPolicy.formatTopicId(AyuPolishPolicy.PEER_ID_HIDDEN, 42L))

        // Non-positive bareId / topicId and unknown modes return empty string.
        for (badId in listOf(0L, -1L, -123456L, Long.MIN_VALUE)) {
            assertEquals("", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_TELEGRAM_API, badId, isUser = true, isChannel = false))
            assertEquals("", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, badId, isUser = false, isChannel = true))
            assertEquals("", AyuPolishPolicy.formatTopicId(AyuPolishPolicy.PEER_ID_BOT_API, badId))
        }
        assertEquals("", AyuPolishPolicy.formatPeerId(-1, 12345L, isUser = true, isChannel = false))
        assertEquals("", AyuPolishPolicy.formatPeerId(99, 12345L, isUser = false, isChannel = true))
        assertEquals("", AyuPolishPolicy.formatTopicId(-1, 42L))
        assertEquals("", AyuPolishPolicy.formatTopicId(99, 42L))

        // Telegram API mode (1): bare positive ID for all peer types.
        assertEquals("777000", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_TELEGRAM_API, 777000L, isUser = true, isChannel = false))
        assertEquals("54321", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_TELEGRAM_API, 54321L, isUser = false, isChannel = false))
        assertEquals("123456789", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_TELEGRAM_API, 123456789L, isUser = false, isChannel = true))
        assertEquals("42", AyuPolishPolicy.formatTopicId(AyuPolishPolicy.PEER_ID_TELEGRAM_API, 42L))

        // Bot API mode (2):
        // - User: positive bare ID
        assertEquals("777000", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, 777000L, isUser = true, isChannel = false))
        // - Legacy basic group: negated bare ID
        assertEquals("-54321", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, 54321L, isUser = false, isChannel = false))
        // - Channel / supergroup: ARITHMETIC (-1_000_000_000_000L - bareId), NOT "-100" + bareId!
        assertEquals("-1000000000001", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, 1L, isUser = false, isChannel = true))
        assertEquals("-1000123456789", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, 123456789L, isUser = false, isChannel = true))
        assertEquals("-1001234567890", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, 1234567890L, isUser = false, isChannel = true))
        assertEquals("-1012345678901", AyuPolishPolicy.formatPeerId(AyuPolishPolicy.PEER_ID_BOT_API, 12345678901L, isUser = false, isChannel = true))
        // - Forum topic: bare positive ID in Bot API mode
        assertEquals("1024", AyuPolishPolicy.formatTopicId(AyuPolishPolicy.PEER_ID_BOT_API, 1024L))
    }

    // -------------------------------------------------------------------------
    // 2. Zalgo & Bidi Filtering (1-for-1 UTF-16 Length Preservation)
    // -------------------------------------------------------------------------

    @Test
    fun zalgoDetectionAndLengthPreservingFilter() {
        assertFalse(AyuPolishPolicy.containsZalgo(null))
        assertFalse(AyuPolishPolicy.containsZalgo(""))
        assertEquals("", AyuPolishPolicy.filterZalgo(""))

        // Benign text: plain ASCII, CJK, Cyrillic, emoji, and 1-2 combining marks (e.g., French/Vietnamese) stay untouched.
        val benignSamples = listOf(
            "Hello, world!",
            "Привет мир · 你好世界 🚀",
            "cafe\u0301",               // 1 Mn combining acute accent
            "e\u0323\u0302",            // 2 Mn marks (Vietnamese ệ decomposed)
            "e\u0323\u0302 a\u0300\u0301" // multiple separate 2-mark clusters
        )
        for (sample in benignSamples) {
            assertFalse("Benign text must not be flagged: $sample", AyuPolishPolicy.containsZalgo(sample))
            assertSame("Fast path must return exact input reference for benign text", sample, AyuPolishPolicy.filterZalgo(sample))
        }

        // 3+ nonspacing combining marks replaced 1-for-1 with U+2060 WORD JOINER, preserving UTF-16 length!
        val threeMarks = "H\u0300\u0301\u0302ello"
        assertTrue(AyuPolishPolicy.containsZalgo(threeMarks))
        val filteredThree = AyuPolishPolicy.filterZalgo(threeMarks)
        assertEquals(threeMarks.length, filteredThree.length)
        assertEquals("H\u2060\u2060\u2060ello", filteredThree)
        assertFalse("Filtered text must no longer trigger containsZalgo", AyuPolishPolicy.containsZalgo(filteredThree))
        assertSame("Filtering must be idempotent", filteredThree, AyuPolishPolicy.filterZalgo(filteredThree))

        // Mixed benign (2 marks) + Zalgo (5 marks) + entity-sensitive trailing text:
        val mixed = "cafe\u0301 Z\u0300\u0301\u0302\u0303\u0304 tail"
        val filteredMixed = AyuPolishPolicy.filterZalgo(mixed)
        assertEquals(mixed.length, filteredMixed.length)
        assertEquals("cafe\u0301 Z\u2060\u2060\u2060\u2060\u2060 tail", filteredMixed)
        assertEquals(mixed.indexOf("tail"), filteredMixed.indexOf("tail"))

        // Supplementary plane Mn code points (U+1D167 = \uD834\uDD67, 2 UTF-16 code units each):
        val suppZalgo = "A\uD834\uDD67\uD834\uDD67\uD834\uDD67B"
        assertTrue(AyuPolishPolicy.containsZalgo(suppZalgo))
        val filteredSupp = AyuPolishPolicy.filterZalgo(suppZalgo)
        assertEquals(suppZalgo.length, filteredSupp.length)
        assertEquals("A\u2060\u2060\u2060\u2060\u2060\u2060B", filteredSupp)

        // Every bidi control code point from Desktop regex:
        val bidiControls = listOf(
            '\u061C',
            '\u200E',
            '\u200F',
            '\u202A',
            '\u202B',
            '\u202C',
            '\u202D',
            '\u202E',
            '\u2066',
            '\u2067',
            '\u2068',
            '\u2069'
        )
        for (ctrl in bidiControls) {
            val s = "pre${ctrl}post"
            assertTrue("Bidi U+%04X must be detected".format(ctrl.code), AyuPolishPolicy.containsZalgo(s))
            val out = AyuPolishPolicy.filterZalgo(s)
            assertEquals("UTF-16 length must be preserved for U+%04X".format(ctrl.code), s.length, out.length)
            assertEquals("pre\u2060post", out)
            assertFalse(AyuPolishPolicy.containsZalgo(out))
        }
    }

    // -------------------------------------------------------------------------
    // 3. Dangerous Auto-Download Blocking (20 Extensions + Sanitization + MIME)
    // -------------------------------------------------------------------------

    @Test
    fun dangerousAutoDownloadExtensionsSanitizationAndMimes() {
        val expectedExtensions = setOf(
            ".dmg", ".pkg", ".app", ".command", ".exe",
            ".msi", ".bat", ".cmd", ".com", ".lnk",
            ".ps1", ".vbs", ".vbe", ".js", ".jse",
            ".scr", ".pif", ".reg", ".sh", ".apk"
        )
        assertEquals(20, AyuPolishPolicy.DANGEROUS_AUTO_DOWNLOAD_EXTENSIONS.size)
        assertEquals(expectedExtensions, AyuPolishPolicy.DANGEROUS_AUTO_DOWNLOAD_EXTENSIONS)

        val expectedMimes = setOf(
            "application/vnd.android.package-archive",
            "application/x-msdownload",
            "application/x-msdos-program",
            "application/x-dosexec",
            "application/x-sh",
            "application/x-shellscript"
        )
        assertEquals(6, AyuPolishPolicy.DANGEROUS_AUTO_DOWNLOAD_MIMES.size)
        assertEquals(expectedMimes, AyuPolishPolicy.DANGEROUS_AUTO_DOWNLOAD_MIMES)

        // Every extension blocked (lowercase, uppercase, mixed case, single-arg overload).
        for (ext in expectedExtensions) {
            assertTrue("Lowercase $ext must be blocked", AyuPolishPolicy.isDangerousAutoDownload("payload$ext"))
            assertTrue("Uppercase $ext must be blocked", AyuPolishPolicy.isDangerousAutoDownload("PAYLOAD${ext.uppercase()}", "application/octet-stream"))
        }

        // Trailing spoofing sanitization: dots, spaces, tabs, NBSP, ASCII controls <= 0x1F, bidi controls.
        assertEquals("", AyuPolishPolicy.sanitizeFileNameForDangerCheck(null))
        assertEquals("", AyuPolishPolicy.sanitizeFileNameForDangerCheck("   ... \u202E \u0000 "))
        assertEquals("trojan.apk", AyuPolishPolicy.sanitizeFileNameForDangerCheck("  trojan.apk...  "))
        assertEquals("setup.exe", AyuPolishPolicy.sanitizeFileNameForDangerCheck("setup.exe \t\r\n\u00A0"))
        assertEquals("run.sh", AyuPolishPolicy.sanitizeFileNameForDangerCheck("run.sh\u0000\u0007\u001F"))
        assertEquals("doc.bat", AyuPolishPolicy.sanitizeFileNameForDangerCheck("doc.bat\u202E\u200F\u2066\u061C.. "))

        assertTrue(AyuPolishPolicy.isDangerousAutoDownload("update.apk... "))
        assertTrue(AyuPolishPolicy.isDangerousAutoDownload("invoice.exe\u202E"))
        assertTrue(AyuPolishPolicy.isDangerousAutoDownload("  script.ps1 . \u200E \u0001 .  "))
        assertTrue(AyuPolishPolicy.isDangerousAutoDownload("photo.apk\u2069\u00A0", "image/jpeg"))

        // Spoofed/dangerous MIME types block even when filename is benign or missing.
        for (mime in expectedMimes) {
            assertTrue("MIME $mime must be blocked", AyuPolishPolicy.isDangerousAutoDownload("innocent.jpg", mime))
            assertTrue("Uppercase MIME $mime with params must be blocked", AyuPolishPolicy.isDangerousAutoDownload(null, "  ${mime.uppercase()}; charset=utf-8 "))
        }

        // Safe filenames and MIME types pass.
        val safeCases = listOf(
            "photo.jpg" to "image/jpeg",
            "video.mp4" to "video/mp4",
            "archive.zip" to "application/zip",
            "report.pdf" to "application/pdf",
            "config.json" to "application/json",
            "readme.txt" to "text/plain",
            "script.sh.txt" to "text/plain",
            "no_extension" to "application/octet-stream",
            "" to "",
            null to null
        )
        for ((name, mime) in safeCases) {
            assertFalse("Safe ($name, $mime) must not be blocked", AyuPolishPolicy.isDangerousAutoDownload(name, mime))
        }
    }

    // -------------------------------------------------------------------------
    // 4. Phone Number Masking & App Icon Key Normalization
    // -------------------------------------------------------------------------

    @Test
    fun phoneMaskingAndAndroidAppIconNormalization() {
        assertEquals("••• ••• ••••", AyuPolishPolicy.MASKED_PHONE_PLACEHOLDER)
        assertEquals(AyuPolishPolicy.MASKED_PHONE_PLACEHOLDER, AyuPolishPolicy.maskPhoneNumber("+1 (555) 123-4567"))
        assertEquals(AyuPolishPolicy.MASKED_PHONE_PLACEHOLDER, AyuPolishPolicy.maskPhoneNumber(""))
        assertEquals(AyuPolishPolicy.MASKED_PHONE_PLACEHOLDER, AyuPolishPolicy.maskPhoneNumber(null))

        assertEquals(
            listOf("default", "vintage", "aqua", "premium", "turbo", "nox"),
            AyuPolishPolicy.ANDROID_APP_ICON_KEYS
        )

        val validMappings = mapOf(
            "default" to "default",
            "DEFAULT" to "default",
            "DefaultIcon" to "default",
            " defaulticon " to "default",
            "vintage" to "vintage",
            "VintageIcon" to "vintage",
            "VINTAGEICON" to "vintage",
            "aqua" to "aqua",
            "AquaIcon" to "aqua",
            "premium" to "premium",
            "PremiumIcon" to "premium",
            "turbo" to "turbo",
            "TurboIcon" to "turbo",
            "nox" to "nox",
            "NoxIcon" to "nox"
        )
        for ((input, expected) in validMappings) {
            assertEquals("Input '$input'", expected, AyuPolishPolicy.normalizeAndroidAppIconKey(input))
        }

        // Null, blank, unknown, and Desktop-only icon keys safely normalize to "default".
        val fallbackInputs = listOf(
            null, "", "   ", "unknown",
            "alt", "discord", "spotify", "extera", "nothing",
            "bard", "yaplus", "win95", "chibi", "chibi2", "extera2"
        )
        for (input in fallbackInputs) {
            assertEquals("Fallback for '$input'", "default", AyuPolishPolicy.normalizeAndroidAppIconKey(input))
        }
    }

    // -------------------------------------------------------------------------
    // 5. M3 AyuSettingsModel with* Helpers, Validation & Backup Round-Trip
    // -------------------------------------------------------------------------

    @Test
    fun settingsModelM3WithHelpersAndBackupRoundTrip() {
        val updated = AyuSettingsModel.DEFAULT
            .withStreamerMode(true)
            .withShowStreamerToggleInDrawer(true)
            .withDisableAds(false)
            .withDisableStories(true)
            .withShowPeerId(AyuPolishPolicy.PEER_ID_TELEGRAM_API)
            .withShowMessageSeconds(true)
            .withShowForwardedOriginalDate(true)
            .withDisableGreetingSticker(true)
            .withHideNotificationCounters(true)
            .withHideNotificationBadge(true)
            .withFilterZalgo(true)
            .withBlockDangerousAutoDownload(true)
            .withAppIcon("nox")
            .validated()

        assertTrue(updated.streamerMode)
        assertTrue(updated.showStreamerToggleInDrawer)
        assertFalse(updated.disableAds)
        assertTrue(updated.disableStories)
        assertEquals(AyuPolishPolicy.PEER_ID_TELEGRAM_API, updated.showPeerId)
        assertTrue(updated.showMessageSeconds)
        assertTrue(updated.showForwardedOriginalDate)
        assertTrue(updated.disableGreetingSticker)
        assertTrue(updated.hideNotificationCounters)
        assertTrue(updated.hideNotificationBadge)
        assertTrue(updated.filterZalgo)
        assertTrue(updated.blockDangerousAutoDownload)
        assertEquals("nox", updated.appIcon)

        val json = AyuBackupCodec.exportDiffJson(updated)
        val settingsObj = JsonParser.parseString(json).asJsonObject.getAsJsonObject("settings")
        assertTrue(settingsObj.get("streamerMode").asBoolean)
        assertTrue(settingsObj.get("showStreamerToggleInDrawer").asBoolean)
        assertFalse(settingsObj.get("disableAds").asBoolean)
        assertTrue(settingsObj.get("disableStories").asBoolean)
        assertEquals(1, settingsObj.get("showPeerId").asInt)
        assertTrue(settingsObj.get("showMessageSeconds").asBoolean)
        assertTrue(settingsObj.get("showForwardedOriginalDate").asBoolean)
        assertTrue(settingsObj.get("disableGreetingSticker").asBoolean)
        assertTrue(settingsObj.get("hideNotificationCounters").asBoolean)
        assertTrue(settingsObj.get("hideNotificationBadge").asBoolean)
        assertTrue(settingsObj.get("filterZalgo").asBoolean)
        assertTrue(settingsObj.get("blockDangerousAutoDownload").asBoolean)
        assertEquals("nox", settingsObj.get("appIcon").asString)

        val reimported = AyuBackupCodec.importJson(AyuBackupCodec.exportDiffPrettyJson(updated))
        assertTrue(reimported.valid)
        assertEquals(updated, reimported.settings)

        // Validation clamps out-of-range showPeerId to default (2 = Bot API) and keeps Desktop-only appIcon intact.
        val invalidPeerId = AyuSettingsModel.DEFAULT.withShowPeerId(99).withAppIcon("alt").validated()
        assertEquals(AyuPolishPolicy.PEER_ID_BOT_API, invalidPeerId.showPeerId)
        assertEquals("alt", invalidPeerId.appIcon)
        assertEquals("default", AyuPolishPolicy.normalizeAndroidAppIconKey(invalidPeerId.appIcon))
    }
}
