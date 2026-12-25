package com.quran.shared.mushaf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InkBoxTest {
    private val letter = InkBox(10.0, 0.0, 60.0, 40.0)

    @Test
    fun `a glyph that draws nothing has no ink`() = assertNull(inkBox(emptyList(), em = 100.0))

    @Test
    fun `a speck far from the letter is not ink`() {
        val speck = InkBox(-190.0, 0.0, -189.0, 1.0)
        assertEquals(letter, inkBox(listOf(speck, letter), em = 100.0))
    }

    @Test
    fun `a small mark that touches the letter is ink`() {
        val mark = InkBox(61.0, 10.0, 64.0, 13.0)
        assertEquals(InkBox(10.0, 0.0, 64.0, 40.0), inkBox(listOf(letter, mark), em = 100.0))
    }

    @Test
    fun `a dot larger than a speck is ink wherever it is`() {
        val dot = InkBox(80.0, 0.0, 86.0, 6.0)
        assertEquals(InkBox(10.0, 0.0, 86.0, 40.0), inkBox(listOf(letter, dot), em = 100.0))
    }

    @Test
    fun `a glyph of nothing but specks keeps them`() {
        val speck = InkBox(0.0, 0.0, 1.0, 1.0)
        assertEquals(speck, inkBox(listOf(speck), em = 100.0))
    }
}
