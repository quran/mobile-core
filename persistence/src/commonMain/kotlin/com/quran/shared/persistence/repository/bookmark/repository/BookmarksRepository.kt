package com.quran.shared.persistence.repository.bookmark.repository

import com.quran.shared.mutations.ActionId
import com.quran.shared.persistence.model.BookmarkCollectionsReplacementResult
import com.quran.shared.persistence.util.PlatformDateTime
import com.rickclephas.kmp.nativecoroutines.NativeCoroutines

interface BookmarksRepository {
    /**
     * Replaces an ayah bookmark's saved collection memberships exactly.
     *
     * Non-empty memberships create the bookmark if needed. Empty memberships remove the saved
     * bookmark, or do nothing when it does not exist. Highlight collection memberships are always
     * preserved and excluded from replacement. New memberships are dated now, and those that stay
     * keep their dates.
     */
    @NativeCoroutines
    suspend fun replaceAyahBookmarkCollections(
        sura: Int,
        ayah: Int,
        collectionIds: List<String>
    ): BookmarkCollectionsReplacementResult

    /**
     * Replaces an ayah bookmark's saved collection memberships exactly with an explicit mutation
     * timestamp.
     *
     * Non-empty memberships create the bookmark if needed. Empty memberships remove the saved
     * bookmark, or do nothing when it does not exist. Highlight collection memberships are always
     * preserved and excluded from replacement. New memberships are dated [timestamp], and those
     * that stay keep their dates.
     */
    @NativeCoroutines
    suspend fun replaceAyahBookmarkCollections(
        sura: Int,
        ayah: Int,
        collectionIds: List<String>,
        timestamp: PlatformDateTime
    ): BookmarkCollectionsReplacementResult

    /**
     * Replaces an ayah bookmark's saved collection memberships and attaches an optional validated
     * lowercase UUIDv4 [actionId] to any newly created memberships for sync attribution.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun replaceAyahBookmarkCollections(
        sura: Int,
        ayah: Int,
        collectionIds: List<String>,
        actionId: String?
    ): BookmarkCollectionsReplacementResult {
        ActionId.requireValidOrNull(actionId)
        return replaceAyahBookmarkCollections(sura, ayah, collectionIds)
    }

    /**
     * Replaces an ayah bookmark's saved collection memberships with an explicit [timestamp] and
     * optional validated lowercase UUIDv4 [actionId] on newly created memberships.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun replaceAyahBookmarkCollections(
        sura: Int,
        ayah: Int,
        collectionIds: List<String>,
        timestamp: PlatformDateTime,
        actionId: String?
    ): BookmarkCollectionsReplacementResult {
        ActionId.requireValidOrNull(actionId)
        return replaceAyahBookmarkCollections(sura, ayah, collectionIds, timestamp)
    }
}
