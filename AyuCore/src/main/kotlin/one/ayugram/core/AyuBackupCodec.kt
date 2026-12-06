package one.ayugram.core

import com.google.gson.FormattingStyle
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.util.Collections

data class AyuBackupImportResult(
    val valid: Boolean,
    val settings: AyuSettingsModel? = null,
    val error: String? = null
)

object AyuBackupCodec {
    const val SCHEMA_VERSION = 1
    const val DEFAULT_FILENAME = "ayu_settings_backup.json"
    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024

    @JvmField
    val FORBIDDEN_SECRET_KEYS: Set<String> = Collections.unmodifiableSet(
        linkedSetOf(
            "llmApiKeys",
            "deepLApiKey",
            "deepLFreeApiKey",
            "googleCloudTransKey",
            "apiKey",
            "apiKeys",
            "passcodeHash",
            "passcodeSalt",
            "token",
            "secret"
        )
    )

    private val gson = GsonBuilder().serializeNulls().disableHtmlEscaping().create()
    private val prettyGson = GsonBuilder()
        .serializeNulls()
        .disableHtmlEscaping()
        .setFormattingStyle(FormattingStyle.PRETTY.withIndent("    "))
        .create()

    @JvmStatic
    fun exceedsUtf8ByteLimit(text: CharSequence, maxBytes: Int): Boolean =
        one.ayugram.core.exceedsUtf8ByteLimit(text, maxBytes)

    @JvmStatic
    fun stripSecretsRecursively(element: JsonElement): JsonElement = when {
        element.isJsonObject -> {
            val out = JsonObject()
            for ((key, value) in element.asJsonObject.entrySet()) {
                if (key !in FORBIDDEN_SECRET_KEYS) {
                    out.add(key, stripSecretsRecursively(value))
                }
            }
            out
        }
        element.isJsonArray -> {
            val out = JsonArray()
            for (item in element.asJsonArray) {
                out.add(stripSecretsRecursively(item))
            }
            out
        }
        else -> element.deepCopy()
    }

    @JvmStatic
    fun stripSecretsFromObject(obj: JsonObject): JsonObject =
        stripSecretsRecursively(obj).asJsonObject

