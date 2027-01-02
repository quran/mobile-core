package com.quran.shared.persistence.repository.readingbookmark.repository

import app.cash.sqldelight.coroutines.asFlow
import com.quran.shared.di.AppScope
import com.quran.shared.mutations.ActionId
import com.quran.shared.persistence.ReadingBookmarkInUseException
import com.quran.shared.persistence.TextLengthField
import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.ReadingBookmark
import com.quran.shared.persistence.model.ReadingBookmarkPlace
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.persistence.model.ReadingBookmarks
import com.quran.shared.persistence.model.neverSavedReadingBookmark
import com.quran.shared.persistence.model.toReadingBookmarkSlot
import com.quran.shared.persistence.repository.readingbookmark.ReadingBookmarkStore
import com.quran.shared.persistence.repository.readingbookmark.location
import com.quran.shared.persistence.repository.readingbookmark.mapping.ReadingBookmarkPageMapper
import com.quran.shared.persistence.requireServerTextLength
import com.quran.shared.persistence.util.PlatformDateTime
import com.quran.shared.persistence.util.currentPlatformDateTime
import com.quran.shared.persistence.util.toEpochMillisecondsFromPlatform
import com.quran.shared.persistence.util.toPlatform
import com.quran.shared.syncv2.db.Reading_bookmark
import com.quran.shared.syncv2.db.SyncV2Database
import com.quran.shared.syncv2.types.ReadingLocation
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.native.HiddenFromObjC
import kotlin.time.Instant

