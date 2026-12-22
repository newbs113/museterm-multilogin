# MuseTerm — Native Android Multi-Login Muse AI (macOS Terminal UI)

Aplikasi Android native (`com.museterm.multilogin`, `minSdk 28` / Android 9+, `targetSdk 34`) untuk mengelola hingga **12 akun Muse AI terisolasi dalam 1 APK**, dengan tampilan bergaya **macOS Terminal.app** (title bar traffic-light merah/kuning/hijau, palet ANSI Dark/Pro, font monospace), **PIN/Biometrik**, **diagnostik Memory & Token**, serta **backend online publik multi-client v3.0** (`server/`) dengan **room chat bersama**.

## Download APK Publik

Unduh versi terbaru di halaman Releases:
**https://github.com/newbs113/museterm-multilogin/releases/latest**

## Struktur

- `src/com/museterm/multilogin/`
  - [`MuseTermApp.java`](src/com/museterm/multilogin/MuseTermApp.java) — mengaktifkan `WebView.setDataDirectorySuffix("slot_N")` per proses sebelum WebView dibuat.
  - [`SlotActivities.java`](src/com/museterm/multilogin/SlotActivities.java) + [`BaseSlotActivity.java`](src/com/museterm/multilogin/BaseSlotActivity.java) — 12 proses terpisah (`:slot_1`..`:slot_12`) dengan isolasi penuh cookie, `localStorage`, IndexedDB, dan sesi login `muse.ai`.
  - [`MainActivity.java`](src/com/museterm/multilogin/MainActivity.java) — Hub 4 tab: `~/accounts`, `~/chat`, `~/sys`, `~/sync`.
  - [`LockActivity.java`](src/com/museterm/multilogin/LockActivity.java) + [`PinLock.java`](src/com/museterm/multilogin/PinLock.java) — Kunci vault dengan hash PBKDF2-HMAC-SHA256 + `BiometricPrompt` native.
  - [`AppStore.java`](src/com/museterm/multilogin/AppStore.java) — Penyimpanan JSON atomik multi-process-safe.
  - [`SyncClient.java`](src/com/museterm/multilogin/SyncClient.java) + [`ChatMerge.java`](src/com/museterm/multilogin/ChatMerge.java) — Klien HTTP multi-client (`register`/`login`/`logout`/Bearer legacy) + deduplikasi pesan overlap-window.
  - [`TokenTextParser.java`](src/com/museterm/multilogin/TokenTextParser.java) — Parser kuota token `muse.ai` (ID/EN).
  - [`TermTheme.java`](src/com/museterm/multilogin/TermTheme.java) + [`TermWidgets.java`](src/com/museterm/multilogin/TermWidgets.java) — Desain macOS Terminal.app.
- `server/` — **MuseTerm Sync Server v3.0** (online & publik, multi-user, akun terisolasi per user, room chat bersama, Postgres/SQLite):
  - `server.py`, `passenger_wsgi.py` (Plesk/Passenger), `render.yaml`, `Dockerfile`, `requirements.txt`, `test_server.py`.
  - Panduan Plesk (IDCloudHost): [`server/PANDUAN-PLESK.md`](server/PANDUAN-PLESK.md)
  - Panduan Render / Docker: [`server/PANDUAN-DEPLOY.md`](server/PANDUAN-DEPLOY.md)
- `tests/CoreLogicTest.java` — Unit test JVM untuk `PinLock`, `TokenTextParser`, `ChatMerge`, dan `Models`.
- `gen_icon.py` — Generator ikon macOS Terminal.app.
- `build.sh` — Build & signing APK tanpa Gradle / tanpa library eksternal.

## Build & Test

```bash
# Build & sign APK (menghasilkan MuseTerm-v1.0.0.apk)
./build.sh

# Test backend v3.0
python3 server/test_server.py
```
