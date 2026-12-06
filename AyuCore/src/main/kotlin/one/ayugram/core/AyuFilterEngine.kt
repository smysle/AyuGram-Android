package one.ayugram.core

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

data class AyuFilterApplyPlan @JvmOverloads constructor(
    val newFilters: List<AyuRegexFilter> = emptyList(),
    val updatedFilters: List<AyuRegexFilter> = emptyList(),
    val removedFilterIds: List<String> = emptyList(),
    val newExclusions: List<AyuFilterExclusion> = emptyList(),
    val removedExclusions: List<AyuFilterExclusion> = emptyList()
) {
    fun isEmpty(): Boolean =
        newFilters.isEmpty() &&
            updatedFilters.isEmpty() &&
            removedFilterIds.isEmpty() &&
            newExclusions.isEmpty() &&
            removedExclusions.isEmpty()
}

data class AyuFilterEvaluationInput @JvmOverloads constructor(
    val dialogId: Long,
    val isBroadcastChannel: Boolean,
    val isOutgoing: Boolean,
    val senderId: Long,
    val forwardedFromId: Long = 0L,
    val viaBotId: Long = 0L,
    val repliedToSenderId: Long = 0L,
    val text: String = ""
)

object AyuFilterEngine {
    const val REGEX_STEP_LIMIT: Int = 2000
    private const val REGEX_OPS_BUDGET: Int = REGEX_STEP_LIMIT * 32
    private const val MAX_PATTERN_CACHE_SIZE: Int = 256

    private data class PatternKey(val pattern: String, val caseInsensitive: Boolean)

