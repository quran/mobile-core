package com.quran.shared.persistence.repository

import com.quran.shared.persistence.MobileSyncDatabase
import com.quran.shared.persistence.at
import com.quran.shared.persistence.createTestDatabase
import com.quran.shared.persistence.markSynced
import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.ReadingBookmarkPlace
import com.quran.shared.persistence.model.ReadingBookmarkSession
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.persistence.pending
import com.quran.shared.persistence.repository.readingbookmark.repository.ReadingBookmarksRepositoryImpl
import com.quran.shared.persistence.util.toEpochMillisecondsFromPlatform
import com.quran.shared.syncv2.ItemRef
import com.quran.shared.syncv2.types.ReadingBookmarksType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReadingBookmarksRepositoryTest {
    private lateinit var database: MobileSyncDatabase
    private lateinit var repository: ReadingBookmarksRepositoryImpl

    @BeforeTest
    fun setup() {
        database = createTestDatabase()
        repository = ReadingBookmarksRepositoryImpl(database.synced)
    }

    @Test
    fun `three slots support only ayah and page locations`() = runTest {
        repository.setAyahReadingBookmark(slot = ReadingBookmarkSlot.TEAL, sura = 2, ayah = 255)
        repository.setPageReadingBookmark(slot = ReadingBookmarkSlot.ORANGE, page = 42, mushaf = Mushaf.MADANI_1440)
        repository.renameReadingBookmark(slot = ReadingBookmarkSlot.RED, name = "Resume", mushaf = Mushaf.MADANI_1440)

        val bookmarks = saved(Mushaf.MADANI_1440)

        assertEquals(listOf(ReadingBookmarkSlot.TEAL, ReadingBookmarkSlot.RED, ReadingBookmarkSlot.ORANGE), bookmarks.map { it.slot })
        assertEquals(
            listOf(ReadingBookmarkPlace.Ayah(2, 255), null, ReadingBookmarkPlace.Page(42, Mushaf.MADANI_1440)),
            bookmarks.map { it.place }
        )
        assertEquals("Resume", bookmarks[1].name)
        assertEquals(listOf("ayah", "page", null), rows().map { it.location_type })
        assertEquals(emptyList(), database.synced.collectionsQueries.collectionAyahsAll().executeAsList())
    }

    @Test
    fun `a slot keeps one row and its id across writes`() = runTest {
        val first = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 1, Mushaf.MADANI_1440, at(100))

        val second = repository.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, at(200))

        assertEquals(first.id, second.id)
        assertEquals(1, rows().size)
        assertEquals(100L, rows().single().created_at)
    }

    @Test
    fun `clearing a slot keeps its row id and name`() = runTest {
        repository.setPageReadingBookmark(slot = ReadingBookmarkSlot.ORANGE, page = 88, mushaf = Mushaf.MADANI_1440, timestamp = at(100))
        val named = repository.renameReadingBookmark(ReadingBookmarkSlot.ORANGE, "Study", Mushaf.MADANI_1440, at(150))

        val cleared = repository.clearReadingBookmark(ReadingBookmarkSlot.ORANGE, at(200))

        val row = rows().single()
        assertEquals(named.id, cleared.id)
        assertEquals("Study", cleared.name)
        assertNull(cleared.place)
        assertNull(row.location_type)
        assertNull(row.location_key)
        assertNull(row.location_verse)
        assertNull(row.mushaf_id)
    }

    @Test
    fun `a write keeps the slot's server metadata`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, "Daily", "page", 88, null, 5, METADATA, 50, 100)

        repository.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, at(200))
        repository.clearReadingBookmark(ReadingBookmarkSlot.TEAL, at(300))

        assertEquals(METADATA, rows().single().metadata)
    }

    @Test
    fun `explicit timestamps are stored for every reading bookmark mutation`() = runTest {
        repository.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, at(100))
        assertEquals(100L, slotRow(1).updated_at)

        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 42, Mushaf.MADANI_1440, at(200))
        assertEquals(200L, slotRow(2).updated_at)

        repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Resume", Mushaf.MADANI_1440, at(300))
        assertEquals(300L, slotRow(1).updated_at)

        repository.clearReadingBookmark(ReadingBookmarkSlot.ORANGE, at(400))
        assertEquals(400L, slotRow(2).updated_at)
    }

    @Test
    fun `an unchanged write keeps the slot's time and leaves nothing to push`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 582, Mushaf.MADANI_1440, at(100))
        repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Juz 30", Mushaf.MADANI_1440, at(200))
        database.markSynced(ReadingBookmarksType(database.synced))

        val renamed = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, " Juz 30 \n", Mushaf.MADANI_1440, at(300))
        val placed = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 582, Mushaf.MADANI_1440, at(400))

        assertEquals(listOf(200L, 200L), listOf(renamed, placed).map { it.lastUpdated.toEpochMillisecondsFromPlatform() })
        assertEquals(200L, slotRow(1).updated_at)
        assertEquals(emptyList(), database.pending())
    }

    @Test
    fun `an unchanged write after a real one keeps that change pending with its time`() = runTest {
        repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Juz 30", Mushaf.MADANI_1440, at(100))
        database.markSynced(ReadingBookmarksType(database.synced))

        repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Juz 29", Mushaf.MADANI_1440, at(200))
        repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "  Juz 29", Mushaf.MADANI_1440, at(300))

        val row = slotRow(1)
        assertEquals("Juz 29" to 200L, row.name to row.updated_at)
        assertEquals(listOf(ItemRef("READING_BOOKMARK", row.local_id)), database.pending())
    }

    @Test
    fun `names are trimmed and an empty name is stored as null`() = runTest {
        val trimmed = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "  Daily \n", Mushaf.MADANI_1440, at(100))
        val empty = repository.renameReadingBookmark(ReadingBookmarkSlot.ORANGE, " 　", Mushaf.MADANI_1440, at(100))

        assertEquals("Daily", trimmed.name)
        assertNull(empty.name)
        assertEquals(listOf("Daily", null), rows().map { it.name })
    }

    @Test
    fun `a 15-line IndoPak page is stored as the server numbers it`() = runTest {
        val set = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 537, Mushaf.INDOPAK_15_LINES, at(100))

        assertEquals(ReadingBookmarkPlace.Page(537, Mushaf.INDOPAK_15_LINES), set.place)
        assertEquals(536L to 6L, slotRow(1).let { it.location_key to it.mushaf_id })
    }

    @Test
    fun `a page reads in another mushaf as the page with the same verses`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 537, Mushaf.INDOPAK_15_LINES, at(100))
        database.synced.readingBookmarksQueries.insert(2, null, "page", 334, null, 7, null, 50, 100)

        assertPages(listOf(536, 371), Mushaf.MADANI_1440)
        assertPages(listOf(537, 372), Mushaf.INDOPAK_15_LINES)
    }

    /** Before any sync the slot carries the mushaf it was set in, so the two Madani layouts map by their tables. */
    @Test
    fun `a page set in one Madani layout maps into the other and back`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 121, Mushaf.MADANI_1405, at(100))

        assertPages(listOf(121), Mushaf.MADANI_1440)
        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 121, Mushaf.MADANI_1440, at(200))

        assertPages(listOf(121, 121), Mushaf.MADANI_1405)
        assertEquals(listOf(2L, 1L), rows().map { it.mushaf_id }, "each slot keeps the mushaf it was set in")
    }

    /**
     * Today's backend echoes 5 (KFGQPC Hafs) for every `pages_604` page; it is read in the 1440 layout. Page 585 tells
     * the layouts apart: the 15-line IndoPak page with its verses is 589 from the 1440 layout and 590 from the 1405 one.
     */
    @Test
    fun `the server's stand-in is read in the 1440 layout`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "page", 585, null, 5, null, 50, 100)
        database.synced.readingBookmarksQueries.insert(2, null, "page", 585, null, 2, null, 50, 100)

        assertPages(listOf(585, 585), Mushaf.MADANI_1405)
        assertPages(listOf(590, 591), Mushaf.INDOPAK_15_LINES, "app pages: server pages 589 and 590")
    }

    /** Production may not accept Shemerly's id yet, so a page is stored and sent as the 1440 page with its verses. */
    @Test
    fun `a Shemerly page is stored as the 1440 page with its verses and read in each mushaf`() = runTest {
        val set = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 250, Mushaf.SHEMERLY, at(100))
        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 300, Mushaf.MADANI_1440, at(100))

        assertEquals(ReadingBookmarkPlace.Page(250, Mushaf.SHEMERLY), set.place)
        assertEquals(listOf(302L to 1L, 300L to 1L), rows().map { it.location_key to it.mushaf_id })
        assertPages(listOf(250, 248), Mushaf.SHEMERLY)
        assertPages(listOf(302, 300), Mushaf.MADANI_1440)
        assertPages(listOf(303, 301), Mushaf.INDOPAK_15_LINES)
    }

    /** One of the seven Shemerly pages that don't round-trip through the 1440 layout (ReadingBookmarkPageMapperTest). */
    @Test
    fun `a Shemerly page without its own 1440 page reads back as its neighbour`() = runTest {
        val set = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 9, Mushaf.SHEMERLY, at(100))

        assertEquals(ReadingBookmarkPlace.Page(10, Mushaf.SHEMERLY), set.place)
        assertEquals(10L to 1L, slotRow(1).let { it.location_key to it.mushaf_id })
    }

    /** Page 9 can only come back exactly from Shemerly's own id: it doesn't round-trip through the 1440 layout. */
    @Test
    fun `a page stored with Shemerly's id is read exactly in Shemerly and mapped in another mushaf`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "page", 9, null, 27, null, 50, 100)
        database.synced.readingBookmarksQueries.insert(2, null, "page", 250, null, 27, null, 50, 100)

        assertPages(listOf(9, 250), Mushaf.SHEMERLY)
        assertPages(listOf(10, 302), Mushaf.MADANI_1440)
    }

    /** Sent as its 1440 page, 9 would come back as 10: setting the page the slot already shows must not move it. */
    @Test
    fun `setting the page a slot already holds by Shemerly's id is no edit`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "page", 9, null, 27, null, 50, 100)

        val same = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 9, Mushaf.SHEMERLY, at(200))
        assertEquals(ReadingBookmarkPlace.Page(9, Mushaf.SHEMERLY), same.place)
        assertEquals(Triple(9L, 27L, 100L), slotRow(1).let { Triple(it.location_key, it.mushaf_id, it.updated_at) })

        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 250, Mushaf.SHEMERLY, at(300))
        assertEquals(Triple(302L, 1L, 300L), slotRow(1).let { Triple(it.location_key, it.mushaf_id, it.updated_at) }, "another page is an edit")
    }

    @Test
    fun `a riwayah page is stored unchanged and read only in its own mushaf`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.WARSH, at(100))
        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 604, Mushaf.QALOUN, at(100))

        assertEquals(listOf(300L to 20L, 604L to 22L), rows().map { it.location_key to it.mushaf_id })
        assertPages(listOf(300, null), Mushaf.WARSH)
        assertPages(listOf(null, 604), Mushaf.QALOUN)
    }

    @Test
    fun `a riwayah page is an empty slot in every Hafs mushaf`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.WARSH, at(100))
        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 604, Mushaf.QALOUN, at(100))

        listOf(Mushaf.MADANI_1405, Mushaf.MADANI_1440, Mushaf.INDOPAK_15_LINES, Mushaf.SHEMERLY).forEach { mushaf ->
            assertPages(listOf(null, null), mushaf)
        }
    }

    @Test
    fun `a Hafs page is an empty slot in a riwayah`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.MADANI_1440, at(100))
        database.synced.readingBookmarksQueries.insert(2, null, "page", 300, null, 5, null, 50, 100)

        listOf(Mushaf.WARSH, Mushaf.QALOUN).forEach { mushaf ->
            assertPages(listOf(null, null), mushaf)
        }
    }

    @Test
    fun `a rename returns a riwayah page in its own mushaf and keeps it in another`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.WARSH, at(100))

        val inWarsh = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatm", Mushaf.WARSH, at(200))
        val inMadani = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Hifz", Mushaf.MADANI_1440, at(300))

        assertEquals("Khatm" to ReadingBookmarkPlace.Page(300, Mushaf.WARSH), inWarsh.name to inWarsh.place)
        assertEquals("Hifz" to null, inMadani.name to inMadani.place)
        assertEquals(300L to 20L, slotRow(1).let { it.location_key to it.mushaf_id }, "the stored page is unchanged")
    }

    @Test
    fun `a rename returns a 1440 page as its Shemerly page`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 302, Mushaf.MADANI_1440, at(100))

        val renamed = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatm", Mushaf.SHEMERLY, at(200))

        assertEquals("Khatm" to ReadingBookmarkPlace.Page(250, Mushaf.SHEMERLY), renamed.name to renamed.place)
        assertEquals(302L to 1L, slotRow(1).let { it.location_key to it.mushaf_id })
    }

    @Test
    fun `a page outside the mushaf is rejected and nothing is written`() = runTest {
        listOf(
            Mushaf.MADANI_1405 to 605, Mushaf.MADANI_1440 to 0, Mushaf.INDOPAK_15_LINES to 1, Mushaf.INDOPAK_15_LINES to 612,
            Mushaf.SHEMERLY to 0, Mushaf.SHEMERLY to 522, Mushaf.WARSH to 0, Mushaf.WARSH to 605, Mushaf.QALOUN to 605
        ).forEach { (mushaf, page) ->
            assertFailsWith<IllegalArgumentException>("$mushaf $page") {
                repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, page, mushaf, at(100))
            }
        }
        assertEquals(emptyList(), rows())

        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 2, Mushaf.INDOPAK_15_LINES, at(100))
        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 611, Mushaf.INDOPAK_15_LINES, at(100))
        assertEquals(listOf(1L, 610L), rows().map { it.location_key })
    }

    @Test
    fun `the first and last pages of the new mushafs are accepted`() = runTest {
        listOf(Mushaf.SHEMERLY to listOf(1, 521), Mushaf.WARSH to listOf(1, 604), Mushaf.QALOUN to listOf(1, 604)).forEach { (mushaf, pages) ->
            pages.forEach { page ->
                val set = repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, page, mushaf, at(100))
                assertEquals(ReadingBookmarkPlace.Page(page, mushaf), set.place)
            }
        }
    }

    /** Warsh (20) numbers verses differently, so its pages don't map; 99 is a mushaf this library doesn't know. */
    @Test
    fun `a page of a mushaf without a layout here is an empty slot and a rename keeps it`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "page", 300, null, 20, null, 50, 100)
        database.synced.readingBookmarksQueries.insert(2, null, "page", 300, null, 99, null, 50, 100)

        assertPages(listOf(null, null), Mushaf.MADANI_1440)
        val renamed = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatm", Mushaf.MADANI_1440, at(200))

        assertEquals("Khatm" to null, renamed.name to renamed.place)
        assertEquals(listOf(Triple(300L, 20L, "page"), Triple(300L, 99L, "page")), rows().map { Triple(it.location_key, it.mushaf_id, it.location_type) })
    }

    @Test
    fun `a stored page outside its mushaf is an empty slot`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "page", 605, null, 5, null, 50, 100)
        database.synced.readingBookmarksQueries.insert(2, null, "page", 549, null, 7, null, 50, 100)

        assertPages(listOf(null, null), Mushaf.MADANI_1440, "not clamped onto a real page")
    }

    @Test
    fun `a rename returns the slot's page mapped into the mushaf`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "page", 334, null, 7, null, 50, 100)

        val renamed = repository.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatm", Mushaf.MADANI_1440, at(200))

        assertEquals("Khatm" to ReadingBookmarkPlace.Page(371, Mushaf.MADANI_1440), renamed.name to renamed.place)
        assertEquals(334L to 7L, slotRow(1).let { it.location_key to it.mushaf_id }, "the stored page is unchanged")
    }

    @Test
    fun `a surah location set on the web shows as an empty slot and is kept`() = runTest {
        database.synced.readingBookmarksQueries.insert(3, "Kahf", "surah", 18, null, 5, null, 50, 100)

        val empty = saved(Mushaf.MADANI_1440).single()

        assertEquals(ReadingBookmarkSlot.RED, empty.slot)
        assertEquals("Kahf", empty.name)
        assertNull(empty.place)
        assertEquals("surah", slotRow(3).location_type)
    }

    @Test
    fun `slots outside one through three are stored but not shown`() = runTest {
        database.synced.readingBookmarksQueries.insert(5, null, "page", 42, null, 5, null, 50, 100)
        repository.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 1, Mushaf.MADANI_1440, at(100))

        assertEquals(listOf(ReadingBookmarkSlot.TEAL), saved(Mushaf.MADANI_1440).map { it.slot })
        assertEquals(5L, slotRow(5).slot)
    }

    @Test
    fun `reading bookmarks flow reads the slots in its mushaf`() = runTest {
        repository.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 536, Mushaf.MADANI_1440, at(100))

        val saved = repository.getReadingBookmarksFlow(Mushaf.INDOPAK_15_LINES).first()

        assertEquals(ReadingBookmarkPlace.Page(537, Mushaf.INDOPAK_15_LINES), saved.enabled.single().place)
        assertEquals(saved.enabled.single(), saved.suggested(listOf(537), ReadingBookmarkSession()))
    }

    private fun rows() = database.synced.readingBookmarksQueries.all().executeAsList()

    /** Without the colors that were never saved. */
    private suspend fun saved(mushaf: Mushaf) = repository.getReadingBookmarks(mushaf).all.filter { it.id.isNotEmpty() }

    /** Null for a saved slot [mushaf] can't show a page of. */
    private suspend fun assertPages(expected: List<Int?>, mushaf: Mushaf, message: String = "$mushaf") =
        assertEquals(expected.map { page -> page?.let { ReadingBookmarkPlace.Page(it, mushaf) } }, saved(mushaf).map { it.place }, message)

    private fun slotRow(slot: Long) = database.synced.readingBookmarksQueries.bySlot(slot).executeAsOne()

    private companion object {
        const val METADATA = """{"color":"teal"}"""
    }
}
