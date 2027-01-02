package com.quran.shared.persistence.repository.note.repository

import com.quran.shared.mutations.ActionId
import com.quran.shared.persistence.model.Note
import com.quran.shared.persistence.util.PlatformDateTime
import kotlinx.coroutines.flow.Flow

interface NotesRepository {
    /**
     * Fetch and returns all notes, except the ones archived on QuranReflect.
     */
    suspend fun getAllNotes(): List<Note>

    /**
     * Add a note locally.
     */
    suspend fun addNote(body: String, startSura: Int, startAyah: Int, endSura: Int, endAyah: Int): Note

    suspend fun addNote(
        body: String,
        startSura: Int,
        startAyah: Int,
        endSura: Int,
        endAyah: Int,
        timestamp: PlatformDateTime
    ): Note

    /**
     * Add a note locally with an optional validated lowercase UUIDv4 [actionId] for sync attribution.
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    suspend fun addNote(
        body: String,
        startSura: Int,
        startAyah: Int,
        endSura: Int,
        endAyah: Int,
        actionId: String?
    ): Note {
        ActionId.requireValidOrNull(actionId)
        return addNote(body, startSura, startAyah, endSura, endAyah)
    }

    /**
     * Add a note locally at [timestamp] with an optional validated lowercase UUIDv4 [actionId].
     *
     * @throws IllegalArgumentException when [actionId] is non-null and not a valid UUIDv4.
     */
    suspend fun addNote(
        body: String,
        startSura: Int,
        startAyah: Int,
        endSura: Int,
        endAyah: Int,
        timestamp: PlatformDateTime,
        actionId: String?
    ): Note {
        ActionId.requireValidOrNull(actionId)
        return addNote(body, startSura, startAyah, endSura, endAyah, timestamp)
    }

    /**
     * Updates a note's body by its mobile-sync ID. A note's verse ranges never change, as on the server.
     *
     * @throws IllegalArgumentException when [id] does not identify a note.
     */
    suspend fun updateNote(id: String, body: String): Note

    suspend fun updateNote(id: String, body: String, timestamp: PlatformDateTime): Note

    /**
     * Delete a note by its mobile-sync ID.
     *
     * @return `true` when an active note was deleted, or `false` when no matching active note existed.
     */
    suspend fun deleteNote(id: String): Boolean

    /**
     * Observe the notes list as a Flow.
     */
    fun getNotesFlow(): Flow<List<Note>>
}
