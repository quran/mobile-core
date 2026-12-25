package com.quran.shared.mushaf

/** A rectangle whose coordinates start at the top left. */
data class GlyphRect(val x: Double, val y: Double, val width: Double, val height: Double)

/** How to draw glyphs. */
data class GlyphStyle(val fontSize: Double)

/**
 * A word placed on a page.
 *
 * @property line The printed line it's on, from 1.
 * @property frame The word's advance across the full height of its line, to highlight it and to find it from a touch.
 * @property glyphs What draws it.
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
 * @property ornaments The printed frame, unless the app draws it, and the sura's name in it.
 */
data class PlacedSuraHeader(val sura: Int, val line: Int, val frame: GlyphRect, val ornaments: List<PlacedGlyphs>)

/**
 * The bismillah above a sura. It isn't one of the page's words.
 *
 * @property text The bismillah in Uthmani script, for screen readers.
 * @property ornaments What draws it.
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
