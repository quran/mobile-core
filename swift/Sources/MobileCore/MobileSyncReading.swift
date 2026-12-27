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
  public let id: String
  public let slot: MobileSyncReadingBookmarkSlot
  public let name: String?
  /// `nil` when it isn't set, or when it's a page the mushaf it was read in can't show, or a location set elsewhere
  /// that the app can't show (such as a surah or juz bookmark).
  public let place: MobileSyncReadingBookmarkPlace?
  public let lastUpdated: Date

  public init(
    id: String,
    slot: MobileSyncReadingBookmarkSlot,
    name: String?,
    place: MobileSyncReadingBookmarkPlace?,
    lastUpdated: Date
  ) {
    self.id = id
    self.slot = slot
    self.name = name
    self.place = place
    self.lastUpdated = lastUpdated
  }
}

/// Where a reading bookmark points.
public enum MobileSyncReadingBookmarkPlace: Hashable, Sendable {
  case ayah(sura: Int, ayah: Int)
  /// A page of `mushaf`, numbered as ``MobileSyncMushaf`` describes. A bookmark's is the mushaf the bookmarks were
  /// read in: MobileSync maps a page set in another mushaf, here or on Quran.com, into it.
  case page(Int, mushaf: MobileSyncMushaf)
}

/// The reading bookmarks at one moment, read in one mushaf. Kotlin's `ReadingBookmarks` has the rules in full.
public struct MobileSyncReadingBookmarks: Hashable, Sendable {
  // Kotlin objects aren't Sendable; this one never changes.
  nonisolated(unsafe) private let bookmarks: ReadingBookmarks

  /// All three as teal, red, orange. One that was never saved has an empty `id` and `Date.distantPast`.
  public let all: [MobileSyncReadingBookmark]

  /// Those with a name or a place, or an empty teal when there are none.
  public let enabled: [MobileSyncReadingBookmark]

  /// The colors a new bookmark can take.
  public let slotsToAdd: [MobileSyncReadingBookmarkSlot]

  /// Takes at most one bookmark per slot; a missing one was never saved.
  public init(_ bookmarks: [MobileSyncReadingBookmark], mushaf: MobileSyncMushaf) {
    self.init(ReadingBookmarks(bookmarks: bookmarks.map(\.kotlinBookmark), mushaf: mushaf.kotlinMushaf))
  }

  /// The bookmark a button on `pages`, the pages on screen, acts on: one already there, or else the last used, even
  /// when it's empty, or else the one just added, or else a guess from where the Quran opened.
  public func suggested(pages: [Int], session: MobileSyncReadingBookmarkSession) -> MobileSyncReadingBookmark {
    Self.known(
      bookmarks.suggested(
        pages: pages.map { KotlinInt(int: Int32($0)) }, session: session.kotlinSession))
  }

  /// The bookmark a button on an ayah acts on, chosen as for pages.
  public func suggested(
    sura: Int, ayah: Int, session: MobileSyncReadingBookmarkSession
  ) -> MobileSyncReadingBookmark {
    Self.known(
      bookmarks.suggested(
        ayah: ReadingBookmarkPlaceAyah(sura: Int32(sura), ayah: Int32(ayah)),
        session: session.kotlinSession))
  }

  /// A copy with one bookmark changed, to draw a change before it's saved.
  public func replacing(_ bookmark: MobileSyncReadingBookmark) -> Self {
    Self(bookmarks.replacing(bookmark: bookmark.kotlinBookmark))
  }
}

/// What decides which reading bookmark is suggested, besides the bookmarks themselves, until the Quran opens again. The
/// app keeps the current one in memory. To undo a change, it puts back the one from before.
public struct MobileSyncReadingBookmarkSession: Hashable, Sendable {
  /// Where the Quran opened, which the guess is measured from, however far the reader has moved since.
  public let openedAt: MobileSyncReadingBookmarkPlace?
  /// The bookmark the Quran opened from, or the reader last used since. `nil` until there is one.
  public let lastUsed: MobileSyncReadingBookmarkSlot?
  /// A bookmark added without a place, suggested until it gets one.
  public let justAdded: MobileSyncReadingBookmarkSlot?

  public init(
    openedAt: MobileSyncReadingBookmarkPlace? = nil,
    lastUsed: MobileSyncReadingBookmarkSlot? = nil,
    justAdded: MobileSyncReadingBookmarkSlot? = nil
  ) {
    self.openedAt = openedAt
    self.lastUsed = lastUsed
    self.justAdded = justAdded
  }

