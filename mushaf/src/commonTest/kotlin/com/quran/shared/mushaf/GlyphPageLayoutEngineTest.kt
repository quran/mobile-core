package com.quran.shared.mushaf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The layout rules on made-up words. quran-ios's tests lay out real pages with their fonts. */
class GlyphPageLayoutEngineTest {
    private val metrics = GlyphFontMetrics.qcfV1

    private fun word(number: Int, width: Double, inkRight: Double = 0.0, ayah: Int = 1) =
        MeasuredWord(GlyphWord(2, ayah, number, isAyahEnd = false, "g", "t"), GlyphExtent(width, 0.0, inkRight))

    private fun line(number: Int, vararg widths: Double) = widths.mapIndexed { index, width ->
        word(index + 1, width, ayah = number)
    }.let { words -> MeasuredLine(GlyphLine.Text(number, words.map { it.word }), words) }

    private val headerFrame = MeasuredOrnament("f", InkBox(0.0, -0.25, 8.0, 0.75))

    private fun engine(vararg lines: MeasuredLine) = GlyphPageLayoutEngine(lines.toList(), headerFrame, 15, metrics)

    private val GlyphRect.right get() = x + width

    @Test
    fun `full lines share both edges and read from the right`() {
        val layout = engine(line(1, 5.0, 5.0, 5.0), line(2, 4.9, 4.9, 4.9)).layout(390.0, 700.0)

        val (first, second) = layout.words.groupBy { it.line }.values.toList()
        assertEquals(first.first().frame.right, second.first().frame.right, 0.001)
        assertEquals(first.last().frame.x, second.last().frame.x, 0.001)
        assertEquals(listOf(1, 2, 3), first.map { it.word.word })
        assertTrue(first[0].frame.x > first[1].frame.x)
        assertEquals(layout.textMinX, first.last().frame.x, 0.001)
        assertEquals(layout.textMaxX, first.first().frame.right, 0.001)
    }

    @Test
    fun `a word's glyphs start at the left of its frame`() {
        val words = listOf(word(1, 7.5, inkRight = 0.2), word(2, 7.0))
        val moved = MeasuredLine(GlyphLine.Text(1, words.map { it.word }), words)
        val layout = engine(moved, line(2, 4.9, 4.9, 4.9), line(3, 3.0, 3.0)).layout(390.0, 700.0)

        for (word in layout.words) {
            assertEquals(word.frame.x, word.glyphs.single().x, 0.001, "$word")
        }
    }

    @Test
    fun `a short line is centered`() {
        val layout = engine(line(1, 5.0, 5.0, 5.0), line(2, 3.0, 3.0)).layout(390.0, 700.0)

        val short = layout.words.filter { it.line == 2 }
        assertEquals(390.0, short.first().frame.right + short.last().frame.x, 0.001)
        assertEquals(short[0].frame.x, short[1].frame.right, 0.001, "Its words stay together")
    }

    @Test
    fun `ink past one end moves the page so both margins match`() {
        val words = listOf(word(1, 7.5, inkRight = 0.2), word(2, 7.5))
        val layout = engine(MeasuredLine(GlyphLine.Text(1, words.map { it.word }), words)).layout(390.0, 700.0)

        val right = 390.0 - (layout.words.first().frame.right + 0.2 * layout.fontSize)
        assertEquals(layout.words.last().frame.x, right, 0.001)
    }

    @Test
    fun `a wide size spreads words no further than the widest gap`() {
        val layout = engine(line(1, 5.0, 5.0, 5.0)).layout(2000.0, 700.0)

        val gap = layout.words[0].frame.x - layout.words[1].frame.right
        assertEquals(metrics.maximumGap * layout.fontSize, gap, 0.001)
    }

    @Test
    fun `a page of short lines keeps the size of an ordinary page and centers them`() {
        val layout = engine(line(1, 4.0, 4.0), line(2, 3.0)).layout(390.0, 3000.0)

        assertEquals(390.0 / (metrics.typicalLineWidth + 2 * metrics.lineMargin), layout.fontSize, 0.001)
        assertEquals(390.0, layout.words[0].frame.right + layout.words[1].frame.x, 0.001)
    }

    @Test
    fun `a header and bismillah take their lines and are centered in them`() {
        val name = MeasuredOrnament("n", InkBox(0.0, 0.0, 3.0, 0.8))
        val bismillah = MeasuredOrnament("b", InkBox(-0.5, -0.4, 7.5, 0.6))
        val lines = arrayOf(
            MeasuredLine(GlyphLine.SuraHeader(1, 4, "n"), ornament = name),
            MeasuredLine(GlyphLine.Bismillah(2, 4, "b", "text"), ornament = bismillah),
            line(3, 5.0, 5.0, 5.0)
        )
        val layout = engine(*lines).layout(390.0, 700.0)

        val header = layout.suraHeaders.single()
        val placed = layout.bismillahs.single()
        assertEquals(4 to 1, header.sura to header.line)
        assertEquals(header.frame.y + header.frame.height, placed.frame.y, 0.001)
        assertEquals(placed.frame.y + placed.frame.height, layout.words.first().frame.y, 0.001)

        assertEquals(listOf("f", "n"), header.ornaments.map { it.glyphs })
        listOf(headerFrame, name).zip(header.ornaments).forEach { (measured, ornament) ->
            assertEquals(195.0, ornament.x + measured.ink.midX * ornament.style.fontSize, 0.001)
        }
        assertEquals("b" to "text", placed.ornaments.single().glyphs to placed.text)
        assertEquals(195.0, placed.ornaments.single().x + bismillah.ink.midX * placed.ornaments.single().style.fontSize, 0.001)
        assertEquals(layout.fontSize, placed.ornaments.single().style.fontSize, "It's as large as the page's words")
        val offset = layout.words.first().let { it.glyphs.single().baseline - it.frame.y }
        assertEquals(offset, placed.ornaments.single().baseline - placed.frame.y, 0.001, "It sits as they do")
    }

