package com.quran.shared.mushaf

/** Measures the glyphs of one font. Each platform reads font files its own way. */
internal interface GlyphFont {
    fun measure(glyphs: String): GlyphExtent

    /** The box of the ink of [glyphs], in ems from where they start on their baseline. Its y grows upward. */
    fun inkBox(glyphs: String): InkBox
}

/**
 * The size of a word's glyphs, in ems.
 *
 * @property width The word's advance across its line.
 * @property inkLeft How far the word draws past the left of its advance, negative when it stops short.
 * @property inkRight How far the word draws past the right of its advance, negative when it stops short.
 */
internal data class GlyphExtent(val width: Double, val inkLeft: Double, val inkRight: Double)

/** The bounding box of ink, such as a contour's. */
internal data class InkBox(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    val width get() = maxX - minX
    val height get() = maxY - minY
    val midX get() = (minX + maxX) / 2
    val midY get() = (minY + maxY) / 2

    fun touches(other: InkBox, margin: Double): Boolean =
        minX - margin < other.maxX && other.minX < maxX + margin &&
            minY - margin < other.maxY && other.minY < maxY + margin
}

/**
 * The box of a glyph's ink from the boxes of its contours, or null when it draws nothing.
 *
 * It leaves out specks. QCF V1 fonts hold hundreds of stray contours a hundredth of an em across, too small to
 * see, some nearly two ems from their letters. Counted as ink, one pushes its page's margin out by half an em.
 *
 * @param em The font's em, in the units of [contours].
 */
internal fun inkBox(contours: List<InkBox>, em: Double): InkBox? {
    val speckSize = em * SPECK_SIZE
    val ink = contours.filterIndexed { index, box ->
        val isSmall = maxOf(box.width, box.height) < speckSize
        !isSmall || contours.withIndex().any { (other, otherBox) -> other != index && otherBox.touches(box, speckSize / 2) }
    }.ifEmpty { contours }
    return ink.union()
}

/** The box around all of them, or null when there are none. */
internal fun List<InkBox>.union(): InkBox? = reduceOrNull { union, box ->
    InkBox(minOf(union.minX, box.minX), minOf(union.minY, box.minY), maxOf(union.maxX, box.maxX), maxOf(union.maxY, box.maxY))
}

/** A speck is smaller than this, in ems, and stands apart from the glyph's other contours. */
private const val SPECK_SIZE = 0.05
