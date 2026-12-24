package com.quran.shared.mushaf

/** A database file that is only read, wherever it is. Each platform opens it its own way. */
internal interface GlyphDatabase {
    /** Runs [sql] with [arguments] in place of its `?`s. */
    fun <T> query(sql: String, vararg arguments: Long, row: (GlyphRow) -> T): List<T>
}

/** A result row. Columns count from 0. */
internal interface GlyphRow {
    fun string(column: Int): String

    /** Null when the column is NULL. */
    fun int(column: Int): Int?
}

/** A glyph database or page font that can't be read. */
class GlyphPageException(message: String) : Exception(message)
