# Apps Work

Jendela mengambang untuk HP Android yang tidak punya fiturnya. Butuh Android 11 ke atas.

## Unduh APK
1. Buka tab **Actions** di repo ini (harus login GitHub).
2. Buka build terbaru yang bertanda centang hijau.
3. Di bagian **Artifacts**, unduh `AppsWork-apk`, lalu ekstrak zip-nya.
4. Pasang `app-debug.apk`. Kalau versi lama menolak ditimpa, hapus dulu yang lama.

## Aktifkan Shizuku
1. Pasang Shizuku dari https://shizuku.rikka.app/download/
2. Aktifkan **Opsi pengembang** (ketuk "Nomor build" 7 kali), lalu nyalakan **Proses debug nirkabel**.
3. Di Shizuku pilih **Penyandingan**, masukkan kode dari layar Proses debug nirkabel, lalu ketuk **Mulai**.
4. Setelah HP di-restart, Shizuku harus dimulai lagi.

Buka Apps Work, ketuk kapsul status sampai hijau. Izin lain dinyalakan sendiri lewat Shizuku.

## Cara pakai
- Ketuk aplikasi: buka di jendela. Tekan lama: menu (pintasan, info).
- Garis di atas jendela: geser. `◢`: ubah ukuran. `‹`: kembali.
- Ketuk gelembung aplikasi: kecilkan atau tampilkan. Seret ke `✕`: tutup.
- Ketuk `+`: buka aplikasi lain. Seret `+` ke `✕`: tutup semua.
- Kartu pesan: ketuk untuk membuka chat, geser untuk membuang. Nyalakan di Pengaturan.

## Diuji otomatis
Setiap push diuji di emulator Android 11 dan 14 (`e2e.py`). HP asli, game, suara di latar belakang, dan notifikasi chat asli belum diuji otomatis.

## Keterbatasan Android
Aplikasi **Setelan**, dialog izin, dan sebagian aplikasi bank menyembunyikan semua jendela mengambang selama mereka terbuka, termasuk di dalam jendela. Itu aturan Android, bukan kerusakan. Tutup aplikasinya lewat notifikasi "Tutup semua".
