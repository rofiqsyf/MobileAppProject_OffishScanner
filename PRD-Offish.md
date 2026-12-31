# PRD — Offish: Aplikasi Android Scan & PDF Toolkit

**Versi:** 1.0 (Draft) · **Platform:** Android (min. SDK 26 / Android 8.0) · **Status:** Untuk review

## 1. Ringkasan Eksekutif

Offish adalah aplikasi Android all-in-one untuk **memindai dokumen fisik menjadi PDF berkualitas tinggi**, **mengonversi Word ↔ PDF**, **menggabungkan beberapa PDF**, serta mengelola dokumen (split, kompres, OCR, tanda tangan, dan proteksi password). Diferensiasi utama ada pada **pipeline scan cerdas**: auto-crop, koreksi perspektif, perataan (deskew), penghapusan bayangan, dan **filter teks yang dapat dikonfigurasi** agar hasil scan mudah dibaca, bahkan dari foto dengan pencahayaan buruk.

## 2. Latar Belakang & Problem Statement

| Masalah | Dampak pada pengguna |
|---|---|
| Foto dokumen dari kamera biasa miring, bergelombang, berbayang | Dokumen tampak tidak profesional dan sulit dibaca |
| Konversi Word ↔ PDF sering memerlukan laptop atau website yang dibatasi kuota/watermark | Alur kerja terputus saat mobile |
| Menggabungkan banyak PDF (berkas pendaftaran, tugas, laporan) merepotkan | Pengguna memakai beberapa aplikasi berbeda |
| Aplikasi sejenis memasang watermark, iklan agresif, atau paywall pada fitur dasar | Frustrasi dan kehilangan kepercayaan |
| Kekhawatiran privasi saat dokumen sensitif (KTP, ijazah, kontrak) diunggah ke server | Pengguna ragu memakai layanan cloud |

**Problem statement:** Pengguna membutuhkan satu aplikasi Android yang cepat, privat, dan bebas watermark untuk mengubah dokumen fisik maupun digital menjadi PDF yang rapi dan mudah dibaca.

## 3. Tujuan & Success Metrics

### 3.1 Tujuan Produk

1. Menyediakan hasil scan yang **siap kirim** dengan sesedikit mungkin langkah manual.
2. Menyediakan toolkit PDF inti (convert, merge, split, compress) yang **bekerja offline** sebisa mungkin.
3. Menjaga privasi: pemrosesan **on-device secara default**.

### 3.2 Success Metrics (target 3 bulan pasca-rilis)

| Metrik | Target |
|---|---|
| Waktu dari buka aplikasi → PDF hasil scan 1 halaman tersimpan | ≤ 20 detik |
| Scan-to-PDF completion rate (mulai scan → export) | ≥ 75% |
| Rating Play Store | ≥ 4,4 |
| Crash-free sessions | ≥ 99,5% |
| Retensi D30 | ≥ 20% |
| Akurasi deteksi tepi dokumen (diuji manual pada dataset internal) | ≥ 92% |

## 4. Target Pengguna & Persona

| Persona | Kebutuhan utama | Fitur kunci |
|---|---|---|
| **Mahasiswa / pelajar** | Scan catatan, jurnal, tugas; gabung tugas jadi satu PDF; Word → PDF untuk submit | Scan batch, filter teks, merge, Word→PDF |
| **Pencari kerja / pendaftar** | Berkas pendaftaran (KTP, ijazah, CV) dalam satu PDF dengan ukuran file terbatas | Mode ID card, compress, merge |
| **Pekerja kantoran / UMKM** | Scan nota, kontrak, tanda tangan dokumen | Scan, e-signature, password, OCR |
| **Guru / dosen** | Digitalisasi materi, konversi PDF → Word untuk diedit | PDF→Word, OCR, split |

## 5. Scope

### 5.1 In Scope (MVP – v1.0)

- Scan to PDF dengan auto-cleanup dan filter yang dapat diatur
- Word → PDF dan PDF → Word
- Merge PDF
- Manajemen dokumen lokal (library, rename, hapus, bagikan)
- Fitur tambahan prioritas tinggi: Split, Compress, Reorder/Rotate halaman, Image → PDF

### 5.2 Out of Scope (v1.0)

- Kolaborasi real-time multi-user
- Versi iOS dan web
- Editor PDF penuh (edit teks asli di dalam PDF)
- Akun pengguna wajib (aplikasi dapat dipakai tanpa login)

### 5.3 Prioritisasi (MoSCoW)

