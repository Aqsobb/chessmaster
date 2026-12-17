# ChessMaster AI — Ringkasan Proyek

Status terakhir: **belum pernah berhasil di-build jadi APK** (masih di tahap setup CI,
lc0 cross-compile belum terverifikasi jalan). Dokumen ini daftar fitur + penjelasan tiap
bagian, akan ditambah/diupdate begitu progress jalan.

---

## 1. Ide dasar aplikasi

Aplikasi Android yang bisa:
1. Mendeteksi posisi papan catur dari **foto papan fisik** (kamera) atau **screenshot**
   papan digital (import dari galeri).
2. Mengubah hasil deteksi itu jadi notasi FEN (format standar posisi catur).
3. Minta **Maia** (engine neural net yang meniru gaya main manusia, bukan engine pencarian
   kuat seperti Stockfish) memberi saran langkah, sesuai level ELO yang dipilih user
   (1100–1900).
4. Semua analisis dilakukan **offline di dalam app sendiri** — bukan live overlay saat main
   rated di app lain (Chess.com/Lichess), supaya tidak melanggar aturan fair-play mereka.

---

## 2. Fitur yang kodenya sudah ditulis

### a. Deteksi papan dari screenshot (`BoardDetector.kt` → `detectFromScreenshot`)
- Cara kerja: screenshot papan digital (lichess/chess.com) warnanya flat dan posisinya
  konsisten, jadi dipakai **template matching** — tiap kotak di papan dibandingkan dengan
  gambar template tiap jenis bidak, yang paling mirip itu jawabannya.
- Kenapa ini bisa akurat tanpa AI/model terlatih: karena render digital tidak punya variasi
  pencahayaan/sudut seperti foto asli.

### b. Deteksi papan dari foto kamera (`BoardDetector.kt` → `detectFromCameraPhoto`)
- Langkah: (1) cari 4 sudut papan di foto → (2) **koreksi perspektif** supaya papan jadi
  persegi lurus dari sudut manapun fotonya diambil → (3) **normalisasi cahaya** (CLAHE) biar
  bayangan/silau tidak mengacaukan warna → (4) tiap kotak dicocokkan ke template pakai
  **ORB feature matching** (lebih tahan rotasi/cahaya dibanding template matching biasa).
- Keterbatasan yang jujur: ini classical computer vision, bukan model AI terlatih (CNN).
  Untuk set bidak yang tidak standar atau foto yang buram/miring, akurasinya akan turun.
  Makanya ada mekanisme berikutnya ↓

### c. Koreksi manual kotak yang tidak yakin
- Tiap kotak yang confidence-nya rendah (skor kemiripan di bawah ambang) ditandai, lalu user
  diminta konfirmasi lewat dialog pilihan (bukan ditebak diam-diam). Ini supaya FEN yang
  dikirim ke engine selalu benar, walau deteksi otomatisnya meleset.

### c.1. Template bidak otomatis (tidak perlu upload manual)
- 12 PNG bidak di-generate dari glyph Unicode catur (bukan jiplakan ikon situs manapun, jadi
  aman hak cipta) lewat `gen_piece_templates.py`, langsung dibundel di
  `assets/piece_templates/generated/`. Dipakai sebagai template default di `BoardDetector.kt`.

### g. Mode Analisis Live (`LiveAnalysisActivity.kt`, `BoardView.kt`, `MoveQuality.kt`)
- Papan interaktif di dalam app sendiri — ketuk bidak, ketuk kotak tujuan untuk jalan. Dua
  mode: **Lawan Maia** (Maia otomatis jalan sisi lawan di ELO pilihan) atau **Analisis
  Sendiri** (kamu jalan dua sisi, Maia cuma kasih eval + saran tiap langkah, tidak ikut jalan).
- Tiap langkah langsung dievaluasi: dibandingkan eval sebelum vs sesudah, lalu ditandai
  **Terbaik / Bagus / Inakurasi / Kesalahan / Blunder** (ambang centipawn-loss standar yang
  dipakai banyak tool analisis catur).
- Bisa mulai dari posisi awal standar, atau dari hasil deteksi foto/screenshot yang baru saja
  dilakukan di layar utama.
- Penting: ini analisis **di dalam app sendiri**, bukan overlay ke app lain saat main rated —
  jadi tetap sejalan dengan batasan fair-play yang ditetapkan sejak awal proyek.
- Catatan jujur: validasi langkah legal pakai library eksternal `chesslib` — penggunaan API-nya
  saya tulis sesuai dokumentasi umum tapi belum pernah dicompile-tes langsung (sandbox saya
  nggak punya toolchain Android). Kalau ada error nama method pas build, kemungkinan besar
  cuma penyesuaian versi kecil.

