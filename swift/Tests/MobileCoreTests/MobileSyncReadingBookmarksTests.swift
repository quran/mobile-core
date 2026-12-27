import XCTest

@testable import MobileCore

/// The rules are tested in Kotlin (`ReadingBookmarksTest`); these check that Swift asks them the same questions.
final class MobileSyncReadingBookmarksTests: XCTestCase {
  func testNothingSavedIsThreeEmptyBookmarks() {
    let bookmarks = MobileSyncReadingBookmarks([], mushaf: .madani1440)

    XCTAssertEqual(bookmarks.all, [neverSaved(.teal), neverSaved(.red), neverSaved(.orange)])
    XCTAssertEqual(bookmarks.enabled, [neverSaved(.teal)])
    XCTAssertEqual(bookmarks.slotsToAdd, [.teal, .red, .orange])
  }

  func testKeepsEveryPlaceNameAndDate() {
    let ayah = bookmark(.teal, .ayah(sura: 2, ayah: 255), name: "Daily", modifiedAt: 1.5)
    let page = bookmark(.red, .page(300, mushaf: .indopak15Lines), modifiedAt: 2)
    let named = bookmark(.orange, nil, name: "Review", modifiedAt: 3)

    let bookmarks = MobileSyncReadingBookmarks([named, page, ayah], mushaf: .indopak15Lines)

    XCTAssertEqual(bookmarks.all, [ayah, page, named])
    XCTAssertEqual(bookmarks.enabled, bookmarks.all)
    XCTAssertEqual(bookmarks.slotsToAdd, [])
  }

  func testSuggestsForPagesAndForAnAyah() {
    let teal = bookmark(.teal, .page(95, mushaf: .madani1440), modifiedAt: 1)
    let red = bookmark(.red, .page(42, mushaf: .madani1440), modifiedAt: 2)
    let orange = bookmark(.orange, .ayah(sura: 18, ayah: 10), modifiedAt: 3)
    let bookmarks = MobileSyncReadingBookmarks([teal, red, orange], mushaf: .madani1440)

    let opened = MobileSyncReadingBookmarkSession().opened(at: .page(100, mushaf: .madani1440), from: nil)

    XCTAssertEqual(bookmarks.suggested(pages: [200, 201], session: opened), teal, "The guess from page 100")
    XCTAssertEqual(bookmarks.suggested(sura: 2, ayah: 1, session: opened), teal, "The guess from page 100")
    XCTAssertEqual(bookmarks.suggested(pages: [100, 101], session: opened.used(.red)), red)
    XCTAssertEqual(bookmarks.suggested(pages: [41, 42], session: opened.used(.teal)), red, "Already here")
    XCTAssertEqual(bookmarks.suggested(sura: 18, ayah: 10, session: opened.used(.teal)), orange, "Already here")
  }

  func testSessionKeepsWhatHappened() {
    typealias Session = MobileSyncReadingBookmarkSession
    let page = MobileSyncReadingBookmarkPlace.page(300, mushaf: .indopak15Lines)
    let ayah = MobileSyncReadingBookmarkPlace.ayah(sura: 2, ayah: 255)
    let session = Session().added(.orange).opened(at: page, from: .red)

    XCTAssertEqual(session, Session(openedAt: page, lastUsed: .red, justAdded: .orange))
    XCTAssertEqual(session.opened(at: ayah, from: nil), Session(openedAt: ayah, justAdded: .orange))
    XCTAssertEqual(session.used(.orange), Session(openedAt: page, lastUsed: .orange))
    XCTAssertEqual(session.cleared(.orange), Session(openedAt: page, lastUsed: .red))
    XCTAssertEqual(session.deleted(.red), Session(openedAt: page, justAdded: .orange))
  }

  func testReplacingGivesACopy() {
    let teal = bookmark(.teal, .page(95, mushaf: .madani1440), modifiedAt: 1)
    let before = MobileSyncReadingBookmarks([teal], mushaf: .madani1440)
    let cleared = bookmark(.teal, nil, modifiedAt: 2)
    let named = bookmark(.red, nil, name: "Review", modifiedAt: 2)

    let after = before.replacing(cleared).replacing(named)

    XCTAssertEqual(after, MobileSyncReadingBookmarks([cleared, named], mushaf: .madani1440))
  }

  private func bookmark(
    _ slot: MobileSyncReadingBookmarkSlot,
    _ place: MobileSyncReadingBookmarkPlace?,
    name: String? = nil,
    modifiedAt seconds: TimeInterval
  ) -> MobileSyncReadingBookmark {
    MobileSyncReadingBookmark(
      id: "\(slot)", slot: slot, name: name, place: place, lastUpdated: Date(timeIntervalSince1970: seconds))
  }

  private func neverSaved(_ slot: MobileSyncReadingBookmarkSlot) -> MobileSyncReadingBookmark {
    MobileSyncReadingBookmark(id: "", slot: slot, name: nil, place: nil, lastUpdated: .distantPast)
  }
}
