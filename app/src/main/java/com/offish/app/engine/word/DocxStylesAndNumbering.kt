package com.offish.app.engine.word

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Reader
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

private const val COLOR_BLACK = 0xFF000000.toInt()
private const val COLOR_TRANSPARENT = 0

data class BorderSpec(
    val style: String = "none",
    val widthPt: Float = 0.5f,
    val color: Int = COLOR_BLACK,
    val isVisible: Boolean = false
)

data class TableBordersSpec(
    val top: BorderSpec? = null,
    val left: BorderSpec? = null,
    val bottom: BorderSpec? = null,
    val right: BorderSpec? = null,
    val insideH: BorderSpec? = null,
    val insideV: BorderSpec? = null
)

data class CellMarginsSpec(
    val top: Float? = null,
    val bottom: Float? = null,
    val left: Float? = null,
    val right: Float? = null
)

data class ResolvedStyle(
    val styleId: String,
    val type: String, // paragraph, character, table
    val basedOn: String? = null,
    val alignment: String? = null,
    val spaceBeforePt: Float? = null,
    val spaceAfterPt: Float? = null,
    val lineSpacingMult: Float? = null,
    val lineSpacingExactPt: Float? = null,
    val indentLeftPt: Float? = null,
    val firstLineIndentPt: Float? = null,
    val numId: Int? = null,
    val ilvl: Int? = null,
    val fontName: String? = null,
    val fontSizePt: Float? = null,
    val isBold: Boolean? = null,
    val isItalic: Boolean? = null,
    val isUnderline: Boolean? = null,
    val isStrike: Boolean? = null,
    val fontColor: Int? = null,
    val tableBorders: TableBordersSpec? = null,
    val cellMargins: CellMarginsSpec? = null,
    val firstRowFillColor: Int? = null,
    val firstRowBold: Boolean? = null,
    val firstRowTextColor: Int? = null
)

data class DocDefaults(
    val fontName: String? = null,
    val fontSizePt: Float = 11f,
    val fontColor: Int = COLOR_BLACK,
    val spaceBeforePt: Float = 0f,
    val spaceAfterPt: Float = 6f,
    val lineSpacingMult: Float = 1.15f
)

data class DocxStylesBundle(
    val defaults: DocDefaults = DocDefaults(),
    val styles: Map<String, ResolvedStyle> = emptyMap(),
    val themeColors: Map<String, Int> = emptyMap()
) {
    fun getResolvedStyle(styleId: String?): ResolvedStyle? {
        if (styleId.isNullOrBlank()) return null
        return styles[styleId]
            ?: styles.entries.firstOrNull { it.key.equals(styleId, ignoreCase = true) }?.value
    }
}

data class NumberingLevel(
    val ilvl: Int,
    val numFmt: String = "bullet",
    val lvlText: String = "•",
    val start: Int = 1,
    val indentLeftPt: Float = 36f,
    val hangingPt: Float = 18f,
    val fontName: String? = null
)

data class DocxNumberingBundle(
    val abstractNums: Map<Int, Map<Int, NumberingLevel>> = emptyMap(),
    val numToAbstract: Map<Int, Int> = emptyMap(),
    val startOverrides: Map<Pair<Int, Int>, Int> = emptyMap()
)

class NumberingTracker(private val bundle: DocxNumberingBundle) {
    private val counters = mutableMapOf<Pair<Int, Int>, Int>()

    fun nextLabel(numId: Int, ilvl: Int): Pair<String, NumberingLevel?> {
        if (numId <= 0) return "" to null
        val abstractId = bundle.numToAbstract[numId]
        val levels = abstractId?.let { bundle.abstractNums[it] }
        val level = levels?.get(ilvl) ?: levels?.get(0)

        if (level == null) {
            return "•" to null
        }

        // Reset deeper levels when advancing an outer level
        val keysToReset = counters.keys.filter { it.first == numId && it.second > ilvl }
        for (k in keysToReset) {
            counters.remove(k)
        }

        val key = numId to ilvl
        val startVal = bundle.startOverrides[key] ?: level.start
        val currentVal = (counters[key]?.plus(1)) ?: startVal
        counters[key] = currentVal

        if (level.numFmt == "none") return "" to level

        if (level.numFmt == "bullet") {
            val rawGlyph = DocxSymbolMapper.normalizeRunText(level.lvlText, level.fontName).trim()
            val glyph = if (rawGlyph.isEmpty()) "•" else rawGlyph
            return glyph to level
        }

        var formatted = level.lvlText
        for (lvlIdx in 0..8) {
            val token = "%${lvlIdx + 1}"
            if (formatted.contains(token)) {
                val refLevel = levels?.get(lvlIdx)
                val refFmt = refLevel?.numFmt ?: level.numFmt
                val refCount = if (lvlIdx == ilvl) {
                    currentVal
                } else {
                    counters[numId to lvlIdx] ?: bundle.startOverrides[numId to lvlIdx] ?: refLevel?.start ?: 1
                }
                formatted = formatted.replace(token, formatCounter(refCount, refFmt))
            }
        }
        return formatted.ifBlank { "${currentVal}." } to level
    }

