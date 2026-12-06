package one.ayugram.core

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject

data class AyuRegexFilter(
    val id: String,
    val text: String,
    val enabled: Boolean,
    val reversed: Boolean,
    val caseInsensitive: Boolean,
    val dialogId: Long? = null
) {
    fun idBytes(): ByteArray =
        AyuFilterBackupCodec.parseFilterId(id)
            ?: throw IllegalArgumentException("Invalid filter UUID: $id")

    fun idHex(): String = AyuFilterBackupCodec.bytesToHex(idBytes())
}

data class AyuFilterExclusion(
    val dialogId: Long,
    val filterId: String
)

data class AyuFilterBackup(
    val version: Int = AyuFilterBackupCodec.BACKUP_VERSION,
    val filters: List<AyuRegexFilter> = emptyList(),
    val exclusions: List<AyuFilterExclusion> = emptyList(),
    val removeFiltersById: List<String>? = null,
    val removeExclusions: List<AyuFilterExclusion>? = null,
    val peers: Map<Long, String> = emptyMap()
)

data class AyuFilterImportResult(
    val accepted: Boolean,
    val backup: AyuFilterBackup? = null,
    val error: String? = null
)

object AyuFilterBackupCodec {
    const val BACKUP_VERSION = 2
    const val MAX_IMPORT_BYTES = AyuBackupCodec.MAX_IMPORT_BYTES

    private val gson = GsonBuilder().serializeNulls().disableHtmlEscaping().create()