    @JvmStatic
    fun exportDiffEnvelope(settings: AyuSettingsModel): JsonObject {
        val current = settings.validated()
        val defaults = AyuSettingsModel.DEFAULT
        val diff = JsonObject()

        val nonDefaultGhost = JsonObject()
        for ((accountId, ghost) in current.ghostModeSettings) {
            val validGhost = ghost.validated()
            if (validGhost != AyuGhostAccountSettings.DEFAULT) {
                nonDefaultGhost.add(accountId, encodeGhostAccountSettings(validGhost))
            }
        }
        if (nonDefaultGhost.size() > 0) {
            diff.add("ghostModeSettings", nonDefaultGhost)
        }

        putIfChanged(diff, "useGlobalGhostMode", current.useGlobalGhostMode, defaults.useGlobalGhostMode)

        putIfChanged(diff, "saveDeletedMessages", current.saveDeletedMessages, defaults.saveDeletedMessages)
        putIfChanged(diff, "saveMessagesHistory", current.saveMessagesHistory, defaults.saveMessagesHistory)
        putIfChanged(diff, "saveForBots", current.saveForBots, defaults.saveForBots)
        if (current.shadowBanIds != defaults.shadowBanIds) {
            val arr = JsonArray()
            current.shadowBanIds.forEach { arr.add(it) }
            diff.add("shadowBanIds", arr)
        }
        putIfChanged(diff, "filtersEnabled", current.filtersEnabled, defaults.filtersEnabled)
        putIfChanged(diff, "filtersEnabledInChats", current.filtersEnabledInChats, defaults.filtersEnabledInChats)
        putIfChanged(diff, "hideFromBlocked", current.hideFromBlocked, defaults.hideFromBlocked)
        putIfChanged(diff, "hideRepliesToBlocked", current.hideRepliesToBlocked, defaults.hideRepliesToBlocked)
        putIfChanged(diff, "semiTransparentDeletedMessages", current.semiTransparentDeletedMessages, defaults.semiTransparentDeletedMessages)

        putIfChanged(diff, "disableAds", current.disableAds, defaults.disableAds)
        putIfChanged(diff, "disableStories", current.disableStories, defaults.disableStories)
        putIfChanged(diff, "disableCustomBackgrounds", current.disableCustomBackgrounds, defaults.disableCustomBackgrounds)
        putIfChanged(diff, "hidePremiumStatuses", current.hidePremiumStatuses, defaults.hidePremiumStatuses)
        putIfChanged(diff, "showOnlyAddedEmojisAndStickers", current.showOnlyAddedEmojisAndStickers, defaults.showOnlyAddedEmojisAndStickers)
        putIfChanged(diff, "collapseSimilarChannels", current.collapseSimilarChannels, defaults.collapseSimilarChannels)
        putIfChanged(diff, "hideSimilarChannels", current.hideSimilarChannels, defaults.hideSimilarChannels)
        putIfChanged(diff, "messageBubbleRadius", current.messageBubbleRadius, defaults.messageBubbleRadius)
        putIfChanged(diff, "disableOpenLinkWarning", current.disableOpenLinkWarning, defaults.disableOpenLinkWarning)
        putIfChanged(diff, "wideMultiplier", current.wideMultiplier, defaults.wideMultiplier)
        putIfChanged(diff, "spoofWebviewAsAndroid", current.spoofWebviewAsAndroid, defaults.spoofWebviewAsAndroid)
        putIfChanged(diff, "increaseWebviewHeight", current.increaseWebviewHeight, defaults.increaseWebviewHeight)
        putIfChanged(diff, "increaseWebviewWidth", current.increaseWebviewWidth, defaults.increaseWebviewWidth)
        putIfChanged(diff, "materialSwitches", current.materialSwitches, defaults.materialSwitches)
        putIfChanged(diff, "removeMessageTail", current.removeMessageTail, defaults.removeMessageTail)
        putIfChanged(diff, "disableNotificationsDelay", current.disableNotificationsDelay, defaults.disableNotificationsDelay)
        putIfChanged(diff, "localPremium", current.localPremium, defaults.localPremium)
        putIfChanged(diff, "showChannelReactions", current.showChannelReactions, defaults.showChannelReactions)
        putIfChanged(diff, "showGroupReactions", current.showGroupReactions, defaults.showGroupReactions)
        putIfChanged(diff, "showPrivateChatReactions", current.showPrivateChatReactions, defaults.showPrivateChatReactions)
        putIfChanged(diff, "appIcon", current.appIcon, defaults.appIcon)
        putIfChanged(diff, "simpleQuotesAndReplies", current.simpleQuotesAndReplies, defaults.simpleQuotesAndReplies)
        putIfChanged(diff, "hideFastShare", current.hideFastShare, defaults.hideFastShare)
        putIfChanged(diff, "replaceBottomInfoWithIcons", current.replaceBottomInfoWithIcons, defaults.replaceBottomInfoWithIcons)
        putIfChanged(diff, "deletedMark", current.deletedMark, defaults.deletedMark)
        putIfChanged(diff, "editedMark", current.editedMark, defaults.editedMark)
        putIfChanged(diff, "unlimitedRecentStickers", current.unlimitedRecentStickers, defaults.unlimitedRecentStickers)

        putIfChanged(diff, "showReactionsPanelInContextMenu", current.showReactionsPanelInContextMenu, defaults.showReactionsPanelInContextMenu)
        putIfChanged(diff, "showViewsPanelInContextMenu", current.showViewsPanelInContextMenu, defaults.showViewsPanelInContextMenu)
        putIfChanged(diff, "showHideMessageInContextMenu", current.showHideMessageInContextMenu, defaults.showHideMessageInContextMenu)
        putIfChanged(diff, "showUserMessagesInContextMenu", current.showUserMessagesInContextMenu, defaults.showUserMessagesInContextMenu)
        putIfChanged(diff, "showMessageDetailsInContextMenu", current.showMessageDetailsInContextMenu, defaults.showMessageDetailsInContextMenu)
        putIfChanged(diff, "showRepeatMessageInContextMenu", current.showRepeatMessageInContextMenu, defaults.showRepeatMessageInContextMenu)
        putIfChanged(diff, "showAddFilterInContextMenu", current.showAddFilterInContextMenu, defaults.showAddFilterInContextMenu)
        putIfChanged(diff, "showReminderInContextMenu", current.showReminderInContextMenu, defaults.showReminderInContextMenu)
        putIfChanged(diff, "showDeleteDownloadedInContextMenu", current.showDeleteDownloadedInContextMenu, defaults.showDeleteDownloadedInContextMenu)

        putIfChanged(diff, "showAttachButtonInMessageField", current.showAttachButtonInMessageField, defaults.showAttachButtonInMessageField)
        putIfChanged(diff, "showCommandsButtonInMessageField", current.showCommandsButtonInMessageField, defaults.showCommandsButtonInMessageField)
        putIfChanged(diff, "showEmojiButtonInMessageField", current.showEmojiButtonInMessageField, defaults.showEmojiButtonInMessageField)
        putIfChanged(diff, "showMicrophoneButtonInMessageField", current.showMicrophoneButtonInMessageField, defaults.showMicrophoneButtonInMessageField)
        putIfChanged(diff, "showAutoDeleteButtonInMessageField", current.showAutoDeleteButtonInMessageField, defaults.showAutoDeleteButtonInMessageField)
        putIfChanged(diff, "showGiftButtonInMessageField", current.showGiftButtonInMessageField, defaults.showGiftButtonInMessageField)
        putIfChanged(diff, "showAiEditorButtonInMessageField", current.showAiEditorButtonInMessageField, defaults.showAiEditorButtonInMessageField)
        putIfChanged(diff, "showAttachPopup", current.showAttachPopup, defaults.showAttachPopup)
        putIfChanged(diff, "showEmojiPopup", current.showEmojiPopup, defaults.showEmojiPopup)

        putIfChanged(diff, "showMyProfileInDrawer", current.showMyProfileInDrawer, defaults.showMyProfileInDrawer)
        putIfChanged(diff, "showBotsInDrawer", current.showBotsInDrawer, defaults.showBotsInDrawer)
        putIfChanged(diff, "showNewGroupInDrawer", current.showNewGroupInDrawer, defaults.showNewGroupInDrawer)
        putIfChanged(diff, "showNewChannelInDrawer", current.showNewChannelInDrawer, defaults.showNewChannelInDrawer)
        putIfChanged(diff, "showContactsInDrawer", current.showContactsInDrawer, defaults.showContactsInDrawer)
        putIfChanged(diff, "showCallsInDrawer", current.showCallsInDrawer, defaults.showCallsInDrawer)
        putIfChanged(diff, "showSavedMessagesInDrawer", current.showSavedMessagesInDrawer, defaults.showSavedMessagesInDrawer)
        putIfChanged(diff, "showLReadToggleInDrawer", current.showLReadToggleInDrawer, defaults.showLReadToggleInDrawer)
        putIfChanged(diff, "showSReadToggleInDrawer", current.showSReadToggleInDrawer, defaults.showSReadToggleInDrawer)
        putIfChanged(diff, "showNightModeToggleInDrawer", current.showNightModeToggleInDrawer, defaults.showNightModeToggleInDrawer)
        putIfChanged(diff, "showGhostToggleInDrawer", current.showGhostToggleInDrawer, defaults.showGhostToggleInDrawer)
        putIfChanged(diff, "showStreamerToggleInDrawer", current.showStreamerToggleInDrawer, defaults.showStreamerToggleInDrawer)
        putIfChanged(diff, "showGhostToggleInTray", current.showGhostToggleInTray, defaults.showGhostToggleInTray)
        putIfChanged(diff, "showStreamerToggleInTray", current.showStreamerToggleInTray, defaults.showStreamerToggleInTray)

        putIfChanged(diff, "monoFont", current.monoFont, defaults.monoFont)
        putIfChanged(diff, "hideNotificationCounters", current.hideNotificationCounters, defaults.hideNotificationCounters)
        putIfChanged(diff, "hideNotificationBadge", current.hideNotificationBadge, defaults.hideNotificationBadge)
        putIfChanged(diff, "hideAllChatsFolder", current.hideAllChatsFolder, defaults.hideAllChatsFolder)
        putIfChanged(diff, "channelBottomButton", current.channelBottomButton, defaults.channelBottomButton)
        putIfChanged(diff, "quickAdminShortcuts", current.quickAdminShortcuts, defaults.quickAdminShortcuts)
        putIfChanged(diff, "quickAdminOnAvatarRightClick", current.quickAdminOnAvatarRightClick, defaults.quickAdminOnAvatarRightClick)
        putIfChanged(diff, "disableGreetingSticker", current.disableGreetingSticker, defaults.disableGreetingSticker)
        putIfChanged(diff, "showPeerId", current.showPeerId, defaults.showPeerId)
        putIfChanged(diff, "showMessageSeconds", current.showMessageSeconds, defaults.showMessageSeconds)
        putIfChanged(diff, "showMessageShot", current.showMessageShot, defaults.showMessageShot)
        putIfChanged(diff, "filterZalgo", current.filterZalgo, defaults.filterZalgo)
        putIfChanged(diff, "stickerConfirmation", current.stickerConfirmation, defaults.stickerConfirmation)
        putIfChanged(diff, "gifConfirmation", current.gifConfirmation, defaults.gifConfirmation)
        putIfChanged(diff, "voiceConfirmation", current.voiceConfirmation, defaults.voiceConfirmation)
        putIfChanged(diff, "roundConfirmation", current.roundConfirmation, defaults.roundConfirmation)

        putIfChanged(diff, "translationProvider", current.translationProvider, defaults.translationProvider)
        putIfChanged(diff, "adaptiveCoverColor", current.adaptiveCoverColor, defaults.adaptiveCoverColor)
        putIfChanged(diff, "improveLinkPreviews", current.improveLinkPreviews, defaults.improveLinkPreviews)
        putIfChanged(diff, "crashReporting", current.crashReporting, defaults.crashReporting)
        putIfChanged(diff, "avatarCorners", current.avatarCorners, defaults.avatarCorners)
        putIfChanged(diff, "singleCornerRadius", current.singleCornerRadius, defaults.singleCornerRadius)
        putIfChanged(diff, "streamerMode", current.streamerMode, defaults.streamerMode)
        putIfChanged(diff, "keepOriginalAfterTranslation", current.keepOriginalAfterTranslation, defaults.keepOriginalAfterTranslation)

        putIfChanged(diff, "deepLMode", current.deepLMode, defaults.deepLMode)
        putIfChanged(diff, "deepLFormality", current.deepLFormality, defaults.deepLFormality)
        putIfChanged(diff, "deepLxCustomApi", current.deepLxCustomApi, defaults.deepLxCustomApi)
        putIfChanged(diff, "llmApiFormat", current.llmApiFormat, defaults.llmApiFormat)
        putIfChanged(diff, "llmApiUrl", current.llmApiUrl, defaults.llmApiUrl)
        putIfChanged(diff, "llmModel", current.llmModel, defaults.llmModel)
        putIfChanged(diff, "llmSystemPrompt", current.llmSystemPrompt, defaults.llmSystemPrompt)
        putIfChanged(diff, "llmTemperature", current.llmTemperature, defaults.llmTemperature)
        putIfChanged(diff, "llmUseContext", current.llmUseContext, defaults.llmUseContext)

        putIfChanged(diff, "showForwardedOriginalDate", current.showForwardedOriginalDate, defaults.showForwardedOriginalDate)
        putIfChanged(diff, "showPollVoteCountBeforeVote", current.showPollVoteCountBeforeVote, defaults.showPollVoteCountBeforeVote)
        putIfChanged(diff, "blockDangerousAutoDownload", current.blockDangerousAutoDownload, defaults.blockDangerousAutoDownload)
        putIfChanged(diff, "stripUrlTrackingParams", current.stripUrlTrackingParams, defaults.stripUrlTrackingParams)

        if (current.linkPreviewRules != defaults.linkPreviewRules) {
            val rulesArray = JsonArray()
            for (rule in current.linkPreviewRules) {
                val obj = JsonObject()
                obj.addProperty("match", rule.match)
                obj.addProperty("replacement", rule.replacement)
                obj.addProperty("isRegex", rule.isRegex)
                obj.addProperty("enabled", rule.enabled)
                rulesArray.add(obj)
            }
            diff.add("linkPreviewRules", rulesArray)
        }

        if (current.messageShotSettings != defaults.messageShotSettings) {
            diff.add("messageShotSettings", encodeMessageShotSettings(current.messageShotSettings))
        }

        val envelope = JsonObject()
        envelope.addProperty("schemaVersion", SCHEMA_VERSION)
        envelope.add("settings", stripSecretsFromObject(diff))
        return envelope
    }