| Prioritas | Fitur |
|---|---|
| **Must** | Scan + auto-cleanup, filter, Word↔PDF, Merge, Library dokumen, Share |
| **Should** | OCR (teks dapat dicari), Compress, Split, Reorder/Rotate/Delete halaman, Image→PDF, Batch scan |
| **Could** | E-signature, Password protect/unlock, Watermark, Nomor halaman, Mode KTP/ID, PDF→Gambar, Backup cloud |
| **Won't (sekarang)** | Editor teks PDF, kolaborasi, AI summarization |

## 6. Kebutuhan Fungsional

### 6.1 Scan to PDF

**Alur utama:** Kamera → Deteksi tepi otomatis → Auto-capture → Crop & koreksi perspektif → Auto-cleanup + filter → Tambah halaman / Selesai → Export PDF.

#### 6.1.1 Pengambilan Gambar (Capture)

- **FR-S1** Live preview kamera dengan overlay deteksi tepi dokumen secara real-time.
- **FR-S2** Mode capture: *Auto-capture* (otomatis ketika dokumen stabil dan terdeteksi), *Manual*, dan *Batch* (banyak halaman berturut-turut).
- **FR-S3** Kontrol flash (auto/on/off), pengingat bila gambar blur atau terlalu gelap, dan indikator kemiringan perangkat.
- **FR-S4** Impor dari galeri (satu atau banyak gambar).
- **FR-S5** Mode khusus: *Dokumen*, *KTP/ID Card* (dua sisi dalam satu halaman), *Buku* (dua halaman terbuka dipisah otomatis), *Whiteboard*.

#### 6.1.2 Auto-Cleanup (Rapikan Otomatis)

Setiap gambar melewati pipeline berikut, dengan tiap tahap dapat diaktifkan/dinonaktifkan di pengaturan:

| Tahap | Fungsi | Pendekatan teknis |
|---|---|---|
| 1. Deteksi tepi dokumen | Menemukan 4 sudut kertas | Canny + `findContours` + approx polygon; fallback ke ML Kit Document Scanner |
| 2. Koreksi perspektif | Meluruskan kertas yang difoto dari sudut | Homography (`getPerspectiveTransform` + `warpPerspective`) |
| 3. Auto-crop | Membuang latar belakang di luar kertas | Hasil dari tahap 1–2 + margin aman yang dapat diatur |
| 4. Deskew | Meluruskan teks yang miring | Hough Transform / minimum-area rectangle pada piksel teks |
| 5. Normalisasi pencahayaan | Menghapus bayangan dan pencahayaan tidak merata | Background estimation (morphological closing / gaussian blur besar) lalu pembagian gambar |
| 6. Denoise | Mengurangi bintik/noise | Non-local means ringan atau bilateral filter |
| 7. Peningkatan kontras | Menegaskan teks terhadap latar | CLAHE pada kanal luminance |
| 8. Auto-rotate orientasi | Memperbaiki halaman terbalik/90° | Deteksi orientasi via OCR/ML Kit |

- **FR-S6** Pengguna dapat **menyesuaikan sudut crop secara manual** (drag handle dengan magnifier) dan membatalkan hasil auto-cleanup per halaman (*Reset ke original*).
- **FR-S7** Seluruh pipeline berjalan **on-device**; target ≤ 1,5 detik per halaman (12 MP) pada perangkat kelas menengah.

#### 6.1.3 Filter & Pengaturan Keterbacaan Teks

**Preset filter** (dengan thumbnail pratinjau langsung):

| Filter | Kegunaan terbaik | Karakteristik |
|---|---|---|
| **Original** | Dokumen berwarna/foto | Tanpa pemrosesan warna |
| **Auto Enhance** *(default)* | Semua dokumen umum | Normalisasi cahaya + kontras adaptif, warna tetap natural |
| **Teks Jelas (B&W Document)** | Dokumen teks, fotokopi | Adaptive threshold; latar putih bersih, teks hitam tajam |
| **Grayscale** | Dokumen dengan gambar abu-abu | Hemat ukuran file, tampilan profesional |
| **Magic Color** | Dokumen berwarna (brosur, slide) | Latar diputihkan, warna tinta ditonjolkan |
| **Whiteboard** | Papan tulis | Menghapus pantulan dan menguatkan spidol |
| **Tulisan Tangan** | Catatan tangan/pensil | Mempertahankan goresan tipis, threshold lebih lembut |
| **Sharpen Text** | Teks buram/kecil | Unsharp mask pada tepi teks |

