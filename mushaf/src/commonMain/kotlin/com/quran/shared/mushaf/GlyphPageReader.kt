package com.quran.shared.mushaf

/**
 * Reads pages from a glyph database, which the app ships. Its tables:
 *
 * - `words(page, line, sura, ayah, word, type, glyph, text)`: `type` is 0 for a word and 1 for the number that ends an
 *   ayah, `glyph` holds the characters the page's font draws it with, and `text` is the word in Unicode. A word that
 *   breaks across lines has a row for its part on each.
 * - `lines(page, line, type, sura, glyph, text)`: `type` is 0 for a line of words, 1 for a sura header and 2 for a
 *   bismillah. For the last two, `sura` is the sura they open and `glyph` holds the characters the ornaments font draws.
 *   `text` is the bismillah in Unicode. A header the app has a picture of has an empty `glyph`.
 * - `line_widths(page, line, width)`: the lines the mushaf prints narrower than its full ones, in thousandths of theirs.
 *   Only a mushaf set in a text font has this table; page fonts already have the print's widths.
 * - `properties(property, value)`: `font`, the name of its fonts, `lines_per_page`, and `header_frame`, which
 *   is missing when the app draws the frames of sura headers.
 */
internal class GlyphPageReader(private val database: GlyphDatabase) {
    val linesPerPage: Int by lazy {
        property("lines_per_page")?.toIntOrNull()
            ?: throw GlyphPageException("The glyph database doesn't say how many lines a page has")
    }

    /** How the database's fonts lay out. */
    val metrics: PageFontMetrics by lazy {
        val font = property("font") ?: throw GlyphPageException("The glyph database doesn't name its fonts")
        PageFontMetrics.named(font) ?: throw GlyphPageException("The glyph database has unknown fonts: $font")
    }

    /** The characters the ornaments font draws as the frame of a sura's header, or null when the app draws it. */
    val headerFrame: String? by lazy {
        val frame = property("header_frame")
        if ((frame != null) != metrics.printsHeaderFrame) {
            throw GlyphPageException("The glyph database and its fonts disagree on who draws the frames of sura headers")
        }
        frame
    }

    fun lines(page: Int): List<GlyphLine> {
        val words = words(page).groupBy({ it.line }, { it.word })
        val widths = widths(page)
        val lines = database.query(
            "SELECT line, type, sura, glyph, text FROM lines WHERE page = ? ORDER BY line",
            page.toLong()
        ) { row ->
            val number = row.requireInt(0)
            val width = widths[number] ?: 1.0
            when (row.int(1)) {
                SURA_HEADER -> GlyphLine.SuraHeader(number, row.requireInt(2), row.string(3))
                BISMILLAH -> GlyphLine.Bismillah(number, row.requireInt(2), row.string(3), row.string(4), width)
                else -> GlyphLine.Text(number, words[number].orEmpty(), width)
            }
        }
        if (lines.isEmpty()) {
            throw GlyphPageException("The glyph database has no page $page")
        }
        return lines
    }

    private fun property(name: String): String? =
        database.query("SELECT value FROM properties WHERE property = '$name'") { it.string(0) }.singleOrNull()

    private fun widths(page: Int): Map<Int, Double> {
        if (metrics !is TextFontMetrics) {
            return emptyMap()
        }
        return database.query("SELECT line, width FROM line_widths WHERE page = ?", page.toLong()) { row ->
            row.requireInt(0) to row.requireInt(1) / 1000.0
        }.toMap()
    }

    private class LocatedWord(val line: Int, val word: GlyphWord)

    private fun words(page: Int): List<LocatedWord> = database.query(
        "SELECT line, sura, ayah, word, type, glyph, text FROM words WHERE page = ? ORDER BY sura, ayah, word, line",
        page.toLong()
    ) { row ->
        LocatedWord(
            line = row.requireInt(0),
            word = GlyphWord(
                sura = row.requireInt(1),
                ayah = row.requireInt(2),
                word = row.requireInt(3),
                isAyahEnd = row.int(4) == AYAH_END,
                glyphs = row.string(5),
                text = row.string(6)
            )
        )
    }

    private fun GlyphRow.requireInt(column: Int): Int =
        int(column) ?: throw GlyphPageException("The glyph database has a line or word that says nothing in column $column")

    private companion object {
        const val AYAH_END = 1
        const val SURA_HEADER = 1
        const val BISMILLAH = 2
    }
}
