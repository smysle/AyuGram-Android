package one.ayugram.core

import java.util.Collections

data class AyuMessageShotSettings(
    val showBackground: Boolean = true,
    val showDate: Boolean = false,
    val showReactions: Boolean = false,
    val showHeaderDecorations: Boolean = true,
    val showColorfulReplies: Boolean = true,
    val revealSpoilers: Boolean = true,
    val embeddedThemeType: Int = -1,
    val embeddedThemeAccentColor: Long = 0L,
    val cloudThemeId: Long = 0L,
    val cloudThemeAccessHash: Long = 0L,
    val cloudThemeDocumentId: Long = 0L,
    val cloudThemeTitle: String = "",
    val cloudThemeAccountId: Long = 0L
) {
    fun validated(): AyuMessageShotSettings {
        val validThemeType = embeddedThemeType in -1..3
        return copy(
            embeddedThemeType = if (validThemeType) embeddedThemeType else -1,
            embeddedThemeAccentColor = if (validThemeType && embeddedThemeAccentColor in 0L..0xFFFFFFFFL) {
                embeddedThemeAccentColor
            } else {
                0L
            },
            cloudThemeId = if (cloudThemeId >= 0L) cloudThemeId else 0L,
            cloudThemeAccessHash = if (cloudThemeAccessHash >= 0L) cloudThemeAccessHash else 0L,
            cloudThemeDocumentId = if (cloudThemeDocumentId >= 0L) cloudThemeDocumentId else 0L,
            cloudThemeAccountId = if (cloudThemeAccountId >= 0L) cloudThemeAccountId else 0L
        )
    }

    companion object {
        @JvmField
        val DEFAULT = AyuMessageShotSettings()
    }
}

