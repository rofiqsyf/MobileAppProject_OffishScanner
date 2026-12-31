package com.offish.app.presentation.navigation

sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Scanner : Screen("scanner")
    object Crop : Screen("crop")
    object Editor : Screen("editor")
    object Library : Screen("library")
    object Settings : Screen("settings")
    object Viewer : Screen("viewer/{documentId}") {
        fun createRoute(documentId: String) = "viewer/$documentId"
    }

    // Tools
    object WordToPdf : Screen("tool/word_to_pdf")
    object PdfToWord : Screen("tool/pdf_to_word")
    object Merge : Screen("tool/merge")
    object Split : Screen("tool/split")
    object Compress : Screen("tool/compress")
    object Signature : Screen("tool/signature")
    object Watermark : Screen("tool/watermark")
    object IdCard : Screen("tool/id_card")
}