package com.offish.app.engine.word

/**
 * Resolves OpenXML `<w:sym>` tags, Symbol/Wingdings/Webdings font-encoded characters,
 * and Microsoft Private Use Area (U+F000..U+F0FF) codepoints to standard Unicode symbols
 * supported by Android fonts so checkboxes, bullets, arrows, and math symbols never vanish.
 */
object DocxSymbolMapper {

    private val symbolFontMap: Map<Int, String> = mapOf(
        0x20 to " ", 0x21 to "!", 0x22 to "∀", 0x23 to "#", 0x24 to "∃",
        0x25 to "%", 0x26 to "&", 0x27 to "∋", 0x28 to "(", 0x29 to ")",
        0x2A to "∗", 0x2B to "+", 0x2C to ",", 0x2D to "−", 0x2E to ".",
        0x2F to "/", 0x30 to "0", 0x31 to "1", 0x32 to "2", 0x33 to "3",
        0x34 to "4", 0x35 to "5", 0x36 to "6", 0x37 to "7", 0x38 to "8",
        0x39 to "9", 0x3A to ":", 0x3B to ";", 0x3C to "<", 0x3D to "=",
        0x3E to ">", 0x3F to "?", 0x40 to "≅",
        0x41 to "Α", 0x42 to "Β", 0x43 to "Χ", 0x44 to "Δ", 0x45 to "Ε",
        0x46 to "Φ", 0x47 to "Γ", 0x48 to "Η", 0x49 to "Ι", 0x4A to "ϑ",
        0x4B to "Κ", 0x4C to "Λ", 0x4D to "Μ", 0x4E to "Ν", 0x4F to "Ο",
        0x50 to "Π", 0x51 to "Θ", 0x52 to "Ρ", 0x53 to "Σ", 0x54 to "Τ",
        0x55 to "Υ", 0x56 to "ς", 0x57 to "Ω", 0x58 to "Ξ", 0x59 to "Ψ",
        0x5A to "Ζ", 0x5B to "[", 0x5C to "∴", 0x5D to "]", 0x5E to "⊥",
        0x5F to "_", 0x60 to "‾",
        0x61 to "α", 0x62 to "β", 0x63 to "χ", 0x64 to "δ", 0x65 to "ε",
        0x66 to "φ", 0x67 to "γ", 0x68 to "η", 0x69 to "ι", 0x6A to "ϕ",
        0x6B to "κ", 0x6C to "λ", 0x6D to "μ", 0x6E to "ν", 0x6F to "ο",
        0x70 to "π", 0x71 to "θ", 0x72 to "ρ", 0x73 to "σ", 0x74 to "τ",
        0x75 to "υ", 0x76 to "ϖ", 0x77 to "ω", 0x78 to "ξ", 0x79 to "ψ",
        0x7A to "ζ", 0x7B to "{", 0x7C to "|", 0x7D to "}", 0x7E to "~",
        0xA3 to "≤", 0xA4 to "⁄", 0xA5 to "∞", 0xA6 to "ƒ",
        0xA7 to "♣", 0xA8 to "♦", 0xA9 to "♥", 0xAA to "♠",
        0xAB to "↔", 0xAC to "←", 0xAD to "↑", 0xAE to "→", 0xAF to "↓",
        0xB0 to "°", 0xB1 to "±", 0xB2 to "″", 0xB3 to "≥", 0xB4 to "×",
        0xB5 to "∝", 0xB6 to "∂", 0xB7 to "•", 0xB8 to "÷", 0xB9 to "≠",
        0xBA to "≡", 0xBB to "≈", 0xBC to "…", 0xBD to "∣", 0xBE to "―",
        0xBF to "↵", 0xC0 to "ℵ", 0xC1 to "ℑ", 0xC2 to "ℜ", 0xC3 to "℘",
        0xC4 to "⊗", 0xC5 to "⊕", 0xC6 to "∅", 0xC7 to "∩", 0xC8 to "∪",
        0xC9 to "⊃", 0xCA to "⊇", 0xCB to "⊄", 0xCC to "⊂", 0xCD to "⊆",
        0xCE to "∈", 0xCF to "∉", 0xD0 to "∠", 0xD1 to "∇",
        0xD2 to "®", 0xD3 to "©", 0xD4 to "™", 0xD5 to "∏", 0xD6 to "√",
        0xD7 to "⋅", 0xD8 to "¬", 0xD9 to "∧", 0xDA to "∨",
        0xDB to "⇔", 0xDC to "⇐", 0xDD to "⇑", 0xDE to "⇒", 0xDF to "⇓",
        0xE0 to "◊", 0xE1 to "⟨", 0xE2 to "®", 0xE3 to "©", 0xE4 to "™",
        0xE5 to "∑", 0xF1 to "⟩", 0xF2 to "∫"
    )

