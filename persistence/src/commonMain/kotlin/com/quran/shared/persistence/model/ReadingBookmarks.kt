package com.quran.shared.persistence.model

import com.quran.shared.mutations.trimLikeServer
import com.quran.shared.persistence.util.distantPastPlatformDateTime
import com.quran.shared.persistence.util.fromPlatform
import com.quran.shared.syncv2.types.Verses

/**
 * The reading bookmarks at one moment, read in one mushaf, and the rules both apps share about them.
 *
 * @param bookmarks at most one per slot. A missing one was never saved: it's empty, with an empty id and the oldest date.
 */
class ReadingBookmarks(bookmarks: List<ReadingBookmark>, private val mushaf: Mushaf) {

    /** All three as Teal, Red, Orange. */
    val all: List<ReadingBookmark> = ORDER.map { slot ->
        bookmarks.firstOrNull { it.slot == slot } ?: neverSavedReadingBookmark(slot)
    }

    /** Those with a name or a place, or an empty Teal when there are none. */
    val enabled: List<ReadingBookmark> = all.filter { it.isInUse }.ifEmpty { all.take(1) }

    /** The colors a new bookmark can take. */
    val slotsToAdd: List<ReadingBookmarkSlot> = all.filterNot { it.isInUse }.map { it.slot }

    /**
     * The bookmark a button on [pages], the pages on screen, acts on. The first of these:
     * 1. a page bookmark on one of [pages]: the last used if it's there, or else the newest;
     * 2. the last used, even when it's empty, so one the reader just cleared stays on offer;
     * 3. the one just added, while it has a name and no place;
     * 4. a guess from where the Quran opened: the newest one on that ayah, or else on that page, or else the closest
     *   one behind it, when the next one behind is clearly further;
     * 5. the most recently changed one with a place;
     * 6. the first of [enabled].
     */
    fun suggested(pages: List<Int>, session: ReadingBookmarkSession): ReadingBookmark =
        suggested(session) { it.place is ReadingBookmarkPlace.Page && pageOf(it.place) in pages }

    /**
     * The bookmark a button on [ayah] acts on, chosen as for pages, but step 1 takes only a bookmark on that very ayah.
     */
    fun suggested(ayah: ReadingBookmarkPlace.Ayah, session: ReadingBookmarkSession): ReadingBookmark =
        suggested(session) { it.place == ayah }

    /** A copy with one bookmark changed, to draw a change before it's saved. */
    fun replacing(bookmark: ReadingBookmark): ReadingBookmarks =
        ReadingBookmarks(all.map { if (it.slot == bookmark.slot) bookmark else it }, mushaf)

    override fun equals(other: Any?): Boolean = other is ReadingBookmarks && all == other.all && mushaf == other.mushaf

    override fun hashCode(): Int = 31 * all.hashCode() + mushaf.hashCode()

    override fun toString(): String = "ReadingBookmarks(mushaf=$mushaf, all=$all)"

    private fun suggested(session: ReadingBookmarkSession, isHere: (ReadingBookmark) -> Boolean): ReadingBookmark {
        val placed = all.filter { it.place != null }
        val here = placed.filter(isHere)
        return here.firstOrNull { it.slot == session.lastUsed }
            ?: here.newest()
            ?: all.firstOrNull { it.slot == session.lastUsed }
            ?: all.firstOrNull { it.slot == session.justAdded && it.place == null && it.isInUse }
            ?: guess(session.openedAt, placed)
            ?: placed.newest()
            ?: enabled.first()
    }

    /** From quran_android's `ReadingBookmarkSelector`. */
    private fun guess(openedAt: ReadingBookmarkPlace?, placed: List<ReadingBookmark>): ReadingBookmark? {
        if (openedAt is ReadingBookmarkPlace.Ayah) placed.filter { it.place == openedAt }.newest()?.let { return it }

        val page = pageOf(openedAt) ?: return null
        val distances = placed.mapNotNull { bookmark -> pageOf(bookmark.place)?.let { bookmark to page - it } }
        distances.filter { (_, distance) -> distance == 0 }.map { it.first }.newest()?.let { return it }

        val behind = distances.filter { (_, distance) -> distance > 0 }.sortedBy { it.second }
        val (closest, distance) = behind.firstOrNull() ?: return null
        val nextDistance = behind.getOrNull(1)?.second
        val isClear = when {
            distance <= 25 -> nextDistance == null || nextDistance - distance >= 3
            distance <= 40 -> nextDistance != null && nextDistance >= 2 * distance
            else -> false
        }
        return closest.takeIf { isClear }
    }

    /** Null for a page of another mushaf, and for any ayah of [Mushaf.WARSH] and [Mushaf.QALOUN], which have no page tables. */
    private fun pageOf(place: ReadingBookmarkPlace?): Int? = when (place) {
        is ReadingBookmarkPlace.Page -> place.page.takeIf { place.mushaf == mushaf }
        is ReadingBookmarkPlace.Ayah -> mushaf.layout?.let { layout ->
            Verses.idOf(place.sura, place.ayah)?.let { mushaf.toAppPage(layout.pageOf(it)) }
        }
        null -> null
    }

    private companion object {
        /** The order apps show them in. */
        val ORDER = listOf(ReadingBookmarkSlot.TEAL, ReadingBookmarkSlot.RED, ReadingBookmarkSlot.ORANGE)
    }
}

internal fun neverSavedReadingBookmark(slot: ReadingBookmarkSlot): ReadingBookmark =
    ReadingBookmark(id = "", slot, name = null, place = null, lastUpdated = distantPastPlatformDateTime())

private val ReadingBookmark.isInUse: Boolean get() = place != null || !name?.trimLikeServer().isNullOrEmpty()

/** Between equal times, the first in the list. */
private fun List<ReadingBookmark>.newest(): ReadingBookmark? = maxByOrNull { it.lastUpdated.fromPlatform() }
