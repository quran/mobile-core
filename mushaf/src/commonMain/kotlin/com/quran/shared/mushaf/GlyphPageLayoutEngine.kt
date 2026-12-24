package com.quran.shared.mushaf

/** Lays out a measured page in any size. */
internal interface PageLayoutEngine {
    fun layout(width: Double, height: Double): GlyphPageLayout

    /** Lays the page out across the whole width, as tall as a full page needs, for a page that scrolls. */
    fun scrollingLayout(width: Double): GlyphPageLayout
}

internal fun isPageSize(width: Double, height: Double) = listOf(width, height).all { it > 0 && it.isFinite() }

internal fun emptyPageLayout(width: Double, height: Double) =
    GlyphPageLayout(width, height, 0.0, 0.0, 0.0, emptyList(), emptyList(), emptyList())

/** A word with its size in ems. */
internal data class MeasuredWord(val word: GlyphWord, val extent: GlyphExtent)

/** Glyphs of the ornaments font with the box of their ink, in ems. */
internal data class MeasuredOrnament(val glyphs: String, val ink: InkBox)

/**
 * A line of a page, measured.
 *
 * @property ornament The bismillah or sura name of a line without words.
 */
internal class MeasuredLine(
    val line: GlyphLine,
    val words: List<MeasuredWord> = emptyList(),
    val ornament: MeasuredOrnament? = null
) {
    val width = words.sumOf { it.extent.width }
}

/**
 * Places the words of a page as the mushaf prints them: each line in its place, full lines justified and the ends of
 * suras centered. Every word is a run of glyphs that joins nothing around it.
 *
 * It measures a page once, in ems, so laying it out in another size is only arithmetic.
 */
