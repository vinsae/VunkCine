# Vunk Cine

Kamera video manual untuk Android dengan stabilisasi elektronik berbasis giroskop.

> Status: versi awal. **Belum pernah dikompilasi atau dites di HP.** Siapkan waktu untuk memperbaiki error build pertama.

## Arsitektur

```
UI (Compose)  ->  CameraViewModel  ->  CameraEngine
                                        |-- CameraController (Camera2)
                                        |-- GyroSource -> OrientationTrack -> Stabilizer
                                        |-- RenderPipeline (OpenGL) -> preview + encoder
                                        |-- VideoRecorder (MediaRecorder + MediaStore)
```

| Folder (`app/src/main/java/com/vunk/cine`) | Isi |
|---|---|
| `ui/` | Layar, kontrol, ViewModel |
| `camera/` | Camera2, kemampuan perangkat, engine |
| `core/` | Matematika stabilisasi (Kotlin murni, ada unit test) |
| `gl/`, `sensor/`, `recording/` | Render, giroskop, rekam |

## Build

1. Pakai Android Studio terbaru yang mendukung AGP 9.5, dengan SDK Platform 37.
2. Gradle wrapper **tidak disertakan**. Kalau Gradle 9.6+ sudah terpasang, jalankan di folder proyek:
   `gradle wrapper --gradle-version 9.6.0`
3. Buka folder proyek di Android Studio, tunggu Gradle sync.
4. Jalankan unit test: `./gradlew testDebugUnitTest`
5. Colok HP (Android 10+), aktifkan USB debugging, klik Run. Jangan pakai emulator untuk menguji stabilisasi.

## Tes pertama di HP

1. Rekam 10 detik sambil jalan dengan Stab mati, lalu ulangi dengan Gyro EIS.
2. Kalau Gyro EIS malah membuat goyang **lebih parah**, sumbu atau timestamp di HP itu tidak cocok. Catat merek dan tipenya.
3. Coba goyang cepat kiri-kanan dan atas-bawah, cek apakah ada gambar "jelly".
4. Pastikan preview tegak (tidak miring atau terbalik) saat HP landscape dengan bagian atas di kiri.

## Batasan dan edge case

- **Tanpa giroskop** Gyro EIS tidak tersedia. Banyak HP murah tidak punya sensor ini.
- EIS memotong gambar 10-25% dan **tidak bisa menghilangkan motion blur**. Untuk handheld pakai shutter 1/100 atau lebih cepat kalau cahaya cukup.
- Di Indonesia (listrik 50 Hz), shutter 1/50 atau 1/100 mengurangi flicker lampu.
- ISO, shutter, fokus manual, dan profil Flat bergantung pada dukungan Camera2 di HP.
- "Flat" adalah kurva tone, bukan log 10-bit.
- Hanya kamera belakang utama, orientasi landscape satu arah (bagian atas HP di kiri).
- Stabilisasi memakai filter kausal (tanpa lookahead), jadi belum sehalus gimbal.
- Panjang fokus diambil dari data perangkat. Kalau datanya tidak akurat, koreksi bisa kurang atau berlebih.
- Telepon masuk atau pindah aplikasi akan menghentikan dan menyimpan rekaman.
