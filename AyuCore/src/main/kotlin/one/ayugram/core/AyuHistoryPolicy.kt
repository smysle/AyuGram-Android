package one.ayugram.core

import kotlin.math.abs

object AyuHistoryPolicy {
    const val DELETED_MESSAGE_ALPHA: Float = 0.7f

    @JvmStatic
    @JvmOverloads
    fun normalizeDialogId(
        bareId: Long,
        isUser: Boolean,
        isEncrypted: Boolean = false
    ): Long {
        if (isEncrypted) {
            return bareId
        }
        if (bareId == 0L) {
            return 0L
        }
        val magnitude = if (bareId == Long.MIN_VALUE) bareId else abs(bareId)
        return if (isUser) magnitude else -magnitude
    }

    @JvmStatic
    fun shouldSaveDeletedMessage(
        settings: AyuSettingsModel,
        isBotDialog: Boolean,
        isEphemeral: Boolean,
        hasTtl: Boolean,
        isScheduled: Boolean,
        forbidsSaving: Boolean
    ): Boolean {
        if (!settings.saveDeletedMessages) return false
        if (isEphemeral || hasTtl || isScheduled || forbidsSaving) return false
        if (isBotDialog && !settings.saveForBots) return false
        return true
    }

    @JvmStatic
    @JvmOverloads
    fun shouldSaveEditedMessage(
        settings: AyuSettingsModel,
        isOutgoingSelf: Boolean,
        isEditHide: Boolean,
        isEphemeral: Boolean,
        oldText: String?,
        newText: String?,
        sameEntities: Boolean,
        sameMedia: Boolean,
        isBotDialog: Boolean = false,
        hasTtl: Boolean = false,
        forbidsSaving: Boolean = false
    ): Boolean {
        if (!settings.saveMessagesHistory) return false
        if (isOutgoingSelf || isEditHide || isEphemeral || hasTtl || forbidsSaving) return false
        if (isBotDialog && !settings.saveForBots) return false
        val normalizedOld = oldText ?: ""
        val normalizedNew = newText ?: ""
        if (normalizedOld.isEmpty() && sameMedia) return false
        if (normalizedOld == normalizedNew && sameEntities && sameMedia) return false
        return true
    }

    @JvmStatic
    fun formatDeletedTimePrefix(settings: AyuSettingsModel): String =
        settings.deletedMark.trim()

    @JvmStatic
    fun formatEditedLabel(
        settings: AyuSettingsModel,
        fallbackLocalized: String
    ): String {
        val custom = settings.editedMark.trim()
        return if (custom.isNotEmpty() && !custom.equals("edited", ignoreCase = true)) {
            custom
        } else {
            fallbackLocalized
        }
    }
}