    private fun formatCounter(value: Int, numFmt: String): String {
        val v = value.coerceAtLeast(0)
        return when (numFmt) {
            "decimal" -> v.toString()
            "decimalZero" -> if (v < 10) "0$v" else v.toString()
            "lowerLetter" -> toAlpha(v.coerceAtLeast(1), uppercase = false)
            "upperLetter" -> toAlpha(v.coerceAtLeast(1), uppercase = true)
            "lowerRoman" -> toRoman(v.coerceAtLeast(1)).lowercase(Locale.US)
            "upperRoman" -> toRoman(v.coerceAtLeast(1))
            else -> v.toString()
        }
    }

    private fun toAlpha(num: Int, uppercase: Boolean): String {
        val zeroBased = (num - 1).coerceAtLeast(0)
        val ch = ('a'.code + (zeroBased % 26)).toChar()
        val repeat = (zeroBased / 26) + 1
        val str = ch.toString().repeat(repeat)
        return if (uppercase) str.uppercase(Locale.US) else str
    }

    private fun toRoman(num: Int): String {
        if (num > 3999) return num.toString()
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val romans = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var remaining = num
        val sb = StringBuilder()
        for (i in values.indices) {
            while (remaining >= values[i]) {
                remaining -= values[i]
                sb.append(romans[i])
            }
        }
        return sb.toString()
    }
}

object DocxMetadataParser {

    private const val TWIPS_TO_PT = 1f / 20f

