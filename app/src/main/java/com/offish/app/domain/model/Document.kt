package com.offish.app.domain.model

import java.io.Serializable

enum class ScanMode(val title: String, val description: String) {
    DOCUMENT("Dokumen", "Pindai dokumen standar (A4 / F4 / Letter)"),
    BATCH("Batch", "Pindai banyak halaman berturut-turut dengan cepat"),
    ID_CARD("KTP / ID", "Pindai depan-belakang pada 1 halaman A4"),
    WHITEBOARD("Whiteboard", "Pindai papan tulis dengan hapus silau"),
    BOOK("Buku", "Pindai halaman buku kiri-kanan")
}

enum class ToolType(val title: String, val subtitle: String, val iconName: String) {
    WORD_TO_PDF("Word ke PDF", "Konversi berkas Word (.docx) menjadi dokumen PDF", "description"),
    PDF_TO_WORD("PDF ke Word", "Ekstrak dokumen PDF menjadi format Word (.docx)", "text_snippet"),
    MERGE("Gabung PDF", "Satukan beberapa berkas PDF menjadi satu", "call_merge"),
    SPLIT("Pisah PDF", "Pecah dokumen per rentang atau per halaman", "call_split"),
    COMPRESS("Kompres PDF", "Perkecil ukuran file untuk portal pendaftaran", "compress"),
    ORGANIZE("Atur Halaman", "Putar, hapus, dan susun urutan halaman", "view_carousel"),
    IMAGE_TO_PDF("Foto ke PDF", "Ubah foto dari galeri menjadi berkas PDF", "photo_library"),
    SIGNATURE("Tanda Tangan", "Bubuhkan tanda tangan digital di halaman PDF", "draw"),
    WATERMARK("Watermark & No", "Beri cap watermark teks dan nomor halaman", "branding_watermark"),
    PROTECT("Kunci Password", "Lindungi kerahasiaan dokumen dengan enkripsi", "lock"),
    ID_CARD("Pindai KTP", "Pindai 2 sisi KTP dalam 1 lembar A4 siap cetak", "badge")
}

enum class PdfPageSize(val displayName: String, val widthPt: Float, val heightPt: Float) {
    A4("A4 (210 × 297 mm)", 595.28f, 841.89f),
    LETTER("Letter (8.5 × 11 in)", 612f, 792f),
    AUTO_FIT("Auto-fit (Ikuti Gambar)", 0f, 0f)
}

enum class PdfQuality(val displayName: String, val jpegQuality: Int, val maxDimension: Int) {
    SMALL("Kecil (Hemat Ruang)", 65, 1400),
    MEDIUM("Sedang (Rekomendasi)", 85, 2200),
    HIGH("Tinggi (Kualitas Penuh 300 DPI)", 98, 3508)
}

enum class PdfMargin(val displayName: String, val marginPt: Float) {
    NONE("Tanpa Margin (0 pt)", 0f),
    NARROW("Sempit (18 pt)", 18f),
    NORMAL("Normal (36 pt)", 36f)
}

data class DocumentPage(
    val id: String,
    val pageNumber: Int,
    val originalImagePath: String,
    var processedImagePath: String? = null,
    var cropQuad: Quadrilateral? = null,
    var filterSettings: FilterSettings = FilterSettings.defaultFor(FilterType.AUTO_ENHANCE),
    var rotationDegrees: Int = 0,
    var ocrText: String? = null
) : Serializable

data class Document(
    val id: String,
    val title: String,
    val pdfPath: String,
    val thumbnailPath: String?,
    val pageCount: Int,
    val fileSize: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val tags: List<String> = emptyList(),
    val folder: String? = null,
    val ocrContent: String? = null,
    val isStarred: Boolean = false
) : Serializable
