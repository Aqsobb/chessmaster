# ChessMaster AI — skeleton (Maia only, lightweight)

Scope sesuai hasil pembicaraan: deteksi papan dari **foto fisik** dan **import screenshot**
(bukan live overlay saat main rated), engine **Maia saja** (gaya human-like per level ELO),
APK ringan.

## Yang sudah lengkap di sini

- `MaiaEngine.kt` — wrapper proses lc0 lewat UCI penuh (uci/isready/position/go/bestmove),
  memilih file bobot Maia terdekat dengan ELO yang diminta.
- `BoardDetector.kt` — dua jalur deteksi:
  - **Screenshot**: template matching. Akurat karena render papan digital (lichess/chess.com)
    warnanya flat dan konsisten — tidak butuh model terlatih.
  - **Kamera foto fisik**: koreksi perspektif (deteksi 4 sudut papan) + normalisasi cahaya
    (CLAHE) + ORB feature matching. Ini classical CV, bukan CNN — akurasinya **tidak akan
    100% untuk semua set bidak**, terutama set non-standar atau foto miring/gelap. Sel yang
    confidence-nya rendah ditandai eksplisit dan diminta dikoreksi manual lewat dialog,
    bukan ditebak diam-diam.
- `FenBuilder.kt` — grid 8x8 → FEN, plus validasi dasar (tepat satu raja tiap warna).
- `MainActivity.kt` + layout — alur lengkap: ambil gambar → deteksi → koreksi manual kalau
  perlu → pilih ELO → minta saran Maia → tampilkan.
- **Mode Analisis Live** (`LiveAnalysisActivity.kt`, `BoardView.kt`, `MoveQuality.kt`) — papan
  interaktif di dalam app sendiri (ketuk bidak → ketuk tujuan), dua mode: lawan Maia (Maia
  otomatis jalan sisi satunya) atau analisis sendiri (kamu jalan dua sisi, Maia cuma kasih
  eval + saran). Tiap langkah langsung dapat evaluasi dan ditandai Terbaik/Bagus/
  Inakurasi/Kesalahan/Blunder berdasarkan selisih eval sebelum-sesudah. Bisa mulai dari posisi
  standar atau dari hasil deteksi foto/screenshot. Semua berjalan **di dalam app sendiri**,
  bukan overlay ke app lain — jadi tidak menyentuh batas fair-play yang sudah ditetapkan di
  awal proyek ini.
  - Catatan jujur: aturan gerak & validasi legal pakai library `chesslib` (dependency baru,
    lihat `build.gradle.kts`) — ini API yang umum dipakai di banyak proyek tapi belum pernah
    saya compile-tes langsung di sini, jadi kalau ada error signature method pas build, itu
    kemungkinan besar penyesuaian versi kecil, bukan masalah desain.

## Build tanpa PC/laptop sama sekali (lewat GitHub Actions)

`.github/workflows/build.yml` sudah disiapkan supaya compile-nya jalan di server GitHub,
bukan di HP. Alurnya: push kode ke GitHub (bisa dari browser HP) → GitHub otomatis
cross-compile lc0, unduh bobot Maia, lalu `./gradlew assembleDebug` → APK jadi bisa diunduh
dari tab **Actions** di repo, lewat browser HP juga.

OpenCV sudah diganti dari "module lokal" (butuh Import Module di Android Studio) jadi
dependency Maven biasa (`com.quickbirdstudios:opencv`) — jadi tidak ada lagi langkah GUI yang
cuma bisa dilakukan di Android Studio desktop.

### Template bidak: sudah otomatis ada, tidak perlu upload manual

`app/src/main/assets/piece_templates/generated/` sudah berisi 12 PNG, di-generate dari glyph
Unicode catur (U+2654–U+265F) pakai `gen_piece_templates.py` di root repo — jadi bukan jiplakan
ikon chess.com/lichess manapun (aman hak cipta) dan langsung bisa dipakai tanpa langkah
tambahan. `BoardDetector.kt` memakai tema "generated" ini sebagai default; kalau nanti mau
akurasi lebih tinggi untuk tema papan digital tertentu, tinggal tambah folder tema baru di
path yang sama (opsional, bukan keharusan).

### Bagian yang paling mungkin perlu di-debug bareng

Cross-compile `lc0` (engine C++) untuk Android di dalam CI itu bagian paling rawan gagal di
percobaan pertama — saya tulis skripnya berdasarkan cara umum lc0 di-cross-compile dengan
meson+NDK, tapi belum pernah benar-benar dijalankan (sandbox saya tidak punya NDK buat
mengetesnya). Kalau job "Build lc0 untuk Android arm64-v8a" merah di tab Actions, **copy-paste
isi log errornya ke chat ini** — saya bantu perbaiki skripnya dari situ.

### Cara trigger build dari HP

1. Buat akun GitHub (gratis) kalau belum punya.
2. Buat repo baru, upload isi folder `chessmaster/` ini (termasuk folder `.github/`,
   `gradle/`, dan file `gradlew`) — GitHub mendukung upload banyak file sekaligus lewat
   browser HP di menu **Add file → Upload files**.
3. Buka tab **Actions** di repo itu → akan otomatis mulai build begitu push selesai (atau
   klik **Run workflow** manual).
4. Setelah selesai (hijau), klik run itu → scroll ke bawah ke bagian **Artifacts** →
   download `chessmaster-debug-apk` (berupa .zip berisi .apk).
5. Buka file itu di HP (lewat app Files), extract zip-nya, lalu buka .apk-nya → install
   (aktifkan "izinkan dari sumber ini" kalau diminta).

## Kenapa bukan Stockfish

Sesuai permintaan: Maia saja. Perlu diingat Maia itu *bukan* engine pencarian seperti
Stockfish — dia jaringan yang dilatih meniru pola langkah manusia per rating. Jangan naikkan
`nodeLimit` di `suggestMove()` untuk "mempertajam" sarannya; itu justru merusak karakter
human-like-nya. Kalau nanti butuh evaluasi akurasi/centipawn yang presisi (bukan cuma saran
langkah bergaya manusia), itu butuh engine pencarian terpisah — di luar scope saat ini.

## Fair play

Alur di sini sengaja tidak punya mode overlay/live-assist selama game berjalan di app lain —
cuma: ambil gambar → analisis offline → tampilkan saran di app ini sendiri. Kalau nanti ada
rencana fitur yang menyentuh real-time overlay di atas Chess.com/Lichess saat rated, itu perlu
dipikirkan ulang dari sisi ToS masing-masing platform sebelum dibangun.