**Pengaturan manual (slider) — dapat disimpan sebagai preset kustom:**

- Brightness, Contrast, Sharpness (semuanya −100…+100)
- Threshold / Tingkat Hitam-Putih (khusus filter B&W)
- Denoise (Off / Low / Medium / High)
- Saturation dan Shadow Removal strength
- Resolusi output: 150 / 200 / 300 DPI

**Kebutuhan:**

- **FR-S8** Pratinjau filter ditampilkan real-time (≤ 100 ms latensi slider pada pratinjau resolusi rendah, lalu diterapkan ulang pada resolusi penuh saat export).
- **FR-S9** Opsi *Apply to all pages* atau *Apply to this page only*.
- **FR-S10** Pengguna dapat menyimpan hingga 10 **preset kustom** (misalnya "Nota Thermal", "Fotokopi Buram").
- **FR-S11** Fitur **Compare** (tekan-tahan untuk melihat versi original vs hasil).
- **FR-S12** *Smart filter suggestion*: aplikasi menyarankan filter berdasarkan analisis histogram (dominasi warna, kontras, rasio tinta).

#### 6.1.4 Pengeditan Halaman & Export

- **FR-S13** Reorder (drag & drop), rotate, delete, duplikat, dan sisipkan halaman baru.
- **FR-S14** Export ke PDF dengan opsi: ukuran kertas (A4/Letter/Auto-fit), orientasi, margin, kualitas (Small/Medium/High), dan **OCR toggle** (searchable PDF).
- **FR-S15** Opsi simpan juga sebagai JPG/PNG dan teks hasil OCR (.txt).

### 6.2 Konversi Word ↔ PDF

#### 6.2.1 Kebutuhan

- **FR-C1** Word (.doc, .docx) → PDF dengan menjaga layout, font, gambar, dan tabel.
- **FR-C2** PDF → Word (.docx) yang dapat diedit; untuk PDF hasil scan, otomatis memakai OCR.
- **FR-C3** Pilih file dari penyimpanan, Google Drive, atau melalui *Share/Open with* dari aplikasi lain.
- **FR-C4** Konversi batch (beberapa file sekaligus) dan indikator progres dengan opsi pembatalan.
- **FR-C5** Tampilkan peringatan bila font tidak tersedia dan terdapat substitusi font.

#### 6.2.2 Perbandingan Pendekatan Teknis

| Pendekatan | Kelebihan | Kekurangan | Rekomendasi |
|---|---|---|---|
| **A. On-device murni** (Apache POI + PDFBox untuk Word→PDF; ekstraksi teks/layout untuk PDF→Word) | Offline, privat, tanpa biaya server | Fidelity layout rendah pada dokumen kompleks; ukuran APK besar; Apache POI berat di Android | Cocok untuk dokumen sederhana |
| **B. Cloud/server-side** (LibreOffice headless atau API komersial seperti Adobe PDF Services) | Fidelity tinggi, mendukung format kompleks, tidak membebani baterai | Perlu internet, biaya server per konversi, risiko privasi | Cocok untuk PDF→Word kualitas tinggi |
| **C. Hybrid** *(direkomendasikan)* | Word→PDF sederhana & merge tetap offline; konversi kompleks lewat server dengan persetujuan eksplisit | Kompleksitas implementasi dan dua jalur yang harus dijaga | Kompromi terbaik antara privasi dan kualitas |

**Keputusan awal:** Pendekatan **C (Hybrid)**. Fallback cloud memerlukan **opt-in eksplisit** dan file dihapus otomatis dari server setelah konversi (maks. 1 jam).

> **Catatan lisensi:** iText bersifat AGPL/komersial — hindari untuk aplikasi closed-source tanpa lisensi komersial. Alternatif: Apache PDFBox (port Android, Apache 2.0) dan `PdfRenderer` bawaan Android untuk rendering.

### 6.3 Gabungkan PDF (Merge)

- **FR-M1** Pilih banyak file PDF (dan opsional gambar/Word yang otomatis dikonversi) dari penyimpanan atau dari Library.
- **FR-M2** Urutkan dengan drag & drop; pratinjau thumbnail per file; tampilkan jumlah halaman dan ukuran total.
- **FR-M3** **Merge tingkat halaman**: pilih rentang halaman tertentu per file (misal `1-3, 7`).
- **FR-M4** Opsi: pertahankan *bookmark*, pembuatan daftar isi sederhana, penamaan file output otomatis.
- **FR-M5** Menangani PDF terenkripsi (minta password), batas ukuran dengan peringatan memori, dan proses streaming agar tidak OOM pada file besar.
- **FR-M6** Dapat dibatalkan dan dilanjutkan (resumable) bila aplikasi masuk background.

