# Gajian by DPK.Tech

Aplikasi Android pembuat slip gaji karyawan. Slip dibuat sebagai JPG dan dikirim
langsung ke WhatsApp karyawan (gambar + teks terlampir otomatis, tinggal tekan Kirim).

## Mengunduh APK
Setiap kali ada perubahan di branch `main`, GitHub Actions membangun APK secara otomatis.
Unduh file `Gajian.apk` dari halaman **Releases** repositori ini.

## Isi proyek
- `app/src/main/assets/www/` — tampilan aplikasi (HTML)
- `app/src/main/java/com/dpktech/gajian/MainActivity.java` — WebView + jembatan WhatsApp & Galeri
- `.github/workflows/build-apk.yml` — build APK otomatis

Build manual: buka folder ini di Android Studio, lalu **Build › Build APK(s)**.
