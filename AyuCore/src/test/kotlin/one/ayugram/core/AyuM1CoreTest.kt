package one.ayugram.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AyuM1CoreTest {

    @Test
    fun withGhostModeEnabledTogglesAllUnlockedFlagsAndPreservesExtras() {
        val base = AyuGhostAccountSettings(
            markReadAfterAction = false,
            useScheduledMessages = true,
            sendWithoutSound = SendWithoutSoundOption.IN_GHOST_MODE.wireValue,
            suggestGhostModeBeforeViewingStory = false
        )

        val enabled = base.withGhostModeEnabled(true)
        assertFalse(enabled.sendReadMessages)
        assertFalse(enabled.sendReadStories)
        assertFalse(enabled.sendOnlinePackets)
        assertFalse(enabled.sendUploadProgress)
        assertTrue(enabled.sendOfflinePacketAfterOnline)
        assertTrue(enabled.isGhostModeActive())
        assertTrue(enabled.isUiMasterSwitchChecked())
        assertTrue(enabled.isUseScheduledMessages())
        assertTrue(enabled.shouldSendWithoutSound())

        // Extras and lock flags untouched.
        assertFalse(enabled.markReadAfterAction)
        assertTrue(enabled.useScheduledMessages)
        assertEquals(SendWithoutSoundOption.IN_GHOST_MODE.wireValue, enabled.sendWithoutSound)
        assertFalse(enabled.suggestGhostModeBeforeViewingStory)

        val disabled = enabled.withGhostModeEnabled(false)
        assertTrue(disabled.sendReadMessages)
        assertTrue(disabled.sendReadStories)
        assertTrue(disabled.sendOnlinePackets)
        assertTrue(disabled.sendUploadProgress)
        assertFalse(disabled.sendOfflinePacketAfterOnline)
        assertFalse(disabled.isGhostModeActive())
        assertFalse(disabled.isUiMasterSwitchChecked())
        assertEquals(base, disabled)
    }

    @Test
    fun withGhostModeEnabledRespectsEachIndividualLockedFlag() {
        // Test all 32 lock bitmasks (2^5) to guarantee exact Desktop parity.
        for (mask in 0 until 32) {
            val lockRead = (mask and 1) != 0
            val lockStories = (mask and 2) != 0
            val lockOnline = (mask and 4) != 0
            val lockUpload = (mask and 8) != 0
            val lockOffline = (mask and 16) != 0

            val initial = AyuGhostAccountSettings(
                sendReadMessages = true,
                sendReadStories = true,
                sendOnlinePackets = true,
                sendUploadProgress = true,
                sendOfflinePacketAfterOnline = false,
                sendReadMessagesLocked = lockRead,
                sendReadStoriesLocked = lockStories,
                sendOnlinePacketsLocked = lockOnline,
                sendUploadProgressLocked = lockUpload,
                sendOfflinePacketAfterOnlineLocked = lockOffline
            )

            val enabled = initial.withGhostModeEnabled(true)
            assertEquals("mask=$mask read", lockRead, enabled.sendReadMessages)
            assertEquals("mask=$mask stories", lockStories, enabled.sendReadStories)
            assertEquals("mask=$mask online", lockOnline, enabled.sendOnlinePackets)
            assertEquals("mask=$mask upload", lockUpload, enabled.sendUploadProgress)
            assertEquals("mask=$mask offline", !lockOffline, enabled.sendOfflinePacketAfterOnline)

            // Locks themselves are never changed.
            assertEquals(lockRead, enabled.sendReadMessagesLocked)
            assertEquals(lockStories, enabled.sendReadStoriesLocked)
            assertEquals(lockOnline, enabled.sendOnlinePacketsLocked)
            assertEquals(lockUpload, enabled.sendUploadProgressLocked)
            assertEquals(lockOffline, enabled.sendOfflinePacketAfterOnlineLocked)

            // Ghost mode is always active after enabling all unlocked flags.
            assertTrue("mask=$mask must be active", enabled.isGhostModeActive())

            // UI master switch is checked iff at least 1 flag is unlocked (mask != 31).
            assertEquals("mask=$mask UI master check", mask != 31, enabled.isUiMasterSwitchChecked())

            // Turning OFF restores unlocked flags back to non-ghost state while keeping locked values.
            val disabled = enabled.withGhostModeEnabled(false)
            assertTrue(disabled.sendReadMessages)
            assertTrue(disabled.sendReadStories)
            assertTrue(disabled.sendOnlinePackets)
            assertTrue(disabled.sendUploadProgress)
            assertFalse(disabled.sendOfflinePacketAfterOnline)
            assertEquals("mask=$mask active when disabled", mask == 31, disabled.isGhostModeActive())
            assertFalse("mask=$mask UI switch unchecked when disabled", disabled.isUiMasterSwitchChecked())
        }
    }

    @Test
    fun isUiMasterSwitchCheckedHandlesPartialAndAllLockedCases() {
        val partialGhost = AyuGhostAccountSettings(
            sendReadMessages = false,
            sendReadStories = true,
            sendOnlinePackets = false,
            sendUploadProgress = false,
            sendOfflinePacketAfterOnline = true
        )
        assertFalse(partialGhost.isGhostModeActive())
        assertFalse(partialGhost.isUiMasterSwitchChecked())

        // Locking the single non-ghost flag makes all unlocked flags in ghost state.
        val lockedNonGhost = partialGhost.copy(sendReadStoriesLocked = true)
        assertTrue(lockedNonGhost.isGhostModeActive())
        assertTrue(lockedNonGhost.isUiMasterSwitchChecked())

        // All 5 flags locked: isGhostModeActive() is true, UI master switch is false (Desktop parity).
        val allLockedDefaultValues = AyuGhostAccountSettings(
            sendReadMessagesLocked = true,
            sendReadStoriesLocked = true,
            sendOnlinePacketsLocked = true,
            sendUploadProgressLocked = true,
            sendOfflinePacketAfterOnlineLocked = true
        )
        assertTrue(allLockedDefaultValues.isGhostModeActive())
        assertFalse(allLockedDefaultValues.isUiMasterSwitchChecked())

        val allLockedGhostValues = allLockedDefaultValues.copy(
            sendReadMessages = false,
            sendReadStories = false,
            sendOnlinePackets = false,
            sendUploadProgress = false,
            sendOfflinePacketAfterOnline = true
        )
        assertTrue(allLockedGhostValues.isGhostModeActive())
        assertFalse(allLockedGhostValues.isUiMasterSwitchChecked())
    }

    @Test
    fun ghostConfigWithAccountSettingsAndGhostModeEnabledCleansDefaults() {
        val globalConfig = AyuGhostConfig(useGlobalGhostMode = true)
        val enabledGlobal = globalConfig.withAccountGhostModeEnabled("123456", true)
        assertTrue(enabledGlobal.accounts.containsKey(AyuGhostConfig.GLOBAL_ACCOUNT_KEY))
        assertFalse(enabledGlobal.accounts.containsKey("123456"))
        assertTrue(enabledGlobal.isGhostModeActive("123456"))
        assertTrue(enabledGlobal.isGhostModeActive("999999"))

        // Disabling back to default removes the map entry to keep backup diff clean.
        val disabledGlobal = enabledGlobal.withAccountGhostModeEnabled("123456", false)
        assertTrue(disabledGlobal.accounts.isEmpty())
        assertFalse(disabledGlobal.isGhostModeActive("123456"))

        // Per-account mode stores independently under each accountUserId.
        val perAccount = AyuGhostConfig(useGlobalGhostMode = false)
            .withAccountGhostModeEnabled("1001", true)
            .withAccountSettings("1002", AyuGhostAccountSettings(useScheduledMessages = true))

        assertTrue(perAccount.isGhostModeActive("1001"))
        assertFalse(perAccount.isGhostModeActive("1002"))
        assertTrue(perAccount.resolveAccount("1002").useScheduledMessages)

        // Resetting account 1002 back to default removes only 1002.
        val cleaned = perAccount.withAccountSettings("1002", AyuGhostAccountSettings.DEFAULT)
        assertTrue(cleaned.accounts.containsKey("1001"))
        assertNull(cleaned.accounts["1002"])

        // Invalid sendWithoutSound gets normalized when storing.
        val normalized = AyuGhostConfig(useGlobalGhostMode = false)
            .withAccountSettings("1003", AyuGhostAccountSettings(sendWithoutSound = 99))
        assertTrue(normalized.accounts.isEmpty())
    }

    @Test
    fun evaluateRequestCoversEveryKindAndFlag() {
        val defaultSettings = AyuGhostAccountSettings.DEFAULT
        val fullGhost = AyuGhostAccountSettings.DEFAULT.withGhostModeEnabled(true)

        // With default settings (all send* = true), every request is allowed.
        for (kind in GhostRequestKind.entries) {
            assertEquals("default $kind", GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(defaultSettings, kind))
        }

        // With full ghost mode active:
        assertEquals(GhostDecision.BLOCK_WITH_ERROR, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.READ_HISTORY))
        assertEquals(GhostDecision.BLOCK_WITH_ERROR, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.READ_MESSAGE_CONTENTS))
        assertEquals(
            GhostDecision.ALLOW,
            AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.READ_MESSAGE_CONTENTS, isBypassed = false, isContentPassthrough = true)
        )
        assertEquals(GhostDecision.BLOCK_WITH_ERROR, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.READ_STORIES))
        assertEquals(GhostDecision.BLOCK_WITH_BOOL_TRUE, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.SET_TYPING))
        assertEquals(GhostDecision.FORCE_OFFLINE, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.UPDATE_STATUS_ONLINE))
        assertEquals(GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.UPDATE_STATUS_OFFLINE))
        assertEquals(GhostDecision.DISABLE_VIEW_INCREMENT, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.GET_MESSAGES_VIEWS))
        assertEquals(GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(fullGhost, GhostRequestKind.OTHER))

        // Bypass overrides every request kind to ALLOW.
        for (kind in GhostRequestKind.entries) {
            assertEquals(
                "bypassed $kind",
                GhostDecision.ALLOW,
                AyuGhostPolicy.evaluateRequest(fullGhost, kind, isBypassed = true)
            )
        }

        // Individual flag isolation checks:
        val onlyNoStories = defaultSettings.copy(sendReadStories = false)
        assertEquals(GhostDecision.BLOCK_WITH_ERROR, AyuGhostPolicy.evaluateRequest(onlyNoStories, GhostRequestKind.READ_STORIES))
        assertEquals(GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(onlyNoStories, GhostRequestKind.READ_HISTORY))

        val onlyNoTyping = defaultSettings.copy(sendUploadProgress = false)
        assertEquals(GhostDecision.BLOCK_WITH_BOOL_TRUE, AyuGhostPolicy.evaluateRequest(onlyNoTyping, GhostRequestKind.SET_TYPING))
        assertEquals(GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(onlyNoTyping, GhostRequestKind.UPDATE_STATUS_ONLINE))

        val onlyNoOnline = defaultSettings.copy(sendOnlinePackets = false)
        assertEquals(GhostDecision.FORCE_OFFLINE, AyuGhostPolicy.evaluateRequest(onlyNoOnline, GhostRequestKind.UPDATE_STATUS_ONLINE))
        assertEquals(GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(onlyNoOnline, GhostRequestKind.SET_TYPING))

        val onlyNoRead = defaultSettings.copy(sendReadMessages = false)
        assertEquals(GhostDecision.BLOCK_WITH_ERROR, AyuGhostPolicy.evaluateRequest(onlyNoRead, GhostRequestKind.READ_HISTORY))
        assertEquals(GhostDecision.DISABLE_VIEW_INCREMENT, AyuGhostPolicy.evaluateRequest(onlyNoRead, GhostRequestKind.GET_MESSAGES_VIEWS))
        assertEquals(GhostDecision.ALLOW, AyuGhostPolicy.evaluateRequest(onlyNoRead, GhostRequestKind.READ_STORIES))
    }

    @Test
    fun computeScheduleDateHandlesDefaultVoiceProxyAndClamp() {
        val now = 1_700_000_000
        assertEquals(now + 12, AyuGhostPolicy.computeScheduleDate(now))
        assertEquals(now + 12, AyuGhostPolicy.computeScheduleDate(now, AyuGhostPolicy.DEFAULT_SCHEDULE_DELAY_SECONDS, false))
        assertEquals(now + 15, AyuGhostPolicy.computeScheduleDate(now, AyuGhostPolicy.DEFAULT_SCHEDULE_DELAY_SECONDS, true))

        assertEquals(now + 17, AyuGhostPolicy.computeScheduleDate(now, AyuGhostPolicy.VOICE_SCHEDULE_DELAY_SECONDS, false))
        assertEquals(now + 21, AyuGhostPolicy.computeScheduleDate(now, AyuGhostPolicy.VOICE_SCHEDULE_DELAY_SECONDS, true))

        // Exact multiples of 5 have no extra rounding bump: 10 * 1.2 = 12.
        assertEquals(now + 12, AyuGhostPolicy.computeScheduleDate(now, 10, true))
        // Non-positive delays clamp to at least +1s.
        assertEquals(now + 1, AyuGhostPolicy.computeScheduleDate(now, 0, false))
        assertEquals(now + 1, AyuGhostPolicy.computeScheduleDate(now, 0, true))
        assertEquals(now + 1, AyuGhostPolicy.computeScheduleDate(now, -5, false))
        assertEquals(now + 1, AyuGhostPolicy.computeScheduleDate(now, -5, true))
    }

    @Test
    fun computeEffectiveNotifyMatchesDesktopInversionSemantics() {
        val never = AyuGhostAccountSettings(sendWithoutSound = SendWithoutSoundOption.NEVER.wireValue)
        assertTrue(AyuGhostPolicy.computeEffectiveNotify(never, true))
        assertFalse(AyuGhostPolicy.computeEffectiveNotify(never, false))

        val inGhostInactive = AyuGhostAccountSettings(sendWithoutSound = SendWithoutSoundOption.IN_GHOST_MODE.wireValue)
        assertTrue(AyuGhostPolicy.computeEffectiveNotify(inGhostInactive, true))
        assertFalse(AyuGhostPolicy.computeEffectiveNotify(inGhostInactive, false))

        val inGhostActive = inGhostInactive.withGhostModeEnabled(true)
        assertFalse(AyuGhostPolicy.computeEffectiveNotify(inGhostActive, true))
        assertTrue(AyuGhostPolicy.computeEffectiveNotify(inGhostActive, false))

        val always = AyuGhostAccountSettings(sendWithoutSound = SendWithoutSoundOption.ALWAYS.wireValue)
        assertFalse(AyuGhostPolicy.computeEffectiveNotify(always, true))
        assertTrue(AyuGhostPolicy.computeEffectiveNotify(always, false))
    }

    @Test
    fun shouldSuggestGhostBeforeStoryEvaluatesAllFiveConditions() {
        val defaultSettings = AyuGhostAccountSettings.DEFAULT
        assertTrue(AyuGhostPolicy.shouldSuggestGhostBeforeStory(defaultSettings, isOwnStory = false))
        assertFalse(AyuGhostPolicy.shouldSuggestGhostBeforeStory(defaultSettings, isOwnStory = true))
        assertFalse(
            AyuGhostPolicy.shouldSuggestGhostBeforeStory(
                defaultSettings.copy(suggestGhostModeBeforeViewingStory = false),
                isOwnStory = false
            )
        )
        assertFalse(
            AyuGhostPolicy.shouldSuggestGhostBeforeStory(
                defaultSettings.copy(sendReadStories = false),
                isOwnStory = false
            )
        )
        assertFalse(
            AyuGhostPolicy.shouldSuggestGhostBeforeStory(
                defaultSettings.copy(sendReadStoriesLocked = true),
                isOwnStory = false
            )
        )
        assertFalse(
            AyuGhostPolicy.shouldSuggestGhostBeforeStory(
                defaultSettings.withGhostModeEnabled(true),
                isOwnStory = false
            )
        )
    }

    @Test
    fun normalizeDialogIdMatchesCoreSpecAndHandlesEncrypted() {
        assertEquals(123456L, AyuHistoryPolicy.normalizeDialogId(123456L, isUser = true))
        assertEquals(123456L, AyuHistoryPolicy.normalizeDialogId(-123456L, isUser = true))
        assertEquals(-987654L, AyuHistoryPolicy.normalizeDialogId(987654L, isUser = false))
        assertEquals(-987654L, AyuHistoryPolicy.normalizeDialogId(-987654L, isUser = false))
        assertEquals(0L, AyuHistoryPolicy.normalizeDialogId(0L, isUser = true))
        assertEquals(0L, AyuHistoryPolicy.normalizeDialogId(0L, isUser = false))

        val encryptedId = 0x4000000000000000L or 42L
        assertEquals(encryptedId, AyuHistoryPolicy.normalizeDialogId(encryptedId, isUser = true, isEncrypted = true))
        assertEquals(encryptedId, AyuHistoryPolicy.normalizeDialogId(encryptedId, isUser = false, isEncrypted = true))
    }

    @Test
    fun shouldSaveDeletedMessageChecksAllFilters() {
        val defaults = AyuSettingsModel.DEFAULT
        assertTrue(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults,
                isBotDialog = false,
                isEphemeral = false,
                hasTtl = false,
                isScheduled = false,
                forbidsSaving = false
            )
        )
        assertFalse(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults.withSaveDeletedMessages(false),
                isBotDialog = false,
                isEphemeral = false,
                hasTtl = false,
                isScheduled = false,
                forbidsSaving = false
            )
        )
        assertFalse(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults,
                isBotDialog = true,
                isEphemeral = false,
                hasTtl = false,
                isScheduled = false,
                forbidsSaving = false
            )
        )
        assertTrue(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults.withSaveForBots(true),
                isBotDialog = true,
                isEphemeral = false,
                hasTtl = false,
                isScheduled = false,
                forbidsSaving = false
            )
        )
        assertFalse(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults,
                isBotDialog = false,
                isEphemeral = true,
                hasTtl = false,
                isScheduled = false,
                forbidsSaving = false
            )
        )
        assertFalse(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults,
                isBotDialog = false,
                isEphemeral = false,
                hasTtl = true,
                isScheduled = false,
                forbidsSaving = false
            )
        )
        assertFalse(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults,
                isBotDialog = false,
                isEphemeral = false,
                hasTtl = false,
                isScheduled = true,
                forbidsSaving = false
            )
        )
        assertFalse(
            AyuHistoryPolicy.shouldSaveDeletedMessage(
                settings = defaults,
                isBotDialog = false,
                isEphemeral = false,
                hasTtl = false,
                isScheduled = false,
                forbidsSaving = true
            )
        )
    }

    @Test
    fun shouldSaveEditedMessageChecksAllGuardsAndDedupRules() {
        val defaults = AyuSettingsModel.DEFAULT

        // Standard text edit saves.
        assertTrue(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "hello",
                newText = "hello world",
                sameEntities = true,
                sameMedia = true
            )
        )
        // Formatting/entity-only change saves.
        assertTrue(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "hello",
                newText = "hello",
                sameEntities = false,
                sameMedia = true
            )
        )
        // Media replacement with empty caption saves.
        assertTrue(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = null,
                newText = "",
                sameEntities = true,
                sameMedia = false
            )
        )
        // Adding caption to empty text without changing media skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = null,
                newText = "added caption",
                sameEntities = true,
                sameMedia = true
            )
        )
        // Identical text, entities, and media skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "same",
                newText = "same",
                sameEntities = true,
                sameMedia = true
            )
        )
        // Disabled setting skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults.withSaveMessagesHistory(false),
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true
            )
        )
        // Own outgoing message skips (Desktop parity).
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = true,
                isEditHide = false,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true
            )
        )
        // edit_hide skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = true,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true
            )
        )
        // Ephemeral message skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = true,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true
            )
        )
        // Bot dialog respects saveForBots.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true,
                isBotDialog = true,
                hasTtl = false,
                forbidsSaving = false
            )
        )
        assertTrue(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults.withSaveForBots(true),
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true,
                isBotDialog = true,
                hasTtl = false,
                forbidsSaving = false
            )
        )
        // TTL / self-destructing message skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true,
                isBotDialog = false,
                hasTtl = true,
                forbidsSaving = false
            )
        )
        // Content-protected (noforwards) message skips.
        assertFalse(
            AyuHistoryPolicy.shouldSaveEditedMessage(
                settings = defaults,
                isOutgoingSelf = false,
                isEditHide = false,
                isEphemeral = false,
                oldText = "a",
                newText = "b",
                sameEntities = true,
                sameMedia = true,
                isBotDialog = false,
                hasTtl = false,
                forbidsSaving = true
            )
        )
    }

    @Test
    fun formatMarksTrimAndFallbackCorrectly() {
        assertEquals(0.7f, AyuHistoryPolicy.DELETED_MESSAGE_ALPHA, 0.0001f)
        assertEquals("🧹", AyuHistoryPolicy.formatDeletedTimePrefix(AyuSettingsModel.DEFAULT))
        assertEquals("DEL", AyuHistoryPolicy.formatDeletedTimePrefix(AyuSettingsModel.DEFAULT.withDeletedMark("  DEL  ")))
        assertEquals("", AyuHistoryPolicy.formatDeletedTimePrefix(AyuSettingsModel.DEFAULT.withDeletedMark("   ")))

        // Default "edited" (any case/whitespace) falls back to localized label.
        assertEquals("已编辑", AyuHistoryPolicy.formatEditedLabel(AyuSettingsModel.DEFAULT, "已编辑"))
        assertEquals("已编辑", AyuHistoryPolicy.formatEditedLabel(AyuSettingsModel.DEFAULT.withEditedMark("  EDITED "), "已编辑"))
        assertEquals("已编辑", AyuHistoryPolicy.formatEditedLabel(AyuSettingsModel.DEFAULT.withEditedMark("   "), "已编辑"))
        assertEquals("✏️", AyuHistoryPolicy.formatEditedLabel(AyuSettingsModel.DEFAULT.withEditedMark(" ✏️ "), "已编辑"))
    }

    @Test
    fun ghostAccountSettingsPerFieldWithHelpersMutateOnlyTargetField() {
        val updated = AyuGhostAccountSettings.DEFAULT
            .withSendReadMessages(false)
            .withSendReadStories(false)
            .withSendOnlinePackets(false)
            .withSendUploadProgress(false)
            .withSendOfflinePacketAfterOnline(true)
            .withMarkReadAfterAction(false)
            .withUseScheduledMessages(true)
            .withSendWithoutSound(SendWithoutSoundOption.ALWAYS.wireValue)
            .withSuggestGhostModeBeforeViewingStory(false)
            .withSendReadMessagesLocked(true)
            .withSendReadStoriesLocked(true)
            .withSendOnlinePacketsLocked(true)
            .withSendUploadProgressLocked(true)
            .withSendOfflinePacketAfterOnlineLocked(true)

        assertFalse(updated.sendReadMessages)
        assertFalse(updated.sendReadStories)
        assertFalse(updated.sendOnlinePackets)
        assertFalse(updated.sendUploadProgress)
        assertTrue(updated.sendOfflinePacketAfterOnline)
        assertFalse(updated.markReadAfterAction)
        assertTrue(updated.useScheduledMessages)
        assertEquals(SendWithoutSoundOption.ALWAYS.wireValue, updated.sendWithoutSound)
        assertFalse(updated.suggestGhostModeBeforeViewingStory)
        assertTrue(updated.sendReadMessagesLocked)
        assertTrue(updated.sendReadStoriesLocked)
        assertTrue(updated.sendOnlinePacketsLocked)
        assertTrue(updated.sendUploadProgressLocked)
        assertTrue(updated.sendOfflinePacketAfterOnlineLocked)

        // Single-field helper preserves all other fields.
        val flippedSingle = updated.withSendReadMessages(true)
        assertTrue(flippedSingle.sendReadMessages)
        assertEquals(updated.copy(sendReadMessages = true), flippedSingle)
    }
}
