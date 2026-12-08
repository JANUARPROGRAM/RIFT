# RIFT

Ekosistem remote desktop: klien Android (Kotlin, XML, OpenGL ES) dan server Linux/Termux
berbasis VNC/RFB standar. Klien RIFT dirancang tetap dapat terhubung ke server VNC lain yang kompatibel.

**Status: Fase 4 dari 12** (decoder dan framebuffer). Mesin RFB dan framebuffer sudah teruji terhadap server VNC nyata, tetapi belum terhubung ke UI maupun renderer.
Fitur dan status pengujian dicatat per fase; tidak ada fitur yang dinyatakan berfungsi sebelum diuji.

## Yang sudah ada (Fase 2)

- Beranda, Koneksi tersimpan, Koneksi baru/ubah, dan Tentang (navigasi bawah, tema gelap).
- Profil koneksi disimpan di DataStore; password dienkripsi AES-256-GCM dengan Android Keystore.
- Validasi alamat (IPv4, IPv6, nama host) dan port.

Layar Remote Viewer, Performance Center, Graphics, Keyboard, Mouse, Touch, Network, dan Diagnostics
sengaja belum dibuat: masing-masing dibangun bersama mesin yang dikendalikannya (Fase 3 sampai 11)
supaya tidak ada kontrol yang tidak berfungsi.

## Mesin RFB (Fase 3)

Paket `protocol` (murni JVM, tanpa `android.*`) dan `network.TcpConnector`:

- RFB 3.3, 3.7, 3.8 (versi tidak resmi dipetakan sesuai RFC 6143, termasuk 3.889 milik Apple).
- Tipe keamanan None dan VNC Authentication (DES via `javax.crypto`); tipe lain dilaporkan sebagai tidak didukung.
- Pixel format diminta `RGBX8888` (byte R, G, B, X) agar langsung dapat diunggah sebagai tekstur GL.
- Encoding: Raw (dibaca per pita dengan buffer terbatas dan dipakai ulang), CopyRect, Hextile, ZRLE (satu aliran zlib per sesi), pseudo-encoding Cursor dan DesktopSize. Daftar encoding yang diiklankan dapat diatur lewat `RfbConfig.encodings`.
- Pesan klien: SetPixelFormat, SetEncodings, FramebufferUpdateRequest, KeyEvent, PointerEvent, ClientCutText.
- Pesan server: FramebufferUpdate, Bell, ServerCutText.

Belum ada (fase berikutnya): ExtendedDesktopSize/SetDesktopSize, Tight, reconnect dan manajemen sesi.

### Framebuffer (Fase 4)

`framebuffer.Framebuffer` menerapkan `RfbListener`: direct ByteBuffer RGBX8888 yang dipakai ulang saat ukuran
berubah, `takeDirty()` untuk gabungan area berubah, `generation` untuk mendeteksi perubahan ukuran, dan kursor
berversi. Renderer membaca lewat `read { ... }` di bawah kunci; baris penuh bersambung di memori sehingga pita
dirty dapat diunggah ke GPU tanpa salinan perantara.

### Pengujian tanpa Android SDK

```sh
tools/jvm-check.sh          # kompilasi dan tes bagian murni JVM (butuh kotlinc, JDK 17+, JUnit)
tools/xvnc-integration.sh   # sama, ditambah uji terhadap TigerVNC (Xvnc) nyata di loopback
                            # (opsional python-xlib untuk konten uji kaya dan update CopyRect)
```

Tes integrasi dilewati otomatis bila `RIFT_VNC_PORT` tidak diatur, sehingga `./gradlew test` tetap berjalan tanpa server.

## Persyaratan build

| Komponen | Versi |
|---|---|
| JDK | 17 (JDK 21 juga dapat menjalankan Gradle 8.7) |
| Gradle (wrapper) | 8.7 |
| Android Gradle Plugin | 8.6.1 (minimum Gradle 8.7, mendukung API 35) |
| Kotlin | 2.0.21 |
| compileSdk / minSdk / targetSdk | 35 / 23 / 28 |

Android SDK dengan platform 35 dan build-tools 34.0.0 harus tersedia, lalu atur `ANDROID_HOME`
atau `sdk.dir` di `local.properties`.

## Build

Tanpa Android SDK lokal: dorong proyek ke GitHub lalu jalankan workflow **Build APK** (tab Actions).
APK debug tersedia sebagai artifact `RIFT-debug-apk`.

```sh
./gradlew test            # tes unit, termasuk aturan batas lapisan
./gradlew assembleDebug   # menghasilkan app/build/outputs/apk/debug/app-debug.apk
```

## Catatan Termux ARM64

AGP mengunduh `aapt2` dari Maven dalam bentuk biner x86_64 sehingga gagal dijalankan di ARM64.
Arahkan AGP ke `aapt2` ARM64 lewat berkas global `~/.gradle/gradle.properties`
(jangan ditaruh di `gradle.properties` proyek agar build di mesin lain tidak rusak):

```properties
android.aapt2FromMavenOverride=/path/ke/aapt2-arm64
```

Setelah mengubahnya, jalankan `./gradlew --stop`. Sumber biner `aapt2` ARM64 (paket Termux `aapt2`
atau build komunitas) harus dicek kecocokan versinya dengan build-tools 34.0.0.

## Struktur kode (`app/src/main/java/com/rift`)

| Paket | Tanggung jawab | Boleh bergantung pada |
|---|---|---|
| `core` | Aplikasi, wadah dependensi, error domain | semua kecuali `ui` |
| `network` | Soket TCP, buffer, pemantauan koneksi | `core` |
| `protocol` | Mesin RFB murni JVM (tanpa `android.*`) | `core` |
| `framebuffer` | Penyimpan framebuffer dan dirty region, murni JVM | `core`, `protocol` |
| `renderer` | OpenGL ES; hanya menerima data framebuffer | `core`, `framebuffer` |
| `input` | Keyboard, mouse, gesture menjadi event RFB | `core`, `protocol` |
| `performance`, `diagnostics` | Preset performa dan metrik | `core` |
| `storage`, `settings` | Profil koneksi dan pengaturan | `core` |
| `ui` | Layar dan ViewModel (MVVM) | `core`, `settings`, `storage`, `performance`, `diagnostics`, `input` |

Batas yang dapat diperiksa mesin ditegakkan oleh `ArchitectureRulesTest`.
