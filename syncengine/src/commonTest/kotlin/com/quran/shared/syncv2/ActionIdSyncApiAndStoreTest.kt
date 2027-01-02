package com.quran.shared.syncv2

import com.quran.shared.syncv2.types.NotesRepository
import com.quran.shared.syncv2.types.NotesType
import com.quran.shared.syncv2.types.NoteRange
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ActionIdSyncApiAndStoreTest {
    private val database = inMemoryDatabase()
    private val store = SyncStore(database)

    @Test
    fun `resolveRequestActionId emits normalized lowercase UUIDv4 only for single-mutation CREATE`() {
        assertEquals(
            UUID_1,
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), UUID_1))
            )
        )
        assertEquals(
            UUID_1,
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), "  ${UUID_1.uppercase()}  "))
            )
        )
        // Null and invalid values are omitted so backend actionIdMiddleware never returns 422.
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), null))
            )
        )
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), "not-a-uuid"))
            )
        )
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), "550e8400-e29b-11d4-a716-446655440000"))
            )
        )
        // Non-CREATE mutations omit x-action-id.
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("UPDATE", "NOTE", "n1", JsonObject(emptyMap()), UUID_1))
            )
        )
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(OutgoingMutation("DELETE", "NOTE", "n1", null, UUID_1))
            )
        )
        // Multi-mutation batches NEVER emit a request-level x-action-id header.
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(
                    OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), UUID_1),
                    OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), UUID_2)
                )
            )
        )
        assertNull(
            SyncApi.resolveRequestActionId(
                listOf(
                    OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), UUID_1),
                    OutgoingMutation("CREATE", "NOTE", null, JsonObject(emptyMap()), UUID_1)
                )
            )
        )
        assertNull(SyncApi.resolveRequestActionId(emptyList()))
    }

    @Test
    fun `SyncStore persists pendingActionId for unsynced items preserves across unhold and ignores synced rows`() {
        store.setPendingActionId("NOTE", 1L, " ${UUID_1.uppercase()} ")
        assertEquals(UUID_1, store.row("NOTE", 1L)?.pendingActionId)

        // Holding and unholding keeps pendingActionId intact.
        store.put(
            "NOTE",
            SyncRow(1L, null, null, heldReason = "BODY_LENGTH", heldState = stateOf(), heldUntil = null, pendingActionId = UUID_1)
        )
        store.put("NOTE", store.row("NOTE", 1L)!!.unheld())
        assertEquals(UUID_1, store.row("NOTE", 1L)?.pendingActionId)

        // Clearing removes the row completely when nothing else is stored.
        store.clearPendingActionId("NOTE", 1L)
        assertNull(store.row("NOTE", 1L))

        // Already-synced row ignores setPendingActionId.
        store.put("NOTE", SyncRow(2L, "remote-2", stateOf()))
        store.setPendingActionId("NOTE", 2L, UUID_2)
        assertNull(store.row("NOTE", 2L)?.pendingActionId)

        // Invalid actionId fails fast.
        assertFailsWith<IllegalArgumentException> {
            store.setPendingActionId("NOTE", 3L, "invalid-uuid")
        }
        assertNull(store.row("NOTE", 3L))
    }

    @Test
    fun `PushPlanner attaches pendingActionId on CREATE only and batchPlan isolates actionId CREATEs`() {
        val notesType = NotesType(database)
        val notesRepo = NotesRepository(database)
        val refs = StoreRefs(store)
        val planner = PushPlanner(store, listOf(notesType), refs)

        val id1 = notesRepo.addNote("First note body", listOf(NoteRange(2, 255, 2, 255)), 1_000L, UUID_1.uppercase())
        val id2 = notesRepo.addNote("Second note body", listOf(NoteRange(2, 256, 2, 256)), 2_000L, null)
        val id3 = notesRepo.addNote("Third note body", listOf(NoteRange(2, 257, 2, 257)), 3_000L, null)
        val id4 = notesRepo.addNote("Fourth note body", listOf(NoteRange(2, 258, 2, 258)), 4_000L, UUID_2)

        val plan = planner.plan()
        assertEquals(listOf(id1, id2, id3, id4), plan.map { it.localId })
        assertEquals(listOf(UUID_1, null, null, UUID_2), plan.map { it.mutation.actionId })

        val batches = Pusher.batchPlan(plan)
        assertEquals(3, batches.size)
        assertEquals(listOf(id1), batches[0].map { it.localId })
        assertEquals(listOf(id2, id3), batches[1].map { it.localId })
        assertEquals(listOf(id4), batches[2].map { it.localId })
    }

    private companion object {
        const val UUID_1 = "550e8400-e29b-41d4-a716-446655440000"
        const val UUID_2 = "11111111-1111-4111-8111-111111111111"
    }
}
