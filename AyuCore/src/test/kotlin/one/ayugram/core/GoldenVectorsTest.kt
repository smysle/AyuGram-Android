package one.ayugram.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

class GoldenVectorsTest {

    companion object {
        private lateinit var specDir: File
        private lateinit var goldenRoot: JsonObject
        private lateinit var urlHygieneSpec: JsonObject
        private lateinit var settingsSchema: JsonObject

        @JvmStatic
        @BeforeClass
        fun loadSpecs() {
            val configured = System.getProperty("ayu.coreSpecDir")
            specDir = if (!configured.isNullOrBlank()) {
                File(configured)
            } else {
                File("../docs/core-spec")
            }
            assertTrue("core-spec dir must exist: ${specDir.absolutePath}", specDir.isDirectory)

            goldenRoot = readJson("golden-vectors.v1.json")
            urlHygieneSpec = readJson("url-hygiene.v1.json")
            settingsSchema = readJson("settings-backup.v1.schema.json")
        }

        private fun readJson(filename: String): JsonObject {
            val file = File(specDir, filename)
            assertTrue("Spec file must exist: ${file.absolutePath}", file.isFile)
            val content = file.readText(StandardCharsets.UTF_8)
            return JsonParser.parseString(content).asJsonObject
        }
    }

    @Test
    fun specConstantsMatchUrlHygieneAndSettingsSchemas() {
        val tracking = urlHygieneSpec.getAsJsonObject("trackingParams")
        val specExact = tracking.getAsJsonArray("exact").map { it.asString }.toSet()
        val specPrefixes = tracking.getAsJsonArray("prefixes").map { it.asString }
        assertEquals(25, specExact.size)
        assertEquals(specExact, AyuUrlHygiene.EXACT_TRACKING_PARAMS)
        assertEquals(9, specPrefixes.size)
        assertEquals(specPrefixes, AyuUrlHygiene.TRACKING_PARAM_PREFIXES)

        val authBypass = urlHygieneSpec.getAsJsonObject("authBypass")
        assertEquals(
            authBypass.getAsJsonArray("urlSubstringsCaseInsensitive").map { it.asString },
            AyuUrlHygiene.AUTH_BYPASS_URL_SUBSTRINGS
        )
        assertEquals(
            authBypass.getAsJsonArray("pathAndFirstSubdomainTokens").map { it.asString }.toSet(),
            AyuUrlHygiene.AUTH_BYPASS_TOKENS
        )
        assertEquals(
            authBypass.getAsJsonArray("signedQueryParams").map { it.asString }.toSet(),
            AyuUrlHygiene.SIGNED_QUERY_PARAMS
        )

        val unsafeSchemes = urlHygieneSpec.getAsJsonObject("unsafeSchemes")
        assertEquals(
            unsafeSchemes.getAsJsonArray("externalBlockedSchemes").map { it.asString }.toSet(),
            AyuUrlHygiene.EXTERNAL_BLOCKED_SCHEMES
        )
        assertEquals(
            unsafeSchemes.getAsJsonArray("regexReplacementUnsafePrefixes").map { it.asString },
            AyuUrlHygiene.REGEX_REPLACEMENT_UNSAFE_PREFIXES
        )

        val specDefaultRules = urlHygieneSpec.getAsJsonArray("defaultLinkPreviewRules").map { el ->
            val o = el.asJsonObject
            LinkPreviewRule(
                match = o.get("match").asString,
                replacement = o.get("replacement").asString,
                isRegex = o.get("isRegex").asBoolean,
                enabled = o.get("enabled").asBoolean
            )
        }
        assertEquals(6, specDefaultRules.size)
        assertEquals(specDefaultRules, AyuUrlHygiene.DEFAULT_LINK_PREVIEW_RULES)

        val specSecretBlocklist = settingsSchema.getAsJsonArray("x-ayu-secret-blocklist").map { it.asString }.toSet()
        assertEquals(10, specSecretBlocklist.size)
        assertEquals(specSecretBlocklist, AyuBackupCodec.FORBIDDEN_SECRET_KEYS)
    }