### 6.4 Fitur Tambahan (Usulan)

| # | Fitur | Manfaat | Prioritas |
|---|---|---|---|
| 1 | **OCR (Searchable PDF & ekstraksi teks)** | Teks dapat dicari, disalin, dan diekspor; mendukung Bahasa Indonesia & Inggris | Should |
| 2 | **Compress PDF** (preset: Ringan/Sedang/Maksimal, atau target ukuran, misal ≤ 500 KB) | Memenuhi batas upload portal pendaftaran/instansi | Should |
| 3 | **Split PDF** (per rentang, per N halaman, ekstrak halaman) | Mengambil bagian tertentu dari dokumen besar | Should |
| 4 | **Organize pages** (reorder, rotate, delete) | Perbaikan cepat tanpa scan ulang | Should |
| 5 | **Image → PDF** dan **PDF → Image** | Fleksibilitas format | Should |
| 6 | **E-signature** (gambar tanda tangan, simpan beberapa, tempel di halaman mana pun) | Menandatangani dokumen tanpa cetak | Could |
| 7 | **Password protect / Unlock PDF** | Keamanan dokumen sensitif | Could |
| 8 | **Watermark & nomor halaman** | Branding atau penandaan dokumen | Could |
| 9 | **Mode KTP/ID** dengan template (depan-belakang pada satu halaman A4) | Kebutuhan umum di Indonesia | Could |
| 10 | **Anotasi** (highlight, underline, teks, gambar) | Review cepat | Could |
| 11 | **Folder, tag, dan pencarian** (nama + isi OCR) | Organisasi dokumen | Should |
| 12 | **Backup & sinkronisasi** (Google Drive; opsional) | Cadangan dan lintas perangkat | Could |
| 13 | **Shortcut, Widget, dan Quick Settings Tile "Scan"** | Akses cepat satu ketukan | Could |
| 14 | **Dark mode & aksesibilitas** (TalkBack, ukuran teks dinamis) | Inklusivitas | Must |
| 15 | **Smart Naming** (nama file otomatis dari judul/tanggal hasil OCR) | Menghemat waktu rename | Could |

## 7. Arsitektur & Pendekatan Teknis

### 7.1 Tech Stack yang Diusulkan

| Lapisan | Teknologi |
|---|---|
| Bahasa & UI | Kotlin, Jetpack Compose, Material 3 |
| Arsitektur | Clean Architecture + MVVM, prinsip SOLID, unidirectional data flow |
| DI | Hilt |
| Kamera | CameraX (`ImageAnalysis` untuk deteksi tepi real-time) |
| Image processing | OpenCV for Android; opsional ML Kit Document Scanner sebagai fallback |
| OCR | ML Kit Text Recognition (on-device); opsional Tesseract |
| PDF | Android `PdfRenderer` (render), Apache PDFBox-Android (manipulasi/merge/split), `PdfDocument` (pembuatan dari bitmap) |
| Word | Apache POI (terbatas) / server-side untuk fidelity tinggi |
| Persistensi | Room (metadata dokumen), DataStore (preferensi), Storage Access Framework / MediaStore |
| Background | WorkManager + Foreground Service untuk job panjang |
| Testing | JUnit5, MockK, Turbine, Espresso/Compose UI test, Macrobenchmark |

### 7.2 Pertimbangan Algoritma & Kompleksitas

Untuk gambar berukuran *N* piksel:

| Operasi | Kompleksitas | Catatan optimasi |
|---|---|---|
| Gaussian blur / normalisasi cahaya (kernel k) | O(N · k) atau O(N) jika separable | Gunakan kernel separable; downscale untuk estimasi latar |
| Canny + kontur | O(N) | Jalankan pada versi downscale (±640 px) lalu petakan sudut ke resolusi penuh |
| Adaptive threshold (window w) | O(N) dengan integral image | Hindari implementasi naif O(N · w²) |
| Hough Transform (deskew) | O(E · θ), E = jumlah titik tepi | Batasi rentang sudut ±15° dan sample titik |
| CLAHE | O(N) | Tile size 8×8 sebagai default |
| Merge PDF (total P halaman) | O(P), memori O(1) per halaman bila streaming | Hindari memuat seluruh dokumen ke RAM |

