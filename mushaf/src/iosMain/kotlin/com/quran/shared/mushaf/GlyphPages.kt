package com.quran.shared.mushaf

/**
 * The pages of a mushaf drawn with glyph fonts, read from files the app ships or downloaded.
 *
 * Both paths may be read-only, such as inside the app's bundle.
 *
 * @param databasePath A database with the tables [GlyphPageReader] describes.
 * @param fontsDirectory Where its page fonts are, as `p<page>.woff2`, and `ornaments.ttf`, which draws sura headers
 * and bismillahs. A mushaf set in one text font has only that, as `text.woff2`.
 */
class GlyphPages(databasePath: String, private val fontsDirectory: String) {
    private val database = SQLiteGlyphDatabase(databasePath)

    private val loader = GlyphPageLoader(
        reader = GlyphPageReader(database),
        paths = GlyphFontPaths(
            page = { page -> "$fontsDirectory/p$page.woff2" },
            text = "$fontsDirectory/text.woff2",
            ornaments = "$fontsDirectory/ornaments.ttf"
        ),
        openFont = ::CoreTextGlyphFont
    )

    /** Reads a page and measures its words. It blocks on files, so call it off the main thread. */
    @Throws(GlyphPageException::class)
    fun page(page: Int): GlyphPage = loader.page(page)

    fun close() = database.close()
}
