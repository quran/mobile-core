package com.quran.shared.persistence.repository

import com.quran.shared.persistence.MobileSyncDatabase
import com.quran.shared.persistence.ReadingBookmarkInUseException
import com.quran.shared.persistence.TextLengthBound
import com.quran.shared.persistence.TextLengthField
import com.quran.shared.persistence.TextLengthLimitException
import com.quran.shared.persistence.at
import com.quran.shared.persistence.createTestDatabase
import com.quran.shared.persistence.markSynced
import com.quran.shared.persistence.model.AyahReadingBookmark
import com.quran.shared.persistence.model.EmptyReadingBookmark
import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.PageReadingBookmark
import com.quran.shared.persistence.model.ReadingBookmarkPlace
import com.quran.shared.persistence.model.ReadingBookmarkSlot.ORANGE
import com.quran.shared.persistence.model.ReadingBookmarkSlot.RED
import com.quran.shared.persistence.model.ReadingBookmarkSlot.TEAL
import com.quran.shared.persistence.pending
import com.quran.shared.persistence.repository.readingbookmark.repository.ReadingBookmarksRepositoryImpl
import com.quran.shared.syncv2.types.ReadingBookmarksType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReadingBookmarksAddDeleteTest {
    private lateinit var database: MobileSyncDatabase
    private lateinit var repository: ReadingBookmarksRepositoryImpl

    @BeforeTest
    fun setup() {
        database = createTestDatabase()
        repository = ReadingBookmarksRepositoryImpl(database.synced)
    }

    @Test
    fun `adding saves a trimmed name with an ayah, a page or no place`() = runTest {
        val page = repository.addReadingBookmark(TEAL, " Khatmah \n", ReadingBookmarkPlace.Page(537, Mushaf.INDOPAK_15_LINES), at(100))
        val ayah = repository.addReadingBookmark(RED, "Review", ReadingBookmarkPlace.Ayah(2, 255), at(100))
        val unplaced = repository.addReadingBookmark(ORANGE, "Tafsir", null, at(100))

        assertEquals(PageReadingBookmark(537, Mushaf.INDOPAK_15_LINES, at(100), page.id, TEAL, "Khatmah"), page)
        assertEquals(AyahReadingBookmark(2, 255, at(100), ayah.id, RED, "Review"), ayah)
        assertEquals(EmptyReadingBookmark(ORANGE, "Tafsir", at(100), unplaced.id), unplaced)
        assertEquals(listOf(page, ayah, unplaced), repository.getReadingBookmarksFlow(Mushaf.INDOPAK_15_LINES).first().all)
    }

    @Test
    fun `adding to a color with a name or a place is refused and changes nothing`() = runTest {
        repository.setAyahReadingBookmark(TEAL, 2, 255, at(100))
        repository.renameReadingBookmark(RED, "Review", Mushaf.MADANI_1440, at(100))
        repository.setPageReadingBookmark(ORANGE, 300, Mushaf.WARSH, at(100))
        val before = rows()

        listOf(TEAL, RED, ORANGE).forEach { slot ->
            val error = assertFailsWith<ReadingBookmarkInUseException> {
                repository.addReadingBookmark(slot, "Khatmah", ReadingBookmarkPlace.Ayah(1, 1), at(200))
            }
            assertEquals(slot, error.slot)
        }
        assertEquals(before, rows())
    }

    @Test
    fun `a blank or long name or a page the mushaf doesn't have saves nothing`() = runTest {
        listOf(" \n" to TextLengthBound.TOO_SHORT, "a".repeat(256) to TextLengthBound.TOO_LONG).forEach { (name, bound) ->
            val error = assertFailsWith<TextLengthLimitException> { repository.addReadingBookmark(TEAL, name, null, at(100)) }
            assertEquals(TextLengthField.READING_BOOKMARK_NAME to bound, error.field to error.bound)
        }
        assertFailsWith<IllegalArgumentException> {
            repository.addReadingBookmark(TEAL, "Khatmah", ReadingBookmarkPlace.Page(605, Mushaf.MADANI_1440), at(100))
        }
        assertEquals(emptyList(), rows())

        // Measured as the server does: not escaped.
        repository.addReadingBookmark(TEAL, "&".repeat(255), null, at(100))
    }

    @Test
    fun `deleting empties the name and the place, and the same one can be added back`() = runTest {
        val place = ReadingBookmarkPlace.Page(300, Mushaf.MADANI_1440)
        val added = repository.addReadingBookmark(TEAL, "Khatmah", place, at(100))

        val deleted = repository.deleteReadingBookmark(TEAL, at(200))
        assertEquals(EmptyReadingBookmark(TEAL, null, at(200), added.id), deleted)
        assertEquals(listOf(deleted), repository.getReadingBookmarks(Mushaf.MADANI_1440))

        val restored = repository.addReadingBookmark(TEAL, "Khatmah", place, at(300))
        assertEquals((added as PageReadingBookmark).copy(lastUpdated = at(300)), restored)
    }

    @Test
    fun `deleting an empty bookmark writes nothing`() = runTest {
        val neverSaved = repository.getReadingBookmarksFlow(Mushaf.MADANI_1440).first().all.first()
        assertEquals(neverSaved, repository.deleteReadingBookmark(TEAL, at(100)))
        assertEquals(emptyList(), rows())

        repository.setAyahReadingBookmark(TEAL, 2, 255, at(100))
        val cleared = repository.clearReadingBookmark(TEAL, at(200))
        database.markSynced(ReadingBookmarksType(database.synced))
        assertEquals(cleared, repository.deleteReadingBookmark(TEAL, at(300)))
        assertEquals(emptyList(), database.pending())
    }

    /** The app shows such a slot as empty and offers it, so an add must take it. */
    @Test
    fun `a surah set on the web doesn't hold its color, and stays until a place replaces it`() = runTest {
        database.synced.readingBookmarksQueries.insert(1, null, "surah", 18, null, 5, null, 50, 100)
        database.synced.readingBookmarksQueries.insert(2, null, "surah", 18, null, 5, null, 50, 100)
        assertEquals(listOf(TEAL, RED, ORANGE), repository.getReadingBookmarksFlow(Mushaf.MADANI_1440).first().slotsToAdd)

        repository.addReadingBookmark(TEAL, "Khatmah", null, at(200))
        repository.addReadingBookmark(ORANGE, "Review", ReadingBookmarkPlace.Ayah(2, 255), at(200))
        assertEquals(listOf("surah", "ayah"), rows().map { it.location_type })

        repository.deleteReadingBookmark(TEAL, at(300))
        assertEquals(listOf(null, "ayah"), rows().map { it.location_type })
    }

    private fun rows() = database.synced.readingBookmarksQueries.all().executeAsList()
}
