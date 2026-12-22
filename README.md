# Masjid Digital — Offline Smart Prayer Display

Sistem informasi jadwal sholat dan konten masjid **offline-first & local-first** berbasis **Android TV Box** dan **Android Mobile Admin** sesuai PRD v1.4.

# Produk Kami

![Produk 1](.github/assets/images/pic1.jpeg)
![Produk 1](.github/assets/images/pic5.jpeg)
![Produk 1](.github/assets/images/jadwal.jpeg)
![Produk 1](.github/assets/images/info.jpeg)
![Produk 1](.github/assets/images/koneksi.jpeg)
![Produk 1](.github/assets/images/poster.jpeg)
![Produk 1](.github/assets/images/pic6.jpeg)
![Produk 1](.github/assets/images/pic2.jpeg)
![Produk 1](.github/assets/images/pic3.jpeg)
![Produk 1](.github/assets/images/pic4.jpeg)

## Struktur Proyek

- `:shared` — Model protokol sinkronisasi, validasi jadwal & CSV, validasi media (MIME, ekstensi, ukuran, SHA-256, anti path traversal), utilitas LAN, dan konversi tanggal Hijriah offline.
- `:tv-receiver` — Aplikasi **Android TV Receiver** (Kotlin + SQLite + Local HTTP/1.1 Server + Optional Bluetooth RFCOMM Fallback + Offline WebView).
  - `tv-receiver/src/main/assets/display/` — Tampilan TV Prayer Display 16:9 (100% offline, tanpa CDN, dengan wallpaper masjid bawaan).
- `:mobile-admin` — Aplikasi **Android Mobile Admin** (Kotlin + Jetpack Compose Material 3 + QR Scanner + Local SQLite Draft Store + Incremental Sync Engine).

## Fitur Utama

1. **Tampilan TV (16:9 Offline WebView)**:
   - Header kaca buram (*frosted glass*) dengan jam digital besar, nama & alamat masjid, tanggal Masehi Indonesia, dan tanggal Hijriah offline.
   - Indikator audio mute & badge `Mode Muadzin`.
   - Slideshow foto & pemutaran video lokal (JPG, PNG, WebP, MP4 H.264) dengan HTTP Range streaming.
   - Hitung mundur (*countdown*) menuju waktu sholat wajib berikutnya (`Dzuhur -03:45:28`), otomatis lanjut ke Subuh esok hari setelah Isya.
   - Strip 7 kolom jadwal sholat (*Imsak, Subuh, Terbit/Syuruq, Dzuhur, Ashar, Maghrib, Isya*) dengan sorotan kolom penuh pada waktu sholat berikutnya.
   - Running text merah di bagian bawah serta dukungan kartu pengumuman overlay.
2. **Pairing QR & Keamanan Sesi**:
   - Tekan **OK / Menu / Info** pada remote TV Box (atau ketuk sudut kanan atas) untuk menampilkan QR Pairing sementara.
   - Setiap sesi baru wajib disetujui secara eksplisit pada layar TV dengan kode verifikasi 6 digit.
   - Endpoint sinkronisasi dibatasi hanya untuk jaringan lokal (LAN) dengan token sesi berumur pendek.
3. **Incremental Sync Langsung (Tanpa ZIP)**:
   - Hanya item yang berstatus `CREATED`, `UPDATED`, atau `DELETED` yang dikirim ke TV Box.
   - File media diunggah langsung (*streaming*) ke area staging TV Box, diverifikasi ukuran, MIME, SHA-256, dan kemampuan decode sebelum commit atomik dalam transaksi SQLite.
   - Jika terjadi konflik versi (`baseVersion`), HP Admin menampilkan peringatan konflik dan tombol **Muat Ulang Data dari TV**.

## Format Impor CSV Jadwal Sholat

```csv
tanggal,imsak,subuh,syuruq,dzuhur,ashar,maghrib,isya
2026-12-24,03:47,03:57,05:17,11:42,15:08,17:59,19:15
2026-12-25,03:48,03:58,05:18,11:42,15:08,17:59,19:15
```
*(Kolom `imsak` bersifat opsional — jika 7 kolom tanpa `imsak`, sistem otomatis menghitung Imsak 10 menit sebelum Subuh.)*

## Cara Build

Buka proyek di **Android Studio** atau jalankan melalui Gradle:

```bash
./gradlew :tv-receiver:assembleDebug :mobile-admin:assembleDebug
```
