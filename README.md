# Asisten JP v3 (Oppo A18 · WhatsApp Biasa)

Aplikasi Android Kotlin (`AccessibilityService`) untuk otomatisasi promosi Jasa Post (JP) di **WhatsApp Biasa** (`com.whatsapp`) tab **Chat → Semua**.

## Cara Build APK via GitHub Actions (Tanpa PC)
1. Upload/push isi ZIP ini ke repository GitHub baru (misal `AsistenJP-v3`).
2. Pastikan folder `.github/workflows/build-apk.yml` ikut ter-upload.
3. Buka tab **Actions** → pilih **Build Debug APK** → tunggu build selesai (~1–2 menit).
4. Download artifact **AsistenJP-v3-OppoA18-debug** → install APK.

## Pengaturan Wajib di Oppo A18 (ColorOS)
1. Setelah APK terpasang, buka **Pengaturan → Aplikasi → Asisten JP → Ikon titik tiga (pojok kanan atas) → Izinkan setelan terbatas**.
2. Buka **Asisten JP** → aktifkan **Aksesibilitas**, **Overlay Layar**, **Baterai Tanpa Batas**, dan **Notifikasi**.
3. Tekan **Buka Overlay** lalu tekan **Mulai**.

## Perbaikan Utama di v3
- **Anti Salah Tab Saluran:** Memverifikasi tab bawah **Chat** dan pil filter **Semua** sebelum membaca baris chat.
- **Forward Picker & Tombol Kirim Dinamis:** Mengecualikan tombol hapus/clear saat memilih kontak, lalu mencari tombol Kirim hijau (`:id/send` / `contentDescription` "Kirim") secara dinamis (bekerja baik saat keyboard tertutup ~90% Y maupun terbuka ~56% Y).
- **Overlay Aman & 2-Tap BL:** Posisi awal kapsul kaca di kanan-bawah aman (72% tinggi layar) sehingga tidak menutupi kolom pencarian maupun "Obrolan terbaru", dengan jarak pemisah + konfirmasi **BL?** agar tidak sengaja terpencet.
