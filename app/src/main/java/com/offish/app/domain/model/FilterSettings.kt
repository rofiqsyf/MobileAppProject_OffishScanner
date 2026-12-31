package com.offish.app.domain.model

import java.io.Serializable

enum class FilterType(val displayName: String, val description: String) {
    ORIGINAL("Original", "Tanpa pemrosesan"),
    AUTO_ENHANCE("Auto Enhance", "Normalisasi cahaya & kontras seimbang"),
    CLEAR_TEXT("Teks Jelas", "B&W Document, latar putih bersih, teks tajam"),
    GRAYSCALE("Grayscale", "Hemat ukuran file, monokrom profesional"),
    MAGIC_COLOR("Magic Color", "Latar diputihkan, warna tinta ditonjolkan"),
    WHITEBOARD("Whiteboard", "Hapus pantulan dan kuatkan spidol"),
    HANDWRITING("Tulisan Tangan", "Mempertahankan goresan tipis pensil/pena"),
    SHARPEN("Sharpen Text", "Penegasan tepi teks buram")
}

data class FilterSettings(
    val filterType: FilterType = FilterType.AUTO_ENHANCE,
    val brightness: Int = 0,         // -100 to 100
    val contrast: Int = 0,           // -100 to 100
    val sharpness: Int = 0,          // -100 to 100
    val bwThreshold: Int = 128,      // 0 to 255 (for CLEAR_TEXT/HANDWRITING)
    val denoiseLevel: DenoiseLevel = DenoiseLevel.OFF,
    val saturation: Int = 0,         // -100 to 100
    val shadowRemoval: Int = 50,     // 0 to 100
    val outputDpi: Int = 200         // 150, 200, 300 DPI
) : Serializable {

    companion object {
        fun defaultFor(type: FilterType): FilterSettings {
            return when (type) {
                FilterType.ORIGINAL -> FilterSettings(
                    filterType = FilterType.ORIGINAL,
                    brightness = 0,
                    contrast = 0,
                    sharpness = 0,
                    shadowRemoval = 0
                )
                FilterType.AUTO_ENHANCE -> FilterSettings(
                    filterType = FilterType.AUTO_ENHANCE,
                    brightness = 15,
                    contrast = 25,
                    sharpness = 20,
                    shadowRemoval = 65
                )
                FilterType.CLEAR_TEXT -> FilterSettings(
                    filterType = FilterType.CLEAR_TEXT,
                    brightness = 20,
                    contrast = 50,
                    sharpness = 30,
                    bwThreshold = 135,
                    shadowRemoval = 80
                )
                FilterType.GRAYSCALE -> FilterSettings(
                    filterType = FilterType.GRAYSCALE,
                    brightness = 10,
                    contrast = 30,
                    sharpness = 15,
                    shadowRemoval = 60
                )
                FilterType.MAGIC_COLOR -> FilterSettings(
                    filterType = FilterType.MAGIC_COLOR,
                    brightness = 20,
                    contrast = 35,
                    sharpness = 25,
                    saturation = 40,
                    shadowRemoval = 75
                )
                FilterType.WHITEBOARD -> FilterSettings(
                    filterType = FilterType.WHITEBOARD,
                    brightness = 35,
                    contrast = 45,
                    sharpness = 30,
                    shadowRemoval = 90
                )
                FilterType.HANDWRITING -> FilterSettings(
                    filterType = FilterType.HANDWRITING,
                    brightness = 15,
                    contrast = 40,
                    sharpness = 25,
                    bwThreshold = 115,
                    shadowRemoval = 70
                )
                FilterType.SHARPEN -> FilterSettings(
                    filterType = FilterType.SHARPEN,
                    brightness = 5,
                    contrast = 30,
                    sharpness = 60,
                    shadowRemoval = 50
                )
            }
        }
    }
}

enum class DenoiseLevel(val displayName: String) {
    OFF("Mati"),
    LOW("Rendah"),
    MEDIUM("Sedang"),
    HIGH("Tinggi")
}

data class FilterPreset(
    val id: String,
    val name: String,
    val settings: FilterSettings,
    val isCustom: Boolean = false
) : Serializable
