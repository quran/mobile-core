package com.quran.shared.persistence.model

sealed interface ReadingBookmarkPlace {
    data class Ayah(val sura: Int, val ayah: Int) : ReadingBookmarkPlace

    /**
     * A page of [mushaf], numbered the way apps number its pages (see [Mushaf]). A page number means nothing without its
     * mushaf; an ayah is the same in every one.
     */
    data class Page(val page: Int, val mushaf: Mushaf) : ReadingBookmarkPlace
}
