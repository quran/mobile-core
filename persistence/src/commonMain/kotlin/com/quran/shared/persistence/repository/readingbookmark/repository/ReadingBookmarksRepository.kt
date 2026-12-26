package com.quran.shared.persistence.repository.readingbookmark.repository

import com.quran.shared.persistence.ReadingBookmarkInUseException
import com.quran.shared.persistence.TextLengthLimitException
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
    /** The slots that were ever saved. */
    @NativeCoroutines
    suspend fun getReadingBookmarks(mushaf: Mushaf): List<ReadingBookmark>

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

    /**
     * Gives [slot] a [name] and a [place], or no place yet, in one write. A page is returned in its own mushaf.
     *
     * @throws ReadingBookmarkInUseException when [slot] has a name or a place.
     * @throws TextLengthLimitException when [name] is blank or too long.
     * @throws IllegalArgumentException when [place] is a page its mushaf doesn't have.
     */
    @NativeCoroutines
    suspend fun addReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String,
        place: ReadingBookmarkPlace?,
        timestamp: PlatformDateTime
    ): ReadingBookmark

    /**
     * Empties [slot]'s name and place in one write, and returns the empty bookmark. A slot that is already empty isn't
     * written.
     */
    @NativeCoroutines
    suspend fun deleteReadingBookmark(slot: ReadingBookmarkSlot, timestamp: PlatformDateTime): ReadingBookmark
}
