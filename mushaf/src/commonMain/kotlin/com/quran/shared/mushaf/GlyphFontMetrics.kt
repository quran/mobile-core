package com.quran.shared.mushaf

/**
 * How a set of page fonts lays out, in ems.
 *
 * @property typicalLineWidth The width of a full line. Each page font has its own scale, so a page uses its
 * longest line instead, unless all of its lines are short.
 * @property shortLineRatio A line narrower than this share of its page's full line ends a sura and is centered.
 * @property minimumLineHeight The least space a page gives each line.
 * @property maximumLineHeight The most space a page gives each line.
 * @property scrollingHeightRatio How many times its width a page is tall when it fills the width and scrolls, as in
 * landscape. The image pages are this tall there too. A ratio, not ems.
 * @property baselineOffset How far a line's baseline sits below the middle of its line, centering the ink.
 * @property lineMargin Room a page leaves on each side of its lines, for ink past their ends: some words draw a pause
 * mark or ornament past their advance. With its ink centered no page needs more, so every page's words are the same size.
 * @property topMargin Room a page leaves above its first line, for marks that reach past the [minimumLineHeight]. No page
 * needs more, so every page's words are the same size.
 * @property bottomMargin Room a page leaves below its last line. It's more than tails need, as in the mushaf, so controls
 * over the page's foot leave the last line's marks in view.
 * @property printsHeaderFrame Whether the ornaments font draws the frame of a sura's header. When it doesn't, the app does.
 * @property headerNameScale How large a sura's name is in its header, as a share of the size of the header's frame, or of
 * the page's words when the app draws the frame.
 * @property headerNameOffset How far the name's baseline sits below the middle of the frame, in ems of the name.
 * @property bismillahScale How large a bismillah on its own line is, as a share of the size of the page's words.
 * @property bismillahOffset How far its baseline sits below the middle of its line, in ems of the page's words.
 * @property maximumGap The most a page widens the space between two words to fill a wide screen. The mushaf sets its
 * words almost touching, so wider gaps would spread the page apart.
 */
internal data class GlyphFontMetrics(
    val typicalLineWidth: Double,
    val shortLineRatio: Double,
    val minimumLineHeight: Double,
    val maximumLineHeight: Double,
    val scrollingHeightRatio: Double,
    val baselineOffset: Double,
    val lineMargin: Double,
    val topMargin: Double,
    val bottomMargin: Double,
    val maximumGap: Double,
    val printsHeaderFrame: Boolean,
    val headerNameScale: Double,
    val headerNameOffset: Double,
    val bismillahScale: Double,
    val bismillahOffset: Double
) {
    companion object {
        /** QCF V1, the Madani 1405 mushaf. Measured over its 604 page fonts. */
        val qcfV1 = GlyphFontMetrics(
            typicalLineWidth = 14.2,
            shortLineRatio = 0.9,
            minimumLineHeight = 1.45,
            maximumLineHeight = 2.0,
            scrollingHeightRatio = 1.76,
            baselineOffset = 0.27,
            lineMargin = 0.18,
            topMargin = 0.19,
            // The image pages leave 0.27 more below their ink than above it.
            bottomMargin = 0.46,
            maximumGap = 0.15,
            printsHeaderFrame = true,
            // quran.com-images draws the frame at 1.8 times the text's size. The offset is measured on its pages.
            headerNameScale = 1 / 1.8,
            headerNameOffset = 0.385,
            bismillahScale = 1.0,
            bismillahOffset = 0.27
        )

        /** QCF V2, the Madani 1421 mushaf. Measured over its 604 page fonts and the page images. */
        val qcfV2 = GlyphFontMetrics(
            typicalLineWidth = 15.73,
            shortLineRatio = 0.9,
            minimumLineHeight = 1.6,
            maximumLineHeight = 2.2,
            scrollingHeightRatio = 1.6,
            baselineOffset = 0.38,
            lineMargin = 0.2,
            topMargin = 0.3,
            bottomMargin = 0.6,
            maximumGap = 0.17,
            printsHeaderFrame = false,
            headerNameScale = 0.92,
            headerNameOffset = 0.17,
            bismillahScale = 0.81,
            bismillahOffset = 0.46
        )

        /** QCF V4, the Madani 1441 mushaf, with and without tajweed colors. Measured as [qcfV2] is. */
        val qcfV4 = GlyphFontMetrics(
            typicalLineWidth = 16.23,
            shortLineRatio = 0.9,
            minimumLineHeight = 1.65,
            maximumLineHeight = 2.3,
            scrollingHeightRatio = 1.6,
            baselineOffset = 0.37,
            lineMargin = 0.2,
            topMargin = 0.28,
            bottomMargin = 0.58,
            maximumGap = 0.17,
            printsHeaderFrame = false,
            headerNameScale = 1.02,
            headerNameOffset = 0.17,
            bismillahScale = 0.83,
            bismillahOffset = 0.46
        )

        /** The metrics of the page fonts a glyph database names, or null for fonts this version doesn't know. */
        fun named(font: String): GlyphFontMetrics? = when (font) {
            "qcf_v1" -> qcfV1
            "qcf_v2" -> qcfV2
            "qcf_v4" -> qcfV4
            else -> null
        }
    }
}
