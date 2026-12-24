import CoreGraphics
internal import Shared

/// A word of a page, drawn with the glyphs its page font maps to ``glyphs``. A word that breaks across lines is on the
/// page once for each, with its part of the glyphs and text and the same ``word`` number.
public struct MushafGlyphWord: Hashable, Sendable {
  public let sura: Int
  public let ayah: Int
  /// The word's number in its ayah, from 1. The number that ends the ayah counts as its last word.
  public let word: Int
  /// Whether it's the number that ends its ayah.
  public let isAyahEnd: Bool
  /// The characters the page font draws as this word. They mean nothing without that font.
  public let glyphs: String
  /// The word in Uthmani script, for VoiceOver.
  public let text: String
}

/// A page laid out in ``size``. Coordinates start at the top left, whatever the app's language.
public struct MushafGlyphPageLayout: Hashable, Sendable {
  /// How to draw glyphs.
  public struct Style: Hashable, Sendable {
    public let fontSize: CGFloat
    /// How much wider or narrower than the font to draw them, from their left end.
    public let horizontalScale: CGFloat
    /// The width of a line to draw around them in their own color, half of it outside them, before scaling them. 0 for
    /// none.
    public let strokeWidth: CGFloat
  }

  public struct Word: Hashable, Sendable {
    public let word: MushafGlyphWord
    /// The printed line it's on, from 1.
    public let line: Int
    /// The word and the room its marks need, across the full height of its line, to highlight it and to find it from a
    /// touch.
    public let frame: CGRect
    /// What draws it with the page's font, from the right: its letters, and any pause marks after them, which a text font
    /// gives room of their own.
    public let glyphs: [Glyphs]
  }

  /// Glyphs to draw, a word's with the page's font and a sura header's or bismillah's with its ornaments font.
  public struct Glyphs: Hashable, Sendable {
    /// The characters the font draws. They mean nothing without that font.
    public let characters: String
    /// Where the glyphs start, on their baseline.
    public let origin: CGPoint
    /// An ornament's size differs from the size of the page's words.
    public let style: Style
  }

  /// The line that names a sura.
  public struct SuraHeader: Hashable, Sendable {
    public let sura: Int
    public let frame: CGRect
    /// The printed frame, unless the app draws it, and the sura's name in it. Empty when the app draws the whole header.
    public let ornaments: [Glyphs]
  }

  /// The bismillah above a sura. It isn't one of the page's words.
  public struct Bismillah: Hashable, Sendable {
    public let sura: Int
    public let frame: CGRect
    /// The bismillah in Uthmani script, for VoiceOver.
    public let text: String
    /// What draws it, from the right.
    public let ornaments: [Glyphs]
  }

  public let size: CGSize
  /// The size of the page's words.
  public let fontSize: CGFloat
  /// From the left end of the page's full lines to their right end.
  public let textColumn: ClosedRange<CGFloat>
  /// In reading order.
  public let words: [Word]
  public let suraHeaders: [SuraHeader]
  public let bismillahs: [Bismillah]
}

// MARK: - Kotlin mapping

extension MushafGlyphPageLayout {
  init(_ layout: GlyphPageLayout) {
    size = CGSize(width: layout.width, height: layout.height)
    fontSize = layout.fontSize
    textColumn = layout.textMinX...max(layout.textMinX, layout.textMaxX)
    words = layout.words.map(Word.init)
    suraHeaders = layout.suraHeaders.map {
      SuraHeader(sura: Int($0.sura), frame: CGRect($0.frame), ornaments: $0.ornaments.map(Glyphs.init))
    }
    bismillahs = layout.bismillahs.map {
      Bismillah(sura: Int($0.sura), frame: CGRect($0.frame), text: $0.text, ornaments: $0.ornaments.map(Glyphs.init))
    }
  }
}

extension MushafGlyphPageLayout.Glyphs {
  fileprivate init(_ placed: PlacedGlyphs) {
    characters = placed.glyphs
    origin = CGPoint(x: placed.x, y: placed.baseline)
    style = MushafGlyphPageLayout.Style(placed.style)
  }
}

extension MushafGlyphPageLayout.Style {
  fileprivate init(_ style: GlyphStyle) {
    fontSize = style.fontSize
    horizontalScale = style.horizontalScale
    strokeWidth = style.strokeWidth
  }
}

extension MushafGlyphPageLayout.Word {
  fileprivate init(_ placed: PlacedGlyphWord) {
    word = MushafGlyphWord(placed.word)
    line = Int(placed.line)
    frame = CGRect(placed.frame)
    glyphs = placed.glyphs.map(MushafGlyphPageLayout.Glyphs.init)
  }
}

extension MushafGlyphWord {
  fileprivate init(_ word: GlyphWord) {
    sura = Int(word.sura)
    ayah = Int(word.ayah)
    self.word = Int(word.word)
    isAyahEnd = word.isAyahEnd
    glyphs = word.glyphs
    text = word.text
  }
}

extension CGRect {
  fileprivate init(_ rect: GlyphRect) {
    self.init(x: rect.x, y: rect.y, width: rect.width, height: rect.height)
  }
}
