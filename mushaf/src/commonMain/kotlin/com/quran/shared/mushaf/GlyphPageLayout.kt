package com.quran.shared.mushaf

/** A rectangle whose coordinates start at the top left. */
data class GlyphRect(val x: Double, val y: Double, val width: Double, val height: Double)

/**
 * How to draw glyphs.
 *
 * @property horizontalScale How much wider or narrower than the font to draw them, from their left end.
 * @property strokeWidth The width of a line to draw around them in their own color, half of it outside them, before
 * scaling them. 0 for none.
 */
data class GlyphStyle(val fontSize: Double, val horizontalScale: Double = 1.0, val strokeWidth: Double = 0.0)

/**
 * A word placed on a page.
 *
 * @property line The printed line it's on, from 1.
 * @property frame The word and the room its marks need, across the full height of its line, to highlight it and to find it from a touch.
 * @property glyphs What draws it, from the right: its letters, and any pause marks after them, which a text font gives room of their own.
 */
data class PlacedGlyphWord(val word: GlyphWord, val line: Int, val frame: GlyphRect, val glyphs: List<PlacedGlyphs>)

/**
 * Glyphs placed on a page.
 *
 * @property x Where they start, at their left.
 * @property baseline Where they sit.
 */
data class PlacedGlyphs(val glyphs: String, val x: Double, val baseline: Double, val style: GlyphStyle)

/**
 * The line that names a sura.
 *
 * @property ornaments The printed frame, unless the app draws it, and the sura's name in it. Empty when the app draws the
 * whole header.
 */
data class PlacedSuraHeader(val sura: Int, val line: Int, val frame: GlyphRect, val ornaments: List<PlacedGlyphs>)

/**
 * The bismillah above a sura. It isn't one of the page's words.
 *
 * @property text The bismillah in Uthmani script, for screen readers.
 * @property ornaments What draws it, from the right.
 */
data class PlacedBismillah(
    val sura: Int,
    val line: Int,
    val frame: GlyphRect,
    val text: String,
    val ornaments: List<PlacedGlyphs>
)

/**
 * A page laid out in [width] by [height].
 *
 * @property fontSize The size of the page's words.
 * @property textMinX The left end of the page's full lines.
 * @property textMaxX The right end of the page's full lines.
 */
data class GlyphPageLayout(
    val width: Double,
    val height: Double,
    val fontSize: Double,
    val textMinX: Double,
    val textMaxX: Double,
    val words: List<PlacedGlyphWord>,
    val suraHeaders: List<PlacedSuraHeader>,
    val bismillahs: List<PlacedBismillah>
)
