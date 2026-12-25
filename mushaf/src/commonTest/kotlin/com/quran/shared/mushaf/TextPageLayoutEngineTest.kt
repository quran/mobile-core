package com.quran.shared.mushaf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextPageLayoutEngineTest {
    private val metrics = TextFontMetrics.indopakNastaleeq
    private val width = 400.0
    private val fontSize = width / metrics.pageWidth
    private val lineWidth = metrics.lineWidth * fontSize

    private fun text(number: Int, width: Double, isAyahEnd: Boolean = false) =
        MeasuredText(listOf(MeasuredGlyphs("g$number", width)), isAyahEnd, GlyphWord(2, 1, number, isAyahEnd, "g$number", "t"))

    private fun line(number: Int, vararg texts: MeasuredText, width: Double = 1.0) =
        MeasuredTextLine(GlyphLine.Text(number, texts.mapNotNull { it.word }, width), texts.toList())

    private fun engine(vararg lines: MeasuredTextLine) = TextPageLayoutEngine(lines.toList(), 15, metrics)

    private val GlyphRect.right get() = x + width
    private val PlacedGlyphWord.style get() = glyphs.first().style
    private val PlacedGlyphWord.baseline get() = glyphs.first().baseline

    @Test
    fun `lines with more or fewer letters are equally wide`() {
        val layout = engine(line(1, text(1, 8.0), text(2, 9.0)), line(2, text(1, 6.0), text(2, 6.0))).layout(width, 700.0)

        layout.words.groupBy { it.line }.values.forEach { (first, last) ->
            assertEquals(layout.textMaxX, first.frame.right, 0.001)
            assertEquals(layout.textMinX, last.frame.x, 0.001)
        }
        assertEquals(lineWidth, layout.textMaxX - layout.textMinX, 0.001)
        assertTrue(layout.words.first().style.horizontalScale < layout.words.last().style.horizontalScale)
        assertTrue(layout.words.all { it.style.fontSize == fontSize && it.style.strokeWidth > 0 })
    }

    @Test
    fun `the ring of an ayah end keeps its shape`() {
        val layout = engine(line(1, text(1, 9.0), text(2, 1.0, isAyahEnd = true), text(3, 9.0))).layout(width, 700.0)

        val (word, end, last) = layout.words
        assertEquals(GlyphStyle(fontSize * metrics.ayahEndScale), end.style)
        assertEquals(end.style.fontSize, end.frame.width, 0.001)
        assertEquals(layout.textMinX, last.frame.x, 0.001)
        assertEquals(word.baseline, end.baseline)
    }

    @Test
    fun `a pause mark has room of its own left of its word`() {
        val marked = MeasuredText(listOf(MeasuredGlyphs("w", 9.0), MeasuredGlyphs("m", 0.5, start = 0.2)), false, text(1, 9.5).word)
        val word = engine(line(1, marked, text(2, 9.0))).layout(width, 700.0).words.first()

        val (letters, mark) = word.glyphs
        assertEquals("w" to "m", letters.glyphs to mark.glyphs)
        val em = fontSize * mark.style.horizontalScale
        assertEquals(word.frame.x + 0.2 * em, mark.x, 0.001)
        assertEquals(word.frame.x + 0.5 * em, letters.x, 0.001)
        assertEquals(word.frame.right, letters.x + 9 * fontSize * letters.style.horizontalScale, 0.001)
        assertEquals(letters.baseline, mark.baseline)
    }

    @Test
    fun `the marks after a word start at the first space after its letters`() {
        val expected = mapOf(
            "\u0642\u064E\u0627\u0644" to null,
            "\u0642\u064E\u0627\u0644 \u06D6\u06DA" to 4,
            // A word of two parts, with and without a mark.
            "\u0628\u064E\u0639\u062F \u0645\u064E\u0627" to null,
            "\u0628\u064E\u0639\u062F \u0645\u064E\u0627 \u06E5" to 8,
            // A pause mark, then a small meem.
            "\u0627\u0644\u0645\u064C \u06D9\u06EC\u06DF \uF64A" to 4,
            " \u0628" to null
        )
        for ((text, start) in expected) {
            assertEquals(start, GlyphPageLoader.pauseMarkStart(text), text)
        }
    }

    @Test
    fun `a line of few letters stretches so far and then widens its gaps`() {
        val layout = engine(line(1, text(1, 2.0), text(2, 2.0))).layout(width, 700.0)

        assertEquals(metrics.maximumScale, layout.words[0].style.horizontalScale, 0.001)
        assertEquals(layout.textMaxX, layout.words[0].frame.right, 0.001)
        assertEquals(layout.textMinX, layout.words[1].frame.x, 0.001)
    }

    @Test
    fun `a line the print narrows is centered`() {
        val layout = engine(line(5, text(1, 6.0), text(2, 6.0), width = 0.5)).layout(width, 700.0)

        val (first, last) = layout.words
        assertEquals(lineWidth / 2, first.frame.right - last.frame.x, 0.001)
        assertEquals(width, first.frame.right + last.frame.x, 0.001)
    }

    @Test
    fun `a single word is centered`() {
        val word = engine(line(5, text(1, 1.0), width = 0.5)).layout(width, 700.0).words.single()

        assertEquals(width, word.frame.x + word.frame.right, 0.001)
    }

    @Test
    fun `every line keeps its place on the page`() {
        val layout = engine(line(5, text(1, 9.0)), line(10, text(1, 9.0))).layout(width, 750.0)

        assertEquals(listOf(200.0, 450.0), layout.words.map { it.frame.y })
        assertTrue(layout.words.all { it.frame.height == 50.0 && it.baseline in it.frame.y..it.frame.y + 50 })
    }

    @Test
    fun `a page too short for its width draws smaller words between wider margins`() {
        val layout = engine(line(1, text(1, 8.0), text(2, 9.0))).layout(1000.0, 300.0)

        assertEquals(300.0 / 15 / metrics.lineHeight, layout.fontSize, 0.001)
        assertEquals(1000.0, layout.textMinX + layout.textMaxX, 0.001)
        assertEquals(layout.textMinX, layout.words.last().frame.x, 0.001)
    }

    @Test
    fun `a scrolling page is as tall as its width needs`() {
        val layout = engine(line(1, text(1, 9.0))).scrollingLayout(1342.0)

        assertEquals(15 * 148.0, layout.height, 0.001)
        assertEquals(96.0, layout.fontSize, 0.001)
    }

    @Test
    fun `a header is left to the app and a bismillah fills its line`() {
        val header = MeasuredTextLine(GlyphLine.SuraHeader(1, 4, ""), emptyList())
        val bismillah = MeasuredTextLine(
            GlyphLine.Bismillah(2, 4, "b", "text"),
            listOf(MeasuredText(listOf(MeasuredGlyphs("b", 12.0)), false, null), MeasuredText(listOf(MeasuredGlyphs("o", 1.0)), true, null))
        )
        val layout = engine(header, bismillah).layout(width, 750.0)

        assertEquals(PlacedSuraHeader(4, 1, GlyphRect(layout.textMinX, 0.0, lineWidth, 50.0), emptyList()), layout.suraHeaders.single())
        val (words, end) = layout.bismillahs.single().ornaments
        assertEquals("b" to "o", words.glyphs to end.glyphs)
        assertEquals(layout.textMaxX, words.x + 12 * words.style.fontSize * words.style.horizontalScale, 0.001)
        assertEquals(layout.textMinX, end.x, 0.001)
        assertTrue(layout.words.isEmpty())
    }

    @Test
    fun `a size without room lays out nothing`() {
        for ((width, height) in listOf(0.0 to 700.0, Double.NaN to 700.0, 400.0 to Double.POSITIVE_INFINITY)) {
            assertTrue(engine(line(1, text(1, 9.0))).layout(width, height).words.isEmpty())
        }
    }
}
