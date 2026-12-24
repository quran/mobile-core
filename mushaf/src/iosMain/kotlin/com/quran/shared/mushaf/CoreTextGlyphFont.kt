@file:OptIn(ExperimentalForeignApi::class)

package com.quran.shared.mushaf

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.useContents
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFAttributedStringCreate
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFRangeMake
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGGlyphVar
import platform.CoreGraphics.CGMutablePathRef
import platform.CoreGraphics.CGPathAddCurveToPoint
import platform.CoreGraphics.CGPathAddLineToPoint
import platform.CoreGraphics.CGPathAddQuadCurveToPoint
import platform.CoreGraphics.CGPathApply
import platform.CoreGraphics.CGPathCloseSubpath
import platform.CoreGraphics.CGPathCreateMutable
import platform.CoreGraphics.CGPathElement
import platform.CoreGraphics.CGPathElementType
import platform.CoreGraphics.CGPathGetPathBoundingBox
import platform.CoreGraphics.CGPathMoveToPoint
import platform.CoreGraphics.CGPathRelease
import platform.CoreGraphics.CGPoint
import platform.CoreText.CTFontCreatePathForGlyph
import platform.CoreText.CTFontCreateWithFontDescriptor
import platform.CoreText.CTFontGetGlyphsForCharacters
import platform.CoreText.CTFontManagerCreateFontDescriptorFromData
import platform.CoreText.CTFontRef
import platform.CoreText.CTLineCreateWithAttributedString
import platform.CoreText.CTLineGetGlyphRuns
import platform.CoreText.CTLineGetTypographicBounds
import platform.CoreText.CTLineRef
import platform.CoreText.CTRunGetAttributes
import platform.CoreText.CTRunGetGlyphCount
import platform.CoreText.CTRunGetGlyphs
import platform.CoreText.CTRunGetPositions
import platform.CoreText.CTRunRef
import platform.CoreText.kCTFontAttributeName
import platform.CoreText.kCTWritingDirectionAttributeName
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.dataWithContentsOfFile
import platform.darwin.UniCharVar
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

/** Measures a font with CoreText. The font isn't registered with the system, so pages never clash over names. */
internal class CoreTextGlyphFont(path: String) : GlyphFont {
    private val font: CTFontRef = loadFont(path)

    @OptIn(ExperimentalNativeApi::class)
    @Suppress("unused")
    private val cleaner = createCleaner(font) { CFRelease(it) }

    override fun measure(glyphs: String): GlyphExtent = withLine(glyphs) { line ->
        val width = CTLineGetTypographicBounds(line, null, null, null)
        val ink = inkBox(line)
        GlyphExtent(
            width = width / MEASURING_SIZE,
            inkLeft = -(ink?.minX ?: 0.0) / MEASURING_SIZE,
            inkRight = ((ink?.maxX ?: 0.0) - width) / MEASURING_SIZE
        )
    }

    override fun inkBox(glyphs: String): InkBox {
        // CoreText would draw the characters it lacks with another font, as something else.
        if (!hasGlyphs(glyphs)) {
            throw GlyphPageException("The font lacks glyphs")
        }
        return withLine(glyphs) { line ->
            val ink = inkBox(line) ?: throw GlyphPageException("The ornaments font has empty glyphs")
            InkBox(ink.minX / MEASURING_SIZE, ink.minY / MEASURING_SIZE, ink.maxX / MEASURING_SIZE, ink.maxY / MEASURING_SIZE)
        }
    }

    private fun hasGlyphs(characters: String): Boolean = memScoped {
        val codes = allocArray<UniCharVar>(characters.length)
        characters.forEachIndexed { index, character -> codes[index] = character.code.toUShort() }
        CTFontGetGlyphsForCharacters(font, codes, allocArray<CGGlyphVar>(characters.length), characters.length.toLong())
    }

    private fun <T> withLine(glyphs: String, measure: (CTLineRef) -> T): T {
        val line = createLine(glyphs)
        try {
            return measure(line)
        } finally {
            CFRelease(line)
        }
    }

