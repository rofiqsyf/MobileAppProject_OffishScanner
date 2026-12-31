package com.offish.app.engine.word

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves Microsoft Word / OpenXML font names to bundled 100% metric-compatible TrueType fonts
 * in `assets/fonts/`:
 * - Calibri / Carlito / Aptos (default Word body) -> Carlito (Regular, Bold, Italic, BoldItalic)
 * - Cambria / Georgia / Caladea (Word headings/serif) -> Caladea (Regular, Bold, Italic, BoldItalic)
 * - Times New Roman / Times / Garamond / Serif (non-Sans) -> Tinos (Regular, Bold, Italic, BoldItalic)
 * - Arial / Helvetica / Segoe UI / Microsoft Sans Serif / Tahoma / Verdana -> Arimo (Variable 'wght')
 * - Courier New / Consolas / Lucida Console / Mono -> Cousine (Regular, Bold)
 */
object DocxFontResolver {

    private enum class MetricFamily {
        CARLITO, // Calibri / Aptos metric-identical
        CALADEA, // Cambria / Georgia metric-identical
        TINOS,   // Times New Roman metric-identical
        ARIMO,   // Arial / Sans-Serif metric-identical
        COUSINE  // Courier New / Consolas metric-identical
    }

    @Volatile
    private var appContext: Context? = null

    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun resolve(fontName: String?, isBold: Boolean, isItalic: Boolean): Typeface {
        val family = classifyFamily(fontName)
        val styleKey = when {
            isBold && isItalic -> "BI"
            isBold -> "B"
            isItalic -> "I"
            else -> "R"
        }
        val cacheKey = "${family.name}_$styleKey"
        typefaceCache[cacheKey]?.let { return it }

        val ctx = appContext
        if (ctx != null) {
            val assetFile = selectAssetFileName(family, isBold, isItalic)
            try {
                val resolved: Typeface? = if (family == MetricFamily.ARIMO && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    // Activate true OpenType variable 'wght' axis inside Arimo-Variable.ttf (700 bold vs 400 regular)
                    val wght = if (isBold) 700 else 400
                    Typeface.Builder(ctx.assets, "fonts/$assetFile")
                        .setFontVariationSettings("'wght' $wght")
                        .build()
                } else {
                    val baseTf = Typeface.createFromAsset(ctx.assets, "fonts/$assetFile")
                    if (family == MetricFamily.ARIMO && isBold) {
                        Typeface.create(baseTf, if (isItalic) Typeface.BOLD_ITALIC else Typeface.BOLD)
                    } else if (family == MetricFamily.COUSINE && isItalic) {
                        Typeface.create(baseTf, if (isBold) Typeface.BOLD_ITALIC else Typeface.ITALIC)
                    } else {
                        baseTf
                    }
                }
                if (resolved != null) {
                    typefaceCache[cacheKey] = resolved
                    return resolved
                }
            } catch (_: Throwable) {
                // Fall through to system fallback
            }
        }

        return systemFallback(family, isBold, isItalic)
    }

    internal fun classifyFamilyName(fontName: String?): String = classifyFamily(fontName).name

    private fun classifyFamily(fontName: String?): MetricFamily {
        if (fontName.isNullOrBlank() || DocxSymbolMapper.isSymbolFont(fontName)) {
            return MetricFamily.CARLITO
        }
        val lower = fontName.lowercase(Locale.ROOT)
        return when {
            lower.contains("calibri") || lower.contains("carlito") || lower.contains("aptos") -> MetricFamily.CARLITO
            lower.contains("cambria") || lower.contains("caladea") || lower.contains("georgia") -> MetricFamily.CALADEA
            lower.contains("courier") || lower.contains("consolas") || lower.contains("cousine") ||
                lower.contains("menlo") || lower.contains("mono") -> MetricFamily.COUSINE
            lower.contains("arial") || lower.contains("arimo") || lower.contains("helvetica") ||
                lower.contains("segoe") || lower.contains("tahoma") || lower.contains("verdana") ||
                lower.contains("sans") -> MetricFamily.ARIMO
            lower.contains("times") || lower.contains("tinos") || lower.contains("garamond") ||
                lower.contains("palatino") || lower.contains("book antiqua") ||
                (lower.contains("serif") && !lower.contains("sans")) -> MetricFamily.TINOS
            else -> MetricFamily.CARLITO
        }
    }

    private fun selectAssetFileName(family: MetricFamily, isBold: Boolean, isItalic: Boolean): String {
        return when (family) {
            MetricFamily.CARLITO -> when {
                isBold && isItalic -> "Carlito-BoldItalic.ttf"
                isBold -> "Carlito-Bold.ttf"
                isItalic -> "Carlito-Italic.ttf"
                else -> "Carlito-Regular.ttf"
            }
            MetricFamily.CALADEA -> when {
                isBold && isItalic -> "Caladea-BoldItalic.ttf"
                isBold -> "Caladea-Bold.ttf"
                isItalic -> "Caladea-Italic.ttf"
                else -> "Caladea-Regular.ttf"
            }
            MetricFamily.TINOS -> when {
                isBold && isItalic -> "Tinos-BoldItalic.ttf"
                isBold -> "Tinos-Bold.ttf"
                isItalic -> "Tinos-Italic.ttf"
                else -> "Tinos-Regular.ttf"
            }
            MetricFamily.ARIMO -> if (isItalic) "Arimo-ItalicVariable.ttf" else "Arimo-Variable.ttf"
            MetricFamily.COUSINE -> if (isBold) "Cousine-Bold.ttf" else "Cousine-Regular.ttf"
        }
    }

    private fun systemFallback(family: MetricFamily, isBold: Boolean, isItalic: Boolean): Typeface {
        val base = when (family) {
            MetricFamily.TINOS, MetricFamily.CALADEA -> Typeface.SERIF
            MetricFamily.COUSINE -> Typeface.MONOSPACE
            MetricFamily.CARLITO, MetricFamily.ARIMO -> Typeface.SANS_SERIF
        }
        val style = when {
            isBold && isItalic -> Typeface.BOLD_ITALIC
            isBold -> Typeface.BOLD
            isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, style)
    }
}