**Strategi performa:** proses pratinjau di resolusi rendah, terapkan resolusi penuh hanya saat export; pakai `Dispatchers.Default` untuk komputasi dan `Dispatchers.IO` untuk file; daur ulang `Bitmap`/`Mat` (pooling) untuk mencegah OOM; proses halaman secara paralel terbatas (maks. jumlah core − 1).

### 7.3 Perbandingan Pendekatan Deteksi Dokumen

| Pendekatan | Kelebihan | Kekurangan |
|---|---|---|
| **OpenCV klasik** (Canny + kontur) | Ringan, dapat dikustomisasi penuh, tanpa ketergantungan Google | Rentan pada latar berpola/kontras rendah |
| **ML Kit Document Scanner** | Akurasi tinggi, UI siap pakai, pembaruan lewat Play Services | Kustomisasi terbatas, bergantung Google Play Services |
| **Model ML kustom (TFLite segmentasi)** | Paling robust pada kondisi sulit | Perlu dataset, training, dan maintenance model |

**Rekomendasi:** OpenCV sebagai jalur utama untuk kontrol penuh atas filter, dengan ML Kit sebagai fallback ketika deteksi gagal; evaluasi TFLite pada v2.

## 8. Alur Pengguna & Layar Utama

1. **Onboarding singkat** (3 layar, dapat dilewati) + permintaan izin kamera *just-in-time*.
2. **Home** — tombol Scan besar, grid alat (Word→PDF, PDF→Word, Merge, Split, Compress, ...), dokumen terbaru.
3. **Scanner** — preview kamera, toggle mode, flash, auto-capture, thumbnail halaman terkumpul.
4. **Editor Halaman** — crop, rotate, filter & slider, compare, reorder.
5. **Export Sheet** — nama file, kualitas, OCR, lokasi simpan, Share.
6. **Tool Screens** — alur seragam: *pilih file → atur opsi → proses → hasil & share*.
7. **Library** — folder, tag, pencarian, aksi massal.
8. **Settings** — default filter, preset kustom, DPI, bahasa OCR, tema, privasi (opt-in cloud), backup.

**Prinsip UX:** satu tangan, maksimal 3 ketukan untuk alur inti, state kosong yang informatif, undo untuk aksi destruktif, dan progres yang jelas untuk operasi > 2 detik.

## 9. Kebutuhan Non-Fungsional

| Kategori | Kebutuhan |
|---|---|
| **Performa** | Cold start ≤ 2 dtik; auto-cleanup ≤ 1,5 dtik/halaman; merge 100 halaman ≤ 10 dtik pada perangkat menengah |
| **Kompatibilitas** | Android 8.0+ (API 26), target API terbaru; perangkat RAM ≥ 3 GB; dukungan layar tablet/foldable |
| **Ukuran aplikasi** | ≤ 60 MB (gunakan App Bundle, ABI split, dan modul dinamis untuk OCR/bahasa) |
| **Offline** | Scan, merge, split, compress, Image→PDF, Word→PDF sederhana bekerja tanpa internet |
| **Privasi & keamanan** | Pemrosesan lokal secara default; cloud hanya dengan opt-in; enkripsi at-rest opsional (Android Keystore); tanpa analytics yang memuat isi dokumen; kepatuhan UU PDP (Indonesia) |
| **Aksesibilitas** | Kontras WCAG AA, label TalkBack, target sentuh ≥ 48 dp |
| **Lokalisasi** | Bahasa Indonesia dan Inggris sejak v1.0 |
| **Keandalan** | Crash-free ≥ 99,5%; autosave draft scan; pemulihan setelah proses terhenti |
| **Izin minimal** | Kamera; akses file melalui Storage Access Framework (tanpa `MANAGE_EXTERNAL_STORAGE`) |

## 10. Monetisasi (Usulan)

**Model freemium tanpa watermark pada fitur inti:**

| Tier | Isi |
|---|---|
| **Free** | Scan tak terbatas, filter dasar, merge, split, Image→PDF, iklan non-intrusif (banner di Library saja) |
| **Pro** (langganan / sekali beli) | Bebas iklan, OCR tak terbatas, PDF→Word kualitas tinggi (cloud), batch convert, e-signature tak terbatas, backup cloud, preset kustom tak terbatas |

Prinsip: tidak ada watermark paksa, tidak ada paywall pada alur scan dasar.

## 11. Analytics & Instrumentasi

- **Event:** `scan_started`, `auto_capture_success`, `filter_applied(type)`, `export_completed(format, pages, duration)`, `convert_started/finished(type, mode)`, `merge_completed(file_count)`, `paywall_viewed`.
- **Kualitas:** crash rate, ANR, waktu pemrosesan per tahap pipeline, tingkat kegagalan deteksi tepi.
- **Privasi:** tidak merekam isi atau nama file; analytics dapat dimatikan di Settings.

