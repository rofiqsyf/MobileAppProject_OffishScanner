# Offish Companion Server — Mode Ultra-Akurat (Self-Hosted)

Server pendamping **opsional** untuk mengaktifkan konversi **~98–99%** tanpa mengirim dokumen ke layanan cloud pihak ketiga:
- **`Word (.doc / .docx / .odt) → PDF`**: Menggunakan **Gotenberg 8 (LibreOffice)** — mendukung penuh file `.doc` lama, Chart, SmartArt, WordArt, dan teks Arab/RTL.
- **`PDF → Word (.docx)`**: Menggunakan **IBM Docling (MIT, CPU-friendly)** + `python-docx` untuk ekstraksi tata letak & tabel AI.

> Secara default, **Offish Android tetap 100% offline** (menggunakan `docx-preview` + `omml2mathml` + SVG Charts + `PP-DocLayout-S` + `SLANet_plus`). Server ini hanya dipakai jika Anda menyalakan **Mode Ultra-Akurat** di menu **Pengaturan**.

## Cara Menjalankan (1 Perintah)

```bash
cd server
# Opsional: set token keamanan
export OFFISH_API_TOKEN="rahasia-saya"
docker compose up -d --build
```

Lalu di aplikasi **Offish** → **Pengaturan** → **Mode Ultra-Akurat (Server Privat)**, masukkan:
- **URL Server**: `http://<IP-KOMPUTER-ANDA>:8080`
- **Bearer Token**: sesuai `OFFISH_API_TOKEN` (kosongkan jika tidak disetel)

## Cek Status Server
```bash
curl http://localhost:8080/health
```
