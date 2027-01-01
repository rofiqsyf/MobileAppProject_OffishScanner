package com.offish.app.engine.word

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordToPdfConverterTest {

    @Test
    fun testSymbolMapperResolvesWingdingsSymbolAndPua() {
        assertEquals("✓", DocxSymbolMapper.resolveSym("Wingdings", "F0FC"))
        assertEquals("☑", DocxSymbolMapper.resolveSym("Wingdings", "F0FE"))
        assertEquals("☐", DocxSymbolMapper.resolveSym("Wingdings", "F0A8"))
        assertEquals("✗", DocxSymbolMapper.resolveSym("Wingdings", "F0FB"))
        assertEquals("→", DocxSymbolMapper.resolveSym("Wingdings", "F0E0"))
        assertEquals("α", DocxSymbolMapper.resolveSym("Symbol", "F061"))
        assertEquals("±", DocxSymbolMapper.resolveSym("Symbol", "F0B1"))
        assertEquals("≤", DocxSymbolMapper.resolveSym("Symbol", "F0A3"))
        assertEquals("≥", DocxSymbolMapper.resolveSym("Symbol", "F0B3"))

        // Wingdings ASCII-styled text run ('ü' = 0xFC -> checkmark, 'P' in Wingdings 2 -> checkmark)
        assertEquals("✓", DocxSymbolMapper.normalizeRunText("\u00FC", "Wingdings"))
        assertEquals("✓", DocxSymbolMapper.normalizeRunText("P", "Wingdings 2"))
        // PUA glyphs embedded in plain bullet text
        assertEquals("• Item", DocxSymbolMapper.normalizeRunText("\uF0B7 Item", "Calibri"))
    }

    @Test
    fun testParseDocxXmlPreservesSymbolsMathBreaksAndHeadingInheritance() {
        val stylesXml = """
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:docDefaults>
                <w:rPrDefault><w:rPr><w:rFonts w:ascii="Times New Roman"/><w:sz w:val="24"/></w:rPr></w:rPrDefault>
              </w:docDefaults>
              <w:style w:type="paragraph" w:styleId="Heading1">
                <w:rPr><w:b/><w:sz w:val="36"/><w:color w:val="1E3A8A"/></w:rPr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val documentXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Laporan</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:t>Status: </w:t>
                    <w:sym w:font="Wingdings" w:char="F0FE"/>
                    <w:t> Selesai</w:t>
                    <w:br/>
                    <w:t>Rumus: </w:t>
                  </w:r>
                  <m:oMath><m:r><m:t>x²+y²</m:t></m:r></m:oMath>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val styles = DocxMetadataParser.parseStyles(stylesXml)
        val parsed = WordToPdfConverter.parseDocxXml(documentXml, stylesBundle = styles)

        assertEquals(2, parsed.elements.size)

        val h1 = (parsed.elements[0] as WordToPdfConverter.DocxElement.Paragraph).paragraph
        assertEquals("Laporan", h1.runs[0].text)
        assertTrue("Heading 1 run must inherit bold", h1.runs[0].isBold)
        assertEquals(18f, h1.runs[0].fontSize, 0.01f)
        assertEquals(0xFF1E3A8A.toInt(), h1.runs[0].fontColor)

        val p2 = (parsed.elements[1] as WordToPdfConverter.DocxElement.Paragraph).paragraph
        val combined = p2.runs.joinToString("") { it.text }
        assertTrue("Expected checkbox symbol in '$combined'", combined.contains("☑"))
        assertTrue("Expected soft line break in '$combined'", combined.contains("\n"))
        assertTrue("Expected math text in '$combined'", combined.contains("x²+y²"))
    }

    @Test
    fun testParseNumberingTracksMultiLevelAndCustomBullets() {
        val numberingXml = """
            <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:abstractNum w:abstractNumId="1">
                <w:lvl w:ilvl="0">
                  <w:start w:val="1"/>
                  <w:numFmt w:val="decimal"/>
                  <w:lvlText w:val="%1."/>
                </w:lvl>
                <w:lvl w:ilvl="1">
                  <w:start w:val="1"/>
                  <w:numFmt w:val="lowerLetter"/>
                  <w:lvlText w:val="%2)"/>
                </w:lvl>
              </w:abstractNum>
              <w:num w:numId="5"><w:abstractNumId w:val="1"/></w:num>
            </w:numbering>
        """.trimIndent()

        val bundle = DocxMetadataParser.parseNumbering(numberingXml)
        val tracker = NumberingTracker(bundle)
        assertEquals("1.", tracker.nextLabel(5, 0).first)
        assertEquals("a)", tracker.nextLabel(5, 1).first)
        assertEquals("b)", tracker.nextLabel(5, 1).first)
        assertEquals("2.", tracker.nextLabel(5, 0).first)
        // Level 1 resets after level 0 advances
        assertEquals("a)", tracker.nextLabel(5, 1).first)
    }

    @Test
    fun testTableGridResolvesMergedColumnsRowsAndExplicitBorders() {
        val documentXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tblPr>
                    <w:tblStyle w:val="TableGrid"/>
                    <w:tblBorders>
                      <w:top w:val="single" w:sz="8" w:color="2F4156"/>
                      <w:insideV w:val="single" w:sz="4" w:color="000000"/>
                      <w:insideH w:val="single" w:sz="4" w:color="000000"/>
                    </w:tblBorders>
                  </w:tblPr>
                  <w:tblGrid>
                    <w:gridCol w:w="2000"/>
                    <w:gridCol w:w="3000"/>
                    <w:gridCol w:w="4000"/>
                  </w:tblGrid>
                  <w:tr>
                    <w:tc>
                      <w:tcPr><w:gridSpan w:val="2"/></w:tcPr>
                      <w:p><w:r><w:t>Header Gabung</w:t></w:r></w:p>
                    </w:tc>
                    <w:tc>
                      <w:tcPr><w:vMerge w:val="restart"/></w:tcPr>
                      <w:p><w:r><w:t>Kanan Vertikal</w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Col 1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Col 2</w:t></w:r></w:p></w:tc>
                    <w:tc>
                      <w:tcPr><w:vMerge/></w:tcPr>
                      <w:p><w:r><w:t></w:t></w:r></w:p>
                    </w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val styles = DocxMetadataParser.parseStyles(null)
        val parsed = WordToPdfConverter.parseDocxXml(documentXml, stylesBundle = styles)
        val table = (parsed.elements.first() as WordToPdfConverter.DocxElement.Table).table
        val resolved = WordToPdfConverter.resolveTableGrid(table, printableWidth = 500f, stylesBundle = styles)

        assertEquals(3, resolved.colWidths.size)
        // 2000 : 3000 : 4000 twips = 100pt : 150pt : 200pt (fits inside 500pt without distortion)
        assertEquals(100f, resolved.colWidths[0], 0.1f)
        assertEquals(150f, resolved.colWidths[1], 0.1f)
        assertEquals(200f, resolved.colWidths[2], 0.1f)

        val mergedTopCell = resolved.rows[0].cells[0]
        assertEquals(2, mergedTopCell.colSpan)
        assertEquals(250f, mergedTopCell.widthPt, 0.1f)
        assertTrue(mergedTopCell.borderRight.isVisible)
        assertTrue(mergedTopCell.borderTop.isVisible)
        assertEquals(0xFF2F4156.toInt(), mergedTopCell.borderTop.color)

        val vMergeTop = resolved.rows[0].cells[1]
        assertEquals(2, vMergeTop.rowSpan)
        assertFalse(vMergeTop.isMergedContinuation)

        val vMergeCont = resolved.rows[1].cells[2]
        assertTrue(vMergeCont.isMergedContinuation)
        assertFalse("Internal top border inside vMerge must be hidden", vMergeCont.borderTop.isVisible)
        assertTrue("Right column border on continuation row must stay visible", vMergeCont.borderRight.isVisible)
        assertNotNull(resolved.rows[1].cells[0].borderRight)
        assertTrue("Middle column line between Col 1 and Col 2 must stay visible", resolved.rows[1].cells[0].borderRight.isVisible)
    }

    @Test
    fun testAlternateContentSkipsFallbackToPreventDuplicateContent() {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006">
              <w:body>
                <w:p>
                  <mc:AlternateContent>
                    <mc:Choice Requires="wps">
                      <w:r><w:t>Teks Utama</w:t></w:r>
                    </mc:Choice>
                    <mc:Fallback>
                      <w:r><w:t>Duplikat Fallback</w:t></w:r>
                    </mc:Fallback>
                  </mc:AlternateContent>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val parsed = WordToPdfConverter.parseDocxXml(xml)
        val p = (parsed.elements.first() as WordToPdfConverter.DocxElement.Paragraph).paragraph
        val full = p.runs.joinToString("") { it.text }
        assertEquals("Teks Utama", full)
    }

    @Test
    fun testTableStyleConditionalPrDoesNotCorruptBaseTableBorders() {
        val stylesXml = """
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="table" w:styleId="GridTable4">
                <w:tblPr>
                  <w:tblBorders>
                    <w:top w:val="single" w:sz="6" w:color="112233"/>
                    <w:insideH w:val="single" w:sz="4" w:color="112233"/>
                  </w:tblBorders>
                </w:tblPr>
                <w:tblStylePr w:type="lastRow">
                  <w:tblPr>
                    <w:tblBorders>
                      <w:top w:val="none"/>
                      <w:insideH w:val="none"/>
                    </w:tblBorders>
                  </w:tblPr>
                </w:tblStylePr>
                <w:tblStylePr w:type="firstRow">
                  <w:tcPr><w:shd w:fill="2F4156"/></w:tcPr>
                  <w:rPr><w:b/><w:color w:val="FFFFFF"/></w:rPr>
                </w:tblStylePr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val styles = DocxMetadataParser.parseStyles(stylesXml)
        val tblStyle = styles.getResolvedStyle("GridTable4")
        assertNotNull(tblStyle)
        assertTrue("Base top border must not be overwritten by lastRow tblStylePr", tblStyle!!.tableBorders?.top?.isVisible == true)
        assertTrue("Base insideH border must not be overwritten by lastRow tblStylePr", tblStyle.tableBorders?.insideH?.isVisible == true)
        assertEquals(0xFF2F4156.toInt(), tblStyle.firstRowFillColor)
        assertEquals(true, tblStyle.firstRowBold)
    }

    @Test
    fun testDocxFontResolverMapsMsOfficeFamiliesAndAutoFitWeightsColumns() {
        assertEquals("CARLITO", DocxFontResolver.classifyFamilyName("Calibri"))
        assertEquals("CARLITO", DocxFontResolver.classifyFamilyName("Aptos"))
        assertEquals("CALADEA", DocxFontResolver.classifyFamilyName("Cambria"))
        assertEquals("TINOS", DocxFontResolver.classifyFamilyName("Times New Roman"))
        assertEquals("ARIMO", DocxFontResolver.classifyFamilyName("Arial"))
        assertEquals("ARIMO", DocxFontResolver.classifyFamilyName("Microsoft Sans Serif"))
        assertEquals("COUSINE", DocxFontResolver.classifyFamilyName("Consolas"))

        // Auto-sized Word table without explicit <w:tblGrid> must weight wide content columns larger than "No"
        val autoTableXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>No</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Uraian Pekerjaan Konstruksi Gedung Utama Lengkap Tahap Pertama</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Rp 500.000</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val styles = DocxMetadataParser.parseStyles(null)
        val parsed = WordToPdfConverter.parseDocxXml(autoTableXml, stylesBundle = styles)
        val table = (parsed.elements.first() as WordToPdfConverter.DocxElement.Table).table
        val resolved = WordToPdfConverter.resolveTableGrid(table, printableWidth = 480f, stylesBundle = styles)

        assertEquals(3, resolved.colWidths.size)
        assertTrue(
            "Description column (${resolved.colWidths[1]}) must be much wider than 'No' column (${resolved.colWidths[0]})",
            resolved.colWidths[1] > resolved.colWidths[0] * 2.2f
        )
    }

    @Test
    fun testBundledOfflineDocxEngineAndMetricCompatibleFontAssetsExist() {
        val candidates = listOf(
            java.io.File("src/main/assets"),
            java.io.File("app/src/main/assets")
        )
        val assetsRoot = candidates.firstOrNull { it.isDirectory }
        assertNotNull("Expected src/main/assets directory", assetsRoot)

        val requiredAssets = listOf(
            "docx_engine/jszip.min.js",
            "docx_engine/docx-preview.min.js",
            "docx_engine/omml_mathml.js",
            "docx_engine/docx_charts.js",
            "docx_engine/docx_renderer.html",
            "fonts/Carlito-Regular.ttf",
            "fonts/Carlito-Bold.ttf",
            "fonts/Carlito-Italic.ttf",
            "fonts/Carlito-BoldItalic.ttf",
            "fonts/Caladea-Regular.ttf",
            "fonts/Caladea-Bold.ttf",
            "fonts/Caladea-Italic.ttf",
            "fonts/Caladea-BoldItalic.ttf",
            "fonts/Tinos-Regular.ttf",
            "fonts/Tinos-Bold.ttf",
            "fonts/Tinos-Italic.ttf",
            "fonts/Tinos-BoldItalic.ttf",
            "fonts/Arimo-Variable.ttf",
            "fonts/Arimo-ItalicVariable.ttf",
            "fonts/Cousine-Regular.ttf",
            "fonts/Cousine-Bold.ttf"
        )
        for (relPath in requiredAssets) {
            val file = java.io.File(assetsRoot!!, relPath)
            assertTrue("Missing bundled offline asset: $relPath", file.isFile && file.length() > 1024L)
        }
        val html = java.io.File(assetsRoot!!, "docx_engine/docx_renderer.html").readText(Charsets.UTF_8)
        assertTrue("docx_renderer.html must load omml_mathml.js", html.contains("omml_mathml.js"))
        assertTrue("docx_renderer.html must load docx_charts.js", html.contains("docx_charts.js"))
        assertTrue("docx_renderer.html must hydrate math placeholders", html.contains("hydrateMathPlaceholders"))
        assertTrue("docx_renderer.html must hydrate SVG charts", html.contains("hydrateChartPlaceholders"))
        assertTrue("docx_renderer.html must enforce real @page margins per page (never hardcoded margin: 0 on dynamic style)", html.contains("pageTopMargin.toFixed(2)"))
        assertTrue("docx_renderer.html must use repeating thead/tfoot print frame for headers & footers", html.contains("offish-page-frame"))
        assertTrue("docx_renderer.html must map uncached Word PAGE/NUMPAGES fldChar fields to CSS @page counters", html.contains("buildPageCounterMarginBox") && html.contains("counter(page)") && html.contains("counter(pages)"))
        assertTrue("docx_renderer.html must avoid ES2018 regex lookbehind for Chrome 58+ compatibility", !html.contains("(?<!"))
        assertTrue("docx_renderer.html must declare Consolas italic @font-face", html.contains("font-family: 'Consolas'") && html.contains("font-style: italic"))

        // Verify AndroidManifest grants INTERNET & allows cleartext LAN for self-hosted Mode Ultra-Akurat
        val manifestFile = java.io.File(assetsRoot.parentFile, "AndroidManifest.xml")
        val manifestText = manifestFile.readText(Charsets.UTF_8)
        assertTrue("AndroidManifest must declare INTERNET permission for HybridServerConverter", manifestText.contains("android.permission.INTERNET"))
        assertTrue("AndroidManifest must allow cleartext LAN traffic for self-hosted HTTP server", manifestText.contains("usesCleartextTraffic=\"true\""))
    }
}
