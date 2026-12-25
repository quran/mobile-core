package com.quran.shared.mushaf

/**
 * Glyphs of a line, measured.
 *
 * @property width The room they take, in ems.
 * @property start How far from the left of that room to start drawing them, in ems.
 */
internal data class MeasuredGlyphs(val glyphs: String, val width: Double, val start: Double = 0.0)

/**
 * A word of a line, measured.
 *
 * @property glyphs What draws it, from the right.
 * @property isAyahEnd Whether it's the ring that ends an ayah, or the empty one that ends a bismillah.
 * @property word The word it draws, or null in a bismillah.
 */
internal data class MeasuredText(val glyphs: List<MeasuredGlyphs>, val isAyahEnd: Boolean, val word: GlyphWord?) {
    val width = glyphs.sumOf { it.width }
}

/** A line of a page set in a text font. A sura header is a picture, so it has no [texts]. */
internal class MeasuredTextLine(val line: GlyphLine, val texts: List<MeasuredText>)

/**
 * Places the words of a page set in one text font as the mushaf prints them: every line at its place in the page's grid,
 * as wide as the print's.
 */
internal class TextPageLayoutEngine(
    private val lines: List<MeasuredTextLine>,
    private val linesPerPage: Int,
    private val metrics: TextFontMetrics
) : PageLayoutEngine {
    override fun layout(width: Double, height: Double): GlyphPageLayout {
        if (!isPageSize(width, height)) {
            return emptyPageLayout(width, height)
        }
        val fontSize = minOf(width / metrics.pageWidth, height / (linesPerPage * metrics.lineHeight))
        val lineWidth = fontSize * metrics.lineWidth
        val lineHeight = height / linesPerPage
        val left = (width - lineWidth) / 2

        fun box(line: GlyphLine) = GlyphRect(left, (line.number - 1) * lineHeight, lineWidth, lineHeight)

        return GlyphPageLayout(
            width = width,
            height = height,
            fontSize = fontSize,
            textMinX = left,
            textMaxX = left + lineWidth,
            words = lines.flatMap { line ->
                place(line, box(line.line), fontSize).mapNotNull { placed ->
                    placed.text.word?.let {
                        PlacedGlyphWord(it, line.line.number, placed.frame, placed.glyphs)
                    }
                }
            },
            suraHeaders = lines.mapNotNull { line ->
                (line.line as? GlyphLine.SuraHeader)?.let {
                    PlacedSuraHeader(it.sura, it.number, box(it), ornaments = emptyList())
                }
            },
            bismillahs = lines.mapNotNull { line ->
                (line.line as? GlyphLine.Bismillah)?.let { bismillah ->
                    val ornaments = place(line, box(bismillah), fontSize).flatMap { it.glyphs }
                    PlacedBismillah(bismillah.sura, bismillah.number, box(bismillah), bismillah.text, ornaments)
                }
            }
        )
    }

    override fun scrollingLayout(width: Double): GlyphPageLayout =
        layout(width, width / metrics.pageWidth * linesPerPage * metrics.lineHeight)

    private class PlacedText(val text: MeasuredText, val frame: GlyphRect, val glyphs: List<PlacedGlyphs>)

    /** Sets a line from the right, in the middle of [box] when the print's line is narrower. */
    private fun place(line: MeasuredTextLine, box: GlyphRect, fontSize: Double): List<PlacedText> {
        val texts = line.texts
        if (texts.isEmpty()) {
            return emptyList()
        }
        val lineWidth = metrics.lineWidth * line.line.width
        val gapCount = texts.size - 1
        // The rings keep their shape, so the words and gaps between them take up the difference.
        val (ends, words) = texts.partition { it.isAyahEnd }
        val fixed = ends.sumOf { it.width } * metrics.ayahEndScale
        val flexible = words.sumOf { it.width } + gapCount * metrics.wordGap
        val scale = if (flexible > 0) minOf((lineWidth - fixed) / flexible, metrics.maximumScale) else 1.0
        val spare = lineWidth - fixed - flexible * scale
        val gap = metrics.wordGap * scale + if (gapCount > 0) spare / gapCount else 0.0
        val setWidth = fixed + words.sumOf { it.width } * scale + gapCount * gap

        val wordStyle = GlyphStyle(fontSize, horizontalScale = scale, strokeWidth = metrics.strokeWidth * fontSize)
        val endStyle = GlyphStyle(fontSize * metrics.ayahEndScale)
        val baseline = box.y + box.height / 2 + metrics.baselineOffset * fontSize
        var x = box.x + (box.width + setWidth * fontSize) / 2
        return texts.map { text ->
            val style = if (text.isAyahEnd) endStyle else wordStyle
            val right = x
            val glyphs = text.glyphs.map {
                val em = style.fontSize * style.horizontalScale
                x -= it.width * em
                PlacedGlyphs(it.glyphs, x + it.start * em, baseline, style)
            }
            val frame = GlyphRect(x, box.y, right - x, box.height)
            x -= gap * fontSize
            PlacedText(text, frame, glyphs)
        }
    }
}
