# ACGBOOST — Android (.apk) & iOS (.ipa) Real Game Turbo & System Monitor

**Developer:** `Thanks To : KepinUajaBro`  
**Lisensi:** Free All
**Version:** BETA/V1 MULTI OS

## Struktur Folder
- **`Android/`** — Project Android Studio / Gradle lengkap (`minSdk 24` Android 7.0 – `targetSdk 35` Android 15).
  - Edit nama APK (khusus developer): `Android/developer_setting.properties`
  - Ganti foto/logo APK (khusus developer): `Android/image/app_logo.jpg`
- **`iOS/`** — Project Native SwiftUI untuk iOS 15+ (`project.yml` + Swift source code real).
  - Menggunakan API resmi Apple: `NWPathMonitor` (Wi-Fi / Seluler), `getifaddrs` (Download/Upload Mbps), `CADisplayLink` (FPS), `ProcessInfo` (RAM, CPU Core, Thermal State), dan `FileManager` (Storage device).
  - *Catatan iOS*: Karena aturan sandbox Apple, iOS tidak mengizinkan overlay mengambang di atas aplikasi lain atau mematikan proses aplikasi lain seperti di Android; seluruh monitor hardware, jaringan, FPS, dan mode performa tetap berjalan nyata di dalam aplikasi iOS.

## Cara Download APK Langsung di HP Android (via GitHub)
1. Upload seluruh isi ZIP ini ke repository GitHub Anda.
2. Buka tab **Actions** di GitHub → workflow **Build ACGBOOST Android APK** berjalan otomatis.
3. Download **`ACGBOOST-debug.apk`** (siap langsung install di HP Android) atau **`ACGBOOST-unsigned.apk`** (siap edit/compress/sign di **MT Manager**) dari menu **Releases** atau **Actions → Artifacts**.
