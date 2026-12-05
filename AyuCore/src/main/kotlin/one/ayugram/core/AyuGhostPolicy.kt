package one.ayugram.core

enum class GhostRequestKind {
    READ_HISTORY,
    READ_MESSAGE_CONTENTS,
    READ_STORIES,
    SET_TYPING,
    UPDATE_STATUS_ONLINE,
    UPDATE_STATUS_OFFLINE,
    GET_MESSAGES_VIEWS,
    OTHER
}

enum class GhostDecision {
    ALLOW,
    BLOCK_WITH_ERROR,
    BLOCK_WITH_BOOL_TRUE,
    FORCE_OFFLINE,
    DISABLE_VIEW_INCREMENT
}

object AyuGhostPolicy {
    const val OFFLINE_DEBOUNCE_MS: Long = 3000L
    const val OFFLINE_RETRY_BASE_MS: Long = 3000L
    const val OFFLINE_RETRY_MAX_MS: Long = 60000L
    const val OFFLINE_MAX_RETRIES: Int = 5
    const val DEFAULT_SCHEDULE_DELAY_SECONDS: Int = 12
    const val VOICE_SCHEDULE_DELAY_SECONDS: Int = 17

    @JvmStatic
    @JvmOverloads
    fun evaluateRequest(
        settings: AyuGhostAccountSettings,
        kind: GhostRequestKind,
        isBypassed: Boolean = false,
        isContentPassthrough: Boolean = false
    ): GhostDecision {
        if (isBypassed) {
            return GhostDecision.ALLOW
        }
        return when (kind) {
            GhostRequestKind.READ_HISTORY ->
                if (!settings.sendReadMessages) GhostDecision.BLOCK_WITH_ERROR else GhostDecision.ALLOW

            GhostRequestKind.READ_MESSAGE_CONTENTS ->
                if (!settings.sendReadMessages && !isContentPassthrough) {
                    GhostDecision.BLOCK_WITH_ERROR
                } else {
                    GhostDecision.ALLOW
                }

            GhostRequestKind.READ_STORIES ->
                if (!settings.sendReadStories) GhostDecision.BLOCK_WITH_ERROR else GhostDecision.ALLOW

            GhostRequestKind.SET_TYPING ->
                if (!settings.sendUploadProgress) GhostDecision.BLOCK_WITH_BOOL_TRUE else GhostDecision.ALLOW

            GhostRequestKind.UPDATE_STATUS_ONLINE ->
                if (!settings.sendOnlinePackets) GhostDecision.FORCE_OFFLINE else GhostDecision.ALLOW

            GhostRequestKind.UPDATE_STATUS_OFFLINE -> GhostDecision.ALLOW

            GhostRequestKind.GET_MESSAGES_VIEWS ->
                if (!settings.sendReadMessages) GhostDecision.DISABLE_VIEW_INCREMENT else GhostDecision.ALLOW

            GhostRequestKind.OTHER -> GhostDecision.ALLOW
        }
    }

    @JvmStatic
    @JvmOverloads
    fun computeScheduleDate(
        nowSeconds: Int,
        baseDelaySeconds: Int = DEFAULT_SCHEDULE_DELAY_SECONDS,
        proxyEnabled: Boolean = false
    ): Int {
        val delay = if (proxyEnabled) {
            (baseDelaySeconds * 6 + 4) / 5
        } else {
            baseDelaySeconds
        }
        return nowSeconds + delay.coerceAtLeast(1)
    }

    @JvmStatic
    fun computeEffectiveNotify(
        settings: AyuGhostAccountSettings,
        requestedNotify: Boolean
    ): Boolean = if (settings.shouldSendWithoutSound()) !requestedNotify else requestedNotify

    @JvmStatic
    fun shouldSuggestGhostBeforeStory(
        settings: AyuGhostAccountSettings,
        isOwnStory: Boolean
    ): Boolean =
        !isOwnStory &&
            settings.suggestGhostModeBeforeViewingStory &&
            settings.sendReadStories &&
            !settings.sendReadStoriesLocked &&
            !settings.isGhostModeActive()
}
