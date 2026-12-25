import CoreGraphics
import Foundation
internal import Shared

/// The pages of a mushaf drawn with glyph fonts, read from files the app ships or downloads.
///
/// The files may be read-only, such as inside the app's bundle.
public actor MushafGlyphPages {
  // Kotlin objects aren't Sendable, and `deinit` isn't isolated to the actor. Every other use is.
  nonisolated(unsafe) private let pages: GlyphPages

  /// - Parameters:
  ///   - databaseURL: The glyph database.
  ///   - fontsURL: The directory of its page fonts and `ornaments.ttf`, or of the `text.woff2` that draws every page.
  public init(databaseURL: URL, fontsURL: URL) {
    pages = GlyphPages(databasePath: databaseURL.path, fontsDirectory: fontsURL.path)
  }

  deinit {
    pages.close()
  }

  /// Reads a page and measures its words, ready to lay out in any size. Skips a page that was cancelled while it waited.
  public func page(_ page: Int) throws -> MushafGlyphPage {
    try Task.checkCancellation()
    guard let number = Int32(exactly: page) else {
      throw MushafGlyphPageError(page: page, reason: "No such page")
    }
    do {
      return try MushafGlyphPage(pages.page(page: number))
    } catch {
      throw MushafGlyphPageError(page: page, reason: error.localizedDescription)
    }
  }
}

/// A page with its words measured.
public struct MushafGlyphPage: Sendable {
  // Kotlin objects aren't Sendable; this one never changes.
  nonisolated(unsafe) private let page: GlyphPage

  init(_ page: GlyphPage) {
    self.page = page
  }

  public var number: Int { Int(page.page) }

  /// The font that draws the page's words.
  public var fontURL: URL { URL(fileURLWithPath: page.fontPath) }

  /// The font that draws its sura headers and bismillahs, or `nil` when it has none.
  public var ornamentsFontURL: URL? { page.ornamentsFontPath.map { URL(fileURLWithPath: $0) } }

  /// Lays the page out to fit in `size`.
  public func layout(in size: CGSize) -> MushafGlyphPageLayout {
    MushafGlyphPageLayout(page.layout(width: size.width, height: size.height))
  }

  /// Lays the page out across the whole width, as tall as a full page needs, for a page that scrolls.
  public func scrollingLayout(width: CGFloat) -> MushafGlyphPageLayout {
    MushafGlyphPageLayout(page.scrollingLayout(width: width))
  }
}

/// A page that can't be read, because a file is missing or broken.
public struct MushafGlyphPageError: LocalizedError, Hashable, Sendable {
  public let page: Int
  public let reason: String

  public var errorDescription: String? { "Page \(page) can't be drawn with its font: \(reason)" }
}
