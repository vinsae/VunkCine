# LUMORA PRO

Kamera Android native (Kotlin, Jetpack Compose, CameraX + Camera2 interop). Offline, tanpa akun, tanpa internet. Android 10+.

> Status: semua fitur di tabel "Ada" sudah **lolos build dan unit test** di GitHub Actions, tetapi **belum dites di HP**. Anggap beta.

## Install

1. Tab **Actions** → run terbaru yang hijau → unduh artifact **LumoraPro-debug** (perlu login GitHub).
2. Ekstrak zip, pindahkan APK ke HP, buka, izinkan "install dari sumber tidak dikenal".
3. Jika versi lama menolak di-update, uninstall dulu (tiap build CI bisa memakai debug key berbeda). File di `DCIM/LUMORA` tidak ikut terhapus.

Build lokal (opsional): JDK 17+, Android SDK 37, Gradle 9.6 → `gradle testDebugUnitTest assembleDebug`.

## Struktur (`app/src/main/java/com/lumora/pro`)

| Folder | Isi |
|---|---|
| `ui/` | Layar kamera, galeri, editor, bottom sheet, tema |
| `camera/` | ViewModel, sesi CameraX, model |
| `camera/controls/`, `camera/capture/` | Kontrol manual; foto, video, Live Photo |
| `effects/` | Render OpenGL (stabilisasi dan LUT) |
| `stabilization/` | Matematika EIS giroskop (Kotlin murni, ada unit test) |
| `color/` | Preset, parser `.cube`, pembuat LUT (Kotlin murni, ada unit test) |
| `gallery/` | Daftar media, hapus, ekspor, editor warna |
| `sensors/`, `device/`, `settings/`, `storage/` | Sensor, pemindai perangkat, preferensi, MediaStore |

## Fitur

| Fitur | Status | Syarat / batasan |
|---|---|---|
| Foto, video, ganti kamera, flash, zoom, tap fokus, grid, level | Ada | Sesuai hardware |
| ISO, shutter, fokus manual, WB, EV | Ada | Manual butuh `MANUAL_SENSOR` |
| Resolusi, FPS, bitrate | Ada | Sesuai kemampuan kamera |
| RAW (DNG) + JPEG | Ada | Hanya mode foto, kamera yang mendukung RAW |
| Stabilisasi Hardware | Ada | EIS bawaan yang dibuka ke CameraX |
| Zoom 1×/2×/5×, lensa ultrawide/tele | Ada | Di atas 1× adalah zoom digital kecuali HP membuka lensa lain ke aplikasi pihak ketiga |
| Olahan foto Auto/HDR/Malam | Ada | CameraX Extensions, hanya jika vendor HP menyediakannya; mematikan kontrol manual |
| Stabilisasi dari gambar | Eksperimental | Tanpa sensor; hanya geser (bukan rotasi/rolling shutter); crop 6-18% |
| Stabilisasi Gyro Assisted | Eksperimental | Kamera belakang + giroskop; ada crop; tidak menghapus motion blur |
| Live Photo | Ada | Klip ±2,5 dtk **setelah** shutter (tanpa buffer sebelum shutter) |
| Preset, `.cube`, slider warna | Ada | Monitoring atau direkam ke video; foto lewat editor galeri |
| Galeri: preview, putar, info, bagikan, ekspor, hapus | Ada | Hanya file buatan app ini |
| Post Stabilization (video yang sudah direkam) | **Belum** | Menunggu verifikasi sinkron giroskop di HP |
| Tema terang, pilihan bahasa | **Belum** | Saat ini gelap, Bahasa Indonesia |
| APK release | **Belum** | Perlu signing key milik kamu |

Batasan lain:
- Monitoring LUT (tanpa direkam) tidak bisa bersamaan dengan Gyro Assisted.
- Salinan foto berwarna dibatasi 4096 px sisi panjang.
- Info ISO/shutter/WB tidak tersimpan di file video.

## Checklist tes di HP

- [ ] Pertama buka: izin kamera, laporan kompatibilitas muncul
- [ ] Foto (orientasi benar saat HP miring), lalu RAW jika tersedia
- [ ] Video dengan suara, lalu dengan izin mikrofon ditolak
- [ ] Ganti kamera dan mode berkali-kali; tekan Home saat merekam
- [ ] ISO/shutter manual lalu kembali Auto; tiap resolusi dan FPS
- [ ] **Gyro Assisted**: rekam sambil jalan, bandingkan dengan Mati. Cek gambar tidak terbalik, tidak "melawan arah", tidak ada tepi hitam
- [ ] Zoom: tombol 1×/2×/5×, pinch, lensa lain jika muncul
- [ ] Foto Olahan Mati vs Auto/HDR/Malam
- [ ] **LUT**: warna preview benar; "Rekam LUT" ikut di file, "Monitoring" tidak
- [ ] **Live Photo**: tersimpan, muncul satu item di galeri, klip bisa diputar
- [ ] Galeri: hapus, bagikan, ekspor, editor warna
- [ ] Rekam 10 menit, perhatikan panas dan frame drop

## Catatan

- Stabilisasi "Auto": EIS bawaan, lalu giroskop, lalu analisis gambar (crop 6%).
- Zoom video dibatasi 3× agar gambar tidak pecah.
- Kunci ISO: ketuk nilai ISO. Kamera tanpa kontrol manual memakai AE lock.
- Lensa fixed focus tidak bisa auto fokus. Lensa tanpa AF terus-menerus difokuskan ulang tiap 3 detik.
- Di listrik 50 Hz, shutter 1/50 atau 1/100 mengurangi flicker.
- Orientasi aplikasi dikunci portrait; hasil foto/video mengikuti posisi HP.
