package com.quran.shared.persistence.repository.readingsession.repository

import com.quran.shared.mutations.ActionId
import com.quran.shared.persistence.model.ReadingSession
import com.quran.shared.persistence.util.PlatformDateTime
import com.rickclephas.kmp.nativecoroutines.NativeCoroutines
import kotlinx.coroutines.flow.Flow

interface ReadingSessionsRepository {
    /**
     * Fetch and returns all reading sessions.
     *
     * @return List<ReadingSession> the current list of reading sessions
     */
    @NativeCoroutines
    suspend fun getReadingSessions(): List<ReadingSession>

    /**
     * Add a reading session to the list. Mobile-sync keeps the active reading-session list
     * bounded to its supported recent-session count.
     *
     * @param sura the sura number of the session
     * @param ayah the ayah number of the session
     * @return the [ReadingSession]
     */
    @NativeCoroutines
    suspend fun addReadingSession(sura: Int, ayah: Int): ReadingSession

    @NativeCoroutines
    suspend fun addReadingSession(sura: Int, ayah: Int, timestamp: PlatformDateTime): ReadingSession

    /**
     * Add a reading session with an optional validated lowercase UUIDv4 [actionId] for sync
     * attribution when creating an unsynced session.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun addReadingSession(sura: Int, ayah: Int, actionId: String?): ReadingSession {
        ActionId.requireValidOrNull(actionId)
        return addReadingSession(sura, ayah)
    }

    @NativeCoroutines
    suspend fun addReadingSession(
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingSession {
        ActionId.requireValidOrNull(actionId)
        return addReadingSession(sura, ayah, timestamp)
    }

    /**
     * Update an existing active reading session by its mobile-sync ID. If another active
     * session already occupies the destination, the source is deleted and the destination
     * is updated instead.
     *
     * When [id] names no session (a sync, the recent-session prune, a delete or a reset
     * removed it, or it never existed), a visit is recorded at the verse as
     * [addReadingSession] does, so the reader's place is still kept.
     *
     * The returned session is authoritative: callers should keep its ID, which may be the
     * existing destination's ID, or a new ID (or that of the session already at the verse)
     * when the original session no longer exists.
     *
     * @param id the mobile-sync ID of the session to update
     * @param sura the new sura number of the session
     * @param ayah the new ayah number of the session
     * @return the updated [ReadingSession]
     */
    @NativeCoroutines
    suspend fun updateReadingSession(id: String, sura: Int, ayah: Int): ReadingSession

    @NativeCoroutines
    suspend fun updateReadingSession(
        id: String,
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime
    ): ReadingSession

    /**
     * Updates a reading session (or creates one if [id] is missing) with an optional validated
     * lowercase UUIDv4 [actionId] attached if an unsynced session is created.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    @NativeCoroutines
    suspend fun updateReadingSession(id: String, sura: Int, ayah: Int, actionId: String?): ReadingSession {
        ActionId.requireValidOrNull(actionId)
        return updateReadingSession(id, sura, ayah)
    }

    @NativeCoroutines
    suspend fun updateReadingSession(
        id: String,
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingSession {
        ActionId.requireValidOrNull(actionId)
        return updateReadingSession(id, sura, ayah, timestamp)
    }

    /**
     * Returns a flow of all reading sessions for observation.
     */
    @NativeCoroutines
    fun getReadingSessionsFlow(): Flow<List<ReadingSession>>

    /**
     * Delete a reading session from the list.
     *
     * @return `true` when an active reading session was deleted, or `false` when no matching active session existed.
     */
    @NativeCoroutines
    suspend fun deleteReadingSession(sura: Int, ayah: Int): Boolean
}
