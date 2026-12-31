<div align="center">

<img src="docs/images/app-logo.png" alt="Offish App Logo" width="118" height="118" />

# Offish — Smart Document Scanner & Offline PDF Toolkit

**Aplikasi Android *all-in-one* untuk memindai dokumen, mengonversi Word ↔ PDF secara 100% offline dengan akurasi tata letak tinggi, serta mengolah berkas PDF di level vektor tanpa watermark paksa.**

[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Compose%20BOM-2026.02.01-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![AGP](https://img.shields.io/badge/AGP-9.4.1-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/build)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-2F4156?style=for-the-badge)](https://developer.android.com/about/versions/oreo)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-35%20(Android%2015)-4A6E7E?style=for-the-badge)](https://developer.android.com/about/versions/15)
[![Offline](https://img.shields.io/badge/Mode-100%25%20Offline-1F7A5C?style=for-the-badge)](#-privasi--keamanan)
[![Tests](https://img.shields.io/badge/Unit%20Tests-30%2F30%20Passing-1F7A5C?style=for-the-badge)](#-panduan-build--pengujian)

<br />

<img src="docs/images/hero-banner.jpg" alt="Offish Document Scanning & Conversion Banner" width="100%" />

<p>
  <a href="#-alur-pemrosesan-internal">Alur Internal</a> •
  <a href="#-fitur-utama">Fitur Utama</a> •
  <a href="#-arsitektur-sistem">Arsitektur</a> •
  <a href="#-stack-teknologi--aset-offline">Teknologi</a> •
  <a href="#-sistem-desain--ikonografi">Desain UI/UX</a> •
  <a href="#-panduan-build--pengujian">Build & Test</a> •
  <a href="#-privasi--keamanan">Privasi</a>
</p>

</div>

---

## ✨ Mengapa Offish?

Offish dibangun dengan pendekatan **Local-First & Zero-Bloat**: seluruh proses pemindaian, pengenalan teks (OCR), pengolahan citra *multi-core*, konversi **Word (`.docx`) ↔ PDF**, serta manipulasi vektor PDF dijalankan langsung di perangkat pengguna tanpa mengunggah dokumen ke server mana pun.

| Pilar | Keunggulan Utama |
| :--- | :--- |
| **🔒 100% Offline & Privat** | Tidak ada server eksternal, tidak ada unggahan dokumen, tidak ada iklan atau watermark paksa — selaras dengan prinsip **UU PDP**. |
| **📄 Konversi Presisi Tinggi** | Bundled `docx-preview` + `JSZip` + **16 font metrik-identik MS Office** (`Word → PDF` ~95–97% identik) & rekonstruksi **Tabula Lattice** (`PDF → Word` ~92–95% identik). |
| **⚡ Vektor PDF Lossless** | Merge, Split, Watermark, dan Tanda Tangan bekerja di level objek vektor **PDFBox-Android** — teks tetap tajam dan dapat diseleksi tanpa rasterisasi ulang. |
| **🧠 Multi-Core Computer Vision** | Pemrosesan citra paralel dengan **Sauvola Dual-Integral Binarization** & **Tile-Interpolated Luminance CLAHE** untuk hasil scan setara dokumen cetak. |
| **📂 Penyimpanan Publik Jelas** | Hasil ekspor tersimpan langsung melalui **MediaStore** ke folder publik `Documents/Offish/` dan `Pictures/Offish/` yang mudah dibuka dari *File Manager*. |

---

## 🧭 Alur Pemrosesan Internal

<p align="center">
  <img src="docs/images/pipeline-overview.jpg" alt="Offish Internal 4-Stage Offline Pipeline" width="100%" />
</p>

*Empat tahap utama pemrosesan lokal Offish: (1) pemindaian kamera & deteksi tepi otomatis, (2) koreksi perspektif & filter dokumen multi-core, (3) konversi dua arah Word ↔ PDF terstruktur, dan (4) penyimpanan PDF vektor offline yang aman.*

```mermaid
flowchart LR
    A["CameraX / Galeri"] --> B["EdgeDetector & PerspectiveTransform"]
    B --> C["ParallelPixelEngine<br/>(Sauvola + Luminance CLAHE)"]
    C --> D["ML Kit OCR (On-Device)"]
    D --> E["DirectPdfWriter / PdfGenerator<br/>(Searchable PDF)"]

    F["Word (.docx)"] --> G["docx-preview + JSZip<br/>(16 Font Metrik MS Office)"]
    G --> H["OffishPdfPrinter<br/>(Headless WebView Vector PDF)"]
    G -. Fallback .-> I["WordToPdfConverter<br/>(Pure-Kotlin OpenXML)"]

    J["PDF Digital / Scan"] --> K["PdfTextExtractor<br/>(Vector Lines + PDImage + RGB)"]
    K --> L["PdfToWordConverter<br/>(Tabula Lattice + ECMA-376 .docx)"]

    E --> M["Lossless PDFBox Toolkit<br/>(Merge • Split • Watermark • Sign)"]
    H --> M
```

---

## 🚀 Fitur Utama

### 1. Intelligent Scanner & Multi-Core Computer Vision (`engine.cv`)
- **Deteksi Tepi Real-Time (`EdgeDetector`)**: Deteksi kontur berbasis gradien Sobel berkecepatan tinggi pada *downscaled proxy* dengan fallback margin otomatis.
- **Koreksi Perspektif & Warp (`PerspectiveTransform`)**: Meluruskan sudut kertas miring secara matematis menggunakan `Matrix.setPolyToPoly` native.
- **Penghapusan Bayangan (`ShadowRemoval`)**: Normalisasi pencahayaan adaptif untuk menghilangkan bayangan tangan maupun ponsel.
- **Mesin Paralel (`ParallelPixelEngine`)**: Eksekusi pemrosesan piksel *row-strip* multi-core yang aman terhadap *re-entrancy* dan pembatalan *thread*.
- **8 Preset Filter Keterbacaan Tinggi (`ImageFilters`)**:
  - `Original` — foto murni tanpa perubahan warna.
  - `Auto Enhance` *(Default)* — **Multi-Core Tile-Interpolated Luminance CLAHE** (Zuiderveld) untuk meratakan pencahayaan tanpa merusak warna tinta.
  - `Teks Jelas (B&W)` — **Sauvola Dual-Integral Adaptive Binarization** ($\sum I$ & $\sum I^2$) yang memutihkan bayangan merata sekaligus menjaga ketajaman goresan huruf tipis.
  - `Grayscale` — skala abu-abu tonal profesional.
  - `Magic Color` — memutihkan latar kertas sambil menonjolkan tinta warna, stempel, dan tanda tangan.
  - `Whiteboard` — mereduksi silau lampu papan tulis.
  - `Tulisan Tangan` — kontras halus yang menjaga goresan pensil tipis.
  - `Sharpen Text` — *unsharp masking* responsif (slider `0..100`) untuk teks kecil.
- **Kontrol Lanjutan**: Slider manual (Kecerahan, Kontras, Ketajaman, Threshold B&W, Denoise, Shadow Removal), saran filter otomatis (`HistogramAnalyzer`), mode **Bandingkan Asli vs Edit**, dan penyimpanan preset kustom.
- **Mode Pemindaian Khusus**: Dokumen Tunggal, **Batch** multi-halaman, **Buku**, dan **KTP / ID Card** 2 sisi dengan proporsi objek asli.

### 2. Konversi `Word (.docx) ↔ PDF` 100% Offline (`engine.word`)

| Arah Konversi | Arsitektur Engine | Kemampuan & Fidelitas |
| :--- | :--- | :--- |
| **`Word (.docx) → PDF`** | `WebViewDocxToPdfEngine` + `OffishPdfPrinter` (Primary) & `WordToPdfConverter` (Fallback) | Membundel `jszip.min.js`, `docx-preview.min.js`, dan `docx_renderer.html` dengan **blokir jaringan total** (`blockNetworkLoads = true`). Memetakan 16 font TTF metrik-identik MS Office (`Carlito`, `Caladea`, `Tinos`, `Arimo`, `Cousine`), normalisasi simbol `Wingdings`/`Symbol`/PUA (`✓`, `☑`, `☐`, `✗`, `•`, `→`, `±`, `≤`, `≥`), serta cetak PDF vektor mengikuti dimensi halaman asli (`w:pgSz`). |
| **`PDF → Word (.docx)`** | `PdfTextExtractor` + `PdfToWordConverter` (PDFBox-Android + Pure-Kotlin Fallback) | Rekonstruksi tabel **Tabula Lattice** dengan sel gabungan horizontal (`<w:gridSpan>`) & vertikal (`<w:vMerge>`), **Nurminen Stream Guard** untuk tata letak 2-kolom/formulir tanpa garis, ekstraksi gambar inline (`PDImage` → `<wp:inline>`), warna teks RGB (`<w:color>`), garis bawah vektor (`<w:u w:val="single"/>`), kompensasi `/Rotate` halaman, dan urutan tag ketat **ECMA-376 `wml.xsd`**. |

### 3. Lossless Vector PDF Toolkit (`engine.pdf`)
- **Pembuat PDF Searchable (`PdfGenerator` & `DirectPdfWriter`)**: Menyusun multi-halaman PDF berkualitas tinggi (A4, Letter, atau ukuran rasio asli gambar) dengan lapisan teks OCR tak kasatmata (`3 Tr`) yang dapat dicari dan disalin.
- **Gabung PDF (`PdfMerger`)**: Penggabungan vektor multi-berkas dengan seleksi rentang halaman ketat (misal: `1-3, 5`, `All`, `Semua`) dan penolakan otomatis token cacat.
- **Pisah PDF (`PdfSplitter`)**: Pemisahan per rentang halaman, per *N* halaman, atau ekstraksi halaman tertentu tanpa rasterisasi.
- **Watermark & Penomoran (`PdfWatermarker`)**: Watermark diagonal transparan berbasis `COSDictionary` Standard 14 Type1 font (zero AFM dependency) serta penomoran `"Halaman X dari Y"` dengan kompensasi rotasi halaman.
- **Tanda Tangan Digital (`PdfSignatureApplier` & `SignaturePad`)**: Kanvas tanda tangan Bezier halus dengan penempatan presisi di atas halaman PDF berotasi sekalipun.
- **Kompresi PDF (`PdfCompressor`)**: Preset Ringan, Sedang, Maksimal, dan target ukuran khusus untuk portal dokumen.
- **Generator KTP / ID Card (`IdCardTemplateGenerator`)**: Menggabungkan sisi depan dan belakang kartu ke dalam 1 halaman A4 siap cetak.
- **Penulisan Atomik & Keamanan**: Setiap operasi simpan PDF memakai berkas sementara `.tmp_*` sebelum menggantikan target, serta mendukung pembacaan PDF berproteksi *owner-password*.

### 4. Manajemen Dokumen & Penyimpanan Publik
- **Pencarian & Filter Cerdas**: Cari berdasarkan nama berkas maupun isi teks OCR, filter per kategori (`Semua`, `Scan`, `Word`, `Merge`, `KTP`, `Favorit`), urutkan, pilih banyak (*batch delete/share*), ganti nama, dan tandai favorit.
- **Penyimpanan MediaStore Transparan (`FileUtils`)**:
  - Dokumen PDF & Word: `Documents/Offish/`
  - Gambar hasil scan/ekspor: `Pictures/Offish/`
- **Penampil PDF Native (`PdfViewerScreen`)**: Berbasis `PdfRenderer` dengan zoom/navigasi halus dan aksi cepat ke semua alat PDF.

---

## 🎨 Sistem Desain & Ikonografi

Offish mengusung palet warna **Nordic Navy & Editorial Paper** yang dirancang nyaman di mata (memenuhi kontras **WCAG AA**) baik pada tema Terang maupun Gelap:

| Peran Warna | Hex | Sampel Visual |
| :--- | :--- | :--- |
| **Nordic Navy (Primary Brand)** | `#2F4156` | ![#2F4156](https://img.shields.io/badge/-%20%20-2F4156?style=flat-square) Branding, CTA utama, header |
| **Slate Teal (Secondary Accent)** | `#4A6E7E` | ![#4A6E7E](https://img.shields.io/badge/-%20%20-4A6E7E?style=flat-square) Aksen sekunder & info |
| **Sky Blue (Highlight & Dark Primary)** | `#C8D9E6` | ![#C8D9E6](https://img.shields.io/badge/-%20%20-C8D9E6?style=flat-square) Garis pemisah & sorotan halus |
| **Editorial Paper (Light Canvas)** | `#F5EFEB` | ![#F5EFEB](https://img.shields.io/badge/-%20%20-F5EFEB?style=flat-square) Latar kertas tanpa silau |
| **Obsidian Navy (Dark Canvas)** | `#141E29` | ![#141E29](https://img.shields.io/badge/-%20%20-141E29?style=flat-square) Latar mode gelap elegan |

- **80 Ikon Vektor Duotone Kustom (`AppIcons.kt`)**: Seluruh ikon general, navigasi, alat PDF, filter dokumen, dan editor gambar dibangun seragam pada viewport `24×24 dp` (diverifikasi otomatis oleh `AppIconsTest.kt`).

---

## 🏛️ Arsitektur Sistem

Proyek mengikuti pola **Clean Architecture + MVVM** dengan pemisahan tanggung jawab yang jelas:

```text
app/src/main/
├── assets/
│   ├── docx_engine/                 # jszip.min.js, docx-preview.min.js, docx_renderer.html
│   └── fonts/                       # 16 TTF metrik MS Office (Carlito, Caladea, Tinos, Arimo, Cousine)
├── java/
│   ├── android/print/
│   │   └── OffishPdfPrinter.kt      # Headless PrintDocumentAdapter bridge untuk WebView → PDF
│   └── com/offish/app/
│       ├── OffishApplication.kt     # Inisialisasi aplikasi & repositori
│       ├── MainActivity.kt          # Entry point, izin dinamis, host Compose Navigation
│       ├── domain/model/            # Document, FilterSettings, Quadrilateral
│       ├── data/repository/         # DocumentRepository, PresetRepository, UserPreferencesRepository
│       ├── engine/
│       │   ├── cv/                  # EdgeDetector, HistogramAnalyzer, ImageFilters,
│       │   │                        # ParallelPixelEngine, PerspectiveTransform, ShadowRemoval
│       │   ├── ocr/                 # OcrEngine (ML Kit Text Recognition on-device)
│       │   ├── pdf/                 # DirectPdfWriter, PdfGenerator, PdfMerger, PdfSplitter,
│       │   │                        # PdfCompressor, PdfWatermarker, PdfSignatureApplier,
│       │   │                        # IdCardTemplateGenerator
│       │   └── word/                # WebViewDocxToPdfEngine, WordToPdfConverter,
│       │                            # PdfTextExtractor, PdfToWordConverter,
│       │                            # DocxFontResolver, DocxStylesAndNumbering, DocxSymbolMapper
│       ├── presentation/
│       │   ├── components/          # AppIcons (80 ikon), DocumentCard, DocumentManageComponents,
│       │   │                        # OffishBranding, SignaturePad, ToolCard
│       │   ├── theme/               # Color, Theme, Type (Material 3)
│       │   ├── navigation/          # NavGraph, Screen
│       │   ├── home/                # HomeScreen
│       │   ├── scanner/             # ScannerScreen (CameraX)
│       │   ├── crop/                # CropScreen
│       │   ├── editor/              # PageEditorScreen, ExportBottomSheet
│       │   ├── tools/               # MergePdf, SplitPdf, CompressPdf, IdCard,
│       │   │                        # Signature, Watermark, WordToPdf
│       │   ├── library/             # LibraryScreen
│       │   ├── viewer/              # PdfViewerScreen
│       │   └── settings/            # SettingsScreen
│       └── util/                    # BitmapUtils, FileUtils (MediaStore public save)
└── res/drawable/app_logo.png        # Logo resmi aplikasi
```

---

## 🧰 Stack Teknologi & Aset Offline

| Kategori | Teknologi / Library | Versi |
| :--- | :--- | :--- |
| **Bahasa & Build** | Kotlin / Android Gradle Plugin | `2.4.21` / `9.4.1` |
| **UI Toolkit** | Jetpack Compose BOM (Material 3) | `2026.02.01` |
| **Navigasi & Lifecycle** | Navigation Compose / Lifecycle | `2.8.4` / `2.8.7` |
| **Kamera** | AndroidX CameraX (`core`, `camera2`, `lifecycle`, `view`) | `1.4.0` |
| **OCR On-Device** | Google ML Kit Text Recognition | `16.0.1` |
| **Vector PDF Engine** | `com.tom-roush:pdfbox-android` | `2.0.27.0` |
| **Offline Word Engine** | `jszip.min.js` & `docx-preview.min.js` *(MIT)* | Bundled in `assets/docx_engine/` |
| **Font Metrik MS Office** | `Carlito`, `Caladea`, `Tinos`, `Arimo`, `Cousine` *(16 TTF)* | Bundled in `assets/fonts/` |
| **Pengujian** | JUnit 4 / `org.json` | `4.13.2` / `20231013` |

---

## 🛠️ Panduan Build & Pengujian

### Prasyarat
- **JDK 17** atau **JDK 25** (OpenJDK / Oracle / Android Studio JBR)
- **Android SDK** API `35` dengan *build-tools* terpasang (Min SDK `26`)

### 1. Menjalankan Unit Test & Build APK Debug (Windows PowerShell)
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --max-workers=2
```

### 2. Menjalankan Unit Test & Build APK Debug (macOS / Linux)
```bash
./gradlew testDebugUnitTest assembleDebug --max-workers=2
```

Output APK Debug akan dihasilkan di:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### Ringkasan Suite Pengujian (`30/30` Lulus)

| Test Suite | Cakupan Verifikasi | Status |
| :--- | :--- | :---: |
| `AlgorithmTest` | Ordering poligon perspektif, preset filter, `ParallelPixelEngine`, **Sauvola threshold**, & **CLAHE LUT** clipping/monotonisitas | **8 / 8** |
| `PdfToolkitTest` | Validasi rentang halaman ketat, kualitas 300 DPI, round-trip `DirectPdfWriter` + OCR, lossless vector merge/watermark/split | **9 / 9** |
| `WordToPdfConverterTest` | Mapping simbol Wingdings/Symbol/PUA, styles/numbering, tabel merge, klasifikasi font MS Office (`Aptos`, `Microsoft Sans Serif`), & verifikasi 19 aset offline | **8 / 8** |
| `PdfToWordConverterTest` | Ekstraksi stream uncompressed & FlateDecode, **Tabula Lattice** (`<w:gridSpan>` + `<w:vMerge>`), garis bawah vektor, warna RGB, & urutan tag **ECMA-376** | **4 / 4** |
| `AppIconsTest` | Konsistensi viewport `24×24 dp` & validitas vektor untuk seluruh **80 ikon** di `AppIcons` | **1 / 1** |

---

## 🔒 Privasi & Keamanan

- **Zero Network pada Mesin Dokumen**: `WebViewDocxToPdfEngine` secara eksplisit memblokir semua akses jaringan (`blockNetworkLoads = true`, `blockNetworkImage = true`, `allowUniversalAccessFromFileURLs = false`, `allowContentAccess = false`).
- **Crash-Safe Renderer**: Menangani `onRenderProcessGone` pada Android 8+ serta membebaskan buffer Base64 per-chunk agar konsumsi memori tetap terkendali.
- **Kepatuhan UU PDP**: Seluruh data gambar, teks OCR, tanda tangan, dan berkas PDF diproses secara lokal di perangkat pengguna.

---

<div align="center">

Dibangun dengan fokus pada **kualitas dokumen**, **kecepatan offline**, dan **privasi pengguna**.

*Offish — Scan Crisp. Convert Accurately. Stay Private.*

</div>
