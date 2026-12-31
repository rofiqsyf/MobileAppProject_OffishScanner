package com.offish.app.presentation.theme

import androidx.compose.ui.graphics.Color

// ==================== CURATED NORDIC NAVY & EDITORIAL PAPER PALETTE ====================
// Core Swatch:
// 1. Navy:     #2F4156 (Authority, Primary Brand)
// 2. Teal:     #567C8D (Secondary Accent, Refined Slate)
// 3. Sky Blue: #C8D9E6 (Soft Highlight, Hairline Borders, Dark Mode Primary)
// 4. Beige:    #F5EFEB (Zero-Glare Editorial Paper Canvas)
// 5. White:    #FFFFFF (Elevated Document Surface)

val PaletteNavy = Color(0xFF2F4156)
val PaletteNavyDark = Color(0xFF141E29)
val PaletteNavySurfaceDark = Color(0xFF1D2B3A)
val PaletteNavyElevatedDark = Color(0xFF27394C)
val PaletteNavyLight = Color(0xFF3F556E)

val PaletteTeal = Color(0xFF4A6E7E)
val PaletteTealDark = Color(0xFF2D465A)
val PaletteTealLight = Color(0xFF8AB4C8)

val PaletteBeige = Color(0xFFF5EFEB)
val PaletteBeigeDark = Color(0xFFECE6E0)
val PaletteBeigeLight = Color(0xFFFAF8F5)

val PaletteSkyBlue = Color(0xFFC8D9E6)
val PaletteSkyBlueLight = Color(0xFFDFECF5)
val PaletteSkyBlueDark = Color(0xFF9BB7CA)

val PaletteWhite = Color(0xFFFFFFFF)

// Text & Outline Neutrals (WCAG AA compliant)
val SlateTextPrimaryLight = PaletteNavy
val SlateTextSecondaryLight = Color(0xFF53697B)
val SlateOutlineLight = Color(0xFF7B93A4)

val ObsidianTextPrimaryDark = Color(0xFFF4F7FA)
val ObsidianTextSecondaryDark = Color(0xFFA9C0D1)
val ObsidianOutlineDark = Color(0xFF6B899E)
val ObsidianOutlineVariantDark = Color(0xFF33495E)

// Compatibility aliases
val BrandTeal = PaletteNavy
val BrandTealLight = PaletteSkyBlue
val BrandTealDark = PaletteNavyDark
val BrandTealContainerLight = PaletteSkyBlueLight
val BrandTealContainerDark = PaletteTealDark

val MascotCoral = Color(0xFFD96B52)
val MascotCoralLight = Color(0xFFEA8C74)
val MascotCoralDark = Color(0xFFB85139)
val MascotCoralContainer = PaletteBeige

val SlateBackgroundLight = PaletteBeige
val SlateSurfaceLight = PaletteWhite
val SlateSurfaceVariantLight = PaletteBeigeDark
val SlateBorderLight = PaletteSkyBlue

val ObsidianBackgroundDark = PaletteNavyDark
val ObsidianSurfaceDark = PaletteNavySurfaceDark
val ObsidianSurfaceVariantDark = PaletteNavyElevatedDark
val ObsidianBorderDark = ObsidianOutlineVariantDark

// Refined Semantic Accents (harmonized for both Light & Dark themes)
val AccentSuccess = Color(0xFF1F7A5C)
val AccentSuccessDark = Color(0xFF5EEAD4)
val AccentWarning = Color(0xFFD97706)
val AccentWarningDark = Color(0xFFFBBF24)
val AccentErrorLight = Color(0xFFC53030)
val AccentErrorContainerLight = Color(0xFFFDE8E8)
val AccentOnErrorContainerLight = Color(0xFF7F1D1D)
val AccentErrorDark = Color(0xFFF87171)
val AccentErrorContainerDark = Color(0xFF5C1D24)
val AccentOnErrorContainerDark = Color(0xFFFECACA)
val AccentError = AccentErrorLight
val AccentInfo = PaletteTeal
