# LUMORA PRO

Kamera Android native (Kotlin, Jetpack Compose, CameraX + Camera2 interop). Offline, tanpa akun.

> Status: Phase 1. Dikompilasi oleh GitHub Actions; **belum dites di HP**.

## Build

Push ke branch `main`, buka tab **Actions**, unduh artifact **LumoraPro-debug**.
Lokal: JDK 17+, Android SDK 37, Gradle 9.6 → `gradle testDebugUnitTest assembleDebug`.

## Struktur (`app/src/main/java/com/lumora/pro`)

| Folder | Isi |
|---|---|
| `ui/` | Layar kamera, viewfinder, bottom sheet, tema |
| `camera/` | ViewModel, sesi CameraX, model |
| `camera/controls/` | Kontrol manual (Camera2 interop) |
| `camera/capture/` | Foto dan video |
| `sensors/`, `device/`, `settings/`, `storage/` | Level, pemindai perangkat, preferensi, MediaStore |
| `stabilization/` | Matematika EIS giroskop (disiapkan untuk Phase 3, belum dipakai UI) |

## Fitur

| Fitur | Status | Syarat perangkat |
|---|---|---|
| Foto, video, ganti kamera, flash, zoom, tap fokus | Ada | Flash/kamera depan jika tersedia |
| Grid, horizon level, rotasi otomatis hasil | Ada | Akselerometer |
| ISO, shutter, fokus manual | Ada | Camera2 `MANUAL_SENSOR` |
| White balance, kompensasi exposure | Ada | Dukungan kamera |
| Resolusi, FPS, bitrate | Ada | Sesuai kemampuan kamera |
| Stabilisasi video bawaan | Ada | Dukungan CameraX/HP |
| Pemindai kompatibilitas | Ada | - |
| RAW/DNG | Belum (Phase 2) | `RAW` |
| Gyro Assisted, Post Stabilization | Belum (Phase 3) | Giroskop |
| Live Photo | Belum (Phase 4) | - |
| LUT, preset, editor, galeri lengkap | Belum (Phase 4-5) | - |

Mode atau tombol untuk fitur yang belum ada sengaja tidak ditampilkan.

## Checklist tes di HP

- [ ] Izin kamera, preview muncul
- [ ] Foto tersimpan di `DCIM/LUMORA`, orientasi benar saat HP miring
- [ ] Video dengan suara, lalu dengan izin mikrofon ditolak
- [ ] Ganti kamera dan mode beberapa kali
- [ ] Pinch zoom, tap fokus
- [ ] ISO/shutter manual lalu kembali Auto
- [ ] Tiap resolusi dan FPS
- [ ] Tekan Home saat merekam, video tetap tersimpan

## Catatan

- Di listrik 50 Hz, shutter 1/50 atau 1/100 mengurangi flicker.
- Orientasi aplikasi dikunci portrait; hasil foto/video mengikuti posisi HP.
- Thumbnail galeri dibuka dengan aplikasi galeri bawaan.
- Ikon aplikasi masih ikon sementara.