    @JvmStatic
    fun exportDiffJson(settings: AyuSettingsModel): String =
        gson.toJson(exportDiffEnvelope(settings))

    @JvmStatic
    fun exportDiffPrettyJson(settings: AyuSettingsModel): String =
        prettyGson.toJson(exportDiffEnvelope(settings))

    @JvmStatic
    fun exportDiffEnvelopeFromOverrides(rawOverrides: JsonObject): JsonObject {
        val model = decodeSettingsObject(rawOverrides)
        return exportDiffEnvelope(model)
    }

    @JvmStatic
    fun importJson(json: String): AyuBackupImportResult {
        if (exceedsUtf8ByteLimit(json, MAX_IMPORT_BYTES)) {
            return AyuBackupImportResult(valid = false, error = "Backup payload exceeds maximum size of 5 MiB")
        }

        val root = parseStrictJson(json)
            ?: return AyuBackupImportResult(valid = false, error = "Malformed JSON")

        if (!root.isJsonObject) {
            return AyuBackupImportResult(valid = false, error = "Backup root must be a JSON object")
        }

        val rootObj = root.asJsonObject
        if (rootObj.has("schemaVersion")) {
            val versionEl = rootObj.get("schemaVersion")
            val version = extractExactInt(versionEl)
                ?: return AyuBackupImportResult(valid = false, error = "schemaVersion must be an integer")
            if (version != SCHEMA_VERSION) {
                return AyuBackupImportResult(valid = false, error = "Unsupported schemaVersion: $version")
            }
        }

        val settingsObj = if (rootObj.has("settings")) {
            val settingsEl = rootObj.get("settings")
            if (!settingsEl.isJsonObject) {
                return AyuBackupImportResult(valid = false, error = "settings field must be a JSON object")
            }
            settingsEl.asJsonObject
        } else {
            rootObj
        }

        val settings = decodeSettingsObject(settingsObj)
        return AyuBackupImportResult(valid = true, settings = settings)
    }

