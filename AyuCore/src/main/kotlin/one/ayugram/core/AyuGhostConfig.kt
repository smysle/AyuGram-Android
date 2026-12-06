package one.ayugram.core

import java.util.Collections

enum class SendWithoutSoundOption(val wireValue: Int) {
    NEVER(0),
    IN_GHOST_MODE(1),
    ALWAYS(2);

    companion object {
        @JvmStatic
        fun fromLegacyBoolean(enabled: Boolean): Int =
            if (enabled) ALWAYS.wireValue else NEVER.wireValue
    }
}

data class AyuGhostAccountSettings(
    val sendReadMessages: Boolean = true,
    val sendReadStories: Boolean = true,
    val sendOnlinePackets: Boolean = true,
    val sendUploadProgress: Boolean = true,
    val sendOfflinePacketAfterOnline: Boolean = false,
    val markReadAfterAction: Boolean = true,
    val useScheduledMessages: Boolean = false,
    val sendWithoutSound: Int = SendWithoutSoundOption.NEVER.wireValue,
    val suggestGhostModeBeforeViewingStory: Boolean = true,
    val sendReadMessagesLocked: Boolean = false,
    val sendReadStoriesLocked: Boolean = false,
    val sendOnlinePacketsLocked: Boolean = false,
    val sendUploadProgressLocked: Boolean = false,
    val sendOfflinePacketAfterOnlineLocked: Boolean = false
) {
    fun isGhostModeActive(): Boolean =
        (sendReadMessagesLocked || !sendReadMessages) &&
            (sendReadStoriesLocked || !sendReadStories) &&
            (sendOnlinePacketsLocked || !sendOnlinePackets) &&
            (sendUploadProgressLocked || !sendUploadProgress) &&
            (sendOfflinePacketAfterOnlineLocked || sendOfflinePacketAfterOnline)

    fun withGhostModeEnabled(enabled: Boolean): AyuGhostAccountSettings =
        copy(
            sendReadMessages = if (sendReadMessagesLocked) sendReadMessages else !enabled,
            sendReadStories = if (sendReadStoriesLocked) sendReadStories else !enabled,
            sendOnlinePackets = if (sendOnlinePacketsLocked) sendOnlinePackets else !enabled,
            sendUploadProgress = if (sendUploadProgressLocked) sendUploadProgress else !enabled,
            sendOfflinePacketAfterOnline = if (sendOfflinePacketAfterOnlineLocked) sendOfflinePacketAfterOnline else enabled
        )

    fun isUiMasterSwitchChecked(): Boolean {
        var totalUnlocked = 0
        var unlockedInGhostState = 0
        if (!sendReadMessagesLocked) {
            totalUnlocked++
            if (!sendReadMessages) unlockedInGhostState++
        }
        if (!sendReadStoriesLocked) {
            totalUnlocked++
            if (!sendReadStories) unlockedInGhostState++
        }
        if (!sendOnlinePacketsLocked) {
            totalUnlocked++
            if (!sendOnlinePackets) unlockedInGhostState++
        }
        if (!sendUploadProgressLocked) {
            totalUnlocked++
            if (!sendUploadProgress) unlockedInGhostState++
        }
        if (!sendOfflinePacketAfterOnlineLocked) {
            totalUnlocked++
            if (sendOfflinePacketAfterOnline) unlockedInGhostState++
        }
        return totalUnlocked > 0 && unlockedInGhostState == totalUnlocked
    }

    fun isUseScheduledMessages(): Boolean =
        isGhostModeActive() && useScheduledMessages

    fun shouldSendWithoutSound(): Boolean = when (sendWithoutSound) {
        SendWithoutSoundOption.IN_GHOST_MODE.wireValue -> isGhostModeActive()
        SendWithoutSoundOption.ALWAYS.wireValue -> true
        else -> false
    }

    fun validated(): AyuGhostAccountSettings {
        val validSound = if (sendWithoutSound in 0..2) {
            sendWithoutSound
        } else {
            SendWithoutSoundOption.NEVER.wireValue
        }
        return if (validSound == sendWithoutSound) this else copy(sendWithoutSound = validSound)
    }

    fun isDefault(): Boolean = validated() == DEFAULT

    fun withSendReadMessages(enabled: Boolean): AyuGhostAccountSettings =
        copy(sendReadMessages = enabled)

    fun withSendReadStories(enabled: Boolean): AyuGhostAccountSettings =
        copy(sendReadStories = enabled)

    fun withSendOnlinePackets(enabled: Boolean): AyuGhostAccountSettings =
        copy(sendOnlinePackets = enabled)

    fun withSendUploadProgress(enabled: Boolean): AyuGhostAccountSettings =
        copy(sendUploadProgress = enabled)

    fun withSendOfflinePacketAfterOnline(enabled: Boolean): AyuGhostAccountSettings =
        copy(sendOfflinePacketAfterOnline = enabled)

    fun withMarkReadAfterAction(enabled: Boolean): AyuGhostAccountSettings =
        copy(markReadAfterAction = enabled)

    fun withUseScheduledMessages(enabled: Boolean): AyuGhostAccountSettings =
        copy(useScheduledMessages = enabled)

    fun withSendWithoutSound(option: Int): AyuGhostAccountSettings =
        copy(sendWithoutSound = option)

    fun withSuggestGhostModeBeforeViewingStory(enabled: Boolean): AyuGhostAccountSettings =
        copy(suggestGhostModeBeforeViewingStory = enabled)

    fun withSendReadMessagesLocked(locked: Boolean): AyuGhostAccountSettings =
        copy(sendReadMessagesLocked = locked)

    fun withSendReadStoriesLocked(locked: Boolean): AyuGhostAccountSettings =
        copy(sendReadStoriesLocked = locked)

    fun withSendOnlinePacketsLocked(locked: Boolean): AyuGhostAccountSettings =
        copy(sendOnlinePacketsLocked = locked)

    fun withSendUploadProgressLocked(locked: Boolean): AyuGhostAccountSettings =
        copy(sendUploadProgressLocked = locked)

    fun withSendOfflinePacketAfterOnlineLocked(locked: Boolean): AyuGhostAccountSettings =
        copy(sendOfflinePacketAfterOnlineLocked = locked)

    companion object {
        @JvmField
        val DEFAULT = AyuGhostAccountSettings()
    }
}