### d. FEN Builder (`FenBuilder.kt`)
- Mengubah grid 8x8 hasil deteksi + info giliran (putih/hitam, dipilih manual karena tidak
  bisa dibaca dari gambar) jadi string FEN standar.
- Ada validasi dasar: pastikan tiap warna tepat punya 1 raja sebelum dikirim ke engine (kalau
  tidak, FEN tidak valid dan engine bisa crash/salah baca).

### e. Integrasi engine Maia (`MaiaEngine.kt`)
- Maia **bukan engine pencarian** seperti Stockfish — dia jaringan neural yang dilatih meniru
  pola langkah manusia nyata di rating tertentu. Satu file bobot = satu level rating
  (1100, 1200, ..., 1900).
- Dijalankan sebagai proses terpisah (`lc0`, software yang menjalankan jaringan gaya ini),
  komunikasi pakai protokol **UCI** standar (sama seperti Stockfish ngobrol dengan GUI catur):
  kirim posisi FEN, minta `go`, terima `bestmove`.
- Sengaja pakai `nodeLimit` kecil — menaikkannya untuk "mempertajam" saran malah merusak
  karakter human-like-nya (jadi defeats the purpose dari Maia).
- `EloWeights.kt` membulatkan ELO yang user pilih ke level bobot Maia terdekat yang tersedia.

### f. UI (`MainActivity.kt` + layout)
Alur: pilih sumber gambar (kamera/import) → app jalankan deteksi → kalau ada kotak ragu-ragu,
muncul dialog koreksi satu-satu → pilih giliran siapa → pilih level ELO lewat slider → tombol
"Minta Saran Maia" → hasil ditampilkan sebagai notasi langkah (mis. "e2e4").

---

## 3. Yang masih harus dilengkapi manual sebelum bisa dites (lihat `README.md`)

| Yang dibutuhkan | Kenapa tidak bisa dibundel otomatis |
|---|---|
| Binary `lc0` untuk Android | Perlu di-cross-compile khusus arsitektur HP (arm64) — ini yang lagi dicoba lewat GitHub Actions, belum terverifikasi berhasil |
| Bobot Maia (`maia-1100.pb.gz` dst) | Lisensinya minta diunduh langsung dari rilis resmi, bukan dibundel ulang pihak ketiga — workflow CI sudah diset untuk auto-download ini |
| Template PNG bidak (12 buah) | Ikon chess.com proprietary tidak boleh diambil otomatis; harus pilih set berlisensi terbuka (mis. cburnett) dan upload manual |

---

## 4. Fitur dari ide awal yang BELUM dibangun

Dari daftar awal (Stockfish, accuracy analysis, Elo system penuh, opening explorer, game
review, dll), yang sejauh ini baru ada fondasinya untuk satu alur: **deteksi papan → saran
langkah Maia**. Belum ada:

- Analisis akurasi (Overall/White/Black Accuracy, CPL, blunder rate, dll) — ini butuh engine
  pencarian evaluatif (semacam Stockfish), yang sengaja di-skip dulu sesuai arahan kemarin.
- Sistem Elo internal (tracking rating performa dari waktu ke waktu, grafik progres).
- Opening Explorer, Middlegame/Endgame Analysis, Tactical Pattern Recognition, Mate
  Detection, dll.
- Game Review otomatis setelah pertandingan selesai.
- Riwayat pertandingan / dashboard statistik.
- Import PGN.
- Dark/Light mode toggle (saat ini cuma 1 tema warna dasar).

Ini daftar kandidat "bagian berikutnya" kalau alur dasar sudah jalan dan APK sudah bisa
diinstal dan dites di HP.

---

## 5. Keputusan desain penting (supaya tidak lupa alasannya)

- **Kenapa Maia saja, bukan Stockfish**: permintaan eksplisit — fokus ke gaya human-like per
  level ELO, bukan kekuatan maksimal.
- **Kenapa tidak ada live overlay saat main rated**: spesifikasi awal proyek ini sendiri
  secara eksplisit melarang itu (hidden engine assist di pertandingan rated Chess.com) —
  dipertahankan di semua desain sesudahnya.
- **Kenapa build lewat GitHub Actions, bukan Android Studio**: user cuma punya HP, tidak ada
  laptop/PC sama sekali.
- **Kenapa OpenCV lewat Maven, bukan module lokal**: supaya seluruh proses build bisa murni
  command-line/CI tanpa langkah GUI Android Studio yang cuma bisa dilakukan di desktop.

---

*Update berikutnya ke file ini akan ditambahkan begitu build pertama berhasil / gagal, dan
begitu fitur baru mulai dikerjakan.*