data class AyuSettingsModel(
    val ghostModeSettings: Map<String, AyuGhostAccountSettings> = emptyMap(),
    val useGlobalGhostMode: Boolean = true,

    val saveDeletedMessages: Boolean = true,
    val saveMessagesHistory: Boolean = true,
    val saveForBots: Boolean = false,
    val shadowBanIds: List<Long> = emptyList(),
    val filtersEnabled: Boolean = false,
    val filtersEnabledInChats: Boolean = false,
    val hideFromBlocked: Boolean = false,
    val hideRepliesToBlocked: Boolean = false,
    val semiTransparentDeletedMessages: Boolean = false,

    val disableAds: Boolean = true,
    val disableStories: Boolean = false,
    val disableCustomBackgrounds: Boolean = false,
    val hidePremiumStatuses: Boolean = false,
    val showOnlyAddedEmojisAndStickers: Boolean = false,
    val collapseSimilarChannels: Boolean = true,
    val hideSimilarChannels: Boolean = false,
    val messageBubbleRadius: Int = 16,
    val disableOpenLinkWarning: Boolean = false,
    val wideMultiplier: Double = 1.0,
    val spoofWebviewAsAndroid: Boolean = false,
    val increaseWebviewHeight: Boolean = false,
    val increaseWebviewWidth: Boolean = false,
    val materialSwitches: Boolean = true,
    val removeMessageTail: Boolean = false,
    val disableNotificationsDelay: Boolean = false,
    val localPremium: Boolean = false,
    val showChannelReactions: Boolean = true,
    val showGroupReactions: Boolean = true,
    val showPrivateChatReactions: Boolean = true,
    val appIcon: String = "default",
    val simpleQuotesAndReplies: Boolean = false,
    val hideFastShare: Boolean = false,
    val replaceBottomInfoWithIcons: Boolean = true,
    val deletedMark: String = "🧹",
    val editedMark: String = "edited",
    val unlimitedRecentStickers: Boolean = false,

    val showReactionsPanelInContextMenu: Int = 1,
    val showViewsPanelInContextMenu: Int = 1,
    val showHideMessageInContextMenu: Int = 0,
    val showUserMessagesInContextMenu: Int = 2,
    val showMessageDetailsInContextMenu: Int = 2,
    val showRepeatMessageInContextMenu: Int = 0,
    val showAddFilterInContextMenu: Int = 1,
    val showReminderInContextMenu: Int = 1,
    val showDeleteDownloadedInContextMenu: Int = 2,

    val showAttachButtonInMessageField: Boolean = true,
    val showCommandsButtonInMessageField: Boolean = true,
    val showEmojiButtonInMessageField: Boolean = true,
    val showMicrophoneButtonInMessageField: Boolean = true,
    val showAutoDeleteButtonInMessageField: Boolean = true,
    val showGiftButtonInMessageField: Boolean = true,
    val showAiEditorButtonInMessageField: Boolean = true,
    val showAttachPopup: Boolean = true,
    val showEmojiPopup: Boolean = true,

    val showMyProfileInDrawer: Boolean = true,
    val showBotsInDrawer: Boolean = true,
    val showNewGroupInDrawer: Boolean = true,
    val showNewChannelInDrawer: Boolean = true,
    val showContactsInDrawer: Boolean = true,
    val showCallsInDrawer: Boolean = true,
    val showSavedMessagesInDrawer: Boolean = true,
    val showLReadToggleInDrawer: Boolean = false,
    val showSReadToggleInDrawer: Boolean = true,
    val showNightModeToggleInDrawer: Boolean = true,
    val showGhostToggleInDrawer: Boolean = true,
    val showStreamerToggleInDrawer: Boolean = false,
    val showGhostToggleInTray: Boolean = true,
    val showStreamerToggleInTray: Boolean = false,

    val monoFont: String = "",
    val hideNotificationCounters: Boolean = false,
    val hideNotificationBadge: Boolean = false,
    val hideAllChatsFolder: Boolean = false,
    val channelBottomButton: Int = 2,
    val quickAdminShortcuts: Boolean = true,
    val quickAdminOnAvatarRightClick: Boolean = true,
    val disableGreetingSticker: Boolean = false,
    val showPeerId: Int = 2,
    val showMessageSeconds: Boolean = false,
    val showMessageShot: Boolean = true,
    val filterZalgo: Boolean = false,
    val stickerConfirmation: Boolean = false,
    val gifConfirmation: Boolean = false,
    val voiceConfirmation: Boolean = false,
    val roundConfirmation: Boolean = false,

    val translationProvider: String = "telegram",
    val adaptiveCoverColor: Boolean = true,
    val improveLinkPreviews: Boolean = false,
    val crashReporting: Boolean = true,
    val avatarCorners: Int = MAX_AVATAR_CORNERS,
    val singleCornerRadius: Boolean = false,
    val streamerMode: Boolean = false,
    val keepOriginalAfterTranslation: Boolean = false,

    val deepLMode: String = "free",
    val deepLFormality: String = "default",
    val deepLxCustomApi: String = "",
    val llmApiFormat: String = "openai_chat",
    val llmApiUrl: String = "https://api.openai.com/v1",
    val llmModel: String = "gpt-4.1-mini",
    val llmSystemPrompt: String = "",
    val llmTemperature: Double = 0.3,
    val llmUseContext: Boolean = false,

    val showForwardedOriginalDate: Boolean = false,
    val showPollVoteCountBeforeVote: Boolean = false,
    val blockDangerousAutoDownload: Boolean = false,
    val stripUrlTrackingParams: Boolean = false,
    val linkPreviewRules: List<LinkPreviewRule> = AyuUrlHygiene.DEFAULT_LINK_PREVIEW_RULES,
    val messageShotSettings: AyuMessageShotSettings = AyuMessageShotSettings.DEFAULT
) {
    val shadowBanIdSet: Set<Long> = if (shadowBanIds.isEmpty()) {
        Collections.emptySet()
    } else {
        Collections.unmodifiableSet(LinkedHashSet(shadowBanIds))
    }

    fun ghostConfig(): AyuGhostConfig =
        AyuGhostConfig(useGlobalGhostMode = useGlobalGhostMode, accounts = ghostModeSettings)

    fun withGhostModeSettings(settings: Map<String, AyuGhostAccountSettings>): AyuSettingsModel =
        copy(ghostModeSettings = Collections.unmodifiableMap(LinkedHashMap(settings)))

    fun withUseGlobalGhostMode(useGlobal: Boolean): AyuSettingsModel =
        copy(useGlobalGhostMode = useGlobal)

    fun withSaveDeletedMessages(enabled: Boolean): AyuSettingsModel =
        copy(saveDeletedMessages = enabled)

    fun withSaveMessagesHistory(enabled: Boolean): AyuSettingsModel =
        copy(saveMessagesHistory = enabled)

    fun withSaveForBots(enabled: Boolean): AyuSettingsModel =
        copy(saveForBots = enabled)

    fun withSemiTransparentDeletedMessages(enabled: Boolean): AyuSettingsModel =
        copy(semiTransparentDeletedMessages = enabled)

    fun withDeletedMark(mark: String): AyuSettingsModel =
        copy(deletedMark = mark)

    fun withEditedMark(mark: String): AyuSettingsModel =
        copy(editedMark = mark)

    fun withShowGhostToggleInDrawer(enabled: Boolean): AyuSettingsModel =
        copy(showGhostToggleInDrawer = enabled)

    fun withFiltersEnabled(enabled: Boolean): AyuSettingsModel =
        copy(filtersEnabled = enabled)

    fun withFiltersEnabledInChats(enabled: Boolean): AyuSettingsModel =
        copy(filtersEnabledInChats = enabled)

    fun withHideFromBlocked(enabled: Boolean): AyuSettingsModel =
        copy(hideFromBlocked = enabled)

    fun withHideRepliesToBlocked(enabled: Boolean): AyuSettingsModel =
        copy(hideRepliesToBlocked = enabled)

    fun withShadowBanIds(ids: List<Long>): AyuSettingsModel =
        copy(shadowBanIds = Collections.unmodifiableList(ids.distinct()))

    fun withTranslationProvider(provider: String): AyuSettingsModel =
        copy(translationProvider = provider)

    fun withKeepOriginalAfterTranslation(enabled: Boolean): AyuSettingsModel =
        copy(keepOriginalAfterTranslation = enabled)

    fun withDeepLMode(mode: String): AyuSettingsModel =
        copy(deepLMode = mode)

    fun withDeepLFormality(formality: String): AyuSettingsModel =
        copy(deepLFormality = formality)

    fun withDeepLxCustomApi(api: String): AyuSettingsModel =
        copy(deepLxCustomApi = api)

    fun withLlmApiFormat(format: String): AyuSettingsModel =
        copy(llmApiFormat = format)

    fun withLlmApiUrl(url: String): AyuSettingsModel =
        copy(llmApiUrl = url)

    fun withLlmModel(model: String): AyuSettingsModel =
        copy(llmModel = model)

    fun withLlmSystemPrompt(prompt: String): AyuSettingsModel =
        copy(llmSystemPrompt = prompt)

    fun withLlmTemperature(temperature: Double): AyuSettingsModel =
        copy(llmTemperature = temperature)

    fun withLlmUseContext(enabled: Boolean): AyuSettingsModel =
        copy(llmUseContext = enabled)

    fun withStripUrlTrackingParams(enabled: Boolean): AyuSettingsModel =
        copy(stripUrlTrackingParams = enabled)

    fun withImproveLinkPreviews(enabled: Boolean): AyuSettingsModel =
        copy(improveLinkPreviews = enabled)

    fun withDisableOpenLinkWarning(enabled: Boolean): AyuSettingsModel =
        copy(disableOpenLinkWarning = enabled)

    fun withLinkPreviewRules(rules: List<LinkPreviewRule>): AyuSettingsModel =
        copy(linkPreviewRules = Collections.unmodifiableList(rules.toList()))

    fun withStreamerMode(enabled: Boolean): AyuSettingsModel =
        copy(streamerMode = enabled)

    fun withShowStreamerToggleInDrawer(enabled: Boolean): AyuSettingsModel =
        copy(showStreamerToggleInDrawer = enabled)

    fun withDisableAds(enabled: Boolean): AyuSettingsModel =
        copy(disableAds = enabled)

    fun withDisableStories(enabled: Boolean): AyuSettingsModel =
        copy(disableStories = enabled)

    fun withShowPeerId(mode: Int): AyuSettingsModel =
        copy(showPeerId = mode)

    fun withShowMessageSeconds(enabled: Boolean): AyuSettingsModel =
        copy(showMessageSeconds = enabled)

    fun withShowForwardedOriginalDate(enabled: Boolean): AyuSettingsModel =
        copy(showForwardedOriginalDate = enabled)

    fun withDisableGreetingSticker(enabled: Boolean): AyuSettingsModel =
        copy(disableGreetingSticker = enabled)

    fun withHideNotificationCounters(enabled: Boolean): AyuSettingsModel =
        copy(hideNotificationCounters = enabled)

    fun withHideNotificationBadge(enabled: Boolean): AyuSettingsModel =
        copy(hideNotificationBadge = enabled)

    fun withFilterZalgo(enabled: Boolean): AyuSettingsModel =
        copy(filterZalgo = enabled)

    fun withBlockDangerousAutoDownload(enabled: Boolean): AyuSettingsModel =
        copy(blockDangerousAutoDownload = enabled)

    fun withAppIcon(icon: String): AyuSettingsModel =
        copy(appIcon = icon)

    fun validated(): AyuSettingsModel {
        val cleanedGhost = LinkedHashMap<String, AyuGhostAccountSettings>()
        for ((key, value) in ghostModeSettings) {
            if (key.isNotEmpty() && key.all { it in '0'..'9' }) {
                cleanedGhost[key] = value.validated()
            }
        }
        val cleanedLinkRules = linkPreviewRules.mapNotNull { rule ->
            val m = rule.match.trim()
            val r = rule.replacement.trim()
            if (m.isEmpty() || r.isEmpty()) null else rule.copy(match = m, replacement = r)
        }
        return copy(
            ghostModeSettings = Collections.unmodifiableMap(cleanedGhost),
            shadowBanIds = Collections.unmodifiableList(shadowBanIds.distinct()),
            messageBubbleRadius = if (messageBubbleRadius in 0..16) messageBubbleRadius else DEFAULT.messageBubbleRadius,
            wideMultiplier = if (wideMultiplier.isFinite() && wideMultiplier in 0.5..4.0) wideMultiplier else DEFAULT.wideMultiplier,
            showReactionsPanelInContextMenu = validateEnum(showReactionsPanelInContextMenu, 0..2, DEFAULT.showReactionsPanelInContextMenu),
            showViewsPanelInContextMenu = validateEnum(showViewsPanelInContextMenu, 0..2, DEFAULT.showViewsPanelInContextMenu),
            showHideMessageInContextMenu = validateEnum(showHideMessageInContextMenu, 0..2, DEFAULT.showHideMessageInContextMenu),
            showUserMessagesInContextMenu = validateEnum(showUserMessagesInContextMenu, 0..2, DEFAULT.showUserMessagesInContextMenu),
            showMessageDetailsInContextMenu = validateEnum(showMessageDetailsInContextMenu, 0..2, DEFAULT.showMessageDetailsInContextMenu),
            showRepeatMessageInContextMenu = validateEnum(showRepeatMessageInContextMenu, 0..2, DEFAULT.showRepeatMessageInContextMenu),
            showAddFilterInContextMenu = validateEnum(showAddFilterInContextMenu, 0..2, DEFAULT.showAddFilterInContextMenu),
            showReminderInContextMenu = validateEnum(showReminderInContextMenu, 0..2, DEFAULT.showReminderInContextMenu),
            showDeleteDownloadedInContextMenu = validateEnum(showDeleteDownloadedInContextMenu, 0..2, DEFAULT.showDeleteDownloadedInContextMenu),
            channelBottomButton = validateEnum(channelBottomButton, 0..2, DEFAULT.channelBottomButton),
            showPeerId = validateEnum(showPeerId, 0..2, DEFAULT.showPeerId),
            translationProvider = if (translationProvider in VALID_TRANSLATION_PROVIDERS) translationProvider else DEFAULT.translationProvider,
            avatarCorners = if (avatarCorners in 0..MAX_AVATAR_CORNERS) avatarCorners else DEFAULT.avatarCorners,
            deepLMode = if (deepLMode in VALID_DEEPL_MODES) deepLMode else DEFAULT.deepLMode,
            deepLFormality = if (deepLFormality in VALID_DEEPL_FORMALITY) deepLFormality else DEFAULT.deepLFormality,
            deepLxCustomApi = deepLxCustomApi.trim(),
            llmApiFormat = if (llmApiFormat in VALID_LLM_API_FORMATS) llmApiFormat else DEFAULT.llmApiFormat,
            llmApiUrl = llmApiUrl.trim(),
            llmModel = llmModel.trim(),
            llmTemperature = if (llmTemperature.isFinite() && llmTemperature in 0.0..2.0) llmTemperature else DEFAULT.llmTemperature,
            linkPreviewRules = Collections.unmodifiableList(cleanedLinkRules),
            messageShotSettings = messageShotSettings.validated()
        )
    }

    companion object {
        const val MAX_AVATAR_CORNERS = 23

        @JvmField
        val DEFAULT = AyuSettingsModel()

        @JvmField
        val VALID_TRANSLATION_PROVIDERS: Set<String> = Collections.unmodifiableSet(
            linkedSetOf("telegram", "google", "yandex", "native", "deepl", "llm")
        )

        @JvmField
        val VALID_DEEPL_MODES: Set<String> = Collections.unmodifiableSet(
            linkedSetOf("free", "pro", "deeplx")
        )

        @JvmField
        val VALID_DEEPL_FORMALITY: Set<String> = Collections.unmodifiableSet(
            linkedSetOf("default", "more", "less")
        )

        @JvmField
        val VALID_LLM_API_FORMATS: Set<String> = Collections.unmodifiableSet(
            linkedSetOf("openai_chat", "openai_responses", "anthropic", "custom")
        )

        private fun validateEnum(value: Int, range: IntRange, defaultValue: Int): Int =
            if (value in range) value else defaultValue
    }
}
