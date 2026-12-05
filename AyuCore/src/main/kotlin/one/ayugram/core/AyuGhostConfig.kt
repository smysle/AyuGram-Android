package one.ayugram.core

enum class SendWithoutSoundOption(val wireValue: Int) {
    NEVER(0),
    IN_GHOST_MODE(1),
    ALWAYS(2);

    companion object {
        @JvmStatic
        fun fromWireValue(value: Int): SendWithoutSoundOption? =
            entries.firstOrNull { it.wireValue == value }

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

    companion object {
        @JvmField
        val DEFAULT = AyuGhostAccountSettings()

        @JvmStatic
        fun isGhostModeActive(settings: AyuGhostAccountSettings): Boolean =
            settings.isGhostModeActive()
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

    companion object {
        const val GLOBAL_ACCOUNT_KEY = "0"

        @JvmStatic
        fun isGhostModeActive(
            useGlobalGhostMode: Boolean,
            accountUserId: String,
            accounts: Map<String, AyuGhostAccountSettings>
        ): Boolean = AyuGhostConfig(useGlobalGhostMode, accounts).isGhostModeActive(accountUserId)
    }
}