    @JvmStatic
    fun decodeSettingsObject(rawSettings: JsonObject): AyuSettingsModel {
        val obj = stripSecretsFromObject(rawSettings)
        val d = AyuSettingsModel.DEFAULT

        val ghostMap = LinkedHashMap<String, AyuGhostAccountSettings>()
        val ghostEl = obj.get("ghostModeSettings")
        if (ghostEl != null && ghostEl.isJsonObject) {
            for ((accountId, accEl) in ghostEl.asJsonObject.entrySet()) {
                if (accEl.isJsonObject) {
                    ghostMap[accountId] = decodeGhostAccountSettings(accEl.asJsonObject)
                }
            }
        }

        val shadowBans = ArrayList<Long>()
        val shadowEl = obj.get("shadowBanIds")
        if (shadowEl != null && shadowEl.isJsonArray) {
            for (item in shadowEl.asJsonArray) {
                extractExactLong(item)?.let { shadowBans.add(it) }
            }
        }

        val linkRules = if (obj.has("linkPreviewRules") && obj.get("linkPreviewRules").isJsonArray) {
            val parsedRules = ArrayList<LinkPreviewRule>()
            for (item in obj.getAsJsonArray("linkPreviewRules")) {
                if (!item.isJsonObject) continue
                val rObj = item.asJsonObject
                val match = getString(rObj, "match", "")
                val replacement = getString(rObj, "replacement", "")
                if (match.trim().isEmpty() || replacement.trim().isEmpty()) continue
                parsedRules.add(
                    LinkPreviewRule(
                        match = match.trim(),
                        replacement = replacement.trim(),
                        isRegex = getBoolean(rObj, "isRegex", false),
                        enabled = getBoolean(rObj, "enabled", true)
                    )
                )
            }
            parsedRules
        } else {
            d.linkPreviewRules
        }

        val msgShot = if (obj.has("messageShotSettings") && obj.get("messageShotSettings").isJsonObject) {
            decodeMessageShotSettings(obj.getAsJsonObject("messageShotSettings"))
        } else {
            d.messageShotSettings
        }

        return AyuSettingsModel(
            ghostModeSettings = ghostMap,
            useGlobalGhostMode = getBoolean(obj, "useGlobalGhostMode", d.useGlobalGhostMode),

            saveDeletedMessages = getBoolean(obj, "saveDeletedMessages", d.saveDeletedMessages),
            saveMessagesHistory = getBoolean(obj, "saveMessagesHistory", d.saveMessagesHistory),
            saveForBots = getBoolean(obj, "saveForBots", d.saveForBots),
            shadowBanIds = if (shadowEl != null && shadowEl.isJsonArray) shadowBans else d.shadowBanIds,
            filtersEnabled = getBoolean(obj, "filtersEnabled", d.filtersEnabled),
            filtersEnabledInChats = getBoolean(obj, "filtersEnabledInChats", d.filtersEnabledInChats),
            hideFromBlocked = getBoolean(obj, "hideFromBlocked", d.hideFromBlocked),
            hideRepliesToBlocked = getBoolean(obj, "hideRepliesToBlocked", d.hideRepliesToBlocked),
            semiTransparentDeletedMessages = getBoolean(obj, "semiTransparentDeletedMessages", d.semiTransparentDeletedMessages),

            disableAds = getBoolean(obj, "disableAds", d.disableAds),
            disableStories = getBoolean(obj, "disableStories", d.disableStories),
            disableCustomBackgrounds = getBoolean(obj, "disableCustomBackgrounds", d.disableCustomBackgrounds),
            hidePremiumStatuses = getBoolean(obj, "hidePremiumStatuses", d.hidePremiumStatuses),
            showOnlyAddedEmojisAndStickers = getBoolean(obj, "showOnlyAddedEmojisAndStickers", d.showOnlyAddedEmojisAndStickers),
            collapseSimilarChannels = getBoolean(obj, "collapseSimilarChannels", d.collapseSimilarChannels),
            hideSimilarChannels = getBoolean(obj, "hideSimilarChannels", d.hideSimilarChannels),
            messageBubbleRadius = getInt(obj, "messageBubbleRadius", d.messageBubbleRadius),
            disableOpenLinkWarning = getBoolean(obj, "disableOpenLinkWarning", d.disableOpenLinkWarning),
            wideMultiplier = getDouble(obj, "wideMultiplier", d.wideMultiplier),
            spoofWebviewAsAndroid = getBoolean(obj, "spoofWebviewAsAndroid", d.spoofWebviewAsAndroid),
            increaseWebviewHeight = getBoolean(obj, "increaseWebviewHeight", d.increaseWebviewHeight),
            increaseWebviewWidth = getBoolean(obj, "increaseWebviewWidth", d.increaseWebviewWidth),
            materialSwitches = getBoolean(obj, "materialSwitches", d.materialSwitches),
            removeMessageTail = getBoolean(obj, "removeMessageTail", d.removeMessageTail),
            disableNotificationsDelay = getBoolean(obj, "disableNotificationsDelay", d.disableNotificationsDelay),
            localPremium = getBoolean(obj, "localPremium", d.localPremium),
            showChannelReactions = getBoolean(obj, "showChannelReactions", d.showChannelReactions),
            showGroupReactions = getBoolean(obj, "showGroupReactions", d.showGroupReactions),
            showPrivateChatReactions = getBoolean(obj, "showPrivateChatReactions", d.showPrivateChatReactions),
            appIcon = getString(obj, "appIcon", d.appIcon),
            simpleQuotesAndReplies = getBoolean(obj, "simpleQuotesAndReplies", d.simpleQuotesAndReplies),
            hideFastShare = getBoolean(obj, "hideFastShare", d.hideFastShare),
            replaceBottomInfoWithIcons = getBoolean(obj, "replaceBottomInfoWithIcons", d.replaceBottomInfoWithIcons),
            deletedMark = getString(obj, "deletedMark", d.deletedMark),
            editedMark = getString(obj, "editedMark", d.editedMark),
            unlimitedRecentStickers = getBoolean(obj, "unlimitedRecentStickers", d.unlimitedRecentStickers),

            showReactionsPanelInContextMenu = getInt(obj, "showReactionsPanelInContextMenu", d.showReactionsPanelInContextMenu),
            showViewsPanelInContextMenu = getInt(obj, "showViewsPanelInContextMenu", d.showViewsPanelInContextMenu),
            showHideMessageInContextMenu = getInt(obj, "showHideMessageInContextMenu", d.showHideMessageInContextMenu),
            showUserMessagesInContextMenu = getInt(obj, "showUserMessagesInContextMenu", d.showUserMessagesInContextMenu),
            showMessageDetailsInContextMenu = getInt(obj, "showMessageDetailsInContextMenu", d.showMessageDetailsInContextMenu),
            showRepeatMessageInContextMenu = getInt(obj, "showRepeatMessageInContextMenu", d.showRepeatMessageInContextMenu),
            showAddFilterInContextMenu = getInt(obj, "showAddFilterInContextMenu", d.showAddFilterInContextMenu),
            showReminderInContextMenu = getInt(obj, "showReminderInContextMenu", d.showReminderInContextMenu),
            showDeleteDownloadedInContextMenu = getInt(obj, "showDeleteDownloadedInContextMenu", d.showDeleteDownloadedInContextMenu),

            showAttachButtonInMessageField = getBoolean(obj, "showAttachButtonInMessageField", d.showAttachButtonInMessageField),
            showCommandsButtonInMessageField = getBoolean(obj, "showCommandsButtonInMessageField", d.showCommandsButtonInMessageField),
            showEmojiButtonInMessageField = getBoolean(obj, "showEmojiButtonInMessageField", d.showEmojiButtonInMessageField),
            showMicrophoneButtonInMessageField = getBoolean(obj, "showMicrophoneButtonInMessageField", d.showMicrophoneButtonInMessageField),
            showAutoDeleteButtonInMessageField = getBoolean(obj, "showAutoDeleteButtonInMessageField", d.showAutoDeleteButtonInMessageField),
            showGiftButtonInMessageField = getBoolean(obj, "showGiftButtonInMessageField", d.showGiftButtonInMessageField),
            showAiEditorButtonInMessageField = getBoolean(obj, "showAiEditorButtonInMessageField", d.showAiEditorButtonInMessageField),
            showAttachPopup = getBoolean(obj, "showAttachPopup", d.showAttachPopup),
            showEmojiPopup = getBoolean(obj, "showEmojiPopup", d.showEmojiPopup),

            showMyProfileInDrawer = getBoolean(obj, "showMyProfileInDrawer", d.showMyProfileInDrawer),
            showBotsInDrawer = getBoolean(obj, "showBotsInDrawer", d.showBotsInDrawer),
            showNewGroupInDrawer = getBoolean(obj, "showNewGroupInDrawer", d.showNewGroupInDrawer),
            showNewChannelInDrawer = getBoolean(obj, "showNewChannelInDrawer", d.showNewChannelInDrawer),
            showContactsInDrawer = getBoolean(obj, "showContactsInDrawer", d.showContactsInDrawer),
            showCallsInDrawer = getBoolean(obj, "showCallsInDrawer", d.showCallsInDrawer),
            showSavedMessagesInDrawer = getBoolean(obj, "showSavedMessagesInDrawer", d.showSavedMessagesInDrawer),
            showLReadToggleInDrawer = getBoolean(obj, "showLReadToggleInDrawer", d.showLReadToggleInDrawer),
            showSReadToggleInDrawer = getBoolean(obj, "showSReadToggleInDrawer", d.showSReadToggleInDrawer),
            showNightModeToggleInDrawer = getBoolean(obj, "showNightModeToggleInDrawer", d.showNightModeToggleInDrawer),
            showGhostToggleInDrawer = getBoolean(obj, "showGhostToggleInDrawer", d.showGhostToggleInDrawer),
            showStreamerToggleInDrawer = getBoolean(obj, "showStreamerToggleInDrawer", d.showStreamerToggleInDrawer),
            showGhostToggleInTray = getBoolean(obj, "showGhostToggleInTray", d.showGhostToggleInTray),
            showStreamerToggleInTray = getBoolean(obj, "showStreamerToggleInTray", d.showStreamerToggleInTray),

            monoFont = getString(obj, "monoFont", d.monoFont),
            hideNotificationCounters = getBoolean(obj, "hideNotificationCounters", d.hideNotificationCounters),
            hideNotificationBadge = getBoolean(obj, "hideNotificationBadge", d.hideNotificationBadge),
            hideAllChatsFolder = getBoolean(obj, "hideAllChatsFolder", d.hideAllChatsFolder),
            channelBottomButton = getInt(obj, "channelBottomButton", d.channelBottomButton),
            quickAdminShortcuts = getBoolean(obj, "quickAdminShortcuts", d.quickAdminShortcuts),
            quickAdminOnAvatarRightClick = getBoolean(obj, "quickAdminOnAvatarRightClick", d.quickAdminOnAvatarRightClick),
            disableGreetingSticker = getBoolean(obj, "disableGreetingSticker", d.disableGreetingSticker),
            showPeerId = getInt(obj, "showPeerId", d.showPeerId),
            showMessageSeconds = getBoolean(obj, "showMessageSeconds", d.showMessageSeconds),
            showMessageShot = getBoolean(obj, "showMessageShot", d.showMessageShot),
            filterZalgo = getBoolean(obj, "filterZalgo", d.filterZalgo),
            stickerConfirmation = getBoolean(obj, "stickerConfirmation", d.stickerConfirmation),
            gifConfirmation = getBoolean(obj, "gifConfirmation", d.gifConfirmation),
            voiceConfirmation = getBoolean(obj, "voiceConfirmation", d.voiceConfirmation),
            roundConfirmation = getBoolean(obj, "roundConfirmation", d.roundConfirmation),

            translationProvider = getString(obj, "translationProvider", d.translationProvider),
            adaptiveCoverColor = getBoolean(obj, "adaptiveCoverColor", d.adaptiveCoverColor),
            improveLinkPreviews = getBoolean(obj, "improveLinkPreviews", d.improveLinkPreviews),
            crashReporting = getBoolean(obj, "crashReporting", d.crashReporting),
            avatarCorners = getInt(obj, "avatarCorners", d.avatarCorners),
            singleCornerRadius = getBoolean(obj, "singleCornerRadius", d.singleCornerRadius),
            streamerMode = getBoolean(obj, "streamerMode", d.streamerMode),
            keepOriginalAfterTranslation = getBoolean(obj, "keepOriginalAfterTranslation", d.keepOriginalAfterTranslation),

            deepLMode = getString(obj, "deepLMode", d.deepLMode),
            deepLFormality = getString(obj, "deepLFormality", d.deepLFormality),
            deepLxCustomApi = getString(obj, "deepLxCustomApi", d.deepLxCustomApi),
            llmApiFormat = getString(obj, "llmApiFormat", d.llmApiFormat),
            llmApiUrl = getString(obj, "llmApiUrl", d.llmApiUrl),
            llmModel = getString(obj, "llmModel", d.llmModel),
            llmSystemPrompt = getString(obj, "llmSystemPrompt", d.llmSystemPrompt),
            llmTemperature = getDouble(obj, "llmTemperature", d.llmTemperature),
            llmUseContext = getBoolean(obj, "llmUseContext", d.llmUseContext),

            showForwardedOriginalDate = getBoolean(obj, "showForwardedOriginalDate", d.showForwardedOriginalDate),
            showPollVoteCountBeforeVote = getBoolean(obj, "showPollVoteCountBeforeVote", d.showPollVoteCountBeforeVote),
            blockDangerousAutoDownload = getBoolean(obj, "blockDangerousAutoDownload", d.blockDangerousAutoDownload),
            stripUrlTrackingParams = getBoolean(obj, "stripUrlTrackingParams", d.stripUrlTrackingParams),
            linkPreviewRules = linkRules,
            messageShotSettings = msgShot
        ).validated()
    }

