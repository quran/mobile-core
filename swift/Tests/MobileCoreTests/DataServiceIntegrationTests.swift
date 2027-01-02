import Foundation
import MobileCore
import MobileCoreTestSupport
import XCTest

// Uses only the public API, so it also checks that a consumer needs nothing else.
final class DataServiceIntegrationTests: XCTestCase {
  private let database = MobileSyncTestDatabase.shared

  override func setUp() async throws {
    try await super.setUp()
    try await database.reset()
  }

  override func tearDown() async throws {
    try await database.reset()
    try await super.tearDown()
  }

  func testNotesRoundTrip() async throws {
    try await database.quranDataService.createNote(
      body: "Reflection", startSura: 2, startAyah: 1, endSura: 3, endAyah: 5, timestamp: date(100))
    let notes = try await first(database.quranDataService.notesSequence())
    let created = try XCTUnwrap(notes?.first)

    try await database.quranDataService.updateNote(id: created.id, body: "Updated", timestamp: date(200))

    let updated = try await first(database.quranDataService.notesSequence()) ?? []
    XCTAssertEqual(
      updated,
      [
        MobileSyncNote(
          id: created.id, body: "Updated",
          ranges: [MobileSyncNoteRange(startSura: 2, startAyah: 1, endSura: 3, endAyah: 5)],
          lastUpdated: date(200))
      ])
    let deleted = try await database.quranDataService.deleteNote(id: created.id)
    XCTAssertTrue(deleted)
  }

  func testCollectionsAndMemberships() async throws {
    let collection = try await database.quranDataService.createCollection(named: "Study", timestamp: date(100))
    let bookmark = try await database.quranDataService.addAyahBookmarkToCollection(
      collectionID: collection.id, sura: 2, ayah: 255, timestamp: date(200))

    let renamed = try await database.quranDataService.updateCollection(id: collection.id, name: "Review", timestamp: date(300))
    let stored = try await first(database.quranDataService.collectionsWithBookmarksSequence()) ?? []

    XCTAssertEqual(renamed.name, "Review")
    XCTAssertEqual(renamed.lastUpdated, date(300))
    let study = try XCTUnwrap(stored.first { $0.collection.id == collection.id })
    XCTAssertEqual(study.collection, renamed)
    XCTAssertEqual(study.bookmarks, [bookmark])
    XCTAssertEqual(bookmark.sura, 2)
    XCTAssertEqual(bookmark.ayah, 255)
    let removed = try await database.quranDataService.removeCollection(id: collection.id)
    let removedAgain = try await database.quranDataService.removeCollection(id: collection.id)
    XCTAssertTrue(removed)
    XCTAssertFalse(removedAgain)
  }

  func testMembershipIsDatedWhenTheVerseJoinedThatCollection() async throws {
    let duas = try await database.quranDataService.createCollection(named: "Duas", timestamp: date(100))
    _ = try await database.quranDataService.setAyahHighlight(sura: 2, ayah: 255, color: .yellow, timestamp: date(150))

    let bookmark = try await database.quranDataService.addAyahBookmarkToCollection(
      collectionID: duas.id, sura: 2, ayah: 255, timestamp: date(300))

    XCTAssertEqual(bookmark.addedDate, date(300))
  }

  func testHighlights() async throws {
    _ = try await database.quranDataService.setAyahHighlight(sura: 2, ayah: 255, color: .blue, timestamp: date(100))
    let replaced = try await database.quranDataService.setAyahHighlight(
      sura: 2, ayah: 255, color: .purple, timestamp: date(200))

    let stored = try await first(database.quranDataService.highlightsSequence()) ?? []
    let deleted = try await database.quranDataService.deleteAyahHighlight(sura: 2, ayah: 255)
    let deletedAgain = try await database.quranDataService.deleteAyahHighlight(sura: 2, ayah: 255)

    XCTAssertEqual(replaced, MobileSyncAyahHighlight(sura: 2, ayah: 255, color: .purple, lastUpdated: date(200)))
    XCTAssertEqual(stored, [replaced])
    XCTAssertTrue(deleted)
    XCTAssertFalse(deletedAgain)
  }