internal class GlyphPageLayoutEngine(
    private val lines: List<MeasuredLine>,
    private val headerFrame: MeasuredOrnament?,
    private val linesPerPage: Int,
    private val metrics: GlyphFontMetrics
) : PageLayoutEngine {
    /** The page's longest line, since each page font has its own scale. */
    private val fullLineWidth: Double

    /** Whether the page is an ornate one whose lines are all short, as the first two are. */
    private val isDecorated: Boolean

    private val margin: Double

    init {
        val longestLine = lines.maxOfOrNull { it.width } ?: 0.0
        isDecorated = longestLine < metrics.typicalLineWidth * metrics.shortLineRatio
        fullLineWidth = if (isDecorated) metrics.typicalLineWidth else longestLine
        // Every page keeps the same margin, so its words are as large as the next page's. A font whose ink reached
        // further would shrink its pages to keep it in.
        val (left, right) = overhang()
        margin = maxOf(metrics.lineMargin, (left + right) / 2)
    }

    override fun layout(width: Double, height: Double): GlyphPageLayout {
        val firstLine = lines.firstOrNull()?.line?.number
        val lastLine = lines.lastOrNull()?.line?.number
        if (firstLine == null || lastLine == null || !isPageSize(width, height)) {
            return emptyPageLayout(width, height)
        }

        val margins = metrics.topMargin + metrics.bottomMargin
        // The words are as large as both sides allow. Leftover height spaces the lines, up to the roomiest spacing;
        // leftover width spreads the words of full lines, a little.
        val fontSize = minOf(
            width / (fullLineWidth + 2 * margin),
            height / (linesPerPage * metrics.minimumLineHeight + margins)
        )
        val lineHeight = minOf(
            (height - fontSize * margins) / linesPerPage,
            fontSize * metrics.maximumLineHeight
        )
        val lineWidth = minOf(width - 2 * fontSize * margin, fontSize * (fullLineWidth + spread()))
        val linesHeight = (lastLine - firstLine + 1) * lineHeight
        val top = fontSize * metrics.topMargin + (height - fontSize * margins - linesHeight) / 2
        val left = (width - lineWidth) / 2

        fun box(line: GlyphLine) = GlyphRect(left, top + (line.number - firstLine) * lineHeight, lineWidth, lineHeight)

        val placed = lines.flatMap { line ->
            place(line.words, line.line.number, box(line.line), fontSize, isJustified = isFull(line))
        }
        val words = centerInk(placed, width, fontSize)
        val shift = if (placed.isEmpty()) 0.0 else words.first().frame.x - placed.first().first.frame.x
        return GlyphPageLayout(
            width = width,
            height = height,
            fontSize = fontSize,
            textMinX = left + shift,
            textMaxX = left + lineWidth + shift,
            words = words,
            suraHeaders = lines.mapNotNull { line ->
                (line.line as? GlyphLine.SuraHeader)?.let {
                    PlacedSuraHeader(it.sura, it.number, box(it), header(line.ornament, box(it), fontSize))
                }
            },
            bismillahs = lines.mapNotNull { line ->
                val bismillah = line.line as? GlyphLine.Bismillah ?: return@mapNotNull null
                line.ornament?.let { ornament ->
                    val frame = box(bismillah)
                    val baseline = frame.y + frame.height / 2 + metrics.bismillahOffset * fontSize
                    val placed = ornament.centered(frame, baseline, fontSize * metrics.bismillahScale)
                    PlacedBismillah(bismillah.sura, bismillah.number, frame, bismillah.text, listOf(placed))
                }
            }
        )
    }

    override fun scrollingLayout(width: Double): GlyphPageLayout = layout(width, width * metrics.scrollingHeightRatio)

    private fun isFull(line: MeasuredLine): Boolean =
        !isDecorated && line.words.isNotEmpty() && line.width >= fullLineWidth * metrics.shortLineRatio

    /** How many ems full lines may grow: as far as the one with the fewest gaps can without passing the widest gap. */
    private fun spread(): Double {
        val fewestGaps = lines.filter { isFull(it) && it.words.size > 1 }.minOfOrNull { it.words.size - 1 } ?: 0
        return fewestGaps * metrics.maximumGap
    }

    /** Sets words from the right end of [box], or in its middle, with their extents. */
    private fun place(
        words: List<MeasuredWord>,
        line: Int,
        box: GlyphRect,
        fontSize: Double,
        isJustified: Boolean
    ): List<Pair<PlacedGlyphWord, GlyphExtent>> {
        val spare = box.width - words.sumOf { it.extent.width } * fontSize
        val gap = if (isJustified && words.size > 1) spare / (words.size - 1) else 0.0
        val baseline = baseline(box, fontSize)
        var x = box.x + box.width - if (isJustified) 0.0 else spare / 2
        return words.map { word ->
            val width = word.extent.width * fontSize
            x -= width
            val glyphs = PlacedGlyphs(word.word.glyphs, x, baseline, GlyphStyle(fontSize))
            val placed = PlacedGlyphWord(word.word, line, GlyphRect(x, box.y, width, box.height), listOf(glyphs))
            x -= gap
            placed to word.extent
        }
    }

    private fun baseline(box: GlyphRect, fontSize: Double) = box.y + box.height / 2 + metrics.baselineOffset * fontSize

    /** The sura's name, in the printed frame as large as fits in [box] when the ornaments font has one. */
    private fun header(name: MeasuredOrnament?, box: GlyphRect, fontSize: Double): List<PlacedGlyphs> {
        if (name == null) {
            return emptyList()
        }
        val middle = box.y + box.height / 2
        if (headerFrame == null) {
            val nameSize = fontSize * metrics.headerNameScale
            return listOf(name.centered(box, middle + metrics.headerNameOffset * nameSize, nameSize))
        }
        val frameSize = minOf(box.width / headerFrame.ink.width, box.height / headerFrame.ink.height)
        val nameSize = frameSize * metrics.headerNameScale
        return listOf(
            headerFrame.centered(box, middle + headerFrame.ink.midY * frameSize, frameSize),
            name.centered(box, middle + metrics.headerNameOffset * nameSize, nameSize)
        )
    }

    private fun MeasuredOrnament.centered(box: GlyphRect, baseline: Double, fontSize: Double) =
        PlacedGlyphs(glyphs, box.x + box.width / 2 - ink.midX * fontSize, baseline, GlyphStyle(fontSize))

    /** Moves the words so their ink, not their advances, keeps the same margin on both sides of the page. */
    private fun centerInk(
        words: List<Pair<PlacedGlyphWord, GlyphExtent>>,
        width: Double,
        fontSize: Double
    ): List<PlacedGlyphWord> {
        if (words.isEmpty()) {
            return emptyList()
        }
        val inkLeft = words.minOf { (word, extent) -> word.frame.x - extent.inkLeft * fontSize }
        val inkRight = words.maxOf { (word, extent) -> word.frame.x + word.frame.width + extent.inkRight * fontSize }
        val shift = (width - inkRight - inkLeft) / 2
        return words.map { (word, _) ->
            word.copy(
                frame = word.frame.copy(x = word.frame.x + shift),
                glyphs = word.glyphs.map { it.copy(x = it.x + shift) }
            )
        }
    }

    /**
     * How far, in ems, the page's ink reaches past the left and right ends of its lines, negative when it stops short.
     *
     * Some words draw a pause mark or ornament past their advance, at times over a neighbor and beyond. Wider gaps
     * only move ink inward, so this holds for spread lines too.
     */
    private fun overhang(): Pair<Double, Double> {
        val overhangs = lines.filter { it.words.isNotEmpty() }.map { line ->
            val isFull = isFull(line)
            val spare = fullLineWidth - line.width
            // A full line spreads its words to the full width; a centered one has room for ink on both sides.
            val room = if (isFull) 0.0 else spare / 2
            val gap = if (isFull && line.words.size > 1) spare / (line.words.size - 1) else 0.0
            val left = reach(line.words.asReversed(), gap) { it.inkLeft }
            val right = reach(line.words, gap) { it.inkRight }
            left - room to right - room
        }
        if (overhangs.isEmpty()) {
            return 0.0 to 0.0
        }
        return overhangs.maxOf { it.first } to overhangs.maxOf { it.second }
    }

    /** The furthest [ink] reaches past the end of the line that [words] start from. */
    private fun reach(words: List<MeasuredWord>, gap: Double, ink: (GlyphExtent) -> Double): Double {
        var furthest = Double.NEGATIVE_INFINITY
        var distance = 0.0
        for (word in words) {
            furthest = maxOf(furthest, ink(word.extent) - distance)
            distance += word.extent.width + gap
        }
        return furthest
    }
}
