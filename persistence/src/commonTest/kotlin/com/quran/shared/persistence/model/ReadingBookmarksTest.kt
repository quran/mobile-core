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
        val before = bookmarks(page(TEAL, 10))

        val added = before.replacing(empty(RED, name = "Review"))
        val cleared = added.replacing(empty(TEAL))

        assertEquals(listOf(TEAL, RED), added.enabled.map { it.slot })
        assertEquals(listOf(ORANGE), added.slotsToAdd)
        assertEquals(listOf(RED), cleared.enabled.map { it.slot })
        assertEquals(listOf(TEAL, ORANGE), cleared.slotsToAdd)
        assertEquals(bookmarks(page(TEAL, 10)), before, "the original is unchanged")
    }

    // endregion

    // region Suggested

    @Test
    fun `one already here comes before the last one used`() {
        val bookmarks = bookmarks(page(TEAL, 95, 10), page(RED, 100), ayah(ORANGE, 2, 255))

        assertEquals(RED, bookmarks.suggestedOn(100, lastUsed = TEAL))
        assertEquals(ORANGE, bookmarks.suggestedOn(2 to 255, lastUsed = TEAL))
        assertEquals(TEAL, bookmarks.suggestedOn(101, lastUsed = TEAL))
    }

    @Test
    fun `of several here the last one used comes first and then the newest`() {
        val bookmarks = bookmarks(page(TEAL, 42), page(RED, 42, 10), page(ORANGE, 300, 20))

        assertEquals(TEAL, bookmarks.suggestedOn(42, lastUsed = TEAL))
        assertEquals(RED, bookmarks.suggestedOn(42, lastUsed = ORANGE))
        assertEquals(RED, bookmarks.suggestedOn(42))
    }

    @Test
    fun `either page on screen counts as here and the guess is measured from the first`() {
        val bookmarks = bookmarks(page(TEAL, 78), page(RED, 104), page(ORANGE, 500, 10))

        assertEquals(RED, bookmarks.suggested(listOf(103, 104), lastUsed = TEAL).slot)
        assertEquals(TEAL, bookmarks.suggested(listOf(103, 102), lastUsed = null).slot, "25 pages behind 103")
        assertEquals(RED, bookmarks(page(TEAL, 40), ayah(RED, 2, 255)).suggested(listOf(41, 42), lastUsed = null).slot, "2:255 is on page 42")
        assertEquals(ORANGE, bookmarks.suggested(emptyList(), lastUsed = null).slot)
    }

    @Test
    fun `an ayah bookmark isn't on its page`() {
        val bookmarks = bookmarks(page(TEAL, 300, 10), ayah(RED, 2, 255))

        assertEquals(TEAL, bookmarks.suggestedOn(42, lastUsed = TEAL))
        assertEquals(RED, bookmarks.suggestedOn(42), "but the guess finds it")
    }

    @Test
    fun `a page bookmark isn't on the ayahs of its page`() {
        val bookmarks = bookmarks(page(TEAL, 42, 10), page(RED, 300))

        assertEquals(RED, bookmarks.suggestedOn(2 to 255, lastUsed = RED))
        assertEquals(TEAL, bookmarks.suggestedOn(2 to 255), "but the guess finds it")
    }

    @Test
    fun `the last one used stays on offer once cleared, or when it was never saved`() {
        val cleared = empty(TEAL, time = 20)

        assertEquals(cleared, bookmarks(cleared, page(RED, 99)).suggested(listOf(100), lastUsed = TEAL))
        assertEquals(neverSaved(ORANGE), bookmarks(page(RED, 99)).suggested(listOf(100), lastUsed = ORANGE))
    }

    @Test
    fun `with nothing nearby the most recently changed one with a place is offered`() {
        val bookmarks = bookmarks(page(TEAL, 200), page(RED, 201, 10), empty(ORANGE, name = "Review", time = 20))

        assertEquals(RED, bookmarks.suggestedOn(100))
    }

    @Test
    fun `equal times are settled by the order`() {
        assertEquals(TEAL, bookmarks(page(ORANGE, 200), page(RED, 200), page(TEAL, 200)).suggestedOn(100))
        assertEquals(RED, bookmarks(page(ORANGE, 200), page(RED, 200)).suggestedOn(200))
    }

    @Test
    fun `with no place anywhere the first one that shows is offered`() {
        assertEquals(TEAL, bookmarks().suggestedOn(100))
        assertEquals(ORANGE, bookmarks(empty(TEAL, time = 10), empty(ORANGE, name = "Review")).suggestedOn(2 to 255))
    }

    // endregion

    // region The nearby guess, from quran_android's ReadingBookmarkSelectorTest

    @Test
    fun `a lone bookmark behind wins only within twenty five pages`() {
        val bookmarks = bookmarks(page(TEAL, 75), page(RED, 200, 10))

        assertEquals(TEAL, bookmarks.suggestedOn(100))
        assertEquals(RED, bookmarks.suggestedOn(101))
    }

    @Test
    fun `the closest one behind needs a lead of three pages`() {
        for (gap in 0..3) {
            val bookmarks = bookmarks(page(TEAL, 90), page(RED, 90 - gap, 10), page(ORANGE, 101, 5))
            assertEquals(if (gap == 3) TEAL else RED, bookmarks.suggestedOn(100), "gap $gap")
        }
        assertEquals(RED, bookmarks(page(TEAL, 75), page(RED, 74, 10)).suggestedOn(100), "a next one past 25 pages counts")
    }

    @Test
    fun `from twenty six pages the next one must be at least twice as far`() {
        assertEquals(TEAL, bookmarks(page(TEAL, 74), page(RED, 48, 10)).suggestedOn(100))
        assertEquals(RED, bookmarks(page(TEAL, 74), page(RED, 49, 10), page(ORANGE, 1)).suggestedOn(100))
    }

    @Test
    fun `a clear lead wins at forty pages but not forty one`() {
        val bookmarks = bookmarks(page(TEAL, 60), page(RED, 10, 10))

        assertEquals(TEAL, bookmarks.suggestedOn(100))
        assertEquals(RED, bookmarks.suggestedOn(101))
    }

    @Test
    fun `an ayah bookmark counts by its page in the mushaf's own numbering`() {
        val stored = listOf(ayah(TEAL, 2, 255), ayah(RED, 114, 1, 10))
        val madani = ReadingBookmarks(stored, Mushaf.MADANI_1440)
        // 2:255 is on app page 43: apps count the cover.
        val indoPak = ReadingBookmarks(stored, Mushaf.INDOPAK_15_LINES)

        assertEquals(listOf(TEAL, RED), listOf(67, 68).map { madani.suggestedOn(it) })
        assertEquals(listOf(TEAL, RED), listOf(68, 69).map { indoPak.suggestedOn(it) })
        assertEquals(TEAL, madani.suggestedOn(2 to 282), "a few pages behind this ayah")
    }

    @Test
    fun `a riwayah guesses from page bookmarks only and not for an ayah`() {
        listOf(Mushaf.WARSH, Mushaf.QALOUN).forEach { mushaf ->
            val pages = ReadingBookmarks(listOf(page(TEAL, 42, mushaf = mushaf), ayah(RED, 2, 255, 10)), mushaf)

            assertEquals(TEAL, pages.suggestedOn(45), "$mushaf")
            assertEquals(TEAL, pages.suggestedOn(42), "$mushaf: on the page")
            assertEquals(RED, pages.suggestedOn(2 to 255), "$mushaf: the exact ayah")
            assertEquals(RED, pages.suggestedOn(2 to 257), "$mushaf: the newest, not the nearby page")
        }
    }

    @Test
    fun `an ayah that doesn't exist has no page`() {
        val bookmarks = bookmarks(ayah(TEAL, 2, 999), page(RED, 300, 10))

        assertEquals(RED, bookmarks.suggestedOn(50))
        assertEquals(RED, bookmarks.suggestedOn(115 to 1))
    }

    // endregion

    private fun ReadingBookmarks.suggestedOn(page: Int, lastUsed: ReadingBookmarkSlot? = null) =
        suggested(listOf(page), lastUsed).slot

    private fun ReadingBookmarks.suggestedOn(ayah: Pair<Int, Int>, lastUsed: ReadingBookmarkSlot? = null) =
        suggested(ReadingBookmarkPlace.Ayah(ayah.first, ayah.second), lastUsed).slot

    private fun bookmarks(vararg bookmarks: ReadingBookmark) = ReadingBookmarks(bookmarks.toList(), Mushaf.MADANI_1440)

    private fun page(slot: ReadingBookmarkSlot, page: Int, time: Long = 1, name: String? = null, mushaf: Mushaf = Mushaf.MADANI_1440) =
        PageReadingBookmark(page, mushaf, at(time), "$slot", slot, name)

    private fun ayah(slot: ReadingBookmarkSlot, sura: Int, ayah: Int, time: Long = 1) =
        AyahReadingBookmark(sura, ayah, at(time), "$slot", slot)

    private fun empty(slot: ReadingBookmarkSlot, name: String? = null, time: Long = 1) =
        EmptyReadingBookmark(slot, name, at(time), "$slot")

    private fun neverSaved(slot: ReadingBookmarkSlot) = EmptyReadingBookmark(slot, null, distantPastPlatformDateTime(), "")
}
