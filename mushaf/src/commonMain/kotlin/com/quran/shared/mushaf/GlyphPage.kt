package com.quran.shared.mushaf

/**
 * A page drawn with its own glyph font, measured and ready to lay out in any size.
 *
 * @property fontPath The font file that draws the page's words.
 * @property ornamentsFontPath The font file that draws its sura headers and bismillahs; null when it has none.
 */
class GlyphPage internal constructor(
    val page: Int,
    val fontPath: String,
    val ornamentsFontPath: String?,
    private val engine: GlyphPageLayoutEngine
) {
    /** Lays the page out to fit in [width] by [height]. */
    fun layout(width: Double, height: Double): GlyphPageLayout = engine.layout(width, height)

    /** Lays the page out across the whole [width], as tall as a full page needs, for a page that scrolls. */
    fun scrollingLayout(width: Double): GlyphPageLayout = engine.scrollingLayout(width)
}

/** Builds pages from a glyph database, page fonts and the ornaments font. */
internal class GlyphPageLoader(
    private val reader: GlyphPageReader,
    private val fontPath: (page: Int) -> String,
    private val ornamentsFontPath: String,
    private val openFont: (path: String) -> GlyphFont
) {
    private val ornaments by lazy { openFont(ornamentsFontPath) }
    private val headerFrame by lazy { reader.headerFrame?.let(::measuredOrnament) }

    fun page(page: Int): GlyphPage {
        // Fails for every page when the database and its fonts don't fit, not only for the ones with sura headers.
        reader.headerFrame
        val lines = reader.lines(page)
        val path = fontPath(page)
        val font = openFont(path)
        val measured = lines.map { line ->
            when (line) {
                is GlyphLine.Text -> MeasuredLine(line, line.words.map { MeasuredWord(it, font.measure(it.glyphs)) })
                is GlyphLine.SuraHeader -> MeasuredLine(line, ornament = measuredOrnament(line.glyphs))
                is GlyphLine.Bismillah -> MeasuredLine(line, ornament = measuredOrnament(line.glyphs))
            }
        }
        val engine = GlyphPageLayoutEngine(
            lines = measured,
            headerFrame = if (lines.any { it is GlyphLine.SuraHeader }) headerFrame else null,
            linesPerPage = reader.linesPerPage,
            metrics = reader.metrics
        )
        return GlyphPage(page, path, ornamentsFontPath.takeIf { measured.any { it.ornament != null } }, engine)
    }

    private fun measuredOrnament(glyphs: String) = MeasuredOrnament(glyphs, ornaments.inkBox(glyphs))
}
