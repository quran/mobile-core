package com.quran.shared.pipeline.integration.scenarios

import com.quran.shared.persistence.model.Mushaf
import com.quran.shared.persistence.model.ReadingBookmarkPlace
import com.quran.shared.persistence.model.ReadingBookmarkSlot
import com.quran.shared.pipeline.integration.DeviceTimings
import com.quran.shared.pipeline.integration.assertSucceeded
import com.quran.shared.pipeline.integration.knownIssue
import com.quran.shared.pipeline.integration.server.ClientTimes
import com.quran.shared.pipeline.integration.syncScenario
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Reading bookmarks, the three colored slots. */
class ReadingBookmarkScenariosTest {

    @Test
    fun `RB-01 setting an ayah reading bookmark`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")

        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10)
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(Triple("ayah", 18, 10), Triple(slot.type, slot.key, slot.verse))
        val onTablet = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkSlot.TEAL to ReadingBookmarkPlace.Ayah(18, 10), onTablet.slot to onTablet.place)
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-04 clearing a slot keeps its name`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10)
        phone.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatm", Mushaf.MADANI_1440)
        syncUntilQuiescent(phone, tablet)

        phone.data.clearReadingBookmark(ReadingBookmarkSlot.TEAL)
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertFalse(slot.isPlaced)
        assertEquals("Khatm", slot.name)
        val onTablet = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkSlot.TEAL to "Khatm", onTablet.slot to onTablet.name)
        assertNull(onTablet.place)
        assertEquals(emptyList(), server.requests.filter { it.status == 404 }, "no 404")
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-02 setting a page reading bookmark`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")

        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 300, Mushaf.MADANI_1440)
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 2 }
        assertEquals(Triple("page", "pages_604", 300), Triple(slot.type, slot.group, slot.key))
        val onTablet = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkSlot.ORANGE to ReadingBookmarkPlace.Page(300, Mushaf.MADANI_1440), onTablet.slot to onTablet.place)
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-03 renaming a slot`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")

        phone.data.renameReadingBookmark(ReadingBookmarkSlot.RED, "Khatm", Mushaf.MADANI_1440)
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())

        assertEquals("Khatm", server.state(ALICE).readingBookmarks.single { it.slot == 3 }.name)
        val onTablet = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkSlot.RED to "Khatm", onTablet.slot to onTablet.name)
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-05 concurrent sets on one slot keep the newest`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")

        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(1_000))
        tablet.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 36, 1, at(2_000))
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())
        syncUntilQuiescent(phone, tablet)

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(36 to 1, slot.key to slot.verse)
        listOf(phone, tablet).forEach {
            val bookmark = it.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
            assertEquals(ReadingBookmarkPlace.Ayah(36, 1), bookmark.place, it.name)
        }
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-06 a web page bookmark from an IndoPak mushaf`() = syncScenario {
        val (phone) = signedIn("phone")

        web(ALICE).setPageReadingBookmark(1, 300, mushafId = 7)
        val runs = listOf(phone.syncNow(), phone.syncNow())

        runs.forEach(::assertSucceeded)
        assertEquals(0, runs.sumOf { it.posts }, "nothing pushed back")
        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(Triple("page", "pages_548", 300), Triple(slot.type, slot.group, slot.key), "the server keeps the IndoPak page")
        val onPhone = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(333, Mushaf.MADANI_1440), onPhone.place, "the Madani page with page 300's verses")
    }

    @Test
    fun `RB-07 a local slot edit during an in-flight sync isn't lost`() = syncScenario {
        val (phone) = signedIn("phone")
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(0))
        syncUntilQuiescent(phone)
        web(ALICE).setAyahReadingBookmark(1, 36, 1, times = ClientTimes(T0 + 1_000, T0 + 1_000))
        // Something to push, so the run has a POST to hold after its GET.
        phone.data.addNote("Pushed while the slot changes", 1, 1, 1, 7)
        val gate = server.faults.blockPost { it.carries("NOTE") }

        assertSucceeded(phone.syncWhileHeld(gate) { phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 67, 1, at(2_000)) })

        syncUntilQuiescent(phone)
        val onPhone = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Ayah(67, 1), onPhone.place, "the latest slot on the phone")
        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(67 to 1, slot.key to slot.verse, "the latest slot on the server")
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-08 a web 16-line IndoPak page reads as the page with its verses in each mushaf`() = syncScenario {
        val (phone) = signedIn("phone")

        web(ALICE).setPageReadingBookmark(1, 334, mushafId = 7)
        val runs = listOf(phone.syncNow(), phone.syncNow())

        runs.forEach(::assertSucceeded)
        assertEquals(0, runs.sumOf { it.posts }, "the pages_548 echo pushes nothing back")

        val madani = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        val indoPak = phone.data.readingBookmarks(Mushaf.INDOPAK_15_LINES).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(371, Mushaf.MADANI_1440), madani.place)
        assertEquals(ReadingBookmarkPlace.Page(372, Mushaf.INDOPAK_15_LINES), indoPak.place)
    }

    @Test
    fun `RB-09 a 15-line IndoPak page is stored as the server numbers it and read in each mushaf`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")

        val set = phone.data.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 537, Mushaf.INDOPAK_15_LINES)
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())
        val echoes = listOf(phone.syncNow(), tablet.syncNow())

        echoes.forEach(::assertSucceeded)
        assertEquals(0, echoes.sumOf { it.posts }, "the pages_610 echo pushes nothing back")

        assertEquals(ReadingBookmarkPlace.Page(537, Mushaf.INDOPAK_15_LINES), set.place)
        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 2 }
        assertEquals("pages_610" to 536, slot.group to slot.key)
        val onTablet = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(536, Mushaf.MADANI_1440), onTablet.place)
    }

    /**
     * The backend we'll ask for keeps the mushaf a page was set in, so another device maps it from its own layout. The
     * 1405 and 1440 layouts give page 585 the same number, but its 15-line IndoPak page differs: 591 from the 1405
     * layout, 590 from the 1440 one (RB-11).
     */
    @Test
    fun `RB-10 a page keeps its mushaf when the server returns it and maps from its own layout`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")
        server.account(ALICE).keepsMushafId = true

        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.RED, 585, Mushaf.MADANI_1405)
        assertSucceeded(phone.syncNow())
        assertSucceeded(tablet.syncNow())
        val echoes = listOf(phone.syncNow(), tablet.syncNow())

        echoes.forEach(::assertSucceeded)
        assertEquals(0, echoes.sumOf { it.posts }, "the echo pushes nothing back")
        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 3 }
        assertEquals(Triple("pages_604", 585, 2), Triple(slot.group, slot.key, slot.mushafId))
        val madani = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        val indoPak = tablet.data.readingBookmarks(Mushaf.INDOPAK_15_LINES).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(585, Mushaf.MADANI_1440), madani.place)
        assertEquals(ReadingBookmarkPlace.Page(591, Mushaf.INDOPAK_15_LINES), indoPak.place)
        assertConverged(ALICE, phone, tablet)
    }

    /**
     * Today's backend keeps only the group and returns its stand-in (5, read in the 1440 layout), so a 1405 page
     * comes back as a 1440 one. Accepted until the backend returns the written mushaf (RB-10).
     */
    @Test
    fun `RB-11 today's backend returns a 1405 page as its pages_604 stand-in`() = syncScenario {
        val (phone) = signedIn("phone")

        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.RED, 585, Mushaf.MADANI_1405)
        val runs = listOf(phone.syncNow(), phone.syncNow())

        runs.forEach(::assertSucceeded)
        assertEquals(1, runs.sumOf { it.posts }, "only the set; its echo pushed nothing")
        val indoPak = phone.data.readingBookmarks(Mushaf.INDOPAK_15_LINES).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(590, Mushaf.INDOPAK_15_LINES), indoPak.place, "read from the 1440 layout")
    }

    /**
     * Production may not accept Shemerly's id yet, so a page is sent as the 1440 page with its verses (mushaf 1).
     * Today's backend echoes it as its `pages_604` stand-in (5, the same layout), which pushes nothing back, and both
     * devices read it in Shemerly as the page it was set on.
     */
    @Test
    fun `RB-12 a Shemerly page syncs as its 1440 page and converges on the stand-in echo`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")

        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 250, Mushaf.SHEMERLY)
        val runs = listOf(phone.syncNow(), tablet.syncNow(), phone.syncNow(), tablet.syncNow())

        runs.forEach(::assertSucceeded)
        assertEquals(1, runs.sumOf { it.posts }, "only the set; its echo pushed nothing")
        val sent = runs.first().accepted.of("READING_BOOKMARK").single()
        assertEquals("302" to "1", sent.data("key") to sent.data("mushafId"))
        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 2 }
        assertEquals("pages_604" to 302, slot.group to slot.key)
        listOf(phone, tablet).forEach { device ->
            val shemerly = device.data.readingBookmarks(Mushaf.SHEMERLY).first().enabled.single()
            assertEquals(ReadingBookmarkPlace.Page(250, Mushaf.SHEMERLY), shemerly.place, device.name)
        }
        val madani = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(302, Mushaf.MADANI_1440), madani.place)
        assertConverged(ALICE, phone, tablet)
    }

    /** Page 9 doesn't survive the 1440 mapping RB-12 sends, so it reads back as 9 only by its own mushaf id (27). */
    @Test
    fun `RB-35 a Shemerly page set elsewhere with its own id is read exactly`() = syncScenario {
        val (phone) = signedIn("phone")

        web(ALICE).setPageReadingBookmark(1, 9, mushafId = 27)
        val runs = listOf(phone.syncNow(), phone.syncNow())

        runs.forEach(::assertSucceeded)
        assertEquals(0, runs.sumOf { it.posts }, "nothing pushed back")
        val shemerly = phone.data.readingBookmarks(Mushaf.SHEMERLY).first().enabled.single()
        val madani = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(9, Mushaf.SHEMERLY), shemerly.place)
        assertEquals(ReadingBookmarkPlace.Page(10, Mushaf.MADANI_1440), madani.place)
    }

    /** The 1440 page a Shemerly page is sent as for now would replace the exact page with a neighbour (10 for 9). */
    @Test
    fun `RB-36 a rename or a set of the same page keeps a Shemerly page's own id on the server`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")
        web(ALICE).setPageReadingBookmark(1, 9, mushafId = 27)
        assertSucceeded(phone.syncNow())

        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 9, Mushaf.SHEMERLY)
        val resend = phone.syncNow()
        assertSucceeded(resend)
        assertEquals(0, resend.posts, "the slot already shows page 9")
        phone.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatm", Mushaf.SHEMERLY)
        syncUntilQuiescent(phone, tablet)

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(Triple("Khatm", "pages_521", 9), Triple(slot.name, slot.group, slot.key))
        listOf(phone, tablet).forEach { device ->
            val bookmark = device.data.readingBookmarks(Mushaf.SHEMERLY).first().enabled.single()
            assertEquals("Khatm" to ReadingBookmarkPlace.Page(9, Mushaf.SHEMERLY), bookmark.name to bookmark.place, device.name)
        }
    }

    /**
     * Riwayah app builds don't sync, so nothing keeps a riwayah page from being pushed. Today's backend rejects mushaf
     * 20, so the change is held: the server never gets the slot, nothing relabels it, and it still reads as the Warsh
     * page here. A backend that accepts 20 but keeps only the page group would echo it as a 1440 page until it keeps
     * the mushaf id (quran/mobile-sync#354).
     */
    @Test
    fun `RB-13 today's backend rejects a Warsh page, which is held and still reads as Warsh here`() = syncScenario {
        val (phone) = signedIn("phone")

        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.WARSH)
        val runs = listOf(phone.syncNow(), phone.syncNow())

        runs.forEach(::assertSucceeded)
        assertEquals(listOf(422), server.posts("phone").map { it.status }.distinct(), "the backend rejects mushaf 20")
        assertEquals(0, runs[1].posts, "held: not sent again")
        assertEquals(emptyList(), server.state(ALICE).readingBookmarks, "nothing reaches the server")
        val warsh = phone.data.readingBookmarks(Mushaf.WARSH).first().enabled.single()
        assertEquals(ReadingBookmarkPlace.Page(300, Mushaf.WARSH), warsh.place)
        assertNull(phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single().place)
    }

    /**
     * A rename to the slot's own name (once trimmed) or a set to its own verse is no edit: the slot keeps its time. It
     * also pushes nothing.
     */
    @Test
    fun `RB-14 an unchanged rename or set keeps the slot's time`() = syncScenario {
        val (phone) = signedIn("phone")
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 78, 1, at(0))
        phone.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Juz 30", Mushaf.MADANI_1440, at(0))
        syncUntilQuiescent(phone)
        val synced = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()

        val renamed = phone.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, " Juz 30 \n", Mushaf.MADANI_1440, at(5_000))
        val placed = phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 78, 1, at(6_000))
        val run = phone.syncNow()

        assertSucceeded(run)
        assertEquals(0, run.posts, "nothing pushed")
        assertEquals(listOf(synced, synced), listOf(renamed, placed), "the slot as it was, its time included")
        assertEquals(synced, phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single())
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-15 adding, deleting and adding back each reach the other device as one update`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")
        val place = ReadingBookmarkPlace.Page(300, Mushaf.MADANI_1440)

        phone.data.addReadingBookmark(ReadingBookmarkSlot.RED, " Khatmah ", place)
        val addition = phone.syncNow()
        listOf(addition, tablet.syncNow()).forEach(::assertSucceeded)

        assertEquals(listOf("Khatmah", "page", "300"), listOf("name", "type", "key").map(addition.accepted.single()::data))
        val onTablet = tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(Triple(ReadingBookmarkSlot.RED, "Khatmah", place), Triple(onTablet.slot, onTablet.name, onTablet.place))

        phone.data.deleteReadingBookmark(ReadingBookmarkSlot.RED)
        val deletion = phone.syncNow()
        listOf(deletion, tablet.syncNow()).forEach(::assertSucceeded)

        val sent = deletion.accepted.single()
        assertEquals("UPDATE", sent.type, "a DELETE would reset the slot's timestamps")
        assertEquals(listOf(null, null, null), listOf("name", "type", "key").map(sent::data))
        assertEquals(ReadingBookmarkSlot.entries.toSet(), tablet.data.readingBookmarks(Mushaf.MADANI_1440).first().slotsToAdd.toSet())

        tablet.data.addReadingBookmark(ReadingBookmarkSlot.RED, "Khatmah", place)
        val restored = tablet.syncNow()
        listOf(restored, phone.syncNow()).forEach(::assertSucceeded)

        assertEquals(1, restored.accepted.size)
        val onPhone = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals("Khatmah" to place, onPhone.name to onPhone.place)
        assertConverged(ALICE, phone, tablet)
    }

    /** The name and the place merge apart: the later move wins the place, and nothing brings the name back. */
    @Test
    fun `RB-16 a delete here while another device moves it later keeps the move without the name`() = syncScenario {
        val (phone, tablet) = signedIn("phone", "tablet")
        phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatmah", ReadingBookmarkPlace.Ayah(18, 10), at(0))
        phone.data.addReadingBookmark(ReadingBookmarkSlot.RED, "Review", ReadingBookmarkPlace.Ayah(18, 10), at(0))
        syncUntilQuiescent(phone, tablet)

        phone.data.deleteReadingBookmark(ReadingBookmarkSlot.TEAL, at(1_000))
        tablet.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 36, 1, at(2_000))
        tablet.data.setAyahReadingBookmark(ReadingBookmarkSlot.RED, 36, 1, at(1_000))
        phone.data.deleteReadingBookmark(ReadingBookmarkSlot.RED, at(2_000))
        syncUntilQuiescent(phone, tablet)

        listOf(phone, tablet).forEach {
            val bookmark = it.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
            assertEquals(ReadingBookmarkSlot.TEAL to ReadingBookmarkPlace.Ayah(36, 1), bookmark.slot to bookmark.place, it.name)
            assertEquals(null, bookmark.name, it.name)
        }
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-17 a delete during an in-flight sync isn't lost`() = syncScenario {
        val (phone) = signedIn("phone")
        phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatmah", ReadingBookmarkPlace.Ayah(18, 10), at(0))
        syncUntilQuiescent(phone)
        web(ALICE).setAyahReadingBookmark(1, 36, 1, times = ClientTimes(T0 + 1_000, T0 + 1_000))
        // Something to push, so the run has a POST to hold after its GET.
        phone.data.addNote("Pushed while the slot is deleted", 1, 1, 1, 7)
        val gate = server.faults.blockPost { it.carries("NOTE") }

        assertSucceeded(phone.syncWhileHeld(gate) { phone.data.deleteReadingBookmark(ReadingBookmarkSlot.TEAL, at(2_000)) })
        syncUntilQuiescent(phone)

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(false to null, slot.isPlaced to slot.name)
        assertEquals(ReadingBookmarkSlot.entries.toSet(), phone.data.readingBookmarks(Mushaf.MADANI_1440).first().slotsToAdd.toSet())
        assertConverged(ALICE, phone)
    }

    /** What Undo does right after a delete. */
    @Test
    fun `RB-18 a bookmark added back while its delete is being sent isn't lost`() = syncScenario {
        val (phone) = signedIn("phone")
        phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatmah", ReadingBookmarkPlace.Ayah(18, 10), at(0))
        syncUntilQuiescent(phone)
        phone.data.deleteReadingBookmark(ReadingBookmarkSlot.TEAL, at(1_000))
        val gate = server.faults.blockPost { it.carries("READING_BOOKMARK") }

        assertSucceeded(
            phone.syncWhileHeld(gate) {
                phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Khatmah", ReadingBookmarkPlace.Ayah(18, 10), at(2_000))
            }
        )
        syncUntilQuiescent(phone)

        val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
        assertEquals(Triple("Khatmah", 18, 10), Triple(slot.name, slot.key, slot.verse))
        val onPhone = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals("Khatmah" to ReadingBookmarkPlace.Ayah(18, 10), onPhone.name to onPhone.place)
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-19 first login combines a signed-out rename with the account's page in either time order`() = syncScenario {
        val phone = device("phone")
        val times = ClientTimes(T0 + 1_000, T0 + 1_000)
        web(ALICE).setPageReadingBookmark(1, 300, times = times)
        web(ALICE).setPageReadingBookmark(2, 400, times = times)
        phone.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Daily", Mushaf.MADANI_1440, at(2_000))
        phone.data.renameReadingBookmark(ReadingBookmarkSlot.ORANGE, "Review", Mushaf.MADANI_1440, at(0))

        assertSucceeded(phone.login(ALICE))

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to ("Daily" to 300), 2 to ("Review" to 400)), slots.associate { it.slot to (it.name to it.key) })
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-20 a signed-out set and clear leaves the account's named page untouched`() = syncScenario {
        val phone = device("phone")
        web(ALICE).setPageReadingBookmark(1, 300, times = ClientTimes(T0, T0))
        web(ALICE).renameReadingBookmark(1, "Daily")
        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 5, Mushaf.MADANI_1440, at(1_000))
        phone.data.clearReadingBookmark(ReadingBookmarkSlot.TEAL, at(2_000))

        val login = phone.login(ALICE)
        assertSucceeded(login)

        assertEquals(emptyList(), login.accepted.of("READING_BOOKMARK"))
        val slot = server.state(ALICE).readingBookmarks.single()
        assertEquals("Daily" to 300, slot.name to slot.key)
        val bookmark = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single()
        assertEquals(at(0), bookmark.lastUpdated, "the signed-out clear didn't edit the account's page")
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-21 first login moves the device's named place to a slot unplaced on both sides`() = syncScenario {
        val phone = device("phone")
        val web = web(ALICE)
        web.setPageReadingBookmark(1, 300, times = ClientTimes(T0, T0))
        web.renameReadingBookmark(1, "Daily")
        val cleared = web.clearReadingBookmark(3)
        phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Review", ReadingBookmarkPlace.Ayah(18, 10), at(1_000))
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 36, 1, at(2_000))

        val login = phone.login(ALICE)
        assertSucceeded(login)
        syncUntilQuiescent(phone)

        assertEquals(listOf("3"), login.accepted.of("READING_BOOKMARK", "UPDATE").map { it.data("slot") })
        val slots = server.state(ALICE).readingBookmarks.associateBy { it.slot }
        assertEquals(cleared, slots.getValue(3).id)
        assertEquals("Daily" to 300, slots.getValue(1).let { it.name to it.key })
        assertEquals(36 to 1, slots.getValue(2).let { it.key to it.verse })
        assertEquals(Triple("Review", 18, 10), slots.getValue(3).let { Triple(it.name, it.key, it.verse) })
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-22 when all three slots are placed first login keeps the newer place in each`() = syncScenario {
        val phone = device("phone")
        val web = web(ALICE)
        val times = ClientTimes(T0 + 1_000, T0 + 1_000)
        web.setPageReadingBookmark(1, 300, times = times)
        web.renameReadingBookmark(1, "Daily")
        web.setPageReadingBookmark(2, 400, times = times)
        web.setPageReadingBookmark(3, 500, times = times)
        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 5, Mushaf.MADANI_1440, at(2_000))
        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.ORANGE, 6, Mushaf.MADANI_1440, at(0))

        assertSucceeded(phone.login(ALICE))
        syncUntilQuiescent(phone)

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to 5, 2 to 400, 3 to 500), slots.associate { it.slot to it.key })
        assertEquals("Daily", slots.single { it.slot == 1 }.name)
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-23 first login recognizes a page in the server's stand-in mushaf as the same place`() = syncScenario {
        val phone = device("phone")
        val times = ClientTimes(T0 + 2_000, T0 + 2_000)
        web(ALICE).setPageReadingBookmark(1, 300, mushafId = 2, times = times)
        web(ALICE).setPageReadingBookmark(2, 100, times = times)
        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.MADANI_1405, at(1_000))
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 18, 10, at(1_000))

        assertSucceeded(phone.login(ALICE))
        syncUntilQuiescent(phone)

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to 300, 2 to 100, 3 to 18), slots.associate { it.slot to it.key })
        assertEquals(10, slots.single { it.slot == 3 }.verse, "the other bookmark gets the spare slot")
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-24 first login can use a named but unplaced slot without losing its name`() = syncScenario {
        val phone = device("phone")
        val web = web(ALICE)
        web.setPageReadingBookmark(1, 300, times = ClientTimes(T0 + 1_000, T0 + 1_000))
        web.renameReadingBookmark(2, "Review")
        web.setPageReadingBookmark(3, 500)
        phone.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 5, Mushaf.MADANI_1440, at(0))

        assertSucceeded(phone.login(ALICE))
        syncUntilQuiescent(phone)

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to 300, 2 to 5, 3 to 500), slots.associate { it.slot to it.key })
        assertEquals("Review", slots.single { it.slot == 2 }.name)
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-25 first login picks another spare when the web takes the first one before the POST`() = syncScenario {
        val phone = device("phone")
        val web = web(ALICE)
        web.setAyahReadingBookmark(1, 67, 1, times = ClientTimes(T0, T0))
        phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Daily", ReadingBookmarkPlace.Ayah(18, 10), at(3_000))
        server.faults.beforePost { web.setAyahReadingBookmark(2, 36, 1, times = ClientTimes(T0 + 1_000, T0 + 1_000)) }

        val login = phone.login(ALICE)
        assertSucceeded(login)
        syncUntilQuiescent(phone)

        assertEquals(listOf(409, 200), login.postStatuses)
        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to 67, 2 to 36, 3 to 18), slots.associate { it.slot to it.key })
        assertEquals("Daily", slots.single { it.slot == 3 }.name)
        assertNull(slots.single { it.slot == 2 }.name)
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-26 first login reserves the spare for a place missing from the account`() = syncScenario {
        val phone = device("phone")
        val web = web(ALICE)
        web.setAyahReadingBookmark(1, 67, 1, times = ClientTimes(T0, T0))
        web.setAyahReadingBookmark(2, 18, 10, times = ClientTimes(T0 + 3_000, T0 + 3_000))
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(3_000))
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 36, 1, at(1_000))

        assertSucceeded(phone.login(ALICE))
        syncUntilQuiescent(phone)

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to (67 to 1), 2 to (18 to 10), 3 to (36 to 1)), slots.associate { it.slot to (it.key to it.verse) })
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-27 a second import of the same named page does not take the last spare`() = syncScenario {
        val phone = device("phone")
        val tablet = device("tablet")
        web(ALICE).setAyahReadingBookmark(1, 67, 1)
        for (device in listOf(phone, tablet)) {
            device.data.setPageReadingBookmark(ReadingBookmarkSlot.TEAL, 300, Mushaf.MADANI_1405, at(1_000))
            device.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Daily", Mushaf.MADANI_1405, at(2_000))
            assertSucceeded(device.login(ALICE))
        }
        syncUntilQuiescent(phone, tablet)

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to (null to 67), 2 to ("Daily" to 300)), slots.associate { it.slot to (it.name to it.key) })
        assertConverged(ALICE, phone, tablet)
    }

    @Test
    fun `RB-28 a web rename that keeps the client clock survives a lost create or update and a local clear`() =
        lostResponseAndWebRename("Daily", "Review")

    @Test
    fun `RB-30 removing names on the web and clearing locally both survive a lost response`() =
        lostResponseAndWebRename(null, null)

    private fun lostResponseAndWebRename(firstName: String?, secondName: String?) = syncScenario {
        val phone = device("phone", DeviceTimings(maximumRetries = 0))
        val web = web(ALICE)
        web.clearReadingBookmark(2)
        assertSucceeded(phone.login(ALICE))
        phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "First", ReadingBookmarkPlace.Ayah(18, 10), at(1_000))
        phone.data.addReadingBookmark(ReadingBookmarkSlot.ORANGE, "Second", ReadingBookmarkPlace.Ayah(36, 1), at(1_000))
        server.faults.loseResponse { it.carries("READING_BOOKMARK", "CREATE") && it.carries("READING_BOOKMARK", "UPDATE") }
        assertEquals(listOf(504), phone.syncNow().postStatuses)

        phone.data.clearReadingBookmark(ReadingBookmarkSlot.TEAL, at(2_000))
        phone.data.clearReadingBookmark(ReadingBookmarkSlot.ORANGE, at(2_000))
        web.renameReadingBookmark(1, firstName)
        web.renameReadingBookmark(2, secondName)
        syncUntilQuiescent(phone)

        val slots = server.state(ALICE).readingBookmarks
        assertEquals(mapOf(1 to firstName, 2 to secondName), slots.associate { it.slot to it.name })
        assertFalse(slots.any { it.isPlaced })
        assertConverged(ALICE, phone)
    }

    @Test
    fun `RB-29 a retry keeps the account name of a spare cleared while signed out`() = syncScenario {
        val phone = device("phone")
        val web = web(ALICE)
        web.setAyahReadingBookmark(1, 67, 1)
        web.renameReadingBookmark(2, "Daily")
        web.renameReadingBookmark(3, "Review")
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(1_000))
        phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 2, 255, at(2_000))
        phone.data.clearReadingBookmark(ReadingBookmarkSlot.ORANGE, at(3_000))
        server.faults.beforePost {
            web.renameReadingBookmark(2, "Weekend")
            server.faults.beforePost { web.setAyahReadingBookmark(2, 36, 1) }
        }

        val login = phone.login(ALICE)
        assertSucceeded(login)
        assertEquals(listOf(409, 409, 200), login.postStatuses)
        syncUntilQuiescent(phone)

        val slots = server.state(ALICE).readingBookmarks
        val expected = mapOf(1 to (null to 67), 2 to ("Weekend" to 36), 3 to ("Review" to 18))
        assertEquals(expected, slots.associate { it.slot to (it.name to it.key) })
        assertConverged(ALICE, phone)
    }

    /**
     * The device's place is already in the account, so it needs no slot and nothing in the account should give way
     * to it. With no spare slot, the account's other place is replaced and the device's place ends up in two slots.
     */
    @Test
    fun `RB-31 first login with no spare slot drops no account place for one the account already has`() {
        for (deviceFillsThird in listOf(false, true)) syncScenario {
            val phone = device("phone")
            val web = web(ALICE)
            val times = ClientTimes(T0, T0)
            web.setAyahReadingBookmark(1, 67, 1, times = times)
            web.setAyahReadingBookmark(2, 18, 10, times = times)
            if (deviceFillsThird) {
                phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.RED, 36, 1, at(500))
            } else {
                web.setAyahReadingBookmark(3, 36, 1, times = times)
            }
            phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(1_000))

            assertSucceeded(phone.login(ALICE))
            syncUntilQuiescent(phone)

            val slots = server.state(ALICE).readingBookmarks
            val expected = mapOf(1 to (67 to 1), 2 to (18 to 10), 3 to (36 to 1))
            assertEquals(expected, slots.associate { it.slot to (it.key to it.verse) }, "deviceFillsThird=$deviceFillsThird")
            assertConverged(ALICE, phone)
        }
    }

    /**
     * Like RB-25, but the user reads on between the first pull and the push that lands. The bookmark has still
     * never reached the account, so it should find another spare whichever of the two edits is newer.
     */
    @Test
    fun `RB-32 a bookmark first login moved to a spare finds another when the web takes it, read on or not`() {
        for ((readOn, webAt) in listOf(false to 3_000L, true to 3_000L, true to 1_500L)) syncScenario {
            val phone = device("phone", DeviceTimings(maximumRetries = 0))
            val web = web(ALICE)
            web.setAyahReadingBookmark(1, 67, 1, times = ClientTimes(T0, T0))
            phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(1_000))
            server.faults.failRequests(status = 503) { it.isPost }
            assertEquals(listOf(503), phone.login(ALICE).postStatuses)
            val moved = phone.data.readingBookmarks(Mushaf.MADANI_1440).first().enabled.single { it.slot == ReadingBookmarkSlot.ORANGE }
            assertEquals(ReadingBookmarkPlace.Ayah(18, 10), moved.place, "the first pull moved it to the spare slot")

            if (readOn) phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.ORANGE, 18, 11, at(2_000))
            web.setAyahReadingBookmark(2, 36, 1, times = ClientTimes(T0 + webAt, T0 + webAt))
            syncUntilQuiescent(phone)

            val expected = mapOf(1 to (67 to 1), 2 to (36 to 1), 3 to (18 to if (readOn) 11 else 10))
            val slots = server.state(ALICE).readingBookmarks
            assertEquals(expected, slots.associate { it.slot to (it.key to it.verse) }, "readOn=$readOn, webAt=$webAt")
            assertConverged(ALICE, phone)
        }
    }

    /**
     * The rename reached the server; only its response was lost. The web's later rename gets a newer time, as the
     * backend stamps every write itself, and the phone's move comes after both.
     */
    @Test
    fun `RB-33 a web rename after this device's rename landed survives a local move, the response lost or not`() {
        for (lost in listOf(false, true)) syncScenario {
            val steps: suspend () -> Unit = {
                val phone = device("phone", DeviceTimings(maximumRetries = 0))
                assertSucceeded(phone.login(ALICE))
                phone.data.addReadingBookmark(ReadingBookmarkSlot.TEAL, "Old", ReadingBookmarkPlace.Ayah(18, 10), at(0))
                syncUntilQuiescent(phone)
                phone.data.renameReadingBookmark(ReadingBookmarkSlot.TEAL, "Daily", Mushaf.MADANI_1440, at(1_000))
                if (lost) server.faults.loseResponse { it.carries("READING_BOOKMARK", "UPDATE") }
                assertEquals(listOf(if (lost) 504 else 200), phone.syncNow().postStatuses)
                assertEquals("Daily", server.state(ALICE).readingBookmarks.single { it.slot == 1 }.name, "the rename landed")

                web(ALICE).renameReadingBookmark(1, "Weekend", ClientTimes(updatedAt = T0 + 1_500))
                phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 20, at(2_000))
                syncUntilQuiescent(phone)

                val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
                assertEquals(Triple("Weekend", 18, 20), Triple(slot.name, slot.key, slot.verse), "lost=$lost")
                assertConverged(ALICE, phone)
            }
            // The response received: it works. The response lost: nothing on the server shows the request arrived.
            if (lost) {
                knownIssue("#22", "A web rename after a rename whose response was lost is replaced by the device name", expect = failureMentions("lost=true")) { steps() }
            } else {
                steps()
            }
        }
    }

    /** The clear reached the server; only its response was lost. The web then puts the slot back on the same verse. */
    @Test
    fun `RB-34 a place set again on the web survives this device's clear that landed, the response lost or not`() {
        for (lost in listOf(false, true)) syncScenario {
            val steps: suspend () -> Unit = {
                val phone = device("phone", DeviceTimings(maximumRetries = 0))
                assertSucceeded(phone.login(ALICE))
                phone.data.setAyahReadingBookmark(ReadingBookmarkSlot.TEAL, 18, 10, at(0))
                syncUntilQuiescent(phone)
                phone.data.clearReadingBookmark(ReadingBookmarkSlot.TEAL, at(1_000))
                if (lost) server.faults.loseResponse { it.carries("READING_BOOKMARK", "UPDATE") }
                assertEquals(listOf(if (lost) 504 else 200), phone.syncNow().postStatuses)
                assertFalse(server.state(ALICE).readingBookmarks.single { it.slot == 1 }.isPlaced, "the clear landed")

                web(ALICE).setAyahReadingBookmark(1, 18, 10, times = ClientTimes(updatedAt = T0 + 5_000))
                syncUntilQuiescent(phone)

                val slot = server.state(ALICE).readingBookmarks.single { it.slot == 1 }
                assertEquals(18 to 10, slot.key to slot.verse, "lost=$lost")
                assertConverged(ALICE, phone)
            }
            // The response received: it works. The response lost: nothing on the server shows the request arrived.
            if (lost) {
                knownIssue("#22", "A place the web sets again after a clear whose response was lost is cleared again", expect = failureMentions("lost=true")) { steps() }
            } else {
                steps()
            }
        }
    }
}
