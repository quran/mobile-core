package com.quran.shared.persistence.repository.readingbookmark

import com.quran.shared.mutations.ActionId
import com.quran.shared.mutations.trimLikeServer
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.persistence.model.toStorageValue
import com.quran.shared.syncv2.SyncStore
import com.quran.shared.syncv2.db.Reading_bookmark
import com.quran.shared.syncv2.db.SyncV2Database
import com.quran.shared.syncv2.types.ReadingBookmarksType
import com.quran.shared.syncv2.types.ReadingLocation

/**
 * The one write path for reading bookmarks: one row per slot, which a clear keeps (with its name and the server's
 * metadata). Names are stored trimmed like the server, an empty one as null. Callers run writes in a transaction.
 */
internal class ReadingBookmarkStore(private val database: SyncV2Database) {
    private val queries get() = database.readingBookmarksQueries
    private val syncStore = SyncStore(database)

    fun all(): List<Reading_bookmark> = queries.all().executeAsList()

    fun get(slot: ReadingBookmarkSlot): Reading_bookmark? = queries.bySlot(slot.storage).executeAsOneOrNull()

    fun setLocation(slot: ReadingBookmarkSlot, location: ReadingLocation?, at: Long, actionId: String? = null): Reading_bookmark {
        val normalizedActionId = ActionId.requireValidOrNull(actionId)
        val existing = get(slot)
        val previousLocation = existing?.location()
        val row = write(slot, at) { it.copy(location = location) }
        when {
            location == null -> syncStore.clearPendingActionId(ReadingBookmarksType.TYPE_NAME, row.local_id)
            normalizedActionId != null -> syncStore.setPendingActionId(ReadingBookmarksType.TYPE_NAME, row.local_id, normalizedActionId)
            existing != null && previousLocation != location ->
                syncStore.clearPendingActionId(ReadingBookmarksType.TYPE_NAME, row.local_id)
        }
        return row
    }

    fun rename(slot: ReadingBookmarkSlot, name: String?, at: Long): Reading_bookmark =
        write(slot, at) { it.copy(name = name?.trimLikeServer()?.ifEmpty { null }) }

    /** A null [location] keeps the stored one, as a rename does. */
    fun add(slot: ReadingBookmarkSlot, name: String, location: ReadingLocation?, at: Long, actionId: String? = null): Reading_bookmark {
        val normalizedActionId = ActionId.requireValidOrNull(actionId)
        val row = write(slot, at) { Fields(name.trimLikeServer(), location ?: it.location) }
        if (normalizedActionId != null) {
            syncStore.setPendingActionId(ReadingBookmarksType.TYPE_NAME, row.local_id, normalizedActionId)
        } else {
            syncStore.clearPendingActionId(ReadingBookmarksType.TYPE_NAME, row.local_id)
        }
        return row
    }

    /** Null, writing nothing, when the slot was never saved. */
    fun delete(slot: ReadingBookmarkSlot, at: Long): Reading_bookmark? =
        get(slot)?.let {
            val row = write(slot, at) { Fields(name = null, location = null) }
            syncStore.clearPendingActionId(ReadingBookmarksType.TYPE_NAME, row.local_id)
            row
        }

    /**
     * A write that leaves the slot's fields as they are (a rename to its own name, a set to its own location) is no
     * edit: it returns the row untouched, so `updated_at` stays and the sync engine's clock doesn't move.
     * `updated_at` is also the merge clock, so a newer edit of the same field from another device wins over a no-op
     * save: saving unchanged isn't a decision against an edit the user never saw.
     */
    private fun write(slot: ReadingBookmarkSlot, at: Long, change: (Fields) -> Fields): Reading_bookmark {
        val existing = get(slot)
        val current = existing?.fields()
        val next = change(current ?: Fields(name = null, location = null))
        if (existing != null && next == current) return existing
        val location = next.location
        if (existing == null) {
            queries.insert(
                slot.storage, next.name, location?.type, location?.key?.toLong(), location?.verse?.toLong(),
                location?.mushafId?.toLong(), null, at, at
            )
        } else {
            queries.update(
                slot.storage, next.name, location?.type, location?.key?.toLong(), location?.verse?.toLong(),
                location?.mushafId?.toLong(), existing.metadata, existing.created_at, at, existing.local_id
            )
        }
        return requireNotNull(get(slot)) { "Expected reading bookmark for slot=$slot after mutation." }
    }

    private data class Fields(val name: String?, val location: ReadingLocation?)

    private fun Reading_bookmark.fields() = Fields(name, location())

    private val ReadingBookmarkSlot.storage: Long get() = toStorageValue().toLong()
}

internal fun Reading_bookmark.location(): ReadingLocation? = location_type?.let { type ->
    ReadingLocation.fromStored(type, location_key!!.toInt(), location_verse?.toInt(), mushaf_id?.toInt())
}
