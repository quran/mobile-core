package com.quran.shared.mutations

/**
 * Canonical client-generated RFC 4122 UUIDv4 action identifier shared between client analytics
 * (`action_id` event parameter) and backend write APIs (`x-action-id` HTTP header).
 *
 * Matches `quran.com-users-backend` (`apps/api/src/utils/actionId.ts`) and `data-engineering`:
 * strict lowercase UUIDv4 `^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$`.
 */
object ActionId {
    /** HTTP header name accepted by `quran.com-users-backend` `actionIdMiddleware`. */
    const val HEADER_NAME: String = "x-action-id"

    /** Strict canonical lowercase RFC 4122 UUIDv4 pattern. */
    val REGEX: Regex = Regex(
        "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$"
    )

    /** Returns `true` iff [value] is already a canonical lowercase RFC 4122 UUIDv4. */
    fun isValid(value: String?): Boolean = value != null && REGEX.matches(value)

    /**
     * Trims and lowercases [value], returning the canonical lowercase UUIDv4 or `null` when
     * [value] is `null` or not a valid RFC 4122 UUIDv4.
     *
     * Safe for transport-layer guards so malformed values are never emitted to the backend.
     */
    fun normalizeOrNull(value: String?): String? {
        if (value == null) return null
        val candidate = value.trim().lowercase()
        return candidate.takeIf { REGEX.matches(it) }
    }

    /**
     * Validates and normalizes an optional caller-supplied [value].
     *
     * - `null` returns `null` (backward-compatible omission).
     * - Valid RFC 4122 UUIDv4 (any case, optional surrounding whitespace) returns canonical lowercase.
     * - Any other non-null input (blank, malformed, wrong UUID version or variant) throws
     *   [IllegalArgumentException] without echoing the caller's raw value.
     */
    fun requireValidOrNull(value: String?): String? {
        if (value == null) return null
        return normalizeOrNull(value)
            ?: throw IllegalArgumentException("actionId must be a valid UUIDv4")
    }
}
