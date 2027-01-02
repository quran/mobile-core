package com.quran.shared.persistence.repository.readingbookmark.repository

import com.quran.shared.mutations.ActionId
import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.ReadingBookmark
import com.quran.shared.persistence.model.ReadingBookmarkPlace
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.persistence.model.ReadingBookmarks
import com.quran.shared.persistence.util.PlatformDateTime
import com.rickclephas.kmp.nativecoroutines.NativeCoroutines
import kotlinx.coroutines.flow.Flow

/**
 * The three reading bookmark slots. Every call that can return a page bookmark takes the [Mushaf] the app shows and
 * returns pages of it, mapped from whichever mushaf they were set in.
 */
interface ReadingBookmarksRepository {
    @NativeCoroutines
    suspend fun getReadingBookmarks(mushaf: Mushaf): ReadingBookmarks

    @NativeCoroutines
    fun getReadingBookmarksFlow(mushaf: Mushaf): Flow<ReadingBookmarks>

    @NativeCoroutines
    suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int
    ): ReadingBookmark

    @NativeCoroutines
    suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime
    ): ReadingBookmark

    /**
     * Sets [slot] to an ayah and attaches an optional validated lowercase UUIDv4 [actionId] when
     * the slot is being created locally for the first time.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int,
        actionId: String?
    ): ReadingBookmark {
        ActionId.requireValidOrNull(actionId)
        return setAyahReadingBookmark(slot, sura, ayah)
    }

    /**
     * Sets [slot] to an ayah with an explicit [timestamp] and optional validated lowercase UUIDv4
     * [actionId] when the slot is being created locally for the first time.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingBookmark {
        ActionId.requireValidOrNull(actionId)
        return setAyahReadingBookmark(slot, sura, ayah, timestamp)
    }

    /**
     * Sets [slot] to [page] of [mushaf], numbered the way apps number that mushaf's pages (see [Mushaf]).
     *
     * @throws IllegalArgumentException when [mushaf] has no such page.
     */
    @NativeCoroutines
    suspend fun setPageReadingBookmark(slot: ReadingBookmarkSlot, page: Int, mushaf: Mushaf): ReadingBookmark

    @NativeCoroutines
    suspend fun setPageReadingBookmark(
        slot: ReadingBookmarkSlot,
        page: Int,
        mushaf: Mushaf,
        timestamp: PlatformDateTime
    ): ReadingBookmark

    /**
     * Sets [slot] to [page] of [mushaf] and attaches an optional validated lowercase UUIDv4
     * [actionId] when the slot is being created locally for the first time.
     *
     * @throws IllegalArgumentException when [mushaf] has no such page or [actionId] is non-null
     *   and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun setPageReadingBookmark(
        slot: ReadingBookmarkSlot,
        page: Int,
        mushaf: Mushaf,
        actionId: String?
    ): ReadingBookmark {
        ActionId.requireValidOrNull(actionId)
        return setPageReadingBookmark(slot, page, mushaf)
    }

    /**
     * Sets [slot] to [page] of [mushaf] with an explicit [timestamp] and optional validated
     * lowercase UUIDv4 [actionId] when the slot is being created locally for the first time.
     *
     * @throws IllegalArgumentException when [mushaf] has no such page or [actionId] is non-null
     *   and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun setPageReadingBookmark(
        slot: ReadingBookmarkSlot,
        page: Int,
        mushaf: Mushaf,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingBookmark {
        ActionId.requireValidOrNull(actionId)
        return setPageReadingBookmark(slot, page, mushaf, timestamp)
    }

    @NativeCoroutines
    suspend fun renameReadingBookmark(slot: ReadingBookmarkSlot, name: String?, mushaf: Mushaf): ReadingBookmark

    @NativeCoroutines
    suspend fun renameReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String?,
        mushaf: Mushaf,
        timestamp: PlatformDateTime
    ): ReadingBookmark

    @NativeCoroutines
    suspend fun clearReadingBookmark(slot: ReadingBookmarkSlot): ReadingBookmark

    @NativeCoroutines
    suspend fun clearReadingBookmark(slot: ReadingBookmarkSlot, timestamp: PlatformDateTime): ReadingBookmark

    /** Gives an empty [slot] a [name] and a [place], or no place yet, in one write. */
    @NativeCoroutines
    suspend fun addReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String,
        place: ReadingBookmarkPlace?,
        timestamp: PlatformDateTime
    ): ReadingBookmark

    /**
     * Gives an empty [slot] a [name] and a [place], or no place yet, in one write and attaches an
     * optional validated lowercase UUIDv4 [actionId] when the slot is being created locally.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun addReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String,
        place: ReadingBookmarkPlace?,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingBookmark {
        ActionId.requireValidOrNull(actionId)
        return addReadingBookmark(slot, name, place, timestamp)
    }

    /** Empties [slot]'s name and place in one write. An empty slot isn't written. */
    @NativeCoroutines
    suspend fun deleteReadingBookmark(slot: ReadingBookmarkSlot, timestamp: PlatformDateTime): ReadingBookmark
}
