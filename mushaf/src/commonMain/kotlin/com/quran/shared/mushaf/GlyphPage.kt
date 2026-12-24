package com.quran.shared.mushaf

/**
 * A page drawn with glyph fonts, measured and ready to lay out in any size.
 *
 * @property fontPath The font file that draws the page's words.
 * @property ornamentsFontPath The font file that draws its sura headers and bismillahs; null when it has none.
 */
class GlyphPage internal constructor(
    val page: Int,
    val fontPath: String,
    val ornamentsFontPath: String?,
    private val engine: PageLayoutEngine
) {
    /** Lays the page out to fit in [width] by [height]. */
    fun layout(width: Double, height: Double): GlyphPageLayout = engine.layout(width, height)

    /** Lays the page out across the whole [width], as tall as a full page needs, for a page that scrolls. */
    fun scrollingLayout(width: Double): GlyphPageLayout = engine.scrollingLayout(width)
}

/**
 * The font files of a mushaf.
 *
 * @property page The font of a page's words, when each page has its own.
 * @property text The font of every page, when they share one.
 * @property ornaments The font of the sura headers and bismillahs. The text font draws its own.
 */
internal class GlyphFontPaths(val page: (Int) -> String, val text: String, val ornaments: String)

/** Builds pages from a glyph database and its fonts. */
internal class GlyphPageLoader(
    private val reader: GlyphPageReader,
    private val paths: GlyphFontPaths,
    private val openFont: (path: String) -> GlyphFont
) {
    private val textFont by lazy { openFont(paths.text) }
    private val ornaments by lazy { openFont(paths.ornaments) }
    private val headerFrame by lazy { reader.headerFrame?.let(::measuredOrnament) }

    fun page(page: Int): GlyphPage {
        // Fails for every page when the database and its fonts don't fit, not only for the ones with sura headers.
        reader.headerFrame
        val lines = reader.lines(page)
        return when (val metrics = reader.metrics) {
            is GlyphFontMetrics -> glyphPage(page, lines, metrics)
            is TextFontMetrics -> textPage(page, lines, metrics)
        }
    }

    private fun glyphPage(page: Int, lines: List<GlyphLine>, metrics: GlyphFontMetrics): GlyphPage {
        val path = paths.page(page)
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
            metrics = metrics
        )
        return GlyphPage(page, path, paths.ornaments.takeIf { measured.any { it.ornament != null } }, engine)
    }

    private fun textPage(page: Int, lines: List<GlyphLine>, metrics: TextFontMetrics): GlyphPage {
        fun measured(text: String, isAyahEnd: Boolean, word: GlyphWord? = null): MeasuredText {
            // An ayah's end has its pause marks above its ring.
            val markStart = if (isAyahEnd) null else pauseMarkStart(text)
            val letters = text.take(markStart ?: text.length)
            val marks = markStart?.let { start ->
                val marks = text.drop(start)
                val extent = textFont.measure(marks)
                val inkWidth = extent.inkLeft + extent.width + extent.inkRight
                MeasuredGlyphs(marks, inkWidth + 2 * metrics.pauseMarkMargin, start = extent.inkLeft + metrics.pauseMarkMargin)
            }
            return MeasuredText(listOfNotNull(measured(letters, metrics), marks), isAyahEnd, word)
        }

        val measured = lines.map { line ->
            val texts = when (line) {
                is GlyphLine.Text -> line.words.map { measured(it.glyphs, it.isAyahEnd, it) }
                is GlyphLine.SuraHeader -> emptyList()
                is GlyphLine.Bismillah -> listOfNotNull(
                    measured(line.glyphs.removeSuffix(EMPTY_AYAH_END), isAyahEnd = false),
                    EMPTY_AYAH_END.takeIf(line.glyphs::endsWith)?.let { measured(it, isAyahEnd = true) }
                )
            }
            MeasuredTextLine(line, texts)
        }
        val engine = TextPageLayoutEngine(measured, reader.linesPerPage, metrics)
        return GlyphPage(page, paths.text, paths.text.takeIf { lines.any { it is GlyphLine.Bismillah } }, engine)
    }

    private fun measuredOrnament(glyphs: String) = MeasuredOrnament(glyphs, ornaments.inkBox(glyphs))

    /** The letters of a word, with room for a last mark that the font draws past their advance, over the next word. */
    private fun measured(letters: String, metrics: TextFontMetrics): MeasuredGlyphs {
        val extent = textFont.measure(letters)
        val overhang = if (letters.isNotEmpty() && letters.last() in metrics.overhangingMarks) maxOf(0.0, extent.inkLeft) else 0.0
        return MeasuredGlyphs(letters, extent.width + overhang, start = overhang)
    }

    internal companion object {
        /** The ring without a number that a text font draws after a bismillah that isn't an ayah. */
        private const val EMPTY_AYAH_END = "\u06DD"

        /** Where the pause marks after a word start: at the first space with no letters after it. Null when it has none. */
        fun pauseMarkStart(text: String): Int? {
            val lastLetter = text.indexOfLast { it.category == CharCategory.OTHER_LETTER }
            return text.indexOf(' ', startIndex = lastLetter + 1).takeIf { it > 0 }
        }
    }
}
