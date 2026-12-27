package com.quran.shared.persistence.model

/**
 * What decides which reading bookmark is suggested, besides the bookmarks themselves, until the Quran opens again. The
 * app keeps the current one in memory. To undo a change, it puts back the one from before.
 *
 * @property openedAt where the Quran opened, which the guess is measured from, however far the reader has moved since.
 * @property lastUsed the bookmark the Quran opened from, or the reader last used since. Null until there is one.
 * @property justAdded a bookmark added without a place, suggested until it gets one.
 */
data class ReadingBookmarkSession(
    val openedAt: ReadingBookmarkPlace? = null,
    val lastUsed: ReadingBookmarkSlot? = null,
    val justAdded: ReadingBookmarkSlot? = null
) {
    /** The Quran opened at [place], from the reading bookmark [slot], or null when it opened from anywhere else. */
    fun opened(place: ReadingBookmarkPlace, slot: ReadingBookmarkSlot?): ReadingBookmarkSession =
        ReadingBookmarkSession(openedAt = place, lastUsed = slot, justAdded = justAdded.unless(slot))

    /** The reader picked, set, moved or cleared [slot]. A cleared one stays on offer, so the next tap can't move another. */
    fun used(slot: ReadingBookmarkSlot): ReadingBookmarkSession = copy(lastUsed = slot, justAdded = justAdded.unless(slot))

    /** [slot] got a name and no place. */
    fun added(slot: ReadingBookmarkSlot): ReadingBookmarkSession = copy(justAdded = slot)

    /** [slot] was cleared outside the reader, so it had a place and is no longer just added. */
    fun cleared(slot: ReadingBookmarkSlot): ReadingBookmarkSession = copy(justAdded = justAdded.unless(slot))

    fun deleted(slot: ReadingBookmarkSlot): ReadingBookmarkSession =
        copy(lastUsed = lastUsed.unless(slot), justAdded = justAdded.unless(slot))

    private fun ReadingBookmarkSlot?.unless(slot: ReadingBookmarkSlot?) = takeIf { it != slot }
}
