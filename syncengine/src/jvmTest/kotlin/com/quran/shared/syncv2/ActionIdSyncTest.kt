package com.quran.shared.syncv2

import com.quran.shared.mutations.ActionId
import com.quran.shared.syncv2.fake.FakeSyncServer
import com.quran.shared.syncv2.fake.HttpError
import com.quran.shared.syncv2.types.NoteRange
import com.quran.shared.syncv2.types.NotesType
import com.quran.shared.syncv2.types.ReadingLocation
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionIdSyncTest {
    private val server = FakeSyncServer()
    private val devices = mutableListOf<Device>()

    private fun device(): Device = Device(server).also { devices += it }

    @AfterTest
    fun tearDown() {
        devices.forEach(Device::close)
        server.close()
    }

    @Test
    fun `single CREATE normalizes uppercase UUIDv4 to x-action-id header, omits actionId from mutation data, and clears after settle`() {
        val d = device()
        val noteId = d.notes.addNote("Reflection on patience", listOf(NoteRange(2, 153, 2, 153)), 1_000L, UUID_1.uppercase())

        d.syncOk()

        assertEquals(listOf<String?>(UUID_1), server.postActionIds)
        val postedMutation = server.postBodies.single()["mutations"]!!.jsonArray.single().jsonObject
        val postedData = postedMutation["data"]!!.jsonObject
        assertFalse("actionId" in postedData, "mutation.data must not contain actionId (backend Joi rejects unknown keys)")
        assertEquals(UUID_1, server.account(Device.ACCOUNT).notes.values.single().actionId)
        assertNull(d.engine.store.row(NotesType.TYPE_NAME, noteId)?.pendingActionId)

        // Subsequent UPDATE must not send any x-action-id header.
        d.notes.updateNote(noteId, "Edited reflection on patience", 2_000L)
        d.syncOk()
        assertEquals(listOf(UUID_1, null), server.postActionIds)
    }

    @Test
    fun `null actionId preserves existing multi-mutation batching and omits x-action-id header`() {
        val d = device()
        d.notes.addNote("First note body", listOf(NoteRange(2, 255, 2, 255)), 1_000L)
        d.notes.addNote("Second note body", listOf(NoteRange(2, 256, 2, 256)), 2_000L)
        d.sessions.addSession(2, 255, 3_000L)

        d.syncOk()

        assertEquals(1, server.postBodies.size, "mutations without actionId batch into a single POST")
        assertEquals(3, server.postBodies.single()["mutations"]!!.jsonArray.size)
        assertEquals(listOf<String?>(null), server.postActionIds)
        assertTrue(server.account(Device.ACCOUNT).notes.values.all { it.actionId == null })
    }

    @Test
    fun `multiple queued creates with distinct actionIds isolate each into its own single-mutation POST`() {
        val d = device()
        d.notes.addNote("First note with actionId", listOf(NoteRange(2, 255, 2, 255)), 1_000L, UUID_1)
        d.notes.addNote("Second note with actionId", listOf(NoteRange(2, 256, 2, 256)), 2_000L, UUID_2)
        d.sessions.addSession(3, 18, 3_000L)
        d.sessions.addSession(3, 19, 4_000L)

        d.syncOk()

        // The two null-actionId reading sessions batch together (no header); each actionId note gets its own POST.
        assertEquals(3, server.postBodies.size)
        assertEquals(listOf(null, UUID_1, UUID_2), server.postActionIds)
        assertEquals(2, server.postBodies[0]["mutations"]!!.jsonArray.size)
        assertEquals(1, server.postBodies[1]["mutations"]!!.jsonArray.size)
        assertEquals(1, server.postBodies[2]["mutations"]!!.jsonArray.size)

        val persistedByBody = server.account(Device.ACCOUNT).notes.values.associate { it.body to it.actionId }
        assertEquals(UUID_1, persistedByBody["First note with actionId"])
        assertEquals(UUID_2, persistedByBody["Second note with actionId"])
    }

    @Test
    fun `actionId propagates across all five synced resource types without Joi 422`() {
        val d = device()
        val col = d.collections.addCollection("Study", 1_000L, UUID_1)
        d.collections.addAyah(col.localId, 2, 255, 2_000L, UUID_2)
        d.notes.addNote("A valid synced note", listOf(NoteRange(2, 255, 2, 255)), 3_000L, UUID_3)
        d.readingBookmarks.set(1, ReadingLocation.ayah(2, 255), 4_000L, UUID_4)
        d.sessions.addSession(2, 255, 5_000L, UUID_5)

        d.syncOk()

        assertTrue(server.postStatuses.all { it == 200 }, "every POST must pass Joi + actionIdMiddleware: ${server.postStatuses}")
        assertEquals(setOf<String?>(UUID_1, UUID_2, UUID_3, UUID_4, UUID_5), server.postActionIds.toSet())
        assertTrue(
            server.postBodies.all { body ->
                body["mutations"]!!.jsonArray.all { mutation ->
                    val data = mutation.jsonObject["data"] as? JsonObject
                    data == null || "actionId" !in data
                }
            }
        )
    }

    @Test
    fun `actionId survives 409 OutOfSyncError restart, 500 failure retry, and network drop retry`() {
        val d = device()
        val remote = Remote(server)

        // 1) 409 OutOfSyncError: remote writes during POST -> engine fetches and retries with the SAME actionId.
        d.notes.addNote("Out of sync note", listOf(NoteRange(2, 255, 2, 255)), 1_000L, UUID_1)
        server.duringNextPost = { remote.createSession(1, 1, 500L) }
        d.syncOk()
        assertEquals(listOf(409, 200), server.postStatuses)
        assertEquals(listOf<String?>(UUID_1, UUID_1), server.postActionIds)

        // 2) 500 ServerError: fails first sync, then succeeds on retry with the SAME actionId.
        d.notes.addNote("Server error note", listOf(NoteRange(2, 256, 2, 256)), 2_000L, UUID_2)
        var failOnce = true
        server.rejectMutation = {
            if (failOnce) {
                failOnce = false
                HttpError(500, "ServerError", "Temporary outage")
            } else null
        }
        d.syncOk()
        val note2Posts = server.postActionIds.drop(2)
        assertTrue(note2Posts.size >= 2 && note2Posts.all { it == UUID_2 }, "expected repeated UUID_2, got $note2Posts")

        // 3) Dropped connection before server applies -> next sync retries with the SAME actionId.
        val postsBeforeDrop = server.postActionIds.size
        d.notes.addNote("Dropped post note", listOf(NoteRange(2, 257, 2, 257)), 3_000L, UUID_3)
        server.dropNextPost = true
        val failed = d.sync()
        assertTrue(failed is SyncResult.Failed)
        d.syncOk()
        assertEquals(listOf<String?>(UUID_3, UUID_3), server.postActionIds.drop(postsBeforeDrop))
        assertEquals(
            setOf<String?>(UUID_1, UUID_2, UUID_3),
            server.account(Device.ACCOUNT).notes.values.map { it.actionId }.toSet()
        )
    }

    @Test
    fun `actionId survives local validation hold until user edits and retries`() {
        val d = device()
        val noteId = d.notes.addNote("short", listOf(NoteRange(2, 255, 2, 255)), 1_000L, UUID_1)

        val first = d.syncOk()
        assertEquals(1, first.held.size)
        assertEquals(0, server.postBodies.size)
        assertEquals(UUID_1, d.engine.store.row(NotesType.TYPE_NAME, noteId)?.pendingActionId)

        d.notes.updateNote(noteId, "Long enough valid note", 2_000L)
        d.syncOk()

        assertEquals(listOf<String?>(UUID_1), server.postActionIds)
        assertEquals(UUID_1, server.account(Device.ACCOUNT).notes.values.single().actionId)
        assertNull(d.engine.store.row(NotesType.TYPE_NAME, noteId)?.pendingActionId)
    }

    @Test
    fun `lost POST response settles via OutboxResolver and clears pendingActionId without duplicate push`() {
        val d = device()
        val noteId = d.notes.addNote("Lost response note", listOf(NoteRange(2, 255, 2, 255)), 1_000L, UUID_1)
        server.loseNextPostResponse = true

        val first = d.sync()
        assertTrue(first is SyncResult.Failed)
        assertEquals(listOf<String?>(UUID_1), server.postActionIds)
        assertEquals(UUID_1, server.account(Device.ACCOUNT).notes.values.single().actionId)

        d.syncOk()
        assertEquals(1, server.postBodies.size, "resolved from outbox without re-posting")
        assertNull(d.engine.store.row(NotesType.TYPE_NAME, noteId)?.pendingActionId)
    }

    @Test
    fun `clearing or replacing an unsynced reading bookmark before sync does not leak stale x-action-id`() {
        val d = device()
        // Slot 1: set with UUID_1 then cleared before sync -> must not send UUID_1.
        d.readingBookmarks.set(1, ReadingLocation.ayah(2, 255), 1_000L, UUID_1)
        d.readingBookmarks.clear(1, 2_000L)

        // Slot 2: set with UUID_2 then moved to a different location with actionId = null -> must not inherit UUID_2.
        d.readingBookmarks.set(2, ReadingLocation.ayah(2, 255), 1_000L, UUID_2)
        d.readingBookmarks.set(2, ReadingLocation.ayah(3, 18), 2_000L, actionId = null)

        // Slot 3: set with UUID_3 then re-set to the exact same location with actionId = null -> preserves UUID_3.
        d.readingBookmarks.set(3, ReadingLocation.ayah(1, 1), 1_000L, UUID_3)
        d.readingBookmarks.set(3, ReadingLocation.ayah(1, 1), 2_000L, actionId = null)

        d.syncOk()

        // Slots 1 & 2 have null actionId (batch together without header); slot 3 sends UUID_3 in its own POST.
        assertEquals(2, server.postBodies.size)
        assertEquals(listOf<String?>(null, UUID_3), server.postActionIds)
        assertEquals(2, server.postBodies[0]["mutations"]!!.jsonArray.size)
        assertEquals(1, server.postBodies[1]["mutations"]!!.jsonArray.size)
    }

    @Test
    fun `first-sync reading bookmark clash relocation to spare slot preserves pendingActionId`() {
        val remote = Remote(server)
        remote.setReadingBookmark(1, 3, 18, 500L)

        val d = device()
        // Signed-out device sets slot 1 with UUID_1 before first pull; slot 1 clashes with remote -> moves to spare slot 2.
        d.readingBookmarks.set(1, ReadingLocation.ayah(2, 255), 1_000L, UUID_1)

        d.syncOk()

        assertEquals(listOf<String?>(UUID_1), server.postActionIds)
        val postedMutation = server.postBodies.single()["mutations"]!!.jsonArray.single().jsonObject
        assertEquals("CREATE", postedMutation["type"]!!.toString().trim('"'))
        assertEquals("READING_BOOKMARK", postedMutation["resource"]!!.toString().trim('"'))
        assertEquals(2, postedMutation["data"]!!.jsonObject["slot"]!!.toString().toInt())
    }

    @Test
    fun `direct SyncApi post omits x-action-id on multi-mutation batches, invalid actionIds, and overrides stale auth header`() = runBlocking {
        val http = HttpClient(OkHttp)
        try {
            val api = SyncApi(http, server.url) {
                mapOf(
                    "Authorization" to "Bearer ${Device.ACCOUNT}",
                    // Stale/conflicting header from auth provider must be stripped/replaced cleanly.
                    ActionId.HEADER_NAME to "not-a-uuid"
                )
            }
            val head0 = api.get(0).head

            // 1) Multi-mutation batch with actionIds -> x-action-id header OMITTED (server accepts 200).
            val notePayload1 = buildJsonObject {
                put("body", "First direct note")
                put("ranges", JsonArray(listOf(JsonPrimitive("2:255-2:255"))))
            }
            val notePayload2 = buildJsonObject {
                put("body", "Second direct note")
                put("ranges", JsonArray(listOf(JsonPrimitive("2:256-2:256"))))
            }
            val res1 = api.post(
                head0,
                listOf(
                    OutgoingMutation("CREATE", "NOTE", null, notePayload1, UUID_1),
                    OutgoingMutation("CREATE", "NOTE", null, notePayload2, UUID_2)
                )
            )
            assertEquals(null, server.postActionIds.last())
            assertTrue(server.account(Device.ACCOUNT).notes.values.all { it.actionId == null })

            // 2) Single-mutation batch with malformed actionId -> x-action-id header OMITTED (never 422s).
            val notePayload3 = buildJsonObject {
                put("body", "Malformed actionId note")
                put("ranges", JsonArray(listOf(JsonPrimitive("2:257-2:257"))))
            }
            val res2 = api.post(
                res1.head,
                listOf(OutgoingMutation("CREATE", "NOTE", null, notePayload3, "not-a-valid-uuid"))
            )
            assertEquals(null, server.postActionIds.last())

            // 3) Single-mutation batch with valid uppercase UUIDv4 -> normalized lowercase header attached.
            val notePayload4 = buildJsonObject {
                put("body", "Valid single actionId note")
                put("ranges", JsonArray(listOf(JsonPrimitive("2:258-2:258"))))
            }
            api.post(
                res2.head,
                listOf(OutgoingMutation("CREATE", "NOTE", null, notePayload4, UUID_3.uppercase()))
            )
            assertEquals(UUID_3, server.postActionIds.last())
            assertEquals(
                UUID_3,
                server.account(Device.ACCOUNT).notes.values.single { it.body == "Valid single actionId note" }.actionId
            )
        } finally {
            http.close()
        }
    }

    private companion object {
        const val UUID_1 = "550e8400-e29b-41d4-a716-446655440000"
        const val UUID_2 = "11111111-1111-4111-8111-111111111111"
        const val UUID_3 = "22222222-2222-4222-9222-222222222222"
        const val UUID_4 = "33333333-3333-4333-a333-333333333333"
        const val UUID_5 = "44444444-4444-4444-b444-444444444444"
    }
}