    @JvmStatic
    fun parseFilterId(raw: String): ByteArray? {
        val trimmed = raw.trim()
        val hex = when (trimmed.length) {
            32 -> trimmed
            36 -> {
                if (trimmed[8] != '-' || trimmed[13] != '-' || trimmed[18] != '-' || trimmed[23] != '-') {
                    return null
                }
                buildString(32) {
                    append(trimmed, 0, 8)
                    append(trimmed, 9, 13)
                    append(trimmed, 14, 18)
                    append(trimmed, 19, 23)
                    append(trimmed, 24, 36)
                }
            }
            else -> return null
        }

        val out = ByteArray(16)
        for (i in 0 until 16) {
            val hi = hexDigit(hex[i * 2])
            val lo = hexDigit(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    @JvmStatic
    fun formatCanonicalUuid(bytes: ByteArray): String {
        require(bytes.size == 16) { "UUID byte array must be exactly 16 bytes" }
        val hex = bytesToHex(bytes)
        return buildString(36) {
            append(hex, 0, 8).append('-')
            append(hex, 8, 12).append('-')
            append(hex, 12, 16).append('-')
            append(hex, 16, 20).append('-')
            append(hex, 20, 32)
        }
    }

    @JvmStatic
    fun canonicalizeUuid(raw: String): String? {
        if (isCanonicalUuid(raw)) {
            return raw
        }
        return parseFilterId(raw)?.let { formatCanonicalUuid(it) }
    }

    internal fun isCanonicalUuid(raw: String): Boolean {
        if (raw.length != 36) return false
        if (raw[8] != '-' || raw[13] != '-' || raw[18] != '-' || raw[23] != '-') return false
        for (i in 0 until 36) {
            if (i == 8 || i == 13 || i == 18 || i == 23) continue
            val c = raw[i]
            if (!((c in '0'..'9') || (c in 'a'..'f'))) return false
        }
        return true
    }

    @JvmStatic
    fun bytesToHex(bytes: ByteArray): String = one.ayugram.core.bytesToHex(bytes)

    @JvmStatic
    fun importJson(json: String): AyuFilterImportResult {
        if (exceedsUtf8ByteLimit(json, MAX_IMPORT_BYTES)) {
            return AyuFilterImportResult(
                accepted = false,
                error = "Filter backup payload exceeds maximum size of 5 MiB"
            )
        }
        val root = AyuBackupCodec.parseStrictJson(json)
            ?: return AyuFilterImportResult(accepted = false, error = "Malformed JSON")
        if (!root.isJsonObject) {
            return AyuFilterImportResult(accepted = false, error = "Filter backup root must be a JSON object")
        }

        val obj = root.asJsonObject
        val version = AyuBackupCodec.extractExactInt(obj.get("version"))
            ?: return AyuFilterImportResult(accepted = false, error = "Missing or invalid integer version")
        if (version < 1 || version > BACKUP_VERSION) {
            return AyuFilterImportResult(accepted = false, error = "Unsupported filter backup version: $version")
        }

        val filters = ArrayList<AyuRegexFilter>()
        val filtersEl = obj.get("filters")
        if (filtersEl != null && filtersEl.isJsonArray) {
            for (item in filtersEl.asJsonArray) {
                if (!item.isJsonObject) continue
                val fObj = item.asJsonObject
                val idEl = fObj.get("id")
                val rawId = if (idEl != null && idEl.isJsonPrimitive && idEl.asJsonPrimitive.isString) {
                    idEl.asString
                } else {
                    continue
                }
                val canonicalId = canonicalizeUuid(rawId) ?: continue

                val textEl = fObj.get("text")
                val text = if (textEl != null && textEl.isJsonPrimitive && textEl.asJsonPrimitive.isString) {
                    textEl.asString
                } else {
                    continue
                }

                val enabled = getBoolean(fObj, "enabled", true)
                val reversed = getBoolean(fObj, "reversed", false)
                val caseInsensitive = getBoolean(fObj, "caseInsensitive", false)

                val dialogEl = fObj.get("dialogId")
                val dialogId = when {
                    dialogEl == null || dialogEl.isJsonNull -> null
                    else -> AyuBackupCodec.extractExactLong(dialogEl) ?: continue
                }

                filters.add(
                    AyuRegexFilter(
                        id = canonicalId,
                        text = text,
                        enabled = enabled,
                        reversed = reversed,
                        caseInsensitive = caseInsensitive,
                        dialogId = dialogId
                    )
                )
            }
        }

        val exclusions = decodeExclusions(obj.get("exclusions"))

        val removeFiltersEl = obj.get("removeFiltersById")
        val removeFiltersById = if (removeFiltersEl != null && removeFiltersEl.isJsonArray) {
            val list = ArrayList<String>()
            for (item in removeFiltersEl.asJsonArray) {
                if (item.isJsonPrimitive && item.asJsonPrimitive.isString) {
                    canonicalizeUuid(item.asString)?.let { list.add(it) }
                }
            }
            list
        } else {
            null
        }

        val removeExclusionsEl = obj.get("removeExclusions")
        val removeExclusions = if (removeExclusionsEl != null && removeExclusionsEl.isJsonArray) {
            decodeExclusions(removeExclusionsEl)
        } else {
            null
        }

        val peers = LinkedHashMap<Long, String>()
        val peersEl = obj.get("peers")
        if (peersEl != null && peersEl.isJsonObject) {
            for ((k, v) in peersEl.asJsonObject.entrySet()) {
                val dialogId = k.toLongOrNull() ?: continue
                if (dialogId == 0L) continue
                if (v.isJsonPrimitive && v.asJsonPrimitive.isString) {
                    val hint = v.asString
                    if (hint.isNotEmpty()) {
                        peers[dialogId] = hint
                    }
                }
            }
        }

        return AyuFilterImportResult(
            accepted = true,
            backup = AyuFilterBackup(
                version = version,
                filters = filters,
                exclusions = exclusions,
                removeFiltersById = removeFiltersById,
                removeExclusions = removeExclusions,
                peers = peers
            )
        )
    }

    @JvmStatic
    fun exportJsonObject(backup: AyuFilterBackup): JsonObject {
        val root = JsonObject()
        root.addProperty("version", BACKUP_VERSION)

        val filtersArr = JsonArray()
        for (filter in backup.filters) {
            val canonicalId = canonicalizeUuid(filter.id) ?: continue
            val fObj = JsonObject()
            fObj.addProperty("id", canonicalId)
            fObj.addProperty("text", filter.text)
            fObj.addProperty("enabled", filter.enabled)
            fObj.addProperty("reversed", filter.reversed)
            fObj.addProperty("caseInsensitive", filter.caseInsensitive)
            if (filter.dialogId == null) {
                fObj.add("dialogId", JsonNull.INSTANCE)
            } else {
                fObj.addProperty("dialogId", filter.dialogId)
            }
            filtersArr.add(fObj)
        }
        root.add("filters", filtersArr)

        root.add("exclusions", encodeExclusions(backup.exclusions))

        if (backup.removeFiltersById == null) {
            root.add("removeFiltersById", JsonNull.INSTANCE)
        } else {
            val arr = JsonArray()
            for (id in backup.removeFiltersById) {
                canonicalizeUuid(id)?.let { arr.add(it) }
            }
            root.add("removeFiltersById", arr)
        }

        if (backup.removeExclusions == null) {
            root.add("removeExclusions", JsonNull.INSTANCE)
        } else {
            root.add("removeExclusions", encodeExclusions(backup.removeExclusions))
        }

        val peersObj = JsonObject()
        for ((dialogId, hint) in backup.peers) {
            if (dialogId != 0L && hint.isNotEmpty()) {
                peersObj.addProperty(dialogId.toString(), hint)
            }
        }
        root.add("peers", peersObj)

        return root
    }

    @JvmStatic
    fun exportJson(backup: AyuFilterBackup): String =
        gson.toJson(exportJsonObject(backup))

    private fun decodeExclusions(element: JsonElement?): List<AyuFilterExclusion> {
        val list = ArrayList<AyuFilterExclusion>()
        if (element == null || !element.isJsonArray) return list
        for (item in element.asJsonArray) {
            if (!item.isJsonObject) continue
            val eObj = item.asJsonObject
            val dialogId = AyuBackupCodec.extractExactLong(eObj.get("dialogId")) ?: continue
            val filterIdEl = eObj.get("filterId")
            val rawId = if (filterIdEl != null && filterIdEl.isJsonPrimitive && filterIdEl.asJsonPrimitive.isString) {
                filterIdEl.asString
            } else {
                continue
            }
            val canonicalId = canonicalizeUuid(rawId) ?: continue
            list.add(AyuFilterExclusion(dialogId = dialogId, filterId = canonicalId))
        }
        return list
    }

    private fun encodeExclusions(exclusions: List<AyuFilterExclusion>): JsonArray {
        val arr = JsonArray()
        for (ex in exclusions) {
            val canonicalId = canonicalizeUuid(ex.filterId) ?: continue
            val eObj = JsonObject()
            eObj.addProperty("dialogId", ex.dialogId)
            eObj.addProperty("filterId", canonicalId)
            arr.add(eObj)
        }
        return arr
    }

    private fun getBoolean(obj: JsonObject, key: String, defaultValue: Boolean): Boolean {
        val el = obj.get(key) ?: return defaultValue
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) el.asBoolean else defaultValue
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