    @Test
    fun `a header without a printed frame holds only the name and sizes it by the page's words`() {
        val name = MeasuredOrnament("n", InkBox(0.0, -0.2, 3.0, 0.8))
        val bismillah = MeasuredOrnament("b", InkBox(-0.5, -0.4, 7.5, 0.6))
        for (metrics in listOf(GlyphFontMetrics.qcfV2, GlyphFontMetrics.qcfV4)) {
            val lines = listOf(
                MeasuredLine(GlyphLine.SuraHeader(1, 4, "n"), ornament = name),
                MeasuredLine(GlyphLine.Bismillah(2, 4, "b", "text"), ornament = bismillah),
                line(3, 5.4, 5.4, 5.4)
            )
            val layout = GlyphPageLayoutEngine(lines, headerFrame = null, 15, metrics).layout(390.0, 700.0)

            val header = layout.suraHeaders.single()
            val placed = header.ornaments.single()
            assertEquals("n", placed.glyphs)
            assertEquals(layout.fontSize * metrics.headerNameScale, placed.style.fontSize, 0.001)
            assertEquals(195.0, placed.x + name.ink.midX * placed.style.fontSize, 0.001)
            val headerMiddle = header.frame.y + header.frame.height / 2
            assertEquals(headerMiddle + metrics.headerNameOffset * placed.style.fontSize, placed.baseline, 0.001)
            assertTrue(placed.baseline - name.ink.maxY * placed.style.fontSize >= header.frame.y)
            assertTrue(placed.baseline - name.ink.minY * placed.style.fontSize <= header.frame.y + header.frame.height)
            val line = layout.bismillahs.single()
            assertEquals(layout.fontSize * metrics.bismillahScale, line.ornaments.single().style.fontSize, 0.001)
            val lineMiddle = line.frame.y + line.frame.height / 2
            assertEquals(lineMiddle + metrics.bismillahOffset * layout.fontSize, line.ornaments.single().baseline, 0.001)
        }
    }

    @Test
    fun `a header's frame stays inside its line`() {
        val header = MeasuredLine(GlyphLine.SuraHeader(1, 4, "n"), ornament = MeasuredOrnament("n", InkBox(0.0, 0.0, 3.0, 0.8)))
        for (height in listOf(300.0, 700.0, 1200.0)) {
            val placed = engine(header, line(2, 5.0, 5.0, 5.0)).layout(390.0, height).suraHeaders.single()
            val frame = placed.ornaments.first()

            val top = frame.baseline - headerFrame.ink.maxY * frame.style.fontSize
            val bottom = frame.baseline - headerFrame.ink.minY * frame.style.fontSize
            assertEquals(top - placed.frame.y, placed.frame.y + placed.frame.height - bottom, 0.001)
            assertTrue(top >= placed.frame.y - 0.001, "height $height")
            assertTrue(headerFrame.ink.width * frame.style.fontSize <= placed.frame.width + 0.001, "height $height")
        }
    }

    @Test
    fun `a page keeps room for ink past its first and last lines at every size`() {
        val lines = (1..15).map { line(it, 5.0, 5.0, 5.0) }.toTypedArray()
        for ((width, height) in listOf(390.0 to 700.0, 350.0 to 583.0, 794.0 to 1076.0, 1000.0 to 1262.0, 600.0 to 100.0)) {
            val layout = engine(*lines).layout(width, height)
            val leastLine = metrics.minimumLineHeight * layout.fontSize

            // The room that lines of the least height would leave, and the margins.
            val above = layout.words.first().glyphs.single().baseline
            val below = height - layout.words.last().glyphs.single().baseline
            assertTrue(above >= leastLine / 2 + (metrics.baselineOffset + metrics.topMargin) * layout.fontSize - 0.001, "$width x $height")
            assertTrue(below >= leastLine / 2 + (metrics.bottomMargin - metrics.baselineOffset) * layout.fontSize - 0.001, "$width x $height")
        }
    }

    @Test
    fun `a full page leaves more room below its lines than above them`() {
        val lines = (1..15).map { line(it, 5.0, 5.0, 5.0) }.toTypedArray()
        val layout = engine(*lines).layout(794.0, 1076.0)

        val above = layout.words.first().frame.y
        val below = 1076.0 - layout.words.last().frame.let { it.y + it.height }
        assertEquals((metrics.bottomMargin - metrics.topMargin) * layout.fontSize, below - above, 0.001)
        assertTrue(below > above)
    }

    @Test
    fun `an empty or unbounded size lays out nothing`() {
        for (width in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertTrue(engine(line(1, 5.0)).layout(width, 700.0).words.isEmpty(), "$width")
            assertTrue(engine(line(1, 5.0)).layout(700.0, width).words.isEmpty(), "$width")
        }
    }
}