    @JvmStatic
    fun decodeGhostAccountSettings(obj: JsonObject): AyuGhostAccountSettings {
        val d = AyuGhostAccountSettings.DEFAULT
        val soundEl = obj.get("sendWithoutSound")
        val sendWithoutSound = when {
            soundEl == null || soundEl.isJsonNull -> d.sendWithoutSound
            soundEl.isJsonPrimitive && soundEl.asJsonPrimitive.isBoolean ->
                SendWithoutSoundOption.fromLegacyBoolean(soundEl.asBoolean)
            else -> extractExactInt(soundEl) ?: d.sendWithoutSound
        }
        return AyuGhostAccountSettings(
            sendReadMessages = getBoolean(obj, "sendReadMessages", d.sendReadMessages),
            sendReadStories = getBoolean(obj, "sendReadStories", d.sendReadStories),
            sendOnlinePackets = getBoolean(obj, "sendOnlinePackets", d.sendOnlinePackets),
            sendUploadProgress = getBoolean(obj, "sendUploadProgress", d.sendUploadProgress),
            sendOfflinePacketAfterOnline = getBoolean(obj, "sendOfflinePacketAfterOnline", d.sendOfflinePacketAfterOnline),
            markReadAfterAction = getBoolean(obj, "markReadAfterAction", d.markReadAfterAction),
            useScheduledMessages = getBoolean(obj, "useScheduledMessages", d.useScheduledMessages),
            sendWithoutSound = sendWithoutSound,
            suggestGhostModeBeforeViewingStory = getBoolean(obj, "suggestGhostModeBeforeViewingStory", d.suggestGhostModeBeforeViewingStory),
            sendReadMessagesLocked = getBoolean(obj, "sendReadMessagesLocked", d.sendReadMessagesLocked),
            sendReadStoriesLocked = getBoolean(obj, "sendReadStoriesLocked", d.sendReadStoriesLocked),
            sendOnlinePacketsLocked = getBoolean(obj, "sendOnlinePacketsLocked", d.sendOnlinePacketsLocked),
            sendUploadProgressLocked = getBoolean(obj, "sendUploadProgressLocked", d.sendUploadProgressLocked),
            sendOfflinePacketAfterOnlineLocked = getBoolean(obj, "sendOfflinePacketAfterOnlineLocked", d.sendOfflinePacketAfterOnlineLocked)
        ).validated()
    }