## 12. Risiko & Mitigasi

| Risiko | Dampak | Mitigasi |
|---|---|---|
| Fidelity Word↔PDF rendah pada layout kompleks | Ulasan negatif | Hybrid cloud opt-in; peringatan substitusi font; test suite dokumen uji |
| OOM pada gambar resolusi tinggi / PDF besar | Crash | Downscale pratinjau, bitmap pooling, streaming merge |
| Fragmentasi perangkat (kamera, RAM) | Performa tidak konsisten | Device lab + Firebase Test Lab; mode kualitas adaptif |
| Deteksi tepi gagal pada latar sulit | Hasil scan buruk | Crop manual yang mudah, fallback ML Kit, saran pencahayaan |
| Lisensi library (AGPL, dll.) | Risiko hukum | Audit lisensi sejak awal; hindari iText tanpa lisensi |
| Kebijakan penyimpanan Play Store (scoped storage) | Penolakan rilis | Gunakan SAF/MediaStore, tanpa izin broad storage |
| Kekhawatiran privasi pengguna | Churn | Proses on-device, kebijakan privasi jelas, opt-in cloud |

## 13. Acceptance Criteria Fitur Inti

**Scan & Auto-cleanup**

- Diberi foto dokumen A4 miring ≤ 30° dengan bayangan, aplikasi menghasilkan halaman terluruskan, ter-crop, dan latar merata tanpa input manual pada ≥ 90% sampel uji.
- Mengganti filter memperbarui pratinjau dalam ≤ 100 ms (resolusi pratinjau).
- Preset kustom yang disimpan tetap tersedia setelah aplikasi ditutup dan dibuka kembali.

**Word ↔ PDF**

- Dokumen .docx berisi teks, gambar, dan tabel sederhana dikonversi ke PDF dengan jumlah halaman identik ±1 pada ≥ 95% sampel uji.
- PDF → Word dari PDF hasil scan menghasilkan teks yang dapat diedit melalui OCR dengan akurasi karakter ≥ 95% pada dokumen cetak berkualitas baik.

**Merge**

- Menggabungkan 10 PDF (total 200 halaman) menghasilkan satu file dengan urutan sesuai pilihan pengguna tanpa kehilangan halaman, dan tanpa crash pada perangkat RAM 3 GB.

## 14. Roadmap & Milestone

| Fase | Durasi (estimasi) | Cakupan |
|---|---|---|
| **0. Discovery & Desain** | 3 minggu | Riset kompetitor, user interview, wireframe & prototype (Figma), PoC pipeline scan |
| **1. MVP (v1.0)** | 10–12 minggu | Scan + auto-cleanup + filter, Word↔PDF, Merge, Library, Image→PDF |
| **2. Beta Tertutup** | 3 minggu | Uji perangkat, perbaikan performa, kalibrasi filter |
| **3. v1.1** | 6 minggu | OCR, Compress, Split, Organize pages, Mode KTP |
| **4. v1.2** | 6 minggu | E-signature, Password, Watermark, Backup cloud, Pro tier |
| **5. v2.0** | TBD | Model segmentasi TFLite, anotasi, widget, tablet UX penuh |

## 15. Open Questions

1. Apakah PDF→Word kualitas tinggi akan memakai server sendiri atau API pihak ketiga (biaya per konversi vs. biaya infrastruktur)?
2. Apakah target pasar awal hanya Indonesia (prioritas OCR Bahasa Indonesia, mode KTP) atau global?
3. Model monetisasi final: langganan, pembelian sekali bayar, atau keduanya?
4. Apakah diperlukan akun pengguna sejak v1.0 atau cukup anonim + backup Google Drive?
5. Batas ukuran file dan jumlah halaman maksimum untuk tier Free?

## 16. Lampiran: Dataset & Rencana Uji Kualitas

- Kumpulkan ≥ 300 sampel uji: nota thermal, fotokopi buram, buku terbuka, kertas berbayang, tulisan tangan, KTP, dan dokumen berwarna.
- Evaluasi: akurasi deteksi tepi (IoU ≥ 0,95), keterbacaan teks (Character Error Rate OCR sebelum vs sesudah filter), serta waktu proses per tahap.
- Lakukan A/B test internal untuk menentukan filter default (*Auto Enhance* vs *Teks Jelas*).
