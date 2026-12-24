package com.quran.shared.mushaf

/** How the fonts a glyph database names lay out: a font for each page, or one text font for all of them. */
internal sealed interface PageFontMetrics {
    /** Whether the ornaments font draws the frame of a sura's header. When it doesn't, the app does. */
    val printsHeaderFrame: Boolean

    companion object {
        /** The metrics of the fonts a glyph database names, or null for fonts this version doesn't know. */
        fun named(font: String): PageFontMetrics? = GlyphFontMetrics.named(font) ?: TextFontMetrics.named(font)
    }
}

/**
 * How a mushaf set in one text font lays out, in ems of the size of its words.
 *
 * A text font knows nothing of the print's lines, which hold more or fewer letters in the same width. The calligrapher
 * drew the letters of a full line narrower, so each line here scales its words horizontally until they fill it.
 *
 * @property pageWidth The width of a page, margins included.
 * @property lineWidth The width of a full line.
 * @property lineHeight The least height a page gives each line.
 * @property baselineOffset How far a line's baseline sits below the middle of its line.
 * @property wordGap The space between two words, before scaling.
 * @property maximumScale The most a line stretches its words. Wider gaps fill the rest.
 * @property pauseMarkMargin The space on either side of the pause marks after a word. The font draws them wider than their
 * advance, over the words around them.
 * @property overhangingMarks The marks at the end of a word's letters that the font draws past the word's advance, where
 * they'd touch the next word.
 * @property strokeWidth The width of the line around each letter that makes it as bold as the print.
 * @property ayahEndScale How large the ring with an ayah's number is, as a share of the size of the words. It's neither
 * stretched nor made bold, which would distort the ring and fill it in.
 */
internal data class TextFontMetrics(
    val pageWidth: Double,
    val lineWidth: Double,
    val lineHeight: Double,
    val baselineOffset: Double,
    val wordGap: Double,
    val maximumScale: Double,
    val pauseMarkMargin: Double,
    val overhangingMarks: String,
    val strokeWidth: Double,
    val ayahEndScale: Double
) : PageFontMetrics {
    /** Its headers are pictures. */
    override val printsHeaderFrame get() = false

    companion object {
        /**
         * "AlQuran IndoPak by QuranWBW", the font of Quran.com's IndoPak mushaf, for the pages of the King Fahd Complex's.
         * Fitted to the line images of its 610 pages, which are 1342 by 148 pixels: words of 96 pixels sit 103 from the top
         * of their line.
         */
        val indopakNastaleeq = TextFontMetrics(
            pageWidth = 1342 / 96.0,
            lineWidth = 1268 / 96.0,
            lineHeight = 148 / 96.0,
            baselineOffset = 29 / 96.0,
            wordGap = 0.08,
            maximumScale = 1.1,
            pauseMarkMargin = 0.02,
            // The two small meems after a tanween.
            overhangingMarks = "\uF64A\uF65B",
            strokeWidth = 0.03,
            ayahEndScale = 0.85
        )

        fun named(font: String): TextFontMetrics? = when (font) {
            "indopak_nastaleeq" -> indopakNastaleeq
            else -> null
        }
    }
}