    private fun createLine(glyphs: String): CTLineRef {
        @Suppress("CAST_NEVER_SUCCEEDS")
        val string = CFBridgingRetain(glyphs as NSString)
        val attributes = CFDictionaryCreateMutable(null, 1, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        CFDictionarySetValue(attributes, kCTFontAttributeName, font)
        val direction = CFBridgingRetain(listOf(RIGHT_TO_LEFT_OVERRIDE))
        if (glyphs.any { it in ARABIC }) {
            CFDictionarySetValue(attributes, kCTWritingDirectionAttributeName, direction)
        }
        val attributed = CFAttributedStringCreate(null, string?.reinterpret(), attributes)
        try {
            return checkNotNull(CTLineCreateWithAttributedString(attributed))
        } finally {
            listOf(string, attributes, direction, attributed).forEach { if (it != null) CFRelease(it) }
        }
    }

    /** The box of the ink of a line's glyphs, or null when they draw nothing. */
    private fun inkBox(line: CTLineRef): InkBox? = memScoped {
        val runs = CTLineGetGlyphRuns(line)
        (0 until CFArrayGetCount(runs)).flatMap { index ->
            val run: CTRunRef = checkNotNull(CFArrayGetValueAtIndex(runs, index)).reinterpret()
            // Not always this font: CoreText draws characters it lacks, such as the space of Madani 1421, with another.
            val runFont: CTFontRef =
                checkNotNull(CFDictionaryGetValue(CTRunGetAttributes(run), kCTFontAttributeName)).reinterpret()
            val count = CTRunGetGlyphCount(run)
            val glyphs = allocArray<CGGlyphVar>(count)
            val positions = allocArray<CGPoint>(count)
            CTRunGetGlyphs(run, CFRangeMake(0, count), glyphs)
            CTRunGetPositions(run, CFRangeMake(0, count), positions)
            (0 until count).mapNotNull { glyph ->
                val (x, y) = positions[glyph].run { x to y }
                inkBox(contours(glyphs[glyph], runFont), MEASURING_SIZE)
                    ?.let { InkBox(it.minX + x, it.minY + y, it.maxX + x, it.maxY + y) }
            }
        }.union()
    }

    /** The boxes of a glyph's contours. */
    private fun contours(glyph: UShort, font: CTFontRef): List<InkBox> {
        val path = CTFontCreatePathForGlyph(font, glyph, null) ?: return emptyList()
        val collector = ContourCollector()
        val reference = StableRef.create(collector)
        try {
            CGPathApply(path, reference.asCPointer(), staticCFunction { info, element ->
                info!!.asStableRef<ContourCollector>().get().add(element!!.pointed)
            })
            return collector.finish()
        } finally {
            reference.dispose()
            CFRelease(path)
        }
    }

    private companion object {
        /** Large, because CoreText rounds advances at small sizes. */
        const val MEASURING_SIZE = 100.0

        /**
         * The characters of text, not of the glyph codes of the other fonts. A text font draws some of its marks and rings with
         * private characters. Those run from the left by themselves, which splits a word and moves its marks off its letters.
         */
        val ARABIC = '\u0600'..'\u06FF'

        /** `kCTWritingDirectionOverride` with `NSWritingDirectionRightToLeft`. */
        const val RIGHT_TO_LEFT_OVERRIDE = 3

        fun loadFont(path: String): CTFontRef {
            val data = NSData.dataWithContentsOfFile(path) ?: throw GlyphPageException("No page font at $path")
            val retained = CFBridgingRetain(data)
            try {
                val descriptor = CTFontManagerCreateFontDescriptorFromData(retained?.reinterpret())
                    ?: throw GlyphPageException("Not a font: $path")
                try {
                    return checkNotNull(CTFontCreateWithFontDescriptor(descriptor, MEASURING_SIZE, null))
                } finally {
                    CFRelease(descriptor)
                }
            } finally {
                if (retained != null) CFRelease(retained)
            }
        }
    }
}

/** Splits a path into its contours and measures each. */
private class ContourCollector {
    private val boxes = mutableListOf<InkBox>()
    private var contour: CGMutablePathRef? = null

    fun add(element: CGPathElement) {
        val points = checkNotNull(element.points)
        when (element.type) {
            CGPathElementType.kCGPathElementMoveToPoint -> {
                closeContour()
                contour = CGPathCreateMutable().also { CGPathMoveToPoint(it, null, points[0].x, points[0].y) }
            }
            CGPathElementType.kCGPathElementAddLineToPoint ->
                CGPathAddLineToPoint(contour, null, points[0].x, points[0].y)
            CGPathElementType.kCGPathElementAddQuadCurveToPoint ->
                CGPathAddQuadCurveToPoint(contour, null, points[0].x, points[0].y, points[1].x, points[1].y)
            CGPathElementType.kCGPathElementAddCurveToPoint ->
                CGPathAddCurveToPoint(
                    contour, null, points[0].x, points[0].y, points[1].x, points[1].y, points[2].x, points[2].y
                )
            CGPathElementType.kCGPathElementCloseSubpath -> CGPathCloseSubpath(contour)
        }
    }

    fun finish(): List<InkBox> {
        closeContour()
        return boxes
    }

    private fun closeContour() {
        val path = contour ?: return
        // The box of the drawn curves, not of their control points.
        CGPathGetPathBoundingBox(path).useContents {
            boxes += InkBox(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
        }
        CGPathRelease(path)
        contour = null
    }
}
