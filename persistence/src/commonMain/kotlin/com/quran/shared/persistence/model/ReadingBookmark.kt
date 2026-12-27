package com.quran.shared.persistence.model

import com.quran.shared.persistence.util.PlatformDateTime

data class ReadingBookmark(
    val id: String,
    val slot: ReadingBookmarkSlot,
    val name: String?,
    /**
     * A page is one of the mushaf the bookmarks were read in. Null when it isn't set, or when that mushaf or the app
     * can't show the stored location (a page with no counterpart, or a surah or juz set on the web), which is kept.
     */
    val place: ReadingBookmarkPlace?,
    val lastUpdated: PlatformDateTime
)

sealed interface ReadingBookmarkPlace {
    data class Ayah(val sura: Int, val ayah: Int) : ReadingBookmarkPlace

    /**
     * A page of [mushaf], numbered the way apps number its pages (see [Mushaf]). A page number means nothing without its
     * mushaf; an ayah is the same in every one.
     */
    data class Page(val page: Int, val mushaf: Mushaf) : ReadingBookmarkPlace
}

/** Reading bookmark colors with stable storage and sync IDs: teal = 1, orange = 2, red = 3. */
enum class ReadingBookmarkSlot {
    TEAL,
    ORANGE,
    RED
}

internal fun ReadingBookmarkSlot.toStorageValue(): Int = when (this) {
    ReadingBookmarkSlot.TEAL -> 1
    ReadingBookmarkSlot.ORANGE -> 2
    ReadingBookmarkSlot.RED -> 3
}

internal fun Int.toReadingBookmarkSlot(): ReadingBookmarkSlot = when (this) {
    1 -> ReadingBookmarkSlot.TEAL
    2 -> ReadingBookmarkSlot.ORANGE
    3 -> ReadingBookmarkSlot.RED
    else -> error("Unsupported reading bookmark slot: $this")
}
