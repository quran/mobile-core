package com.quran.shared.persistence.model

/** A place a reading bookmark can hold, in the app's own terms. */
sealed interface ReadingBookmarkPlace {
    data class Ayah(val sura: Int, val ayah: Int) : ReadingBookmarkPlace

    /** A page of [mushaf], numbered the way apps number its pages (see [Mushaf]). */
    data class Page(val page: Int, val mushaf: Mushaf) : ReadingBookmarkPlace
}
