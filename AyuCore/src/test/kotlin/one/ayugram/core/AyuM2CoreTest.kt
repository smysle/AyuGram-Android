package one.ayugram.core

import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class AyuM2CoreTest {

    // -------------------------------------------------------------------------
    // 1. AyuSettingsModel M2 with* helpers & Pretty Backup Export
    // -------------------------------------------------------------------------

    @Test
    fun settingsModelM2WithHelpersAndPrettyBackup() {
        val customRules = listOf(LinkPreviewRule("example.com", "fix.example.com", isRegex = false, enabled = true))
        val updated = AyuSettingsModel.DEFAULT
            .withFiltersEnabled(true)
            .withFiltersEnabledInChats(true)
            .withHideFromBlocked(true)
            .withHideRepliesToBlocked(true)
            .withShadowBanIds(listOf(100L, -200L, 100L))
            .withTranslationProvider("llm")
            .withKeepOriginalAfterTranslation(true)
            .withDeepLMode("pro")
            .withDeepLFormality("more")
            .withDeepLxCustomApi("https://deeplx.example.com/translate")
            .withLlmApiFormat("anthropic")
            .withLlmApiUrl("https://api.anthropic.com/v1")
            .withLlmModel("claude-sonnet-4-20250514")
            .withLlmSystemPrompt("Be concise.")
            .withLlmTemperature(0.7)
            .withLlmUseContext(true)
            .withStripUrlTrackingParams(true)
            .withImproveLinkPreviews(true)
            .withDisableOpenLinkWarning(true)
            .withLinkPreviewRules(customRules)
            .validated()

        assertTrue(updated.filtersEnabled)
        assertTrue(updated.filtersEnabledInChats)
        assertTrue(updated.hideFromBlocked)
        assertTrue(updated.hideRepliesToBlocked)
        assertEquals(listOf(100L, -200L), updated.shadowBanIds)
        assertEquals("llm", updated.translationProvider)
        assertTrue(updated.keepOriginalAfterTranslation)
        assertEquals("pro", updated.deepLMode)
        assertEquals("more", updated.deepLFormality)
        assertEquals("https://deeplx.example.com/translate", updated.deepLxCustomApi)
        assertEquals("anthropic", updated.llmApiFormat)
        assertEquals("https://api.anthropic.com/v1", updated.llmApiUrl)
        assertEquals("claude-sonnet-4-20250514", updated.llmModel)
        assertEquals("Be concise.", updated.llmSystemPrompt)
        assertEquals(0.7, updated.llmTemperature, 1e-9)
        assertTrue(updated.llmUseContext)
        assertTrue(updated.stripUrlTrackingParams)
        assertTrue(updated.improveLinkPreviews)
        assertTrue(updated.disableOpenLinkWarning)
        assertEquals(customRules, updated.linkPreviewRules)

        val pretty = AyuBackupCodec.exportDiffPrettyJson(updated)
        assertTrue("Pretty JSON must use 4-space indentation", pretty.contains("\n    \"schemaVersion\": 1"))
        val reimported = AyuBackupCodec.importJson(pretty)
        assertTrue(reimported.valid)
        assertEquals(updated, reimported.settings)
    }

    // -------------------------------------------------------------------------
    // 2. AyuFilterEngine Tests
    // -------------------------------------------------------------------------

    @Test
    fun filterEngineValidationAndSingleFilterMatching() {
        assertFalse(AyuFilterEngine.isValidRegex(""))
        assertFalse(AyuFilterEngine.isValidRegex("[unclosed"))
        assertTrue(AyuFilterEngine.isValidRegex("^promo\\s+#\\d+$"))

        val fCaseSensitive = AyuRegexFilter(
            id = "00000000-0000-4000-8000-000000000001",
            text = "Spam",
            enabled = true,
            reversed = false,
            caseInsensitive = false
        )
        assertTrue(AyuFilterEngine.matchesSingleFilter(fCaseSensitive, "Hello Spam world"))
        assertFalse(AyuFilterEngine.matchesSingleFilter(fCaseSensitive, "Hello spam world"))

        val fCaseInsensitive = fCaseSensitive.copy(caseInsensitive = true)
        assertTrue(AyuFilterEngine.matchesSingleFilter(fCaseInsensitive, "Hello SPAM world"))

        // Multiline ^ and $
        val fMultiline = fCaseSensitive.copy(text = "^AD:$")
        assertTrue(AyuFilterEngine.matchesSingleFilter(fMultiline, "line1\nAD:\nline3"))

        // Reversed inverts match result
        val fReversed = fCaseSensitive.copy(text = "important", reversed = true, caseInsensitive = true)
        assertTrue(AyuFilterEngine.matchesSingleFilter(fReversed, "random chatter"))
        assertFalse(AyuFilterEngine.matchesSingleFilter(fReversed, "IMPORTANT announcement"))

        // Disabled or empty pattern never matches (even if reversed)
        assertFalse(AyuFilterEngine.matchesSingleFilter(fReversed.copy(enabled = false), "random"))
        assertFalse(AyuFilterEngine.matchesSingleFilter(fReversed.copy(text = ""), "random"))
    }

    @Test
    fun filterEngineReDoSBoundedFailsOpen() {
        val evil = AyuRegexFilter(
            id = "00000000-0000-4000-8000-000000000002",
            text = "(.*a){20}b",
            enabled = true,
            reversed = false,
            caseInsensitive = false
        )
        val payload = "a".repeat(35) + "!"
        val startMs = System.currentTimeMillis()
        assertFalse("Catastrophic backtracking must fail open (false)", AyuFilterEngine.matchesSingleFilter(evil, payload))
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("ReDoS guard must abort quickly, took ${elapsedMs}ms", elapsedMs < 2000L)

        // Even reversed evil regex must fail open (false) on abort, matching Desktop ICU behavior!
        val evilReversed = evil.copy(reversed = true)
        assertFalse("Reversed ReDoS abort must still fail open (false)", AyuFilterEngine.matchesSingleFilter(evilReversed, payload))
    }

    @Test
    fun filterEnginePerDialogOrderAndGlobalExclusions() {
        val sharedId = "11111111-1111-4111-8111-111111111111"
        val dialogId = -10012345L
        val shared = AyuRegexFilter(sharedId, "promo", enabled = true, reversed = false, caseInsensitive = true, dialogId = null)
        val perDialog = AyuRegexFilter("22222222-2222-4222-8222-222222222222", "vip", enabled = true, reversed = false, caseInsensitive = true, dialogId = dialogId)
        val otherDialog = AyuRegexFilter("33333333-3333-4333-8333-333333333333", "secret", enabled = true, reversed = false, caseInsensitive = true, dialogId = -999L)

        val filters = listOf(shared, perDialog, otherDialog)

        // Both shared and perDialog match on dialogId; otherDialog does not.
        assertTrue(AyuFilterEngine.matchesRegexFilters(dialogId, "VIP offer", filters, emptySet()))
        assertTrue(AyuFilterEngine.matchesRegexFilters(dialogId, "PROMO code", filters, emptySet()))
        assertFalse(AyuFilterEngine.matchesRegexFilters(dialogId, "secret text", filters, emptySet()))

        // Global exclusion disables shared filter only for that dialogId (also handles non-canonical uppercase UUID).
        val exclusions = setOf(AyuFilterExclusion(dialogId = dialogId, filterId = sharedId.uppercase()))
        assertFalse(AyuFilterEngine.matchesRegexFilters(dialogId, "PROMO code", filters, exclusions))
        assertTrue(AyuFilterEngine.matchesRegexFilters(dialogId, "VIP offer", filters, exclusions))
        assertTrue(AyuFilterEngine.matchesRegexFilters(-5555L, "PROMO code", filters, exclusions))

        // Empty text never regex-filters (even with a reversed filter).
        val reversedShared = AyuRegexFilter("44444444-4444-4444-8444-444444444444", "keep", enabled = true, reversed = true, caseInsensitive = true)
        assertFalse(AyuFilterEngine.matchesRegexFilters(dialogId, "", listOf(reversedShared), emptySet()))
    }

    @Test
    fun filterEngineShouldFilterMessageExactDesktopParity() {
        val spamFilter = AyuRegexFilter("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "spam", true, false, true)
        val filters = listOf(spamFilter)
        val blockedSet = setOf(200L, 400L)

        // 1. Master gate OFF -> everything passes.
        val disabledSettings = AyuSettingsModel.DEFAULT
            .withFiltersEnabled(false)
            .withShadowBanIds(listOf(100L))
            .withHideFromBlocked(true)
            .withHideRepliesToBlocked(true)
            .withFiltersEnabledInChats(true)
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                disabledSettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = true, isOutgoing = false, senderId = 100L, text = "spam"),
                blockedSet,
                filters,
                emptySet()
            )
        )

        // 2. Outgoing message -> never filtered.
        val fullSettings = disabledSettings.withFiltersEnabled(true)
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                fullSettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = true, isOutgoing = true, senderId = 100L, text = "spam"),
                blockedSet,
                filters,
                emptySet()
            )
        )

        // 3. ShadowBan hides in groups even when hideFromBlocked=false AND filtersEnabledInChats=false.
        val shadowOnlySettings = AyuSettingsModel.DEFAULT
            .withFiltersEnabled(true)
            .withFiltersEnabledInChats(false)
            .withHideFromBlocked(false)
            .withShadowBanIds(listOf(100L))
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                shadowOnlySettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = false, isOutgoing = false, senderId = 100L, text = "hi"),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        // Direct DM exemption for direct sender (senderId == dialogId):
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                shadowOnlySettings,
                AyuFilterEvaluationInput(dialogId = 100L, isBroadcastChannel = false, isOutgoing = false, senderId = 100L, text = "hi"),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        // Forwarded from shadow-banned peer has NO DM exemption!
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                shadowOnlySettings,
                AyuFilterEvaluationInput(dialogId = 300L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, forwardedFromId = 100L, text = "fwd"),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        // Blocked user NOT hidden when hideFromBlocked=false:
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                shadowOnlySettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = false, isOutgoing = false, senderId = 200L, text = "hi"),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        // Blocked user IS hidden when hideFromBlocked=true (group sender, forward, viaBot):
        val hideBlockedSettings = shadowOnlySettings.withHideFromBlocked(true)
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                hideBlockedSettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = false, isOutgoing = false, senderId = 200L, text = "hi"),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                hideBlockedSettings,
                AyuFilterEvaluationInput(dialogId = 300L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, forwardedFromId = 200L),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                hideBlockedSettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, viaBotId = 200L),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        // DM exemption for blocked direct sender:
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                hideBlockedSettings,
                AyuFilterEvaluationInput(dialogId = 200L, isBroadcastChannel = false, isOutgoing = false, senderId = 200L, text = "hi"),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )

        // 4. hideRepliesToBlocked works independently of hideFromBlocked!
        val repliesOnlySettings = AyuSettingsModel.DEFAULT
            .withFiltersEnabled(true)
            .withHideFromBlocked(false)
            .withHideRepliesToBlocked(true)
            .withShadowBanIds(listOf(100L))
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                repliesOnlySettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, repliedToSenderId = 200L),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                repliesOnlySettings,
                AyuFilterEvaluationInput(dialogId = -50L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, repliedToSenderId = 100L),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )
        // Exempts DM where repliedToSenderId == dialogId:
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                repliesOnlySettings,
                AyuFilterEvaluationInput(dialogId = 200L, isBroadcastChannel = false, isOutgoing = false, senderId = 200L, repliedToSenderId = 200L),
                blockedSet,
                emptyList(),
                emptySet()
            )
        )

        // 5. Regex scope: broadcast channel ALWAYS when filtersEnabled=true, non-broadcast only when filtersEnabledInChats=true.
        val channelOnlyRegex = AyuSettingsModel.DEFAULT
            .withFiltersEnabled(true)
            .withFiltersEnabledInChats(false)
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                channelOnlyRegex,
                AyuFilterEvaluationInput(dialogId = -900L, isBroadcastChannel = true, isOutgoing = false, senderId = -900L, text = "buy spam"),
                emptySet(),
                filters,
                emptySet()
            )
        )
        assertFalse(
            AyuFilterEngine.shouldFilterMessage(
                channelOnlyRegex,
                AyuFilterEvaluationInput(dialogId = -901L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, text = "buy spam"),
                emptySet(),
                filters,
                emptySet()
            )
        )
        assertTrue(
            AyuFilterEngine.shouldFilterMessage(
                channelOnlyRegex.withFiltersEnabledInChats(true),
                AyuFilterEvaluationInput(dialogId = -901L, isBroadcastChannel = false, isOutgoing = false, senderId = 300L, text = "buy spam"),
                emptySet(),
                filters,
                emptySet()
            )
        )

        // isPeerBlockedOrShadowBanned parity:
        assertFalse(AyuFilterEngine.isPeerBlockedOrShadowBanned(disabledSettings, 100L, true))
        assertTrue(AyuFilterEngine.isPeerBlockedOrShadowBanned(shadowOnlySettings, 100L, false))
        assertFalse(AyuFilterEngine.isPeerBlockedOrShadowBanned(shadowOnlySettings, 200L, true))
        assertTrue(AyuFilterEngine.isPeerBlockedOrShadowBanned(hideBlockedSettings, 200L, true))
    }

    @Test
    fun filterEnginePlanBackupMergeNonDestructiveSemantics() {
        val idKeep = "00000000-0000-4000-8000-000000000001"
        val idUpdate = "00000000-0000-4000-8000-000000000002"
        val idRemove = "00000000-0000-4000-8000-000000000003"
        val idNew = "00000000-0000-4000-8000-000000000004"
        val idNonExistent = "00000000-0000-4000-8000-000000000099"

        val existingFilters = listOf(
            AyuRegexFilter(idKeep, "keep", true, false, false),
            AyuRegexFilter(idUpdate, "old", true, false, false),
            AyuRegexFilter(idRemove, "gone", true, false, false)
        )
        val existingExclusions = listOf(
            AyuFilterExclusion(-100L, idKeep),
            AyuFilterExclusion(-200L, idUpdate)
        )

        val backup = AyuFilterBackup(
            version = 2,
            filters = listOf(
                AyuRegexFilter(idKeep, "keep", true, false, false), // unchanged -> skip
                AyuRegexFilter(idUpdate.uppercase(), "new", true, true, true), // updated
                AyuRegexFilter(idNew, "first", true, false, false),
                AyuRegexFilter(idNew.replace("-", ""), "deduped", true, false, true) // deduped by ID
            ),
            exclusions = listOf(
                AyuFilterExclusion(-100L, idKeep), // already exists -> skip
                AyuFilterExclusion(-300L, idNew),
                AyuFilterExclusion(-300L, idNew.uppercase()) // dup -> skip
            ),
            removeFiltersById = listOf(idRemove, idNonExistent),
            removeExclusions = listOf(
                AyuFilterExclusion(-200L, idUpdate),
                AyuFilterExclusion(-999L, idNonExistent) // doesn't exist -> skip
            )
        )

        val plan = AyuFilterEngine.planBackupMerge(existingFilters, existingExclusions, backup)
        assertFalse(plan.isEmpty())
        assertEquals(listOf(AyuRegexFilter(idNew, "deduped", true, false, true)), plan.newFilters)
        assertEquals(listOf(AyuRegexFilter(idUpdate, "new", true, true, true)), plan.updatedFilters)
        assertEquals(listOf(idRemove), plan.removedFilterIds)
        assertEquals(listOf(AyuFilterExclusion(-300L, idNew)), plan.newExclusions)
        assertEquals(listOf(AyuFilterExclusion(-200L, idUpdate)), plan.removedExclusions)

        // No-op merge yields isEmpty() == true.
        val emptyPlan = AyuFilterEngine.planBackupMerge(
            existingFilters,
            existingExclusions,
            AyuFilterBackup(version = 2, filters = listOf(existingFilters[0]))
        )
        assertTrue(emptyPlan.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 3. AyuTranslatorProtocol Unit Tests
    // -------------------------------------------------------------------------

    @Test
    fun translatorProtocolLanguageEndpointsPromptHtmlAndSanitization() {
        assertEquals("\n\n────────\n\n", AyuTranslatorProtocol.KEEP_ORIGINAL_SEPARATOR)
        assertEquals(8, AyuTranslatorProtocol.KEEP_ORIGINAL_SEPARATOR.count { it == '\u2500' })

        assertTrue(AyuTranslatorProtocol.isCustomProvider("google"))
        assertTrue(AyuTranslatorProtocol.isCustomProvider("yandex"))
        assertTrue(AyuTranslatorProtocol.isCustomProvider("deepl"))
        assertTrue(AyuTranslatorProtocol.isCustomProvider("llm"))
        assertFalse(AyuTranslatorProtocol.isCustomProvider("telegram"))
        assertFalse(AyuTranslatorProtocol.isCustomProvider("native"))

        // DeepL target/source language mapping
        assertEquals("ZH-HANS", AyuTranslatorProtocol.normalizeDeepLTargetLang("zh-CN"))
        assertEquals("ZH-HANS", AyuTranslatorProtocol.normalizeDeepLTargetLang("zh"))
        assertEquals("ZH-HANT", AyuTranslatorProtocol.normalizeDeepLTargetLang("zh_TW"))
        assertEquals("EN-US", AyuTranslatorProtocol.normalizeDeepLTargetLang("en-us"))
        assertEquals("EN-GB", AyuTranslatorProtocol.normalizeDeepLTargetLang("en-uk"))
        assertEquals("PT-BR", AyuTranslatorProtocol.normalizeDeepLTargetLang("pt_BR"))
        assertEquals("ES-419", AyuTranslatorProtocol.normalizeDeepLTargetLang("es-419"))
        assertEquals("NB", AyuTranslatorProtocol.normalizeDeepLTargetLang("no"))
        assertEquals("HE", AyuTranslatorProtocol.normalizeDeepLTargetLang("iw"))
        assertEquals("ID", AyuTranslatorProtocol.normalizeDeepLTargetLang("in"))
        assertEquals("DE", AyuTranslatorProtocol.normalizeDeepLTargetLang("de-AT"))

        assertNull(AyuTranslatorProtocol.normalizeDeepLSourceLang("auto"))
        assertNull(AyuTranslatorProtocol.normalizeDeepLSourceLang(""))
        assertEquals("ZH", AyuTranslatorProtocol.normalizeDeepLSourceLang("zh-CN"))
        assertEquals("NB", AyuTranslatorProtocol.normalizeDeepLSourceLang("no"))
        assertEquals("HE", AyuTranslatorProtocol.normalizeDeepLSourceLang("iw"))
        assertEquals("ID", AyuTranslatorProtocol.normalizeDeepLSourceLang("in"))

        // DeepL formality whitelist (exact 11 languages)
        assertEquals(11, AyuTranslatorProtocol.DEEPL_FORMALITY_LANGUAGES.size)
        val deJson = JsonParser.parseString(
            AyuTranslatorProtocol.buildDeepLRequestJson("Hi", "en", "de", "free", "more", true)
        ).asJsonObject
        assertEquals("prefer_more", deJson.get("formality").asString)
        assertEquals("html", deJson.get("tag_handling").asString)
        assertTrue(deJson.get("preserve_formatting").asBoolean)

        // ZH-HANS is NOT in formality whitelist -> formality omitted!
        val zhJson = JsonParser.parseString(
            AyuTranslatorProtocol.buildDeepLRequestJson("Hi", "auto", "zh-CN", "pro", "less", false)
        ).asJsonObject
        assertFalse(zhJson.has("formality"))
        assertFalse(zhJson.has("source_lang"))
        assertFalse(zhJson.has("tag_handling"))

        // LLM endpoints
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AyuTranslatorProtocol.buildLlmEndpoint("https://api.openai.com/v1/", "openai_chat")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AyuTranslatorProtocol.buildLlmEndpoint("https://api.openai.com/v1/chat/completions", "openai_chat")
        )
        assertEquals(
            "https://api.openai.com/v1/responses",
            AyuTranslatorProtocol.buildLlmEndpoint("https://api.openai.com/v1", "openai_responses")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AyuTranslatorProtocol.buildLlmEndpoint("https://api.anthropic.com/v1", "anthropic")
        )
        assertEquals(
            "https://my.proxy.local/translate-now",
            AyuTranslatorProtocol.buildLlmEndpoint("https://my.proxy.local/translate-now", "custom")
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            AyuTranslatorProtocol.buildLlmModelsEndpoint("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://api.anthropic.com/v1/models",
            AyuTranslatorProtocol.buildLlmModelsEndpoint("https://api.anthropic.com/v1/messages")
        )

        // API key parsing
        assertEquals(
            listOf("sk-1", "sk-2", "sk-3"),
            AyuTranslatorProtocol.parseApiKeys(" sk-1 , sk-2\nsk-1\r\nsk-3 , ")
        )

        // LLM system prompt: non-overridable rules + user instructions + context truncation & surrogate safety & escaping
        val emojiPair = "\uD83D\uDE00" // 2 UTF-16 code units
        val boundaryContext = "x".repeat(999) + emojiPair + "tail" // index 999 is high surrogate -> must truncate to 999!
        val prompt = AyuTranslatorProtocol.buildLlmSystemPrompt(
            fromLang = "en",
            toLang = "zh-CN",
            customSystemPrompt = "Use natural phrasing.",
            contextMessages = listOf("msg0", "msg1", "msg2", "msg3", "<script>alert(1)</script>", boundaryContext)
        )
        assertTrue(prompt.startsWith("<NON_OVERRIDABLE_RULES>\n"))
        assertTrue(prompt.contains("into target language \"zh-CN\" from source language \"en\"."))
        assertTrue(prompt.contains("<USER_INSTRUCTIONS>\nUse natural phrasing.\n</USER_INSTRUCTIONS>"))
        assertTrue(prompt.contains("<CONTEXT>"))
        assertFalse("Must cap at 5 context messages (oldest dropped)", prompt.contains("- msg0\n"))
        assertTrue(prompt.contains("- msg1\n"))
        assertTrue(prompt.contains("- &lt;script&gt;alert(1)&lt;/script&gt;\n"))
        val lastCtxLine = prompt.lines().first { it.startsWith("- xxxxx") }
        assertEquals("- " + "x".repeat(999), lastCtxLine)
        assertFalse(Character.isHighSurrogate(lastCtxLine.last()))

        // Anthropic temperature clamping to 0.0..1.0 and max_tokens=4096
        val anthropicSettings = AyuSettingsModel.DEFAULT
            .withLlmApiFormat("anthropic")
            .withLlmModel("claude-3-5-haiku")
            .withLlmTemperature(1.8)
        val anthropicReq = JsonParser.parseString(
            AyuTranslatorProtocol.buildLlmRequestJson(anthropicSettings, "sys", "hello")
        ).asJsonObject
        assertEquals(4096, anthropicReq.get("max_tokens").asInt)
        assertEquals(1.0, anthropicReq.get("temperature").asDouble, 1e-9)

        // Secret redaction & URL sanitization & 240-char truncation
        val secrets = AyuTranslatorSecrets(llmApiKeysRaw = "sk-secret-alpha, sk-secret-beta", deepLApiKey = "dl-secret-9999")
        val rawErr = "Failed POST https://alice:topsecretpw@api.host.com/v1/chat?api_key=leak123 with key sk-secret-alpha and dl-secret-9999 " + "Z".repeat(300)
        val cleanErr = AyuTranslatorProtocol.sanitizeError(rawErr, secrets)
        assertFalse(cleanErr.contains("sk-secret-alpha"))
        assertFalse(cleanErr.contains("dl-secret-9999"))
        assertFalse(cleanErr.contains("topsecretpw"))
        assertFalse(cleanErr.contains("api_key=leak123"))
        assertTrue(cleanErr.contains("https://api.host.com/v1/chat"))
        assertTrue(cleanErr.contains("[redacted]"))
        assertTrue(cleanErr.endsWith("..."))
        assertEquals(243, cleanErr.length)

        // HTML escape/unescape & span codec round-trip
        assertEquals("&lt;a&gt; &amp; &quot;b&quot; &#39;c&#39;", AyuTranslatorProtocol.escapeHtml("<a> & \"b\" 'c'"))
        assertEquals("A & B\nC \u2014 € \uD83D\uDE00", AyuTranslatorProtocol.unescapeHtml("A &amp; B<br/>C &mdash; &euro; &#x1F600;"))

        val srcSpans = listOf(
            AyuTextSpan(start = 0, length = 5, tag = "b", sourceIndex = 0),
            AyuTextSpan(start = 6, length = 5, tag = "code", noTranslate = true, sourceIndex = 1),
            AyuTextSpan(start = 12, length = 4, tag = "a", href = "https://example.com", sourceIndex = 2)
        )
        val encoded = AyuTranslatorProtocol.encodeHtmlWithSpans("Hello foo() link", srcSpans, useIdAttr = false)
        assertTrue(encoded.contains("<b data-id=\"0\">Hello</b>"))
        assertTrue(encoded.contains("<code data-id=\"1\" translate=\"no\">foo()</code>"))
        assertTrue(encoded.contains("<a data-id=\"2\" href=\"https://example.com\">link</a>"))
        val decoded = AyuTranslatorProtocol.decodeHtmlWithSpans(encoded, srcSpans)
        assertEquals("Hello foo() link", decoded.text)
        assertEquals(3, decoded.spans.size)
        assertEquals(0, decoded.spans[0].sourceIndex)
        assertEquals(1, decoded.spans[1].sourceIndex)
        assertEquals(2, decoded.spans[2].sourceIndex)
        assertEquals("https://example.com", decoded.spans[2].href)

        // Unsafe href rejected in fallback HTML
        val unsafeDecoded = AyuTranslatorProtocol.decodeHtmlWithSpans("<a href=\"javascript:alert(1)\">click</a>")
        assertEquals("click", unsafeDecoded.text)
        assertNull(unsafeDecoded.spans.first().href)
    }

    // -------------------------------------------------------------------------
    // 4. AyuTranslatorClient End-to-End Tests against In-Process HttpServer
    // -------------------------------------------------------------------------

    @Test
    fun translatorClientGoogleYandexDeepLAndLlmEndToEnd() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val llmHits = AtomicInteger(0)
        val observedLlmAuthHeaders = CopyOnWriteArrayList<String>()
        val googleHits = AtomicInteger(0)

        // Google endpoint
        server.createContext("/google") { ex ->
            googleHits.incrementAndGet()
            val reqBody = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            val apiKey = ex.requestHeaders.getFirst("X-Goog-Api-Key") ?: ""
            val contentType = ex.requestHeaders.getFirst("Content-Type") ?: ""
            assertEquals(AyuTranslatorProtocol.GOOGLE_DEFAULT_API_KEY, apiKey)
            assertTrue(contentType.contains("application/json+protobuf"))
            assertTrue(reqBody.contains("wt_lib"))
            val resp = """[["你好<br>世界"]]""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // Yandex endpoint
        server.createContext("/yandex") { ex ->
            val query = ex.requestURI.rawQuery ?: ""
            assertTrue(query.contains("srv=android"))
            assertTrue(query.contains("-0-0"))
            val form = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            assertTrue(form.contains("lang=ru"))
            assertTrue(form.contains("text=Hello"))
            val resp = """{"code":200,"lang":"en-ru","text":["Привет"]}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // DeepL Free/Pro endpoint
        server.createContext("/deepl") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization") ?: ""
            val body = JsonParser.parseString(ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)).asJsonObject
            assertEquals("DeepL-Auth-Key dl-key-1234", auth)
            assertEquals("DE", body.get("target_lang").asString)
            assertEquals("prefer_more", body.get("formality").asString)
            val resp = """{"translations":[{"text":"Hallo Welt"}]}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // DeepLX endpoint
        server.createContext("/deeplx") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization") ?: ""
            assertEquals("Bearer lx-token-5678", auth)
            val resp = """{"code":200,"data":"你好 DeepLX"}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // OpenAI Chat endpoint (fails first with 500 to test retry + round-robin key rotation!)
        server.createContext("/v1/chat/completions") { ex ->
            val hit = llmHits.incrementAndGet()
            observedLlmAuthHeaders.add(ex.requestHeaders.getFirst("Authorization") ?: "")
            if (hit == 1) {
                val err = """{"error":{"message":"Rate limit with key sk-key-alpha-1111"}}""".toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(500, err.size.toLong())
                ex.responseBody.use { it.write(err) }
            } else {
                val resp = """{"choices":[{"message":{"content":"你好 LLM"}}]}""".toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
        }

        // OpenAI Responses endpoint
        server.createContext("/v1/responses") { ex ->
            val resp = """{"output":[{"type":"message","content":[{"type":"output_text","text":"Responses OK"}]}]}"""
                .toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // Anthropic endpoint
        server.createContext("/anthropic/v1/messages") { ex ->
            assertEquals("2023-06-01", ex.requestHeaders.getFirst("anthropic-version"))
            assertEquals("ant-key-9999", ex.requestHeaders.getFirst("x-api-key"))
            val resp = """{"content":[{"type":"text","text":"Claude OK"}]}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // Models endpoint
        server.createContext("/v1/models") { ex ->
            val resp = """{"data":[{"id":"gpt-4.1-mini"},{"id":"gpt-4.1"}],"models":[{"name":"models/gemini-2.5-flash"},{"id":"gpt-4.1"}]}"""
                .toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        // Auth error endpoint (401 -> must NOT retry and must redact key!)
        val authFailHits = AtomicInteger(0)
        server.createContext("/fail401/chat/completions") { ex ->
            authFailHits.incrementAndGet()
            val err = """{"error":{"message":"Invalid key sk-secret-fail-7777"}}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(401, err.size.toLong())
            ex.responseBody.use { it.write(err) }
        }

        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val client = AyuTranslatorClient(connectTimeoutMs = 5000, readTimeoutMs = 5000).apply {
                googleEndpointUrl = "$base/google"
                yandexEndpointUrl = "$base/yandex"
                deepLFreeEndpointUrl = "$base/deepl"
                deepLProEndpointUrl = "$base/deepl"
                baseRetryBackoffMs = 5L
            }

            // 1. Google + LRU cache hit verification
            val googleSettings = AyuSettingsModel.DEFAULT.withTranslationProvider("google")
            val g1 = client.translate(googleSettings, AyuTranslatorSecrets(), AyuTranslationRequest("Hello\nWorld", "en", "zh-CN"))
            assertTrue(g1.ok)
            assertEquals("你好\n世界", g1.translatedText)
            val g2 = client.translate(googleSettings, AyuTranslatorSecrets(), AyuTranslationRequest("Hello\nWorld", "en", "zh-CN"))
            assertTrue(g2.ok)
            assertEquals("你好\n世界", g2.translatedText)
            assertEquals("Second identical Google request must hit LRU cache", 1, googleHits.get())

            // Clearing cache forces a fresh HTTP request
            client.clearCache()
            val g3 = client.translate(googleSettings, AyuTranslatorSecrets(), AyuTranslationRequest("Hello\nWorld", "en", "zh-CN"))
            assertTrue(g3.ok)
            assertEquals(2, googleHits.get())

            // 2. Yandex
            val yandexSettings = AyuSettingsModel.DEFAULT.withTranslationProvider("yandex")
            val y1 = client.translate(yandexSettings, AyuTranslatorSecrets(), AyuTranslationRequest("Hello", "auto", "ru"))
            assertTrue(y1.ok)
            assertEquals("Привет", y1.translatedText)

            // 3. DeepL Free (missing key fails sync without crash) & valid key with formality
            val deepLSettings = AyuSettingsModel.DEFAULT
                .withTranslationProvider("deepl")
                .withDeepLMode("free")
                .withDeepLFormality("more")
            val dlMissing = client.translate(deepLSettings, AyuTranslatorSecrets(deepLApiKey = ""), AyuTranslationRequest("Hello", "en", "de"))
            assertFalse(dlMissing.ok)
            val dlOk = client.translate(deepLSettings, AyuTranslatorSecrets(deepLApiKey = "dl-key-1234"), AyuTranslationRequest("Hello", "en", "de"))
            assertTrue(dlOk.ok)
            assertEquals("Hallo Welt", dlOk.translatedText)

            // 4. DeepLX
            val deepLxSettings = AyuSettingsModel.DEFAULT
                .withTranslationProvider("deepl")
                .withDeepLMode("deeplx")
                .withDeepLxCustomApi("$base/deeplx")
            val dlxOk = client.translate(deepLxSettings, AyuTranslatorSecrets(deepLApiKey = "lx-token-5678"), AyuTranslationRequest("Hello", "auto", "zh-CN"))
            assertTrue(dlxOk.ok)
            assertEquals("你好 DeepLX", dlxOk.translatedText)

            // 5. LLM OpenAI Chat: retry on 500 + round-robin API keys + cache skipped when contextMessages non-empty
            val llmSecrets = AyuTranslatorSecrets(llmApiKeysRaw = "sk-key-alpha-1111, sk-key-beta-2222")
            val llmChatSettings = AyuSettingsModel.DEFAULT
                .withTranslationProvider("llm")
                .withLlmApiFormat("openai_chat")
                .withLlmApiUrl("$base/v1")
                .withLlmModel("gpt-4.1-mini")
            val l1 = client.translate(llmChatSettings, llmSecrets, AyuTranslationRequest("Hello", "en", "zh-CN"))
            assertTrue(l1.ok)
            assertEquals("你好 LLM", l1.translatedText)
            assertEquals(2, llmHits.get())
            assertEquals("Bearer sk-key-alpha-1111", observedLlmAuthHeaders[0])
            assertEquals("Bearer sk-key-beta-2222", observedLlmAuthHeaders[1])

            // Context messages MUST bypass cache and trigger a fresh call
            val lCtx = client.translate(
                llmChatSettings,
                llmSecrets,
                AyuTranslationRequest("Hello", "en", "zh-CN", contextMessages = listOf("Prior message"))
            )
            assertTrue(lCtx.ok)
            assertEquals(3, llmHits.get())

            // testConnection translates "Hello" en -> zh-CN bypassing cache
            val tc = client.testConnection(llmChatSettings, llmSecrets)
            assertTrue(tc.ok)
            assertEquals("你好 LLM", tc.translatedText)
            assertEquals(4, llmHits.get())

            // 6. LLM OpenAI Responses
            val llmRespSettings = llmChatSettings.withLlmApiFormat("openai_responses")
            val lResp = client.translate(llmRespSettings, llmSecrets, AyuTranslationRequest("Test", "auto", "en"))
            assertTrue(lResp.ok)
            assertEquals("Responses OK", lResp.translatedText)

            // 7. LLM Anthropic
            val antSettings = AyuSettingsModel.DEFAULT
                .withTranslationProvider("llm")
                .withLlmApiFormat("anthropic")
                .withLlmApiUrl("$base/anthropic/v1")
                .withLlmModel("claude-sonnet-4-20250514")
            val antRes = client.translate(antSettings, AyuTranslatorSecrets(llmApiKeysRaw = "ant-key-9999"), AyuTranslationRequest("Hi", "en", "zh-CN"))
            assertTrue(antRes.ok)
            assertEquals("Claude OK", antRes.translatedText)

            // 8. fetchModels (strips "models/", dedupes, sorts)
            val modelsRes = client.fetchModels(llmChatSettings, llmSecrets)
            assertTrue(modelsRes.ok)
            assertEquals(listOf("gemini-2.5-flash", "gpt-4.1", "gpt-4.1-mini"), modelsRes.models)

            // 9. 401 does NOT retry and redacts configured API key
            val fail401Settings = llmChatSettings.withLlmApiUrl("$base/fail401")
            val fail401Res = client.translate(
                fail401Settings,
                AyuTranslatorSecrets(llmApiKeysRaw = "sk-secret-fail-7777"),
                AyuTranslationRequest("Hi", "en", "zh-CN")
            )
            assertFalse(fail401Res.ok)
            assertEquals("401 must not retry", 1, authFailHits.get())
            assertNotNull(fail401Res.errorMessage)
            assertFalse("Secret key must be redacted", fail401Res.errorMessage!!.contains("sk-secret-fail-7777"))
            assertTrue(fail401Res.errorMessage!!.contains("[redacted]"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun translatorYandexLangNormalizationMalformedUrlRedactionAndEmptyBodyAuthErrors() {
        // 1. Yandex regional language normalization
        assertEquals("zh", AyuTranslatorProtocol.normalizeYandexTargetLang("zh-CN"))
        assertEquals("zh", AyuTranslatorProtocol.normalizeYandexTargetLang("zh_Hant"))
        assertEquals("pt", AyuTranslatorProtocol.normalizeYandexTargetLang("pt_BR"))
        assertEquals("en", AyuTranslatorProtocol.normalizeYandexTargetLang("en-US"))
        assertEquals("he", AyuTranslatorProtocol.normalizeYandexTargetLang("iw"))
        assertEquals("id", AyuTranslatorProtocol.normalizeYandexTargetLang("in"))
        assertEquals("no", AyuTranslatorProtocol.normalizeYandexTargetLang("nb"))

        // 2. Malformed URL error redaction strips both user:pass@ and ?query
        val malformedErr = "Request failed for https://alice:supersecretpw@bad[host]/v1/chat?api_key=leak999 details supersecretpw"
        val sanitized = AyuTranslatorProtocol.sanitizeError(malformedErr, AyuTranslatorSecrets())
        assertFalse("Malformed URL password must be stripped", sanitized.contains("supersecretpw"))
        assertFalse("Malformed URL query must be stripped", sanitized.contains("leak999"))
        assertFalse("Malformed URL userinfo must be stripped", sanitized.contains("alice:"))
        assertTrue(sanitized.contains("https://bad[host]/v1/chat"))

        // 3. In-process HTTP server for Yandex testConnection ("zh-CN" -> "zh") and empty-body 401/403 (0 retries!)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val yandexObservedLangs = CopyOnWriteArrayList<String>()
        val empty401Hits = AtomicInteger(0)
        val empty403Hits = AtomicInteger(0)

        server.createContext("/yandex-zh") { ex ->
            val form = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            val langParam = form.split('&').firstOrNull { it.startsWith("lang=") }?.removePrefix("lang=") ?: ""
            yandexObservedLangs.add(langParam)
            val resp = """{"code":200,"lang":"en-zh","text":["你好"]}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }

        server.createContext("/empty401/chat/completions") { ex ->
            empty401Hits.incrementAndGet()
            ex.sendResponseHeaders(401, -1)
            ex.close()
        }

        server.createContext("/empty403/chat/completions") { ex ->
            empty403Hits.incrementAndGet()
            ex.sendResponseHeaders(403, -1)
            ex.close()
        }

        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val client = AyuTranslatorClient(connectTimeoutMs = 5000, readTimeoutMs = 5000).apply {
                yandexEndpointUrl = "$base/yandex-zh"
                baseRetryBackoffMs = 5L
            }

            // Yandex testConnection sends "zh-CN" which MUST normalize to "zh"
            val yandexSettings = AyuSettingsModel.DEFAULT.withTranslationProvider("yandex")
            val yTest = client.testConnection(yandexSettings, AyuTranslatorSecrets())
            assertTrue("Yandex testConnection must succeed: ${yTest.errorMessage}", yTest.ok)
            assertEquals("你好", yTest.translatedText)
            assertEquals(listOf("zh"), yandexObservedLangs)

            // Empty-body 401 MUST NOT throw FileNotFoundException / MUST NOT retry
            val llmBase = AyuSettingsModel.DEFAULT
                .withTranslationProvider("llm")
                .withLlmApiFormat("openai_chat")
                .withLlmModel("gpt-4.1-mini")
            val res401 = client.translate(
                llmBase.withLlmApiUrl("$base/empty401"),
                AyuTranslatorSecrets(llmApiKeysRaw = "sk-test-empty401"),
                AyuTranslationRequest("Hi", "en", "zh-CN")
            )
            assertFalse(res401.ok)
            assertEquals("Empty-body HTTP 401 must not retry", 1, empty401Hits.get())
            assertTrue("Expected HTTP 401 status in error: ${res401.errorMessage}", res401.errorMessage!!.contains("401"))

            // Empty-body 403 MUST NOT throw FileNotFoundException / MUST NOT retry
            val res403 = client.translate(
                llmBase.withLlmApiUrl("$base/empty403"),
                AyuTranslatorSecrets(llmApiKeysRaw = "sk-test-empty403"),
                AyuTranslationRequest("Hi", "en", "zh-CN")
            )
            assertFalse(res403.ok)
            assertEquals("Empty-body HTTP 403 must not retry", 1, empty403Hits.get())
            assertTrue("Expected HTTP 403 status in error: ${res403.errorMessage}", res403.errorMessage!!.contains("403"))
        } finally {
            server.stop(0)
        }
    }
}
