import CoreText
import SQLite3
import XCTest

@testable import MobileCore

/// Reads and lays out a made-up page drawn with a system font. This repository holds no mushaf fonts, so quran-ios
/// tests real pages.
final class MushafGlyphPagesTests: XCTestCase {
  private var directory: URL!

  override func setUpWithError() throws {
    directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    let font = CTFontCreateWithName("Courier" as CFString, 1, nil)
    let fontURL = try XCTUnwrap(CTFontCopyAttribute(font, kCTFontURLAttribute) as? URL)
    try FileManager.default.copyItem(at: fontURL, to: directory.appendingPathComponent("p5.woff2"))
    try FileManager.default.copyItem(at: fontURL, to: directory.appendingPathComponent("ornaments.ttf"))
    try makeDatabase()
  }

  override func tearDownWithError() throws {
    try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: directory.path)
    try FileManager.default.removeItem(at: directory)
  }

  func testPageIsMeasuredAndLaidOut() async throws {
    let page = try await makePages().page(5)

    XCTAssertEqual(page.number, 5)
    XCTAssertEqual(page.fontURL, directory.appendingPathComponent("p5.woff2"))
    XCTAssertEqual(page.ornamentsFontURL, directory.appendingPathComponent("ornaments.ttf"))
    let layout = page.layout(in: CGSize(width: 390, height: 700))
    XCTAssertEqual(layout.words.map(\.word.glyphs), ["mmmmmmmmmm", "nnnnnnnnnn", "mmm"])
    XCTAssertEqual(layout.words.map(\.line), [2, 2, 3])
    XCTAssertEqual(layout.words.map(\.word.isAyahEnd), [false, false, true])
    let header = try XCTUnwrap(layout.suraHeaders.first)
    XCTAssertEqual(header.sura, 4)
    XCTAssertEqual(header.ornaments.map(\.characters), ["HHHHHHHHHHHHHHHHHHHH", "name"])
    // The header's frame fills the line. Its glyphs start a little before their ink.
    XCTAssertEqual(header.ornaments[0].origin.x, header.frame.minX, accuracy: 0.1 * header.ornaments[0].style.fontSize)
    XCTAssertTrue(header.frame.contains(header.ornaments[1].origin))
    XCTAssertGreaterThan(header.ornaments[0].style.fontSize, header.ornaments[1].style.fontSize)
    // Every Courier character is as wide as the next.
    XCTAssertEqual(layout.words[0].frame.width, layout.words[1].frame.width, accuracy: 0.01)
    XCTAssertEqual(layout.words[2].frame.width, layout.words[0].frame.width * 0.3, accuracy: 0.01)
    XCTAssertGreaterThan(layout.words[0].frame.minX, layout.words[1].frame.minX)
    XCTAssertEqual(page.scrollingLayout(width: 800).size.width, 800)
  }

  func testACancelledPageIsNotRead() async {
    let pages = makePages()
    let page = Task {
      withUnsafeCurrentTask { $0?.cancel() }
      return try await pages.page(5)
    }

    do {
      _ = try await page.value
      XCTFail("It read the page")
    } catch {
      XCTAssertTrue(error is CancellationError, "\(error)")
    }
  }

  func testAHeaderWhoseFrameTheAppDrawsHoldsOnlyTheName() async throws {
    try makeDatabase(properties: "('font', 'qcf_v2'), ('lines_per_page', '15')")
    let layout = try await makePages().page(5).layout(in: CGSize(width: 390, height: 700))

    let header = try XCTUnwrap(layout.suraHeaders.first)
    XCTAssertEqual(header.ornaments.map(\.characters), ["name"])
    XCTAssertTrue(header.frame.contains(header.ornaments[0].origin))
    XCTAssertEqual(header.frame.width, layout.textColumn.upperBound - layout.textColumn.lowerBound, accuracy: 0.01)
  }

  func testCharactersTheFontLacksAreMeasuredWithTheFontThatDrawsThem() async throws {
    // Courier lacks the blank Braille pattern, whose glyph number in Apple Symbols is one with ink in Courier.
    try makeDatabase(firstWord: "mmmmmmmmm\u{2800}")
    let layout = try await makePages().page(5).layout(in: CGSize(width: 390, height: 700))

    // The nine letters are 0.6 em wide each, and only they have ink.
    let inkRight = layout.words[0].frame.minX + 9 * 0.6 * layout.fontSize
    let inkLeft = layout.words[1].frame.minX
    XCTAssertEqual(layout.size.width - inkRight, inkLeft, accuracy: 0.1 * layout.fontSize)
  }

  func testAnOrnamentsFontWithoutTheOrnamentsThrows() async throws {
    try makeDatabase(suraName: "\u{2801}")
    await assertThrows(try await makePages().page(5))
  }

  func testADatabaseThatDoesNotFitItsFontsThrowsOnEveryPage() async throws {
    try makeDatabase(hasHeader: false, properties: "('font', 'qcf_v1'), ('lines_per_page', '15')")
    await assertThrows(try await makePages().page(5))
  }

  func testReadOnlyFilesAreReadWithoutChangingThem() async throws {
    let database = directory.appendingPathComponent("glyphs.db")
    let before = try Data(contentsOf: database)
    try FileManager.default.setAttributes([.posixPermissions: 0o444], ofItemAtPath: database.path)
    try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: directory.path)

    let page = try await makePages().page(5)

    XCTAssertEqual(page.layout(in: CGSize(width: 390, height: 700)).words.count, 3)
    XCTAssertEqual(try Data(contentsOf: database), before)
    XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: directory.path).sorted(), ["glyphs.db", "ornaments.ttf", "p5.woff2"])
  }

  func testAnUnboundedSizeLaysOutNothing() async throws {
    let page = try await makePages().page(5)

    XCTAssertTrue(page.layout(in: CGSize(width: CGFloat.infinity, height: 700)).words.isEmpty)
    XCTAssertTrue(page.scrollingLayout(width: .nan).words.isEmpty)
  }

  func testBrokenFilesThrow() async throws {
    for file in ["p5.woff2", "ornaments.ttf", "glyphs.db"] {
      try Data("Not a font or a database, just text".utf8).write(to: directory.appendingPathComponent(file))
      await assertThrows(try await makePages().page(5))
      try FileManager.default.removeItem(at: directory)
      try setUpWithError()
    }
  }

  func testMissingPageFontAndDatabaseThrow() async throws {
    let pages = makePages()
    await assertThrows(try await pages.page(6))
    await assertThrows(try await pages.page(.max))
    try FileManager.default.removeItem(at: directory.appendingPathComponent("p5.woff2"))
    await assertThrows(try await pages.page(5))
    let missing = MushafGlyphPages(databaseURL: directory.appendingPathComponent("none.db"), fontsURL: directory)
    await assertThrows(try await missing.page(5))
  }

  private func assertThrows(
    _ page: @autoclosure () async throws -> MushafGlyphPage, line: UInt = #line
  ) async {
    do {
      _ = try await page()
      XCTFail("Expected an error", line: line)
    } catch {
      XCTAssertTrue(error is MushafGlyphPageError, "\(error)", line: line)
    }
  }

  private func makePages() -> MushafGlyphPages {
    MushafGlyphPages(databaseURL: directory.appendingPathComponent("glyphs.db"), fontsURL: directory)
  }

  private func makeDatabase(
    firstWord: String = "mmmmmmmmmm",
    suraName: String = "name",
    hasHeader: Bool = true,
    properties: String = "('font', 'qcf_v1'), ('lines_per_page', '15'), ('header_frame', 'HHHHHHHHHHHHHHHHHHHH')"
  ) throws {
    try? FileManager.default.removeItem(at: directory.appendingPathComponent("glyphs.db"))
    try execute(
      """
      CREATE TABLE words (page INTEGER, line INTEGER, sura INTEGER, ayah INTEGER, word INTEGER, type INTEGER, glyph TEXT, text TEXT);
      CREATE TABLE lines (page INTEGER, line INTEGER, type INTEGER, sura INTEGER, glyph TEXT, text TEXT);
      CREATE TABLE properties (property TEXT, value TEXT);
      INSERT INTO words VALUES (5, 2, 4, 1, 1, 0, '\(firstWord)', 'a'), (5, 2, 4, 1, 2, 0, 'nnnnnnnnnn', 'b'), (5, 3, 4, 1, 3, 1, 'mmm', '1');
      INSERT INTO lines VALUES (5, 1, \(hasHeader ? 1 : 0), 4, '\(suraName)', NULL), (5, 2, 0, NULL, NULL, NULL), (5, 3, 0, NULL, NULL, NULL);
      INSERT INTO properties VALUES \(properties);
      """)
  }

  private func execute(_ sql: String) throws {
    var database: OpaquePointer?
    XCTAssertEqual(sqlite3_open(directory.appendingPathComponent("glyphs.db").path, &database), SQLITE_OK)
    defer { sqlite3_close(database) }
    XCTAssertEqual(sqlite3_exec(database, sql, nil, nil, nil), SQLITE_OK, String(cString: sqlite3_errmsg(database)))
  }
}
