# Centrum

Dynamic Island untuk Android 10 – 16 (API 29+). Pil hitam di atas layar yang berubah bentuk
dengan animasi membal (morph), menampilkan musik, panggilan, timer, pengisian daya, mode dering,
Bluetooth, dan notifikasi.

## Fitur

| Aktivitas | Compact (kiri/kanan kamera) | Expanded (ketuk) |
|---|---|---|
| Musik | cover + equalizer | cover, judul, progres, prev / play / next |
| Panggilan | ikon + timer | Tolak / Terima, atau Akhiri + timer |
| Timer / stopwatch | ikon + waktu berjalan | waktu besar + tombol aksi dari notifikasi |
| Pengisian daya | – | persentase + ikon baterai |
| Mode dering | – | Senyap / Getar / Dering |
| Bluetooth | – | nama perangkat tersambung |
| Notifikasi | – | ikon, aplikasi, judul, isi |

Gesture: ketuk pulau untuk membuka, ketuk kartu untuk membuka aplikasinya, geser ke atas untuk menutup.
Di dalam aplikasi ada pratinjau hidup, slider lebar/tinggi/posisi pil, dan saklar tiap fitur.

## Build

Push ke GitHub, workflow `.github/workflows/build.yml` otomatis membuat APK debug:

- tab **Actions** → run terbaru → artifact `Centrum-debug-apk`
- atau tab **Releases** → `Centrum build N` → `Centrum-debug.apk`

Lokal: `./gradlew assembleDebug` (butuh JDK 17 + Android SDK 35).
Hasil: `app/build/outputs/apk/debug/app-debug.apk`.

## Aktivasi di HP

1. Pasang APK, buka Centrum.
2. **Aksesibilitas** → aktifkan layanan Centrum (menggambar pulau di atas layar).
3. **Akses notifikasi** → aktifkan Centrum (musik, telepon, timer, notifikasi).
4. Jika toggle abu-abu: Info Aplikasi → ⋮ → *Izinkan setelan terbatas*.
5. HyperOS/MIUI: Hemat Baterai → *Tanpa batasan* dan aktifkan *Mulai otomatis*.

## Catatan teknis

- Overlay memakai `TYPE_ACCESSIBILITY_OVERLAY`, jadi tidak perlu izin "tampil di atas aplikasi lain".
- Pulau disembunyikan saat layar landscape.
- Tanpa dependensi pihak ketiga (hanya Android SDK + Kotlin).