    private fun encodeGhostAccountSettings(g: AyuGhostAccountSettings): JsonObject = JsonObject().apply {
        addProperty("sendReadMessages", g.sendReadMessages)
        addProperty("sendReadStories", g.sendReadStories)
        addProperty("sendOnlinePackets", g.sendOnlinePackets)
        addProperty("sendUploadProgress", g.sendUploadProgress)
        addProperty("sendOfflinePacketAfterOnline", g.sendOfflinePacketAfterOnline)
        addProperty("markReadAfterAction", g.markReadAfterAction)
        addProperty("useScheduledMessages", g.useScheduledMessages)
        addProperty("sendWithoutSound", g.sendWithoutSound)
        addProperty("suggestGhostModeBeforeViewingStory", g.suggestGhostModeBeforeViewingStory)
        addProperty("sendReadMessagesLocked", g.sendReadMessagesLocked)
        addProperty("sendReadStoriesLocked", g.sendReadStoriesLocked)
        addProperty("sendOnlinePacketsLocked", g.sendOnlinePacketsLocked)
        addProperty("sendUploadProgressLocked", g.sendUploadProgressLocked)
        addProperty("sendOfflinePacketAfterOnlineLocked", g.sendOfflinePacketAfterOnlineLocked)
    }

    private fun decodeMessageShotSettings(obj: JsonObject): AyuMessageShotSettings {
        val d = AyuMessageShotSettings.DEFAULT
        return AyuMessageShotSettings(
            showBackground = getBoolean(obj, "showBackground", d.showBackground),
            showDate = getBoolean(obj, "showDate", d.showDate),
            showReactions = getBoolean(obj, "showReactions", d.showReactions),
            showHeaderDecorations = getBoolean(obj, "showHeaderDecorations", d.showHeaderDecorations),
            showColorfulReplies = getBoolean(obj, "showColorfulReplies", d.showColorfulReplies),
            revealSpoilers = getBoolean(obj, "revealSpoilers", d.revealSpoilers),
            embeddedThemeType = getInt(obj, "embeddedThemeType", d.embeddedThemeType),
            embeddedThemeAccentColor = getLong(obj, "embeddedThemeAccentColor", d.embeddedThemeAccentColor),
            cloudThemeId = getLong(obj, "cloudThemeId", d.cloudThemeId),
            cloudThemeAccessHash = getLong(obj, "cloudThemeAccessHash", d.cloudThemeAccessHash),
            cloudThemeDocumentId = getLong(obj, "cloudThemeDocumentId", d.cloudThemeDocumentId),
            cloudThemeTitle = getString(obj, "cloudThemeTitle", d.cloudThemeTitle),
            cloudThemeAccountId = getLong(obj, "cloudThemeAccountId", d.cloudThemeAccountId)
        ).validated()
    }

