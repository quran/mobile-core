package com.quran.shared.persistence.model

import com.quran.shared.persistence.at
import com.quran.shared.persistence.model.ReadingBookmarkSlot.ORANGE
import com.quran.shared.persistence.model.ReadingBookmarkSlot.RED
import com.quran.shared.persistence.model.ReadingBookmarkSlot.TEAL
import com.quran.shared.persistence.util.distantPastPlatformDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingBookmarksTest {
    // region Which show

    @Test
    fun `nothing saved shows an empty Teal and every color is free`() {
        val bookmarks = bookmarks()

        assertEquals(listOf(TEAL, RED, ORANGE).map { neverSaved(it) }, bookmarks.all)
        assertEquals(listOf(neverSaved(TEAL)), bookmarks.enabled)
        assertEquals(listOf(TEAL, RED, ORANGE), bookmarks.slotsToAdd)
    }

    @Test
    fun `a bookmark shows with a name or a place`() {
        val named = empty(RED, name = "Khatmah")
        val namedAndPlaced = page(RED, 5, name = "Khatmah")
        val placed = ayah(RED, 2, 255)

        listOf(named, namedAndPlaced, placed).forEach { assertEquals(listOf(it), bookmarks(it).enabled) }
        listOf(empty(RED), empty(RED, name = " ")).forEach { assertEquals(listOf(neverSaved(TEAL)), bookmarks(it).enabled, "$it") }
    }

    @Test
    fun `every combination shows the used ones in order and offers the others`() {
        val order = listOf(TEAL, RED, ORANGE)
        for (mask in 0 until 8) {
            val used = order.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
            // In storage order, as the database returns them.
            val stored = ReadingBookmarkSlot.entries.map { if (it in used) page(it, 10) else empty(it) }

            val bookmarks = ReadingBookmarks(stored, Mushaf.MADANI_1440)

            assertEquals(order, bookmarks.all.map { it.slot })
            assertEquals(used.ifEmpty { listOf(TEAL) }, bookmarks.enabled.map { it.slot })
            assertEquals(order - used.toSet(), bookmarks.slotsToAdd)
        }
    }

    @Test
    fun `replacing a bookmark updates what shows and what can be added`() {
        val added = bookmarks(page(TEAL, 10)).replacing(empty(RED, name = "Review"))
        val cleared = added.replacing(empty(TEAL))

        assertEquals(listOf(TEAL, RED), added.enabled.map { it.slot })
        assertEquals(listOf(ORANGE), added.slotsToAdd)
        assertEquals(listOf(RED), cleared.enabled.map { it.slot })
        assertEquals(listOf(TEAL, ORANGE), cleared.slotsToAdd)
    }

    // endregion

    // region Suggested

    @Test
    fun `one already here comes first and the last used before the newest`() {
        val bookmarks = bookmarks(page(TEAL, 42), page(RED, 42, 10), page(ORANGE, 300, 20))

        assertEquals(TEAL, bookmarks.suggestedOn(42, using(TEAL)))
        assertEquals(RED, bookmarks.suggestedOn(42, using(ORANGE)))
        assertEquals(RED, bookmarks.suggested(listOf(41, 42), using(ORANGE)).slot, "either page on screen")
    }

    @Test
    fun `an ayah bookmark is here only on its ayah and a page bookmark only on its page`() {
        val ayah = bookmarks(page(TEAL, 300, 10), ayah(RED, 2, 255))
        val page = bookmarks(page(TEAL, 300, 10), page(RED, 42))

        assertEquals(RED, ayah.suggestedOn(2 to 255, using(TEAL)))
        assertEquals(TEAL, ayah.suggestedOn(42, using(TEAL)))
        assertEquals(TEAL, page.suggestedOn(2 to 255, using(TEAL)))
    }

    @Test
    fun `the last used stays on offer once cleared or when it was never saved`() {
        val cleared = empty(TEAL, time = 20)

        assertEquals(cleared, bookmarks(cleared, page(RED, 99)).suggested(listOf(100), using(TEAL, openedOn = 100)))
        assertEquals(neverSaved(ORANGE), bookmarks(page(RED, 99)).suggested(listOf(100), using(ORANGE, openedOn = 100)))
    }

    @Test
    fun `the one just added comes before a nearby one until it has a place`() {
        val teal = page(TEAL, 95)
        val session = openedOn(100).added(RED)

        assertEquals(RED, bookmarks(teal, empty(RED, name = "Review")).suggestedOn(100, session))
        assertEquals(TEAL, bookmarks(teal, empty(RED, name = "Review")).suggestedOn(100, session.used(TEAL)))
        assertEquals(TEAL, bookmarks(teal, page(RED, 300, 10, name = "Review")).suggestedOn(100, session), "placed elsewhere")
        assertEquals(TEAL, bookmarks(teal, empty(RED)).suggestedOn(100, session), "deleted elsewhere")
    }

    @Test
    fun `with nothing nearby the most recently changed one with a place is offered`() {
        val bookmarks = bookmarks(page(TEAL, 200), page(RED, 201, 10), empty(ORANGE, name = "Review", time = 20))

        assertEquals(RED, bookmarks.suggestedOn(100, openedOn(100)))
        assertEquals(RED, bookmarks.suggestedOn(205, ReadingBookmarkSession()), "no guess before the Quran opens")
        assertEquals(
            TEAL,
            bookmarks(page(ORANGE, 200), page(RED, 200), page(TEAL, 200)).suggestedOn(100, openedOn(100)),
            "equal times: the first in order"
        )
    }

    @Test
    fun `with no place anywhere the first one that shows is offered`() {
        assertEquals(TEAL, bookmarks().suggestedOn(100, openedOn(100)))
        assertEquals(ORANGE, bookmarks(empty(TEAL, time = 10), empty(ORANGE, name = "Review")).suggestedOn(2 to 255, openedOn(42)))
    }

    // endregion

    // region The guess, from quran_android's ReadingBookmarkSelectorTest

    @Test
    fun `reading past another bookmark keeps the guess from where the Quran opened`() {
        val bookmarks = bookmarks(page(TEAL, 45), page(RED, 90, 10))

        assertEquals(listOf(TEAL, RED, TEAL), listOf(50, 90, 91).map { bookmarks.suggestedOn(it, openedOn(50)) })
    }

    @Test
    fun `the guess follows changes until a bookmark is used`() {
        val synced = bookmarks(page(TEAL, 45), page(RED, 300)).replacing(page(ORANGE, 49, 10))

        assertEquals(ORANGE, synced.suggestedOn(60, openedOn(50)))
        assertEquals(TEAL, synced.suggestedOn(60, openedOn(50).used(TEAL)))
    }

    @Test
    fun `the closest one behind is guessed only when it's a clear choice`() {
        // Pages back to the closest one, and to the next (null: none), and whether the closest is guessed.
        listOf(
            Triple(25, null, true),
            Triple(26, null, false),
            Triple(25, 27, false),
            Triple(25, 28, true),
            Triple(26, 51, false),
            Triple(26, 52, true),
            Triple(40, 80, true),
            Triple(41, 82, false)
        ).forEach { (closest, next, isGuessed) ->
            // The newest, offered without a guess. With no next one it's a page ahead, which doesn't count.
            val newest = page(RED, if (next == null) 101 else 100 - next, 10)

            val suggested = bookmarks(page(TEAL, 100 - closest), newest).guessedFrom(100)

            assertEquals(if (isGuessed) TEAL else RED, suggested, "$closest and $next behind")
        }
    }

    @Test
    fun `one on the ayah or the page the Quran opened at is guessed before one behind`() {
        val ayah = ayah(RED, 2, 255)
        val samePage = page(TEAL, 42, 10)
        val newest = page(ORANGE, 41, 20)

        assertEquals(RED, bookmarks(ayah, samePage, newest).guessedFrom(2 to 255), "the ayah itself")
        assertEquals(TEAL, bookmarks(ayah, samePage, newest).guessedFrom(42), "the newest on the page")
        assertEquals(RED, bookmarks(ayah, newest).guessedFrom(42), "an ayah on the page")
    }

    @Test
    fun `an ayah bookmark counts by its page in the mushaf's own numbering`() {
        val stored = listOf(ayah(TEAL, 2, 255), ayah(RED, 114, 1, 10))
        val madani = ReadingBookmarks(stored, Mushaf.MADANI_1440)
        // 2:255 is on app page 43: apps count the cover.
        val indoPak = ReadingBookmarks(stored, Mushaf.INDOPAK_15_LINES)

        assertEquals(listOf(TEAL, RED), listOf(67, 68).map { madani.guessedFrom(it) })
        assertEquals(listOf(TEAL, RED), listOf(68, 69).map { indoPak.guessedFrom(it, Mushaf.INDOPAK_15_LINES) })
        assertEquals(TEAL, madani.guessedFrom(2 to 282), "a few pages behind this ayah")
    }

    @Test
    fun `a riwayah guesses from page bookmarks only and by page only when it opens at one`() {
        listOf(Mushaf.WARSH, Mushaf.QALOUN).forEach { mushaf ->
            val pages = ReadingBookmarks(listOf(page(TEAL, 42, mushaf = mushaf), ayah(RED, 2, 255, 10)), mushaf)

            assertEquals(TEAL, pages.guessedFrom(45, mushaf), "$mushaf")
            assertEquals(RED, pages.guessedFrom(2 to 257), "$mushaf: the newest, not the nearby page")
        }
    }

    @Test
    fun `there is no guess from an ayah that doesn't exist or a page of another mushaf`() {
        val bookmarks = bookmarks(ayah(TEAL, 2, 999), page(ORANGE, 49), page(RED, 300, 10))

        assertEquals(RED, bookmarks.guessedFrom(115 to 1))
        assertEquals(RED, bookmarks.guessedFrom(50, Mushaf.INDOPAK_15_LINES))
        assertEquals(ORANGE, bookmarks.guessedFrom(50), "skips the bookmark on an ayah that doesn't exist")
    }

    // endregion

    private fun ReadingBookmarks.suggestedOn(page: Int, session: ReadingBookmarkSession) = suggested(listOf(page), session).slot

    private fun ReadingBookmarks.suggestedOn(ayah: Pair<Int, Int>, session: ReadingBookmarkSession) =
        suggested(ReadingBookmarkPlace.Ayah(ayah.first, ayah.second), session).slot

    /** Asked on a page with no bookmark, so only the guess and what comes after it count. */
    private fun ReadingBookmarks.guessedFrom(page: Int, mushaf: Mushaf = Mushaf.MADANI_1440) =
        suggested(listOf(600), openedOn(page, mushaf)).slot

    private fun ReadingBookmarks.guessedFrom(ayah: Pair<Int, Int>) =
        suggested(listOf(600), ReadingBookmarkSession(ReadingBookmarkPlace.Ayah(ayah.first, ayah.second))).slot

    private fun openedOn(page: Int, mushaf: Mushaf = Mushaf.MADANI_1440) =
        ReadingBookmarkSession(ReadingBookmarkPlace.Page(page, mushaf))

    private fun using(slot: ReadingBookmarkSlot, openedOn: Int = 1) = openedOn(openedOn).used(slot)

    private fun bookmarks(vararg bookmarks: ReadingBookmark) = ReadingBookmarks(bookmarks.toList(), Mushaf.MADANI_1440)

    private fun page(slot: ReadingBookmarkSlot, page: Int, time: Long = 1, name: String? = null, mushaf: Mushaf = Mushaf.MADANI_1440) =
        ReadingBookmark("$slot", slot, name, ReadingBookmarkPlace.Page(page, mushaf), at(time))

    private fun ayah(slot: ReadingBookmarkSlot, sura: Int, ayah: Int, time: Long = 1) =
        ReadingBookmark("$slot", slot, name = null, ReadingBookmarkPlace.Ayah(sura, ayah), at(time))

    private fun empty(slot: ReadingBookmarkSlot, name: String? = null, time: Long = 1) =
        ReadingBookmark("$slot", slot, name, place = null, at(time))

    private fun neverSaved(slot: ReadingBookmarkSlot) =
        ReadingBookmark("", slot, name = null, place = null, distantPastPlatformDateTime())
}
