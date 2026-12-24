package com.quran.shared.mushaf

import java.sql.DriverManager
import java.sql.ResultSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GlyphPageReaderTest {
    private val connection = DriverManager.getConnection("jdbc:sqlite::memory:").apply {
        createStatement().executeUpdate(
            """
            CREATE TABLE words (page INTEGER, line INTEGER, sura INTEGER, ayah INTEGER, word INTEGER, type INTEGER, glyph TEXT, text TEXT);
            CREATE TABLE lines (page INTEGER, line INTEGER, type INTEGER, sura INTEGER, glyph TEXT, text TEXT);
            CREATE TABLE properties (property TEXT, value TEXT);
            """
        )
    }
    private val reader = GlyphPageReader(JdbcGlyphDatabase())

    private fun run(sql: String) = connection.createStatement().executeUpdate(sql)

    @Test
    fun `it reads a page line by line in reading order`() {
        run("INSERT INTO words VALUES (77, 3, 4, 1, 2, 1, 'b', '١'), (77, 3, 4, 1, 1, 0, 'a', 'word')")
        run("INSERT INTO lines VALUES (77, 3, 0, NULL, NULL, NULL), (77, 1, 1, 4, 'n', NULL), (77, 2, 2, 4, 'b', 'bismillah')")
        run("INSERT INTO properties VALUES ('font', 'qcf_v1'), ('lines_per_page', '15'), ('header_frame', 'f')")

        val word = GlyphWord(4, 1, 1, isAyahEnd = false, "a", "word")
        val end = GlyphWord(4, 1, 2, isAyahEnd = true, "b", "١")
        assertEquals(
            listOf<GlyphLine>(
                GlyphLine.SuraHeader(1, 4, "n"),
                GlyphLine.Bismillah(2, 4, "b", "bismillah"),
                GlyphLine.Text(3, listOf(word, end))
            ),
            reader.lines(77)
        )
        assertEquals(15, reader.linesPerPage)
        assertEquals("f", reader.headerFrame)
        assertEquals(GlyphFontMetrics.qcfV1, reader.metrics)
    }

    @Test
    fun `it reads a word that breaks across lines in order and a font without header frames`() {
        run("INSERT INTO words VALUES (254, 7, 13, 37, 8, 0, 'b', 'ma'), (254, 6, 13, 37, 8, 0, 'a', 'baada')")
        run("INSERT INTO lines VALUES (254, 6, 0, NULL, NULL, NULL), (254, 7, 0, NULL, NULL, NULL)")
        run("INSERT INTO properties VALUES ('font', 'qcf_v2')")

        val words = reader.lines(254).flatMap { (it as GlyphLine.Text).words }
        assertEquals(listOf("a" to 8, "b" to 8), words.map { it.glyphs to it.word })
        assertEquals(null, reader.headerFrame)
        assertEquals(GlyphFontMetrics.qcfV2, reader.metrics)
    }

    @Test
    fun `it reads the lines a text font's mushaf prints narrower`() {
        run("CREATE TABLE line_widths (page INTEGER, line INTEGER, width INTEGER)")
        run("INSERT INTO line_widths VALUES (3, 5, 419), (3, 7, 692), (4, 6, 500)")
        run("INSERT INTO lines VALUES (3, 4, 1, 2, NULL, NULL), (3, 5, 2, 2, 'b', 'bismillah'), (3, 6, 0, NULL, NULL, NULL), (3, 7, 0, NULL, NULL, NULL)")
        run("INSERT INTO properties VALUES ('font', 'indopak_nastaleeq')")

        assertEquals(listOf(1.0, 0.419, 1.0, 0.692), reader.lines(3).map { it.width })
        assertEquals(null, reader.headerFrame)
        assertEquals(TextFontMetrics.indopakNastaleeq, reader.metrics)
    }

    @Test
    fun `it fails on what the database lacks`() {
        run("INSERT INTO lines VALUES (2, 1, 1, NULL, NULL, NULL)")
        assertFailsWith<GlyphPageException> { reader.linesPerPage }
        assertFailsWith<GlyphPageException>("Fonts without a name") { reader.metrics }

        run("INSERT INTO properties VALUES ('font', 'qcf_v1')")
        assertFailsWith<GlyphPageException> { reader.lines(1) }
        assertFailsWith<GlyphPageException>("A header that names no sura") { reader.lines(2) }
    }

    @Test
    fun `it fails on fonts it doesn't know`() {
        run("INSERT INTO properties VALUES ('font', 'qcf_v9')")

        assertFailsWith<GlyphPageException> { reader.metrics }
    }

    @Test
    fun `it fails when the database and its fonts disagree on header frames`() {
        run("INSERT INTO properties VALUES ('font', 'qcf_v1')")
        assertFailsWith<GlyphPageException>("V1's ornaments draw a frame") { reader.headerFrame }

        run("DELETE FROM properties")
        run("INSERT INTO properties VALUES ('font', 'qcf_v2'), ('header_frame', 'f')")
        val other = GlyphPageReader(JdbcGlyphDatabase())
        assertFailsWith<GlyphPageException>("The app draws V2's frames") { other.headerFrame }
    }

    private inner class JdbcGlyphDatabase : GlyphDatabase {
        override fun <T> query(sql: String, vararg arguments: Long, row: (GlyphRow) -> T): List<T> =
            connection.prepareStatement(sql).use { statement ->
                arguments.forEachIndexed { index, argument -> statement.setLong(index + 1, argument) }
                val results = statement.executeQuery()
                buildList { while (results.next()) add(row(ResultRow(results))) }
            }
    }

    private class ResultRow(private val results: ResultSet) : GlyphRow {
        override fun string(column: Int): String = results.getString(column + 1).orEmpty()

        override fun int(column: Int): Int? = results.getInt(column + 1).takeUnless { results.wasNull() }
    }
}