    private fun encodeMessageShotSettings(s: AyuMessageShotSettings): JsonObject = JsonObject().apply {
        addProperty("showBackground", s.showBackground)
        addProperty("showDate", s.showDate)
        addProperty("showReactions", s.showReactions)
        addProperty("showHeaderDecorations", s.showHeaderDecorations)
        addProperty("showColorfulReplies", s.showColorfulReplies)
        addProperty("revealSpoilers", s.revealSpoilers)
        addProperty("embeddedThemeType", s.embeddedThemeType)
        addProperty("embeddedThemeAccentColor", s.embeddedThemeAccentColor)
        addProperty("cloudThemeId", s.cloudThemeId)
        addProperty("cloudThemeAccessHash", s.cloudThemeAccessHash)
        addProperty("cloudThemeDocumentId", s.cloudThemeDocumentId)
        addProperty("cloudThemeTitle", s.cloudThemeTitle)
        addProperty("cloudThemeAccountId", s.cloudThemeAccountId)
    }

    private fun putIfChanged(obj: JsonObject, key: String, value: Boolean, defaultValue: Boolean) {
        if (value != defaultValue) obj.addProperty(key, value)
    }

    private fun putIfChanged(obj: JsonObject, key: String, value: Int, defaultValue: Int) {
        if (value != defaultValue) obj.addProperty(key, value)
    }

