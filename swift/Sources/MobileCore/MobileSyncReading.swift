import Foundation
internal import Shared

/// A reading-bookmark slot, identified by its color.
public enum MobileSyncReadingBookmarkSlot: Hashable, Sendable {
  case teal
  case orange
  case red
}

/// The reading bookmark in one slot.
public struct MobileSyncReadingBookmark: Hashable, Sendable {
  public enum Placement: Hashable, Sendable {
    case ayah(sura: Int, ayah: Int)
    /// A page of `mushaf`, the mushaf the bookmarks were read in, numbered as ``MobileSyncMushaf`` describes.
    /// MobileSync maps a page set in another mushaf, here or on Quran.com, into it.
    case page(Int, mushaf: MobileSyncMushaf)
    /// A slot that doesn't point anywhere, a page bookmark the mushaf it was read in can't show, or a location set
    /// elsewhere that the app can't show (such as a surah or juz bookmark).
    case unplaced
  }

  public let id: String
  public let slot: MobileSyncReadingBookmarkSlot
  public let placement: Placement
  public let name: String?
  public let lastUpdated: Date

  public init(
    id: String,
    slot: MobileSyncReadingBookmarkSlot,
    placement: Placement,
    name: String?,
    lastUpdated: Date
  ) {
    self.id = id
    self.slot = slot
    self.placement = placement
    self.name = name
    self.lastUpdated = lastUpdated
  }
}

/// A place to add a reading bookmark at.
public enum MobileSyncReadingBookmarkPlace: Hashable, Sendable {
  case ayah(sura: Int, ayah: Int)
  /// A page of `mushaf`, numbered as ``MobileSyncMushaf`` describes.
  case page(Int, mushaf: MobileSyncMushaf)
}

/// The reading bookmarks at one moment, read in one mushaf, and the rules both apps share about them. It never
/// changes: a new save gives a new one.
///
/// It keeps no memory of what the reader did: the app remembers the last bookmark used and passes it in.
public struct MobileSyncReadingBookmarks: Hashable, Sendable {
  // Kotlin objects aren't Sendable; this one never changes.
  nonisolated(unsafe) private let bookmarks: ReadingBookmarks

  /// All three as teal, red, orange, the empty ones included. One that was never saved has an empty `id` and
  /// `Date.distantPast`.
  public let all: [MobileSyncReadingBookmark]

  /// Those with a name or a place, as teal, red, orange. If there are none, an empty teal.
  public let enabled: [MobileSyncReadingBookmark]

  /// The colors a new bookmark can take, in the same order. Empty when all three are in use.
  public let slotsToAdd: [MobileSyncReadingBookmarkSlot]

  /// - Parameters:
  ///   - bookmarks: At most one per slot. A missing slot was never saved.
  ///   - mushaf: The mushaf the app shows, which page bookmarks are pages of.
  public init(_ bookmarks: [MobileSyncReadingBookmark], mushaf: MobileSyncMushaf) {
    self.init(ReadingBookmarks(bookmarks: bookmarks.map(\.kotlinBookmark), mushaf: mushaf.kotlinMushaf))
  }

  /// The bookmark a button on `pages`, the pages on screen, acts on. The first of these:
  /// 1. a page bookmark on one of `pages`: `lastUsed`'s if it's there, or else the newest. An ayah bookmark on them is
  ///    at another place, so it only counts for the guess;
  /// 2. `lastUsed`'s, even when it's empty, so one the reader just cleared stays on offer;
  /// 3. the nearby guess: the newest one on `pages`, ayah bookmarks included, or else the closest one behind the first
  ///    page, when it's a clear choice;
  /// 4. the most recently changed one with a place;
  /// 5. the first of ``enabled``.
  public func suggested(pages: [Int], lastUsed: MobileSyncReadingBookmarkSlot?) -> MobileSyncReadingBookmark {
    Self.known(
      bookmarks.suggested(
        pages: pages.map { KotlinInt(int: Int32(clamping: $0)) }, lastUsed: lastUsed?.kotlinSlot))
  }

  /// The bookmark a button on an ayah acts on, chosen as for pages. Only a bookmark on that very ayah is there; one
  /// elsewhere on its page counts for the guess, after `lastUsed`'s.
  ///
  /// In ``MobileSyncMushaf/warsh`` and ``MobileSyncMushaf/qaloun`` MobileSync can't tell an ayah's page, so there is no
  /// guess for an ayah, and the guess for pages skips ayah bookmarks.
  public func suggested(sura: Int, ayah: Int, lastUsed: MobileSyncReadingBookmarkSlot?) -> MobileSyncReadingBookmark {
    Self.known(
      bookmarks.suggested(
        ayah: ReadingBookmarkPlaceAyah(sura: Int32(clamping: sura), ayah: Int32(clamping: ayah)),
        lastUsed: lastUsed?.kotlinSlot))
  }

