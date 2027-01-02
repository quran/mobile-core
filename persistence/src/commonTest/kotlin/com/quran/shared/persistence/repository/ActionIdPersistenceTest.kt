package com.quran.shared.persistence.repository

import app.cash.sqldelight.db.SqlDriver
import com.quran.shared.persistence.MobileSyncDatabase
import com.quran.shared.persistence.TestDatabaseDriver
import com.quran.shared.persistence.markSynced
import com.quran.shared.persistence.model.AyahHighlightColor
import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.ReadingBookmarkPlace
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.persistence.util.currentPlatformDateTime
import com.quran.shared.persistence.repository.bookmark.repository.BookmarksRepositoryImpl
import com.quran.shared.persistence.repository.collection.repository.CollectionsRepositoryImpl
import com.quran.shared.persistence.repository.collectionbookmark.repository.CollectionBookmarksRepositoryImpl
import com.quran.shared.persistence.repository.note.repository.NotesRepositoryImpl
import com.quran.shared.persistence.repository.readingbookmark.repository.ReadingBookmarksRepositoryImpl
import com.quran.shared.persistence.repository.readingsession.repository.ReadingSessionsRepositoryImpl
import com.quran.shared.syncv2.SyncStore
import com.quran.shared.syncv2.types.CollectionAyahsType
import com.quran.shared.syncv2.types.CollectionsType
import com.quran.shared.syncv2.types.NotesType
import com.quran.shared.syncv2.types.ReadingBookmarksType
import com.quran.shared.syncv2.types.ReadingSessionsType
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionIdPersistenceTest {
    private lateinit var driver: SqlDriver
    private lateinit var database: MobileSyncDatabase
    private lateinit var syncStore: SyncStore
    private lateinit var collections: CollectionsRepositoryImpl
    private lateinit var collectionBookmarks: CollectionBookmarksRepositoryImpl
    private lateinit var bookmarks: BookmarksRepositoryImpl
    private lateinit var notes: NotesRepositoryImpl
    private lateinit var readingBookmarks: ReadingBookmarksRepositoryImpl
    private lateinit var readingSessions: ReadingSessionsRepositoryImpl

    @BeforeTest
    fun setup() {
        driver = TestDatabaseDriver().createDriver()
        database = MobileSyncDatabase(driver)
        syncStore = SyncStore(database.synced)
        collections = CollectionsRepositoryImpl(database.synced)
        collectionBookmarks = CollectionBookmarksRepositoryImpl(database.synced)
        bookmarks = BookmarksRepositoryImpl(database.synced)
        notes = NotesRepositoryImpl(database.synced)
        readingBookmarks = ReadingBookmarksRepositoryImpl(database.synced)
        readingSessions = ReadingSessionsRepositoryImpl(database.synced)
    }

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `create facades normalize valid UUIDv4 and store pendingActionId across all resource repositories`() = runTest {
        val col = collections.addCollection("Study", "  ${UUID_1.uppercase()}  ")
        assertEquals(UUID_1, syncStore.row(CollectionsType.TYPE_NAME, col.id.toLong())?.pendingActionId)

        collectionBookmarks.addAyahBookmarkToCollection(col.id, 2, 255, UUID_2.uppercase())
        val membership = database.synced.collectionsQueries.collectionAyahFind(col.id.toLong(), 2, 255).executeAsOne()
        assertEquals(UUID_2, syncStore.row(CollectionAyahsType.TYPE_NAME, membership.local_id)?.pendingActionId)

        val note = notes.addNote("A meaningful note", 2, 255, 2, 255, UUID_3.uppercase())
        assertEquals(UUID_3, syncStore.row(NotesType.TYPE_NAME, note.id.toLong())?.pendingActionId)

        val rb = readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, UUID_4.uppercase())
        assertEquals(UUID_4, syncStore.row(ReadingBookmarksType.TYPE_NAME, rb.id.toLong())?.pendingActionId)

        val rbPage = readingBookmarks.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 5, Mushaf.MADANI_1440, UUID_5.uppercase())
        assertEquals(UUID_5, syncStore.row(ReadingBookmarksType.TYPE_NAME, rbPage.id.toLong())?.pendingActionId)

        val session = readingSessions.addReadingSession(2, 255, UUID_1.uppercase())
        assertEquals(UUID_1, syncStore.row(ReadingSessionsType.TYPE_NAME, session.id.toLong())?.pendingActionId)
    }

    @Test
    fun `setHighlight attaches actionId only to the highlight membership and not the system collection`() = runTest {
        collectionBookmarks.setHighlight(2, 255, AyahHighlightColor.YELLOW, UUID_1.uppercase())

        val highlightCol = database.synced.collectionsQueries
            .collectionByKey(AyahHighlightColor.YELLOW.collectionName)
            .executeAsOne()
        assertNull(
            syncStore.row(CollectionsType.TYPE_NAME, highlightCol.local_id)?.pendingActionId,
            "auto-created system highlight collection must not inherit the highlight actionId"
        )
        val membership = database.synced.collectionsQueries
            .collectionAyahFind(highlightCol.local_id, 2, 255)
            .executeAsOne()
        assertEquals(UUID_1, syncStore.row(CollectionAyahsType.TYPE_NAME, membership.local_id)?.pendingActionId)
    }

    @Test
    fun `replaceAyahBookmarkCollections attaches actionId only to newly added memberships`() = runTest {
        val favorites = collections.getAllCollections().single { it.isDefault }
        val custom = collections.addCollection("Tafsir")
        collectionBookmarks.addAyahBookmarkToCollection(favorites.id, 2, 255)

        val result = bookmarks.replaceAyahBookmarkCollections(
            2, 255, listOf(favorites.id, custom.id), UUID_2.uppercase()
        )
        assertTrue(result.changed)

        val favMembership = database.synced.collectionsQueries.collectionAyahFind(favorites.id.toLong(), 2, 255).executeAsOne()
        val customMembership = database.synced.collectionsQueries.collectionAyahFind(custom.id.toLong(), 2, 255).executeAsOne()
        assertNull(syncStore.row(CollectionAyahsType.TYPE_NAME, favMembership.local_id)?.pendingActionId)
        assertEquals(UUID_2, syncStore.row(CollectionAyahsType.TYPE_NAME, customMembership.local_id)?.pendingActionId)
    }

    @Test
    fun `null actionId leaves sync_item untouched for backward compatibility`() = runTest {
        val col = collections.addCollection("Legacy", actionId = null)
        collectionBookmarks.addAyahBookmarkToCollection(col.id, 2, 255, actionId = null)
        val note = notes.addNote("Legacy note body", 2, 255, 2, 255, actionId = null)
        val rb = readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, actionId = null)
        val session = readingSessions.addReadingSession(2, 255, actionId = null)

        assertNull(syncStore.row(CollectionsType.TYPE_NAME, col.id.toLong()))
        assertNull(syncStore.row(NotesType.TYPE_NAME, note.id.toLong()))
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, rb.id.toLong()))
        assertNull(syncStore.row(ReadingSessionsType.TYPE_NAME, session.id.toLong()))
    }

    @Test
    fun `invalid actionId fails fast before mutating the database`() = runTest {
        val favorites = collections.getAllCollections().single { it.isDefault }

        assertFailsWith<IllegalArgumentException> { collections.addCollection("Bad", "not-a-uuid") }
        assertFailsWith<IllegalArgumentException> {
            collectionBookmarks.addAyahBookmarkToCollection(favorites.id, 2, 255, "550e8400-e29b-11d4-a716-446655440000")
        }
        assertFailsWith<IllegalArgumentException> {
            collectionBookmarks.setHighlight(2, 255, AyahHighlightColor.BLUE, "")
        }
        assertFailsWith<IllegalArgumentException> {
            bookmarks.replaceAyahBookmarkCollections(2, 255, listOf(favorites.id), "   ")
        }
        assertFailsWith<IllegalArgumentException> {
            notes.addNote("Should not persist", 2, 255, 2, 255, "550e8400-e29b-41d4-f716-446655440000")
        }
        assertFailsWith<IllegalArgumentException> {
            readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, "bad")
        }
        assertFailsWith<IllegalArgumentException> {
            readingBookmarks.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 1, Mushaf.MADANI_1440, "bad")
        }
        assertFailsWith<IllegalArgumentException> {
            readingBookmarks.addReadingBookmark(
                ReadingBookmarkSlot.RED,
                "Memorization",
                ReadingBookmarkPlace.Ayah(2, 255),
                currentPlatformDateTime(),
                "bad"
            )
        }
        assertFailsWith<IllegalArgumentException> {
            readingSessions.addReadingSession(2, 255, "bad")
        }
        assertFailsWith<IllegalArgumentException> {
            readingSessions.updateReadingSession("999", 2, 255, "bad")
        }

        assertEquals(1, collections.getAllCollections().size, "only default Favorites should exist")
        assertTrue(collectionBookmarks.getBookmarksForCollection(favorites.id).isEmpty())
        assertTrue(notes.getAllNotes().isEmpty())
        assertTrue(readingBookmarks.getReadingBookmarks(Mushaf.MADANI_1440).all.all { it.id.isEmpty() })
        assertTrue(readingSessions.getReadingSessions().isEmpty())
    }

    @Test
    fun `revisiting an already-synced item does not attach a create actionId and deleting unsynced clears it`() = runTest {
        val rb = readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255)
        val session = readingSessions.addReadingSession(2, 255)
        database.markSynced(ReadingBookmarksType(database.synced))
        database.markSynced(ReadingSessionsType(database.synced))

        // Already synced -> subsequent write is an UPDATE, not a CREATE.
        readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 256, UUID_1)
        readingSessions.addReadingSession(2, 255, UUID_2)
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, rb.id.toLong())?.pendingActionId)
        assertNull(syncStore.row(ReadingSessionsType.TYPE_NAME, session.id.toLong())?.pendingActionId)

        // Missing id fallback in updateReadingSession creates a new session and attaches actionId.
        val recreated = readingSessions.updateReadingSession("99999", 3, 18, UUID_3.uppercase())
        assertEquals(UUID_3, syncStore.row(ReadingSessionsType.TYPE_NAME, recreated.id.toLong())?.pendingActionId)

        // Deleting an unsynced note clears its pendingActionId row.
        val note = notes.addNote("Temporary note body", 2, 255, 2, 255, UUID_4)
        assertEquals(UUID_4, syncStore.row(NotesType.TYPE_NAME, note.id.toLong())?.pendingActionId)
        notes.deleteNote(note.id)
        assertNull(syncStore.row(NotesType.TYPE_NAME, note.id.toLong()))
    }

    @Test
    fun `clearing or changing an unsynced reading bookmark clears stale pendingActionId while no-op re-set preserves it`() = runTest {
        // 1) Set with UUID_1, then no-op re-set to the same location with null -> preserves UUID_1.
        val rb1 = readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, UUID_1)
        assertEquals(UUID_1, syncStore.row(ReadingBookmarksType.TYPE_NAME, rb1.id.toLong())?.pendingActionId)

        readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, actionId = null)
        assertEquals(UUID_1, syncStore.row(ReadingBookmarksType.TYPE_NAME, rb1.id.toLong())?.pendingActionId)

        // 2) Clear unsynced slot -> clears pendingActionId (row remains with location=null, no sync_item leak).
        readingBookmarks.clearReadingBookmark(ReadingBookmarkSlot.TEAL)
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, rb1.id.toLong()))

        // 3) Re-setting cleared slot with actionId = null does not inherit UUID_1.
        readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 3, 18, actionId = null)
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, rb1.id.toLong()))

        // 4) Overwriting an unsynced slot's location with actionId = null clears stale pendingActionId.
        val rb2 = readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 2, 255, UUID_2)
        assertEquals(UUID_2, syncStore.row(ReadingBookmarksType.TYPE_NAME, rb2.id.toLong())?.pendingActionId)
        readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 3, 18, actionId = null)
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, rb2.id.toLong()))

        // 5) Overwriting an unsynced slot with a new valid actionId replaces it cleanly.
        readingBookmarks.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 4, 1, UUID_3)
        assertEquals(UUID_3, syncStore.row(ReadingBookmarksType.TYPE_NAME, rb2.id.toLong())?.pendingActionId)
        readingBookmarks.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 10, Mushaf.MADANI_1440, UUID_4.uppercase())
        assertEquals(UUID_4, syncStore.row(ReadingBookmarksType.TYPE_NAME, rb2.id.toLong())?.pendingActionId)

        // 6) addReadingBookmark stores normalized actionId; deleteReadingBookmark clears it; re-adding with null stays null.
        val added = readingBookmarks.addReadingBookmark(
            ReadingBookmarkSlot.RED,
            "Memorization",
            ReadingBookmarkPlace.Ayah(2, 255),
            currentPlatformDateTime(),
            UUID_5.uppercase()
        )
        assertEquals(UUID_5, syncStore.row(ReadingBookmarksType.TYPE_NAME, added.id.toLong())?.pendingActionId)
        readingBookmarks.deleteReadingBookmark(ReadingBookmarkSlot.RED, currentPlatformDateTime())
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, added.id.toLong()))
        readingBookmarks.addReadingBookmark(
            ReadingBookmarkSlot.RED,
            "Fresh",
            ReadingBookmarkPlace.Ayah(3, 18),
            currentPlatformDateTime(),
            actionId = null
        )
        assertNull(syncStore.row(ReadingBookmarksType.TYPE_NAME, added.id.toLong()))
    }

    private companion object {
        const val UUID_1 = "550e8400-e29b-41d4-a716-446655440000"
        const val UUID_2 = "11111111-1111-4111-8111-111111111111"
        const val UUID_3 = "22222222-2222-4222-9222-222222222222"
        const val UUID_4 = "33333333-3333-4333-a333-333333333333"
        const val UUID_5 = "44444444-4444-4444-b444-444444444444"
    }
}
