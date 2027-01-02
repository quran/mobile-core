package com.quran.shared.pipeline.integration.scenarios

import com.quran.shared.persistence.model.AyahHighlightColor
import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.pipeline.integration.assertSucceeded
import com.quran.shared.pipeline.integration.server.ServerFaults
import com.quran.shared.pipeline.integration.syncScenario
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionIdScenariosTest {

    @Test
    fun `ACT-01 QuranDataService create facades propagate lowercase UUIDv4 x-action-id matching users-backend#2749`() = syncScenario {
        val phone = device("phone")
        val tablet = device("tablet")
        assertSucceeded(phone.login(ALICE))
        assertSucceeded(tablet.login(ALICE))

        val col = phone.data.addCollection("Study", UUID_1.uppercase())
        phone.data.addAyahBookmarkToCollection(col.id, 2, 255, UUID_2.uppercase())
        phone.data.addNote("Reflection on Ayat al-Kursi", 2, 255, 2, 255, UUID_3.uppercase())
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 2, 255, UUID_4.uppercase())
        phone.data.addReadingSession(2, 255, UUID_5.uppercase())

        val run = phone.syncNow()
        assertSucceeded(run)

        val posts = run.requests.filter { it.method == "POST" }
        assertTrue(posts.all { it.status == 200 }, "expected all POSTs to succeed: ${posts.map { it.status }}")
        assertTrue(posts.all { it.mutations.size == 1 }, "each actionId CREATE must be sent in its own single-mutation POST")
        assertEquals(setOf<String?>(UUID_1, UUID_2, UUID_3, UUID_4, UUID_5), posts.map { it.actionId }.toSet())
        // Backend Joi rejects unknown keys in mutation.data; actionId travels exclusively in x-action-id header.
        assertTrue(
            posts.all { post ->
                post.mutations.all { mutation ->
                    val data = mutation["data"] as? JsonObject
                    data == null || "actionId" !in data
                }
            }
        )
        assertEquals(UUID_3, server.state(ALICE).notes.single().actionId)

        // Second device pulls everything cleanly (GET omits actionId).
        assertSucceeded(tablet.syncNow())
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `ACT-02 pending actionId persists across network failure and full app restart`() = syncScenario {
        val phone = device("phone")
        assertSucceeded(phone.login(ALICE))

        phone.data.addNote("Offline note before crash", 2, 255, 2, 255, UUID_1.uppercase())

        // Fail every POST with 503 ServiceUnavailable (retryable outage, never holds the item)
        // so the run exhausts retries and the note stays unsynced on disk until restart.
        server.faults.failRequests(
            times = ServerFaults.ALWAYS,
            status = 503,
            code = "ServiceUnavailableError",
            message = "Service unavailable"
        ) { it.isPost }
        val failed = phone.syncNow()
        assertFalse(failed.succeeded)
        val failedPostActionIds = failed.requests.filter { it.method == "POST" }.map { it.actionId }
        assertTrue(failedPostActionIds.isNotEmpty() && failedPostActionIds.all { it == UUID_1 })

        // Server recovers before the app restarts (new AppGraph + SyncEngineV2 over same SQLite database).
        server.faults.clear()
        val restarted = phone.restart()!!
        assertSucceeded(restarted)

        val retryPosts = restarted.requests.filter { it.method == "POST" }
        assertEquals(listOf<String?>(UUID_1), retryPosts.map { it.actionId })
        assertEquals(UUID_1, server.state(ALICE).notes.single().actionId)
    }

    @Test
    fun `ACT-03 highlight replacement and mixed null plus actionId creates preserve per-action headers`() = syncScenario {
        val phone = device("phone")
        assertSucceeded(phone.login(ALICE))

        // Initial highlight without actionId.
        phone.data.setHighlight(2, 255, AyahHighlightColor.BLUE)
        assertSucceeded(phone.syncNow())

        // Replace highlight color WITH actionId (generates DELETE blue + CREATE yellow) alongside a null-actionId session.
        phone.data.setHighlight(2, 255, AyahHighlightColor.YELLOW, UUID_1)
        phone.data.addReadingSession(3, 18)

        val run = phone.syncNow()
        assertSucceeded(run)

        val posts = run.requests.filter { it.method == "POST" }
        val yellowPost = posts.single { it.actionId == UUID_1 }
        assertEquals(1, yellowPost.mutations.size)
        assertEquals("CREATE", yellowPost.mutations.single()["type"].toString().trim('"'))
        assertEquals("COLLECTION_BOOKMARK", yellowPost.mutations.single()["resource"].toString().trim('"'))

        val otherPosts = posts.filter { it !== yellowPost }
        assertTrue(otherPosts.all { it.actionId == null })
    }

    @Test
    fun `ACT-04 null actionId keeps multi-mutation batching and omits x-action-id header`() = syncScenario {
        val phone = device("phone")
        assertSucceeded(phone.login(ALICE))

        phone.data.addNote("Legacy note one", 2, 255, 2, 255)
        phone.data.addNote("Legacy note two", 2, 256, 2, 256)
        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 5, Mushaf.MADANI_1440)

        val run = phone.syncNow()
        assertSucceeded(run)

        val posts = run.requests.filter { it.method == "POST" }
        assertEquals(1, posts.size, "legacy calls without actionId remain batched in one POST")
        assertEquals(3, posts.single().mutations.size)
        assertNull(posts.single().actionId)
        assertTrue(server.state(ALICE).notes.all { it.actionId == null })
    }

    @Test
    fun `ACT-05 invalid actionId fails fast on QuranDataService without mutating local data`() = syncScenario {
        val phone = device("phone")
        assertSucceeded(phone.login(ALICE))

        val favorites = phone.data.collectionsWithBookmarks.first().single { it.collection.isDefault }.collection

        assertFailsWith<IllegalArgumentException> { phone.data.addNote("Valid body", 2, 255, 2, 255, "not-a-uuid") }
        assertFailsWith<IllegalArgumentException> { phone.data.addCollection("Valid Name", "550e8400-e29b-11d4-a716-446655440000") }
        assertFailsWith<IllegalArgumentException> { phone.data.replaceAyahBookmarkCollections(2, 255, listOf(favorites.id), "") }

        assertTrue(phone.data.notes.first().isEmpty())
        assertEquals(1, phone.data.collectionsWithBookmarks.first().size)
    }

    private companion object {
        const val ALICE = "alice"
        const val UUID_1 = "550e8400-e29b-41d4-a716-446655440000"
        const val UUID_2 = "11111111-1111-4111-8111-111111111111"
        const val UUID_3 = "22222222-2222-4222-9222-222222222222"
        const val UUID_4 = "33333333-3333-4333-a333-333333333333"
        const val UUID_5 = "44444444-4444-4444-b444-444444444444"
    }
}