  /// A copy with one bookmark changed, to draw a change before it's saved.
  public func replacing(_ bookmark: MobileSyncReadingBookmark) -> Self {
    Self(bookmarks.replacing(bookmark: bookmark.kotlinBookmark))
  }
}

/// An ayah the user read.
public struct MobileSyncReadingSession: Hashable, Sendable {
  public let id: String
  public let sura: Int
  public let ayah: Int
  public let lastUpdated: Date

  public init(id: String, sura: Int, ayah: Int, lastUpdated: Date) {
    self.id = id
    self.sura = sura
    self.ayah = ayah
    self.lastUpdated = lastUpdated
  }
}

// MARK: - Kotlin mapping

extension MobileSyncReadingBookmarkSlot {
  /// Returns `nil` for a slot this package doesn't know yet.
  init?(_ slot: ReadingBookmarkSlot) {
    switch slot {
    case .teal: self = .teal
    case .orange: self = .orange
    case .red: self = .red
    default: return nil
    }
  }

  var kotlinSlot: ReadingBookmarkSlot {
    switch self {
    case .teal: .teal
    case .orange: .orange
    case .red: .red
    }
  }
}

extension MobileSyncReadingBookmark {
  /// Returns `nil` when the bookmark's slot, kind or mushaf is unknown.
  init?(_ bookmark: any ReadingBookmark) {
    let placement: Placement
    switch bookmark {
    case let bookmark as AyahReadingBookmark:
      placement = .ayah(sura: Int(bookmark.sura), ayah: Int(bookmark.ayah))
    case let bookmark as PageReadingBookmark:
      guard let mushaf = MobileSyncMushaf(bookmark.mushaf) else {
        return nil
      }
      placement = .page(Int(bookmark.page), mushaf: mushaf)
    case is EmptyReadingBookmark:
      placement = .unplaced
    default:
      return nil
    }
    guard let slot = MobileSyncReadingBookmarkSlot(bookmark.slot) else {
      return nil
    }
    self.init(
      id: bookmark.id,
      slot: slot,
      placement: placement,
      name: bookmark.name,
      lastUpdated: bookmark.lastUpdated
    )
  }
}

extension MobileSyncReadingBookmark {
  var kotlinBookmark: any ReadingBookmark {
    switch placement {
    case .ayah(let sura, let ayah):
      AyahReadingBookmark(
        sura: Int32(clamping: sura), ayah: Int32(clamping: ayah), lastUpdated: lastUpdated, id: id,
        slot: slot.kotlinSlot, name: name)
    case .page(let page, let mushaf):
      PageReadingBookmark(
        page: Int32(clamping: page), mushaf: mushaf.kotlinMushaf, lastUpdated: lastUpdated, id: id,
        slot: slot.kotlinSlot, name: name)
    case .unplaced:
      EmptyReadingBookmark(slot: slot.kotlinSlot, name: name, lastUpdated: lastUpdated, id: id)
    }
  }
}

extension MobileSyncReadingBookmarkPlace {
  /// Returns `nil` for a number too large for MobileSync, so no mushaf has the place.
  var kotlinPlace: (any ReadingBookmarkPlace)? {
    switch self {
    case .ayah(let sura, let ayah):
      guard let sura = Int32(exactly: sura), let ayah = Int32(exactly: ayah) else {
        return nil
      }
      return ReadingBookmarkPlaceAyah(sura: sura, ayah: ayah)
    case .page(let page, let mushaf):
      return Int32(exactly: page).map { ReadingBookmarkPlacePage(page: $0, mushaf: mushaf.kotlinMushaf) }
    }
  }
}

extension MobileSyncReadingBookmarks {
  init(_ bookmarks: ReadingBookmarks) {
    self.bookmarks = bookmarks
    all = bookmarks.all.map(Self.known)
    enabled = bookmarks.enabled.map(Self.known)
    slotsToAdd = bookmarks.slotsToAdd.compactMap(MobileSyncReadingBookmarkSlot.init)
  }

  /// The slots, kinds and mushafs are fixed when the package is built, and the tests map every one.
  private static func known(_ bookmark: any ReadingBookmark) -> MobileSyncReadingBookmark {
    guard let known = MobileSyncReadingBookmark(bookmark) else {
      preconditionFailure("Unknown reading bookmark \(type(of: bookmark))")
    }
    return known
  }
}

extension MobileSyncReadingSession {
  init(_ session: ReadingSession) {
    self.init(
      id: session.id,
      sura: Int(session.sura),
      ayah: Int(session.ayah),
      lastUpdated: session.lastUpdated
    )
  }
}