data class AyuGhostConfig(
    val useGlobalGhostMode: Boolean = true,
    val accounts: Map<String, AyuGhostAccountSettings> = emptyMap()
) {
    fun resolvedAccountKey(accountUserId: String): String =
        if (useGlobalGhostMode) GLOBAL_ACCOUNT_KEY else accountUserId

    fun resolveAccount(accountUserId: String): AyuGhostAccountSettings =
        accounts[resolvedAccountKey(accountUserId)] ?: AyuGhostAccountSettings.DEFAULT

    fun isGhostModeActive(accountUserId: String): Boolean =
        resolveAccount(accountUserId).isGhostModeActive()

    fun isUseScheduledMessages(accountUserId: String): Boolean =
        resolveAccount(accountUserId).isUseScheduledMessages()

    fun shouldSendWithoutSound(accountUserId: String): Boolean =
        resolveAccount(accountUserId).shouldSendWithoutSound()

    fun withAccountSettings(
        accountUserId: String,
        settings: AyuGhostAccountSettings
    ): AyuGhostConfig {
        val key = resolvedAccountKey(accountUserId)
        val validatedSettings = settings.validated()
        val updatedAccounts = LinkedHashMap(accounts)
        if (validatedSettings.isDefault()) {
            updatedAccounts.remove(key)
        } else {
            updatedAccounts[key] = validatedSettings
        }
        return copy(accounts = Collections.unmodifiableMap(updatedAccounts))
    }

    fun withAccountGhostModeEnabled(accountUserId: String, enabled: Boolean): AyuGhostConfig =
        withAccountSettings(
            accountUserId,
            resolveAccount(accountUserId).withGhostModeEnabled(enabled)
        )

    companion object {
        const val GLOBAL_ACCOUNT_KEY = "0"
    }
}