    private fun putIfChanged(obj: JsonObject, key: String, value: Double, defaultValue: Double) {
        if (value != defaultValue) obj.addProperty(key, value)
    }

    private fun putIfChanged(obj: JsonObject, key: String, value: String, defaultValue: String) {
        if (value != defaultValue) obj.addProperty(key, value)
    }

    private fun getBoolean(obj: JsonObject, key: String, defaultValue: Boolean): Boolean {
        val el = obj.get(key) ?: return defaultValue
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) el.asBoolean else defaultValue
    }

    private fun getInt(obj: JsonObject, key: String, defaultValue: Int): Int {
        val el = obj.get(key) ?: return defaultValue
        return extractExactInt(el) ?: defaultValue
    }

    private fun getLong(obj: JsonObject, key: String, defaultValue: Long): Long {
        val el = obj.get(key) ?: return defaultValue
        return extractExactLong(el) ?: defaultValue
    }

    private fun getDouble(obj: JsonObject, key: String, defaultValue: Double): Double {
        val el = obj.get(key) ?: return defaultValue
        if (!el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) return defaultValue
        val d = el.asDouble
        return if (d.isFinite()) d else defaultValue
    }

    private fun getString(obj: JsonObject, key: String, defaultValue: String): String {
        val el = obj.get(key) ?: return defaultValue
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else defaultValue
    }

    internal fun extractExactInt(el: JsonElement?): Int? {
        if (el == null || !el.isJsonPrimitive) return null
        val prim: JsonPrimitive = el.asJsonPrimitive
        if (!prim.isNumber) return null
        val raw = prim.asString
        if (raw.contains('.') || raw.contains('e', ignoreCase = true)) {
            return null
        }
        return raw.toIntOrNull()
    }

    internal fun extractExactLong(el: JsonElement?): Long? {
        if (el == null || !el.isJsonPrimitive) return null
        val prim: JsonPrimitive = el.asJsonPrimitive
        if (!prim.isNumber) return null
        val raw = prim.asString
        if (raw.contains('.') || raw.contains('e', ignoreCase = true)) {
            return null
        }
        return raw.toLongOrNull()
    }

    internal fun parseStrictJson(json: String): JsonElement? = try {
        val reader = JsonReader(StringReader(json))
        reader.strictness = Strictness.STRICT
        val element = JsonParser.parseReader(reader)
        if (element == null || element is JsonNull) {
            null
        } else {
            val endToken = reader.peek()
            if (endToken == JsonToken.END_DOCUMENT) element else null
        }
    } catch (_: Exception) {
        null
    } catch (_: StackOverflowError) {
        null
    }
}