@Inject
@SingleIn(AppScope::class)
@HiddenFromObjC
class ReadingBookmarksRepositoryImpl(
    private val database: SyncV2Database
) : ReadingBookmarksRepository {

    private val store = ReadingBookmarkStore(database)

    override suspend fun getReadingBookmarks(mushaf: Mushaf): ReadingBookmarks =
        withContext(Dispatchers.IO) { ReadingBookmarks(store.all().mapNotNull { it.toReadingBookmark(mushaf) }, mushaf) }

    override fun getReadingBookmarksFlow(mushaf: Mushaf): Flow<ReadingBookmarks> =
        database.readingBookmarksQueries.all().asFlow().map { getReadingBookmarks(mushaf) }

    override suspend fun setAyahReadingBookmark(slot: ReadingBookmarkSlot, sura: Int, ayah: Int): ReadingBookmark =
        setAyahReadingBookmark(slot, sura, ayah, currentPlatformDateTime(), actionId = null)

    override suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime
    ): ReadingBookmark = setAyahReadingBookmark(slot, sura, ayah, timestamp, actionId = null)

    override suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int,
        actionId: String?
    ): ReadingBookmark = setAyahReadingBookmark(slot, sura, ayah, currentPlatformDateTime(), actionId)

    override suspend fun setAyahReadingBookmark(
        slot: ReadingBookmarkSlot,
        sura: Int,
        ayah: Int,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingBookmark {
        val normalizedActionId = ActionId.requireValidOrNull(actionId)
        return write(mushaf = null) {
            store.setLocation(
                slot,
                ReadingLocation.ayah(sura, ayah),
                timestamp.toEpochMillisecondsFromPlatform(),
                normalizedActionId
            )
        }
    }

    override suspend fun setPageReadingBookmark(slot: ReadingBookmarkSlot, page: Int, mushaf: Mushaf): ReadingBookmark =
        setPageReadingBookmark(slot, page, mushaf, currentPlatformDateTime(), actionId = null)

    override suspend fun setPageReadingBookmark(
        slot: ReadingBookmarkSlot,
        page: Int,
        mushaf: Mushaf,
        timestamp: PlatformDateTime
    ): ReadingBookmark = setPageReadingBookmark(slot, page, mushaf, timestamp, actionId = null)

    override suspend fun setPageReadingBookmark(
        slot: ReadingBookmarkSlot,
        page: Int,
        mushaf: Mushaf,
        actionId: String?
    ): ReadingBookmark = setPageReadingBookmark(slot, page, mushaf, currentPlatformDateTime(), actionId)

    override suspend fun setPageReadingBookmark(
        slot: ReadingBookmarkSlot,
        page: Int,
        mushaf: Mushaf,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingBookmark {
        val normalizedActionId = ActionId.requireValidOrNull(actionId)
        val location = ReadingBookmarkPageMapper.serverLocation(page, mushaf)
        return write(mushaf) {
            store.setLocation(slot, location, timestamp.toEpochMillisecondsFromPlatform(), normalizedActionId)
        }
    }

    override suspend fun renameReadingBookmark(slot: ReadingBookmarkSlot, name: String?, mushaf: Mushaf): ReadingBookmark =
        renameReadingBookmark(slot, name, mushaf, currentPlatformDateTime())

    override suspend fun renameReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String?,
        mushaf: Mushaf,
        timestamp: PlatformDateTime
    ): ReadingBookmark = write(mushaf) { store.rename(slot, name, timestamp.toEpochMillisecondsFromPlatform()) }

    override suspend fun clearReadingBookmark(slot: ReadingBookmarkSlot): ReadingBookmark =
        clearReadingBookmark(slot, currentPlatformDateTime())

    override suspend fun clearReadingBookmark(slot: ReadingBookmarkSlot, timestamp: PlatformDateTime): ReadingBookmark =
        write(mushaf = null) { store.setLocation(slot, null, timestamp.toEpochMillisecondsFromPlatform()) }

    override suspend fun addReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String,
        place: ReadingBookmarkPlace?,
        timestamp: PlatformDateTime
    ): ReadingBookmark = addReadingBookmark(slot, name, place, timestamp, actionId = null)

    override suspend fun addReadingBookmark(
        slot: ReadingBookmarkSlot,
        name: String,
        place: ReadingBookmarkPlace?,
        timestamp: PlatformDateTime,
        actionId: String?
    ): ReadingBookmark {
        val normalizedActionId = ActionId.requireValidOrNull(actionId)
        requireServerTextLength(TextLengthField.READING_BOOKMARK_NAME, name)
        val location = when (place) {
            is ReadingBookmarkPlace.Ayah -> ReadingLocation.ayah(place.sura, place.ayah)
            is ReadingBookmarkPlace.Page -> ReadingBookmarkPageMapper.serverLocation(place.page, place.mushaf)
            null -> null
        }
        return write((place as? ReadingBookmarkPlace.Page)?.mushaf) {
            if (store.get(slot)?.isInUse == true) throw ReadingBookmarkInUseException(slot)
            store.add(slot, name, location, timestamp.toEpochMillisecondsFromPlatform(), normalizedActionId)
        }
    }

    override suspend fun deleteReadingBookmark(slot: ReadingBookmarkSlot, timestamp: PlatformDateTime): ReadingBookmark =
        withContext(Dispatchers.IO) {
            database.transactionWithResult { store.delete(slot, timestamp.toEpochMillisecondsFromPlatform()) }
                ?.toReadingBookmark(mushaf = null)
                ?: neverSavedReadingBookmark(slot)
        }

    /** Writes a slot and returns it read in [mushaf]; null for a write that can't leave a page (an ayah or a clear). */
    private suspend fun write(mushaf: Mushaf?, block: () -> Reading_bookmark): ReadingBookmark = withContext(Dispatchers.IO) {
        database.transactionWithResult { block() }.toReadingBookmark(mushaf) ?: error("Expected a reading bookmark slot 1 to 3.")
    }
}

/** A location no mushaf here shows (a surah or juz set on the web) isn't in use: the app offers its slot as empty. */
private val Reading_bookmark.isInUse: Boolean
    get() = name != null || Mushaf.entries.any { toReadingBookmark(it)?.place != null }

/**
 * A slot as the app shows it, page bookmarks as pages of [mushaf]. A location the app has no model for (a surah or juz
 * set on the web, or a page [ReadingBookmarkPageMapper.appPage] can't place) shows as a null place; the row keeps it.
 * Slots outside 1 to 3 are not shown. [mushaf] is null only for a row that can't hold a page.
 */
internal fun Reading_bookmark.toReadingBookmark(mushaf: Mushaf?): ReadingBookmark? {
    if (slot !in 1L..3L) return null
    val location = location()
    val place = when (location?.type) {
        "ayah" -> ReadingBookmarkPlace.Ayah(location.key, location.verse!!)
        "page" if mushaf != null -> ReadingBookmarkPageMapper.appPage(location, mushaf)?.let { ReadingBookmarkPlace.Page(it, mushaf) }
        else -> null
    }
    return ReadingBookmark(
        id = local_id.toString(),
        slot = slot.toInt().toReadingBookmarkSlot(),
        name = name,
        place = place,
        lastUpdated = Instant.fromEpochMilliseconds(updated_at).toPlatform()
    )
}