  func testReadingBookmarks() async throws {
    let ayah = try await database.quranDataService.setAyahReadingBookmark(slot: .teal, sura: 36, ayah: 1, timestamp: date(100))
    let page = try await database.quranDataService.setPageReadingBookmark(
      slot: .orange, page: 42, mushaf: .madani1440, timestamp: date(200))
    let renamed = try await database.quranDataService.renameReadingBookmark(slot: .teal, name: "Daily", mushaf: .madani1440)
    let cleared = try await database.quranDataService.clearReadingBookmark(slot: .orange)
    let named = try await database.quranDataService.renameReadingBookmark(slot: .red, name: "Review", mushaf: .madani1440)

    XCTAssertEqual(ayah.place, .ayah(sura: 36, ayah: 1))
    XCTAssertEqual(ayah.lastUpdated, date(100))
    XCTAssertEqual(page.place, .page(42, mushaf: .madani1440))
    XCTAssertEqual(renamed.place, .ayah(sura: 36, ayah: 1))
    XCTAssertEqual(renamed.name, "Daily")
    XCTAssertNil(cleared.place)
    XCTAssertNil(named.place)
    XCTAssertEqual(named.name, "Review")
    let stored = try await first(database.quranDataService.readingBookmarksSequence(mushaf: .madani1440))
    XCTAssertEqual(stored?.all, [renamed, named, cleared])
  }

  func testAddAndDeleteReadingBookmark() async throws {
    let service = database.quranDataService
    let page = try await service.addReadingBookmark(
      slot: .teal, name: " Khatmah ", place: .page(537, mushaf: .indopak15Lines), timestamp: date(100))
    let ayah = try await service.addReadingBookmark(slot: .red, name: "Review", place: .ayah(sura: 2, ayah: 255))
    let unplaced = try await service.addReadingBookmark(slot: .orange, name: "Tafsir", place: nil)

    XCTAssertEqual(
      page,
      MobileSyncReadingBookmark(
        id: page.id, slot: .teal, name: "Khatmah", place: .page(537, mushaf: .indopak15Lines),
        lastUpdated: date(100)))
    XCTAssertEqual(ayah.place, .ayah(sura: 2, ayah: 255))
    XCTAssertNil(unplaced.place)
    do {
      _ = try await service.addReadingBookmark(slot: .red, name: "Listening", place: nil)
      XCTFail("Expected a color in use to throw")
    } catch let error as MobileSyncReadingBookmarkInUseError {
      XCTAssertEqual(error.slot, .red)
    }

    let deleted = try await service.deleteReadingBookmark(slot: .teal, timestamp: date(200))

    XCTAssertEqual(
      deleted,
      MobileSyncReadingBookmark(id: page.id, slot: .teal, name: nil, place: nil, lastUpdated: date(200)))
  }

  func testAddReadingBookmarkRefusesABlankNameAndAPageTooLargeForMobileSync() async throws {
    let service = database.quranDataService
    do {
      _ = try await service.addReadingBookmark(slot: .teal, name: " ", place: nil)
      XCTFail("Expected a blank name to throw")
    } catch let error as MobileSyncTextLengthLimitError {
      XCTAssertEqual(error.field, .readingBookmarkName)
      XCTAssertEqual(error.bound, .tooShort)
    }
    do {
      _ = try await service.addReadingBookmark(slot: .teal, name: "Khatmah", place: .page(605, mushaf: .madani1440))
      XCTFail("Expected page 605 to throw")
    } catch MobileSyncDataError.invalidArgument {}
  }

  func testReadingSessions() async throws {
    let first = try await database.quranDataService.addReadingSession(sura: 2, ayah: 1, timestamp: date(100))
    let moved = try await database.quranDataService.updateReadingSession(id: first.id, sura: 3, ayah: 1, timestamp: date(200))

    let stored = try await self.first(database.quranDataService.readingSessionsSequence()) ?? []

    XCTAssertEqual(moved, MobileSyncReadingSession(id: first.id, sura: 3, ayah: 1, lastUpdated: date(200)))
    XCTAssertEqual(stored, [moved])
  }