    @Test
    fun ghostModeActiveVectors() {
        val cases = goldenRoot.getAsJsonArray("ghostModeActive")
        assertTrue("Expected ghostModeActive cases", cases.size() >= 11)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val input = c.getAsJsonObject("input")
            val expected = c.getAsJsonObject("expected")

            val useGlobal = input.get("useGlobalGhostMode").asBoolean
            val accountUserId = input.get("accountUserId").asString
            val accountsObj = input.getAsJsonObject("accounts")
            val accounts = LinkedHashMap<String, AyuGhostAccountSettings>()
            for ((key, value) in accountsObj.entrySet()) {
                accounts[key] = AyuBackupCodec.decodeGhostAccountSettings(value.asJsonObject)
            }

            val config = AyuGhostConfig(useGlobalGhostMode = useGlobal, accounts = accounts)
            assertEquals("[$id] resolvedAccountKey", expected.get("resolvedAccountKey").asString, config.resolvedAccountKey(accountUserId))
            assertEquals("[$id] isGhostModeActive", expected.get("isGhostModeActive").asBoolean, config.isGhostModeActive(accountUserId))
            assertEquals("[$id] isUseScheduledMessages", expected.get("isUseScheduledMessages").asBoolean, config.isUseScheduledMessages(accountUserId))
            assertEquals("[$id] shouldSendWithoutSound", expected.get("shouldSendWithoutSound").asBoolean, config.shouldSendWithoutSound(accountUserId))
        }
    }

    @Test
    fun settingsSecretStrippingVectors() {
        val section = goldenRoot.getAsJsonObject("settingsDiffBackup")
        val forbidden = section.getAsJsonArray("forbiddenSecretKeys").map { it.asString }.toSet()
        assertEquals(forbidden, AyuBackupCodec.FORBIDDEN_SECRET_KEYS)

        val cases = section.getAsJsonArray("secretStrippingCases")
        assertTrue(cases.size() >= 1)
        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val input = c.getAsJsonObject("input")
            val expected = c.getAsJsonObject("expected")

            val actual = AyuBackupCodec.stripSecretsFromObject(input)
            assertEquals("[$id] recursive secret stripping mismatch", expected, actual)
            assertNoForbiddenKeysAnywhere(id, actual)
        }
    }

    @Test
    fun settingsDiffExportVectors() {
        val section = goldenRoot.getAsJsonObject("settingsDiffBackup")
        val cases = section.getAsJsonArray("diffExportCases")
        assertTrue(cases.size() >= 3)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val overrides = c.getAsJsonObject("overrides")
            val expectedEnvelope = c.getAsJsonObject("expectedEnvelope")

            val actualEnvelope = AyuBackupCodec.exportDiffEnvelopeFromOverrides(overrides)
            assertEquals("[$id] diff export envelope mismatch", expectedEnvelope, actualEnvelope)
            assertNoForbiddenKeysAnywhere(id, actualEnvelope)
        }
    }

    @Test
    fun settingsImportVectors() {
        val section = goldenRoot.getAsJsonObject("settingsDiffBackup")
        val cases = section.getAsJsonArray("importCases")
        assertTrue(cases.size() >= 12)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val inputJson = c.get("inputJson").asString
            val expectValid = c.get("expectValid").asBoolean

            val result = AyuBackupCodec.importJson(inputJson)
            assertEquals("[$id] expectValid mismatch (error=${result.error})", expectValid, result.valid)
            if (!expectValid) continue

            val settings = result.settings
            assertNotNull("[$id] expected non-null settings", settings)
            settings!!

            if (c.has("expectedApplied")) {
                val expectedApplied = c.getAsJsonObject("expectedApplied")
                for ((key, expectedVal) in expectedApplied.entrySet()) {
                    assertSettingFieldEquals(id, settings, key, expectedVal)
                }
            }

            if (c.has("expectedGhost")) {
                val expectedGhost = c.getAsJsonObject("expectedGhost")
                for ((accountId, ghostExpectedEl) in expectedGhost.entrySet()) {
                    val actualGhost = settings.ghostModeSettings[accountId]
                    assertNotNull("[$id] missing ghost settings for account $accountId", actualGhost)
                    actualGhost!!
                    for ((fieldKey, fieldExpectedVal) in ghostExpectedEl.asJsonObject.entrySet()) {
                        assertGhostFieldEquals(id, accountId, actualGhost, fieldKey, fieldExpectedVal)
                    }
                }
            }

            // Re-exporting imported settings must never contain forbidden secret keys.
            assertNoForbiddenKeysAnywhere(id, AyuBackupCodec.exportDiffEnvelope(settings))
        }
    }

    @Test
    fun settingsImportRejectsOversizedPayload() {
        val huge = "{\"schemaVersion\":1,\"settings\":{\"monoFont\":\"" + "a".repeat(AyuBackupCodec.MAX_IMPORT_BYTES + 16) + "\"}}"
        val result = AyuBackupCodec.importJson(huge)
        assertFalse("Payload > 5 MiB must be rejected", result.valid)
    }

    @Test
    fun urlHygieneStripTrackingParamsVectors() {
        val cases = goldenRoot.getAsJsonObject("urlHygiene").getAsJsonArray("stripTrackingParams")
        assertTrue(cases.size() >= 19)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val input = c.get("input").asString
            val expected = c.get("expected").asString

            assertEquals("[$id]", expected, AyuUrlHygiene.stripTrackingParams(input))
        }
    }

    @Test
    fun urlHygieneRewriteLinkPreviewUrlVectors() {
        val cases = goldenRoot.getAsJsonObject("urlHygiene").getAsJsonArray("rewriteLinkPreviewUrl")
        assertTrue(cases.size() >= 18)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val useDefaults = c.get("useDefaultRules").asBoolean
            val rules = if (useDefaults) {
                AyuUrlHygiene.DEFAULT_LINK_PREVIEW_RULES
            } else {
                c.getAsJsonArray("rules").map { rEl ->
                    val r = rEl.asJsonObject
                    LinkPreviewRule(
                        match = r.get("match").asString,
                        replacement = r.get("replacement").asString,
                        isRegex = r.get("isRegex").asBoolean,
                        enabled = r.get("enabled").asBoolean
                    )
                }
            }
            val input = c.get("input").asString
            val expected = c.get("expected").asString

            assertEquals("[$id]", expected, AyuUrlHygiene.rewriteLinkPreviewUrl(input, rules))
        }
    }

    @Test
    fun urlHygieneUnsafeExternalUrlVectors() {
        val cases = goldenRoot.getAsJsonObject("urlHygiene").getAsJsonArray("unsafeExternalUrl")
        assertTrue(cases.size() >= 12)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val url = c.get("url").asString
            val expectedUnsafe = c.get("expectedUnsafe").asBoolean

            assertEquals("[$id] $url", expectedUnsafe, AyuUrlHygiene.isUnsafeExternalUrl(url))
        }
    }

    @Test
    fun urlHygieneEditorWireFormatVectors() {
        val cases = goldenRoot.getAsJsonObject("urlHygiene").getAsJsonArray("editorWireFormat")
        assertTrue(cases.size() >= 3)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val input = c.get("input").asString
            val expectValid = c.get("expectValid").asBoolean
            val expectedErrorLine = c.get("expectedErrorLine").asInt
            val expectedRules = c.getAsJsonArray("expectedRules").map { rEl ->
                val r = rEl.asJsonObject
                LinkPreviewRule(
                    match = r.get("match").asString,
                    replacement = r.get("replacement").asString,
                    isRegex = r.get("isRegex").asBoolean,
                    enabled = r.get("enabled").asBoolean
                )
            }

            val actual = AyuUrlHygiene.parseLinkPreviewRules(input)
            assertEquals("[$id] valid", expectValid, actual.valid)
            assertEquals("[$id] errorLine", expectedErrorLine, actual.errorLine)
            assertEquals("[$id] rules", expectedRules, actual.rules)
        }
    }

    @Test
    fun filtersBackupV2RoundTripVectors() {
        val section = goldenRoot.getAsJsonObject("filtersBackupV2")
        val cases = section.getAsJsonArray("roundTripCases")
        assertTrue(cases.size() >= 2)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val payload = c.getAsJsonObject("payload")
            val expectedHexList = c.getAsJsonArray("expectedUuidHexByFilterIndex").map { it.asString }

            val importResult = AyuFilterBackupCodec.importJson(payload.toString())
            assertTrue("[$id] import must succeed: ${importResult.error}", importResult.accepted)
            val backup = importResult.backup!!
            assertEquals("[$id] filter count", expectedHexList.size, backup.filters.size)
            for (idx in expectedHexList.indices) {
                assertEquals("[$id] uuid hex at $idx", expectedHexList[idx], backup.filters[idx].idHex())
            }

            val exported = AyuFilterBackupCodec.exportJsonObject(backup)
            assertEquals("[$id] round-trip JSON equality", payload, exported)
        }
    }

    @Test
    fun filtersBackupV2ValidationVectors() {
        val section = goldenRoot.getAsJsonObject("filtersBackupV2")
        val cases = section.getAsJsonArray("validationCases")
        assertTrue(cases.size() >= 3)

        for (caseEl in cases) {
            val c = caseEl.asJsonObject
            val id = c.get("id").asString
            val inputJson = c.get("inputJson").asString
            val expectAccepted = c.get("expectAccepted").asBoolean
            val expectedFilterCount = c.get("expectedFilterCount").asInt

            val result = AyuFilterBackupCodec.importJson(inputJson)
            assertEquals("[$id] expectAccepted", expectAccepted, result.accepted)
            if (!expectAccepted) continue

            val backup = result.backup!!
            assertEquals("[$id] expectedFilterCount", expectedFilterCount, backup.filters.size)

            if (c.has("expectedCanonicalIds")) {
                val expectedIds = c.getAsJsonArray("expectedCanonicalIds").map { it.asString }
                val exported = AyuFilterBackupCodec.exportJsonObject(backup)
                val actualIds = exported.getAsJsonArray("filters").map { it.asJsonObject.get("id").asString }
                assertEquals("[$id] expectedCanonicalIds", expectedIds, actualIds)
            }
        }
    }

    private fun assertNoForbiddenKeysAnywhere(caseId: String, element: JsonElement) {
        when {
            element.isJsonObject -> {
                for ((key, value) in element.asJsonObject.entrySet()) {
                    assertFalse(
                        "[$caseId] forbidden secret key '$key' leaked",
                        key in AyuBackupCodec.FORBIDDEN_SECRET_KEYS
                    )
                    assertNoForbiddenKeysAnywhere(caseId, value)
                }
            }
            element.isJsonArray -> {
                for (item in element.asJsonArray) {
                    assertNoForbiddenKeysAnywhere(caseId, item)
                }
            }
        }
    }

    private fun assertSettingFieldEquals(
        caseId: String,
        s: AyuSettingsModel,
        key: String,
        expected: JsonElement
    ) {
        when (key) {
            "filtersEnabled" -> assertEquals("[$caseId].$key", expected.asBoolean, s.filtersEnabled)
            "stripUrlTrackingParams" -> assertEquals("[$caseId].$key", expected.asBoolean, s.stripUrlTrackingParams)
            "translationProvider" -> assertEquals("[$caseId].$key", expected.asString, s.translationProvider)
            "llmApiFormat" -> assertEquals("[$caseId].$key", expected.asString, s.llmApiFormat)
            "llmTemperature" -> assertEquals("[$caseId].$key", expected.asDouble, s.llmTemperature, 1e-9)
            "showPeerId" -> assertEquals("[$caseId].$key", expected.asInt, s.showPeerId)
            "messageBubbleRadius" -> assertEquals("[$caseId].$key", expected.asInt, s.messageBubbleRadius)
            "avatarCorners" -> assertEquals("[$caseId].$key", expected.asInt, s.avatarCorners)
            "saveDeletedMessages" -> assertEquals("[$caseId].$key", expected.asBoolean, s.saveDeletedMessages)
            "wideMultiplier" -> assertEquals("[$caseId].$key", expected.asDouble, s.wideMultiplier, 1e-9)
            else -> throw AssertionError("[$caseId] Unmapped assertion key in test: $key")
        }
    }

    private fun assertGhostFieldEquals(
        caseId: String,
        accountId: String,
        g: AyuGhostAccountSettings,
        key: String,
        expected: JsonElement
    ) {
        when (key) {
            "sendReadMessages" -> assertEquals("[$caseId].ghost[$accountId].$key", expected.asBoolean, g.sendReadMessages)
            "sendReadStories" -> assertEquals("[$caseId].ghost[$accountId].$key", expected.asBoolean, g.sendReadStories)
            "sendOnlinePackets" -> assertEquals("[$caseId].ghost[$accountId].$key", expected.asBoolean, g.sendOnlinePackets)
            "sendUploadProgress" -> assertEquals("[$caseId].ghost[$accountId].$key", expected.asBoolean, g.sendUploadProgress)
            "sendOfflinePacketAfterOnline" -> assertEquals("[$caseId].ghost[$accountId].$key", expected.asBoolean, g.sendOfflinePacketAfterOnline)
            "sendWithoutSound" -> assertEquals("[$caseId].ghost[$accountId].$key", expected.asInt, g.sendWithoutSound)
            else -> throw AssertionError("[$caseId] Unmapped ghost assertion key: $key")
        }
    }
}
