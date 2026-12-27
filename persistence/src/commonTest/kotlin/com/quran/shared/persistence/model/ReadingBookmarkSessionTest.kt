package com.quran.shared.persistence.model

import com.quran.shared.persistence.model.ReadingBookmarkSlot.ORANGE
import com.quran.shared.persistence.model.ReadingBookmarkSlot.RED
import com.quran.shared.persistence.model.ReadingBookmarkSlot.TEAL
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingBookmarkSessionTest {
    private val first = ReadingBookmarkPlace.Page(10, Mushaf.MADANI_1440)
    private val second = ReadingBookmarkPlace.Ayah(2, 255)

    @Test
    fun `opening the Quran forgets the last used but not the one just added`() {
        val session = ReadingBookmarkSession().opened(first, RED).added(ORANGE)

        assertEquals(ReadingBookmarkSession(second, null, ORANGE), session.opened(second, null))
        assertEquals(ReadingBookmarkSession(second, TEAL, ORANGE), session.opened(second, TEAL))
        assertEquals(ReadingBookmarkSession(second, ORANGE, null), session.opened(second, ORANGE), "opened from it, so it has a place")
    }

    @Test
    fun `using clearing or deleting the one just added ends that and leaves the others`() {
        val session = ReadingBookmarkSession(first, TEAL, RED)

        assertEquals(ReadingBookmarkSession(first, RED, null), session.used(RED))
        assertEquals(ReadingBookmarkSession(first, ORANGE, RED), session.used(ORANGE))
        assertEquals(ReadingBookmarkSession(first, TEAL, null), session.cleared(RED))
        assertEquals(session, session.cleared(TEAL), "cleared outside the reader, which still offers it")
        assertEquals(ReadingBookmarkSession(first, TEAL, null), session.deleted(RED))
        assertEquals(ReadingBookmarkSession(first, null, RED), session.deleted(TEAL))
    }
}
