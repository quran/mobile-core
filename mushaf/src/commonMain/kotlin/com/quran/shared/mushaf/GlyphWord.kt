package com.quran.shared.mushaf

/**
 * A word of a page, drawn with the glyphs its page font maps to [glyphs]. A word that breaks across lines is on the page
 * once for each, with its part of the glyphs and text and the same [word] number.
 *
 * @property word The word's number in its ayah, from 1. The number that ends the ayah counts as its last word.
 * @property isAyahEnd Whether it's the number that ends its ayah.
 * @property glyphs The characters the page font draws as this word. They mean nothing without that font.
 * @property text The word in Uthmani script, for screen readers.
 */
data class GlyphWord(
    val sura: Int,
    val ayah: Int,
    val word: Int,
    val isAyahEnd: Boolean,
    val glyphs: String,
    val text: String
)

/** A printed line of a page. */
internal sealed interface GlyphLine {
    val number: Int

    /** The line's width as a share of a full line's, where the database gives it. */
    val width: Double

    data class Text(
        override val number: Int,
        val words: List<GlyphWord>,
        override val width: Double = 1.0
    ) : GlyphLine

    /** @property glyphs The characters the ornaments font draws as the sura's name. Empty when a picture shows it. */
    data class SuraHeader(override val number: Int, val sura: Int, val glyphs: String) : GlyphLine {
        override val width get() = 1.0
    }

    /**
     * @property glyphs The characters the ornaments font draws as the bismillah.
     * @property text The bismillah in Uthmani script, for screen readers.
     */
    data class Bismillah(
        override val number: Int,
        val sura: Int,
        val glyphs: String,
        val text: String,
        override val width: Double = 1.0
    ) : GlyphLine
}