    private val wingdingsMap: Map<Int, String> = mapOf(
        0x20 to " ", 0x26 to "📖", 0x27 to "✂", 0x28 to "☎", 0x29 to "✆",
        0x2A to "✉", 0x2B to "✉", 0x3C to "✎", 0x3D to "✏",
        0x46 to "☞", 0x47 to "☜", 0x48 to "☝", 0x49 to "☟",
        0x4A to "☺", 0x4B to "😐", 0x4C to "☹",
        0x51 to "✈", 0x52 to "☀", 0x53 to "💧", 0x54 to "❄",
        0x55 to "✝", 0x59 to "✡", 0x5A to "☪",
        0x6C to "●", 0x6D to "○", 0x6E to "■", 0x6F to "☐",
        0x70 to "▪", 0x71 to "☐", 0x72 to "☐", 0x73 to "◆", 0x74 to "◆",
        0x75 to "◆", 0x76 to "❖", 0x77 to "❖",
        0x9F to "•", 0xA1 to "○", 0xA2 to "●", 0xA4 to "⊙", 0xA7 to "▪",
        0xA8 to "☐", 0xAB to "★", 0xAC to "✶",
        0xB7 to "•",
        0xD8 to "➢", 0xDF to "←", 0xE0 to "→", 0xE1 to "↑", 0xE2 to "↓",
        0xE7 to "←", 0xE8 to "→", 0xE9 to "↑", 0xEA to "↓",
        0xEF to "⇐", 0xF0 to "⇒", 0xF1 to "⇑", 0xF2 to "⇓",
        0xFB to "✗", 0xFC to "✓", 0xFD to "☒", 0xFE to "☑"
    )

    private val wingdings2Map: Map<Int, String> = mapOf(
        0x20 to " ",
        0x4F to "✗", 0x50 to "✓", 0x51 to "☒", 0x52 to "☑", 0x53 to "☒",
        0x54 to "★", 0x55 to "☆",
        0x97 to "•", 0x98 to "●", 0x99 to "○", 0x9A to "■", 0x9B to "□",
        0x9C to "▪", 0x9D to "▫", 0xA3 to "☐", 0xA4 to "☐",
        0xD7 to "→", 0xD8 to "←", 0xD9 to "↑", 0xDA to "↓"
    )

    private val wingdings3Map: Map<Int, String> = mapOf(
        0x20 to " ",
        0x60 to "←", 0x61 to "→", 0x62 to "↑", 0x63 to "↓",
        0x64 to "↖", 0x65 to "↗", 0x66 to "↘", 0x67 to "↙",
        0x70 to "▲", 0x71 to "▼", 0x72 to "◀", 0x73 to "▶",
        0x78 to "➔", 0x80 to "⇒", 0x81 to "⇐", 0x82 to "⇑", 0x83 to "⇓"
    )

    private val webdingsMap: Map<Int, String> = mapOf(
        0x20 to " ",
        0x33 to "◀", 0x34 to "▶", 0x35 to "▲", 0x36 to "▼",
        0x3D to "•",
        0x61 to "✓", 0x63 to "☐", 0x67 to "■", 0x69 to "ℹ",
        0x72 to "✗", 0x73 to "❓", 0x78 to "✗"
    )

    fun isSymbolFont(fontName: String?): Boolean {
        if (fontName == null) return false
        val f = fontName.trim().lowercase()
        return f == "symbol" || f.startsWith("wingdings") || f == "webdings" || f == "zapfdingbats"
    }

    /**
     * Resolves a `<w:sym w:font="..." w:char="..."/>` element into Unicode text.
     */
    fun resolveSym(fontName: String?, hexChar: String?): String {
        if (hexChar.isNullOrBlank()) return ""
        val cleanHex = hexChar.trim().removePrefix("0x").removePrefix("0X")
        val code = cleanHex.toIntOrNull(16) ?: return ""
        return resolveCodePoint(code, fontName)
    }

    /**
     * Normalizes text extracted from `<w:t>`, `<m:t>`, or `<w:lvlText>` taking into account
     * symbol fonts (`Symbol`, `Wingdings`, `Webdings`) and Microsoft PUA characters (`U+F0xx`).
     */
    fun normalizeRunText(text: String, fontName: String?): String {
        if (text.isEmpty()) return text
        val hasSymbolFont = isSymbolFont(fontName)
        var needsTransform = hasSymbolFont
        if (!needsTransform) {
            for (i in text.indices) {
                val c = text[i].code
                if (c in 0xF000..0xF0FF) {
                    needsTransform = true
                    break
                }
            }
        }
        if (!needsTransform) return text

        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (cp in 0xF000..0xF0FF || (hasSymbolFont && cp in 0x20..0xFF)) {
                sb.append(resolveCodePoint(cp, fontName))
            } else {
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString()
    }

    private fun resolveCodePoint(code: Int, fontName: String?): String {
        val lowByte = code and 0xFF
        val f = fontName?.trim()?.lowercase() ?: ""

        val mapped = when {
            f == "symbol" -> symbolFontMap[lowByte]
            f == "wingdings 2" || f == "wingdings2" -> wingdings2Map[lowByte]
            f == "wingdings 3" || f == "wingdings3" -> wingdings3Map[lowByte]
            f.startsWith("wingdings") -> wingdingsMap[lowByte]
            f == "webdings" -> webdingsMap[lowByte]
            code in 0xF000..0xF0FF -> wingdingsMap[lowByte] ?: symbolFontMap[lowByte]
            else -> null
        }

        if (mapped != null) return mapped

        if (code in 0xF000..0xF0FF) {
            // Unmapped PUA fallback to visible bullet so glyph doesn't disappear completely
            return "•"
        }

        return try {
            String(Character.toChars(code))
        } catch (_: Exception) {
            ""
        }
    }
}
