import XCTest

@testable import MobileCore

/// The rules are tested in Kotlin (`ReadingBookmarksTest`); these check that Swift asks them the same questions.
final class MobileSyncReadingBookmarksTests: XCTestCase {
  func testNothingSavedIsThreeEmptyBookmarks() {
    let bookmarks = MobileSyncReadingBookmarks([], mushaf: .madani1440)

    XCTAssertEqual(bookmarks.all, [neverSaved(.teal), neverSaved(.red), neverSaved(.orange)])
    XCTAssertEqual(bookmarks.enabled, [neverSaved(.teal)])
    XCTAssertEqual(bookmarks.slotsToAdd, [.teal, .red, .orange])
    XCTAssertEqual(bookmarks.suggested(pages: [1], lastUsed: nil), neverSaved(.teal))
  }

  func testKeepsEveryPlacementNameAndDate() {
    let ayah = bookmark(.teal, .ayah(sura: 2, ayah: 255), name: "Daily", modifiedAt: 1.5)
    let page = bookmark(.red, .page(300, mushaf: .indopak15Lines), modifiedAt: 2)
    let named = bookmark(.orange, .unplaced, name: "Review", modifiedAt: 3)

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

    XCTAssertEqual(bookmarks.suggested(pages: [100, 101], lastUsed: nil), teal, "The nearby guess")
    XCTAssertEqual(bookmarks.suggested(pages: [100, 101], lastUsed: .red), red)
    XCTAssertEqual(bookmarks.suggested(pages: [41, 42], lastUsed: .teal), red, "Already here")
    XCTAssertEqual(bookmarks.suggested(sura: 18, ayah: 10, lastUsed: .teal), orange, "Already here")
    XCTAssertEqual(bookmarks.suggested(sura: 2, ayah: 255, lastUsed: .teal), teal, "Red is on the page, not the ayah")
    XCTAssertEqual(bookmarks.suggested(pages: [294], lastUsed: .teal), teal, "Orange is on an ayah, not the page")
    XCTAssertEqual(bookmarks.suggested(pages: [294], lastUsed: nil), orange, "The nearby guess")
    XCTAssertEqual(bookmarks.suggested(pages: [.max], lastUsed: nil), orange)
  }

  func testReplacingGivesACopy() {
    let teal = bookmark(.teal, .page(95, mushaf: .madani1440), modifiedAt: 1)
    let before = MobileSyncReadingBookmarks([teal], mushaf: .madani1440)
    let cleared = bookmark(.teal, .unplaced, modifiedAt: 2)
    let named = bookmark(.red, .unplaced, name: "Review", modifiedAt: 2)

    let after = before.replacing(cleared).replacing(named)

    XCTAssertEqual(after.enabled, [named])
    XCTAssertEqual(after.slotsToAdd, [.teal, .orange])
    XCTAssertEqual(after.suggested(pages: [95], lastUsed: .teal), cleared)
    XCTAssertEqual(after, MobileSyncReadingBookmarks([cleared, named], mushaf: .madani1440))
    XCTAssertEqual(before.enabled, [teal])
  }

  private func bookmark(
    _ slot: MobileSyncReadingBookmarkSlot,
    _ placement: MobileSyncReadingBookmark.Placement,
    name: String? = nil,
    modifiedAt seconds: TimeInterval
  ) -> MobileSyncReadingBookmark {
    MobileSyncReadingBookmark(
      id: "\(slot)", slot: slot, placement: placement, name: name, lastUpdated: Date(timeIntervalSince1970: seconds))
  }

  private func neverSaved(_ slot: MobileSyncReadingBookmarkSlot) -> MobileSyncReadingBookmark {
    MobileSyncReadingBookmark(id: "", slot: slot, placement: .unplaced, name: nil, lastUpdated: .distantPast)
  }
}