    fun parseThemeColors(themeXml: String?): Map<String, Int> {
        val colors = mutableMapOf<String, Int>()
        if (themeXml.isNullOrBlank()) return colors
        try {
            val parser = createDocxXmlParser(themeXml)
            var currentColorSlot: String? = null
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                val tag = parser.name ?: ""
                val local = tag.substringAfter(':')
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (local) {
                            "dk1", "lt1", "dk2", "lt2",
                            "accent1", "accent2", "accent3", "accent4", "accent5", "accent6",
                            "hlink", "folHlink" -> currentColorSlot = local
                            "srgbClr" -> {
                                val hex = parser.getAttributeValue(null, "val")
                                val parsed = parseHexColor(hex)
                                if (currentColorSlot != null && parsed != null) {
                                    colors[currentColorSlot] = parsed
                                }
                            }
                            "sysClr" -> {
                                val lastClr = parser.getAttributeValue(null, "lastClr")
                                val parsed = parseHexColor(lastClr)
                                if (currentColorSlot != null && parsed != null) {
                                    colors[currentColorSlot] = parsed
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (local == currentColorSlot) {
                            currentColorSlot = null
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) { }
        return colors
    }

    fun parseStyles(stylesXml: String?, themeColors: Map<String, Int> = emptyMap()): DocxStylesBundle {
        if (stylesXml.isNullOrBlank()) {
            return DocxStylesBundle(themeColors = themeColors)
        }

        var defaultFontName: String? = null
        var defaultFontSizePt = 11f
        var defaultFontColor = COLOR_BLACK
        var defaultSpaceBefore = 0f
        var defaultSpaceAfter = 6f
        var defaultLineSpacingMult = 1.15f

        val rawStyles = mutableMapOf<String, ResolvedStyle>()

        try {
            val parser = createDocxXmlParser(stylesXml)

            var inDocDefaults = false
            var inRPrDefault = false
            var inPPrDefault = false
            var currentStyle: MutableStyleBuilder? = null
            var inTblBorders = false
            var inTblCellMar = false
            var currentTblStylePrType: String? = null
            var inRPr = false

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                val tag = parser.name ?: ""
                val inAnyTblStylePr = currentTblStylePrType != null
                val inTblStylePrFirstRow = currentTblStylePrType == "firstRow"
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (tag) {
                            "w:docDefaults" -> inDocDefaults = true
                            "w:rPrDefault" -> inRPrDefault = true
                            "w:pPrDefault" -> inPPrDefault = true
                            "w:style" -> {
                                val id = parser.getAttributeValue(null, "w:styleId")
                                val type = parser.getAttributeValue(null, "w:type") ?: "paragraph"
                                if (!id.isNullOrBlank()) {
                                    currentStyle = MutableStyleBuilder(styleId = id, type = type)
                                }
                            }
                            "w:basedOn" -> {
                                currentStyle?.basedOn = parser.getAttributeValue(null, "w:val")
                            }
                            "w:tblStylePr" -> {
                                currentTblStylePrType = parser.getAttributeValue(null, "w:type") ?: "other"
                            }
                            "w:rPr" -> inRPr = true
                            "w:tblBorders" -> inTblBorders = true
                            "w:tblCellMar" -> inTblCellMar = true
                            "w:rFonts" -> {
                                val ascii = parser.getAttributeValue(null, "w:ascii")
                                    ?: parser.getAttributeValue(null, "w:hAnsi")
                                    ?: parser.getAttributeValue(null, "w:cs")
                                if (inDocDefaults && inRPrDefault && ascii != null) {
                                    defaultFontName = ascii
                                } else if (!inAnyTblStylePr && ascii != null) {
                                    currentStyle?.fontName = ascii
                                }
                            }
                            "w:sz" -> {
                                val halfPt = parser.getAttributeValue(null, "w:val")?.toFloatOrNull()
                                if (halfPt != null) {
                                    val pt = (halfPt / 2f).coerceIn(4f, 96f)
                                    if (inDocDefaults && inRPrDefault) {
                                        defaultFontSizePt = pt
                                    } else if (!inAnyTblStylePr) {
                                        currentStyle?.fontSizePt = pt
                                    }
                                }
                            }
                            "w:color" -> {
                                val c = resolveColorAttr(
                                    parser.getAttributeValue(null, "w:val"),
                                    parser.getAttributeValue(null, "w:themeColor"),
                                    themeColors
                                )
                                if (c != null) {
                                    if (inDocDefaults && inRPrDefault) {
                                        defaultFontColor = c
                                    } else if (inTblStylePrFirstRow) {
                                        currentStyle?.firstRowTextColor = c
                                    } else if (!inAnyTblStylePr) {
                                        currentStyle?.fontColor = c
                                    }
                                }
                            }
                            "w:b" -> {
                                val bVal = parseOnOff(parser.getAttributeValue(null, "w:val"))
                                if (inTblStylePrFirstRow) {
                                    currentStyle?.firstRowBold = bVal
                                } else if (inRPr && !inAnyTblStylePr) {
                                    currentStyle?.isBold = bVal
                                }
                            }
                            "w:i" -> {
                                if (inRPr && !inAnyTblStylePr) {
                                    currentStyle?.isItalic = parseOnOff(parser.getAttributeValue(null, "w:val"))
                                }
                            }
                            "w:u" -> {
                                val uVal = parser.getAttributeValue(null, "w:val")
                                if (inRPr && !inAnyTblStylePr) {
                                    currentStyle?.isUnderline = (uVal == null || (uVal != "none" && uVal != "0" && uVal != "false"))
                                }
                            }
                            "w:strike" -> {
                                if (inRPr && !inAnyTblStylePr) {
                                    currentStyle?.isStrike = parseOnOff(parser.getAttributeValue(null, "w:val"))
                                }
                            }
                            "w:jc" -> {
                                val jc = parser.getAttributeValue(null, "w:val")
                                if (!inAnyTblStylePr && jc != null && currentStyle?.type != "table") {
                                    currentStyle?.alignment = jc
                                }
                            }
                            "w:spacing" -> {
                                val before = parser.getAttributeValue(null, "w:before")?.toFloatOrNull()
                                val after = parser.getAttributeValue(null, "w:after")?.toFloatOrNull()
                                val line = parser.getAttributeValue(null, "w:line")?.toFloatOrNull()
                                val lineRule = parser.getAttributeValue(null, "w:lineRule") ?: "auto"
                                val mult = if (line != null && (lineRule == "auto" || lineRule.isBlank())) {
                                    (line / 240f).coerceIn(0.85f, 3.0f)
                                } else null
                                val exactPt = if (line != null && (lineRule == "exact" || lineRule == "atLeast")) {
                                    (line * TWIPS_TO_PT).coerceIn(8f, 96f)
                                } else null

                                if (inDocDefaults && inPPrDefault) {
                                    if (before != null) defaultSpaceBefore = before * TWIPS_TO_PT
                                    if (after != null) defaultSpaceAfter = after * TWIPS_TO_PT
                                    if (mult != null) defaultLineSpacingMult = mult
                                } else if (!inAnyTblStylePr) {
                                    if (before != null) currentStyle?.spaceBeforePt = before * TWIPS_TO_PT
                                    if (after != null) currentStyle?.spaceAfterPt = after * TWIPS_TO_PT
                                    if (mult != null) currentStyle?.lineSpacingMult = mult
                                    if (exactPt != null) currentStyle?.lineSpacingExactPt = exactPt
                                }
                            }
                            "w:ind" -> {
                                if (!inAnyTblStylePr) {
                                    val left = (parser.getAttributeValue(null, "w:left")
                                        ?: parser.getAttributeValue(null, "w:start"))?.toFloatOrNull()
                                    val firstLine = parser.getAttributeValue(null, "w:firstLine")?.toFloatOrNull()
                                    val hanging = parser.getAttributeValue(null, "w:hanging")?.toFloatOrNull()
                                    if (left != null) currentStyle?.indentLeftPt = (left * TWIPS_TO_PT).coerceAtLeast(0f)
                                    if (firstLine != null) currentStyle?.firstLineIndentPt = firstLine * TWIPS_TO_PT
                                    else if (hanging != null) currentStyle?.firstLineIndentPt = -(hanging * TWIPS_TO_PT)
                                }
                            }
                            "w:numId" -> {
                                if (!inAnyTblStylePr) currentStyle?.numId = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                            }
                            "w:ilvl" -> {
                                if (!inAnyTblStylePr) currentStyle?.ilvl = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                            }
                            "w:shd" -> {
                                if (inTblStylePrFirstRow) {
                                    val fill = resolveColorAttr(
                                        parser.getAttributeValue(null, "w:fill"),
                                        parser.getAttributeValue(null, "w:themeFill"),
                                        themeColors
                                    )
                                    if (fill != null) currentStyle?.firstRowFillColor = fill
                                }
                            }
                            "w:top", "w:left", "w:start", "w:bottom", "w:right", "w:end", "w:insideH", "w:insideV" -> {
                                val norm = when (tag) {
                                    "w:start" -> "w:left"
                                    "w:end" -> "w:right"
                                    else -> tag
                                }
                                if (inTblBorders && !inAnyTblStylePr && currentStyle != null) {
                                    val b = parseBorderTag(parser, themeColors)
                                    when (norm) {
                                        "w:top" -> currentStyle.borderTop = b
                                        "w:left" -> currentStyle.borderLeft = b
                                        "w:bottom" -> currentStyle.borderBottom = b
                                        "w:right" -> currentStyle.borderRight = b
                                        "w:insideH" -> currentStyle.borderInsideH = b
                                        "w:insideV" -> currentStyle.borderInsideV = b
                                    }
                                } else if (inTblCellMar && !inAnyTblStylePr && currentStyle != null) {
                                    val w = parser.getAttributeValue(null, "w:w")?.toFloatOrNull()
                                    val pt = w?.times(TWIPS_TO_PT)
                                    if (pt != null) {
                                        when (norm) {
                                            "w:top" -> currentStyle.marTop = pt
                                            "w:bottom" -> currentStyle.marBottom = pt
                                            "w:left" -> currentStyle.marLeft = pt
                                            "w:right" -> currentStyle.marRight = pt
                                        }
                                    }
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        when (tag) {
                            "w:docDefaults" -> inDocDefaults = false
                            "w:rPrDefault" -> inRPrDefault = false
                            "w:pPrDefault" -> inPPrDefault = false
                            "w:rPr" -> inRPr = false
                            "w:tblBorders" -> inTblBorders = false
                            "w:tblCellMar" -> inTblCellMar = false
                            "w:tblStylePr" -> currentTblStylePrType = null
                            "w:style" -> {
                                currentStyle?.let { b ->
                                    rawStyles[b.styleId] = b.build()
                                }
                                currentStyle = null
                            }
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) { }

        // Resolve basedOn inheritance chains
        val resolved = mutableMapOf<String, ResolvedStyle>()
        for ((id, _) in rawStyles) {
            resolveInheritance(id, rawStyles, resolved, mutableSetOf())?.let {
                resolved[id] = it
            }
        }

        // Inject built-in TableGrid fallback if referenced by document but omitted from styles.xml
        if (!resolved.containsKey("TableGrid")) {
            val gridEdge = BorderSpec("single", 0.5f, COLOR_BLACK, isVisible = true)
            resolved["TableGrid"] = ResolvedStyle(
                styleId = "TableGrid",
                type = "table",
                tableBorders = TableBordersSpec(
                    top = gridEdge, left = gridEdge, bottom = gridEdge, right = gridEdge,
                    insideH = gridEdge, insideV = gridEdge
                ),
                cellMargins = CellMarginsSpec(top = 2.5f, bottom = 2.5f, left = 5.4f, right = 5.4f)
            )
        }

        return DocxStylesBundle(
            defaults = DocDefaults(
                fontName = defaultFontName,
                fontSizePt = defaultFontSizePt,
                fontColor = defaultFontColor,
                spaceBeforePt = defaultSpaceBefore,
                spaceAfterPt = defaultSpaceAfter,
                lineSpacingMult = defaultLineSpacingMult
            ),
            styles = resolved,
            themeColors = themeColors
        )
    }

    private fun resolveInheritance(
        styleId: String,
        raw: Map<String, ResolvedStyle>,
        cache: MutableMap<String, ResolvedStyle>,
        visiting: MutableSet<String>
    ): ResolvedStyle? {
        cache[styleId]?.let { return it }
        val self = raw[styleId] ?: return null
        if (!visiting.add(styleId)) return self

        val parentId = self.basedOn
        val parent = if (!parentId.isNullOrBlank()) {
            val exactParentKey = raw.keys.firstOrNull { it.equals(parentId, ignoreCase = true) }
            exactParentKey?.let { resolveInheritance(it, raw, cache, visiting) }
        } else null

        val merged = if (parent == null) {
            self
        } else {
            ResolvedStyle(
                styleId = self.styleId,
                type = self.type,
                basedOn = self.basedOn,
                alignment = self.alignment ?: parent.alignment,
                spaceBeforePt = self.spaceBeforePt ?: parent.spaceBeforePt,
                spaceAfterPt = self.spaceAfterPt ?: parent.spaceAfterPt,
                lineSpacingMult = self.lineSpacingMult ?: parent.lineSpacingMult,
                lineSpacingExactPt = self.lineSpacingExactPt ?: parent.lineSpacingExactPt,
                indentLeftPt = self.indentLeftPt ?: parent.indentLeftPt,
                firstLineIndentPt = self.firstLineIndentPt ?: parent.firstLineIndentPt,
                numId = self.numId ?: parent.numId,
                ilvl = self.ilvl ?: parent.ilvl,
                fontName = self.fontName ?: parent.fontName,
                fontSizePt = self.fontSizePt ?: parent.fontSizePt,
                isBold = self.isBold ?: parent.isBold,
                isItalic = self.isItalic ?: parent.isItalic,
                isUnderline = self.isUnderline ?: parent.isUnderline,
                isStrike = self.isStrike ?: parent.isStrike,
                fontColor = self.fontColor ?: parent.fontColor,
                tableBorders = mergeTableBorders(parent.tableBorders, self.tableBorders),
                cellMargins = mergeCellMargins(parent.cellMargins, self.cellMargins),
                firstRowFillColor = self.firstRowFillColor ?: parent.firstRowFillColor,
                firstRowBold = self.firstRowBold ?: parent.firstRowBold,
                firstRowTextColor = self.firstRowTextColor ?: parent.firstRowTextColor
            )
        }
        visiting.remove(styleId)
        cache[styleId] = merged
        return merged
    }

    fun mergeTableBorders(base: TableBordersSpec?, override: TableBordersSpec?): TableBordersSpec? {
        if (base == null) return override
        if (override == null) return base
        return TableBordersSpec(
            top = override.top ?: base.top,
            left = override.left ?: base.left,
            bottom = override.bottom ?: base.bottom,
            right = override.right ?: base.right,
            insideH = override.insideH ?: base.insideH,
            insideV = override.insideV ?: base.insideV
        )
    }

    private fun mergeCellMargins(base: CellMarginsSpec?, override: CellMarginsSpec?): CellMarginsSpec? {
        if (base == null) return override
        if (override == null) return base
        return CellMarginsSpec(
            top = override.top ?: base.top,
            bottom = override.bottom ?: base.bottom,
            left = override.left ?: base.left,
            right = override.right ?: base.right
        )
    }

    fun parseNumbering(numberingXml: String?): DocxNumberingBundle {
        if (numberingXml.isNullOrBlank()) return DocxNumberingBundle()

        val abstractNums = mutableMapOf<Int, MutableMap<Int, NumberingLevel>>()
        val numToAbstract = mutableMapOf<Int, Int>()
        val startOverrides = mutableMapOf<Pair<Int, Int>, Int>()

        try {
            val parser = createDocxXmlParser(numberingXml)

            var curAbstractId: Int? = null
            var curIlvl: Int? = null
            var curFmt = "bullet"
            var curText = "•"
            var curStart = 1
            var curIndentLeft = 36f
            var curHanging = 18f
            var curFont: String? = null

            var curNumId: Int? = null
            var curOverrideIlvl: Int? = null

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                val tag = parser.name ?: ""
                when (event) {
                    XmlPullParser.START_TAG -> {
                        when (tag) {
                            "w:abstractNum" -> {
                                curAbstractId = parser.getAttributeValue(null, "w:abstractNumId")?.toIntOrNull()
                                if (curAbstractId != null) {
                                    abstractNums.putIfAbsent(curAbstractId, mutableMapOf())
                                }
                            }
                            "w:lvl" -> {
                                curIlvl = parser.getAttributeValue(null, "w:ilvl")?.toIntOrNull()
                                curFmt = "bullet"
                                curText = "•"
                                curStart = 1
                                val lvl = curIlvl ?: 0
                                curIndentLeft = (lvl + 1) * 36f
                                curHanging = 18f
                                curFont = null
                            }
                            "w:start" -> {
                                parser.getAttributeValue(null, "w:val")?.toIntOrNull()?.let { curStart = it }
                            }
                            "w:numFmt" -> {
                                parser.getAttributeValue(null, "w:val")?.let { curFmt = it }
                            }
                            "w:lvlText" -> {
                                parser.getAttributeValue(null, "w:val")?.let { curText = it }
                            }
                            "w:ind" -> {
                                val left = parser.getAttributeValue(null, "w:left")?.toFloatOrNull()
                                val hanging = parser.getAttributeValue(null, "w:hanging")?.toFloatOrNull()
                                if (left != null) curIndentLeft = (left * TWIPS_TO_PT).coerceIn(0f, 180f)
                                if (hanging != null) curHanging = (hanging * TWIPS_TO_PT).coerceIn(0f, 72f)
                            }
                            "w:rFonts" -> {
                                curFont = parser.getAttributeValue(null, "w:ascii")
                                    ?: parser.getAttributeValue(null, "w:hAnsi")
                                    ?: curFont
                            }
                            "w:num" -> {
                                curNumId = parser.getAttributeValue(null, "w:numId")?.toIntOrNull()
                            }
                            "w:abstractNumId" -> {
                                val absId = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                                val nId = curNumId
                                if (nId != null && absId != null) {
                                    numToAbstract[nId] = absId
                                }
                            }
                            "w:lvlOverride" -> {
                                curOverrideIlvl = parser.getAttributeValue(null, "w:ilvl")?.toIntOrNull()
                            }
                            "w:startOverride" -> {
                                val nId = curNumId
                                val oIlvl = curOverrideIlvl
                                val valStart = parser.getAttributeValue(null, "w:val")?.toIntOrNull()
                                if (nId != null && oIlvl != null && valStart != null) {
                                    startOverrides[nId to oIlvl] = valStart
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        when (tag) {
                            "w:lvl" -> {
                                val absId = curAbstractId
                                val lvl = curIlvl
                                if (absId != null && lvl != null) {
                                    abstractNums[absId]?.put(
                                        lvl,
                                        NumberingLevel(
                                            ilvl = lvl,
                                            numFmt = curFmt,
                                            lvlText = curText,
                                            start = curStart,
                                            indentLeftPt = curIndentLeft,
                                            hangingPt = curHanging,
                                            fontName = curFont
                                        )
                                    )
                                }
                                curIlvl = null
                            }
                            "w:abstractNum" -> curAbstractId = null
                            "w:lvlOverride" -> curOverrideIlvl = null
                            "w:num" -> curNumId = null
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) { }

        return DocxNumberingBundle(
            abstractNums = abstractNums,
            numToAbstract = numToAbstract,
            startOverrides = startOverrides
        )
    }

    fun parseBorderTag(parser: XmlPullParser, themeColors: Map<String, Int>): BorderSpec {
        val style = parser.getAttributeValue(null, "w:val")?.lowercase(Locale.US) ?: "single"
        if (style == "none" || style == "nil") {
            return BorderSpec(style = style, widthPt = 0f, color = COLOR_TRANSPARENT, isVisible = false)
        }
        val szEighths = parser.getAttributeValue(null, "w:sz")?.toFloatOrNull() ?: 4f
        val widthPt = (szEighths / 8f).coerceIn(0.45f, 6f)
        val color = resolveColorAttr(
            parser.getAttributeValue(null, "w:color"),
            parser.getAttributeValue(null, "w:themeColor"),
            themeColors
        ) ?: COLOR_BLACK
        return BorderSpec(style = style, widthPt = widthPt, color = color, isVisible = true)
    }

    fun resolveColorAttr(
        hexVal: String?,
        themeVal: String? = null,
        themeColors: Map<String, Int> = emptyMap()
    ): Int? {
        if (!hexVal.isNullOrBlank() && !hexVal.equals("auto", ignoreCase = true)) {
            parseHexColor(hexVal)?.let { return it }
        }
        if (!themeVal.isNullOrBlank()) {
            val mappedThemeKey = when (themeVal) {
                "text1" -> "dk1"
                "background1" -> "lt1"
                "text2" -> "dk2"
                "background2" -> "lt2"
                else -> themeVal
            }
            themeColors[mappedThemeKey]?.let { return it }
        }
        return null
    }

    fun parseHexColor(rawHex: String?): Int? {
        if (rawHex.isNullOrBlank()) return null
        val cleaned = rawHex.trim().removePrefix("#")
        if (cleaned.length != 6 && cleaned.length != 8) return null
        val value = cleaned.toLongOrNull(16) ?: return null
        return if (cleaned.length == 6) {
            (0xFF000000L or value).toInt()
        } else {
            value.toInt()
        }
    }

    fun parseOnOff(attrVal: String?): Boolean {
        if (attrVal == null) return true
        return !(attrVal == "0" || attrVal.equals("false", ignoreCase = true) || attrVal.equals("off", ignoreCase = true))
    }

    private class MutableStyleBuilder(
        val styleId: String,
        val type: String
    ) {
        var basedOn: String? = null
        var alignment: String? = null
        var spaceBeforePt: Float? = null
        var spaceAfterPt: Float? = null
        var lineSpacingMult: Float? = null
        var lineSpacingExactPt: Float? = null
        var indentLeftPt: Float? = null
        var firstLineIndentPt: Float? = null
        var numId: Int? = null
        var ilvl: Int? = null
        var fontName: String? = null
        var fontSizePt: Float? = null
        var isBold: Boolean? = null
        var isItalic: Boolean? = null
        var isUnderline: Boolean? = null
        var isStrike: Boolean? = null
        var fontColor: Int? = null
        var borderTop: BorderSpec? = null
        var borderLeft: BorderSpec? = null
        var borderBottom: BorderSpec? = null
        var borderRight: BorderSpec? = null
        var borderInsideH: BorderSpec? = null
        var borderInsideV: BorderSpec? = null
        var marTop: Float? = null
        var marBottom: Float? = null
        var marLeft: Float? = null
        var marRight: Float? = null
        var firstRowFillColor: Int? = null
        var firstRowBold: Boolean? = null
        var firstRowTextColor: Int? = null

        fun build(): ResolvedStyle {
            val tblBorders = if (
                borderTop != null || borderLeft != null || borderBottom != null ||
                borderRight != null || borderInsideH != null || borderInsideV != null
            ) {
                TableBordersSpec(borderTop, borderLeft, borderBottom, borderRight, borderInsideH, borderInsideV)
            } else null

            val margins = if (marTop != null || marBottom != null || marLeft != null || marRight != null) {
                CellMarginsSpec(marTop, marBottom, marLeft, marRight)
            } else null

            return ResolvedStyle(
                styleId = styleId,
                type = type,
                basedOn = basedOn,
                alignment = alignment,
                spaceBeforePt = spaceBeforePt,
                spaceAfterPt = spaceAfterPt,
                lineSpacingMult = lineSpacingMult,
                lineSpacingExactPt = lineSpacingExactPt,
                indentLeftPt = indentLeftPt,
                firstLineIndentPt = firstLineIndentPt,
                numId = numId,
                ilvl = ilvl,
                fontName = fontName,
                fontSizePt = fontSizePt,
                isBold = isBold,
                isItalic = isItalic,
                isUnderline = isUnderline,
                isStrike = isStrike,
                fontColor = fontColor,
                tableBorders = tblBorders,
                cellMargins = margins,
                firstRowFillColor = firstRowFillColor,
                firstRowBold = firstRowBold,
                firstRowTextColor = firstRowTextColor
            )
        }
    }
}

/**
 * Uses Android's fast streaming XmlPullParser on device, and seamlessly falls back
 * to a JDK DOM-backed XmlPullParser when running plain JVM unit tests without Robolectric.
 */
internal fun createDocxXmlParser(xml: String): XmlPullParser {
    return try {
        XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(StringReader(xml))
        }
    } catch (_: RuntimeException) {
        DomXmlPullParser(xml)
    }
}

private class DomXmlPullParser(xml: String) : XmlPullParser {
    private data class Event(val type: Int, val element: Element?)

    private val events: List<Event>
    private var cursor = 0

    init {
        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            try {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            } catch (_: Exception) { }
        }
        val doc = dbf.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val list = mutableListOf<Event>()
        list.add(Event(XmlPullParser.START_DOCUMENT, null))
        fun walk(el: Element) {
            list.add(Event(XmlPullParser.START_TAG, el))
            val children = el.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE && child is Element) {
                    walk(child)
                }
            }
            list.add(Event(XmlPullParser.END_TAG, el))
        }
        doc.documentElement?.let { walk(it) }
        list.add(Event(XmlPullParser.END_DOCUMENT, null))
        events = list
    }

    override fun getEventType(): Int = events.getOrNull(cursor)?.type ?: XmlPullParser.END_DOCUMENT

    override fun getName(): String? = events.getOrNull(cursor)?.element?.tagName

    override fun getAttributeValue(namespace: String?, name: String?): String? {
        if (name == null) return null
        val el = events.getOrNull(cursor)?.element ?: return null
        return el.getAttributeNode(name)?.value
    }

    override fun next(): Int {
        if (cursor < events.lastIndex) cursor++
        return eventType
    }

    override fun nextText(): String {
        val cur = events.getOrNull(cursor) ?: return ""
        if (cur.type != XmlPullParser.START_TAG || cur.element == null) return ""
        val targetEl = cur.element
        val text = targetEl.textContent ?: ""
        // Advance cursor to matching END_TAG
        var idx = cursor + 1
        while (idx < events.size) {
            if (events[idx].type == XmlPullParser.END_TAG && events[idx].element === targetEl) {
                cursor = idx
                break
            }
            idx++
        }
        return text
    }

    override fun setFeature(name: String?, state: Boolean) {}
    override fun getFeature(name: String?): Boolean = false
    override fun setProperty(name: String?, value: Any?) {}
    override fun getProperty(name: String?): Any? = null
    override fun setInput(`in`: Reader?) {}
    override fun setInput(inputStream: java.io.InputStream?, inputEncoding: String?) {}
    override fun getInputEncoding(): String? = "UTF-8"
    override fun defineEntityReplacementText(entityName: String?, replacementText: String?) {}
    override fun getNamespaceCount(depth: Int): Int = 0
    override fun getNamespacePrefix(pos: Int): String? = null
    override fun getNamespaceUri(pos: Int): String? = null
    override fun getNamespace(prefix: String?): String? = null
    override fun getDepth(): Int = 0
    override fun getPositionDescription(): String = ""
    override fun getLineNumber(): Int = -1
    override fun getColumnNumber(): Int = -1
    override fun isWhitespace(): Boolean = false
    override fun getText(): String = ""
    override fun getTextCharacters(holderForStartAndLength: IntArray?): CharArray = CharArray(0)
    override fun getNamespace(): String = ""
    override fun getPrefix(): String? = null
    override fun isEmptyElementTag(): Boolean = false
    override fun getAttributeCount(): Int = events.getOrNull(cursor)?.element?.attributes?.length ?: 0
    override fun getAttributeNamespace(index: Int): String = ""
    override fun getAttributeName(index: Int): String? = events.getOrNull(cursor)?.element?.attributes?.item(index)?.nodeName
    override fun getAttributePrefix(index: Int): String? = null
    override fun getAttributeType(index: Int): String = "CDATA"
    override fun isAttributeDefault(index: Int): Boolean = false
    override fun getAttributeValue(index: Int): String? = events.getOrNull(cursor)?.element?.attributes?.item(index)?.nodeValue
    override fun nextToken(): Int = next()
    override fun require(type: Int, namespace: String?, name: String?) {}
    override fun nextTag(): Int = next()
}