  /// The Quran opened at `place`, from the reading bookmark `slot`, or `nil` when it opened from anywhere else.
  public func opened(at place: MobileSyncReadingBookmarkPlace, from slot: MobileSyncReadingBookmarkSlot?) -> Self {
    Self(kotlinSession.opened(place: place.kotlinPlace, slot: slot?.kotlinSlot))
  }

  /// The reader picked, set, moved or cleared `slot`. A cleared one stays on offer, so the next tap can't move another.
  public func used(_ slot: MobileSyncReadingBookmarkSlot) -> Self {
    Self(kotlinSession.used(slot: slot.kotlinSlot))
  }

  /// `slot` got a name and no place.
  public func added(_ slot: MobileSyncReadingBookmarkSlot) -> Self {
    Self(kotlinSession.added(slot: slot.kotlinSlot))
  }

  /// `slot` was cleared outside the reader, so it had a place and is no longer just added.
  public func cleared(_ slot: MobileSyncReadingBookmarkSlot) -> Self {
    Self(kotlinSession.cleared(slot: slot.kotlinSlot))
  }

  public func deleted(_ slot: MobileSyncReadingBookmarkSlot) -> Self {
    Self(kotlinSession.deleted(slot: slot.kotlinSlot))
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
  /// Returns `nil` when the bookmark's slot or place is unknown.
  init?(_ bookmark: ReadingBookmark) {
    guard let slot = MobileSyncReadingBookmarkSlot(bookmark.slot) else {
      return nil
    }
    var place: MobileSyncReadingBookmarkPlace?
    if let kotlinPlace = bookmark.place {
      guard let knownPlace = MobileSyncReadingBookmarkPlace(kotlinPlace) else {
        return nil
      }
      place = knownPlace
    }
    self.init(id: bookmark.id, slot: slot, name: bookmark.name, place: place, lastUpdated: bookmark.lastUpdated)
  }

  var kotlinBookmark: ReadingBookmark {
    ReadingBookmark(id: id, slot: slot.kotlinSlot, name: name, place: place?.kotlinPlace, lastUpdated: lastUpdated)
  }
}

extension MobileSyncReadingBookmarkPlace {
  /// Returns `nil` for a kind of place or a mushaf this package doesn't know yet.
  init?(_ place: any ReadingBookmarkPlace) {
    switch place {
    case let place as ReadingBookmarkPlaceAyah:
      self = .ayah(sura: Int(place.sura), ayah: Int(place.ayah))
    case let place as ReadingBookmarkPlacePage:
      guard let mushaf = MobileSyncMushaf(place.mushaf) else {
        return nil
      }
      self = .page(Int(place.page), mushaf: mushaf)
    default:
      return nil
    }
  }

  var kotlinPlace: any ReadingBookmarkPlace {
    switch self {
    case .ayah(let sura, let ayah):
      ReadingBookmarkPlaceAyah(sura: Int32(sura), ayah: Int32(ayah))
    case .page(let page, let mushaf):
      ReadingBookmarkPlacePage(page: Int32(page), mushaf: mushaf.kotlinMushaf)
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

  /// The slots, kinds of place and mushafs are fixed when the package is built.
  private static func known(_ bookmark: ReadingBookmark) -> MobileSyncReadingBookmark {
    guard let known = MobileSyncReadingBookmark(bookmark) else {
      preconditionFailure("Unknown reading bookmark \(bookmark)")
    }
    return known
  }
}

extension MobileSyncReadingBookmarkSession {
  /// Every value came from Swift, so each is known here.
  private init(_ session: ReadingBookmarkSession) {
    self.init(
      openedAt: session.openedAt.flatMap(MobileSyncReadingBookmarkPlace.init),
      lastUsed: session.lastUsed.flatMap(MobileSyncReadingBookmarkSlot.init),
      justAdded: session.justAdded.flatMap(MobileSyncReadingBookmarkSlot.init)
    )
  }

  fileprivate var kotlinSession: ReadingBookmarkSession {
    ReadingBookmarkSession(
      openedAt: openedAt?.kotlinPlace, lastUsed: lastUsed?.kotlinSlot, justAdded: justAdded?.kotlinSlot)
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
