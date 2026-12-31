package com.offish.app.presentation.components

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIconsTest {

    @Test
    fun testAllAppIconsHaveProportional24DpViewportAndNonEmptyVectorPaths() {
        val allIcons = listOf<Pair<String, ImageVector>>(
            "ArrowBack" to AppIcons.ArrowBack,
            "ArrowForward" to AppIcons.ArrowForward,
            "ChevronLeft" to AppIcons.ChevronLeft,
            "ChevronRight" to AppIcons.ChevronRight,
            "ArrowUpward" to AppIcons.ArrowUpward,
            "ArrowDownward" to AppIcons.ArrowDownward,
            "Close" to AppIcons.Close,
            "Check" to AppIcons.Check,
            "CheckCircle" to AppIcons.CheckCircle,
            "Plus" to AppIcons.Plus,
            "MoreVert" to AppIcons.MoreVert,
            "Search" to AppIcons.Search,
            "Settings" to AppIcons.Settings,
            "Share" to AppIcons.Share,
            "Download" to AppIcons.Download,
            "UploadFile" to AppIcons.UploadFile,
            "OpenInNew" to AppIcons.OpenInNew,
            "Folder" to AppIcons.Folder,
            "FilterList" to AppIcons.FilterList,
            "Sort" to AppIcons.Sort,
            "SelectAll" to AppIcons.SelectAll,
            "Label" to AppIcons.Label,
            "Star" to AppIcons.Star,
            "StarOutline" to AppIcons.StarOutline,
            "Delete" to AppIcons.Delete,
            "Edit" to AppIcons.Edit,
            "ContentCopy" to AppIcons.ContentCopy,
            "Security" to AppIcons.Security,
            "CleaningServices" to AppIcons.CleaningServices,
            "Lightbulb" to AppIcons.Lightbulb,
            "ThemePalette" to AppIcons.ThemePalette,
            "CameraAlt" to AppIcons.CameraAlt,
            "DocumentScan" to AppIcons.DocumentScan,
            "LayersBatch" to AppIcons.LayersBatch,
            "BookOpen" to AppIcons.BookOpen,
            "FlashOn" to AppIcons.FlashOn,
            "FlashOff" to AppIcons.FlashOff,
            "FlashAuto" to AppIcons.FlashAuto,
            "GridOn" to AppIcons.GridOn,
            "Description" to AppIcons.Description,
            "TextSnippet" to AppIcons.TextSnippet,
            "MergePdf" to AppIcons.MergePdf,
            "CallSplit" to AppIcons.CallSplit,
            "ContentCut" to AppIcons.ContentCut,
            "Compress" to AppIcons.Compress,
            "ViewCarousel" to AppIcons.ViewCarousel,
            "PhotoLibrary" to AppIcons.PhotoLibrary,
            "Draw" to AppIcons.Draw,
            "BrandingWatermark" to AppIcons.BrandingWatermark,
            "Lock" to AppIcons.Lock,
            "Badge" to AppIcons.Badge,
            "Crop" to AppIcons.Crop,
            "RotateRight" to AppIcons.RotateRight,
            "RotateLeft" to AppIcons.RotateLeft,
            "Fullscreen" to AppIcons.Fullscreen,
            "AutoDetectEdges" to AppIcons.AutoDetectEdges,
            "Tune" to AppIcons.Tune,
            "TextFields" to AppIcons.TextFields,
            "OcrScan" to AppIcons.OcrScan,
            "AddAPhoto" to AppIcons.AddAPhoto,
            "ExportPdf" to AppIcons.ExportPdf,
            "Undo" to AppIcons.Undo,
            "Reset" to AppIcons.Reset,
            "SavePreset" to AppIcons.SavePreset,
            "CompareSplit" to AppIcons.CompareSplit,
            "Visibility" to AppIcons.Visibility,
            "FilterOriginal" to AppIcons.FilterOriginal,
            "FilterAuto" to AppIcons.FilterAuto,
            "FilterClear" to AppIcons.FilterClear,
            "FilterGrayscale" to AppIcons.FilterGrayscale,
            "FilterMagic" to AppIcons.FilterMagic,
            "FilterWhiteboard" to AppIcons.FilterWhiteboard,
            "FilterHandwriting" to AppIcons.FilterHandwriting,
            "FilterSharpen" to AppIcons.FilterSharpen,
            "Brightness" to AppIcons.Brightness,
            "Contrast" to AppIcons.Contrast,
            "Saturation" to AppIcons.Saturation,
            "Sharpness" to AppIcons.Sharpness,
            "ShadowRemoval" to AppIcons.ShadowRemoval,
            "Denoise" to AppIcons.Denoise
        )

        assertTrue("Expected at least 66 icons, got ${allIcons.size}", allIcons.size >= 66)
        for ((label, vec) in allIcons) {
            assertEquals("$label width must be 24.dp", 24.dp, vec.defaultWidth)
            assertEquals("$label height must be 24.dp", 24.dp, vec.defaultHeight)
            assertEquals("$label viewportWidth must be 24f", 24f, vec.viewportWidth, 0.001f)
            assertEquals("$label viewportHeight must be 24f", 24f, vec.viewportHeight, 0.001f)
            assertTrue("$label must contain at least 1 vector path node", vec.root.size > 0)
        }
    }
}
