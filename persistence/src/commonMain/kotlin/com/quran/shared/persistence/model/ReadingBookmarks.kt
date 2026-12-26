package com.quran.shared.persistence.model

import com.quran.shared.mutations.trimLikeServer
import com.quran.shared.persistence.util.distantPastPlatformDateTime
import com.quran.shared.persistence.util.fromPlatform
import com.quran.shared.syncv2.types.Verses

/**
 * The reading bookmarks at one moment, read in one mushaf, and the rules both apps share about them. It never changes:
 * a new save gives a new one.
 *
 * It keeps no memory of what the reader did: the app remembers the last bookmark used and passes it in.
 *
 * @param bookmarks at most one per slot. A missing slot was never saved: it's empty, with an empty id and the oldest
 *   date.
 * @param mushaf the mushaf the app shows, which page bookmarks are pages of.
 */
class ReadingBookmarks(bookmarks: List<ReadingBookmark>, private val mushaf: Mushaf) {

    /** All three as Teal, Red, Orange, the empty ones included. */
    val all: List<ReadingBookmark> = ORDER.map { slot ->
        bookmarks.firstOrNull { it.slot == slot } ?: neverSavedReadingBookmark(slot)
    }

    /** Those with a name or a place, as Teal, Red, Orange. If there are none, an empty Teal. */
    val enabled: List<ReadingBookmark> = all.filter { it.isInUse }.ifEmpty { all.take(1) }

    /** The colors a new bookmark can take, in the same order. Empty when all three are in use. */
    val slotsToAdd: List<ReadingBookmarkSlot> = all.filterNot { it.isInUse }.map { it.slot }

    /**
     * The bookmark a button on [pages], the pages on screen, acts on. The first of these:
     * 1. a page bookmark on one of [pages]: [lastUsed]'s if it's there, or else the newest. An ayah bookmark on them
     *   is at another place, so it only counts for the guess;
     * 2. [lastUsed]'s, even when it's empty, so one the reader just cleared stays on offer;
     * 3. the nearby guess: the newest one on [pages], ayah bookmarks included, or else the closest one behind the
     *   first page, when it's a clear choice;
     * 4. the most recently changed one with a place;
     * 5. the first of [enabled].
     */
    fun suggested(pages: List<Int>, lastUsed: ReadingBookmarkSlot?): ReadingBookmark =
        suggested(lastUsed, guessPages = pages) { it is PageReadingBookmark && pageOf(it) in pages }

    /**
     * The bookmark a button on [ayah] acts on, chosen as for pages. Only a bookmark on that very ayah is there; one
     * elsewhere on its page counts for the guess, after [lastUsed]'s.
     *
     * [Mushaf.WARSH] and [Mushaf.QALOUN] have no page tables to tell an ayah's page, so there is no guess for an ayah
     * in them, and the guess for pages skips ayah bookmarks.
     */
    fun suggested(ayah: ReadingBookmarkPlace.Ayah, lastUsed: ReadingBookmarkSlot?): ReadingBookmark =
        suggested(lastUsed, guessPages = listOfNotNull(pageOf(ayah.sura, ayah.ayah))) {
            it is AyahReadingBookmark && it.sura == ayah.sura && it.ayah == ayah.ayah
        }

    /** A copy with one bookmark changed, to draw a change before it's saved. */
    fun replacing(bookmark: ReadingBookmark): ReadingBookmarks =
        ReadingBookmarks(all.map { if (it.slot == bookmark.slot) bookmark else it }, mushaf)

    override fun equals(other: Any?): Boolean = other is ReadingBookmarks && all == other.all && mushaf == other.mushaf

    override fun hashCode(): Int = 31 * all.hashCode() + mushaf.hashCode()

    private fun suggested(
        lastUsed: ReadingBookmarkSlot?,
        guessPages: List<Int>,
        isHere: (ReadingBookmark) -> Boolean
    ): ReadingBookmark {
        val placed = all.filter { it.isPlaced }
        val here = placed.filter(isHere)
        return here.firstOrNull { it.slot == lastUsed }
            ?: here.newest()
            ?: all.firstOrNull { it.slot == lastUsed }
            ?: nearby(guessPages, placed)
            ?: placed.newest()
            ?: enabled.first()
    }

    /**
     * The guess both apps make (quran_android's `ReadingBookmarkSelector`): the newest one on [pages], or else the
     * closest one behind the first of them when the next one behind is clearly further.
     */
    private fun nearby(pages: List<Int>, placed: List<ReadingBookmark>): ReadingBookmark? {
        val firstPage = pages.firstOrNull() ?: return null
        placed.filter { pageOf(it) in pages }.newest()?.let { return it }

        val behind = placed.mapNotNull { bookmark -> pageOf(bookmark)?.let { bookmark to firstPage - it } }
            .filter { (_, distance) -> distance > 0 }
            .sortedBy { it.second }
        val (closest, distance) = behind.firstOrNull() ?: return null
        val nextDistance = behind.getOrNull(1)?.second
        val isClear = when {
            distance <= 25 -> nextDistance == null || nextDistance - distance >= 3
            distance <= 40 -> nextDistance != null && nextDistance >= 2 * distance
            else -> false
        }
        return closest.takeIf { isClear }
    }

    private fun pageOf(bookmark: ReadingBookmark): Int? = when (bookmark) {
        is PageReadingBookmark -> bookmark.page.takeIf { bookmark.mushaf == mushaf }
        is AyahReadingBookmark -> pageOf(bookmark.sura, bookmark.ayah)
        is EmptyReadingBookmark -> null
    }

    private fun pageOf(sura: Int, ayah: Int): Int? {
        val layout = mushaf.layout ?: return null
        return Verses.idOf(sura, ayah)?.let { mushaf.toAppPage(layout.pageOf(it)) }
    }

    private companion object {
        /** The order lists show them in, and new ones are added in. */
        val ORDER = listOf(ReadingBookmarkSlot.TEAL, ReadingBookmarkSlot.RED, ReadingBookmarkSlot.ORANGE)
    }
}

internal fun neverSavedReadingBookmark(slot: ReadingBookmarkSlot): ReadingBookmark =
    EmptyReadingBookmark(slot, name = null, lastUpdated = distantPastPlatformDateTime(), id = "")

private val ReadingBookmark.isPlaced: Boolean get() = this !is EmptyReadingBookmark

private val ReadingBookmark.isInUse: Boolean get() = isPlaced || !name?.trimLikeServer().isNullOrEmpty()

/** The most recently changed; between equal times, the first in the list's order. */
private fun List<ReadingBookmark>.newest(): ReadingBookmark? = maxByOrNull { it.lastUpdated.fromPlatform() }