    private val patternCacheLock = Any()
    private val patternCache = object : LinkedHashMap<PatternKey, Pattern?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PatternKey, Pattern?>?): Boolean =
            size > MAX_PATTERN_CACHE_SIZE
    }

    @JvmStatic
    fun isValidRegex(pattern: String): Boolean {
        if (pattern.isEmpty()) return false
        return try {
            Pattern.compile(pattern, Pattern.MULTILINE)
            true
        } catch (_: PatternSyntaxException) {
            false
        }
    }

    @JvmStatic
    fun matchesSingleFilter(filter: AyuRegexFilter, text: String): Boolean {
        if (!filter.enabled || filter.text.isEmpty()) {
            return false
        }
        val compiled = getOrCompilePattern(filter.text, filter.caseInsensitive) ?: return false
        val found = try {
            val bounded = BoundedCharSequence(text, REGEX_OPS_BUDGET)
            compiled.matcher(bounded).find()
        } catch (_: RegexStepLimitExceededException) {
            // Fail open on ReDoS / excessive backtracking, matching Desktop ICU time/stack abort.
            return false
        } catch (_: StackOverflowError) {
            return false
        }
        return if (filter.reversed) !found else found
    }

    @JvmStatic
    fun matchesRegexFilters(
        dialogId: Long,
        text: String,
        filters: List<AyuRegexFilter>,
        exclusions: Set<AyuFilterExclusion>
    ): Boolean {
        if (text.isEmpty() || filters.isEmpty()) {
            return false
        }

        // 1. Per-dialog filters first (exact Desktop evaluation order).
        for (filter in filters) {
            if (filter.dialogId != dialogId) continue
            if (!filter.enabled || filter.text.isEmpty()) continue
            if (matchesSingleFilter(filter, text)) {
                return true
            }
        }

        // 2. Shared (global) filters next, skipping any excluded for this dialogId.
        var excludedIds: HashSet<String>? = null
        if (exclusions.isNotEmpty()) {
            for (ex in exclusions) {
                if (ex.dialogId == dialogId) {
                    if (excludedIds == null) excludedIds = HashSet()
                    excludedIds.add(ex.filterId)
                    AyuFilterBackupCodec.canonicalizeUuid(ex.filterId)?.let { excludedIds.add(it) }
                }
            }
        }

        for (filter in filters) {
            if (filter.dialogId != null) continue
            if (!filter.enabled || filter.text.isEmpty()) continue
            if (excludedIds != null) {
                if (filter.id in excludedIds) continue
                val canonical = AyuFilterBackupCodec.canonicalizeUuid(filter.id)
                if (canonical != null && canonical in excludedIds) continue
            }
            if (matchesSingleFilter(filter, text)) {
                return true
            }
        }

        return false
    }

    @JvmStatic
    fun isPeerBlockedOrShadowBanned(
        settings: AyuSettingsModel,
        peerId: Long,
        isUserBlocked: Boolean
    ): Boolean {
        if (!settings.filtersEnabled || peerId == 0L) {
            return false
        }
        if (peerId in settings.shadowBanIds) {
            return true
        }
        return isUserBlocked && settings.hideFromBlocked
    }

    @JvmStatic
    fun shouldFilterMessage(
        settings: AyuSettingsModel,
        input: AyuFilterEvaluationInput,
        blockedPeerIds: Set<Long>,
        filters: List<AyuRegexFilter>,
        exclusions: Set<AyuFilterExclusion>
    ): Boolean {
        // 1. Master gate: filtersEnabled gates everything (ShadowBan, blocked, replies-to-blocked, regex).
        if (!settings.filtersEnabled) {
            return false
        }

        // 2. Outgoing messages are never filtered.
        if (input.isOutgoing) {
            return false
        }

        val shadowBans = settings.shadowBanIds

        // 3. Blocked / ShadowBan checks run BEFORE filtersEnabledInChats.
        // 3a. Direct sender (exempts direct DM where senderId == dialogId).
        if (input.senderId != 0L && input.senderId != input.dialogId) {
            if (input.senderId in shadowBans) {
                return true
            }
            if (settings.hideFromBlocked && input.senderId in blockedPeerIds) {
                return true
            }
        }

        // 3b. Forwarded original sender (no DM exemption).
        if (input.forwardedFromId != 0L) {
            if (input.forwardedFromId in shadowBans) {
                return true
            }
            if (settings.hideFromBlocked && input.forwardedFromId in blockedPeerIds) {
                return true
            }
        }

        // 3c. Inline via_bot_id.
        if (input.viaBotId != 0L) {
            if (input.viaBotId in shadowBans) {
                return true
            }
            if (settings.hideFromBlocked && input.viaBotId in blockedPeerIds) {
                return true
            }
        }

        // 3d. Replies to blocked or shadow-banned sender (works independently of hideFromBlocked, exempts DM peer).
        if (settings.hideRepliesToBlocked &&
            input.repliedToSenderId != 0L &&
            input.repliedToSenderId != input.dialogId
        ) {
            if (input.repliedToSenderId in shadowBans || input.repliedToSenderId in blockedPeerIds) {
                return true
            }
        }

        // 4. Regex scope: broadcast channels always, other chats only when filtersEnabledInChats is true.
        if (settings.filtersEnabledInChats || input.isBroadcastChannel) {
            return matchesRegexFilters(input.dialogId, input.text, filters, exclusions)
        }

        return false
    }

    @JvmStatic
    fun planBackupMerge(
        existingFilters: List<AyuRegexFilter>,
        existingExclusions: List<AyuFilterExclusion>,
        backup: AyuFilterBackup
    ): AyuFilterApplyPlan {
        if (backup.version > AyuFilterBackupCodec.BACKUP_VERSION || backup.version < 1) {
            return AyuFilterApplyPlan()
        }

        val existingById = LinkedHashMap<String, AyuRegexFilter>(existingFilters.size * 2)
        for (filter in existingFilters) {
            val canonicalId = AyuFilterBackupCodec.canonicalizeUuid(filter.id) ?: continue
            existingById[canonicalId] = filter.copy(id = canonicalId)
        }

        val existingExSet = HashSet<AyuFilterExclusion>(existingExclusions.size * 2)
        for (ex in existingExclusions) {
            val canonicalId = AyuFilterBackupCodec.canonicalizeUuid(ex.filterId) ?: continue
            existingExSet.add(ex.copy(filterId = canonicalId))
        }

        val newFiltersMap = LinkedHashMap<String, AyuRegexFilter>()
        val updatedFiltersMap = LinkedHashMap<String, AyuRegexFilter>()
        for (rawFilter in backup.filters) {
            val canonicalId = AyuFilterBackupCodec.canonicalizeUuid(rawFilter.id) ?: continue
            val normalized = rawFilter.copy(id = canonicalId)
            val existing = existingById[canonicalId]
            if (existing != null) {
                if (existing != normalized) {
                    updatedFiltersMap[canonicalId] = normalized
                } else {
                    updatedFiltersMap.remove(canonicalId)
                }
            } else {
                newFiltersMap[canonicalId] = normalized
            }
        }

        val newExclusions = ArrayList<AyuFilterExclusion>()
        val seenNewEx = HashSet<AyuFilterExclusion>()
        for (rawEx in backup.exclusions) {
            val canonicalId = AyuFilterBackupCodec.canonicalizeUuid(rawEx.filterId) ?: continue
            val normalized = rawEx.copy(filterId = canonicalId)
            if (normalized !in existingExSet && seenNewEx.add(normalized)) {
                newExclusions.add(normalized)
            }
        }

        val removedFilterIds = ArrayList<String>()
        val seenRemovedIds = HashSet<String>()
        for (rawId in backup.removeFiltersById.orEmpty()) {
            val canonicalId = AyuFilterBackupCodec.canonicalizeUuid(rawId) ?: continue
            if (canonicalId in existingById && seenRemovedIds.add(canonicalId)) {
                removedFilterIds.add(canonicalId)
            }
        }

        val removedExclusions = ArrayList<AyuFilterExclusion>()
        val seenRemovedEx = HashSet<AyuFilterExclusion>()
        for (rawEx in backup.removeExclusions.orEmpty()) {
            val canonicalId = AyuFilterBackupCodec.canonicalizeUuid(rawEx.filterId) ?: continue
            val normalized = rawEx.copy(filterId = canonicalId)
            if (normalized in existingExSet && seenRemovedEx.add(normalized)) {
                removedExclusions.add(normalized)
            }
        }

        return AyuFilterApplyPlan(
            newFilters = newFiltersMap.values.toList(),
            updatedFilters = updatedFiltersMap.values.toList(),
            removedFilterIds = removedFilterIds,
            newExclusions = newExclusions,
            removedExclusions = removedExclusions
        )
    }

    private fun getOrCompilePattern(pattern: String, caseInsensitive: Boolean): Pattern? {
        val key = PatternKey(pattern, caseInsensitive)
        synchronized(patternCacheLock) {
            if (patternCache.containsKey(key)) {
                return patternCache[key]
            }
        }
        val flags = Pattern.MULTILINE or if (caseInsensitive) {
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        } else {
            0
        }
        val compiled = try {
            Pattern.compile(pattern, flags)
        } catch (_: PatternSyntaxException) {
            null
        }
        synchronized(patternCacheLock) {
            patternCache[key] = compiled
        }
        return compiled
    }

    private class RegexStepLimitExceededException : RuntimeException()

    private class BoundedCharSequence(
        private val delegate: CharSequence,
        private val maxOps: Int
    ) : CharSequence {
        private var ops = 0

        override val length: Int
            get() = delegate.length

        override fun get(index: Int): Char {
            if (++ops > maxOps) {
                throw RegexStepLimitExceededException()
            }
            return delegate[index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            BoundedCharSequence(delegate.subSequence(startIndex, endIndex), maxOps - ops)

        override fun toString(): String = delegate.toString()
    }
}