  func testActionIdAcceptanceAndValidation() async throws {
    let service = database.quranDataService
    let validUUID = "550E8400-E29B-41D4-A716-446655440000"

    try await service.createNote(
      body: "ActionId note",
      startSura: 2,
      startAyah: 255,
      endSura: 2,
      endAyah: 255,
      timestamp: date(100),
      actionId: validUUID
    )
    let collection = try await service.createCollection(named: "ActionId Study", timestamp: date(100), actionId: validUUID)
    _ = try await service.addAyahBookmarkToCollection(
      collectionID: collection.id, sura: 2, ayah: 255, timestamp: date(100), actionId: validUUID)
    _ = try await service.setAyahHighlight(sura: 2, ayah: 255, color: .yellow, timestamp: date(100), actionId: validUUID)
    _ = try await service.setAyahReadingBookmark(slot: .teal, sura: 2, ayah: 255, timestamp: date(100), actionId: validUUID)
    _ = try await service.setPageReadingBookmark(
      slot: .orange, page: 5, mushaf: .madani1440, timestamp: date(100), actionId: validUUID)
    _ = try await service.addReadingBookmark(
      slot: .red, name: "Memorization", place: .ayah(sura: 3, ayah: 18), timestamp: date(100), actionId: validUUID)
    let session = try await service.addReadingSession(sura: 2, ayah: 255, timestamp: date(100), actionId: validUUID)
    _ = try await service.updateReadingSession(id: session.id, sura: 3, ayah: 18, timestamp: date(200), actionId: validUUID)

    do {
      try await service.createNote(
        body: "Invalid actionId note",
        startSura: 1,
        startAyah: 1,
        endSura: 1,
        endAyah: 1,
        timestamp: date(300),
        actionId: "not-a-uuid"
      )
      XCTFail("Expected invalid actionId to throw")
    } catch MobileSyncDataError.invalidArgument {}

    let notes = try await first(service.notesSequence()) ?? []
    XCTAssertEqual(notes.count, 1)
    XCTAssertEqual(notes.first?.body, "ActionId note")
  }

  func testUnconfiguredAuthentication() async throws {
    let auth = database.authService

    XCTAssertFalse(auth.isLoggedIn)
    let headers = try await auth.authenticationHeaders()
    XCTAssertEqual(headers, [:])
    let refreshed = try await auth.refreshAuthentication()
    XCTAssertFalse(refreshed)
    do {
      try await auth.login(uiLocales: ["ar"])
      XCTFail("Expected sign-in to fail without credentials")
    } catch MobileSyncAuthenticationError.authenticationFailed {}
  }

  func testLoggingSendsMobileSyncLogsToTheSink() async throws {
    let sink = LogSinkSpy()
    MobileSyncLogging.configure(sink: sink, minSeverity: .info)
    // Logging is process-wide, so later tests log to the console again rather than to this spy.
    defer { MobileSyncLogging.configure(sink: ConsoleLogSink(), minSeverity: .verbose) }

    _ = try? await database.quranDataService.createCollection(named: "  ")

    // MobileSync logs a write the data rules reject, such as a blank name, at info rather than error.
    let logged = sink.entries.contains { $0.severity == .info && $0.message.hasPrefix("Failed to add collection") }
    XCTAssertTrue(logged)
  }

  private func first<Element>(_ sequence: MobileSyncAsyncSequence<Element>) async throws -> Element? {
    try await sequence.makeAsyncIterator().next()
  }

  private func date(_ seconds: TimeInterval) -> Date {
    Date(timeIntervalSince1970: seconds)
  }
}

final class LogSinkSpy: MobileSyncLogSink, @unchecked Sendable {
  struct Entry: Equatable {
    let severity: MobileSyncLogSeverity
    let tag: String
    let message: String
  }

  var entries: [Entry] {
    lock.withLock { storedEntries }
  }

  func log(severity: MobileSyncLogSeverity, tag: String, message: String) {
    lock.withLock { storedEntries.append(Entry(severity: severity, tag: tag, message: message)) }
  }

  private let lock = NSLock()
  private var storedEntries: [Entry] = []
}

/// Logs to the console, like MobileSync does before it is configured.
private struct ConsoleLogSink: MobileSyncLogSink {
  func log(severity: MobileSyncLogSeverity, tag: String, message: String) {
    NSLog("%@", "(\(tag)) \(message)")
  }
}
